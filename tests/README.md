# Bench acceptance for original and extended firmware

Start with the [66332A plan](66332A.md) or the [6634B plan](6634B.md). Both use
[bench.py](bench.py). These are first-hardware functional checks, not a ROM
installer, calibration procedure or certification against data-sheet accuracy.

## Running the original firmware baseline

Add `--orig` to any `logic`, `source` or `sink` command in the model plans.
For example, with the output **off** and the fixture disconnected:

```sh
python tests/bench.py 66332A logic --orig --psu GPIB0::5::INSTR --relay present
python tests/bench.py 6634B logic --orig --psu GPIB0::6::INSTR --relay absent
```

Use the actual relay configuration. `--orig` requires **A.01.03** on a
66332A or **A.01.04** on a 6634B. Without it the runner requires A.02.03
or A.02.04 respectively. It does not auto-detect a mode or waive the identity
check. The same fixtures, isolation prompts, limits and cleanup apply.

* **Logic:** Original immediate and triggered voltages are non-negative
  magnitudes. Negative programming must give `-222`; a positive trigger
  changes magnitude without reversing the relay. A missing relay must give
  `-241` on a **manual** polarity command and query. An explicitly authorised
  preset test saves and recalls magnitudes and, if fitted, the manual polarity.
* **Source and sink:** With Option 760 the original ROM uses `NORM` and `REV`,
  never `AUTO`. The four physical terminal quadrants and DMM signs in the table
  below do not change. **Stock DUT readback is before the relay:** voltage is
  positive at either non-zero operating point, current is positive when
  sourcing and negative when sinking, even in REV. For example, a sinking DUT
  at **-2 V** reads approximately **+2 V and negative current** internally,
  while the terminal voltmeter reads **-2 V** and the series ammeter reads
  **positive current**. Without 760 use only `logic` and positive `source`.
* **Coverage:** The stock 66332A also fetches completed scalar measurements;
  the 6634B uses immediate DC readings only. Mark AUTO, signed triggers and
  presets, signed/mixed-sweep acquisition tags, panel voltage limits and AUTO
  persistence **N/A** in the extended-firmware worksheets. A stock PASS is a
  baseline, not acceptance of those extensions.

## Before connecting

1. Reserve the instruments and bus; no other controller, DUT, battery or active
   load. Keep external sources disconnected except during the dedicated
   [assisted sink test](#assisted-sink-test). Start in SCPI, output **off**, calibration
   off. Record serials, ROM display, relay hardware, sense wiring, DMM terminals
   selected, original `OUTP:REL:POL?` (if fitted) and `OUTP:PON:STAT?`.
   Use local sense connected as specified in the instrument manual. Do not
   switch sense leads or disconnect a relay board under power.
2. Disconnect all loads and meters for **logic**. This phase actually programs
   the model endpoints and out-of-range values with the output **disabled**.
   Never enable the output from the panel during it. The 6634B endpoint exceeds
   100 V. Treat its output wiring as rated for the supply, not for the 2 V test.
3. Check for boot faults. With the output disconnected, perform the instrument
   self-test (`*TST?` = `0`) and check `SYST:ERR?` = `0,...`. Investigate any
   failure; do not clear faults and proceed. `*OPT?` is **not** the relay
   detector. Pass the **physically expected** configuration; a missing fitted
   relay must fail, not silently downgrade coverage.
4. From the firmware project root, use a Python 3.11+ venv and run
   `python -m pip install -r tests/requirements.txt`. Git is required because
   the bench uses the tip of PyVISA-py's `main` branch. Use native VISA or
   select PyVISA-py with `--backend @py`. For direct GPIB, the Python binding
   is included, but the adapter still needs its system driver.
   Use GPIB or a VXI-11 GPIB gateway with serial poll
   support (e.g. `TCPIP0::192.0.2.1::gpib0,5::INSTR`). Replace example
   addresses. `python tests/bench.py --help` needs no hardware. To check
   the runner's interlocks offline: `python -m unittest discover -s tests/unit`.

## Source fixture (wire only with output off and discharged)

* Start **without a load**. Connect the 34401A **or** 34465A as a DC
  voltmeter **across the switched output terminals**: HI to labeled `+`, LO
  to `-`. Do not exchange leads for REV. Select the matching front/rear
  inputs. The separate `source` command requires this independent meter.
* For the loaded run, `--load-100-ohm` and `--ammeter` are required together.
  Use a **100 ohm, 1%, >=0.25 W** isolated resistor (40 mW at 2 V). Wire the
  second DMM's fused current input **in series**: output `+` to current input,
  DMM LO to resistor, resistor to output `-`. **Never put the current input
  across the supply.** Either meter can take either role; use distinct
  resources. The DUT's signed current is checked against the ammeter; V/100 ohm
  is a cross-check, not a substitute. With one meter run only the unloaded
  voltage check. Remove this fixture before any logic test.
* The runner programs and checks 3 V OVP and 50 mA current limits before
  `OUTP ON`. Maximum requested source magnitude is 2 V. DC sign checks allow
  50 mV and 3 mA, wide enough for a functional test but narrow enough to
  reject a reversed sign. The CC check uses a 10 mA limit and allows 150 mV
  around -1 V for load tolerance and meter burden. Normal reference:
  `+2 V/+20 mA`; reversed AUTO: `-2 V/-20 mA`; reversed manual: same
  negative **terminal** readings but positive **PSU** readings. These are
  sourcing tests, not a test of sinking from an external source.

## Assisted sink test

Run `logic`, then `source --load-100-ohm`, **then** `sink` on the same instrument.
Only the last phase uses the external source. All four signs refer to the fixed
DUT terminals: `V = V(+) - V(-)` and positive `I` **leaves** DUT `+`.

| Fixture (AUTO on extended, manual on original) | Terminal voltage | Terminal current | DUT power `V × I` |
|---|---:|---:|---|
| Parallel 100 ohm resistor | +2 V | about +20 mA | Positive: sources |
| Parallel 100 ohm resistor | -2 V | about -20 mA | Positive: sources |
| Protected external +4 V branch | +2 V | negative | Negative: sinks |
| Protected external -4 V branch | -2 V | positive | Negative: sinks |

**Build the protected branch before running `sink`.** Use an isolated,
floating DC supply in ordinary sourcing mode, set to **4.0 V, 20 mA limit**,
initially OFF. Remove the parallel load. Use a sound silicon rectifier
(e.g. 1N4001), a **100 ohm, 1%, >=0.25 W series resistor**, and a
**normally-open, two-pole momentary switch** that disconnects both wires on
release. Check the diode forward/reverse with the branch disconnected; the
banded end faces the resistor. Do not proceed without reverse-current
blocking. **Never connect the two supply outputs directly.** Voltage ordering,
current limits, meter readings and software cannot prevent backfeeding.

```text
AUX + ---- diode (anode at AUX +, band towards R) ---- 100 ohm ---- switch pole 1 ---- A
AUX - ------------------------------------------------------------- switch pole 2 ---- B
```

Use local sense at each supply; no shared earth return, remote-sense path or
other connection bypassing the branch. Keep the voltage DMM across DUT `+/-`
and the fused current DMM's **current jack at DUT `+`** throughout. Its **LO**
is a fixture node, not a permanent link to DUT `-`. Both meters are required.
With both supplies off and discharged, connect the far side of the switch:

| When prompted for | Protected A | Return B |
|---|---|---|
| Positive external voltage | Current DMM LO | DUT `-` |
| Negative external voltage | DUT `-` | Current DMM LO |

Reverse **only the two protected branch connections**, never the diode or the
DMM leads. The external supply still desourcers current out of its own `+`
terminal in both tests. The series diode blocks reverse load current into it
even while it is off. The resistor and external current limit bound forward
fault current independently of the DUT. The 4 V source is below the 5 V DUT
OVP setting; do not use a battery or increase the voltages. The 663x User's
Guide warns that an OVP trip can crowbar an external source.

At each polarity the runner first checks zero terminal voltage with DUT off,
then verifies the DUT alone at the signed 2 V target. **Only when prompted**,
enable AUX with the switch open, check its panel reads 4.0 V, then hold the
switch closed. Expect roughly `(4 - 2 - diode drop - meter burden) / 100`
amps in magnitude. The series DMM must read 7–21 mA with the correct sign;
the DUT must agree within 3 mA and both voltage measurements must remain
within 50 mV of target. Also record the DUT front-panel current sign at each
point. The DUT absorbs power while the external supply desourcers it.

**On any fault, Ctrl-C, loss of communication or unexpected reading: release
the switch immediately and turn AUX OFF.** The runner cannot turn AUX off.
Normally it asks for isolation confirmation, verifies zero branch current,
then turns DUT off and verifies zero terminal voltage. Never reverse leads
or change the DUT polarity with the external branch energised. If a shutdown
or voltage check fails, stop and make both instruments safe locally; do not
restart to clear the error. Claim four-quadrant coverage only if **both** the
loaded `source` run and both `sink` points passed. Without Option 760 or the
protected fixture, mark the assisted test NOT RUN.

## Side effects, evidence and stop conditions

* Each run checks PSU identity/revision before changing the PSU. It refuses
  an already enabled output or calibration session. After preflight it uses
  `*RST`; active setpoints, triggers and panel limits are **not backed up**.
  Mode changes write the CONFIG preference. Presets are untouched unless you
  explicitly authorize `--overwrite-slot 1`, `2` or `3`; that slot is lost.
  Slot 0 (possible power-on state) is never used. Avoid unnecessary repeats.
  DMM measurement function/range is changed and not restored.
* Only run `source` after logic passes. Stop for unexpected voltage, relay
  chatter, protection trips or a VISA failure. Disable output locally if
  necessary. On normal exit, failure or Ctrl-C after preflight, cleanup
  requests OFF first, resets with output off, and restores the starting
  manual/AUTO preference (AUTO ends at zero/NORM). No software cleanup can
  guarantee a safe output if the bus or PSU fails. **Verify OFF and zero
  terminal voltage yourself before moving leads.**
* Capture stdout **and** stderr (e.g. append `> 6634B-source.log 2>&1` to a
  `logic` or `source` command). For `sink`, use terminal session logging instead:
  its prompts and emergency-release message must remain visible. Retain the
  exit status, IDNs, fixture, observed/expected values
  and operator observations alongside it. `PASS` means only the selected
  automated checks ran and passed; nonzero exit means stop. Mark omitted
  fixtures, option branches and manual rows **NOT RUN** or **N/A**, not PASS.

## Common front-panel and retention worksheet

Run these rows for **each model** using its endpoint and ROM string. Keep
output **off and disconnected**, except for the explicit low-voltage meter
observation. Return to local control before operating the panel. Record
pass/fail, actual display, and observed flash time; use a phone video if useful.

| Check | Action | Pass criterion |
|---|---|---|
| Identity and menu | Read panel `ROM:`. Inspect Output and Protect menus. With 760 select manual NORM, REV, then AUTO; check `OUTP:REL:POL?` after each. | Model plan's revision; relay choices only if fitted. AUTO initially retains the last requested orientation. Both `VLIM:LO` and `VLIM:HI` follow stock Protect items even without 760. |
| Signed editing and display | In AUTO try keypad negative entry, knob and editor arrows across zero in both directions. Inspect the negative model endpoint **off** and return to zero. | Sign, digits, decimal and units fit. `VOLT?` follows signed entry; negative requests REV, zero/positive NORM. Arrows edit before Enter; knob applies. In manual/no-option no negative range. Record if physical keypad cannot enter a sign. |
| Window does not move output | From `VOLT 0` set LO=0.5, HI=1.5. Check `VOLT?` before turning the knob; step once. Try keypad 2 and 0, arrows/knob beyond either end, and land exactly on each end from inside. | Defining the window leaves 0 unchanged. First step snaps to 0.5. Keypad clamps to nearest bound; stepping stops at the bound. Overstep: `Prot` briefly lights (nominal 1 s), no beep, trip or SCPI error; exact landing does not flash. |
| Crossing bounds and undo | Enter LO above HI, then separate the bounds and enter HI below LO. Restore both to model endpoints; try a keypad value above the model maximum. | Edited bound stops at the other and flashes; undo removes the user clamp and stock `OUT OF RANGE` returns. Defaults are 0 to Vmax in manual/no-option, -Vmax to +Vmax only in AUTO with 760. |
| Remote bypass, unchanged mode | Restore 0.5..1.5; send `VOLT 2` and, separately, `VOLT:TRIG 0; :INIT; *TRG`. Reissue the current mode where fitted. In manual, change NORM to REV. | Remote and triggered setpoints bypass window. Re-selecting same AUTO/manual preference preserves limits, even NORM to REV. A real AUTO/manual transition clears both. `*RST` also clears both but not the AUTO preference. |
| Recall/window (only with expendable slot) | Save an output-OFF +1 V state in the authorized slot, **before** defining limits. Define 0.5..1 then recall; repeat with 1..1.5, then 1.2..1.5. Try a low negative saved point in AUTO too. | Recall at either endpoint keeps current limits, outside clears **both** and keeps recalled voltage. Limits did not come from the saved record. Do not recall unknown presets. |
| Power cycle | Output disconnected. Proceed only if `OUTP:PON:STAT?` is `RST` or the owner has independently verified a safe OFF startup state. Select AUTO if fitted, set a window, record, cycle normally. Check before a reset or mode write. | Startup diagnostics clean, limits back at defaults; AUTO preference still AUTO (orientation follows startup state). Repeat for manual if fitted. No relay: positive-only behavior. Restore owner's preference. |
| Compatibility language (supervised) | Disconnect everything from the output: language changes reset to the power-on state and COMP can start output ON. With 760 select AUTO first. Switch `SYST:LANG COMP`, send `OUT 0`, check `ROM?`; with 760 try `POL 0`, `VSET 1`, then `POL 1`. Inspect the local relay menu after each `POL`. Set `VSET 0`, return with `SYST:LANG SCPI`, send `OUTP OFF`. | Model-specific COMP ROM string. `VSET` is a magnitude; `POL 0/1` selects manual REV/NORM. Back in SCPI the preference is manual, not AUTO; do not expect orientation to survive the language reset. Leave SCPI selected. |
| Physical meter and annunciator | On **source fixture only**, repeat +2/-2 V in AUTO at 50 mA with 3 V OVP. Compare panel V/I signs to the meters and observe the relay transition. Switch OFF afterwards. If a genuine protection indication already exists, check flash expiry does not extinguish it; otherwise mark this subcheck NOT RUN. | Panel matches terminal signs after settling. No stuck annunciator, chatter or protection event; a DMM does **not** prove switching dead time or transient amplitude. Do not create a hazardous fault to test an annunciator. |

For the no-760 branch use a unit already configured that way; do not emulate
absence using `OUTP:REL OFF`. Do not modify calibration, CONFIG words or
service EEPROM to create a test condition. See the [firmware change
description](../README.md#what-is-changed) for scope.

After manual testing, reset with output disconnected, restore the recorded
mode preference, verify output OFF and confirm zero volts before dismantling.
