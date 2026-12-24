# Output and Relay Option 760 handling: HP 66332A, firmware A.01.03

> **Generated files.** Links into `66332A/analysis/` (`firmware.asm`, `diagnostics.tsv`) and `66332A/patch/build/` point to files that are not distributed. They exist only after you regenerate them: see [66332A/analysis/README.md](66332A/analysis/README.md#reproducing-on-a-mac) and [Building](#building). The saved verification results in `66332A/patch/verify/results/` are included as the reference for comparisons (see its [README](66332A/patch/verify/results/README.md)).

Addresses are DSP word addresses (ROM byte offset = word × 4). With `DP = 0x88`, an operand `@0x5B0` means RAM word `0x8805B0`. Stack arguments are pushed in reverse, so `*-AR3(2)` is the first argument. Links point into [firmware.asm](66332A/analysis/firmware.asm). Everything below comes from static analysis of the ROM image and its `.cinit` data. Nothing was run on an instrument.

The chapter [Signed voltage → relay polarity (firmware A.02.03)](#signed-voltage--relay-polarity-firmware-a0203) describes a patched firmware that builds on these findings. With Option 760 fitted, a negative voltage selects reverse polarity.

## Summary

**The firmware does not store "Relay Option 760 installed" anywhere.** No NVRAM word, configuration bit or `*OPT?` value is used for it. Each time it needs to know, it **asks the hardware over the DSP's serial port 0**:

1. [`FUN_00003fdf`](66332A/analysis/firmware.asm#L16829) sends the command byte **`0xCC`** and captures the 8-bit reply, which this document calls the *status byte*.
2. [`FUN_00003ff9`](66332A/analysis/firmware.asm#L16857), the presence predicate, returns **1 (present) when bit 2 of that status byte is 0**, and 0 when it is 1. The bit is **active-low**.

```text
003ff9  62003fdf  CALL 0x00003fdf ; FUN_00003fdf
003ffa  03e0fffe  ASH #-0x2,R0
003ffb  1ae00001  XOR #0x1,R0
003ffc  02e00001  AND #0x1,R0
003ffd  78800000  RETSU
```

There is no cache. Every caller starts a new serial transaction. That includes each `OUTPut:RELay…` command and query, each COMP relay command, each front-panel menu availability test, and **every iteration of the output/relay sequencer task**.

The predicate has exactly 12 call sites in the listing: [`0x096F`](66332A/analysis/firmware.asm#L2546), [`0x0A74`](66332A/analysis/firmware.asm#L2833), [`0x0A8D`](66332A/analysis/firmware.asm#L2860), [`0x0AD0`](66332A/analysis/firmware.asm#L2933), [`0x4317`](66332A/analysis/firmware.asm#L17680), [`0x5911`](66332A/analysis/firmware.asm#L23554), [`0x592F`](66332A/analysis/firmware.asm#L23588), [`0x5AE0`](66332A/analysis/firmware.asm#L24067), [`0x5B16`](66332A/analysis/firmware.asm#L24127), [`0x5BDE`](66332A/analysis/firmware.asm#L24343), [`0x5C09`](66332A/analysis/firmware.asm#L24386) and [`0x5D7D`](66332A/analysis/firmware.asm#L24784). They are covered one by one below.

| User-visible effect when the probe says "absent" | Where |
|---|---|
| `OUTPut:RELay[:STATe]`, `OUTPut:RELay?`, `OUTPut:RELay:POLarity`, `OUTPut:RELay:POLarity?` → SCPI error **`-241,"Hardware missing"`** | [SCPI](#scpi-outputrelay-commands) |
| COMP `RELAY`, `POL`, `DC` → **ERR 5** "No relay option present"; COMP `RLYPON` → **ERR 4** "RLYPON sent with no relay option present" | [COMP](#comp-language-commands) |
| The two front-panel `RELAY` menu items are hidden | [Front panel](#front-panel-menu) |
| The sequencer uses its 4-state "no relay" table and never drives the relay latch bits | [Sequencer](#the-outputrelay-sequencer-task) |
| `OUTPut[:STATe]` (with or without `,NORelay`), COMP `OUT`, `*RST`, `*RCL`, power-on: **no error**. The relay bits in RAM are still updated but have no hardware effect | [OUTPut and NORelay](#outputstate-and-norelay) |

## How the probe works

### C reconstruction

```c
/* 0x003FDF — send 0xCC, return reply bits 23..16 */
uint32_t serial_status_cc(void)
{
    lock(2, 0);                                        /* FUN_00009b0f: serial-link mutex */
    copy_words(SER_BUF /*0x88059C*/, TPL_CC /*0x880589*/, 9);
    serial_run_list();                                 /* FUN_00003e09 */
    uint32_t status = (SER_RX /*0x8805B0*/ >> 16) & 0xFF;
    unlock(2);                                         /* FUN_00009b45 */
    return status;
}

/* 0x003FF9 — Relay Option 760 present? */
int relay_option_present(void)
{
    return ((serial_status_cc() >> 2) ^ 1) & 1;        /* bit 2, active low */
}

/* 0x003E09 — hand a transfer list to the timer-1 ISR and spin until done */
void serial_run_list(void)
{
    ser_delay  = SER_BUF[2];                           /* @0x5AC */
    ser_cursor = SER_BUF;                              /* @0x5AB */
    while (ser_cursor[0] != 0) ;                       /* advanced by vector_0a_handler */
    ser_cursor = SER_IDLE;                             /* @0x5B1 = 0x880598 */
}
```

### Step by step

1. **Lock.** [`0x3FE0..0x3FE5`](66332A/analysis/firmware.asm#L16831) calls `FUN_00009b0f(2, 0)`. The same resource 2 is taken by every serial-link user (`0x3E13`, `0x3E54`, `0x3E6A`, `0x3E8E`, `0x3EA4`), so a probe cannot interleave with a DAC or latch write.
2. **Load the transfer list.** [`0x3FE6..0x3FEC`](66332A/analysis/firmware.asm#L16837) copies 9 words from the template whose address is in `@0x5CC` into the buffer whose address is in `@0x5BE` (`0x88059C`). The template is initialized from `.cinit` source [ROM `0xBD7D`](66332A/analysis/firmware.asm#L50592). Each entry is `{type, tx_word, delay}`:

   | Entry | type | tx word | delay | Meaning |
   |---|---|---|---|---|
   | 0 | 2 | `0xCC0000` | 1 | Send command byte `0xCC` in bits 23..16 |
   | 1 | 1 | `0x800000` | 3 | Send the idle/NOP word; **type 1 = capture the received word** |
   | 2 | 0 | — | — | End of list |

3. **Run it.** [`FUN_00003e09`](66332A/analysis/firmware.asm#L16321) arms the list and busy-waits until the ISR reaches the `type = 0` entry.
4. **The ISR does the I/O.** [`vector_0a_handler`](66332A/analysis/firmware.asm#L56348) is the timer-1 interrupt. It runs from on-chip RAM `0x87FE00`, copied from ROM `0xD271`; the vector is slot `0x00000A`. On every tick:
   - It reads `R7 = *DRR0` (`@0x5CE` → `0x80804C`).
   - While the current entry's delay counts down, it sends the idle word `@0x5CF` (`0x800000`) ([`0x87FE1F`](66332A/analysis/firmware.asm#L56380)).
   - When the delay expires, it writes `entry[1]` to `DXR0` (`@0x5CD` → `0x808048`). If `type == 1`, it stores `R7` into `@0x5B0` ([`0x87FE19`](66332A/analysis/firmware.asm#L56374)).
   - It then advances to the next entry and loads its delay.
5. **Extract and unlock.** [`0x3FEF..0x3FF1`](66332A/analysis/firmware.asm#L16846) takes `(word >> 16) & 0xFF`. `FUN_00009b45(2)` releases the lock.

The serial port and timer are set up at [`0x3DCE..0x3E08`](66332A/analysis/firmware.asm#L16261), shown as `.word` in the main export. The register pointers come from `.cinit` [ROM `0xBD91..0xBD9D`](66332A/analysis/firmware.asm#L50612):

| Pointer | Register |
|---|---|
| `0x808040` | SP0 global control |
| `0x808042` | FSX/DX/CLKX port control |
| `0x808043` | FSR/DR/CLKR port control |
| `0x808044` | SP0 R/X timer control |
| `0x808046` | SP0 R/X timer period |
| `0x808048` | DXR0 |
| `0x808030` | Timer 1 global control |
| `0x808038` | Timer 1 period |

### The far end of the link and the status byte

The same transfer mechanism and lock drive a small command set. All templates are in `.cinit`:

| Template (pointer cell) | Command byte(s) | Used by | Role |
|---|---|---|---|
| `0x88051A` (`@0x5BF`), [ROM `0xBD0E`](66332A/analysis/firmware.asm#L50481) | `0xC1`, `0xC2` (12-bit payload) | `FUN_3E13` via `FUN_3E2F` / `FUN_3E3A` | Setpoint DAC words (sequencer actions `0x5CA7`, `0x5C54`, `0x5CE0`) |
| `0x880523` (`@0x5C0`), [ROM `0xBD17`](66332A/analysis/firmware.asm#L50490) | `0xCD` + shadow `0x88059B` | [`FUN_3E45`](66332A/analysis/firmware.asm#L16390); set bits [`FUN_3E54`](66332A/analysis/firmware.asm#L16406), clear bits [`FUN_3E6A`](66332A/analysis/firmware.asm#L16431) | Output latch "CD" |
| `0x880592` (`@0x5C1`), [ROM `0xBD86`](66332A/analysis/firmware.asm#L50601) | `0xCF` + shadow `0x8805AE` | [`FUN_3E7F`](66332A/analysis/firmware.asm#L16454); set bits [`FUN_3E8E`](66332A/analysis/firmware.asm#L16470), clear bits [`FUN_3EA4`](66332A/analysis/firmware.asm#L16495) | Output latch "CF" (**relay drive bits**, see below) |
| `0x88057A` (`@0x5CA`), [ROM `0xBD6E`](66332A/analysis/firmware.asm#L50577) | `0xCA` + read | function near `0x3FB1` | Another read-back |
| `0x880583` (`@0x5CB`), [ROM `0xBD77`](66332A/analysis/firmware.asm#L50586) | `0xCB` | `FUN_3FCB` | Write only |
| `0x880589` (`@0x5CC`), [ROM `0xBD7D`](66332A/analysis/firmware.asm#L50592) | `0xCC` + read | `FUN_3FDF` | **Status byte** |

All direct users of the `0xCC` status byte, and the bit each one tests:

| Bit | Mask | User | Interpretation |
|---|---|---|---|
| 0 | `0x01` | [`0x2B2D`](66332A/analysis/firmware.asm#L11344): polled after `FUN_3F07` until set, or until 16 ticks pass | Ready/handshake. Meaning not verified. |
| 1 | `0x02` | Self-test [`FUN_000061bc`](66332A/analysis/firmware.asm#L25913), called from [`0x6248`](66332A/analysis/firmware.asm#L26059). It clears CF bit `0x01` and expects status bit 1 = 0, then sets CF bit `0x01` and expects status bit 1 = 1; otherwise it records an error in `@0x1AFE`. | Loopback of CF bit `0x01`. This shows that the `0xCC` status and the `0xCF` latch are on the same far-end device. |
| **2** | `0x04` | **`FUN_3FF9` only** | **Relay Option 760 present when 0** |
| 3 | `0x08` | [`0x0539`](66332A/analysis/firmware.asm#L1406), [`0x081C`](66332A/analysis/firmware.asm#L2185), [`0x0922`](66332A/analysis/firmware.asm#L2467), [`0x66DF`](66332A/analysis/firmware.asm#L27310), [`0x6CCF`](66332A/analysis/firmware.asm#L28924); all are gated by `0x8803FC & 0x400` | Selects alternative constants, for example the protection-delay default from NVRAM word `0x27` or `0x28`. This fits the guide's `OUTP:PROT:DEL` *RST value ".08 Norm; .008 Fast", but is not verified. |

**The ROM does not name the far-end part.** It is a serially attached controller or I/O device that accepts DAC words, two output latches and a status read. Physically, an active-low "present" bit is consistent with the option board pulling a pulled-up sense line to ground. That detail is not visible in the ROM; check it against the schematic.

## SCPI `OUTPut:RELay` commands

Keyword strings in ROM (short form, NUL, long-form suffix): `OUTP`/`UT` [`0xE30`](66332A/analysis/firmware.asm#L3819), `REL`/`AY` [`0xE11`](66332A/analysis/firmware.asm#L3788), `POL`/`ARITY` [`0xE07`](66332A/analysis/firmware.asm#L3778), `NOR`/`ELAY` [`0xFB4`](66332A/analysis/firmware.asm#L4207), `NORM` [`0xFE7`](66332A/analysis/firmware.asm#L4258), `REV` [`0xFD9`](66332A/analysis/firmware.asm#L4244).

The command tree:

- `OUTP` node [`0x203E`](66332A/analysis/firmware.asm#L8445) → group [`0x2570`](66332A/analysis/firmware.asm#L9775) (7 entries, default index 5 = `STAT`, giving the optional `[:STATe]`).
- `REL` node [`0x1FAE`](66332A/analysis/firmware.asm#L8301) → group [`0x255D`](66332A/analysis/firmware.asm#L9756) = {`POL` [`0x1F92`](66332A/analysis/firmware.asm#L8273), `STAT` [`0x1FA3`](66332A/analysis/firmware.asm#L8290)}, default `STAT`. So `OUTP:REL` is the same command as `OUTP:REL:STAT`.

| Command | Handler | Presence check | Effect when present | When absent |
|---|---|---|---|---|
| `OUTP:REL <bool>` | [`0x5903`](66332A/analysis/firmware.asm#L23538) → [`FUN_5ADE`](66332A/analysis/firmware.asm#L24065) | `0x5AE0` | `FUN_5BC6()`; set `0x881AE6` bit 22 = arg (mask `@0x19C5 = 0xFFBFFFFF`); `@0x19C3 = 1` (relay command pending); [`FUN_5C4A`](66332A/analysis/firmware.asm#L24457) posts event 8 to the sequencer | returns `-0x23` |
| `OUTP:REL?` | [`0x590F`](66332A/analysis/firmware.asm#L23552) | `0x5911` | returns `(0x881AE6 >> 22) & 1` | returns `-0x23` |
| `OUTP:REL:POL NORM\|REV` | [`0x5921`](66332A/analysis/firmware.asm#L23572) → [`FUN_5B14`](66332A/analysis/firmware.asm#L24125) | `0x5B16` | set bit 23 = (REV ? 1 : 0) (mask `@0x19CE = 0xFF7FFFFF`); `FUN_5C4A` | returns `-0x23` |
| `OUTP:REL:POL?` | [`0x592D`](66332A/analysis/firmware.asm#L23586) | `0x592F` | returns `(0x881AE6 >> 23) & 1`, formatted as `NORM`/`REV` by response descriptor `{0x7BFD, 1, 0x880103}` | returns `-0x23` |

```text
00590f  0f2b0000  PUSH AR3
005910  080b0014  LDI SP,AR3
005911  62003ff9  CALL 0x00003ff9 ; FUN_00003ff9
005912  04e00000  CMPI #0x0,R0
005913  6a050007  BEQ 0x0000591b
005914  08201ae6  LDI @0x1ae6,R0
005915  09e0ffea  LSH #-0x16,R0
005916  02e00001  AND #0x1,R0
...
00591b  0860ffdd  LDI #-0x23,R0
```

**Error mapping.** The internal code `-0x23` (−35) indexes the negative-code table at [`0x8A39`](66332A/analysis/firmware.asm#L36790), whose pointer is RAM `0x881D0C`. The triple at [`0x8A39 + 3·35 = 0x8AA2`](66332A/analysis/firmware.asm#L36895) is `{3, 0xFFFFFF0F, 0}`, and `0xFFFFFF0F` = **−241**. The message is [`-241 Hardware missing`](66332A/analysis/diagnostics.tsv#L36). This matches the guide's "otherwise an error will occur" (p. 57). The relay bits are **not** changed when the error is returned.

## `OUTPut[:STATe]` and `NORelay`

The `STAT` leaf [`0x2033`](66332A/analysis/firmware.asm#L8434) has a two-element parameter list:

- [`0x202D`](66332A/analysis/firmware.asm#L8428): boolean.
- [`0x202B`](66332A/analysis/firmware.asm#L8426): the optional `NORelay` keyword.

The set handler [`0x5865`](66332A/analysis/firmware.asm#L23358) tests word `+2` of the parsed parameter block. That word is 2 only when the optional `NORelay` parameter was parsed.

```c
/* 0x5865 */ if (p[2] == 2) FUN_5965(p[1], 1);   /* OUTP <b>,NOR */
             else           FUN_5958(p[1]);      /* = FUN_5965(p[1], 0) */

/* 0x5965 */
int output_set(int on, int norelay)
{
    /* @0x5ED bit 0x20 updated from 'on' (not relay related) */
    FUN_5bc6();
    out_flags = (out_flags & ~1u) | (on & 1);                       /* bit 0: output */
    if (!norelay)
        out_flags = (out_flags & ~(1u << 22)) | ((on & 1) << 22);   /* relay follows output */
    FUN_57f8(4);
    kick_sequencer();                                              /* FUN_5C4A */
    return 0;
}
```

- [`FUN_5965`](66332A/analysis/firmware.asm#L23650) **never calls the presence predicate**. `OUTP ON`, `OUTP OFF` and `OUTP ON,NOR` are accepted on every unit. On units without the relay, bit 22 is still written, but nothing reads it: the queries that would expose it return −241, and the sequencer's no-relay table ignores it.
- `OUTP?` ([`0x587B`](66332A/analysis/firmware.asm#L23382)) returns only bit 0.
- This matches the guide (p. 55): "Unless the NORelay command is programmed, the OUTput command also controls the output relay … If the NORelay command is sent, the output relay state does NOT change."

## COMP-language commands

COMP strings: `RELAY` [`0xC08`](66332A/analysis/firmware.asm#L3267), `RLYPON` [`0xC14`](66332A/analysis/firmware.asm#L3279), `POL` [`0xC1C`](66332A/analysis/firmware.asm#L3287), `OUT` [`0xC28`](66332A/analysis/firmware.asm#L3299), `DC` [`0x1072`](66332A/analysis/firmware.asm#L4397). The handlers return a positive event number. That number indexes the event table at [`0x6E0E`](66332A/analysis/firmware.asm#L29257) (pointer RAM `0x881D0B`); each entry is `{3, ERR n, 0}`.

| Command (descriptor) | Handler | When present | When absent |
|---|---|---|---|
| `RELAY n` ([`0x1715`](66332A/analysis/firmware.asm#L6100)) | [`0x0ACE`](66332A/analysis/firmware.asm#L2931) | `FUN_5ADE(n)`: same as `OUTP:REL` | `0x53` → [`0x6F07`](66332A/analysis/firmware.asm#L29506) `{3,5,0}` = **ERR 5** |
| `POL n` ([`0x1756`](66332A/analysis/firmware.asm#L6165)) | [`0x0A72`](66332A/analysis/firmware.asm#L2831) | `n == 0` → `FUN_5B14(1)` (reverse); otherwise `FUN_5B14(0)` (normal), matching the guide's "normal (1) or inverted (0)" | `0x53` → ERR 5 |
| `DC n` ([`0x17FC`](66332A/analysis/firmware.asm#L6331)) | [`0x096D`](66332A/analysis/firmware.asm#L2544) | `@0x19C3 = 1`; `FUN_5965(n != 0, 1)`: output only, relays unchanged | `0x53` → ERR 5 |
| `RLYPON n` ([`0x173C`](66332A/analysis/firmware.asm#L6139)) | [`0x0A8B`](66332A/analysis/firmware.asm#L2858) | Lock 4; NVRAM image word `0x3E` (RAM `0x880422`) bit 8 = n; write NVRAM (`FUN_2B10(0x3D, …, 2)`, `FUN_2B77(0x3D)`); unlock | `0x44` → [`0x6EDA`](66332A/analysis/firmware.asm#L29461) `{3,4,0}` = **ERR 4** |
| `OUT n` ([`0x1770`](66332A/analysis/firmware.asm#L6191)) | [`0x0A20`](66332A/analysis/firmware.asm#L2743) | `FUN_5958(n)`: output, and the relay follows | same, **no check** |
| `PON n` ([`0x1749`](66332A/analysis/firmware.asm#L6152)) | [`0x0A3B`](66332A/analysis/firmware.asm#L2774) | sets bit 7 of the same NVRAM word | same, **no check** |

As a cross-check on the table indexing, event `0x30` maps to `{3,1,0}`. ERR 4 and ERR 5 match the guide's Appendix B (p. 86): "ERR 4 RLYPON sent with no relay option present" and "ERR 5 No relay option present".

## Front-panel menu

[`FUN_00004301(item)`](66332A/analysis/firmware.asm#L17658) decides whether a menu item is offered. It is called from menu navigation at [`0x473C`](66332A/analysis/firmware.asm#L18791) and [`0x4A92`](66332A/analysis/firmware.asm#L19669).

```c
int menu_item_available(const uint32_t *item)
{
    uint32_t f = item[0], cfg = RAM[0x8803FC];
    if ((((f >> 3) & 0xF) & ((cfg >> 8) & 0xF)) == 0) return 0;   /* model mask */
    if ((f & 0x800) && (RAM[0x880421] & RAM[0x880646])) return 0;
    if (f & 0x80)   return relay_option_present() != 0;            /* 0x4317 */
    if (f & 0x1000) return (cfg >> 12) & 1;
    if (f & 0x2000) return (cfg >> 13) & 1;
    return 1;
}
```

The output menu list at [`0x3313`](66332A/analysis/firmware.asm#L13470) ends with two `RELAY` items: [`0x3303`](66332A/analysis/firmware.asm#L13454) and [`0x3307`](66332A/analysis/firmware.asm#L13458). Both have flags `0xD1`, which is model mask `0xA` plus the relay bit `0x80`; their label is `RELAY` and the format is `%s %s`.

| Item | Getter | Setter | Choices |
|---|---|---|---|
| `0x3303` (bound object `0x8819B1`) | `0x5AC0` (bit 22) | `0x5AD1` → `FUN_5ADE` | `ON` / `OFF` |
| `0x3307` (bound object `0x8819B4`) | `0x5AF6` (bit 23) | `0x5B07` → `FUN_5B14` | `NORM` / `REVERSE` |

Both items appear only if the model mask matches `0x8803FC` **and** the live probe reports the option present. The value of `0x8803FC` on a particular 66332A was not computed.

## The output/relay sequencer task

[`FUN_00005bd1`](66332A/analysis/firmware.asm#L24330) is a task; its entry pointer is RAM `0x882032`, from `.cinit` [ROM `0xC4DB`](66332A/analysis/firmware.asm#L52480). It owns the hardware side of the output and the relays: the setpoint DACs, latch CD and latch CF.

**Initialization** ([`0x5BD6..0x5BEE`](66332A/analysis/firmware.asm#L24335)):

1. Loads the delays `@0x19D5 = NV[0x1F] >> 16` and `@0x19DB = NV[0x1F] & 0xFFFF` (RAM `0x880403`).
2. Sets `state = present ? 5 : 3` ([`0x5BDE`](66332A/analysis/firmware.asm#L24343)) and `applied_polarity = 0`.
3. Forces a safe hardware state: `0x5CFF` (output off), `0x5D38` and `0x5D4A` (release all relay drives), `0x5D0B` (CF bit `0x08` on).

**Loop:**

```c
for (;;) {
    if (delay == 0) wait_event(8); else sleep(delay);        /* FUN_9C8A / FUN_9A2C */
    int in = (out_flags & 1) && !FUN_6ddf();                 /* output requested and not inhibited */
    const Step *s;
    if (!relay_option_present())                             /* 0x5C09: re-probed every pass */
        s = NOREL[state + 4 * in];                           /* @0x19DE = 0x650C, 8 entries */
    else {
        if (relay_cmd_pending) { in |= 2; relay_cmd_pending = 0; }   /* @0x19C3 */
        if (((out_flags >> 23) & 1) != applied_polarity) in |= 4;    /* @0x19D6 */
        if ((out_flags & (1u << 22)) && !FUN_6ddf()) in |= 8;
        s = REL[state + 12 * in];                            /* @0x19DF = 0x6514, 16 x 12 */
    }
    state = s->next; delay = *s->delay; s->action();
    if (delay == 0) FUN_5804(4);
}
```

Each table entry points to a triple `{next_state, delay_ptr, action}` in [`0x64BB..0x650B`](66332A/analysis/firmware.asm#L26732). The delay pointers are:

- `0x8819D2` = 0: block until the next event.
- `0x8819D3` = 6 ticks.
- `0x8819D4` = 20 ticks.
- `0x8819D5` / `0x8819DB`: from NVRAM word `0x1F`.

The tick period of `FUN_9A2C` was not traced.

### Action routines

These routines are `.word` in the main export; they were disassembled with the headless script in the appendix.

| Action | Effect on latches |
|---|---|
| [`0x5CB7`](66332A/analysis/firmware.asm#L24574) | Re-apply programmed setpoints to the DACs where they differ |
| [`0x5CCA`](66332A/analysis/firmware.asm#L24593) | CD \|= `0x01` (output enable), wait, restore setpoints |
| [`0x5CFC`](66332A/analysis/firmware.asm#L24645) | Program 0 V and minimum current (no enable change) |
| [`0x5CFF`](66332A/analysis/firmware.asm#L24650) | As `0x5CFC`, then CD &= ~`0x02`, CD &= ~`0x01` (output disable) |
| [`0x5D0B`](66332A/analysis/firmware.asm#L24664) / [`0x5D1E`](66332A/analysis/firmware.asm#L24683) | CF \|= `0x08` / CF &= ~`0x08` |
| [`0x5D10`](66332A/analysis/firmware.asm#L24669) | CF \|= `0x08`, then output disable |
| [`0x5D23`](66332A/analysis/firmware.asm#L24688) | Output enable, CF &= ~`0x08`, restore |
| [`0x5D38`](66332A/analysis/firmware.asm#L24711) | CF &= ~`0x22`: release relay group A |
| [`0x5D3D`](66332A/analysis/firmware.asm#L24716) | CF \|= `0x02` if bit 23 = 0 (NORM), else `0x20` (REV): drive group A |
| [`0x5D4A`](66332A/analysis/firmware.asm#L24731) | CF &= ~`0x14`: release relay group B |
| [`0x5D4F`](66332A/analysis/firmware.asm#L24736) | CF \|= `0x04` (NORM) or `0x10` (REV): drive group B; `applied_polarity = bit 23` |
| [`0x5D60`](66332A/analysis/firmware.asm#L24753), [`0x5D69`](66332A/analysis/firmware.asm#L24762), [`0x5D6F`](66332A/analysis/firmware.asm#L24768), [`0x5D75`](66332A/analysis/firmware.asm#L24774) | Combinations of the above with CD bit `0x02`; that bit follows `0x881AE6` bit 27 and is not relay-related |
| `0x5C53` | No action |

**Only the relay-table path reaches the CF relay-drive bits `0x02`, `0x04`, `0x10` and `0x20`.** When the probe says "absent", the no-relay table only zeroes, enables or disables the output (CD bit `0x01`, DACs). In this case **the presence bit gates the hardware actions directly**, not only the command parser. The ROM does not say whether groups A and B are, for example, the output contacts and the sense contacts.

### Modelled sequences (from the ROM tables)

The [demo script](#demo760py) walks the real tables. Relevant output:

```text
-- relay, OUTP:REL:POL REV while on: present=1 start state=0 OUTP=1 REL(bit22)=1 POL(bit23)=1 relcmd=0
   triple 0x64BE: next= 2 delay=NV@0x403>>16      action=0x5CFC  CD=0x01 CF=0x06
   triple 0x64C4: next= 3 delay=6 ticks           action=0x5D10  CD=0x00 CF=0x0E
   triple 0x64CA: next= 4 delay=6 ticks           action=0x5D38  CD=0x00 CF=0x0C
   triple 0x64D0: next= 5 delay=20 ticks          action=0x5D4A  CD=0x00 CF=0x08
   triple 0x64D3: next= 4 delay=20 ticks          action=0x5D4F  CD=0x00 CF=0x18
   triple 0x64CD: next= 3 delay=6 ticks           action=0x5D3D  CD=0x00 CF=0x38
   triple 0x64C7: next= 2 delay=6 ticks           action=0x5D23  CD=0x01 CF=0x30
   triple 0x64C1: next= 1 delay=NV@0x403&0xFFFF   action=0x5CB7  CD=0x01 CF=0x30
   triple 0x64BB: next= 0 delay=0 (block on event) action=0x5CB7  CD=0x01 CF=0x30
```

**Polarity change while on.** The sequence is:

1. Zero the output.
2. Disable it.
3. Release group A, then group B.
4. Drive B, then A, with the reverse bits.
5. Re-enable the output and restore the setpoints.

This is the guide's (p. 57) "the output voltage is set to 0 during the time that the relays are changing polarity".

```text
-- relay, OUTP:REL ON while on: present=1 start state=11 OUTP=1 REL(bit22)=1 POL(bit23)=1 relcmd=1
   triple 0x64E5: next=10 delay=20 ticks          action=0x5D69  CD=0x01 CF=0x18
   triple 0x64EB: next= 8 delay=6 ticks           action=0x5D60  CD=0x01 CF=0x38
   triple 0x64F1: next= 0 delay=6 ticks           action=0x5D1E  CD=0x01 CF=0x30
   triple 0x64BB: next= 0 delay=0 (block on event) action=0x5CB7  CD=0x01 CF=0x30
```

**`OUTP:REL ON` with the output already on** closes the relays **without** zeroing the output. This is the guide's "If the dc source is supplying power to a load, that power will appear at the relay contacts during switching."

Settled states: with the relay present, state 0 (output on, relays closed), 11 (output on, relays open), 5 (off, open) and 4 (off, closed). Without the relay: 0 (on) and 3 (off). [`FUN_5D7D`](66332A/analysis/firmware.asm#L24784) reports "output on and settled" as `state == 0 || state == 11` when present and `state == 0` otherwise; it is called from `0x27D2` and `0x6D54`.

**Edge case (static observation, not observed on hardware).** The no-relay index `state + 4*in` is not range-checked against the 8-entry table. If the probe changed from present to absent while the task was in states 4..11, indices up to 15 would read the first entries of the relay table at `0x6514`, which still point to valid triples.

## `*RST`, `*RCL`, power-on and `RLYPON`

- [`FUN_00000812`](66332A/analysis/firmware.asm#L2175) (callers `0x6246` and `0x7090`) chooses between two paths.
  - **COMP language active** (`@0x421 & 0x80000000`): it calls [`FUN_8FF`](66332A/analysis/firmware.asm#L2430) = [`FUN_90A(0)`](66332A/analysis/firmware.asm#L2443). That routine copies the 16-word state at `0x880410` to `0x881AD7`. It then rebuilds `0x881AE6`: output bit 0 is set, bit 22 is set **from the `RLYPON` NVRAM bit** (`(NV[0x3E] & 0x100) << 14`), and bits 27 and 29 are set. The output on/off comes from NVRAM bit 7 (`PON`) at [`0x942`](66332A/analysis/firmware.asm#L2499). COMP `CLR` takes the same path.
  - **Otherwise:** it calls [`FUN_6114(0x880410)`](66332A/analysis/firmware.asm#L25739). That merges the saved bit 22, calls `FUN_5965(saved & 1, 1)` (NORelay semantics), and [`FUN_6144`](66332A/analysis/firmware.asm#L25789) copies the 16-word record, including polarity bit 23, while preserving the live bits 0 and 22.
- **Neither path calls the presence predicate.** Recall and reset always restore the relay and polarity bits in RAM. The probe then decides, inside the sequencer, whether they reach the hardware.
- The guide's *RST values (`OUTP:REL OFF`, `OUTP:REL:POL NORM`, p. 72) and COMP initial conditions (`RELAY 1`, `RLYPON 1`, `POL 1`, p. 83) describe the record's contents. The default contents of the `0x880410` record were not decoded here.

## Relation to `*OPT?`

`*OPT?` (see [SCPI.md](SCPI.md#opt-handling)) returns NVRAM word `0x8803FA` and **does not call `FUN_3FF9`**. Its answer is therefore not evidence of whether the relay board is fitted, and changing the stored option number does not enable or disable the relay commands.

## Signed voltage → relay polarity (firmware A.02.03)

**Goal.**
- **Option 760 fitted and `OUTP:REL:POL AUTO` selected:** a signed voltage, entered over SCPI or on the front panel, selects the relay polarity. Negative selects `REV`; zero or positive selects `NORM`.
- **Manual mode (`OUTP:REL:POL NORM|REV`, the default) or option absent:** behaviour is the stock behaviour.

This was implemented as a proof-of-concept firmware revision **A.02.03**:

| File | Content |
|---|---|
| [patch/signed_voltage.s](66332A/patch/signed_voltage.s) | Model-specific source plus the shared includes ([panel_limits.inc](common/panel_limits.inc), [relay_mode.inc](common/relay_mode.inc), [panel_menu.inc](common/panel_menu.inc)): 755 words at `0xD400..0xD6F2` |
| [patch/build_a0203.py](66332A/patch/build_a0203.py) | Assembles, checks and splices; writes the image and [patch_log.txt](66332A/patch/build/patch_log.txt) |
| [patch/build/](66332A/patch/build) | `signed_voltage.bin` (cached code blob), `signed_voltage.lst` (objdump listing), `symbols.json`, `patch_log.txt` |
| [66332A-A.02.03.BIN](66332A/66332A-A.02.03.BIN) | Patched image, SHA-256 `1f55346ee97cc39cb40726c0843fc424eac9e0b97cf31c2565ec662786971cac` |
| [patch/verify/](66332A/patch/verify) | Ghidra disassembly verifier, Ghidra emulation harness, listing cross-check, [saved results](66332A/patch/verify/results) |

**The image has not been programmed into a device or run on an instrument.** The evidence below is static analysis plus Ghidra p-code emulation of the patched routines. The original `66332A-A.01.03.BIN` is unchanged (SHA-256 `187d6ec1…fc82f`).

### Relay polarity mode: `OUTP:REL:POL NORM|REV|AUTO`

| Command / item | A.02.03 |
|---|---|
| `OUTP:REL:POL NORM` / `REV` | **Manual mode.** Clears the stored AUTO preference, then runs the stock polarity setter. Every addition below is disabled; the unit behaves as A.01.03. |
| `OUTP:REL:POL AUTO` | **AUTO mode.** Sets the stored preference; keeps the currently programmed polarity and posts nothing to the sequencer. The sign of the next voltage decides the polarity. |
| `OUTP:REL:POL?` | Manual: `NORM` or `REV`. AUTO: `AUTO_NORM` or `AUTO_REV` (the programmed polarity). |
| Front-panel `RELAY` polarity item | Choices `NORM`, `REV`, `AUTO`, with the same effect as the SCPI command. |
| COMP `POL 0` / `POL 1` | Same as `OUTP:REL:POL REV` / `NORM`: leaves AUTO. |
| Option 760 absent | `OUTP:REL:POL …` and `OUTP:REL:POL?` return `-241` (stock "Hardware missing"). Nothing is stored. A stored AUTO preference has no effect. |

**Persistence.** The preference is bit `AUTO_BIT` = **10** of the CONFIG flags word (`DIAG:EEPR?` word `0x3E` = 62 on the 66332A, RAM mirror `0x880422`). The bit number is defined once, in [relay_mode.inc](common/relay_mode.inc) (`.set AUTO_BIT, 10`); every mask is derived from it. [getnvram.py](getnvram.py) has a matching `RELAY_AUTO_BIT`. No stock use of bits 10–31 was found ([CALIBRATION_EXPORT.md](CALIBRATION_EXPORT.md)). The mode therefore survives power cycles, `*RST`, `*RCL` and `*SAV`, which do not touch the CONFIG word. A fresh or stock-written EEPROM has bit 10 clear: manual mode.

**Writing.** Only an actual mode change writes. The patch updates the RAM mirror, then runs the same sequence as COMP `RLYPON` ([`0x0A8B`](66332A/analysis/firmware.asm)): NVRAM lock `FUN_9B0F(4,0)`, pair write `FUN_2B10(0x3D, 0x880421, 2)`, section checksum `FUN_2B77(0x3D)`, unlock `FUN_9B45(4)`. The stock EEPROM writer returns no status, so neither does the mode change. Selecting the current mode again does nothing.

**Side effects of a real mode change.** Both front-panel voltage limits are cleared, because their meaning (signed or not) changes. When leaving AUTO, a pending signed trigger (`VTRIG_PEND` 5/7) becomes the stock pending value 1 with the same magnitude, and an idle opposite-sign `VTRIG` marker becomes a magnitude. Leaving AUTO via `NORM`/`REV` then programs that polarity.

**Measurements.** An acquisition started in manual mode is tagged *untagged* (3). Fetching it after switching to AUTO returns error 603 (as for a mixed sweep), because its polarity is unknown; start a new acquisition. In manual mode the tag is ignored and readings are never negated.

### Behaviour

The right column applies only in AUTO with the option fitted.

| Area | A.01.03, and A.02.03 in manual mode or without the option | A.02.03 in AUTO with Option 760 |
|---|---|---|
| `VOLT <v>` | Stock range check, nominal minimum 0 V | Negative selects REV; zero or positive selects NORM. The stock range check validates the magnitude before either setting changes. |
| `VOLT MIN` / `MAX` | 0 V / `Vmax` | `−Vmax` (REV) / `+Vmax` (NORM) |
| `VOLT?` | `VSET` | `VSET`, negated when the *programmed* polarity (`0x881AE6` bit 23) is `REV` |
| `VOLT? MIN` / `MAX` | 0 / `Vmax` | `−Vmax` / `+Vmax` |
| `VOLT:TRIG <v>` | pending value `v`; `-222` if negative | pending value `|v|` and pending polarity; both are applied at the trigger |
| `VOLT:TRIG?` | `VTRIG` | `VTRIG` with the pending sign, or the programmed sign if nothing is pending |
| `*SAV` / `*RCL` | Stock 16-word layout; patched recall without the option reads a marked trigger voltage as a magnitude | Both immediate and triggered voltages retain their queried signs. Recall does not arm or stage a trigger. |
| `*TRG`, two `…:IMMediate` trigger handlers | apply pending `VTRIG` | apply pending `VTRIG` **and** its polarity together |
| Front-panel `VOLT` | 0 … `Vmax`, arrows and knob stop at 0 | `−Vmax` … `+Vmax`, arrows and knob cross zero; the getter returns the signed value (display rendering not checked) |
| `MEAS`/`FETC:VOLT[:DC]?` and `MEAS`/`FETC:CURR[:DC]?`, each with `:MAX?`, `:MIN?`, `:HIGH?`, `:LOW?` | unchanged | Use the polarity of the acquisition, not that of the later query. REV mirrors MAX/MIN and HIGH/LOW before negation. A mixed sweep returns error 603 without writing a scalar result. |
| Front-panel meter V and I, each with MAX/MIN/HIGH/LOW | unchanged | Uses the current applied polarity for negation and mirroring, not the SCPI acquisition tag. |
| `OUTP:REL:POL NORM\|REV\|AUTO` | `NORM`/`REV` stock; `AUTO` enters AUTO mode | `NORM`/`REV` leave AUTO (see above); `AUTO` again does nothing |

`Vmax` is the nominal endpoint, not a strict cutoff. The stock validator allows about 10 ppm tolerance: at a nominal 20.475 V, `VOLT -20.4751` is accepted with Option 760. A rejected request returns `-222` without changing the setpoint or polarity.

The revision strings change in A.02.03 whether or not the option is fitted:

| String | A.01.03 | A.02.03 |
|---|---|---|
| `*IDN?` revision, front-panel `ROM:` | `A.01.03` | `A.02.03` |
| COMP `ROM?` | `B00 B00` | `A02 A03` |

Not changed:
- current settings (`CURR`, `CURR:TRIG`, front-panel `CURR`) and the `CC+`/`CC-` status bits. The current limit is not signed: the relay is after the regulator and reversal never reprograms the current DACs ([`0x5C6D`](66332A/analysis/firmware.asm#L24498) derives both from the magnitude). See [the README](README.md#more-details);
- `ACDC` (RMS) and array readings, for voltage and current;
- COMP `VSET`, calibration and the other internal callers of `FUN_6799`, which stay positive-only;
- the default state used by `*RST`.

### Design: translate the sign at the entry points, reuse the sequencer

The firmware already does everything needed to reverse the output safely; it only lacks a signed user interface:

- `VSET` (`0x881AD7`) and a **pending** `VTRIG` (`0x881AD8`) hold magnitudes. An idle `VTRIG` restored from a saved state can also encode a sign difference; it is not a pending DAC value.
- `0x881AE6` bit 23 is the programmed polarity. The [sequencer](#the-outputrelay-sequencer-task) compares it with `@0x19D6`, the polarity the relays are currently switched to. On a mismatch it runs the existing sequence: zero → disable → release → drive the reverse bits → enable → restore the setpoints. Only the relay-table path does this, and that path is used only when the probe reports the option present.
- Negative values are rejected in exactly one place, the range check [`FUN_5015`](66332A/analysis/firmware.asm#L21137)`(min, v, max)`. [`FUN_6799`](66332A/analysis/firmware.asm#L27517) and [`FUN_66A1`](66332A/analysis/firmware.asm#L27243) call it with `min = @0x1B20` = 0.0.

So the patch converts `v` into `(bit 23 = v < 0, magnitude = |v|)` at every user-facing setter, and converts back at every getter. **`FUN_6799` itself is not patched.** It still stores `VSET`, copies it to `VTRIG` when nothing is pending, and posts its events:
- [`FUN_5BC6`](66332A/analysis/firmware.asm#L24316) sets `@0x19C2 = 1` and posts `FUN_9C62(0, 2, 0x10)`;
- [`FUN_5C4A`](66332A/analysis/firmware.asm#L24456) posts `FUN_9C62(0, 2, 8)`, the event the sequencer waits on.

The SCPI voltage setters and setpoint queries use the presence probe [`FUN_3FF9`](66332A/analysis/firmware.asm#L16857) and delegate to the stock handlers without the option. Measurements do not probe. The sequencer initializes applied polarity to NORM; only its relay action sets REV.

**Buffered scalar readings.** `sv_acq_open` records applied polarity in `0x88198C` when it publishes the SCPI descriptor (`0x8817C9`) to the timer ISR. If applied polarity changes while that descriptor is active (state 2–4), `sv_relay_applied` marks the acquisition mixed. Switching back does not clear it. A reversal after completion (state 1) leaves the tag alone; the next SCPI acquisition replaces it. The five scalar handlers consult the tag only after their stock model checks and acquisition wait. The five current scalar handlers have the same frame and the same statistic cells, so their success paths branch to the same routines. The current DC handler originally loaded its statistic via `@0x198C` (`0x5093`); since that cell is now the tag, `sv_meas_dc` uses `0x5093` as an immediate, and the `.cinit` word that initializes `0x88198C` (`BE97`) is set to the NORM tag. This is conservative over the active sweep, not per-sample sign tracking. The panel meters use their own descriptor.

**Saved trigger sign.** Save snapshots the 16 words under the stock interrupt mask. If a signed trigger is pending and its polarity differs from the snapshot's immediate polarity (bit 23 of word 15), it negates only the **copy** of word 1. The stock write and checksum then run. Recall aborts the trigger before copying the record. With the option fitted, the idle query applies the restored immediate polarity to word 1: a negative word means *opposite sign*. Without the option, patched recall normalizes that word to a magnitude. Legacy nonnegative records keep their meaning. **Stock firmware does not decode the new marker:** do not rely on a marked slot after downgrading.

### Hook points

Each splice is one ROM word and the builder asserts its old value. The [generated patch log](66332A/patch/build/patch_log.txt) lists the original word, replacement and target for every site. Key sites are:

| Purpose | Stock word addresses |
|---|---|
| SCPI immediate and triggered voltage setters/queries | `1DAD`, `1DB0`, `1D8F`, `1D92` |
| Trigger apply (`IMM`, `IMM`, `*TRG`) | `72AE`, `7306`, `77C2` |
| Acquisition publication / applied relay change | `5613`, `5D5E` |
| Scalar voltage success paths (DC, MAX, MIN, HIGH, LOW) | `5398`, `543C`, `5465`, `53EA`, `5413` |
| Scalar current success paths (DC, MAX, MIN, HIGH, LOW) | `52A0`, `5344`, `536D`, `52F2`, `531B` |
| Initialize the reclaimed RAM word as the NORM tag | `BE97` |
| Save snapshot / finish idle recall | `619C`, `6159` |
| Front-panel voltage editor | `BF97`, `BF98` |
| Protect list / heap ceiling / common reset | `3400`, `C191`, `0813` |
| User-window checks before stock arrow / knob clamps | `48CE`, `48D6` / `602D`, `603A` |
| Final annunciator OR (display only) | `4B5C` |
| Front-panel meter getters, V (DC, MAX, MIN, HIGH, LOW) | `BC9A`, `BCA4`, `BCAE`, `BCB8`, `BCC2` |
| Front-panel meter getters, I (DC, MAX, MIN, HIGH, LOW) | `BC9B`, `BC9F`, `BCA9`, `BCB3`, `BCBD` |
| `OUTP:REL:POL` setter / query / response table | `1F94`, `1F97`, `1F90` |
| `.cinit` choice table `0x880103` (strings, values) | `B959`, `B95A` |
| `.cinit` front-panel `RELAY` polarity object (getter, setter) | `BECE`, `BECF` |
| COMP `POL` calls of the stock setter `FUN_5B14` | `0A7E`, `0A83` |
| Revision strings | `BE2E`, `C546..C54C` |

Notes on the hooks:
- **SCPI handlers** are called by the parser at [`0x8E0E`](66332A/analysis/firmware.asm#L37805) (`CALLU R4`), in task context.
- **`.cinit` words** are copied to RAM at boot, so those hooks take effect from power-on.
- **[`FUN_7795`](66332A/analysis/firmware.asm#L31857) is referenced only by the three `CALL` words above.** A search of every ROM word for the low 24 bits `0x7795`, and of the listing for relative branches, found nothing else. So every trigger path passes through `sv_trigger`.
- The **front-panel object** is `{getter, setter, *min, *max}`:
  - The knob handler [`FUN_5FCB`](66332A/analysis/firmware.asm#L25397) calls the getter at `0x6011` **before** it reads `*+AR4(2)` (the min pointer) at `0x602A`, clamps, and calls the setter at `0x6041`.
  - This is why `sv_fp_get` rewrites the min pointer to `&−Vmax` on every call.
  - The keypad handler [`FUN_488A`](66332A/analysis/firmware.asm#L19138) uses those physical bounds for in-field arrow steps. Enter goes to the panel setter; only that setter applies the user window before invoking the ordinary voltage programmer.

### Front-panel voltage window

See [usage and reset/recall behavior](README.md#front-panel-voltage-limits). The two new [menu descriptors](common/panel_menu.inc) use the VOLT formatter and its model mask, not the relay-option gate. The Protect key's list is still null-terminated; its two original entries are first. The original VOLT object is not shared by the calibration items. The [step hooks](common/panel_limits.inc) identify the actual getter before changing a value; other numeric editors keep their stock bounds.

The eight reserved words are `0x8832F8` (active bits: LO=1, HI=2), `F9/FA` (user LO/HI), `FB` (physical minimum for the limit editors), `FC/FD` (flash start tick and active flag), and two spare words. Raw DSP floats plus separate active bits preserve small limits without a subtract/add round trip through `Vmax`; integer zero in RAM is **not** DSP floating-point zero.

```c
model_lo = option760 ? -Vmax : 0;
lo = active_lo ? max(user_lo, model_lo) : model_lo;
hi = active_hi ? max(user_hi, model_lo) : Vmax;
// VOLT step with a window; for Enter, use the request as both old and requested.
v = old < lo ? lo : old > hi ? hi : clamp(requested, lo, hi);
// LO and HI editors use [model_lo, hi] and [lo, Vmax] respectively.
```

The display task's ordinary refresh ORs `0x100` into the composed word for 1,000 RTOS ticks after the last clamp. The stock protection-delay path at `5BB2..5BB5` scales seconds by 1,000 for the same RTOS. Unsigned tick subtraction handles wraparound. No display I/O runs in an ISR, and the real protection word (`0x8805EF`) is never overwritten by the patch.

The reset vector runs the stock full RAM test before `.cinit`, leaving the active and flash flags zero. There are no stock initializers or direct variable references in the reserved span: the only literal pointers into it are the RAM-test end (unchanged) and heap ceiling (lowered by eight). The stock startup tables allocate nine task stacks (2,400 words), their descriptors/headers (144), the initial stack (300), one queue and its buffer (33), and semaphore/event/timer tables (91). After heap header overhead this leaves approximately 1,778 words on A and 1,719 on B. This is a startup estimate, not a measured runtime high-water mark.

The front-panel `*RST` object (`0x880080`), SCPI reset and language switch all reach the common reset. Recall checks the restored signed immediate voltage after the 16-word copy; a staged trigger voltage does not participate.

### Patch routines (C reconstruction of `signed_voltage.s`)

```c
/* RAM, DP = 0x88: VMAX @0x3FD, VSET @0x1AD7, VTRIG @0x1AD8, VMIN0 @0x1B20 (= 0.0),
   OUTSTATE @0x1AE6 (bit 23 = programmed polarity), POL_APPLIED @0x19D6,
   TRIG_ARMED @0x1C9F, VTRIG_PEND @0x1CA1, BIG @0x63F (= 1e20). */
#define ABSENT() (!relay_option_present())                        /* FUN_3FF9 */

static float sv_pval(const Param *p)            /* keyword MIN/MAX -> -/+Vmax */
{ return p->type == 2 ? (p->ival ? VMAX : -VMAX) : p->fval; }

static float sv_vset_signed(void)
{ return (OUTSTATE >> 23) & 1 ? -VSET : VSET; }

int sv_apply(float v)                           /* SCPI VOLT and front-panel setter */
{
    int rev = v < 0; float mag = fabsf(v);
    if (FUN_5015(VMIN0, mag, VMAX)) return -31;                   /* -222, nothing changed */
    int ie = irq_enter();                                         /* 0x87FF2B: IE = @0x1D2E */
    OUTSTATE = (OUTSTATE & 0xFF7FFFFF) | rev << 23;
    VSET = mag;
    irq_leave(ie);                                                /* FUN_8EC1 */
    return FUN_6799(mag);                       /* stores VSET, VTRIG if not pending, posts 0x10 and 8 */
}

int sv_volt_set(Param *p)          { if (ABSENT()) return FUN_667A(p);  return sv_apply(sv_pval(p)); }
int sv_fp_set(float v)             { if (active_limits) v = panel_clamp(v); return ABSENT() ? FUN_6799(v) : sv_apply(v); }

int sv_volt_q(Param *p, float *out)
{
    if (ABSENT()) return FUN_668D(p, out);
    *out = p->type == 2 ? sv_pval(p) : sv_vset_signed();
    return 0;
}

int sv_vtrig_set(Param *p)
{
    if (ABSENT()) return FUN_66A1(p);
    float v = sv_pval(p), mag = fabsf(v);
    int pend = v < 0 ? 7 : 5;          /* bit 0 pending (as before), bit 2 "signed", bit 1 REV */
    if (FUN_5015(VMIN0, mag, VMAX)) return -31;
    int ie = irq_enter(); VTRIG = mag; VTRIG_PEND = pend; irq_leave(ie);
    return 0;
}

int sv_vtrig_q(Param *p, float *out)
{
    if (ABSENT()) return FUN_66C2(p, out);
    if (p->type == 2) { *out = sv_pval(p); return 0; }
    int rev = (VTRIG_PEND & 4) ? (VTRIG_PEND >> 1) & 1 : (OUTSTATE >> 23) & 1;
    *out = rev ? -VTRIG : VTRIG;
    return 0;
}

int sv_trigger(void)               /* replaces CALL FUN_7795 at 0x72AE, 0x7306, 0x77C2 */
{
    if (TRIG_ARMED == 1 && (VTRIG_PEND & 4)) {        /* bit 2 is only set by sv_vtrig_set */
        int ie = irq_enter();
        OUTSTATE = (OUTSTATE & 0xFF7FFFFF) | ((VTRIG_PEND >> 1) & 1) << 23;
        VSET = VTRIG;
        irq_leave(ie);
    }
    return FUN_7795();             /* br: VSET = VTRIG again, clear pending, post event 8 */
}

/* X in {DC, MAX, MIN, HIGH, LOW}; mirror(X) = DC, MIN, MAX, LOW, HIGH */
int scalar_success_X(float *out)                      /* after stock acquisition wait */
{
    int tag = ACQ_POL;
    if (tag == MIXED) return 0x57;                    /* error 603, no result written */
    float v = aggregate(SCPI_BUFFER, tag == REV ? mirror(X) : X);
    *out = tag == REV && fabsf(v) < BIG ? -v : v;
    return 0;
}
float sv_mtr_X(float *out)                            /* front-panel meter getters */
{
    if (POL_APPLIED != 1) return orig_X(out);
    orig_mirror_X(out);
    if (fabsf(*out) < BIG) *out = -*out;
    return *out;
}

float sv_fp_get(float *out)        /* front-panel VOLT object 0x881B26, word +2 = min pointer */
{
    if (ABSENT()) { FP_VOLT.min = &VMIN0; return FUN_678F(out); }  /* its .cinit value 0x881B20 */
    FP_VOLT.min = sv_minptr();     /* &-Vmax in ROM vtab, or &VMIN0 if VMAX is not listed */
    return *out = sv_vset_signed();
}
```

`vtab` holds `{+Vmax, −Vmax}` pairs in C3x single precision. The builder checks all nine model-table entries against it. The front-panel minimum must be a pointer to a constant, which is why the table is in ROM. See the [linked listing](66332A/patch/build/signed_voltage.lst) for `vtab`, the common setter (`ap_ok`) and the save/recall routines.

### Ordering, interrupts and task context

- **Polarity and magnitude are committed together.** Each commit runs between the firmware's own [`0x87FF2B`](66332A/analysis/firmware.asm#L56657) and [`FUN_8EC1`](66332A/analysis/firmware.asm#L37991), so the sequencer never sees a new polarity with an old magnitude or the reverse:
  - `0x87FF2B` is `TRAPU 0`. Its handler sets `R0 = IE` and `IE = @0x1D2E`, then returns with `RETIU`.
  - `FUN_8EC1` restores `IE` from its argument.

  The wrappers do **not** call `FUN_5B14` (`OUTP:REL:POL`) followed by `FUN_6799`. That order would post two events and could let the sequencer switch the relays with the old magnitude in between.
- **Event posting is unchanged.** The only events are the ones `FUN_6799` or `FUN_7795` post anyway, after the commit. The sequencer then runs its normal polarity-change sequence with the new `VSET`, which zeroes the output while the relays move.
- **Task context.**
  - The three trigger call sites are SCPI set handlers (`*TRG`, two `IMM`), so they run in task context like `VOLT`.
  - The original paths already enter the same `TRAPU` critical section in that context: `FUN_667A → FUN_6799 → FUN_5BC6/FUN_5C4A → FUN_9C62 → 0x87FF2B`, and `FUN_7795 → FUN_5C4A → FUN_9C62 → 0x87FF2B`.
  - `IRQ_ENTER`'s `RETIU` sets `GIE = 1` as it does there, so it adds no new interrupt state.
- **Recall is not a trigger.** Only a pending trigger voltage can be applied to `VSET`. Staging a new value replaces the idle record word with a magnitude before marking it pending.
- **SCPI acquisition tags follow applied polarity, not commands.** Descriptor publication and relay-state updates use the stock interrupt mask. No instructions were added to the per-sample ISR.

### Building

GNU binutils 2.43.1 was built for `tic4x-coff` (macOS arm64). The installed tree is kept in [tools/tic4x-coff-binutils-2.43.1](66332A/tools/tic4x-coff-binutils-2.43.1) and runs from there. To rebuild it on another machine:

```sh
curl -LO https://ftp.gnu.org/gnu/binutils/binutils-2.43.1.tar.xz
tar xf binutils-2.43.1.tar.xz && mkdir build && cd build
../binutils-2.43.1/configure --target=tic4x-coff --prefix="$PWD/../inst" \
  --disable-nls --disable-werror --disable-gdb --disable-gdbserver --disable-gprofng \
  --disable-sim --with-system-zlib --without-zstd
make MAKEINFO=true -j8 && make MAKEINFO=true install
```

From the `66332A/` directory:

```sh
TIC4X_PREFIX="$PWD/tools/tic4x-coff-binutils-2.43.1/bin/tic4x-coff-" python3 patch/build_a0203.py   # or tic4x-coff-as/ld on PATH
python3 patch/build_a0203.py --use-cache    # no toolchain: reuse patch/build/signed_voltage.bin
```

When changing `signed_voltage.s` or any shared `common/*.inc`:
1. Rebuild with the toolchain; `--use-cache` refuses a stale blob.
2. Rerun all three verifiers (see [Verification](#verification)).
3. Update the expected SHA, the hook table and the quoted outputs in this file.
4. Refresh `patch/verify/results/`.

The script:
1. checks the input SHA-256;
2. assembles with `-mcpu=32`, links at `0xD400`, and records the source SHA-256 in `symbols.json` (`--use-cache` refuses a blob built from a different source);
3. requires the cave `0xD3F1..0xFFFF` to be erased;
4. checks `vtab` against every model;
5. asserts each old hook word, then writes the image and the log.

Both build paths produce byte-identical images; the full digest is in the [build log](66332A/patch/build/patch_log.txt).

Relative branches in the source use labels only. Absolute targets use `br`/`call`, as advised in [ROM_PATCHING.md](ROM_PATCHING.md#gnu-binutils-tic4x). objdump prints wrong targets for `call`/`br` (`0x62`/`0x60`) in linked COFF; the build script corrects those lines in the saved listing.

### Verification

Ghidra headless verification, from the `66332A/` directory. The project directory must not contain a path element starting with `.`. If the TMS320C3x extension is not installed in your Ghidra profile, point `XDG_CONFIG_HOME` at a directory (under your home, again without a `.` element) that contains `ghidra/ghidra_<version>_PUBLIC/Extensions/TMS320C3x` as a symlink to `ghidra/TMS320C3x`:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
headless=/opt/homebrew/opt/ghidra/libexec/support/analyzeHeadless
P=/tmp/ghv0203; mkdir -p $P
for s in VerifyA0203Disasm EmulateA0203; do
  "$headless" $P V0203 -import "$PWD/66332A-A.02.03.BIN" -loader BinaryLoader \
    -processor TMS320C3x:LE:32:default -noanalysis -scriptPath "$PWD/patch/verify" \
    -postScript $s.java "$PWD/patch/build/symbols.json" -deleteProject \
    | sed -n "s/^INFO  $s.java> \(.*\) (GhidraScript) *\$/\1/p" > "$P/$s.txt"
  tail -1 "$P/$s.txt"
done
python3 patch/verify/compare_listing.py --ghidra "$P/VerifyA0203Disasm.txt"
diff "$P/EmulateA0203.txt" patch/verify/results/emulate_A0203.txt   # expected: no output
```

Each Ghidra run takes 1–2 minutes. Instead of `XDG_CONFIG_HOME`, the extension can be linked once into the user profile (`~/Library/ghidra/ghidra_12.2_PUBLIC/Extensions/TMS320C3x` on macOS); restart Ghidra after changing it. Import a single file, not a directory: `-import <dir>` imports every file in it. To run scripts against the existing analysed project instead of a fresh import, use `analyzeHeadless "$PWD" HP66332A -process -readOnly -noanalysis -scriptPath <dir> -postScript X.java args…`.

The saved outputs are in [patch/verify/results](66332A/patch/verify/results). Without `--ghidra`, `compare_listing.py` reads the saved disassembly result.

1. **Disassembly and ABI check** ([VerifyA0203Disasm.java](66332A/patch/verify/VerifyA0203Disasm.java), [result](66332A/patch/verify/results/verify_disasm_A0203.txt)):
   - Decodes the whole cave with Ghidra's TMS320C3x module.
   - Traverses the patch routines and checks:
     - stack balance at each `RETSU` and tail branch;
     - no delayed branches or delay-slot hazards;
     - callee-saved `R4..R7`, `AR3..AR7`, `DP` written only after being saved.
   - Checks every hook word and its target symbol, and both version strings.

   ```text
   HOOK 77c2 : CALL 0x0000d461 -> sv_trigger OK
   VERSION .cinit revision "A.02.03", COMP ROM? "A02 A03"
   RESULT PASS
   ```
2. **Independent decoding cross-check** ([compare_listing.py](66332A/patch/verify/compare_listing.py)). Ghidra's decoding and GNU objdump's agree word for word, and every raw word equals the image:

   ```text
   instructions compared: 669, data words (vtab and menu): 86, mismatches: 0
   RESULT PASS
   ```
3. **Emulation** ([EmulateA0203.java](66332A/patch/verify/EmulateA0203.java), [result](66332A/patch/verify/results/emulate_A0203.txt)).

   *What runs:* each patched routine and the original routines it calls (`FUN_667A..66C2`, `FUN_678F`, `FUN_6799`, `FUN_5015`, `FUN_7795`, `FUN_8EC1`) run in Ghidra's p-code emulator.

   *Machine state:* RAM is seeded from all 304 `.cinit` records, plus runtime values for `Vmax`, `VSET` and the other runtime words. Every CPU register is zeroed first. Any uninitialized read counts as a failure.

   *Stubs:* the option probe, interrupt-mask entry, event posters, acquisition wait and aggregate, meter getters and state I/O. The panel tests run the stock numeric editor and knob handler; they model its integer divide/remainder helpers and stub the display formatter. They do not simulate ADC samples, physical keys, the display bus or EEPROM.

   *Checked after every call:*
   - `R0`, `*out`, and a full RAM diff against the expected changes;
   - the call order;
   - that patch writes to `VSET`, `VTRIG`, `OUTSTATE` and `VTRIG_PEND` happen with `IE` masked;
   - stack balance, callee-saved registers, and that `IE` is restored.

   *Register initialization:* every base register is zeroed in `reset()`, because register offset `0x105` (`LV`) and the upper half of `R0E` are otherwise read uninitialized.

   *Emulator corrections:* Ghidra's `CALL` pushes the return address in byte units, so the harness converts it to the word address the C32 pushes. This is the `return-address corrections` line in the output. Use the supplied C3x processor module: its conditional loads skip the assignment, not the remaining delay slots of the enclosing branch. The stock numeric editor uses these instructions when clamping arrow steps.

   The [per-case results](66332A/patch/verify/results/emulate_A0203.txt) include stable NORM and REV fetches after reversal, mixed rejection even after switching back, and recovery on the next stable sweep. The five current scalar handlers are checked in NORM (unchanged result), in REV (negated and mirrored) and for a mixed sweep (error 603), and the current meter objects are checked to point at the patched getters. For each of the four immediate/staged polarity pairs the harness compares all 16 saved words, recalls the record, checks idle flags and `VOLT:TRIG?`, and saves it again. It also checks marked records without the option.

   ```text
   INFO return-address corrections (CALL pushes inst_next in byte units): 2457
   INFO memory faults: none
   RESULT PASS (395 passed, 0 failed)
   ```
   The [shared panel cases](66332A/patch/verify/PanelLimitChecks.java) exercise both option states: menu availability, ordered limits, Enter, arrows and knob detents inside and outside the window, the exact-bound/no-flash case, tick wrap and preservation of genuine protection. They also exercise the front-panel reset descriptor, signed recall, unrestricted SCPI `VOLT`, and the ordinary no-limit range error.
4. **Image diff:** 811 changed words: 755 at `0xD400..0xD6F2`, plus the 56 splice, data and revision words in the [build log](66332A/patch/build/patch_log.txt). The stock image is unchanged.

### Limitations and open points

- **No hardware execution.** The emulation stubs the probe, the event posting, the RTOS scheduler and the measurement hardware. It does not run:
  - the sequencer task and the relay timing;
  - the physical keypad scan, encoder, or display transport.
- **Sense wiring is assumed.** The reading negation is presentation only: it assumes Option 760 reverses the output and sense paths together, so the internal ADC still sees a positive voltage. Check this with a DMM on the output terminals.
- **Front-panel display not checked.** Display width with a leading `-` (for example `-20.475`) and keypad sign entry are untested.
- **Min pointer at boot.** It keeps its `.cinit` value (0 V) until the `VOLT` getter has run once with the option present. Until then, an in-field arrow step is clamped at 0 V, the A.01.03 behaviour.
- **Extra cost.**
  - **Serial probes:** each `VOLT`, `VOLT?`, `VOLT:TRIG`, `VOLT:TRIG?` and front-panel getter/setter call in AUTO mode runs one serial `0xCC` probe, even on units without the option. Manual mode reads only the NVRAM CONFIG bit and does not probe. The getter runs on display refresh. The `MEAS`/meter wrappers do not probe. Caching the probe result is a possible improvement.
  - **Stack and time under the interrupt mask:** save copies 16 words before restoring the mask. Task stack margins and interrupt latency have not been measured on hardware.
- **Not covered:** array and `ACDC` (RMS) readings, current settings, `CC+`/`CC-`, COMP `VSET`, calibration. Calibrate in NORM.
- **External software.** Anything that checks the COMP `ROM?` reply (`B00 B00`) or the `*IDN?` revision will see the new values.

### Bench test (suggested, cautious)

Follow the [programming workflow](ROM_PATCHING.md#assembly-and-patching-workflow) in ROM_PATCHING.md. Keep the original device.

1. **Prepare the device.** Program `66332A-A.02.03.BIN` into a separate, compatible device and verify the read-back hash.
2. **First power-up**, output open or on a dummy load. `*IDN?` should end in `A.02.03`. Then check `*TST?`, `SYST:ERR?` and the front-panel `ROM:` display.
3. **Unit without Option 760.** `VOLT -5` must still give `-222`. `VOLT 5`, `VOLT?`, `MEAS:VOLT?` and the front panel must behave as in A.01.03. `OUTP:REL:POL AUTO` must give `-241`.
4. **Unit with Option 760, manual mode.** `OUTP:REL:POL?` → `NORM` or `REV` after first power-up. `VOLT -2` → `-222`; `OUTP:REL:POL REV; VOLT 2` → DMM −2 V, `VOLT?` → `2`, `MEAS:VOLT?` ≈ `2` (stock).
5. **Unit with Option 760, AUTO.** Send `OUTP:REL:POL AUTO`; `OUTP:REL:POL?` → `AUTO_NORM` or `AUTO_REV`. Power-cycle and check that AUTO persists. Use a resistive load, `CURR` low, a DMM on the output terminals, and the output on.
   1. `VOLT 2` → DMM +2 V.
   2. `VOLT -2` → the output drops to 0 V, the relays switch, and the DMM reads −2 V.
   3. Then expect `OUTP:REL:POL?` → `AUTO_REV`, `VOLT?` → `-2`, `MEAS:VOLT?` ≈ `-2`, and the meter shows `-2.0…`.
   4. `VOLT 0` → `NORM`.
   5. `VOLT:TRIG -3; :INIT; *TRG` → −3 V.
   6. Turn the knob through zero.
   7. Repeat with remote sense connected.
   8. `OUTP:REL:POL NORM` → manual NORM; `VOLT?` positive again.
6. **Panel limits, with output disabled first, in AUTO:** check that `VLIM:LO -20.000` fits the display; check LO/HI ordering and both editor directions. Confirm bit `0x100` really is `Prot`, that exceeding a bound flashes for about a second, and that expiry never hides an existing protection indication. Repeat with no relay board using positive limits.

## Limits

- **Static analysis only.** Nothing was executed on the DSP or on an instrument. The A.02.03 patch was checked by disassembly and Ghidra emulation only; see [its limitations](#limitations-and-open-points).
- **Not identified:**
  - The far-end device and its pinout.
  - The physical meaning of status bits 0 and 3.
  - Which relay contacts groups A and B are.
  - What CF bit `0x08` does.
  - The `FUN_9A2C` tick length.
  - `FUN_6DDF`, which is treated as an inhibit condition from how it is used.
- **The sequence model tracks only latch bits.** DAC writes and the bit-27 / CD `0x02` branch (taken as 0) are not modelled.
- To confirm on hardware: put a logic analyser on the C32 serial port 0 lines (FSX/DX/CLKX/DR). During `OUTP:REL?` you should see a `0xCC` frame followed by an idle frame whose reply has bit 18 (status bit 2) low on an Option 760 unit.

## Appendix: firmware quick reference (A.01.03 / A.02.03)

**Conventions.** ROM byte offset = word × 4. `DP = 0x88`, so `@0x1AE6` is RAM `0x881AE6`. Arguments are pushed right to left (`*-AR3(2)` is argument 1), the result is in `R0`, and `R4..R7`, `AR3..AR7` and `DP` are callee-saved. Floats are in TI format.

**ROM layout**
- `.cinit` records start at `0xB877` (304 records).
- RAM code: ROM `0xD271..0xD3F0` is copied to `0x87FE00`.
- Free ROM: `0xD3F1..0xD3FF` and, in A.02.03, `0xD560..0xFFFF` (10,912 erased words).
- Revision string `A.0x.03` at `0xBE2B..` (the changed digit is `0xBE2E`); COMP `ROM?` reply at `0xC546..0xC54C`, one character per word.

**SCPI.** Handlers are dispatched by `CALLU R4` at `0x8E0E`. In a descriptor, the set handler is at +2 and the query handler at +5. `*OPT?` (`0x076C`) returns RAM `0x8803FA` as decimal.

**Voltage and relay RAM**

| Word | Meaning |
|---|---|
| `@0x1AD7` | VSET (magnitude) |
| `@0x1AD8` | VTRIG (pending magnitude; a negative idle word after recall means the sign differs from the immediate polarity) |
| `@0x3FD` | Vmax |
| `@0x1B20` | 0.0 V, the stock minimum |
| `@0x1B28` | Pointer to the front-panel VOLT minimum |
| `@0x1AE6` bit 23 | Programmed polarity (1 = REV) |
| `@0x19D6` | Applied polarity |
| `@0x198C` | A.02.03 SCPI acquisition polarity: 0 NORM, 1 REV, 2 mixed |
| `@0x1CA1` | VTRIG pending flags |
| `@0x1C9F` | Trigger armed |

**Routines**

| Routine | Role |
|---|---|
| `FUN_3FDF` / `FUN_3FF9` | Send the `0xCC` probe / return 1 if Option 760 is present |
| `FUN_6799` | Voltage setter: stores VSET and posts the sequencer |
| `FUN_7795` | Applies pending trigger values |
| `FUN_5015` | Range check `(min, v, max)` |
| `FUN_9C62` | Posts an event; may reschedule |
| `FUN_5BC6`, `FUN_5C4A` | Post to the sequencer |
| `0x87FF2B` (`TRAPU 0`) / `FUN_8EC1(arg)` | `R0 = IE; IE = @0x1D2E` / restore `IE` |

**Interactive helper.** `python3 -i 66332A/tools/helpers/rom.py`, then `s()`, `find()`, `refs()`, `cinit()` and `ti2f()`.

## Appendix: commands and scripts used

### demo760.py

This is a self-contained model that reads only the ROM image. Run from the `66332A/` directory: `python3 demo760.py 66332A-A.01.03.BIN`.

```python
#!/usr/bin/env python3
"""Static model of the Relay Option 760 presence probe and relay sequencer (66332A A.01.03).
Reads only the ROM image; nothing is executed on the DSP."""
import struct, sys

W = struct.unpack('<65536I', open(sys.argv[1], 'rb').read())

RAM, a = {}, 0xB877                       # .cinit: {count, dest, words...}, ends with count 0
while W[a]:
    n, d = W[a], W[a + 1]
    RAM.update({d + i: W[a + 2 + i] for i in range(n)})
    a += 2 + n
direct = lambda off: RAM.get(0x880000 + off)   # "@off" with DP = 0x88

print('== 0xCC transaction template (@0x5CC) ==')
t = direct(0x5CC)
print(f'@0x5CC -> 0x{t:06X}')
for i in range(0, 9, 3):
    typ, tx, dly = (RAM.get(t + i + k, 0) for k in range(3))
    if typ == 0:
        print('  type=0 end of list'); break
    print(f'  type={typ} tx=0x{tx:06X} delay={dly}' + ('  <- DRR0 word captured to 0x8805B0' if typ == 1 else ''))

print('== FUN_00003ff9 over sample replies ==')
for rx in (0x000000, 0x040000, 0xFB0000, 0xFF0000):
    status = (rx >> 16) & 0xFF                 # FUN_00003fdf
    present = ((status >> 2) ^ 1) & 1          # FUN_00003ff9
    print(f'rx=0x{rx:06X} status=0x{status:02X} bit2={(status >> 2) & 1} -> relay option present={present}')

NOREL, REL = direct(0x19DE), direct(0x19DF)
D = {0x8819D2: '0 (block on event)', 0x8819D3: '6 ticks', 0x8819D4: '20 ticks',
     0x8819D5: 'NV@0x403>>16', 0x8819DB: 'NV@0x403&0xFFFF'}
print(f'== sequencer tables: @0x19DE -> 0x{NOREL:04X}, @0x19DF -> 0x{REL:04X} ==')


def act(addr, L, pol):
    if addr in (0x5CCA, 0x5D23): L['CD'] |= 0x01
    if addr in (0x5CFF, 0x5D10): L['CD'] &= ~0x03
    if addr in (0x5D69, 0x5D6F): L['CD'] &= ~0x02
    if addr in (0x5D0B, 0x5D10): L['CF'] |= 0x08
    if addr in (0x5D1E, 0x5D23): L['CF'] &= ~0x08
    if addr == 0x5D38: L['CF'] &= ~0x22
    if addr == 0x5D4A or addr == 0x5D6F: L['CF'] &= ~0x14
    if addr in (0x5D3D, 0x5D60): L['CF'] |= 0x20 if pol else 0x02
    if addr in (0x5D4F, 0x5D69):
        L['CF'] |= 0x10 if pol else 0x04
        L['applied'] = pol


def run(title, present, state, L, out_on, relay, pol, relcmd=0):
    print(f'-- {title}: present={present} start state={state} OUTP={out_on} REL(bit22)={relay} POL(bit23)={pol} relcmd={relcmd}')
    for _ in range(12):
        if not present:
            p = W[NOREL + state + 4 * out_on]
        else:
            idx = out_on | (2 if relcmd else 0) | (4 if pol != L['applied'] else 0) | (8 if relay else 0)
            relcmd = 0
            p = W[REL + state + 12 * idx]
        state, dptr, fn = W[p], W[p + 1], W[p + 2]
        act(fn, L, pol)
        print(f'   triple 0x{p:04X}: next={state:2d} delay={D[dptr]:<17} action=0x{fn:04X}  CD=0x{L["CD"]:02X} CF=0x{L["CF"]:02X}')
        if dptr == 0x8819D2:
            return state


L = {'CD': 0, 'CF': 0x08, 'applied': 0}        # after init: 5CFF, 5D38, 5D0B, 5D4A
s = run('no relay, OUTP ON', 0, 3, dict(L), 1, 1, 0)
run('no relay, OUTP OFF', 0, s, {'CD': 1, 'CF': 0x08, 'applied': 0}, 0, 0, 0)
s = run('relay, OUTP ON', 1, 5, L, 1, 1, 0)
s = run('relay, OUTP:REL:POL REV while on', 1, s, L, 1, 1, 1)
s = run('relay, OUTP OFF', 1, s, L, 0, 0, 1)
s = run('relay, OUTP ON,NOR', 1, s, L, 1, 0, 1)
s = run('relay, OUTP:REL ON while on', 1, s, L, 1, 1, 1, relcmd=1)
```

Full output:

```text
== 0xCC transaction template (@0x5CC) ==
@0x5CC -> 0x880589
  type=2 tx=0xCC0000 delay=1
  type=1 tx=0x800000 delay=3  <- DRR0 word captured to 0x8805B0
  type=0 end of list
== FUN_00003ff9 over sample replies ==
rx=0x000000 status=0x00 bit2=0 -> relay option present=1
rx=0x040000 status=0x04 bit2=1 -> relay option present=0
rx=0xFB0000 status=0xFB bit2=0 -> relay option present=1
rx=0xFF0000 status=0xFF bit2=1 -> relay option present=0
== sequencer tables: @0x19DE -> 0x650C, @0x19DF -> 0x6514 ==
-- no relay, OUTP ON: present=0 start state=3 OUTP=1 REL(bit22)=1 POL(bit23)=0 relcmd=0
   triple 0x6503: next= 1 delay=NV@0x403&0xFFFF   action=0x5CCA  CD=0x01 CF=0x08
   triple 0x6509: next= 0 delay=0 (block on event) action=0x5CB7  CD=0x01 CF=0x08
-- no relay, OUTP OFF: present=0 start state=0 OUTP=0 REL(bit22)=0 POL(bit23)=0 relcmd=0
   triple 0x64FA: next= 2 delay=NV@0x403>>16      action=0x5CFC  CD=0x01 CF=0x08
   triple 0x6500: next= 3 delay=0 (block on event) action=0x5CFF  CD=0x00 CF=0x08
-- relay, OUTP ON: present=1 start state=5 OUTP=1 REL(bit22)=1 POL(bit23)=0 relcmd=0
   triple 0x64D3: next= 4 delay=20 ticks          action=0x5D4F  CD=0x00 CF=0x0C
   triple 0x64CD: next= 3 delay=6 ticks           action=0x5D3D  CD=0x00 CF=0x0E
   triple 0x64C7: next= 2 delay=6 ticks           action=0x5D23  CD=0x01 CF=0x06
   triple 0x64C1: next= 1 delay=NV@0x403&0xFFFF   action=0x5CB7  CD=0x01 CF=0x06
   triple 0x64BB: next= 0 delay=0 (block on event) action=0x5CB7  CD=0x01 CF=0x06
-- relay, OUTP:REL:POL REV while on: present=1 start state=0 OUTP=1 REL(bit22)=1 POL(bit23)=1 relcmd=0
   triple 0x64BE: next= 2 delay=NV@0x403>>16      action=0x5CFC  CD=0x01 CF=0x06
   triple 0x64C4: next= 3 delay=6 ticks           action=0x5D10  CD=0x00 CF=0x0E
   triple 0x64CA: next= 4 delay=6 ticks           action=0x5D38  CD=0x00 CF=0x0C
   triple 0x64D0: next= 5 delay=20 ticks          action=0x5D4A  CD=0x00 CF=0x08
   triple 0x64D3: next= 4 delay=20 ticks          action=0x5D4F  CD=0x00 CF=0x18
   triple 0x64CD: next= 3 delay=6 ticks           action=0x5D3D  CD=0x00 CF=0x38
   triple 0x64C7: next= 2 delay=6 ticks           action=0x5D23  CD=0x01 CF=0x30
   triple 0x64C1: next= 1 delay=NV@0x403&0xFFFF   action=0x5CB7  CD=0x01 CF=0x30
   triple 0x64BB: next= 0 delay=0 (block on event) action=0x5CB7  CD=0x01 CF=0x30
-- relay, OUTP OFF: present=1 start state=0 OUTP=0 REL(bit22)=0 POL(bit23)=1 relcmd=0
   triple 0x64BE: next= 2 delay=NV@0x403>>16      action=0x5CFC  CD=0x01 CF=0x30
   triple 0x64C4: next= 3 delay=6 ticks           action=0x5D10  CD=0x00 CF=0x38
   triple 0x64CA: next= 4 delay=6 ticks           action=0x5D38  CD=0x00 CF=0x18
   triple 0x64D0: next= 5 delay=20 ticks          action=0x5D4A  CD=0x00 CF=0x08
   triple 0x64D6: next= 5 delay=0 (block on event) action=0x5C53  CD=0x00 CF=0x08
-- relay, OUTP ON,NOR: present=1 start state=5 OUTP=1 REL(bit22)=0 POL(bit23)=1 relcmd=0
   triple 0x64D9: next= 6 delay=NV@0x403&0xFFFF   action=0x5CCA  CD=0x01 CF=0x08
   triple 0x64DF: next=11 delay=0 (block on event) action=0x5CB7  CD=0x01 CF=0x08
-- relay, OUTP:REL ON while on: present=1 start state=11 OUTP=1 REL(bit22)=1 POL(bit23)=1 relcmd=1
   triple 0x64E5: next=10 delay=20 ticks          action=0x5D69  CD=0x01 CF=0x18
   triple 0x64EB: next= 8 delay=6 ticks           action=0x5D60  CD=0x01 CF=0x38
   triple 0x64F1: next= 0 delay=6 ticks           action=0x5D1E  CD=0x01 CF=0x30
   triple 0x64BB: next= 0 delay=0 (block on event) action=0x5CB7  CD=0x01 CF=0x30
```

### Disassembling the `.word` ranges

The relay action routines and the serial helpers are `.word` in [firmware.asm](66332A/analysis/firmware.asm). They were decoded read-only from the existing project with this Ghidra script:

```java
//@category Firmware
import ghidra.app.script.GhidraScript;
import ghidra.app.util.PseudoDisassembler;
import ghidra.program.model.address.Address;
import ghidra.program.model.listing.Instruction;

public class Disasm760 extends GhidraScript {
    private Address word(long w) {
        return currentProgram.getAddressFactory().getDefaultAddressSpace().getAddress(w, true);
    }
    @Override public void run() throws Exception {
        PseudoDisassembler d = new PseudoDisassembler(currentProgram);
        String[] args = getScriptArgs();
        for (String r : args) {
            String[] p = r.split("-");
            long a = Long.parseLong(p[0], 16), b = Long.parseLong(p[1], 16);
            println("RANGE " + p[0] + "-" + p[1]);
            for (long x = a; x <= b; x++) {
                Instruction i = null;
                try { i = d.disassemble(word(x)); } catch (Exception e) { }
                int raw = currentProgram.getMemory().getInt(word(x));
                println(String.format("D %06x  %08x  %s", x, raw, i == null ? ".word" : i.toString()));
            }
        }
    }
}
```

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
/opt/homebrew/Cellar/ghidra/12.2/libexec/support/analyzeHeadless "$PWD" HP66332A -process -readOnly -noanalysis \
  -scriptPath "$SCRIPT_DIR" -postScript Disasm760.java 5c6d-5d7c 3dce-3e08 87fe2f-87fe8c > disasm.log 2>&1
grep -E " D [0-9a-f]|RANGE" disasm.log | sed -E 's/.*(RANGE|D )/\1/; s/ \(GhidraScript\) *$//'
```

The `sed` pattern is greedy. It garbles lines whose mnemonic contains `D ` (for example `AND #0x1,R0`), so those lines are not quoted here. Excerpt, exactly as printed (group A release/drive and group B release/drive):

```text
D 005d38  08600022  LDI #0x22,R0
D 005d39  0f200000  PUSH R0
D 005d3a  62003ea4  CALL 0x00003ea4
D 005d3b  18740001  SUBI #0x1,SP
D 005d3c  78800000  RETSU
D 005d3d  08201ae6  LDI @0x1ae6,R0
D 005d3e  1a2019e6  TSTB @0x19e6,R0
D 005d3f  6a060005  BNE 0x00005d45
D 005d40  08610002  LDI #0x2,R1
D 005d41  0f210000  PUSH R1
D 005d42  62003e8e  CALL 0x00003e8e
D 005d43  18740001  SUBI #0x1,SP
D 005d44  78800000  RETSU
D 005d45  08610020  LDI #0x20,R1
D 005d46  0f210000  PUSH R1
D 005d47  62003e8e  CALL 0x00003e8e
D 005d48  18740001  SUBI #0x1,SP
D 005d49  78800000  RETSU
D 005d4a  08600014  LDI #0x14,R0
D 005d4b  0f200000  PUSH R0
D 005d4c  62003ea4  CALL 0x00003ea4
D 005d4d  18740001  SUBI #0x1,SP
D 005d4e  78800000  RETSU
D 005d4f  08201ae6  LDI @0x1ae6,R0
D 005d50  1a2019e6  TSTB @0x19e6,R0
D 005d51  6a060005  BNE 0x00005d57
D 005d52  08610004  LDI #0x4,R1
D 005d53  0f210000  PUSH R1
D 005d54  62003e8e  CALL 0x00003e8e
D 005d55  18740001  SUBI #0x1,SP
D 005d56  6a000004  BU 0x00005d5b
D 005d57  08610010  LDI #0x10,R1
D 005d58  0f210000  PUSH R1
D 005d59  62003e8e  CALL 0x00003e8e
D 005d5a  18740001  SUBI #0x1,SP
```

`@0x19E6` holds `0x800000` (bit 23, polarity), from `.cinit` ROM `0xBF05`. The CF-latch writer `FUN_3E7F` (same run, range `3e13-3ec0`) is:

```text
D 003e7f  0f2c0000  PUSH AR4
D 003e80  082c05be  LDI @0x5be,AR4
D 003e81  08600006  LDI #0x6,R0
D 003e82  0f200000  PUSH R0
D 003e83  082105c1  LDI @0x5c1,R1
D 003e84  0f210000  PUSH R1
D 003e85  0f2c0000  PUSH AR4
D 003e86  6200b649  CALL 0x0000b649
D 003e87  18740003  SUBI #0x3,SP
D 003e88  082005ae  LDI @0x5ae,R0
D 003e89  25a10400  OR3 R0,*+AR4(1),R1
D 003e8a  15410401  STI R1,*+AR4(0x1)
D 003e8b  62003e09  CALL 0x00003e09
D 003e8c  0e2c0000  POP AR4
D 003e8d  78800000  RETSU
```

Other constants quoted above came from the same `.cinit` parser as `demo760.py`: masks `@0x19C5`/`@0x19CE`, table pointers `0x881D0C = 0x8A39` and `0x881D0B = 0x6E0E`, menu-object words, and template pointers. The guide text was extracted from `663x Programming Guide_9018-01225.pdf` with `pypdf` (PDF pages 56, 58, 84–87, 73; printed pages 55, 57, 83–86, 72).
