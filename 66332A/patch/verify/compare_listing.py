#!/usr/bin/env python3
"""Cross-check Ghidra's decoding of the A.02.03 patch area against the GNU objdump listing.

Inputs:
  * the output of VerifyA0203Disasm.java (lines starting with "G <addr> <word> <instruction>"),
  * patch/build/signed_voltage.lst (objdump -d, fixed by build_a0203.py),
  * patch/build/symbols.json and the patched image.

Every word in [base, sv_end) must appear in both listings with the same raw value as the image.
Instructions must agree after normalisation (case, register aliases R0E->r0, '#' prefixes, number
radix, objdump <symbol> annotations).  The Vmax table and menu are data: only the raw value is compared.
Exit status 0 when everything agrees.
"""
import argparse
import json
import re
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BRANCHES = re.compile(r"^(b[a-z]*|call[a-z]*|br[a-z]*|db[a-z]*|rptb[a-z]*)$")


def norm_ghidra(text):
    m = re.match(r"(\S+)\s*(.*)", text.strip().lower())
    mnem, ops = m.group(1), m.group(2)
    ops = ops.replace("#", "")
    ops = re.sub(r"\b(r[0-7])e\b", r"\1", ops)
    ops = re.sub(r"-?0x[0-9a-f]+", lambda n: str(int(n.group(0), 16)), ops)
    return mnem, ops.replace(" ", "")


def norm_objdump(text):
    m = re.match(r"(\S+)\s*(.*)", re.sub(r"<[^>]*>", "", text).strip().lower())
    mnem, ops = m.group(1), m.group(2)
    ops = re.sub(r"@(?:0x)?([0-9a-f]+)", lambda n: "@" + str(int(n.group(1), 16)), ops)
    if BRANCHES.match(mnem) and re.fullmatch(r"(?:0x)?[0-9a-f]+", ops):
        return mnem, str(int(ops, 16))
    ops = re.sub(r"0x([0-9a-f]+)", lambda n: str(int(n.group(1), 16)), ops)
    return mnem, ops.replace(" ", "")


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--ghidra", default=ROOT / "patch/verify/results/verify_disasm_A0203.txt")
    ap.add_argument("--lst", default=ROOT / "patch/build/signed_voltage.lst")
    ap.add_argument("--symbols", default=ROOT / "patch/build/symbols.json")
    ap.add_argument("--image", default=ROOT / "66332A-A.02.03.BIN")
    a = ap.parse_args()

    sym = json.loads(Path(a.symbols).read_text())
    base, end = sym["base"], sym["symbols"]["sv_end"]
    vtab = sym["symbols"]["vtab"]
    img = Path(a.image).read_bytes()

    def rom(addr):
        return struct.unpack_from("<I", img, addr * 4)[0]

    ghidra = {}
    for line in Path(a.ghidra).read_text().splitlines():
        m = re.match(r"G ([0-9a-f]{6})\s+([0-9a-f]{8})\s+(.*)$", line)
        if m:
            ghidra[int(m.group(1), 16)] = (int(m.group(2), 16), m.group(3))
    objdump = {}
    for line in Path(a.lst).read_text().splitlines():
        m = re.match(r"\s*([0-9a-f]+):\s+([0-9a-f]{8})\s+(.*)$", line)
        if m:
            objdump[int(m.group(1), 16)] = (int(m.group(2), 16), m.group(3))

    errors = []
    insns = data = 0
    for addr in range(base, end):
        if addr not in ghidra or addr not in objdump:
            errors.append(f"{addr:04x}: missing in {'Ghidra' if addr not in ghidra else 'objdump'} listing")
            continue
        (gw, gt), (ow, ot) = ghidra[addr], objdump[addr]
        if not gw == ow == rom(addr):
            errors.append(f"{addr:04x}: raw word Ghidra {gw:08x} objdump {ow:08x} image {rom(addr):08x}")
            continue
        if addr >= vtab:
            data += 1
            if not gt.startswith(".word"):
                errors.append(f"{addr:04x}: vtab word decoded as code by Ghidra: {gt}")
            continue
        insns += 1
        if norm_ghidra(gt) != norm_objdump(ot):
            errors.append(f"{addr:04x}: Ghidra '{gt}' {norm_ghidra(gt)} != objdump '{ot}' {norm_objdump(ot)}")

    for e in errors:
        print("MISMATCH", e)
    print(f"instructions compared: {insns}, data words (vtab and menu): {data}, mismatches: {len(errors)}")
    print("RESULT", "PASS" if not errors else "FAIL")
    return 0 if not errors else 1


if __name__ == "__main__":
    sys.exit(main())
