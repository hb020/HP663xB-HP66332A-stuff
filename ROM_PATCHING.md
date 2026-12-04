# HP 66332A A.01.03 ROM patching and reprogramming notes

This note records the firmware-image findings and the proposed workflow for
modifying and reprogramming the HP/Keysight 66332A firmware. It is based on
static analysis of the supplied image. No patched firmware has been booted on
an instrument.

## Recommendation

For small changes, patch the binary image using TMS320C32 assembly, not the
Ghidra C-like decompilation. The decompiled output is an analysis aid, not
rebuildable vendor source. Preserve the original image, build a patched copy,
verify every changed word, and program a separate replacement chip with an
external programmer.

Before programming hardware, identify the memory chip(s) from their markings
and determine the board's physical memory organization and programming
requirements. The firmware configures a 16-bit external ROM bus, but that
alone does not establish whether the board uses one x16 device or a pair of
x8 devices.

## Image and processor facts

- The supplied image is 262,144 bytes: 65,536 little-endian 32-bit words.
- The processor is a TI TMS320C32. ROM byte offset equals DSP word address
  times four; the image does not need byte swapping or lane interleaving to
  interpret the supplied dump.
- The reset vector points to DSP word `0x8E47` (file offset `0x2391C`).
- Original image SHA-256:
  `187d6ec1519be3da28678c3fdec4fd9eba6dbb97b11d05023873309e495fc82f`
- Firmware identification strings include `HP66332A` and revision `A.01.03`.
- ROM words `0xD3F1..0xFFFF` are erased (`0xFFFFFFFF`), providing 11,279
  erased words. No direct branch/call targets into this range were found.
  Three initialized data values happen to lie in the range; they are numeric
  constants or the end address of the relocated RAM-code image, not discovered
  code references. Treat erased space as a possible code cave only after
  checking the exact patch and any indirect references it may affect.
- Startup copies the 384-word image at ROM `0xD271..0xD3F0` to internal RAM
  `0x87FE00..0x87FF7F`. Code in that block must be assembled for its execution
  address and kept within the 512-word internal RAM.
- Startup initializes external RAM using 304 records containing
  `[count, destination_word, payload...]`; 2,607 payload words are copied.
  Do not change record lengths or table termination when modifying this data.
- The original EEPROM file has not been modified.

For more processor, startup, memory-map, and Ghidra-project details, see
[README.md](README.md).

## What `ROMUPD` and `EEINIT` do

The strings `ROMUPD` and `EEINIT` occur among calibration/front-panel menu
strings. Their initialized menu records are at ROM words `0x33D5..0x33DC`:

- `ROMUPD` references handlers `0x2D0F` and `0x2D1E`.
- `EEINIT` references handlers `0x2CCB` and `0x2CDA`.
- The `0x2D1E` handler calls `0x2D2B`, which checks the non-volatile-memory
  state and calls `FUN_00002bf0` with mode argument `1`; the `EEINIT` path
  reaches `FUN_00002CE7` and passes mode argument `2`. Their guarded reset
  branches call `reset_entry`; the guard can fail.
- `FUN_00002bf0` checks and/or initializes non-volatile RAM sections. The
  diagnostic catalog names RDO, CONFIG, CAL, STATE, and RST section checksum
  failures.

This traced path is an NVRAM/calibration operation, not evidence of firmware
ROM programming. The examined reset routine writes the C32 bus-control
registers, but no ROM self-programming routine was identified. Therefore plan
on using an external programmer. Do not run `EEINIT` as part of testing: it is
an NVRAM initialization action and may erase instrument settings or
calibration-related data.

## ROM integrity/checksum observations

The diagnostic catalog includes RAM, DAC/IDAC, OVDAC, and digital-I/O
self-tests, but no ROM checksum diagnostic was identified. Summing loops found
in the firmware operate on non-volatile RAM records or parse text, rather than
walking the ROM image.

Common checksum calculations were tested on the whole image and on the
non-erased range through word `0xD3F0`. None of their results occurs as a
word in the ROM:

```text
whole: sum32=025ccfdd sum16=8c3b sum8=0409 xor32=98bcc871 crc32=411c4a15
used 0000..D3F0: sum32=025cfbec sum16=e459 sum8=7845 xor32=6743378e crc32=bd52dce4
```

This is static evidence, not proof that no integrity check exists in
unclassified code or external hardware. Do not assume a patch is accepted
until a controlled hardware boot test has confirmed it.

## External memory bus

At reset, the firmware writes:

```text
IOSTRB = 0x00001268
STRB0  = 0x00671248
STRB1  = 0x00051208
```

The STRB0 value decodes using TI's TMS320C3x register description as a
16-bit physical memory width, 32-bit data type, two internal wait states,
and no external-ready wait. The bus is switched to this configuration during
startup; ensure a replacement memory device is electrically compatible and
not slower than the bus timing permits.

The register setting describes the DSP bus width, not the board's chip count.
Inspect the hardware before choosing a replacement part or deciding whether
two x8 ROM reads must be combined/interleaved.

## Assembly and patching workflow

1. **Preserve and identify the original.**
   - Keep `66332A-A.01.03.BIN` read-only and record its SHA-256.
   - Read the original chip with a suitable programmer and compare its dump
     with the supplied image before modifying anything.
   - Identify the chip marking, package, voltage, capacity, bus width, and
     speed grade. Select the programmer profile only after identifying the
     actual part.
2. **Choose a safe hook.**
   - Prefer a function-entry instruction that can be displaced and executed
     from the added code, such as a simple `PUSH AR3`, rather than replacing
     a branch or an instruction that sets flags.
   - Do not overwrite branch delay slots (marked `_` in the listing), the
     instructions in a delayed branch's execution window, a branch target,
     or an instruction in a repeat block.
   - Check callers and indirect references, not just nearby disassembly.
3. **Assemble and link for DSP word addresses.**
   - GNU binutils 2.47 was built in `/tmp` for target `tic4x-coff`; the
     assembler accepts `-mcpu=32`.
   - Use a linker script to place the hook and cave at the intended DSP
     word addresses. Keep the `.hook`/`.text` output as raw instruction words
     and account for the image's little-endian word representation.
   - For relocatable code, use labels for relative branches. Use an absolute
     branch form such as `br` when appropriate, and verify its raw word and
     target independently.
4. **Splice into a copy with assertions.**
   - Check the input hash before patching.
   - Check every old word against its expected original value before
     replacing it; for an erased code cave, require `0xFFFFFFFF`.
   - Write a new output file. Never patch the original in place.
5. **Verify the binary.**
   - Compare original and patched files and confirm that only the intended
     word ranges changed.
   - Disassemble the hook, cave, and return site with an independent
     disassembler.
   - Import the patched image into a separate Ghidra project and inspect
     control flow, delay slots, stack use, and any affected data references.
   - Keep a patch log with original hash, patched hash, addresses, old/new
     words, tool versions, and the verification results.
6. **Program and test cautiously.**
   - Program and verify a separate, compatible device. Retain the original
     chip for rollback.
   - First power-up should be controlled, with the output disconnected or
     connected to a suitable dummy load. Check startup, identity query,
     self-test, and error queue before applying a load.
   - Errors 1–5 in the recovered catalog are NVRAM section checksum errors;
     investigate them before proceeding. Do not use `EEINIT` as a casual
     recovery step.

## Assembler validation and caveats

### GNU binutils `tic4x`

Binutils 2.47's `tic4x` disassembler decoded the ROM region around
`0x2D0F` consistently with the Ghidra listing. A round-trip of 28,727
non-branch decoded instructions had no assembler errors and one word
mismatch: the source spelling `STI R0,*+AR0(0)` assembled to `0x1540C000`
instead of the ROM word `0x15400000`. These encode equivalent zero-offset
addressing forms, but compare raw words when validating patches.

**Important:** using a numeric target with a relative branch can silently
produce the wrong destination. In the test, `bu 0x2d0f` at `0xD400` generated
`0x6A002D0F`, which is a relative displacement, not a branch to word `0x2D0F`.
A far relative displacement was also truncated without an error. Use labels
for relative branch targets, and independently verify the assembled word and
calculated target. Do not infer correctness from linker success or
`objdump`'s symbolic labels for linked COFF output.

Label-based relative branches were checked:

```text
    2ceb:  6a050004  beq 2cf0 <target>
    2cec:  6a260001  bned 2cf0 <target>
```

### Ghidra assembler limitation

The installed TMS320C3x Ghidra assembler was tested on 731 distinct
instruction shapes:

```text
ROUNDTRIP shapes=731 match=702 differ=29 error=0
```

The 29 mismatches were fixed-bit encoding issues in register stack operations
and register-form `RPTS`, including `PUSH`, `POP`, `PUSHF`, and `POPF`.
For example:

```text
PUSH AR3: ROM 0f2b0000, Ghidra assembler 0f0b0000
RPTS R1:  ROM 139b0001, Ghidra assembler 13800001
```

The decoder can accept and display these bad words, so successful
disassembly is not sufficient validation. Avoid Ghidra's Patch Instruction
for the affected forms until the processor module is corrected and the
round-trip test passes.

### Calling convention and execution details

- The stack grows upward. Arguments are stack-passed, pushed in reverse
  order, and commonly removed by the caller after a call. Return values use
  `R0`.
- Common function prologues save `AR3`, copy `SP` into it, and access
  arguments through the frame. Preserve the registers used by the
  surrounding function and its calling convention.
- The code uses delayed branches and calls; preserve the delay-slot
  instructions and any flag values consumed by following conditional
  branches.
- C32 floating-point representation is not IEEE. Avoid inserting compiled
  host-C floating-point routines or assuming standard IEEE conversions.
- Some code is copied from ROM to internal RAM at startup. If modifying
  relocated code, link for its execution address and update the ROM load
  image without exceeding the internal RAM limit.

## Non-hardware demonstration patch

A temporary patch was assembled and spliced into a copy of the image to test
the toolchain. It moves the original `PUSH AR3` at `0x2D0F` into erased space
at `0xD400`, branches there, then returns to `0x2D10`:

```asm
        .sect   ".hook"           ; linked at DSP word 0x2d0f
        br      cave              ; label-relative branch
        .text                     ; linked at DSP word 0xd400
cave:   push    ar3               ; displaced original instruction
        br      0x2d10            ; absolute branch back
```

The linker script placed `.hook` at `0x2D0F` and `.text` at `0xD400`.
The original word at the hook was required to equal `0x0F2B0000`; cave words
were required to be erased. The patched copy changed 11 bytes, exactly the
three 32-bit instruction words below:

```text
002d0f: 0f2b0000 -> 6000d400
00d400: ffffffff -> 0f2b0000
00d401: ffffffff -> 60002d10
patched sha256 8c8393fca6f44f1bd876c256f9dc419efde9c5db10034ce1ff9e6a19682c7145
```

This was a static control-flow/toolchain demonstration only. It was not
programmed or run on an instrument, and it does not validate any behavioral
change.

A complete feature patch that follows this workflow is firmware **A.02.03**
(signed voltage selects the Relay Option 760 polarity). Its source, build
script, Ghidra verification and results are described in
[OUTPUT_HANDLING.md](OUTPUT_HANDLING.md#signed-voltage--relay-polarity-firmware-a0203).
It was built with GNU binutils 2.43.1 for `tic4x-coff`.

## Limits and remaining checks

- No instrument execution, chip programming, electrical measurement, or
  hardware validation has been performed.
- The exact ROM part number, package, programming voltage, and board-level
  memory wiring remain unknown until the device markings/hardware are
  inspected.
- No ROM checksum or in-system ROM update was identified; absence is based on
  static analysis and is not an absolute proof.
- The Ghidra listing contains unresolved code/data and indirect-entry
  ambiguities. Review each proposed hook and its callers in the saved project.
- Calibration/NVRAM behavior must be preserved; static disassembly cannot
  guarantee that a patch leaves all instrument-specific data untouched.
