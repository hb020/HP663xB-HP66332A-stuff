# Exporting calibration data from Keysight 663xx supplies

This documents readback of the instrument's stored calibration block over
GPIB/SCPI. The command dispatch and block layout were verified in the supplied
66332A A.01.03/A.02.03 and 6632B-family A.01.04/A.02.04 firmware images.
They were not tested on a live instrument.

## Read the CAL block

The diagnostic query is:

```text
DIAG:EEPR? <address>,1,HEX
```

Read addresses **0 through 19**, inclusive, for the 20-word CAL block. Each
address returns one 32-bit EEPROM word, encoded as a response such as `#H...`.
The block includes its checksum in word 0. It is not the whole EEPROM image.

The diagnostic interface exposes 131 logical words on the 66332A
(`0x00`–`0x82`) and 132 on the 663xB family (`0x00`–`0x83`). The difference
is an extra RDO word on the 663xB, which shifts later addresses by one. These
are firmware-visible word counts, not a measurement of physical EEPROM
capacity. The per-address meanings and unresolved fields are listed in
[getnvram.py](getnvram.py).

Before writing either export format, `getnvram.py` checks all five sections:

| Section | 66332A words | 663xB words |
|---|---|---|
| CAL | `0x00`–`0x13` | `0x00`–`0x13` |
| RDO | `0x14`–`0x2A` | `0x14`–`0x2B` |
| RST | `0x2B`–`0x3B` | `0x2C`–`0x3C` |
| CONFIG | `0x3C`–`0x41` | `0x3D`–`0x42` |
| STATE | `0x42`–`0x82` | `0x43`–`0x83` |

Each section's first word is the 32-bit one's complement of the sum of its
remaining words. The single STATE checksum covers all four saved states.
Any mismatches are reported, and no backup is written or overwritten.
These additive checksums cannot detect every possible corruption.

### Relay-mode investigation: stock CONFIG word audit

The second CONFIG payload word is logical word `0x3E` (decimal `062`,
66332A A.01.03, RAM `0x880422`) or `0x3F` (decimal `063`, 663xB A.01.04,
RAM `0x880466`). All ROM and RAM addresses below are DSP word addresses.
See the [A listing](66332A/analysis/firmware.asm) and
[B listing](663xB/analysis/firmware.asm).

| Bits | A.01.03 | A.01.04 | Meaning of the classification |
|---|---|---|---|
| 0–9 | `used` | `used` | Stock code interprets or sets these fields; the exact purpose of bit 9 is unconfirmed. |
| 10–31, individually | `unsure` | `unsure` | No field use found. None is proven `unused` or reserved for extensions. |

The audit decoded both complete ROM images, including unclassified words,
and followed 35 initialized mirror pointers on A and 34 on B. On each ROM,
all 26 direct references to the flag word were accounted for: 21 masked
reads and five operands in read/modify/write paths. Four more indirect field
reads also mask to bits 0–9. Bit-level evaluation of all seven identified
field-store sequences on each ROM showed that each of bits 10–31 is
preserved when initially clear or set, with the other input bits
unconstrained. This covers the identified accesses, not every address that
could be synthesized at runtime. No instrument test was performed.

| What can reach the word | A.01.03 / A.01.04 evidence |
|---|---|
| Factory and checksum-recovery defaults | Each six-word model entry, member `+2`, points to a six-word CONFIG template. All nine A entries (`0x8803AE`) select `0x88025E` or `0x880264`; all eight B entries (`0x8803F7`) select `0x880280`. In every case template word 2 is `0x30`. The copy starts at `0x2C54` / `0x2C7B`. |
| Individual stock field reads and read/modify/writes | Flow control uses `0x007` (setter `0x720B` / `0x727C`), inhibit `0x038` (`0x5A21` / `0x5A8B`), digital function `0x040` (`0x6861` / `0x68D2`), COMP PON `0x080` (`0x0A3B` / `0x0A42`), COMP RLYPON `0x100` (`0x0A8B` / `0x0A92`), and the last field `0x200` (`0x7807` / `0x783F`). Each setter masks the old word and updates only its field. The direct references include unclassified instructions, e.g. A `0x5DE9`, `0x6A9F`, `0x784D`: they extract bits 0–2, 7 and 9 respectively, as do B `0x5E53`, `0x6B10`, `0x7885`. |
| Indirection through the mirror base | The native mirror bases are `0x8803E4` / `0x880427`. Indexed accesses to `base+0x3E` / `base+0x3F` in the six setting routines above operate on those same fields. Serial/GPIB, status and power-on configuration writers using `base+0x3D` / `base+0x3E` instead modify the **preceding** word; their two-word EEPROM transfers copy the control word unchanged. Panel acquisition settings address the **following** words, not this one. |
| Other mirror aliases and indexed records | Calibration/rating accesses address CAL or RDO, or pass the RST payload to the 16-word restore path. The power-on path at `0x5E88` / `0x5EF2` selects the RST record or preset zero. The variable slot paths (`0x07FB`, `0x610A`, `0x6197` / `0x0800`, `0x6177`, `0x6204`) use 16-word slots starting at `0x43` / `0x44`, **after** CONFIG. Preset initialization also copies exactly 16 words from RST. Neither the record copy nor the preset flags overlap CONFIG. |
| Whole-section access | Startup loads the image; CONFIG validation sums complete words at `0x2B5F` / `0x2B86`. The checksum writer `0x2B77` / `0x2B9E` stores the complement at the section start. These paths preserve a valid payload; an extension changing it must update the checksum. The section initializer copies the model template rather than assigning separate meanings to high bits. |

Even a bit unused by individual settings is **not** immune to a service operation: the
stock raw EEPROM writer (`0x266F` / `0x2696`) can explicitly replace an
entire addressed word and recompute its checksum. Restoring a raw dump can
therefore replace the bit as well. `EEINIT`/`ROMUPD` can restore factory
defaults, clearing all of bits 10–31. Neither operation interprets the high
bits as individual stock settings. Changing any of these bits also changes
the CONFIG checksum unless another change cancels it. There is
no claim about unrelated ROM revisions, the unused capacity of the physical
chip, or deliberately edited raw images. The dump tool accepts `A.01.03`
and `A.02.03` for the 66332A and `A.01.04` and `A.02.04` for the supported
663xB models (also without the `A.` prefix). It prints each upper CONFIG bit
as a raw `0` or `1` with the `unsure` label, not as manual or AUTO. Binary
exports are unchanged.

**Allocated by the extended firmware.** The 66332A A.02.03 image stores the
`OUTP:REL:POL AUTO` preference in **bit 10** (`AUTO_BIT` in
[relay_mode.inc](common/relay_mode.inc), 1 = AUTO, 0 = manual). It writes the word
with the stock pair writer and recomputes the CONFIG checksum, as COMP
`RLYPON` does. Stock firmware ignores the bit, so after a downgrade the unit
is in stock (manual) behaviour; `EEINIT`/`ROMUPD` or restoring an older raw
dump selects manual mode. Bits 11–31 remain unallocated. For firmware
revisions `A.02.03`/`A.02.04` the dump tool labels this bit as
`OUTP:REL:POL AUTO (extended firmware)` (`RELAY_AUTO_BIT` in
[getnvram.py](getnvram.py), kept equal to `AUTO_BIT` by a unit test); for stock
revisions it stays an unsure raw bit.

Do not treat the first word beyond the dump as a spare word. The stock
diagnostic bounds checks are at `0x265E` / `0x2685`; those checks describe
the **logical** image, not which serial EEPROM addresses are physically
distinct. The [HP service manual, chapter 4](https://archive.org/details/hp_5962-8119)
identifies an EEPROM on the A2 interface board but does not give a spare
address in its description of that device. The other CONFIG payload words
are not padding: they contain packed interface/status settings, a sample
count, a sample interval and a calibration passcode. For example, on A the
count is compared as a whole word (`0x3225`) and the interval as a float
(`0x31E7`); setting a high bit in either is not a storage workaround.

### Export formats and usage

The Markdown export identifies each word's type and decodes TI C3x
floating-point and signed integer values. Packed words show named fields and
their numeric values; individual unidentified bits are marked "unsure".
RDO word `0x17` is decoded using the model-profile selector table from the
matching ROM family; unlisted values are identified as unknown selectors.
Checksums and words whose type is unsure remain in hexadecimal. The original
raw values are always retained. The export can include the stored calibration
passcode, so protect the file accordingly.

The firmware only permits this diagnostic read when calibration mode is
enabled. Check the existing state first. If it is already enabled, stop and
confirm that no calibration session is in progress rather than changing
someone else's state. Enabling calibration may require the instrument's
passcode; obtain it from the instrument owner or service procedure. Do not
save the passcode in this file or in source control.

From the workspace root, run `python3 getnvram.py gpib_address [calibration_passcode]`, 
replacing `gpib_address` with the instrument's address on the bus, and the 
`calibration_passcode` of the instrument.

The following PyVISA-style example assumes `psu` is an open instrument
resource and `calibration_passcode` was obtained securely. It refuses to run
if calibration mode was already enabled, reads and validates the whole block,
then disables the mode it enabled. The output file is created only after the
read and checksum succeed; `xb` prevents overwriting an earlier backup.

```python
import re
import struct

# TODO: open the instrument `psu`

if int(psu.query("CAL:STAT?")) != 0:
    raise RuntimeError("Calibration mode is already enabled; refusing to proceed")

enable_attempted = False
try:
    enable_attempted = True
    psu.write(f"CAL:STAT ON,{calibration_passcode}")
    if int(psu.query("CAL:STAT?")) != 1:
        raise RuntimeError("Instrument did not enable calibration mode")

    words = []
    for address in range(20):
        reply = psu.query(f"DIAG:EEPR? {address},1,HEX").strip()
        match = re.fullmatch(r"#H([0-9a-f]{1,8})", reply, re.IGNORECASE)
        if not match:
            raise ValueError(f"Unexpected reply at word {address}: {reply!r}")
        words.append(int(match[1], 16))
finally:
    if enable_attempted:
        psu.write("CAL:STAT OFF")

if words[0] != (~sum(words[1:]) & 0xFFFFFFFF):
    raise ValueError("CAL checksum mismatch; backup not written")

with open("calibration.bin", "xb") as backup:
    backup.write(struct.pack("<20I", *words))
```

If disabling calibration mode fails, the instrument's state is uncertain:
check `CAL:STAT?` and resolve that before continuing. The example deliberately
does not suppress instrument or I/O errors.

The checksum is the 32-bit one's complement of the sum of words 1 through 19,
compared with word 0. The output file contains the 20 words serialized as
little-endian unsigned 32-bit integers.

## Important distinctions

- `CAL:DATA` accepts an external meter reading during a calibration procedure;
  it does not read calibration constants back.
- `CAL:SAVE` writes new calibration constants to nonvolatile memory. It is not
  an export command. Do not send it for a backup.
- Do not use `EEINIT` for backup; it initializes nonvolatile memory and may
  erase calibration or other instrument data.
- This procedure reads only the CAL block, not all EEPROM contents.

## Does a firmware ROM swap invalidate NVRAM?

**No recalibration or NVRAM reset is expected** when replacing only the
firmware ROM in either of these same-family upgrades:

| Instrument | Upgrade | NVRAM validation code compared (DSP word addresses) |
|---|---|---|
| 66332A | A.01.03 to A.02.03 | `0x2B5F`-`0x2D4F` |
| 6632B, 6633B, 6634B | A.01.04 to A.02.04 | `0x2B86`-`0x2D76` |

These ranges are byte-for-byte identical within each ROM pair. At normal
startup, the firmware checks each section against its own data checksum,
not the ROM revision. Valid calibration constants, configuration settings,
and existing saved states should therefore remain valid. This conclusion
comes from the ROM images; neither upgrade has been bench-tested.

Before the swap, use [getnvram.py](getnvram.py) to export all five sections.
After first boot, export again **in a different directory** so the second
dump does not overwrite the first, then compare the binary dumps. Do not run
`ROMUPD` or `EEINIT` as part of the swap: these are [NVRAM service
operations](ROM_PATCHING.md#what-romupd-and-eeinit-do), not
firmware installation steps.

The saved-state caveat applies on **downgrade**, not upgrade. If a preset
saved under A.02 uses opposite immediate and triggered voltage polarities,
A.01 does not recognize its trigger-sign marker. Do not rely on that preset
after reverting to A.01. This affects preset recall, not calibration.

## Firmware evidence

In the 66332A image, the diagnostic query is dispatched to
[`FUN_000026d0`](66332A/analysis/firmware.pseudo.c), which checks that
calibration mode is enabled, performs a read, and formats the result as hex.
The 6632B-family image uses the corresponding
[`FUN_000026f7`](663xB/analysis/firmware.pseudo.c). The CAL section descriptor
sets its start to word 0 and length to 20; the checksum validation is in
[`FUN_00002bf0`](66332A/analysis/firmware.asm) and its 6632B-family equivalent.
The programming guide describes `CAL:SAVE` and `CAL:STAT` in the calibration
command reference.

These are static firmware and guide findings, not confirmation of a live
instrument's response, passcode, calibration condition, or backup integrity.
