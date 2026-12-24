# emulator_plan — HP/Keysight 66332A and 663xB instrument emulator

Repo copy: `emulator_plan.md` (repository root); session copy `files/emulator_plan.md`. Work is deferred and can be picked up phase by phase.

## Goal

Emulate both instruments from their unmodified ROMs, stock or patched:
- 66332A: A.01.03, A.02.03
- 663xB (6632B/6633B/6634B): A.01.04, A.02.04

The emulator must provide:
- **SCPI** over GPIB-over-TCP and RS-232 (pty/TCP), usable from pyvisa and `getnvram.py`.
- **Front panel** in a terminal: 14-character display, annunciators, all keys, the knob (RPG).
- **Analog circuitry** as a behavioural model, controllable and observable: load, Option 760 relay, protection faults, readback.
- **Debugging**: the MAME debugger with Ghidra symbols, breakpoints, watchpoints, traces, scripted regression.

## Approach

Write a **MAME driver** in a new top-level `emulator/` directory. It reuses MAME's TMS3203x CPU core (TMS320C32 mode), its debugger and its Lua scripting. A build script fetches a pinned MAME version and builds a subtarget containing only this driver; MAME itself stays out of the repo.

The hardware is modelled as three devices around the C32, mirroring the real board split (see "Hardware architecture"):
1. **Primary side** (A2, earth-referenced): ROM, RAM, GPIB chip, dual UART (RS-232 + front-panel link + RI/DFI), GAL decode.
2. **Secondary side** (A2, isolated): a model of the **Xilinx logic array**, reached only through C32 serial port 0 via opto-isolators. It holds the EEPROM, DACs, ADCs, status lines and the relay drive.
3. **Front panel** (A3): a model of the **front-panel microprocessor protocol** on one UART channel. It renders the display and annunciators and generates key and RPG events.

The analog plant (A1 output stage and load) is a behavioural model that feeds the secondary-side ADC/status inputs and consumes its DAC outputs.

## Hardware architecture (from the Service Manual, 9018-01125, ch. 4, Fig. 4-1)

**Primary interface (A2):**
- DSP (TMS320C32) with ROM (block diagram: "256K×16"; images are 128K×16, `_4096` variant 256K×16) and RAM ("32K×16").
- GPIB interface chip on the parallel bus, with a **GAL** for address/programming logic.
- **"Dual Asynchronous Control" chip** (dual UART) converting RS-232, RI/DFI and front-panel serial data to the DSP's 8-bit bus format.
- S201 DIP switch near GPIB connector: switch 3 = Inhibit Calibration, switch 4 = Clear Password (read by firmware → model as a config input).

**Serial bus → opto-isolators → secondary interface (A2, isolated):**
- **Xilinx logic array**, configured from its own **PROM (Xilinx boot ROM)**. **No CPU on the secondary side**, so the whole isolated side can be modelled from the serial protocol; no foreign firmware is needed.
- **EEPROM** attached to the Xilinx: calibration constants, GPIB address, language, model data, checksums. NVRAM accesses therefore go over serial port 0 (this matches the known lock/write/checksum routines).
- **Dual 12-bit DAC (U241A/B)**: `CV_Prog`, `CC_Prog`, 0 … −5 V for zero to full scale.
- **Quad 8-bit DAC (U244)**: `OS_Trim_Neg`, `OV_Prog`, `Range_Select` (high/low 20 mA), `Fan_Prog`.
- **16-bit ADC + 4:1 MUX**: `VMon`, `Imon_H`, `Imon_L`, `Imon_P` (0 … +5 V full scale). Source of the measurement/digitizer samples.
- **8-channel 8-bit ADC (U242)**: `Imon_H`, `Imon_H−`, `V_Mon` (OV), `Temp_Amb`, `HS_Therm`, `Fuse` (fan control and fuse state).
- **Status inputs** to the Xilinx: `CV_Detect*`, `CC_Detect*`, `CCN_Detect*`, `OV_Detect*`.
- **Control outputs**: `OV_SCR*` (crowbar), `PM_Inhibit` (output off), `SEC_PCLR`.
- **Fan control** is done by the logic array from temperature, Vout and Iout.

**Front panel (A3):**
- Its own **µP** decodes keypad and RPG and drives a **14-character vacuum fluorescent display** via a display driver. The photos identify it as an **Intel 87C196KC** (see "Board photos").
- Linked to A2 by a UART (cable W11, A2 J211 → A3 J111). **Its firmware is not in our ROMs**. The default is to emulate it at its UART protocol level; running a dump of its on-chip OTP is an optional upgrade (see `panel-mcu-dump`).

**Option 760 (A6 relay board):**
- K601–K603 signal relays (2C, 12 V), K604/K605 power relays and U601 transistor array.
- Connected by W10 (A2 J210 → A6 J610). J210 is next to the Xilinx on both photographed A2 boards, making the secondary side the first place to trace the relay drive. The firmware's SP0 `0xCC` probe establishes where it reads option presence, not which latch or pins drive the relays; confirm those in Phase 0.

**A1 analog behaviour to model:**
- CV/CC/CCN loops with automatic crossover at R = Vset/Iset; `UNR` when neither CV nor CC.
- Negative CC (sinking) when an external source exceeds Vset.
- Shunts RmHi (R473) and RmLo (R403, clamped at ~1.8 V / ~25 mA via `Range_Select`).
- 66332A only: high-bandwidth `Imon_P` path, combined with `Imon_H`.
- OV: `OV_Detect*` → SCR fires → firmware programs output off; Prot Clear re-arms.
- Output held off ~100 ms at power-on; `PM_Inhibit` when output off, on OV, or on low line.
- Vmon scaling (troubleshooting fig. 3-1): ≈ Vout/4.25 (6632B/66332A), Vout/10.52 (6633B), Vout/21 (6634B).

## Board photos

Both photographed A2 boards use PCB **5020-2913**; the 66332A underside is marked **SIDE B / REV C1**. The new 66332A top photo confirms the same TMS320C32PCM40, 40 MHz oscillator, TL16C552FN, MP9914FNL, XC3030A and AD677 found on the 6634B. This supports a shared A2 device model with per-model ROMs and analog channels (notably the 66332A `Imon_P` path). The service manual lists different tested A2 assemblies (5063-3439 for the 66332A, 5063-3429 for the 663xB); the shared layout does not establish identical FPGA configuration or register mappings.

The 6634B top photo provides the clearest component markings. Where a reference designator remains ambiguous it is marked "?".

**A2 primary side (directly usable for the MAME machine config):**

| Ref | Marking | Part | Emulator consequence |
|---|---|---|---|
| — | TMS320C32PCM40 | TI DSP, 40 MHz grade | CPU clock |
| U202 | SG-615PHC 40.0000M | 40 MHz oscillator | C32 CLKIN = 40 MHz → H1 = 20 MHz (50 ns cycle), timer clock H1/2 = 10 MHz. Cross-check against the timer periods in `OUTPUT_HANDLING.md` |
| U205 | 6634B: 5080-2573 A.01.04; 66332A: label appears to read A.01.03 | Socketed 16-bit-wide EPROM | Same ROM interface with model- and revision-specific images |
| U207/U209, U208/U210 | 6634B: CY7C199-15VC ×2; 66332A: two IDT parts (markings appear to read 71256) | Two 32K×8 SRAMs | Same 32K×16 organization, matching the block diagram despite the different vendor. No additional SRAM package is evident on the 66332A underside; the dual designators remain unexplained |
| U216 | TL16C552FN | TI dual 16550 UART + parallel port | The "Dual Asynchronous Control" chip. **MAME has `PC16552D` (dual NS16550)**; reuse it. The TL16C552 parallel port may carry extra I/O (S201?) |
| U206 | MP9914FNL | TI TMS9914A GPIB controller | **MAME has `TMS9914`** (used by the HP drivers); reuse it |
| — | 75ALS160 / 75ALS162 | GPIB bus transceivers | Not emulated |
| U204 | PALCE16V8 | Address-decode GAL | Decode inferred from firmware accesses |
| — | MC145407DW | RS-232 transceiver | Not emulated |
| U230 | TL7770-5C | Power-on reset / supervisor | Reset only |
| U217 | DM74ALS174M | Hex D flip-flop | Probable output latch (RI/DFI or front-panel control) |
| — | small optocoupler near J203 | RI/DFI isolation | J203 = RI/DFI terminal block |
| S201 | 4-way DIP (219-4) | | All four switches appear OFF in the photo (sw3 cal inhibit, sw4 clear password); default model state = all off |
| J231 | 2×6 header next to the DSP | | Possibly a test/emulation or programming header; not needed for emulation |

**A2 secondary side (behind the Xilinx; parts of the `sec-xilinx` model):**

| Ref | Marking | Part | Role (matched to the block diagram) |
|---|---|---|---|
| U237 | XC3030A PC68 | Xilinx XC3000 FPGA | Secondary-side logic array |
| U243 | XC1736EJC, 5080-2527 RA.00.01 | Xilinx 36-kbit serial configuration PROM | Holds the Xilinx bitstream. Dumping it would allow later verification of the SP0 protocol model |
| — | HCPL-2430 ("A 2430") | Dual high-speed optocoupler (20 MBd) | SP0 isolation barrier; the 20 MBd limit bounds the usable SP0 clock |
| U236 (?) | MAX532BCWE | Maxim dual 12-bit **serial** DAC | = "U241" dual 12-bit DAC (CV_Prog/CC_Prog). Serial input: the Xilinx shifts 12-bit words |
| — | TLC5620C | TI quad 8-bit **serial** DAC | = "U244" quad 8-bit DAC (OS_Trim_Neg, OV_Prog, Range_Select, Fan_Prog) |
| — | AD677JR | Analog Devices 16-bit 100 kSPS sampling **serial** ADC (self-calibrating) | The 16-bit measurement ADC. 100 kSPS max → ≥ 10 µs/sample, consistent with the 15.6 µs base period. The AD677 has an autocalibration cycle after reset; the Xilinx/firmware may trigger it |
| — | DG411DY | Quad SPST analog switch | Probably the 4:1 ADC input MUX (VMon/Imon_H/Imon_L/Imon_P) |
| — | AD7524JR | 8-bit parallel multiplying DAC | Not on the block diagram. Hypothesis: with a comparator under Xilinx control it forms the **8-bit SAR "ADC" U242**; no 8-channel 8-bit ADC chip is visible in the photo. To be checked against the self-test timing |
| — | AD586 | 5 V precision reference | ADC/DAC reference (0 … +5 V full scale) |
| — | LM35DM (?) | Temperature sensor | `Temp_Amb` source |
| — | OP27 ×4, TL072, MC1403 (?) | Op-amps, 2.5 V reference | Analog conditioning, not emulated |
| — | 8-pin SO "9L12A", "8L12A" | Not identified | Candidates for the serial EEPROM. Identify the EEPROM in `hw-eeprom` |
| — | DM74ALS174M | Hex D flip-flop | Probable static output latch (relay / `PM_Inhibit` / `SEC_PCLR`) |

**Connectors on A2:** J210 (5-pin next to the Xilinx; Option 760 via W10), J211 (front panel via W11), J206 (4-pin power input), J203 (RI/DFI), two FFC connectors to A1 (A1 side: J307). The 66332A underside shows the slots along the isolation boundary and the through-hole pads for J231. Use these as landmarks when tracing SP0 through the optocoupler and checking connector continuity. The photo does not establish J231's pinout or identify the EEPROM.

**A1 main board (PCB 5020-2863 rev B1, shared by 66332A/6633B/6634B; assembly checkboxes 06633-60024 / 06634-60024):**
- 66332A: high-range shunt RmHi (R473) = Dale SPU-53-1, **0.050 Ω 1 %**; output capacitor 100 µF 30 V; white box capacitor next to R403 marked "6,8K63" (≈ 6.8 µF 63 V).
- 6634B: output capacitor 22 µF 150 V; the corresponding capacitor is marked "2,2K" (≈ 2.2 µF); the R473 marking is not readable in the photo.
- These values give starting parameters for `analog-model` (Imon_H/Imon_L gains, output RC time constant); the calibration constants in `nvram_*.bin` remain the final reference.
- The bottom-side photos only show tracks. They are useful for later continuity questions, not for the emulator.

**A3 front panel** (`HP6632BfrontPanelInside10.jpg`: back side; `20240321_195502745_iOS.jpg`: component side, with A2 and A1 visible behind it):
- Assembly 5063-2373, PCB 5020-2864.
- **Controller: Intel N87C196KC20** (MCS-96, 20 MHz, 16 KB on-chip **OTP EPROM**, 488 bytes RAM, on-chip UART, A/D, HSI/HSO, PWM), labelled **5080-2517 "U-MULTI" REV A.1**.
  - "U-MULTI" and the display (below) indicate a **generic HP front panel shared with other products**. The firmware is therefore likely a dumb terminal: the DSP sends display contents and annunciator bits; the panel returns key and RPG codes. This supports the protocol-level model.
  - The 87C196KC's OTP can normally be read back with an EPROM programmer (87C196 programming mode) unless the lock bits are set. A dump would allow running the real panel firmware in MAME. MAME has the 80C196 instruction set (`src/devices/cpu/mcs96/i8xc196.*`) but no complete 87C196KC device; its SFRs (serial port, ports, HSI/HSO, timers) would have to be added.
- **VFD:** 14 positions of 14-segment characters, each with a decimal point and a comma. Annunciators on the glass: **CV CC CR CP Unr Dis Tran OCP Prot Cal Shift Rmt Addr Err SRQ**, plus φ1/φ2/φ3 and METER AC+DC / OUTPUT AC+DC. The 663x uses only the 12 listed in the User's Guide; CR, CP, Tran, φ1–3 and the AC/DC fields are never lit and can be omitted from the terminal UI (or shown greyed for debugging).
- **Keypad:** conductive pads in a **4 × 8 matrix**. The bottom-right position is a double-height key (Enter). The key-matrix scan happens in the 87C196, so the DSP only sees key codes.
- **RPG:** a mechanical quadrature rotary encoder, decoded by the 87C196.
- **Link:** a flat cable from the connector next to the 87C196 to A2 (W11). The on-chip UART of the 87C196 is the other end of the TL16C552 front-panel channel.
- The second A2 board visible behind A3 has the same layout and markings as the 6634B A2 (TL16C552FN, AD677 date code 9822). No new A2 information.

### Self-test expectations (Service Manual Table 3-2): acceptance criteria for the secondary-side model

| Code | Test | Expected model response |
|---|---|---|
| E1–E5 | Checksums of EEPROM areas: read-only, config, cal, state, RST | valid EEPROM image (from `nvram_*.bin`) |
| E10 | RAM test | correct RAM |
| E11 | DAC U241 A=0, B=0 | ADC U242 reads 133 ± 7 |
| E12 | U241 A=4095, B=0 | U242 reads 71 ± 7 |
| E13 | U241 A=0, B=4095 | U242 reads 71 ± 7 |
| E14 | U241 A=4095, B=4095 | U242 reads 10 ± 7 |
| E15 | 8-bit DAC U244 = 10, 240 | U242 reads 10, 240 ± 7 |
| E80 | `SEC_PCLR` low/high | read back through the Xilinx |
| E213–E218 | RS-232 overrun, framing, parity, UART overrun | — |
| E220–E223 | Front-panel UART overrun/framing/parity; front-panel firmware buffer overrun | — |

`*TST?` runs a subset (those not disturbing the output/interface) and returns 0 or the first failing code.

### Front panel (User's Guide 9018-01126, ch. 5)

**Annunciators:** CV, CC, Unr, Dis, OCP, Prot, Cal, Shift, Rmt, Addr, Err, SRQ.

**Keys:**
- System: Shift (blue), Local, Address, Recall; shifted Error and Save.
- Function: Meter, Voltage, Current, Output, Protect, Output On/Off, scroll ▲/▼; shifted Input, OV, Cal, Prot Clr, OCP.
- Entry: 0–9, `.`, `−`, Backspace, Clear Entry, Enter, Enter Number, ▲/▼ (value), ◄/► (digit).
- RPG knob.
- **Service chords:** "0"+"9" simultaneously → `EEINIT <model>` menu (model init, `ROMUPD`, `FAN:MODE`, `FAN:SPEED`, `NO-PROTECT`). The key model must support simultaneous presses.

**Menus to exercise:**
- Address: ADDRESS, INTF, BAUDRATE, PARITY, FLOW, LANG.
- Output: *RST, PON:STATE, RI, DFI, DFI:SOUR, PORT, DIGIO, RELAY, REL:POL, PROT:DLY.
- Protect: OC OT OV RI FS.
- Input: CURR:RANGE, CURR:DET.
- Meter: V/A, MAX/MIN/HIGH/LOW/RMS (66332A).

**Front-panel metering:** 2048 readings at 46.8 µs ≈ 100 ms per update.

### Interfaces and measurement (Programming Guide 9018-01225)

**RS-232:**
- 300 … 9600 baud; 1 start + 1 stop bit; 7 data bits with EVEN/ODD/MARK/SPACE parity, or 8 data bits with NONE.
- Flow control: XON/XOFF, RTS/CTS, DTR/DSR or NONE (holdoff: ≤5 characters sent, ≥15 accepted).
- Selecting RS-232 disables GPIB. Responses end in CR/LF. A Break acts like GPIB device clear.

**Digitizer:**
- `*RST` sample period 15.6 µs (2048 points ≈ 32 ms); TINT rounded to 15.6 µs steps.
- At most 4096 points total (trigger count × points).
- Pre/post-trigger offset.
- Acquisition trigger (`TRIG:SEQ2`) on voltage/current level, slope and hysteresis. The emulator must feed samples at this rate in emulated time.

**Also needed:** the status model (Operation/Questionable groups, SRQ) and the RI/DFI and digital I/O port (FLT/INH, 3-bit DIGIO).

## Known facts from the firmware work

- `.cinit` at startup (66332A: 304 records; 663xB: 301). On the 663xB, RAM code is copied from `0xD2C9..0xD448` to `0x87FE00`.
- Serial port 0 and Timer 1 register use, the RAM-resident sequencer (triples, delays, type-1 DRR0 capture to `0x8805B0`), and commands `0xC1`/`0xC2` (DACs), `0xCC` (status/option probe: active-low presence in bit 2), CF latch: all in `OUTPUT_HANDLING.md`.
- The NVRAM layout, CONFIG word (AUTO = bit 10 in the patched images) and the lock/write/checksum routines are known (`CALIBRATION_EXPORT.md`, `getnvram.py`); `nvram_1.bin`/`nvram_2.bin` are real dumps.
- Firmware-side panel routines are identified (`FUN_488A` keypad editor, display task, annunciator word incl. `0x100` Prot overlay, knob `FUN_5FCB`). They run on the DSP and exchange data with the front-panel µP over the UART.
- `EmulateA0203/A0204` (Ghidra p-code) define the expected behaviour of the patched routines; they serve as regression references.

## Remaining unknowns

- Memory addresses of the TMS9914A, the TL16C552 (both UARTs and its parallel port) and the GAL-decoded ports, including which path reads S201. Confirm the mappings in both ROM families rather than assuming them from the shared PCB.
- The exact use of the AD7524 and whether U242 is a SAR built from it; the EEPROM part type.
- The **SP0 frame protocol to the Xilinx**: command/address encoding for each DAC, ADC, MUX channel, EEPROM and status/control bit; ADC streaming for the digitizer.
- The **front-panel UART protocol**: display text/annunciator messages, key/RPG codes, keep-alives, error handling.
- The Option 760 relay drive path from the firmware-controlled latch to J210 and the meaning of the remaining `0xCC` status bits.
- Fan/temperature behaviour inside the Xilinx (only observable effects matter).

## Phases

### Phase 0 — Hardware discovery (static, both ROMs, guided by the manuals)
- `hw-memory-map`: classify every external address (`.cinit` pointers, DP pages outside ROM/RAM). Locate the GPIB chip, the dual UART (two channels: RS-232 and front panel; RI/DFI lines), the GAL-decoded ports and the S201 switch read. Output `emulator/docs/memory_map.md`.
- `hw-irq-map`: vectors and handlers for INTx/timer/serial/DMA; the RTOS tick source.
- `hw-sp0-protocol`: full Xilinx frame protocol on SP0: per-device commands (U241, U244, 16-bit ADC + MUX, U242 channels, EEPROM read/write, status inputs, `OV_SCR*`, `PM_Inhibit`, `SEC_PCLR`, relay drive). Use the self-test code (E11–E15, E80) and the calibration routines as anchors.
- `hw-gpib-uart`: confirm the TMS9914A and TL16C552 register maps against the firmware accesses (base addresses, register stride on the C32 bus, interrupt lines); RS-232 line-control usage (parity, flow, Break); use of the TL16C552 parallel port.
- `hw-panel-protocol`: reverse the DSP ↔ front-panel 87C196 message protocol from the firmware side: display characters (14-segment + DP/comma), annunciator bits, key codes for the 4 × 8 matrix, RPG codes and the E220–E223 handling.
- `hw-eeprom`: EEPROM addressing via the Xilinx; map `nvram_*.bin` and the checksum areas behind E1–E5.
- `hw-digitizer`: 16-bit ADC sample streaming over SP0/DMA, the 15.6 µs base period, buffer handling, 66332A `Imon_P` combination.
- `hw-relay760`: correlate the firmware's relay latch writes with J210 pins and verify the active-low `0xCC` presence bit with and without A6. Use the A2 photos to locate J210 and the A6 schematic to identify signals at J610; do not infer the driver from connector placement.
- `hw-new-docs`: use the now-available 66332A A2 top and bottom views to plan continuity checks for the isolation boundary, J210/J211 and EEPROM. Fold in A2/A3 schematics or bench measurements as they become available.

### Phase 1 — MAME skeleton
- `mame-setup`: pin a MAME version; `emulator/build.sh` builds a driver-only subtarget.
- `mame-driver`: machine configurations `hp66332a`, `hp6632b`, `hp6633b`, `hp6634b`, with stock/patched ROM selection. Share the A2 device model: C32 at 40 MHz, 16-bit ROM, 32K×16 SRAM, MAME's `TMS9914` and `PC16552D`, and C32 peripherals. Use the addresses verified in `hw-gpib-uart` and attach the S201 config input to the read path found in `hw-memory-map`.
- `boot-idle`: boot to the RTOS idle loop with stubbed devices; log every unmapped access and SP0 frame.

### Phase 2 — Core peripherals and secondary side
- `periph-timers-irq`: verify/extend MAME's C32 timers, serial port 0 and DMA.
- `sec-xilinx`: secondary-side device on SP0: DAC registers, ADC/MUX replies, status bits, control outputs.
- `periph-eeprom`: EEPROM behind the Xilinx, loading/saving `nvram_*.bin`.
- `selftest-pass`: E1–E15 and E80 pass with the expected ADC counts. The ERR annunciator stays off; `*TST?` returns 0.

### Phase 3 — SCPI
- `scpi-gpib`: TCP bridge on MAME's `TMS9914` usable from pyvisa (talk/listen, SRQ, device clear).
- `scpi-serial`: `PC16552D` channel for RS-232 to pty/TCP, with parity, flow control and Break.
- `scpi-smoke`:
  - `*IDN?` reports the right revision for all four images;
  - `VOLT`, `CURR`, `MEAS:VOLT?`, `OUTP:REL:POL`, `SYST:ERR?` and the status registers work;
  - the `getnvram.py` dump matches the loaded EEPROM.

### Phase 4 — Analog behavioural model
- `analog-model`:
  - DAC codes → CV_Prog/CC_Prog → output, with CV/CC/CCN/UNR and the status lines;
  - Vmon/Imon scaling per model;
  - readback through the 16-bit ADC.
- `analog-load`: open, R, constant current, short, external voltage source (for sinking/CCN), changeable at runtime.
- `analog-relay760`: Option 760 present/absent, relay state, output and sense reversal, relay delay.
- `analog-protection`: OV (SCR, `OV_Detect*`), OC, OT (temperatures), RI, FS (fuse channel) and `PM_Inhibit`; fault injection.
- `analog-digitizer`: sample streams at the programmed TINT; waveform injection (steps, pulses) for MAX/MIN/HIGH/LOW/RMS and acquisition triggers; 66332A `Imon_P`.

### Phase 5 — Front panel (terminal)
- `panel-device`: emulate the front-panel 87C196 at its UART protocol: receive display/annunciator updates; send key, chord and RPG events.
- `panel-mcu-dump` (optional, needs hardware): read the 87C196KC OTP (U-MULTI 5080-2517). If it is readable, add a minimal 87C196KC device to MAME (UART, ports, timers), run the real panel firmware, and keep `panel-device` as the fallback and the protocol reference.
- `panel-terminal-ui`: curses UI:
  - 14-character display and annunciator row;
  - key bindings for every key, including Shift, simultaneous "0"+"9", and the knob as +/− with acceleration;
  - analog state (Vout, Iout, mode, relay, load) and recent SCPI traffic.
- `panel-keys-doc`: documented key table.

### Phase 6 — Debugging, regression, docs
- `dbg-symbols`: Ghidra symbols/comments (both ROMs) plus the patch `symbols.json` in MAME debugger format.
- `dbg-tracing`: Lua traces for SP0 frames (decoded per Xilinx device), front-panel UART messages, EEPROM writes, SCPI parser entry/exit, RTOS task switches.
- `regression-suite`: headless scenarios against the stock and patched images:
  - self-test;
  - the front-panel examples from the User's Guide ch. 5;
  - the key cases from `EmulateA0203/A0204` and the bench plan in `OUTPUT_HANDLING.md` (signed `VOLT`, AUTO/manual, panel limits, save/recall).
- `docs-emulator`: `emulator/README.md` (build, run, key table, model limits) and a link from the main `README.md`.

## Limitations (accepted)

- The analog side is behavioural: no loop dynamics, noise, thermal drift or exact settling/relay timing.
- The front panel and the Xilinx are modelled from the DSP's side of their protocols. The 87C196 panel firmware (unless dumped, see `panel-mcu-dump`) and the Xilinx bitstream are not executed, so bugs inside them cannot be reproduced.
- The A2/A3 schematics are not in the service manual (only A1 and A6 are). The A2 and A3 chip identities are known from the photos, but their wiring and addresses are inferred from the firmware.
- Not real-time: timeouts run in emulated time.
- Passing emulation does not replace bench qualification of patched images.

## Notes

- Sources:
  - `docs/663x Service Manual_9018-01125.pdf`: ch. 3 self-test and service chords; ch. 4 block diagrams; ch. 5–6 parts and A1/A6 schematics.
  - `docs/663x Users Guide_9018-01126.pdf`: ch. 5 front panel.
  - `docs/663x Programming Guide_9018-01225.pdf`: interfaces, measurements, status.
  - `docs/6634B_pcb_cpu_top.png`: A2 chip markings. [66332A A2 top](docs/66332A_pcb_cpu_top.webp) and [66332A A2 bottom](docs/66332A_pcb_cpu_bottom.webp): shared PCB, component fit and underside routing landmarks. `docs/HP6632BfrontPanelInside10.jpg`, `docs/20240321_195502745_iOS.jpg`: A3 front panel. `docs/66332A_pcb_main_*.jpg`, `docs/6634B_pcb_main_*.png`: A1 main board, top and bottom.
- The MAME TMS3203x core is BSD-3; MAME overall is GPL-2+. Choose a compatible licence for the driver. ROM images are not distributed (same policy as `WHAT_TO_PUBLISH.md`).
- Inputs that would still reduce risk:
  - A2/A3 schematics or targeted continuity measurements for the SP0 isolation, relay drive and front-panel links;
  - a dump of the XC1736E configuration PROM (U243), of the EEPROM chip and of the front-panel 87C196KC OTP;
  - logic-analyser captures of SP0 (DSP ↔ opto-isolators) and of the front-panel UART (W11 cable).
- The existing build/verify tooling stays unchanged; the emulator is additive.
