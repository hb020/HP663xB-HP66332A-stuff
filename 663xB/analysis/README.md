# Keysight 6632B / 6633B / 6634B: signed voltage, firmware A.02.04

> **Generated files.** This document links to files that are not distributed. They exist only after you regenerate them: the Ghidra project (`../HP663xB.gpr`/`.rep`), the exports in this directory (`firmware.asm`, `firmware.pseudo.c`, `fallback.pcode`, `functions.tsv`, `strings.tsv`, `diagnostics.tsv`), [`../patch/build/`](../patch/build) and [`../patch/verify/results/`](../patch/verify/results). See [Rebuild and verify](#rebuild-and-verify) and [Inspect the stock firmware](#inspect-the-stock-firmware).

[663xB-A.02.04.BIN](../663xB-A.02.04.BIN) is an offline proof of concept built
from [663xB-A.01.04.BIN](../663xB-A.01.04.BIN), not from the 66332A image.
**It has not been flashed or tested on an instrument.** Both files are
262,144 bytes (65,536 little-endian TMS320C32 words).

| Image | SHA-256 |
|---|---|
| Stock A.01.04 | `eefbbe4ecf28d7a29a3163ecee0d6e9eb8c7fc9f5c9f36582c762cecadb52c10` |
| Patched A.02.04 | `278d6a6cebcb7705439892dec7c2eb40908a12daa3ffd83499b418fc3bee132c` |

## What changes

The signed-voltage behavior below applies only in AUTO mode (`OUTP:REL:POL AUTO`, stored in NVRAM CONFIG bit 10). `OUTP:REL:POL NORM`/`REV` (the default manual mode) keeps every stock behavior; see [relay polarity mode](../../README.md#relay-polarity-mode-outprelpol-normrevauto).

| With Relay Option 760, AUTO mode | A.02.04 behavior |
|---|---|
| SCPI `VOLT -5`, followed by `VOLT?` | Programs a magnitude of 5 V, requests REV and queries as -5 V. Zero and positive values request NORM. |
| `VOLT MIN`, `VOLT MAX`, `VOLT? MIN`, `VOLT? MAX` | The endpoints are the negative and positive **stock model limit**, not a shared 20 V limit. Out-of-range inputs use the original range check and leave the setpoint and polarity untouched. |
| `VOLT:TRIG -3` | Stages a magnitude of 3 V and the negative sign. `VOLT:TRIG?` reports -3; the relay request does not change until the armed trigger applies it. |
| `*SAV` / `*RCL` | Preserves both queried signs in the native 16-word record. For example, saving `VOLT +5` and `VOLT:TRIG -3` restores +5 and -3, with no pending or armed trigger. |
| Front-panel voltage | The voltage getter supplies the signed setpoint and negative minimum to the editor so knob/arrow steps can cross zero. The initial minimum stays zero until the getter has run. |
| Scalar voltage and current readback (SCPI and front-panel meter) | DC changes sign in **applied** REV, not when REV is merely requested. MAX/MIN and HIGH/LOW exchange sources before negation. Errors and no-data sentinels are preserved. |

With or without Option 760, the Protect menu offers [front-panel voltage limits](../../README.md#front-panel-voltage-limits). These affect only the VOLT keypad, arrows and knob; they do not trip protection or restrict remote programming.

Without Option 760 the SCPI voltage setters and queries delegate to their stock B handlers.
The extra option probe is not timing-neutral. The 6632B/6633B/6634B do not
support buffered `FETC:VOLT?` or `FETC:CURR?`; the 66332A acquisition-tag change does not
apply here. RMS, arrays, current settings, the `CC+`/`CC-` status bits, OVP,
calibration and COMP `VSET` are not patched. The normal revision string becomes `A.02.04` and COMP `ROM?`
returns `A02 A04`; the separate `F.07` string is unchanged.

## Why this is a B-specific port

Addresses below are DSP **word** addresses. See the [stock listing](firmware.asm),
[Ghidra pseudocode](firmware.pseudo.c), [patch source](../patch/signed_voltage.s)
and [complete hook/diff log](../patch/build/patch_log.txt).

- Stock `*OPT?` dispatches through `0x1969` to `0x0771` and formats the
  configuration word `0x88043D` as decimal. This is **not** the hardware
  presence predicate. The latter (`0x3F97`) calls `0x3F7D`, which uses the
  serial `0xCC` template, and returns `((status >> 2) ^ 1) & 1`. The stock
  relay-polarity setter calls the same predicate at `0x5B80`.
- Programmed polarity is bit 23 of `0x881B1F`. The stock sequencer compares
  it with the applied polarity at `0x881A0F` (`0x5C85`); the relay action
  updates the latter at `0x5DC8`. The patch requests polarity and magnitude
  together under the stock interrupt mask; it does not drive relay pins or
  replace the sequencer. The B voltage setter at `0x680A` still performs its
  range check and posts both original events.
- `VSET` / `VTRIG` are `0x881B10` / `0x881B11`. The B voltage pending word
  is `0x881CDA`. Stock readers test for nonzero; stock reset/apply clear it.
  Values `5` (NORM) and `7` (REV) distinguish signed requests from the legacy
  `1`. All three calls to the stock trigger apply routine `0x77CD` are
  intercepted.
- The current setpoint (`ISET`, `0x881B12`) is **not** hooked: it stays a
  positive limit. The current-DAC routine `0x5CD7` programs the limit DAC
  from `ISET` and the negative-current DAC from `max(0, @0x44E - ISET)`, both
  from the magnitude, and relay reversal never reprograms them.
- The scalar current handlers (DC `0x523D`, HIGH `0x5292`, LOW `0x52BC`,
  MAX `0x52E6`, MIN `0x5310`; ACDC `0x5268` is untouched) are reached through
  their SCPI descriptors at `0x2144`, `0x2126`, `0x2117`, `0x2108` and `0x20F9`;
  the `sv_imeas_*` stubs call them and apply the same sign step as voltage.
  The front-panel meter getters are shared by V and I (the acquired channel
  decides), so the I entries of the meter objects (`.cinit` `0xBD26`,
  `0xBD2A`, `0xBD34`, `0xBD3E`, `0xBD48`) point to the same `sv_mtr_*`.
- Save (`0x6209`) snapshots all 16 words under the interrupt mask. Only when
  the staged and immediate polarities differ does it negate trigger word 1 in
  the copy; live pending voltage stays a magnitude. The stock write/checksum
  follows. Recall (`0x61C6`) leaves the trigger idle. The query combines word 1
  with the immediate polarity in word 15; patched recall without the option
  normalizes a marked word to a magnitude. Legacy nonnegative records retain
  their interpretation. Stock firmware does **not** decode the new marker:
  do not rely on a marked slot after downgrading.
- The eight six-word model entries begin at `0x8803F7`. Entry word 4 points
  to the rating block; **rating word 6** supplies `Vmax` at `0x880441`.
  The build checks the entire table. For 6632B / 6633B / 6634B the limits
  are approximately 20.475 / 51.188 / 102.380 V. The fourth distinct limit,
  8.190 V, is also covered. These are nominal endpoints: the stock validator
  retains about 10 ppm tolerance (for example `-20.4751 V` is accepted at a
  nominal `20.475 V` with the option). Additional 6631B and 661xC IDs in the dump
  are not evidence of hardware compatibility with those units.
- Startup applies 301 `.cinit` records at `0xB8B9..0xC57A` (including
  terminator) and copies `0xD2C9..0xD448` to `0x87FE00`. The 66332A base
  `0xD400` would overwrite that RAM-code source. There are also nonzero data
  **after** it. The patch occupies 741 words at `0xE300..0xE5E4` in the
  zero-filled tail starting at `0xE2C7`. Of the 779 changed words, the other
  ones outside that region are the splices, menu pointer, heap ceiling,
  relay-mode hooks and revision characters listed in the build log.
- Relay polarity mode: the `OUTP:REL:POL` setter/query leaf words `0x1F88`/`0x1F8B`
  (stock `0x598B`/`0x5997`) and its response descriptor `0x1F84` point at the
  shared [relay_mode.inc](../../common/relay_mode.inc) routines. The `.cinit` choice
  table for `0x880103` (`0xB99B`/`0xB99C`) and the panel RELAY polarity object at
  `0x8819ED` (`0xBF42`/`0xBF43`) get `NORM`/`REV`/`AUTO`, and the COMP `POL`
  calls at `0x0A85`/`0x0A8A` (stock `0x5B7E`) go to `sv_pol_apply`. The AUTO
  flag is bit 10 of the CONFIG word at NVRAM word `0x3F` (RAM `0x880466`),
  written with the stock lock `0x9B47`, pair write `0x2B37`, checksum `0x2B9E`
  and unlock `0x9B7D`.
- The Protect list pointer is at `0x339E`. The VOLT object is at `0x881B5F`;
  the two editor hooks (`0x487C`, `0x4884`) and two knob hooks (`0x6097`,
  `0x60A4`) see the request before the stock directional clamp. The display
  hook (`0x4B0A`) overlays `0x100` without changing the protection word at
  `0x880622`. The common reset hook is at `0x0818`; recall checks the window
  at the existing `0x61C6` hook. The heap ceiling initializer at `0xC205`
  reserves the same [eight RAM words](../../OUTPUT_HANDLING.md#front-panel-voltage-window) as on the A.
- The COMP reply is initialized in RAM (`0x8806DF`) from `0xBEA8`;
  the stock reply was `B01 B01`. The native COMP handler at `0x0AC0`
  follows `0x8800FA` to the new string. The normal revision is a separate
  initializer at `0xBE97` for `0x8806D2`.

## Rebuild and verify

From the **workspace root**, with Python 3.10+:

```sh
python3 663xB/patch/build_a0204.py                 # creates 663xB/patch/build/
# Or, without an assembler, once patch/build/ exists from an earlier toolchain build:
python3 663xB/patch/build_a0204.py --use-cache

# Independent Ghidra verification on a Mac (needs patch/build/; creates patch/verify/results/)
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
python3 663xB/patch/verify/verify_a0204.py
```

The [builder](../patch/build_a0204.py) checks the original digest, resolves the
RAM hooks through this image's initializers, checks old hook values and only
writes the derived image. The assembler defaults to the existing `tic4x-coff`
toolchain under `66332A/tools/`; use `--prefix` or `TIC4X_PREFIX` for another
installation. `--use-cache` checks the [cached blob and source hashes](../patch/build/symbols.json).
Both build paths produced byte-identical images.

The [verification runner](../patch/verify/verify_a0204.py) uses a temporary
Ghidra 12.2 project and settings directory, the existing
[C3x processor module](../../66332A/ghidra/TMS320C3x), and the shared
[listing comparator](../../66332A/patch/verify/compare_listing.py).
Override `GHIDRA_HEADLESS` if Ghidra is not installed through Homebrew.

| Offline check | Result |
|---|---|
| [Ghidra disassembly and hook check](../patch/verify/results/verify_disasm_A0204.txt) | Hook destinations, Protect list, heap ceiling, version strings and patch stack checks passed. |
| [Comparison with GNU objdump and the image](../patch/verify/results/compare_listing_A0204.txt) | 653 instructions and 88 voltage-table/menu data words; 0 mismatches. |
| [Ghidra execution](../patch/verify/results/emulate_A0204.txt) | 398 checks passed, 0 failed, no memory faults. Covers signed programming and measurements, save/recall, panel editing with and without the option and in manual mode, reset, flash expiry across tick wrap, and the `OUTP:REL:POL NORM\|REV\|AUTO` setter, query, panel item, COMP POL entry and CONFIG-bit NVRAM write. |

Emulation runs the real B range check, setters, trigger routine, save and
recall-copy routines, and interrupt restore. The serial status transaction,
interrupt-mask entry, event posting, state I/O and measurement sources are
stubbed. It does **not** establish physical EEPROM behavior, boot acceptance,
relay timing, sense wiring, physical keypad sign entry, or loaded-output
behavior. Do not treat it as bench qualification. Keep the original EEPROM
and dump; hardware validation should start with the output disabled and no
load attached, with polarity confirmed independently before connecting a DUT.

## Inspect the stock firmware

Open [HP663xB.gpr](../HP663xB.gpr) in Ghidra 12.2; keep its `.rep` directory
next to it. This project contains the **stock** image, not the patched one.
For the GUI, the [C3x processor module](../../66332A/ghidra/TMS320C3x) must be
installed as a Ghidra user extension. On a Mac, link or copy it to
`~/Library/ghidra/ghidra_12.2_PUBLIC/Extensions/TMS320C3x`, then restart
Ghidra. If an existing link points to an old location, replace it with
`ln -sfn "$PWD/66332A/ghidra/TMS320C3x" ~/Library/ghidra/ghidra_12.2_PUBLIC/Extensions/TMS320C3x`
(run from the workspace root with Ghidra closed). The verification command above
does not depend on that GUI extension.

The [function index](functions.tsv) gives word addresses, ROM byte offsets and
decompilation status. Ghidra emitted C for 991 of 1,042 functions and
[fallback p-code](fallback.pcode) for all 51 others. As an integrity check, the
SHA-256 over the listing's raw-word column matches the stock image, and all
384 relocated words match their ROM source; this confirms the addressing.
The [string list](strings.tsv) and [82-entry diagnostic catalog](diagnostics.tsv)
are extracted from the B image. These checks do not prove the inferred C types
are correct, or that unclassified `.word` entries are unused.
To recreate the stock project and exports in place, so the links in this
document resolve, run the following from the workspace root. It uses the
[B import and export scripts](../ghidra/scripts) and needs the C3x extension
installed (or `XDG_CONFIG_HOME` set as in the
[top-level README](../../README.md#optional-disassembly-regenerate-the-stock-projects-and-analysis-exports)).
The import fails if `HP663xB` already exists; move the old project aside first.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home   # Homebrew example
headless=${GHIDRA_HEADLESS:-/opt/homebrew/opt/ghidra/libexec/support/analyzeHeadless}
"$headless" "$PWD/663xB" HP663xB \
  -import "$PWD/663xB/663xB-A.01.04.BIN" -loader BinaryLoader \
  -processor TMS320C3x:LE:32:default -noanalysis \
  -scriptPath "$PWD/663xB/ghidra/scripts" -postScript Analyze663xB.java \
  -postScript Export663xB.java "$PWD/663xB/analysis" \
  -postScript Finish663xB.java "$PWD/663xB/analysis"
```
