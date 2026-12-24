# HP 66332A A.01.03 EEPROM

> **Generated files.** This document links to files that are not distributed. They exist only after you regenerate them: the Ghidra project (`../HP66332A.gpr`/`.rep`), the exports in this directory (`firmware.asm`, `firmware.pseudo.c`, `fallback.pcode`, `functions.tsv`, `strings.tsv`, `diagnostics.tsv`) and [`../patch/build/`](../patch/build). See [Reproducing on a Mac](#reproducing-on-a-mac) and [Firmware A.02.03 patch](#firmware-a0203-patch). The saved results in [`../patch/verify/results/`](../patch/verify/results) are included as the reference for comparisons.

Open [HP66332A.gpr](../HP66332A.gpr) in **Ghidra 12.2** (`File > Open Project`), then double-click the imported BIN in the project window. The project already contains the disassembly; a new raw import or a generic auto-analysis pass is not necessary. If Ghidra was open before the processor was installed, restart it. Keep the `.rep` directory next to the `.gpr` marker.

| Output | How to use it |
|---|---|
| [Assembly](firmware.asm) | Search `reset_entry:`, `application_entry:`, or a six-digit DSP word address. Each row has its actual instruction word. `.word` means data **or not yet classified**, not an invalid opcode. `_` marks an instruction executed in a branch delay slot. |
| [Ghidra pseudocode](firmware.pseudo.c) / [function index](functions.tsv) | Search by DSP address or function name. The index gives the byte offset in the supplied BIN, including for RAM-resident functions. |
| [Fallback p-code](fallback.pcode) | Ghidra's intermediate representation for functions that did not finish in the C decompiler. This is not C. |
| [Strings](strings.tsv) / [diagnostic catalog](diagnostics.tsv) | The first lists candidate printable word strings; the second contains actual code-to-message associations used at runtime. |
| [SCPI command traces](../../SCPI.md) | How `*OPT?` is dispatched, which NVRAM word it reports, and how the reply is formatted. |
| [Output and relay handling](../../OUTPUT_HANDLING.md) | How Relay Option 760 presence is probed over the serial link, and how `OUTPut`, COMP, front-panel and sequencer code use it. Also the [A.02.03 patch](../../OUTPUT_HANDLING.md#signed-voltage--relay-polarity-firmware-a0203): in `OUTP:REL:POL AUTO` mode a signed voltage selects the relay polarity when the option is fitted. |

**Coverage:** 35,196 instructions at ROM addresses and 239 at relocated RAM addresses; 1,044 function entries. Ghidra emitted C-like output for 993. For the other 51, the normal pass timed out and the fallback produced normalized p-code for all 51. As an integrity check, the SHA-256 computed over the listing's raw-word column (with the erased tail) matches the supplied image. This confirms that no address was skipped or duplicated; it does not check the accuracy of every inferred instruction or type.

For binary patching, assembler validation, external-memory observations, and a cautious reprogramming workflow, see [ROM_PATCHING.md](../../ROM_PATCHING.md).

## Processor and address map

**TI TMS320C32, executing from external ROM in microprocessor mode.** The opcode family alone identifies C3x, not a particular chip. Two independent data points identify the C32: startup uses the entire 512-word internal RAM at `0x87FE00..0x87FFFF`, and it programs the bus control registers at `0x808060`, `0x808064`, **and** `0x808068`. These match [TI's TMS320C3x User's Guide](https://www.ti.com/lit/ug/spru031f/spru031f.pdf), table 2-2 and figures 4-3, 4-6 and 4-10. This does not identify a package or die revision.

The supplied file is **262,144 bytes = 65,536 little-endian 32-bit words**. The DSP addresses words, not bytes: ROM byte offset = DSP word address × 4. For example, the first four bytes `47 8e 00 00` are a pointer to word `0x8E47` (file `+0x2391C`), **not** to byte `0x8E47`. No byte swapping, decompression or ROM lane interleave was needed.

| DSP words, inclusive | Interpretation |
|---|---|
| `000000..00003F` | Vector slots; the reset vector is an address. Several unused vector handlers branch to themselves. |
| `000040..000058` | Startup constants: external RAM bounds, `.cinit` pointer, peripheral base and initial register values. |
| `000059..00B876` | Mixed executable code and data, including command fragments, model strings and dispatch tables. Not one contiguous `.text` section. |
| `00B877..00C506` | 304 initialization records, 2,607 payload words, zero count terminator. |
| `00C507..00D270` | Switch tables, front-panel and diagnostic strings, numeric data. |
| `00D271..00D3F0` | ROM load image for 384 words of on-chip code. Disassembled at its **execution** address `87FE00..87FF7F`. |
| `00D3F1..00FFFF` | Erased tail: all `FFFFFFFF`. |
| `880000..8832FF` | External RAM span exercised by the reset memory test. Project data is a reconstruction after `.cinit`, not a live RAM dump. |

## Following startup

1. `008E47` disables interrupts (`LDI #0,IE`), clears DP, writes ST and IOF, and configures memory-mapped peripherals. For example, the constants at `000054..000056` are written to the C32's IOSTRB, STRB0 and STRB1 control registers.
2. `008E6D..008E82` fills the external RAM test span with all ones, XORs each word with all ones, and checks for zero. `008E82` sets a failure flag; an actual failure was not observed on hardware.
3. `008E8C..008E98` consumes `[count, destination_word, payload...]` records. A count of zero ends the table. For example, the eight-word record at `00BE29` copies `A.01.03` and its terminator from ROM `00BE2B` to RAM `88069F`. The model string `HP66332A` is at ROM `001101`, referenced by the model-name table at `0013B2`. Other models occur in that table; their presence does not identify the attached hardware.
4. The reset routine sets up the upward-growing stack. At `008EBB` it calls `install_ram_code` (`004DE6`). That routine clears `0x200` words at `87FE00`, then copies `00D271..00D3F0` into the first `0x180` words. The source, exclusive end and destination come from initialized globals `8806AD`, `8806AE` and `8806AC`. The timer-1 vector (`00000A`) points to `87FE00`; TRAP0 (`000020`) points to `87FF2C`, which corresponds to ROM word `00D39D`. These addresses are not missing EEPROM banks.
5. `008EBC` branches, rather than calls, to `application_entry` at `00904A`. Its first calls are to `00289A`, `009E25` and `0028AA`; the original function names are unavailable.

## A traced instrument function: diagnostic text

`006FA0` takes a signed error code from the stack. It loads a table pointer from `881C76`, compares the code with the first word of each two-word record, and returns the second word (a ROM string address) on a match. A record with code `-1` ends the search; on a miss the function returns zero. Its caller, `006FB5`, calls it at `006FC0`; on a zero result it substitutes the fallback string pointer from RAM `881C8D` (`006FC4..006FC6`). The table is not guessed from neighboring strings: `.cinit` record `00BFF8` copies 166 words to `881BD0`: **82 pairs plus the sentinel pair**.

| Code | String word address | Meaning |
|---:|---:|---|
| `0` | `00C8C0` | No error |
| `-113` | `00C96A` | Undefined header |
| `3` | `00CCB1` | Non-volatile RAM CAL section checksum failed |

These are diagnostic definitions, **not faults reported by the instrument**. Similarly, SCPI-like text and references to calibration data do not establish that the dump includes this unit's individual calibration coefficients.

## Method and limits

The [processor module](../ghidra/TMS320C3x) is based on [unlace at `74666c7`](https://github.com/coleleavitt/unlace/tree/74666c7080f3a7a6010397c972538952ed11c331/specs/Ghidra/Processors/TMS320C3x); its license and notice are included. Local adaptations model stack-passed arguments and preserve external IOF reads/writes. For example, `copy_words` loads destination, source and count from `*-AR3(2)`, `*-AR3(3)` and `*-AR3(4)`; its caller pushes those arguments in reverse order. Treating them as register arguments loses the count and pointers.

The analysis follows transfers from vectors, direct calls and known frame prologues, resolves 23 bounds-checked computed switches through their initialized RAM table pointers, and recognizes the delayed return through the saved PC in `R1`. For example, the switch at `000124` indexes ROM table `00C507` through RAM `880062` and has 12 slots. It does **not** mark every word that happens to decode as an instruction. Unresolved indirect entry points, function boundaries and untyped data remain. The C is an interpretation: some signatures and condition flags are approximate, TI extended floats appear as `ti_*` operations, and a successful decompilation is not proof of semantic equivalence. There was no hardware execution or flash write.

### Reproducing on a Mac

Prerequisites: the stock image `66332A/66332A-A.01.03.BIN`, Ghidra **12.2**, and a compatible JDK (JDK 25 was used). You also need the [TMS320C3x processor module](../ghidra/TMS320C3x) installed as a Ghidra **user** extension: a link or copy at `~/Library/ghidra/ghidra_12.2_PUBLIC/Extensions/TMS320C3x`. Alternatively, point `XDG_CONFIG_HOME` at a private settings directory, as in the [top-level README](../../README.md#optional-disassembly-regenerate-the-stock-projects-and-analysis-exports). No system Ghidra files need to change. Restart a running Ghidra GUI after installing the extension. The headless scripts are in [ghidra/scripts](../ghidra/scripts).

From the **workspace root**, the following command recreates the project `66332A/HP66332A.gpr`/`.rep` and the six exports in `66332A/analysis/`, so the links in this document resolve. The import fails if `HP66332A` already exists; move the old project aside first.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home   # Homebrew example
headless=${GHIDRA_HEADLESS:-/opt/homebrew/opt/ghidra/libexec/support/analyzeHeadless}
"$headless" "$PWD/66332A" HP66332A -import "$PWD/66332A/66332A-A.01.03.BIN" \
  -loader BinaryLoader -processor TMS320C3x:LE:32:default -noanalysis \
  -scriptPath "$PWD/66332A/ghidra/scripts" -postScript Analyze66332.java \
  -postScript Check66332.java -postScript Export66332.java "$PWD/66332A/analysis" \
  -postScript Finish66332.java "$PWD/66332A/analysis"
```

`Export` must run before `Finish`, because `Finish` reads the new `functions.tsv`.

Original SHA-256: `187d6ec1519be3da28678c3fdec4fd9eba6dbb97b11d05023873309e495fc82f`.

### Firmware A.02.03 patch

[`../patch/`](../patch) builds [`66332A-A.02.03.BIN`](../66332A-A.02.03.BIN) from the original image. With Relay Option 760 fitted and `OUTP:REL:POL AUTO` selected (stored in CONFIG bit 10, see [relay_mode.inc](../../common/relay_mode.inc)), the sign of the programmed voltage selects the relay polarity; in manual mode (`NORM`/`REV`) or without the option, behaviour is unchanged. The patched image was never programmed into a device.

| Path | Content |
|---|---|
| [patch/signed_voltage.s](../patch/signed_voltage.s) | TMS320C3x source of the added code |
| [patch/build_a0203.py](../patch/build_a0203.py) | Build and splice script with assertions. It needs GNU binutils `tic4x-coff`; `--use-cache` reuses the saved blob in [patch/build](../patch/build) |
| [patch/verify](../patch/verify) | Ghidra headless disassembly verifier and emulation harness, objdump cross-check, saved results |

[`patch/build/`](../patch/build) is created by the first builder run with the `tic4x-coff` toolchain. It holds the code blob, objdump listing, `symbols.json` and `patch_log.txt`; only after that run is `--use-cache` available. [`patch/verify/results/`](../patch/verify/results) is created by the verification commands in [OUTPUT_HANDLING.md](../../OUTPUT_HANDLING.md#building), which need `patch/build/symbols.json`.

Buffered scalar voltage and current readings retain their acquisition sign; mixed-polarity sweeps return error 603. Save/recall preserves the queried trigger sign without re-arming. The Protect menu adds [volatile front-panel voltage limits](../../README.md#front-panel-voltage-limits), also available without Option 760. See [behavior and saved-state compatibility](../../OUTPUT_HANDLING.md#behaviour) and the [build and verification results](../../OUTPUT_HANDLING.md#building). Patched SHA-256: `b3a0c2c5c08ea776cf616d1c1e2448774635f5c50ec90aa7537a307e4891dbc2`.
