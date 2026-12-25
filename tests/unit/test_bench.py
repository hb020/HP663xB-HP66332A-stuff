"""Offline checks of the runner's interlocks and verdicts, not the firmware."""

import io
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest.mock import Mock, call, patch

from tests import bench


class BenchTest(unittest.TestCase):
    """Check runner behaviour using simulated instrument replies."""

    def setUp(self) -> None:
        """Keep simulated traffic out of the test report."""
        quiet = redirect_stdout(io.StringIO())
        quiet.__enter__()
        self.addCleanup(quiet.__exit__, None, None, None)

    def test_wrong_model_revision_or_enabled_output_never_written(self) -> None:
        """Refuse writes before the identity and output checks pass."""
        for model, rev, output in (
            ("6632B", "A.02.04", 0),
            ("6634B", "A.01.04", 0),
            ("6634B", "A.02.04", 1),
        ):
            with self.subTest(model=model, rev=rev, output=output):
                io_psu = Mock()
                io_psu.query.side_effect = {
                    "*IDN?": f"HP,{model},0,{rev}",
                    "SYST:ERR?": '0,"No error"',
                    "OUTP?": str(output),
                    "CAL:STAT?": "0",
                }.__getitem__
                with (
                    self.assertRaises(ValueError),
                    bench.prepared(bench.Instrument(io_psu, "PSU"), "6634B", True),
                ):
                    self.fail("unsafe PSU accepted")
                io_psu.write.assert_not_called()

    def test_failure_after_enable_switches_off_first_and_restores_mode(self) -> None:
        """Request OFF before any other cleanup command after a failure."""
        io_psu = Mock()
        modes = iter(("REV", "REV"))
        replies = {
            "*IDN?": "HP,66332A,0,A.02.03",
            "SYST:ERR?": "0,No error",
            "CAL:STAT?": "0",
            "OUTP?": "0",
            "*OPC?": "1",
            "VOLT?": "0",
        }
        io_psu.query.side_effect = lambda cmd: (
            next(modes) if cmd == "OUTP:REL:POL?" else replies[cmd]
        )
        p = bench.Instrument(io_psu, "PSU")
        with (
            self.assertRaisesRegex(ValueError, "bad DMM"),
            bench.prepared(p, "66332A", True),
        ):
            p.send("OUTP ON")
            raise ValueError("bad DMM")
        self.assertEqual(
            io_psu.write.call_args_list,
            [
                call("*RST"),
                call("OUTP ON"),
                call("OUTP OFF"),
                call("*RST"),
                call("OUTP:REL:POL REV"),
            ],
        )

    def test_orig_requires_matching_stock_revision_before_reset(self) -> None:
        """Select exact stock builds, not any revision of the named PSU."""
        for model, valid, wrong, extended in (
            ("66332A", "A.01.03", "A.01.04", "A.02.03"),
            ("6634B", "01.04", "01.03", "02.04"),
        ):
            for revision in (valid, wrong, extended):
                with self.subTest(model=model, revision=revision):
                    p = Mock()
                    p.idn.return_value = ["HP", model, "0", revision]
                    p.text.return_value = "REV"
                    p.query.return_value = "0"
                    if revision == valid:
                        with bench.prepared(p, model, True, orig=True):
                            p.send.assert_called_once_with("*RST")
                        self.assertEqual(
                            p.send.call_args_list[-1], call("OUTP:REL:POL REV")
                        )
                    else:
                        with (
                            self.assertRaisesRegex(ValueError, "PSU firmware"),
                            bench.prepared(p, model, True, orig=True),
                        ):
                            self.fail("wrong firmware accepted")
                        p.send.assert_not_called()
                        p.io.write.assert_not_called()

    def test_orig_logic_uses_stock_polarities_and_unsigned_trigger(self) -> None:
        """The stock no-relay test must not send an AUTO token to its parser."""
        for relay in (False, True):
            with self.subTest(relay=relay):
                p = Mock()
                p.text.side_effect = ["NORM", "REV", "REV", "0", "REV"] if relay else []
                bench.logic(p, "6634B", relay, 2 if relay else None, orig=True)
                self.assertFalse(
                    any("AUTO" in c.args[0] for c in p.send.call_args_list)
                )
                p.send.assert_any_call("VOLT:TRIG -1", -222)
                p.send.assert_any_call("*TRG")
                p.check.assert_any_call("VOLT?", 2)
                if relay:
                    p.send.assert_any_call("*RCL 2")
                    p.check.assert_any_call("VOLT:TRIG?", 1)
                else:
                    p.send.assert_any_call("OUTP:REL:POL NORM", -241)
                    self.assertFalse(
                        any("*SAV" in c.args[0] for c in p.send.call_args_list)
                    )

    def test_orig_source_uses_regulator_sign_and_model_specific_fetch(self) -> None:
        """Terminal current reverses; stock source readback stays positive."""
        for model in ("66332A", "6634B"):
            with self.subTest(model=model):
                p, v, i = Mock(), Mock(), Mock()
                v.text.side_effect = ["2", "-2", "0"]
                i.text.side_effect = ["0.019", "-0.018", "-0.010", "0"]
                p.text.side_effect = {
                    "OUTP:REL:POL?": "REV",
                    "MEAS:CURR?": "0.010",
                    "STAT:OPER:COND?": "1024",
                }.__getitem__
                with patch.object(bench.time, "sleep"):
                    bench.source(p, model, True, v, i, orig=True)
                p.check.assert_any_call("MEAS:CURR?", 0.018, bench.I_TOL)
                self.assertNotIn(call("OUTP:REL:POL AUTO"), p.send.call_args_list)
                fetch = call("FETC:CURR?", 0.018, bench.I_TOL)
                if model == "66332A":
                    self.assertIn(fetch, p.check.call_args_list)
                else:
                    self.assertFalse(
                        any(
                            c.args[0].startswith("FETC") for c in p.check.call_args_list
                        )
                    )

    def test_orig_sink_compares_negative_dut_current_at_both_polarities(self) -> None:
        """Stock REV must not change the DMM sign convention or the sink fixture gates."""
        p, v, i = Mock(), Mock(), Mock()
        p.text.side_effect = ["NORM", "REV"]
        i.text.side_effect = ["-0.013", "0.012"]
        with (
            patch("builtins.input", side_effect=["WIRED", "MEASURE", "ISOLATED"] * 2),
            patch.object(bench.time, "sleep"),
        ):
            bench.sink(p, v, i, orig=True)
        p.check.assert_any_call("MEAS:CURR?", -0.013, bench.I_TOL)
        p.check.assert_any_call("MEAS:CURR?", -0.012, bench.I_TOL)
        v.check.assert_any_call(bench.V_READ, -2, bench.V_TOL)
        commands = p.send.call_args_list
        self.assertLess(
            commands.index(call("OUTP OFF")), commands.index(call("OUTP:REL:POL REV"))
        )
        self.assertNotIn(call("VOLT -2"), commands)
        self.assertNotIn(call("OUTP:REL:POL AUTO"), commands)

    def test_rejected_fetch_requires_no_data_and_exact_scpi_error(self) -> None:
        """Reject spurious data or an unrelated error on a negative test."""
        device = Mock()
        p = bench.Instrument(device, "PSU")
        device.read_stb.return_value = 16
        device.read.return_value = "0.0"
        with self.assertRaisesRegex(ValueError, "unexpectedly returned"):
            p.rejected_query("FETC:VOLT?", 603)
        device.read_stb.return_value = 0
        for reply in ("-241,Hardware missing", "603,Incompatible"):
            device.query.side_effect = [reply, "0,No error"]
            with patch.object(bench.time, "monotonic", side_effect=[0, 0.6]):
                if reply.startswith("603"):
                    p.rejected_query("FETC:VOLT?", 603)
                else:
                    with self.assertRaisesRegex(ValueError, "expected 603"):
                        p.rejected_query("FETC:VOLT?", 603)

    def test_unloaded_source_rejects_wrong_physical_polarity(self) -> None:
        """Stop when the meter contradicts the requested relay polarity."""
        p = Mock()
        v = Mock()
        # The digital setpoint may look fine even if the relay never moves.
        v.text.side_effect = ["2.00", "2.00"]
        with (
            patch.object(bench.time, "sleep"),
            self.assertRaisesRegex(ValueError, "DMM terminal voltage"),
        ):
            bench.source(p, "6634B", True, v, None)
        self.assertNotIn(call("INIT"), p.send.call_args_list)

    def test_source_compares_dut_to_signed_ammeter_readings(self) -> None:
        """Use measured current, not ideal V/R, with the stock manual-REV sign."""
        p, v, i = Mock(), Mock(), Mock()
        v.text.side_effect = ["2", "-2", "2", "-2", "0"]
        i.text.side_effect = ["0.019", "-0.018", "0.020", "-0.0195", "-0.010", "0"]
        modes = iter(("AUTO_NORM", "AUTO_REV", "AUTO_NORM"))
        p.text.side_effect = lambda cmd: (
            next(modes)
            if cmd == "OUTP:REL:POL?"
            else {"MEAS:CURR?": "-0.010", "STAT:OPER:COND?": "1024"}[cmd]
        )
        with (
            patch.object(bench.time, "sleep"),
            patch.object(bench, "buffered") as buffered,
        ):
            bench.source(p, "6634B", True, v, i)
        buffered.assert_not_called()
        p.check.assert_any_call("MEAS:CURR?", 0.019, bench.I_TOL)
        p.check.assert_any_call("MEAS:CURR?", 0.018, bench.I_TOL)
        p.check.assert_any_call("MEAS:CURR?", -0.0195, bench.I_TOL)

    def test_source_rejects_reversed_ammeter_before_relay_reversal(self) -> None:
        """A plausible DUT setpoint must not hide a wrong series-meter sign."""
        p, v, i = Mock(), Mock(), Mock()
        v.text.return_value = "2.00"
        i.text.return_value = "-0.020"
        with (
            patch.object(bench.time, "sleep"),
            self.assertRaisesRegex(ValueError, "series DMM vs V/100 ohm"),
        ):
            bench.source(p, "66332A", True, v, i)
        self.assertNotIn(call("OUTP:REL:POL REV"), p.send.call_args_list)

    def test_sink_compares_both_signed_currents_after_isolated_reversal(self) -> None:
        """Both signs are checked against the DMM, without reversing under load."""
        log = Mock()
        p, v, i = log.psu, log.voltmeter, log.ammeter
        p.text.side_effect = ["AUTO_NORM", "AUTO_REV"]
        i.text.side_effect = ["-0.013", "0.012"]
        with (
            patch("builtins.input", side_effect=["WIRED", "MEASURE", "ISOLATED"] * 2),
            patch.object(bench.time, "sleep"),
        ):
            bench.sink(p, v, i)
        p.check.assert_any_call("MEAS:CURR?", -0.013, bench.I_TOL)
        p.check.assert_any_call("MEAS:CURR?", 0.012, bench.I_TOL)
        first = log.mock_calls.index(call.psu.check("MEAS:CURR?", -0.013, bench.I_TOL))
        reverse = log.mock_calls.index(call.psu.send("VOLT -2"))
        transition = log.mock_calls[first:reverse]
        self.assertLess(
            transition.index(call.ammeter.check(bench.I_READ, 0, bench.I_TOL)),
            transition.index(call.psu.send("OUTP OFF")),
        )
        self.assertIn(call.voltmeter.check(bench.V_READ, 0, bench.V_TOL), transition)

    def test_sink_rejects_wrong_power_direction_or_noise(self) -> None:
        """No DUT verdict or second polarity follows an invalid reference reading."""
        for current in ("+0.013", "-0.0004", "-0.030", "nan"):
            with self.subTest(current=current):
                p, v, i = Mock(), Mock(), Mock()
                p.text.return_value = "AUTO_NORM"
                i.text.return_value = current
                with (
                    patch("builtins.input", side_effect=["WIRED", "MEASURE"]),
                    patch.object(bench.time, "sleep"),
                    self.assertRaisesRegex(ValueError, "series DMM"),
                ):
                    bench.sink(p, v, i)
                self.assertNotIn(call("VOLT -2"), p.send.call_args_list)

    def test_abort_at_isolation_gate_does_not_reverse(self) -> None:
        """A blank acknowledgement cannot authorise the next sink point."""
        p, v, i = Mock(), Mock(), Mock()
        p.text.return_value = "AUTO_NORM"
        i.text.return_value = "-0.012"
        with (
            patch("builtins.input", side_effect=["WIRED", "MEASURE", ""]),
            patch.object(bench.time, "sleep"),
            self.assertRaisesRegex(ValueError, "did not confirm"),
        ):
            bench.sink(p, v, i)
        self.assertNotIn(call("VOLT -2"), p.send.call_args_list)

    def test_external_voltage_after_off_prevents_cleanup_reset(self) -> None:
        """If the external source is still present, stop after disabling the DUT."""
        p, v = Mock(), Mock()
        p.idn.return_value = ["HP", "6634B", "0", "A.02.04"]
        p.text.return_value = "NORM"
        p.query.return_value = "0"
        v.check.side_effect = [None, ValueError("still driven")]
        with (
            patch.object(bench.time, "sleep"),
            self.assertRaisesRegex(ValueError, "still driven"),
            bench.prepared(p, "6634B", True, off_meter=v),
        ):
            p.send("OUTP ON")
        p.io.write.assert_called_once_with("OUTP OFF")
        self.assertEqual(p.send.call_args_list, [call("*RST"), call("OUTP ON")])

    def test_sink_requires_two_meters_relay_and_no_parallel_load(self) -> None:
        """Reject unsupported fixtures before opening a session."""
        for relay, extra in (
            ("absent", ["--voltmeter", "v", "--ammeter", "i"]),
            ("present", ["--voltmeter", "v"]),
            ("present", ["--voltmeter", "v", "--ammeter", "i", "--load-100-ohm"]),
        ):
            with (
                self.subTest(relay=relay, extra=extra),
                redirect_stderr(io.StringIO()),
                self.assertRaises(SystemExit),
            ):
                bench.arguments(
                    ["6634B", "sink", "--psu", "p", "--relay", relay, *extra]
                )

    def test_missing_meter_or_unsafe_slot_rejected(self) -> None:
        """Refuse incomplete source fixtures and writes to the power-on preset."""
        for phase, extra in (
            ("source", []),
            ("source", ["--voltmeter", "v", "--ammeter", "i"]),
            ("source", ["--voltmeter", "v", "--load-100-ohm"]),
            ("logic", ["--overwrite-slot", "0"]),
        ):
            with (
                self.subTest(phase=phase, extra=extra),
                redirect_stderr(io.StringIO()),
                self.assertRaises(SystemExit),
            ):
                bench.arguments(
                    ["6634B", phase, "--psu", "p", "--relay", "present", *extra]
                )


if __name__ == "__main__":
    unittest.main()
