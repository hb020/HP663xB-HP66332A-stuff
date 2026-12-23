# SCPI command traces: HP 66332A, firmware A.01.03

> **Generated files.** Links into `66332A/analysis/` (`firmware.asm`, `diagnostics.tsv`) point to files that are not distributed. They exist only after you regenerate them: see [66332A/analysis/README.md](66332A/analysis/README.md#reproducing-on-a-mac).

## *OPT? handling

**The SCPI query handler is at DSP word [`0x00076C`](66332A/analysis/firmware.asm#L1999) (ROM byte offset `0x001DB0`). It returns the decimal text of the option number already in RAM word `0x8803FA`.** It does not probe an option board, read pins, test feature bits, or validate the number against a list at query time. The HP66332A profile in this ROM defaults to `0`, so that profile produces the one-character payload `0` unless the instrument's saved configuration supplies a different value. The program ROM is not a dump of that configuration.

### Recognizing the query and checking its syntax

There is no contiguous `*OPT?` string to search for. The ROM stores the three mnemonic characters `O`, `P`, `T` followed by zero at [word `0x000C9E`](66332A/analysis/firmware.asm#L3417); the parser handles the punctuation separately.

| Stage | Evidence in the ROM |
|---|---|
| Recognize `*` and `?` | In the lexer at `0x007EBF`, the character-class entry for `*` at `0x0082EF` selects `0x007EE5`, which returns token `0x0A` (common command). The lexer folds mnemonic letters to uppercase (`AND 0xDF` at `0x00804D` and `0x008069`). After the mnemonic, [the comparison at `0x0080A0`](66332A/analysis/firmware.asm#L34253) recognizes `?` and returns token `0x14` instead of `0x13` for the non-query form. |
| Find `OPT` in the right table | The SCPI parser setup at [`0x005ED2`](66332A/analysis/firmware.asm#L25135) loads the common-command group via `RAM[0x880141] = 0x002472`. It contains 16 entries. Its [slot at `0x00247A`](66332A/analysis/firmware.asm#L9529), between `OPC` and `PSC`, points to the [`OPT` descriptor at `0x001970`](66332A/analysis/firmware.asm#L6703). The `*` path in `0x008436` calls [`0x008CD2`](66332A/analysis/firmware.asm#L37476), which uses the mnemonic lookup at [`0x008B23`](66332A/analysis/firmware.asm#L37033). |
| Select query, not set | The selector tests `descriptor[2 + 3*is_query]`. For `OPT`, the set-handler word at `0x001972` is zero; the query-handler word at `0x001975` is `0x00076C`. Thus `*opt?` selects the same handler as `*OPT?`; bare `*OPT` fails before the handler, with internal `-10` mapped to SCPI `-113`, `Undefined header`. |
| Check arguments and space | The query input-parameter list at `0x001976` is null: there is no argument. For example, `*OPT? 1` takes the [unexpected-parameter path](66332A/analysis/firmware.asm#L35690) (internal `-7`, SCPI `-108`, `Parameter not allowed`), not `-222`, `Data out of range`. Generic dispatch also checks workspace capacity: [`0x008DEF`](66332A/analysis/firmware.asm#L37777) reserves the two result words specified at `0x001979` and calls the handler indirectly at `0x008E0E`; failure to reserve them returns internal `-41` (`-310`, `System error`). None of these checks tests whether an option is installed. |

**Why two `OPT` references appear:** the [other descriptor at `0x00177F`](66332A/analysis/firmware.asm#L6206) belongs to a different command group (`0x00244D`, alongside `VSET` and `ISET`). Its getter [`0x000A15`](66332A/analysis/firmware.asm#L2729) returns the same RAM word as an integer to formatter `0x007CEE`. It is not the getter/formatter pair used by the starred SCPI query.

### How the reply is built

1. At [`0x000772` through `0x000778`](66332A/analysis/firmware.asm#L2005), the handler loads its scratch-buffer pointer from `RAM[0x8800DB]` (initialized to `0x8800CA`) and the value from `RAM[0x8803FA]`. It calls [`0x004ED9`](66332A/analysis/firmware.asm#L20816) with `(value, buffer, 10)`. **10 is the buffer capacity in DSP words.** The helper separately uses base ten: it writes a zero terminator at `buffer[9]`, then writes ASCII digits backwards using remainder-by-ten plus `0x30`, stopping when the quotient reaches zero or space runs out. It writes one digit even for zero. All ROM profile values fit.
2. The helper returns the offset of the first digit. At [`0x00077B`](66332A/analysis/firmware.asm#L2014), the handler sets `result[1] = buffer + offset`, calls the [word-string length routine `0x00B72F`](66332A/analysis/firmware.asm#L48960), and sets `result[0]` to that length. The handler itself returns **status zero**. That status is not the SCPI reply.
3. Descriptor word `0x001978` points to the output specification at `0x00196C`, whose first word is [`0x007BD6`](66332A/analysis/firmware.asm#L33003). The output dispatcher calls it at [`0x008E34`](66332A/analysis/firmware.asm#L37845). It calls stream method `+6` with `(stream, result[1], result[0])`: exactly the digit characters, **no quotes, padding, comma, or NUL**. Message termination belongs to the transport. The writer returns internal `-90`, not a transmitted number: the [caller](66332A/analysis/firmware.asm#L33675) marks the response as final. Another query response requested in the same program message then takes the `-440` path (`Query UNTERMINATED after indefinite response`).

### Where the option number comes from

On the [initialization path at `0x002BC0`](66332A/analysis/firmware.asm#L11501), the firmware calls [`0x002AEF`](66332A/analysis/firmware.asm#L11280) to read `0x83` logical words of nonvolatile memory into RAM starting at `0x8803E4`. Each word is assembled from two 16-bit reads, low half first. The option number is **logical NVRAM word `0x16`** (`0x8803E4 + 0x16 = 0x8803FA`), i.e. halfword indices `0x2C` and `0x2D`. These are **not offsets into the program ROM**. The initialization block is shown as `.word` in the export; its raw call words `0x62002AEF` and `0x62002BF0` identify the reader and validator.

The option belongs to the **RDO** section, not the separate section named CONFIG in the diagnostic catalog:

- The [validator at `0x002BF0`](66332A/analysis/firmware.asm#L11551) checks the section beginning at logical offset `0x14`, length `0x17`. The [checksum routine](66332A/analysis/firmware.asm#L11415) computes the bitwise complement of the 32-bit sum of RAM words `0x8803F9..0x88040E` and compares it with `RAM[0x8803F8]`. The option is included in that sum. On a normal load (mode zero) with a match, the saved option is retained. The nearby hardware-dependent set/clear of bit `0x100` operates on **`0x8803FC`**, not on the option word.
- On a normal-load mismatch, the validator sets mask `0x02` in `RAM[0x880468]`. The [diagnostic path at `0x005E54`](66332A/analysis/firmware.asm#L25009) turns that bit into internal event `0x30`; its record at `0x006E9E` maps to public [error 1, `Non-volatile RAM RDO section checksum failed`](66332A/analysis/diagnostics.tsv#L49). This is a startup diagnostic, not a string returned by `*OPT?`.
- On mismatch, or when initialization explicitly requests defaults, [`0x002C18..0x002C29`](66332A/analysis/firmware.asm#L11593) selects a profile using `RAM[0x880467]`, copies its 23-word template into `0x8803F8`, and recomputes the checksum. On the normal initialization path, `0x002BC8..0x002BD0` seeds that selector with `0` if `RAM[0x8804C3]` is `2` or `3`, otherwise `1`. Both of those fallback profiles have option `0`. A valid saved block need not have the fallback value.

The [model-name and selector tables](66332A/analysis/firmware.asm#L5233) match the nine six-word profile records at RAM `0x8803AE`. In each record, field `+4` points to the template, and template word `+2` is the option. These are **defaults**, not a whitelist enforced by the query:

| Model label(s) in this ROM | Selector(s), hex | Template option | Reply payload |
|---|---|---:|---|
| **HP66332A** | `01` | `0x0000` ([ROM `0x00BB05`](66332A/analysis/firmware.asm#L49960)) | `0` |
| HP66311A, HP66312A, HP66308A, HP66311B | `0C`, `00`, `0B`, `0D` respectively | `0x0000` | `0` |
| HP66311J1 | `10` | `0x0001` | `1` |
| HP66312J8 | `0A` | `0x03F0` | `1008` |
| HP66312J9 | `0E` | `0x03F1` | `1009` |
| HP6611C | `02` | `0x1CED` | `7405` |

### Verification and limits

The descriptor pointers and all nine profile/template values above were checked against the [original ROM](66332A/66332A-A.01.03.BIN) and its RAM initialization records. In a separate headless Ghidra session, the handler at `0x00076C` was exercised with each distinct template value injected at `0x8803FA`. For `0` and `1` it produced `(length=1, pointer=0x8800D2)`; for `1008`, `1009`, and `7405` it produced `(length=4, pointer=0x8800CF)`. In each case the characters at the returned pointer matched the payload in the table.

This was a callback test, not a hardware or full parser run. The harness supplied a stack and initialized buffer pointer, corrected the emulator's saved `CALL` return addresses to DSP word units, and modeled the unsigned remainder helper for inputs of ten or more. The parser, NVRAM paths and stream writer were traced in the ROM. No live NVRAM or bus traffic was captured; the dump establishes how the reply is chosen, not what a particular physical unit currently reports.
