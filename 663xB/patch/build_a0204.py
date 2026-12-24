#!/usr/bin/env python3
"""Build 663xB-A.02.04.BIN from the stock 663xB A.01.04 image; no hardware I/O."""
import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
BUILD = HERE / "build"
SRC = HERE / "signed_voltage.s"
SHARED = ROOT.parent / "common"
BUNDLED = ROOT.parent / "66332A/tools/tic4x-coff-binutils-2.43.1/bin/tic4x-coff-"
STOCK = "eefbbe4ecf28d7a29a3163ecee0d6e9eb8c7fc9f5c9f36582c762cecadb52c10"
BASE = 0xE300
ROM = struct.Struct("<65536I")
CALL = 0x62000000

DESCRIPTORS = {
    0x1DA1: (0x66EB, "sv_volt_set"), 0x1DA4: (0x66FE, "sv_volt_q"),
    0x1D83: (0x6712, "sv_vtrig_set"), 0x1D86: (0x6733, "sv_vtrig_q"),
    0x20DF: (0x533A, "sv_meas_dc"),  0x20A3: (0x53E3, "sv_meas_max"),
    0x2094: (0x540D, "sv_meas_min"), 0x20C1: (0x538F, "sv_meas_high"),
    0x20B2: (0x53B9, "sv_meas_low"),
    0x2144: (0x523D, "sv_imeas_dc"),  0x2108: (0x52E6, "sv_imeas_max"),
    0x20F9: (0x5310, "sv_imeas_min"), 0x2126: (0x5292, "sv_imeas_high"),
    0x2117: (0x52BC, "sv_imeas_low"),
    # OUTP:REL:POL NORM|REV|AUTO (relay_mode.inc)
    0x1F88: (0x598B, "sv_pol_set"), 0x1F8B: (0x5997, "sv_pol_q"),
    0x1F84: (0x880103, "pol_qdesc"),
}
RAM_HOOKS = {
    0x881B5F: (0x6800, "sv_fp_get"), 0x881B60: (0x680A, "sv_fp_set"),
    0x880512: (0x3194, "sv_mtr_dc"), 0x880518: (0x31D0, "sv_mtr_max"),
    0x88051E: (0x31DF, "sv_mtr_min"), 0x880524: (0x31B2, "sv_mtr_high"),
    0x88052A: (0x31C1, "sv_mtr_low"),
    # current meter objects (main meter obj[1] and the flag-1 items)
    0x880513: (0x3194, "sv_mtr_dc"), 0x880515: (0x31D0, "sv_mtr_max"),
    0x88051B: (0x31DF, "sv_mtr_min"), 0x880521: (0x31B2, "sv_mtr_high"),
    0x880527: (0x31C1, "sv_mtr_low"),
    # OUTP:REL:POL choice table and front-panel RELAY polarity item
    0x880103: (0x134A, "pol_sstr"), 0x880104: (0x134D, "pol_vals"),
    0x8819ED: (0x5B60, "sv_pol_mget"), 0x8819EE: (0x5B71, "sv_pol_apply"),
}
# COMP POL 0/1 call the stock polarity setter; route through sv_pol_apply (leaves AUTO).
POL_CALLS = {0x0A85, 0x0A8A}
TRIGGERS = {0x731D, 0x7372, 0x77FA}


def require(condition, message):
    if not condition:
        raise SystemExit("build_a0204: " + message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def source_digest():
    return digest(b'\0'.join(p.read_bytes() for p in
                             (SRC, SHARED / "panel_limits.inc", SHARED / "relay_mode.inc",
                              SHARED / "panel_menu.inc")))


def compile_patch(prefix):
    with tempfile.TemporaryDirectory() as tmp:
        td = Path(tmp)
        (td / "sv.ld").write_text(f"SECTIONS {{ .text {BASE:#x} : {{ *(.text) }} }}\n")

        def run(tool, *args):
            return subprocess.run([prefix + tool, *args], cwd=td, check=True,
                                  stdout=subprocess.PIPE, text=True).stdout

        run("as", "-mcpu=32", "-I", SHARED, "-o", "sv.o", str(SRC))
        run("ld", "-nostdlib", "-T", "sv.ld", "-o", "sv.out", "sv.o")
        run("objcopy", "-O", "binary", "-j", ".text", "sv.out", "sv.bin")
        blob = (td / "sv.bin").read_bytes()
        symbols = {name: int(addr, 16) for addr, name in re.findall(
            r"^(\w+) [tT] (\w+)$", run("nm", "-n", "sv.out"), re.M)}
        listing = run("objdump", "-dz", "sv.out")
    # COFF objdump can render absolute branch targets as PC-relative.
    listing = re.sub(r"^(\s*[0-9a-f]+:\s+(6[02][0-9a-f]{6})\s+(?:call|br)) .*$",
                     lambda m: f"{m[1]} 0x{int(m[2], 16) & 0xffffff:x}", listing, flags=re.M)
    meta = {"source_sha256": source_digest(), "blob_sha256": digest(blob),
            "base": BASE, "symbols": symbols}
    BUILD.mkdir(exist_ok=True)
    (BUILD / "signed_voltage.bin").write_bytes(blob)
    (BUILD / "signed_voltage.lst").write_text(listing)
    (BUILD / "symbols.json").write_text(json.dumps(meta, indent=1, sort_keys=True) + "\n")
    return blob, meta


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--rom", type=Path, default=ROOT / "663xB-A.01.04.BIN")
    parser.add_argument("--out", type=Path, default=ROOT / "663xB-A.02.04.BIN")
    parser.add_argument("--prefix", help="tic4x-coff- tool prefix (or set TIC4X_PREFIX)")
    parser.add_argument("--use-cache", action="store_true", help="use the saved assembly and symbols")
    args = parser.parse_args()
    raw = args.rom.read_bytes()
    require(digest(raw) == STOCK, f"not the expected A.01.04 ROM: SHA-256 {digest(raw)}")
    if args.out.exists():
        stock = ROOT / "663xB-A.01.04.BIN"
        require(not args.out.samefile(args.rom) and not (stock.exists() and args.out.samefile(stock)),
                "refusing to overwrite stock ROM")
    words = ROM.unpack(raw)
    require(not any(words[0xE2C7:]), "expected zero-filled tail at 0xE2C7")

    if args.use_cache:
        blob = (BUILD / "signed_voltage.bin").read_bytes()
        meta = json.loads((BUILD / "symbols.json").read_text())
    else:
        prefix = args.prefix or os.environ.get("TIC4X_PREFIX") or str(BUNDLED)
        assembler = shutil.which(prefix + "as")
        require(assembler, f"cannot find {prefix}as; specify --prefix or --use-cache")
        blob, meta = compile_patch(str(Path(assembler).absolute())[:-2])
    require(meta["source_sha256"] == source_digest() and meta["blob_sha256"] == digest(blob),
            "stale or damaged assembly cache; rebuild without --use-cache")
    syms = meta["symbols"]
    start, vt, end = (syms[s] for s in ("sv_start", "vtab", "sv_end"))
    require(meta["base"] == start == BASE < vt < end <= len(words) and len(blob) == (end - BASE) * 4,
            "blob/symbol extent mismatch")
    code = [w for w, in struct.iter_unpack("<I", blob)]
    ci = {}  # initialized RAM word -> source ROM word
    r = words[0x42]
    while words[r]:
        n, dst = words[r:r + 2]
        ci.update((dst + i, r + 2 + i) for i in range(n))
        r += n + 2
    require(r == 0xC57A, "unexpected end of .cinit")

    def ram(addr):
        return words[ci[addr]]

    # Six-word model entries, rating pointer at +4; Vmax is rating[6] on B.
    models = [ram(ram(0x8803F7 + 6 * i + 4) + 6) for i in range(8)]
    menu = syms["vl_menu"]
    pairs = dict(zip(code[vt - BASE:menu - BASE:2], code[vt - BASE + 1:menu - BASE:2], strict=True))
    require(set(pairs) == set(models) and len(pairs) == 4, "vtab does not cover the B model table")
    for pos, neg in pairs.items():
        # All four stock maxima have nonzero fractions in TI single format.
        require(neg == ((pos & 0xff000000) | (-pos & 0xffffff)), f"incorrect negative Vmax for {pos:#x}")
    require(ram(0x881B61) == 0x881B59 and ram(0x881B62) == 0x880441, "wrong panel object")
    require(ram(0x881A07) == 0xFF7FFFFF, "wrong polarity mask")
    require(ram(0x8800DA) == 0x8806D2 and ram(0x8800FA) == 0x8806DF, "wrong version pointers")
    require({i for i, w in enumerate(words) if w == CALL | 0x77CD} == TRIGGERS, "trigger caller mismatch")

    new = list(words)
    new[BASE:end] = code
    edits = set()
    log = [f"663xB A.01.04 -> A.02.04\ninput SHA-256 {STOCK}",
           f"cave {BASE:04X}..{end - 1:04X}: {len(code)} words",
           "Vmax (TI words, model-table order): " + " ".join(f"{v:08X}" for v in models)]
    hooks = {**DESCRIPTORS, **{ci[k]: v for k, v in RAM_HOOKS.items()},
             **{k: (CALL | 0x77CD, "sv_trigger") for k in TRIGGERS}}
    hooks[0x6209] = (0x08402101, "sv_save_record")
    hooks[0x61C6] = (0x08211B1F, "sv_recall_idle")
    panel_calls = {0x0818: (0x08600000, "vl_reset"),
                   0x487C: (0x1420061E, "vl_arrow"), 0x4884: (0x1420061E, "vl_arrow"),
                   0x6097: (0x14410301, "vl_knob"), 0x60A4: (0x14410301, "vl_knob")}
    hooks.update(panel_calls)
    hooks[0x4B0A] = (0x1020065E, "vl_annunciators")
    hooks.update({k: (CALL | 0x5B7E, "sv_pol_apply") for k in POL_CALLS})
    for addr, (old, name) in sorted(hooks.items()):
        # pol_* tables live in panel_menu.inc after vtab
        require(words[addr] == old and BASE <= syms[name] < end, f"bad hook {addr:04X}: {name}")
        opcode = (0x60000000 if addr in (0x6209, 0x4B0A) else CALL
                  if addr in TRIGGERS or addr == 0x61C6 or addr in panel_calls
                  or addr in POL_CALLS else 0)
        new[addr] = opcode | syms[name]
        edits.add(addr)
        log.append(f"{addr:04X}  {old:08X} -> {new[addr]:08X}  {name}")
    for addr, old, updated, what in [(0x339E, 0x32CB, menu, "Protect menu list"),
                                     (ci[0x881D67], 0x8832FF, 0x8832F7, "heap limit")]:
        require(words[addr] == old, f"wrong {what} at {addr:04X}")
        edits.add(addr)
        new[addr] = updated
        log.append(f"{addr:04X}  {old:08X} -> {updated:08X}  {what}")
    for dst, old, updated in [(0x8806D2, "A.01.04", "A.02.04"), (0x8806DF, "B01 B01", "A02 A04")]:
        require(all(ram(dst + i) == ord(c) for i, c in enumerate(old + "\0")), f"missing {old}")
        for i, (a, b) in enumerate(zip(old, updated, strict=True)):
            if a != b:
                addr = ci[dst + i]
                edits.add(addr)
                new[addr] = ord(b)
        log.append(f"{ci[dst]:04X}  {old} -> {updated}")
    changed = {i for i, (a, b) in enumerate(zip(words, new)) if a != b}
    require({i for i in changed if not BASE <= i < end} == edits, "unexpected ROM edits outside cave")
    image = ROM.pack(*new)
    args.out.write_bytes(image)
    # AT27C4096 variant: PLCC pin 43 is PGM on the 27C2048 but A17 on the 27C4096,
    # so the image is duplicated into both halves.
    out4096 = args.out.with_name(args.out.stem + "_4096" + args.out.suffix)
    out4096.write_bytes(image * 2)
    log.append(f"{len(changed)} changed words\noutput SHA-256 {digest(image)}\n"
               f"{out4096.name} SHA-256 {digest(image * 2)} (AT27C4096: image twice)")
    (BUILD / "patch_log.txt").write_text("\n".join(log) + "\n")
    print("\n".join(log))


if __name__ == "__main__":
    main()
