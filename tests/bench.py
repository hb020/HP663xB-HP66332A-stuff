"""Run SCPI acceptance tests on a 66332A or 6634B with extended or original firmware.

The logic phase tests model endpoints with the output disabled. The source
phase requires a terminal voltmeter and uses at most 2 V. The loaded source
and assisted sink phases also require a series ammeter. Sink testing needs
a reverse-blocked external supply. Failed comparisons raise ValueError;
VISA communication failures propagate to the operator.
"""

import argparse
import math
import sys
import time
from collections.abc import Generator, Sequence
from contextlib import ExitStack, closing, contextmanager

import pyvisa
from pyvisa.resources import MessageBasedResource

# Original revision, extended revision, programming endpoint (not a source test voltage).
MODELS: dict[str, tuple[str, str, float]] = {
    "66332A": ("01.03", "02.03", 20.475),
    "6634B": ("01.04", "02.04", 102.380),
}
METERS: set[str] = {"34401A", "34465A"}
V_TOL = 0.05
I_TOL = 0.003
V_READ = "MEAS:VOLT:DC? 10,0.001"
I_READ = "MEAS:CURR:DC? 0.1,0.00001"


def equal(label: str, actual: object, expected: object) -> None:
    """Check a result that must match exactly.

    Args:
        label: Description of the check for the failure report.
        actual: Observed value.
        expected: Required value.

    Raises:
        ValueError: The observed and required values differ.
    """
    if actual != expected:
        raise ValueError(f"{label}: expected {expected!r}, got {actual!r}")


def near(label: str, actual: float, expected: float, tolerance: float) -> None:
    """Check a numeric reading using an absolute tolerance.

    Args:
        label: Description of the reading for the failure report.
        actual: Observed reading.
        expected: Reference value in the same units.
        tolerance: Maximum permitted absolute difference, inclusive.

    Raises:
        ValueError: The reading is non-finite or outside tolerance.
    """
    if not math.isfinite(actual) or not math.isclose(
        actual, expected, rel_tol=0, abs_tol=tolerance
    ):
        raise ValueError(
            f"{label}: expected {expected:g} +/- {tolerance:g}, got {actual:g}"
        )


def check_int(s: str) -> bool:
    if s[0] in ('-', '+'):
        return s[1:].isdigit()
    return s.isdigit()

class Instrument:
    """Log SCPI traffic and check replies on an already-open VISA resource.

    The caller owns the resource. All methods that communicate with the
    instrument propagate VISA errors rather than treating them as test results.
    """

    def __init__(self, io: MessageBasedResource, role: str) -> None:
        """Associate the VISA session with its name in the bench log.

        Args:
            io: Open, message-based PSU or DMM session.
            role: Name distinguishing this instrument's readings in the log.
        """
        self.io = io
        self.role = role

    def query(self, command: str) -> str:
        """Send a query without consuming the instrument's error queue.

        Args:
            command: SCPI query expecting a text response.

        Returns:
            The full, stripped response; only the log preview is shortened.
        """
        answer = self.io.query(command).strip()
        # if tghe answer is a nice integer, print it as such
        if check_int(answer):
            print(f"{self.role} {command} -> {int(answer)}")
            return answer
        # if the answer is a nice float, make it print in non-scientific format
        try:
            f = float(answer)
            # this format is OK, small numbers are used in this program
            print(f"{self.role} {command} -> {f:.6f}")
            return answer
        except ValueError:
            pass
        preview = (
            answer if len(answer) < 160 else f"{answer[:75]}... ({len(answer)} chars)"
        )
        print(f"{self.role} {command} -> {preview}", flush=True)
        return answer

    def error(self, expected: int = 0) -> None:
        """Consume and check one SCPI error queue entry.

        Args:
            expected: Required numeric code; zero means no error.

        Raises:
            ValueError: The reply has a malformed or unexpected error code.
        """
        reply = self.query("SYST:ERR?")
        equal(
            f"{self.role} error queue: {reply}", int(reply.split(",", 1)[0]), expected
        )

    def send(self, command: str, error: int = 0) -> None:
        """Write a SCPI command and verify its outcome.

        Args:
            command: Command that does not return data.
            error: Expected error code. After an expected rejection, the
                following queue entry must be clear.

        Raises:
            ValueError: The instrument's error queue differs from expectation.
        """
        print(f"{self.role} {command}", flush=True)
        self.io.write(command)
        self.error(error)
        if error:
            self.error()
        else:
            # any relay operation may require a short delay to settle.
            if command.startswith("OUTP"):
                time.sleep(0.5)

    def rejected_query(self, command: str, code: int) -> None:
        """Check a rejected query without generating a second bus error.

        Args:
            command: Query expected to produce no data.
            code: Required SCPI rejection code.

        Raises:
            ValueError: A reply is available or the error queue is incorrect.
        """
        # No result is expected. Serial poll avoids a read on an empty GPIB
        # output queue. MAV is bit 4 (663x Programming Guide, Table 4-7).
        print(f"{self.role} {command} (expect no result, error {code})", flush=True)
        self.io.write(command)
        until = time.monotonic() + 0.5
        while time.monotonic() < until:
            if self.io.read_stb() & 16:
                raise ValueError(f"{command} unexpectedly returned {self.io.read()!r}")
            time.sleep(0.05)
        self.error(code)
        self.error()

    def text(self, command: str) -> str:
        """Read a result and verify that the query succeeded.

        Args:
            command: SCPI query expecting a text response.

        Returns:
            The stripped response.

        Raises:
            ValueError: The instrument did not report a clear error queue.
        """
        answer = self.query(command)
        self.error()
        return answer

    def check(self, query: str, expected: float, tolerance: float = 0.0005) -> None:
        """Compare a numeric SCPI reply against a reference.

        Args:
            query: SCPI query returning one number.
            expected: Reference value in the query's units.
            tolerance: Maximum absolute difference; use zero for status flags.

        Raises:
            ValueError: The query failed or the reply is invalid or out of tolerance.
        """
        near(f"{self.role} {query}", float(self.text(query)), expected, tolerance)

    def idn(self) -> list[str]:
        """Read the instrument identity without changing its configuration.

        Returns:
            Stripped comma-separated identity fields in instrument order.

        Raises:
            ValueError: The identification contains fewer than four fields.
        """
        fields = [x.strip() for x in self.query("*IDN?").split(",")]
        if len(fields) < 4:
            raise ValueError(f"Malformed {self.role} *IDN?: {fields!r}")
        return fields

def wait_for_cc(p: Instrument, cc_plus: bool = False) -> bool:
    """Wait for the PSU to enter a constant current mode.

    Args:
        p: PSU under test.
        cc_plus: If True, CC+ mode is expected.
                 If False, CC- mode is expected.

    Returns:
        True if the PSU is in constant current mode within the timeout, False otherwise.
    """
    print(f"{p.role} Waiting to enter constant current mode")
    time.sleep(2)  # Initial large delay before polling for constant current mode
    for _ in range(6):  # 3-second timeout with 0.5s polling interval
        mode = p.text("STAT:OPER:COND?")
        # This is a number that represents the current operating condition of the PSU.
        # CV = 256
        # CC+ = 1024
        # CC- = 2048
        mode = int(mode)
        if cc_plus:
            if (mode & 1024) and (mode & 256 == 0) and (mode & 2048 == 0):
                print(f"{p.role} entered CC+ (source) mode")
                return True
        else:
            if (mode & 2048) and (mode & 256 == 0) and (mode & 1024 == 0):
                print(f"{p.role} entered CC- (sink) mode")
                return True
        time.sleep(0.5)
    print(f"{p.role} did not enter constant current mode")
    return False

def polarity(p: Instrument, value: str) -> None:
    """Check the requested relay polarity, not its physical position.

    Args:
        p: PSU under test.
        value: Expected manual or AUTO polarity token.

    Raises:
        ValueError: The query fails or returns a different token.
    """
    equal("programmed polarity", p.text("OUTP:REL:POL?"), value)


@contextmanager
def prepared(
    p: Instrument,
    model: str,
    *,
    orig: bool = False,
    off_meter: Instrument | None = None,
    sink_psu: Instrument | None = None,
) -> Generator[None, None, None]:
    """Check the fixture before any change and shut it down after the phase.

    Args:
        p: PSU under test.
        model: Expected model from the CLI.
        orig: Require the model's original ROM rather than its extended ROM.
        off_meter: In the sink phase, check for external voltage before either
            reset. Do not change relay settings on a still-driven terminal.

    Yields:
        None, after verifying identity, resetting and confirming output off.

    Raises:
        ValueError: A precondition or cleanup check fails.
        KeyError: The model has no test profile.
    """
    fields = p.idn()
    equal("PSU model", fields[1], model)
    stock, extended, _ = MODELS[model]
    equal("PSU firmware", fields[-1].removeprefix("A."), stock if orig else extended)
    p.error()  # Report startup faults rather than clearing them with *CLS.
    p.check("CAL:STAT?", 0, 0)
    p.check("OUTP?", 0, 0)
    if off_meter is not None:
        off_meter.check(V_READ, 0, V_TOL)
    original = None
    original = p.text("OUTP:REL:POL?")
    modes = ("NORM", "REV") if orig else ("NORM", "REV", "AUTO_NORM", "AUTO_REV")
    if original not in modes:
        raise ValueError(f"Unknown relay mode {original!r}")

    try:
        p.send("*RST")
        p.check("*OPC?", 1, 0)
        p.check("OUTP?", 0, 0)
        yield
    finally:
        # OFF goes out even if the test failed with a VISA or parsing error.
        print(
            "CLEANUP: switching output off; verify at the bench if communication fails",
            flush=True,
        )
        p.io.write("OUTP OFF")
        if sink_psu is not None:
            sink_psu.io.write("OUTP OFF")
            sink_psu.check("OUTP?", 0, 0)
        equal("cleanup PSU OUTP?", int(p.query("OUTP?")), 0)
        if sink_psu is not None:
            equal("cleanup SINK PSU OUTP?", int(sink_psu.query("OUTP?")), 0)
        if off_meter is not None:
            time.sleep(1)
            off_meter.check(V_READ, 0, V_TOL)        
        p.send("*RST")
        p.check("*OPC?", 1, 0)
        p.check("OUTP?", 0, 0)
        p.check("VOLT?", 0)
        if original:
            mode = "AUTO" if original.startswith("AUTO_") else original
            p.send(f"OUTP:REL:POL {mode}")
            polarity(p, "AUTO_NORM" if mode == "AUTO" else mode)



def unsigned(p: Instrument, vmax: float) -> None:
    """Test stock immediate and staged programming with the output disabled.

    Args:
        p: PSU in manual mode or without Option 760.
        vmax: Model-specific positive endpoint in volts.

    Raises:
        ValueError: A range, rejection code or retained setpoint is incorrect.
    """
    p.send("VOLT 1")
    p.send("VOLT:TRIG 2")
    for command, previous in (("VOLT", 1), ("VOLT:TRIG", 2)):
        p.check(command + "? MIN", 0)
        p.check(command + "? MAX", vmax, 0.01)
        p.send(command + " -1", -222)
        p.check(command + "?", previous)


def logic(
    p: Instrument, model: str, slot: int | None, *, orig: bool = False
) -> None:
    """Exercise programming, triggers and optional preset recall with output off.

    Args:
        p: Prepared PSU with no load connected.
        model: Model profile defining the programming endpoints.
        slot: Operator-authorised preset (1 to 3) to overwrite, or None to skip.
        orig: Check stock magnitude programming and manual relay behaviour.

    Raises:
        ValueError: The instrument fails an acceptance check.
        KeyError: The model has no test profile.
    """
    _, _, vmax = MODELS[model]
    p.send("OUTP:REL:POL NORM")
    polarity(p, "NORM")
    p.send("OUTP:REL:POL REV")
    if not orig:
        # AUTO is not a valid polarity argument to the stock parser.
        p.send("OUTP:REL:POL AUTO", -241)
    unsigned(p, vmax)
    polarity(p, "REV")
    if orig:
        # unsigned() left 1 V immediate and 2 V staged. A stock trigger
        # changes the magnitude, not the independently selected relay polarity.
        p.check("VOLT?", 1)
        p.check("VOLT:TRIG?", 2)
        # p.send("INIT")
        p.send("*TRG")
        p.check("*OPC?", 1, 0)
        p.check("VOLT?", 1)
        polarity(p, "REV")
        if slot is not None:
            p.send("VOLT:TRIG 1")
            p.check("OUTP?", 0, 0)
            p.send(f"*SAV {slot}")
            p.send("VOLT 0")
            p.send("VOLT:TRIG 0")
            p.send("OUTP:REL:POL NORM")
            p.send(f"*RCL {slot}")
            p.check("OUTP?", 0, 0)
            p.check("VOLT?", 2)
            p.check("VOLT:TRIG?", 1)
            equal(
                "stock recall must leave trigger idle",
                int(p.text("STAT:OPER:COND?")) & 32,
                0,
            )
            polarity(p, "REV")
        return
    p.send("OUTP:REL:POL AUTO")
    polarity(p, "AUTO_REV")
    p.send("*RST")
    p.check("*OPC?", 1, 0)
    p.check("OUTP?", 0, 0)
    polarity(p, "AUTO_NORM")

    for cmd in ("VOLT", "VOLT:TRIG"):
        for keyword, sign in (("MIN", -1), ("MAX", 1)):
            p.check(f"{cmd}? {keyword}", sign * vmax, 0.01)
            p.send(f"{cmd} {keyword}")
            p.check(cmd + "?", sign * vmax, 0.01)
            pol = "AUTO_REV" if cmd == "VOLT" and sign == -1 else "AUTO_NORM"
            polarity(p, pol)
            # Reject the opposite sign outside the stock range tolerance.
            p.send(f"{cmd} {-sign * (vmax + 1):.3f}", -222)
            p.check(cmd + "?", sign * vmax, 0.01)
            polarity(p, pol)
    p.send("VOLT 1")
    p.send("VOLT:TRIG -2")
    p.check("VOLT?", 1)
    p.check("VOLT:TRIG?", -2)
    polarity(p, "AUTO_NORM")
    p.send("INIT")
    p.send("*TRG")
    p.check("*OPC?", 1, 0)
    p.check("VOLT?", -2)
    polarity(p, "AUTO_REV")
    p.send("VOLT 0")
    polarity(p, "AUTO_NORM")
    p.send("VOLT:TRIG -1")
    p.send("OUTP:REL:POL NORM")
    p.check("VOLT:TRIG?", 1)
    if slot is None:
        print("SKIP: preset write/recall (no expendable slot selected)")
        return
    p.send("OUTP:REL:POL AUTO")
    for immediate, staged in ((1, -2), (-1, 2)):
        p.send(f"VOLT {immediate}")
        p.send(f"VOLT:TRIG {staged}")
        p.check("OUTP?", 0, 0)
        p.send(f"*SAV {slot}")
        p.send("VOLT 0")
        p.send("VOLT:TRIG 0")
        p.send(f"*RCL {slot}")
        p.check("OUTP?", 0, 0)
        polarity(p, "AUTO_NORM" if immediate > 0 else "AUTO_REV")
        p.check("VOLT?", immediate)
        p.check("VOLT:TRIG?", staged)
        equal("recall must not arm a trigger", int(p.text("STAT:OPER:COND?")) & 32, 0)
        # Initiate without restaging: even a subsequent trigger must not
        # apply the recalled marker as a pending voltage.
        p.send("INIT")
        p.send("*TRG")
        p.check("*OPC?", 1, 0)
        p.check("VOLT?", immediate)
    p.send("OUTP:REL:POL NORM")
    p.send(f"*RCL {slot}")
    polarity(p, "REV")  # Preset restored the polarity, not its saved AUTO preference.


def sweep_step(p: Instrument, channel: str, start: float, finish: float) -> None:
    """Apply a voltage step during a bus-triggered 66332A acquisition.

    Args:
        p: PSU configured for a sweep longer than the step delay.
        channel: Measurement function, VOLT or CURR.
        start: Settled voltage before the acquisition, in volts.
        finish: Requested voltage during the acquisition, in volts.

    Raises:
        ValueError: A command fails or completion is not confirmed.
    """
    p.send(f"VOLT {start}")
    time.sleep(1)
    p.send(f'SENS:FUNC "{channel}"')
    p.send("INIT:NAME ACQ")
    p.send("TRIG:ACQ")
    time.sleep(0.35)
    p.send(f"VOLT {finish}")
    p.check("*OPC?", 1, 0)


def buffered(p: Instrument) -> None:
    """Verify acquisition polarity, mixed-sweep rejection and recovery.

    Args:
        p: Energised 66332A in AUTO mode; the 6634B does not support these fetches.

    Raises:
        ValueError: Acquired data, statistics or rejection codes fail a check.
    """
    print("66332A: acquisition tags, mixed sweep and recovery")
    p.send("VOLT 2")
    time.sleep(1)
    p.check("MEAS:VOLT?", 2, V_TOL)
    p.send("VOLT -2")
    time.sleep(1)
    p.check("FETC:VOLT?", 2, V_TOL)  # Old acquisition, not new polarity.
    p.check("MEAS:VOLT?", -2, V_TOL)
    p.send("SENS:SWE:POIN 1024")
    p.send("SENS:SWE:TINT 0.00156")
    p.send("TRIG:ACQ:SOUR BUS")
    sweep_step(p, "VOLT", -2, 2)
    p.rejected_query("FETC:VOLT?", 603)
    p.check("MEAS:VOLT?", 2, V_TOL)

    for channel in ("VOLT", "CURR"):
        # Two negative plateaus in ONE buffer. Manual REV exposes the stock
        # statistics of those very samples, not of a second noisy acquisition.
        sweep_step(p, channel, -1, -2)
        stats = ("DC", "MIN", "MAX", "LOW", "HIGH", "ACDC")
        signed = {s: float(p.text(f"FETC:{channel}:{s}?")) for s in stats}
        raw = [float(v) for v in p.text(f"FETC:ARR:{channel}?").split(",")]
        equal("raw sample count", len(raw), 1024)
        scale = 1 if channel == "VOLT" else 0.01
        for label, low, high in (("extrema", "MIN", "MAX"), ("levels", "LOW", "HIGH")):
            if not signed[high] - signed[low] > 0.6 * scale:
                raise ValueError(f"{channel}: two {label} not resolved: {signed}")
        near("unsigned raw first plateau", raw[0], scale, V_TOL * scale + 0.002)
        near("unsigned raw last plateau", raw[-1], 2 * scale, V_TOL * scale + 0.002)
        p.send("OUTP:REL:POL REV")
        for s, mirror in zip(stats, ("DC", "MAX", "MIN", "HIGH", "LOW", "ACDC")):
            stock = float(p.text(f"FETC:{channel}:{mirror}?"))
            near(
                f"buffered {channel}:{s}",
                signed[s],
                stock if s == "ACDC" else -stock,
                1e-5,
            )
        p.check(f"MEAS:{channel}?", 2 * scale, V_TOL if channel == "VOLT" else I_TOL)
        p.send("OUTP:REL:POL AUTO")
        p.rejected_query(f"FETC:{channel}?", 603)  # Manual acquisition is untagged.
        p.check(f"MEAS:{channel}?", -2 * scale, V_TOL if channel == "VOLT" else I_TOL)


def four_quadrant_test(
    p: Instrument,
    model: str,
    voltmeter: Instrument,
    ammeter: Instrument,
    sink_psu: Instrument | None,
    orig: bool = False,
    sinking: bool = False
) -> None:
    """Check low-voltage terminal behaviour against independent measurements.

    In source tests, it tests in 2 quadrants, at +2V and -2V, with a 100 ohm load.
    In sink tests, it tests in 2 quadrants, sinking current from an external 4V PSU to local 2V via a 100 ohm load.

    In both cases, it measures:
    - voltage at the terminals and the displayed voltage on the PSU, comparing them against expected values.
    - current through the resistor, comparing it against the expected value derived from the terminal voltage.

    Args:
        p: Prepared PSU, initially off.
        model: Model under test; only the 66332A runs buffered measurements.
        voltmeter: DMM across the switched output terminals.
        ammeter: DMM in series with the 100 ohm resistor.
        sink_psu: Optional PSU acting as a sink for the output current.
        orig: Only use stock manual reversal and regulator-side readback signs.

    Raises:
        ValueError: A setpoint, limit, status or reading fails a check.
    """

    def point(terminal: float, displayed: float, sinking: bool) -> None:
        """Check terminal and displayed volts separately: manual REV signs differ, considering sinking.

        Args:
            terminal: The expected voltage at the terminals (external measurement).
            displayed: The expected voltage displayed by the PSU.
        """
        time.sleep(1)
        v = float(voltmeter.text(V_READ))
        near("DMM terminal voltage", v, terminal, V_TOL)
        p.check("VOLT?", displayed)
        p.check("MEAS:VOLT?", displayed, V_TOL)
        if orig and model == "66332A":
            p.check("FETC:VOLT?", displayed, V_TOL)
        p.check("CURR?", 0.05)
        # Check that the current limit behavior is consistent with the expected terminal voltage.
        current = float(ammeter.text(I_READ))
        target_I = v / 100
        if sinking:
            target_I = -target_I
        near("series DMM vs V/100 ohm", current, target_I, I_TOL)
        expected = -current if terminal != displayed else current  # This works because the given numbers are ints
        p.check("MEAS:CURR?", expected, I_TOL)
        if orig and model == "66332A":
            p.check("FETC:CURR?", expected, I_TOL)

    def test_signed(positive: bool, auto: bool, sinking: bool) -> None:
        """Test a signed voltage/current point with optional auto polarity.

        Args:
            positive: True for positive voltage/current, False for negative.
            auto: True to use auto polarity, False for manual polarity.
        """

        aux_V = 4 if sinking else 0
        target_V = 2
        target_I = 0.01
        ext_V_sign = 1
        ext_I_sign = 1
        dut_V_sign = 1
        dut_I_sign = 1
        if positive:
            ext_V_sign = 1
            ext_I_sign = 1
        else:
            ext_V_sign = -1
            ext_I_sign = -1
        if auto and not positive:
            dut_V_sign = -1
            dut_I_sign = -1
        if sinking:
            dut_I_sign = -dut_I_sign
            ext_I_sign = -ext_I_sign
        if auto:
            p.send("OUTP:REL:POL AUTO")
        else:
            if positive:
                p.send("OUTP:REL:POL NORM")
            else:
                p.send("OUTP:REL:POL REV")
        p.send("OUTP ON")
        p.check("OUTP?", 1, 0)
        p.send(f"VOLT {dut_V_sign * target_V}")
        if sinking:
            if not sink_psu:
                raise RuntimeError("Sink PSU is required for sinking mode")
            sink_psu.send("VOLT 0")
            sink_psu.send("OUTP OFF")
            if positive:
                sink_psu.send("OUTP:REL:POL NORM")
            else:
                sink_psu.send("OUTP:REL:POL REV")
            sink_psu.send(f"VOLT {aux_V}")
            sink_psu.send("OUTP ON")
            sink_psu.check("OUTP?", 1, 0)
        # not sinking: I set it to 0 earlier on, so no need to configure the auxiliary PSU.

        point(ext_V_sign * target_V, dut_V_sign * target_V, sinking)

        # check current limit behavior
        ext_I = ext_I_sign * target_I
        # Current for DUT current limit setting does not get changed in sign. The limiter is limiting the magnitude only.
        p.send(f"CURR {target_I}")  # 100 ohm resistor would draw 20 mA in CV.
        p.check("CURR?", target_I)
        # waiting for CC to kick in
        if not wait_for_cc(p, not sinking):
            raise RuntimeError("PSU did not enter CC+ mode in time")
        ext_current = float(ammeter.text(I_READ))
        near("series DMM at current limit", ext_current, ext_I, I_TOL)
        dut_current = float(p.text("MEAS:CURR?"))
        near("DUT at current limit", dut_current, dut_I_sign * target_I, I_TOL)  # current reading is signed in all cases
        # abs is OK here, I checked the signs just above
        near(
            "DUT vs series DMM at current limit",
            abs(dut_current),
            abs(ext_current),
            I_TOL,
        )
        if sinking:
            wanted_V = ext_V_sign * (target_V + (target_I * 100))
        else:
            wanted_V = ext_V_sign * (target_V - (target_I * 100))
        voltmeter.check(V_READ, wanted_V, 0.18)  # Allows series meter burden and imprecision of CC-.
        p.send("CURR 0.05")  # no sign on current limit, only magnitude matters


    # init the instruments
    # sets up PSUs and checks everything is at 0V
    if sinking:
        prot_voltage = 5
    else:
        prot_voltage = 3
    p.send("VOLT 0")
    p.send(f"VOLT:PROT {prot_voltage}")
    p.send("CURR 0.05")
    p.send("CURR:TRIG 0.05")
    p.check("VOLT:PROT?", prot_voltage, 0.02)
    p.check("CURR?", 0.05)
    p.check("CURR:TRIG?", 0.05)
    p.check("VOLT?", 0)
    if sink_psu is not None:
        sink_psu.send("VOLT 0")
        sink_psu.send("VOLT:PROT 5")
        sink_psu.check("VOLT:PROT?", 5, 0.02)
        sink_psu.send("CURR 0.05")
        sink_psu.check("CURR?", 0.05)
        sink_psu.send("OUTP:REL:POL NORM")
        sink_psu.send("OUTP ON")
        sink_psu.check("OUTP?", 1, 0)
    voltmeter.check(V_READ, 0, V_TOL)
    ammeter.check(I_READ, 0, I_TOL)

    # now the tests
    test_signed(True, False, sinking)
    test_signed(False, False, sinking)
    if not orig:
        test_signed(True, True, sinking)
        test_signed(False, True, sinking)

    p.send("VOLT 0")
    if sink_psu is not None:
        sink_psu.send("VOLT 0")
    polarity(p, "REV" if orig else "AUTO_NORM")
    point(0, 0, sinking)
    if model == "66332A" and not orig:
        buffered(p)


def sink(
    p: Instrument, 
    voltmeter: Instrument, 
    ammeter: Instrument, 
    sink_psu: Instrument | None,
    *, 
    orig: bool = False
) -> None:
    """Verify signed sink current at both DUT polarities with automatic excitation.

    It measures in 2 quadrants, sinking current from an external 4V PSU to 2V via a 100 ohm load:
    - voltage at the terminals and the displayed voltage on the PSU, comparing them against expected values.
    - current through the resistor, comparing it against the expected value derived from the terminal voltage.

    Args:
        p: Prepared Option 760 PSU
        voltmeter: DC voltmeter across the fixed DUT terminals, HI at DUT +.
        ammeter: a DMM with its current input in series with a 100 ohm resistor loading DUT+ to an external PSU
        sink_psu: External PSU for providing the auxiliary voltage.
        orig: Only use NORM/REV and compare stock readings before the reversing relay.

    Raises:
        ValueError: Confirmation, regulation, current direction or magnitude
            check failed. VISA errors and operator interruptions propagate.
        EOFError: The operator prompt lost its input stream.
    """


    # The 4 V source is below OVP even if the DUT stops regulating. Its own
    # current limit and the series resistor bound fault current; 
    p.send("VOLT:PROT 5")
    p.check("VOLT:PROT?", 5, 0.02)
    p.send("CURR 0.05")
    p.check("CURR?", 0.05)
    if not orig:
        p.send("OUTP:REL:POL AUTO")
    for sign, forward, ret in ((1, "ammeter LO", "DUT -"), (-1, "DUT -", "ammeter LO")):
        target = sign * 2
        p.check("OUTP?", 0, 0)
        voltmeter.check(V_READ, 0, V_TOL)
        _confirm(
            f"Both outputs OFF, discharged, two-pole switch OPEN. Wire the protected "
            f"branch A (diode + resistor) to {forward}, B (AUX -) to {ret}. "
            "Keep the ammeter current jack at DUT +. No parallel load. "
            "Verify AUX set to 4 V / 20 mA, diode anode at AUX +, band towards A."
        )
        voltmeter.check(V_READ, 0, V_TOL)
        mode = "NORM" if sign == 1 else "REV"
        setpoint = abs(target) if orig else target
        if orig:
            p.send(f"OUTP:REL:POL {mode}")
        p.send(f"VOLT {setpoint}")
        p.check("VOLT?", setpoint)
        polarity(p, mode if orig else f"AUTO_{mode}")
        p.send("OUTP ON")
        p.check("*OPC?", 1, 0)
        voltmeter.check(V_READ, target, V_TOL)
        ammeter.check(I_READ, 0, I_TOL)
        try:
            _confirm(
                f"DUT verified at {target:+d} V. With the switch OPEN, enable AUX "
                "and verify 4.0 V on its panel. Hold the normally-open switch "
                "closed for the readings; release immediately on a fault."
            )
            time.sleep(1)
            current = float(ammeter.text(I_READ))
            # Positive terminal voltage needs inward current; negative voltage
            # needs outward current. A near-zero reading cannot prove sinking.
            if not 0.007 <= -sign * current <= 0.021:
                raise ValueError(
                    f"At {target:+d} V expected {-sign:+d} current sign and "
                    f"7..21 mA magnitude on the series DMM; got {current:g} A"
                )
            voltmeter.check(V_READ, target, V_TOL)
            p.check("MEAS:VOLT?", setpoint, V_TOL)
            p.check("MEAS:CURR?", sign * current if orig else current, I_TOL)
        finally:
            print(
                "RELEASE the external branch switch NOW and turn AUX OFF.", flush=True
            )
        _confirm("Confirm both switch poles OPEN and AUX output OFF.")
        ammeter.check(I_READ, 0, I_TOL)
        p.send("OUTP OFF")
        p.check("*OPC?", 1, 0)
        voltmeter.check(V_READ, 0, V_TOL)
        print(f"PASS sink point: DUT {target:+d} V, series DMM {current:+.5f} A")


def arguments(argv: Sequence[str] | None = None) -> argparse.Namespace:
    """Validate fixture and phase selections before opening a VISA session.

    Args:
        argv: Arguments excluding the program name, or None to use the CLI.

    Returns:
        Parsed arguments for the selected phase.

    Raises:
        SystemExit: Help was requested or the argument combination is invalid.
    """
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", choices=MODELS)
    parser.add_argument("phase", choices=("logic", "source", "sink"))
    parser.add_argument(
        "--orig",
        action="store_true",
        help="test the original 66332A A.01.03 or 6634B A.01.04 ROM (default: extended)",
    )
    parser.add_argument(
        "--psu",
        required=True,
        help="PSU VISA resource. This is the device to be tested.",
    )
    parser.add_argument("--backend", default="", help="VISA backend, e.g. @py")
    parser.add_argument(
        "--overwrite-slot",
        type=int,
        choices=(1, 2, 3),
        help="logic only: permanently overwrite this expendable preset",
    )
    parser.add_argument(
        "--voltmeter",
        help="DMM VISA resource, e.g., 34401A or 34465A across output; required for source and sink",
    )
    parser.add_argument(
        "--ammeter",
        help="DMM VISA resource, e.g., 34401A or 34465A in series with 100 ohm load or external sink supply+100 ohm load; required for source and sink",
    )
    parser.add_argument(
        "--sink_psu",
        help="VISA resource for the sink PSU; required for sink. Will be set to 0V for source phase if specified.",
    )

    args = parser.parse_args(argv)
    if args.phase == "source":
        if not args.voltmeter or not args.ammeter:
            parser.error("source requires --voltmeter and --ammeter")
    elif args.phase == "sink":
        if not args.voltmeter or not args.ammeter or not args.sink_psu:
            parser.error("sink requires --voltmeter, --ammeter and --sink_psu")
    if args.overwrite_slot is not None and not args.orig:
        parser.error("signed preset tests require the new firmware")
    if args.overwrite_slot is not None and args.phase != "logic":
        parser.error("overwriting presets is only allowed in the logic phase")
    return args


def main() -> None:
    """Run the selected phase and report success only after cleanup.

    Raises:
        SystemExit: Help was requested or command-line arguments are invalid.
        ValueError: A resource, instrument identity or test result is unsuitable.
        pyvisa.errors.VisaIOError: Communication with an instrument failed.
    """
    args = arguments()

    with ExitStack() as stack:
        rm = stack.enter_context(closing(pyvisa.ResourceManager(args.backend)))

        def connect(address: str, role: str) -> Instrument:
            """Open a named VISA resource whose lifetime belongs to this run."""
            io = stack.enter_context(closing(rm.open_resource(address)))
            if not isinstance(io, MessageBasedResource):
                # The caller supplied a valid string type but an unsuitable address.
                raise ValueError(f"{address}: expected a message-based VISA resource")  # noqa: TRY004
            io.timeout = 10000
            io.write_termination = "\n"
            io.read_termination = "\n"
            return Instrument(io, role)

        p = connect(args.psu, "PSU")
        meters: dict[str, Instrument] = {}
        identities: set[tuple[str, ...]] = set()
        for role, address in (("voltmeter", args.voltmeter), ("ammeter", args.ammeter)):
            if address:
                meter = connect(address, role)
                fields = meter.idn()
                if fields[1] not in METERS or tuple(fields) in identities:
                    raise ValueError(
                        f"{role}: expected a distinct 34401A or 34465A, got {fields}"
                    )
                identities.add(tuple(fields))
                meter.error()
                meters[role] = meter
        if args.sink_psu:
            sink_psu = connect(args.sink_psu, "sink_psu")
            fields = sink_psu.idn()
            if fields[1] not in MODELS:
                raise ValueError(
                    f"sink_psu: expected a distinct PSU, got {fields}"
                )
            sink_psu.error()
        else:
            sink_psu = None
        with prepared(
            p,
            args.model,
            orig=args.orig,
            sink_psu=sink_psu,
            off_meter=meters["voltmeter"] if args.phase == "sink" else None,
        ):
            if args.phase == "logic":
                logic(p, args.model, args.overwrite_slot, orig=args.orig)
            else:
                four_quadrant_test(
                    p,
                    args.model,
                    meters["voltmeter"],
                    meters["ammeter"],
                    sink_psu,
                    args.orig,
                    args.phase == "sink"
                )
    firmware = "original" if args.orig else "extended"
    print(
        f"PASS: {args.model} {firmware} firmware, {args.phase} (executed checks only)"
    )


if __name__ == "__main__":
    main()
