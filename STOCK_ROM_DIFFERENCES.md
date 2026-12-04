# Stock ROM comparison: A.01.03 (66332A) vs A.01.04 (663xB)

**A.01.04 is not an upgrade from A.01.03.** These are builds for different instrument families. They share much of their command and control code, but select different model profiles, use different configuration layouts, and expose different measurement capabilities. This comparison uses only the two original ROMs, not the patched versions.

It references the disassembled files. See [`README.md`](README.md) on how to do that.

**Confidence:** **High** means directly verified in the stock words, initialized tables, or cited manual. **Medium** means the expected instrument behavior is inferred from those sources, not observed on hardware. **Unknown** marks what the dumps cannot establish. Addresses below are hexadecimal DSP **word** addresses; for ROM, multiply by four for the byte offset.

## What identifies each build (high confidence)

| | [66332A original](66332A/66332A-A.01.03.BIN) | [663xB original](663xB/663xB-A.01.04.BIN) |
|---|---|---|
| Workspace target | 66332A | 6632B, 6633B, 6634B |
| SHA-256 | `187d6ec1519be3da28678c3fdec4fd9eba6dbb97b11d05023873309e495fc82f` | `eefbbe4ecf28d7a29a3163ecee0d6e9eb8c7fc9f5c9f36582c762cecadb52c10` |
| Front-panel `ROM:` value | `A.01.03` (ROM `BE2B` → RAM `88069F`) | `A.01.04` (`BE97` → `8806D2`) |
| Front-panel `QA:` value | `Y.15` (`BE35` → `8806A7`) | `F.07` (`BEA1` → `8806DA`) |
| Compatibility-language `ROM?` reply | `B00 B00`, read directly from ROM `C546` | `B01 B01`, copied from ROM `BEA8` to RAM `8806DF` |

The three identifiers are distinct. The [A.01.03 display routines](66332A/analysis/firmware.asm#L10466) and [A.01.04 display routines](663xB/analysis/firmware.asm#L10505) pair separate strings with `QA:` and `ROM:`. The `ROM?` handlers (`0AB9` / `0AC0`) instead follow the pointer at RAM `8800FA`.

## Model selection and voltage limits (high confidence)

| Stock table | A.01.03 | A.01.04 |
|---|---|---|
| Model names in selector-table order (HP prefix omitted) | 66311A, 66312A, **66332A**, 66308A, 66311B, 66311J1, 66312J8, 66312J9, 6611C | 6611C, 6612C, 6613C, 6614C, 6631B, **6632B, 6633B, 6634B** |
| Name table / six-word profile table | ROM `13B2` / RAM `8803AE` (9 entries) | ROM `139F` / RAM `8803F7` (8 entries) |
| Voltage maximum in the rating block | Word `+5`, active RAM `8803FD` | Word `+6`, active RAM `880441` |
| Nominal programming maximum for the target profiles | 66332A: **20.475 V** | 6632B: **20.475 V**; 6633B: **51.188 V**; 6634B: **102.380 V** |
| Configuration word reported by `*OPT?` | RAM `8803FA`; 66332A template defaults to `0`, but other profiles include `1`, `1008`, `1009`, `7405` | RAM `88043D`; all eight templates default to `0` |

The voltage values are decoded firmware limits, not measured output or nameplate ratings. Both tables put the rating-block pointer at entry word `+4`; the **field within that block** changes. A shared model string (even `HP6611C`) is not evidence that the ROMs can be interchanged. Likewise `*OPT?` formats saved configuration, not the live relay-board status. See the [A profile and option trace](66332A/analysis/SCPI.md) and [B rating and option trace](663xB/analysis/README.md#why-this-is-a-b-specific-port).

## Command and measurement differences

| Finding | Evidence and confidence |
|---|---|
| B adds `INSTrument:STATe` (set and query) as another spelling of output state. | **High, dispatch tables.** The [A SCPI root](66332A/analysis/firmware.asm#L9924) has 13 branches; the [B root](663xB/analysis/firmware.asm#L9962) has 14. B's [`INST:STAT` descriptor](663xB/analysis/firmware.asm#L8765) and [`OUTP:STAT` descriptor](663xB/analysis/firmware.asm#L8422) point to the same setter `58CF` and getter `58E5`. This is not a second output channel. |
| B also has an explicit `DC` query directly under `MEAS:ARR` and `FETC:ARR`. | **High, table structure only.** A's [array group](66332A/analysis/firmware.asm#L9793) has `CURR` and `VOLT`; B's [array group](663xB/analysis/firmware.asm#L9826) has `CURR`, `DC`, and `VOLT`. Both B paths share descriptor `2075` and handler `552C`. Walking the two SCPI roots by short mnemonic finds no A-only path; these two paths, `INST`, and `INST:STAT` are the four B-only nodes. A parser entry does **not** establish model support. |
| The 66332A supports fetching a buffered voltage reading; the 6632B/3B/4B support an immediate DC voltage measurement, not that fetch. | **High, documented capability.** The [programming guide, printed p. 50](<663x Programming Guide_9018-01225.pdf#page=51>) distinguishes `MEAS:VOLT?` from the 66312A/66332A-only `FETC:VOLT?`; [printed p. 24](<663x Programming Guide_9018-01225.pdf#page=25>) also reserves RMS, min/max and array measurements for those A models. Both stock ROMs nevertheless contain `MEAS` and `FETC` descriptors. |
| The scalar DC handler enforces a different configuration bit for fetch. | **High, instructions and defaults; medium, live response.** With selector `2` (`FETC`), the [A handler](66332A/analysis/firmware.asm#L22059) returns internal `-10` if `RAM[8803FC] & 0x200`; the 66332A template has that bit clear. The [B handler](663xB/analysis/firmware.asm#L21978) tests `RAM[880440] & 0x2` instead; all eight B templates have it set. B's added [array `DC` handler](663xB/analysis/firmware.asm#L22489) also rejects the request when that bit is set. This explains why finding `FETC` in B does not contradict the guide. No live configuration or bus response was captured. |

Two useful controls on that comparison:

- **Relay Option 760 (high):** Both builds send the `0xCC` status request and test bit 2 active-low. The [A presence predicate](66332A/analysis/OUTPUT_HANDLING.md#how-the-probe-works) moves from `3FF9` to [`3F97` in B](663xB/analysis/firmware.asm#L16752); the `*OPT?` handler moves from `076C` to `0771`. A moved address is not a new feature.
- **Diagnostics (high):** All **82** `(code, message)` pairs match, checked against both ROMs. The [A catalog](66332A/analysis/diagnostics.tsv) begins at RAM `881BD0`; the [B catalog](663xB/analysis/diagnostics.tsv) at `881C09`. The same messages do not imply that every model raises them under the same conditions.

## Binary layout and startup (high confidence)

Both files are **262,144 bytes**, or **65,536 little-endian 32-bit words** for the TMS320C32. At identical offsets, **198,098 bytes (75.57%)** or **63,002 words (96.13%)** differ. These counts include address operands, shifted tables and different tail fill; they are **not** percentages of changed functionality.

| DSP word addresses, inclusive | A.01.03 | A.01.04 |
|---|---|---|
| Reset vector target / application entry | `8E47` / `904A` | `8E7F` / `9082` |
| RAM initializer (`.cinit`), including zero terminator | `B877..C506`: 304 records, 2,607 payload words | `B8B9..C57A`: 301 records, 2,663 payload words |
| Installer / ROM source of on-chip code | `4DE6` / `D271..D3F0` | `4D98` / `D2C9..D448` |
| After the on-chip code source | `D3F1..FFFF`: all `FFFFFFFF` | `D449..E2C6`: mixed contents, including 3,500 nonzero words; `E2C7..FFFF`: all zero |

The RAM destination is unchanged: both copy 384 words to `87FE00..87FF7F`, with timer-1 and TRAP0 vectors pointing to `87FE00` and `87FF2C`. **349 of those 384 words are identical when aligned by execution address** despite the high whole-file difference count. Conversely, `D400` is in the constant tail on A but **inside the RAM-code source on B**. B's later data include `CAL:DVM` at `D61C`; whether any stock menu uses that string is **unknown**.

**How to recheck:** From the workspace root, `cmp -l 66332A/66332A-A.01.03.BIN 663xB/663xB-A.01.04.BIN | wc -l` gives the differing-byte count. For the initializer counts, start at the pointer in ROM word `0042`, read `[count, RAM destination, count payload words]`, and stop at zero count. The [A listing](66332A/analysis/firmware.asm) and [B listing](663xB/analysis/firmware.asm) give the raw word beside each address. This is a static comparison, not a vendor changelog: it does not establish release chronology, undocumented bug fixes, cross-flash compatibility, or behavior on a particular physical instrument.
