#!/usr/bin/env python3
"""Build firmware A.02.03 (OUTP:REL:POL AUTO: signed voltage -> Relay Option 760 polarity) for the
HP/Agilent/Keysight 66332A from the original A.01.03 EEPROM image.

Steps:
  1. check the input image (SHA-256 of 66332A-A.01.03.BIN),
  2. assemble/link signed_voltage.s at 0xD400 with GNU binutils tic4x-coff
     (or reuse the cached blob in patch/build/ when the toolchain is missing),
  3. check the code cave is erased, the Vmax table and every model's Vmax,
  4. patch the hook words (each old value is asserted) and version strings,
  5. write 66332A-A.02.03.BIN (27C2048), 66332A-A.02.03_4096.BIN (27C4096,
     image duplicated into both halves) and patch/build/patch_log.txt.

The input file is only read. Nothing is flashed.

Usage:
  python3 patch/build_a0203.py [--rom IN.BIN] [--out OUT.BIN]
                               [--prefix /path/to/tic4x-coff-] [--use-cache]
The toolchain prefix may also be given in the TIC4X_PREFIX environment variable.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SRC = os.path.join(HERE, 'signed_voltage.s')
CACHE = os.path.join(HERE, 'build')
SHARED = Path(ROOT).parent / 'common'

ORIG_SHA256 = '187d6ec1519be3da28678c3fdec4fd9eba6dbb97b11d05023873309e495fc82f'
NWORDS = 0x10000
BASE = 0xD400
CAVE_END = 0x10000           # 0xD3F1..0xFFFF is erased (0xFFFFFFFF) in A.01.03
ERASED = 0xFFFFFFFF
CINIT = 0xB877               # first .cinit record
MODEL_TABLE = 0x8803AE       # 9 entries of 6 words; word 4 -> rating record
MODEL_COUNT = 9
RATING_VMAX = 5              # rating record word 5 = Vmax (copied to @0x3FD)

# (ROM word, original value, symbol or None, new value if symbol is None, comment)
CALL = 0x62000000            # CALL addr24
BR = 0x60000000
HOOKS = [
    (0x3400, 0x332D, 'vl_menu', None, 'Protect menu list'),
    (0xC191, 0x8832FF, None, 0x8832F7, 'reserve eight words above the heap'),
    (0x0813, 0x08200421, 'vl_reset', CALL, 'common reset'),
    (0x4B5C, 0x1020062B, 'vl_annunciators', BR, 'final annunciator composition'),
    (0x48CE, 0x142005EB, 'vl_arrow', CALL, 'editor decrement'),
    (0x48D6, 0x142005EB, 'vl_arrow', CALL, 'editor increment'),
    (0x602D, 0x14410301, 'vl_knob', CALL, 'knob decrement'),
    (0x603A, 0x14410301, 'vl_knob', CALL, 'knob increment'),
    (0x1DAD, 0x667A, 'sv_volt_set', None, 'SCPI VOLT handler'),
    (0x1DB0, 0x668D, 'sv_volt_q', None, 'SCPI VOLT? handler'),
    (0x1D8F, 0x66A1, 'sv_vtrig_set', None, 'SCPI VOLT:TRIG handler'),
    (0x1D92, 0x66C2, 'sv_vtrig_q', None, 'SCPI VOLT:TRIG? handler'),
    (0x72AE, CALL | 0x7795, 'sv_trigger', CALL, 'FUN_72AC: CALL FUN_7795'),
    (0x7306, CALL | 0x7795, 'sv_trigger', CALL, 'FUN_7300: CALL FUN_7795'),
    (0x77C2, CALL | 0x7795, 'sv_trigger', CALL, '*TRG handler 0x77BE: CALL FUN_7795'),
    (0x5398, 0x0821198C, 'sv_meas_dc', BR, 'after successful voltage acquisition: DC'),
    (0x543C, 0x08211992, 'sv_meas_max', BR, 'after successful voltage acquisition: MAX'),
    (0x5465, 0x08211993, 'sv_meas_min', BR, 'after successful voltage acquisition: MIN'),
    (0x53EA, 0x08211990, 'sv_meas_high', BR, 'after successful voltage acquisition: HIGH'),
    (0x5413, 0x08211991, 'sv_meas_low', BR, 'after successful voltage acquisition: LOW'),
    (0x52A0, 0x0821198C, 'sv_meas_dc', BR, 'after successful current acquisition: DC'),
    (0x5344, 0x08211992, 'sv_meas_max', BR, 'after successful current acquisition: MAX'),
    (0x536D, 0x08211993, 'sv_meas_min', BR, 'after successful current acquisition: MIN'),
    (0x52F2, 0x08211990, 'sv_meas_high', BR, 'after successful current acquisition: HIGH'),
    (0x531B, 0x08211991, 'sv_meas_low', BR, 'after successful current acquisition: LOW'),
    (0xBE97, 0x5093, None, 0, 'initialize reclaimed DC pointer cell as NORM acquisition tag'),
    (0x5613, 0x152A07C7, 'sv_acq_open', CALL, 'publish SCPI acquisition descriptor and polarity'),
    (0x5D5E, 0x152019D6, 'sv_relay_applied', CALL, 'invalidate active sweep on actual reversal'),
    (0x619C, 0x08402101, 'sv_save_record', BR, 'snapshot the 16-word state before NVRAM write'),
    (0x6159, 0x08211AE6, 'sv_recall_idle', CALL, 'interpret restored idle trigger value'),
    (0x1F94, 0x5921, 'sv_pol_set', None, 'SCPI OUTP:REL:POL handler'),
    (0x1F97, 0x592D, 'sv_pol_q', None, 'SCPI OUTP:REL:POL? handler'),
    (0x1F90, 0x880103, 'pol_qdesc', None, 'OUTP:REL:POL? response table (AUTO_ prefix)'),
    (0xB959, 0x135D, 'pol_sstr', None, '.cinit 0x880103 polarity keywords + AUTO'),
    (0xB95A, 0x1360, 'pol_vals', None, '.cinit 0x880104 polarity values + AUTO'),
    (0xBECE, 0x5AF6, 'sv_pol_mget', None, '.cinit 0x8819B4 panel RELAY polarity getter'),
    (0xBECF, 0x5B07, 'sv_pol_apply', None, '.cinit 0x8819B5 panel RELAY polarity setter'),
    (0x0A7E, CALL | 0x5B14, 'sv_pol_apply', CALL, 'COMP POL 0: reverse, leaves AUTO'),
    (0x0A83, CALL | 0x5B14, 'sv_pol_apply', CALL, 'COMP POL 1: normal, leaves AUTO'),
    (0xBF97, 0x678F, 'sv_fp_get', None, '.cinit 0x881B26 front-panel VOLT getter'),
    (0xBF98, 0x6799, 'sv_fp_set', None, '.cinit 0x881B27 front-panel VOLT setter'),
    (0xBC9A, 0x316D, 'sv_mtr_dc', None, '.cinit 0x8804CE meter V getter'),
    (0xBCA4, 0x31A9, 'sv_mtr_max', None, '.cinit 0x8804D4 meter V MAX getter'),
    (0xBCAE, 0x31B8, 'sv_mtr_min', None, '.cinit 0x8804DA meter V MIN getter'),
    (0xBCB8, 0x318B, 'sv_mtr_high', None, '.cinit 0x8804E0 meter V HIGH getter'),
    (0xBCC2, 0x319A, 'sv_mtr_low', None, '.cinit 0x8804E6 meter V LOW getter'),
    (0xBC9B, 0x316D, 'sv_mtr_dc', None, '.cinit 0x8804CF meter I getter'),
    (0xBC9F, 0x31A9, 'sv_mtr_max', None, '.cinit 0x8804D1 meter I MAX getter'),
    (0xBCA9, 0x31B8, 'sv_mtr_min', None, '.cinit 0x8804D7 meter I MIN getter'),
    (0xBCB3, 0x318B, 'sv_mtr_high', None, '.cinit 0x8804DD meter I HIGH getter'),
    (0xBCBD, 0x319A, 'sv_mtr_low', None, '.cinit 0x8804E3 meter I LOW getter'),
    # version: .cinit "A.01.03" (RAM 0x88069F..) -> "A.02.03"
    (0xBE2E, ord('1'), None, ord('2'), '.cinit revision string A.01.03 -> A.02.03'),
]
# COMP-language "ROM?" reply, one character per word: "B00 B00" -> "A02 A03"
COMP_ROM = (0xC546, 'B00 B00', 'A02 A03')
VERSION_CONTEXT = [(0xBE2B + i, ord(ch)) for i, ch in enumerate('A.01.03\0')]

REQUIRED = sorted({h[2] for h in HOOKS if h[2]} | {'sv_start', 'sv_end', 'vtab'})


def die(msg):
    sys.exit('build_a0203: ERROR: ' + msg)


def ti2f(w):
    """TMS320C3x 32-bit single precision word -> Python float."""
    e = (w >> 24) & 0xFF
    if e == 0x80:
        return 0.0
    if e & 0x80:
        e -= 256
    s = (w >> 23) & 1
    f = w & 0x7FFFFF
    if s:
        return -(2.0 - f / 2.0**23) * 2.0**e
    return (1.0 + f / 2.0**23) * 2.0**e


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def source_digest():
    return sha256(b'\0'.join(p.read_bytes() for p in
                             (Path(SRC), SHARED / 'panel_limits.inc', SHARED / 'relay_mode.inc',
                              SHARED / 'panel_menu.inc')))


def cinit_map(words):
    m = {}
    a = CINIT
    while words[a]:
        n, dst = words[a], words[a + 1]
        for i in range(n):
            m[dst + i] = words[a + 2 + i]
        a += 2 + n
    return m


def find_prefix(arg):
    cands = [arg, os.environ.get('TIC4X_PREFIX'), 'tic4x-coff-']
    for p in cands:
        if not p:
            continue
        if shutil.which(p + 'as') and shutil.which(p + 'ld'):
            return p
    return None


def fix_listing(text):
    """binutils 2.43 tic4x objdump prints the absolute 24-bit targets of BR/CALL
    (0x60xxxxxx/0x62xxxxxx) as if they were PC-relative; print the real target."""
    def repl(m):
        word = int(m.group(2), 16)
        return '%s%s \t%s 0x%x' % (m.group(1), m.group(2), m.group(3), word & 0xFFFFFF)
    return re.sub(r'^(\s+[0-9a-f]+:\t)(6[02][0-9a-f]{6}) \t(br|call) \S+(?: <[^>]*>)?$', repl, text, flags=re.M)


def assemble(prefix):
    src_sha = source_digest()
    with tempfile.TemporaryDirectory() as td:
        obj, out, ld = (os.path.join(td, n) for n in ('sv.o', 'sv.out', 'sv.ld'))
        binf = os.path.join(td, 'sv.bin')
        with open(ld, 'w') as f:
            f.write('SECTIONS { .text 0x%X : { *(.text) } }\n' % BASE)
        subprocess.run([prefix + 'as', '-mcpu=32', '-I', SHARED, '-o', obj, SRC], check=True)
        subprocess.run([prefix + 'ld', '-nostdlib', '-T', ld, '-o', out, obj], check=True)
        subprocess.run([prefix + 'objcopy', '-O', 'binary', '-j', '.text', out, binf], check=True)
        nm = subprocess.run([prefix + 'nm', '-n', out], check=True, capture_output=True, text=True).stdout
        listing = subprocess.run([prefix + 'objdump', '-dz', out], check=True,
                                 capture_output=True, text=True).stdout
        blob = open(binf, 'rb').read()
    listing = fix_listing(listing)
    syms = {}
    for line in nm.splitlines():
        m = re.match(r'([0-9a-fA-F]+) ([tT]) (\S+)$', line)
        if m and m.group(3) != '.text':
            syms[m.group(3)] = int(m.group(1), 16)
    os.makedirs(CACHE, exist_ok=True)
    open(os.path.join(CACHE, 'signed_voltage.bin'), 'wb').write(blob)
    json.dump({'source_sha256': src_sha, 'base': BASE, 'symbols': syms},
              open(os.path.join(CACHE, 'symbols.json'), 'w'), indent=1, sort_keys=True)
    open(os.path.join(CACHE, 'signed_voltage.lst'), 'w').write(listing)
    return blob, syms, 'assembled with %sas' % prefix


def load_cache():
    try:
        blob = open(os.path.join(CACHE, 'signed_voltage.bin'), 'rb').read()
        meta = json.load(open(os.path.join(CACHE, 'symbols.json')))
    except OSError:
        die('no tic4x-coff toolchain found and no cached blob in patch/build/')
    if meta['source_sha256'] != source_digest():
        die('patch/build/ cache is stale (patch source changed); rebuild with the toolchain')
    if meta['base'] != BASE:
        die('cached blob was linked at another base')
    return blob, meta['symbols'], 'cached blob patch/build/signed_voltage.bin'


def main():
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--rom', default=os.path.join(ROOT, '66332A-A.01.03.BIN'))
    ap.add_argument('--out', default=os.path.join(ROOT, '66332A-A.02.03.BIN'))
    ap.add_argument('--prefix', help='binutils prefix, e.g. /opt/tic4x/bin/tic4x-coff-')
    ap.add_argument('--use-cache', action='store_true', help='do not run the assembler')
    a = ap.parse_args()

    raw = open(a.rom, 'rb').read()
    if sha256(raw) != ORIG_SHA256:
        die('%s is not the expected A.01.03 image (SHA-256 %s)' % (a.rom, sha256(raw)))
    words = list(struct.unpack('<%dI' % NWORDS, raw))
    log = ['66332A firmware A.01.03 -> A.02.03 (signed voltage / Relay Option 760 polarity)',
           'input  %s  sha256 %s' % (os.path.basename(a.rom), sha256(raw))]

    prefix = None if a.use_cache else find_prefix(a.prefix)
    blob, syms, how = assemble(prefix) if prefix else load_cache()
    log.append('code   ' + how)
    missing = [s for s in REQUIRED if s not in syms]
    if missing:
        die('missing symbols: %s' % ', '.join(missing))
    if len(blob) % 4:
        die('blob is not a whole number of words')
    code = list(struct.unpack('<%dI' % (len(blob) // 4), blob))
    if syms['sv_start'] != BASE or syms['sv_end'] != BASE + len(code):
        die('blob/symbol mismatch: start %#x end %#x len %d' % (syms['sv_start'], syms['sv_end'], len(code)))
    if BASE + len(code) > CAVE_END:
        die('code does not fit the cave')
    if any(w != ERASED for w in words[0xD3F1:CAVE_END]):
        die('cave 0xD3F1..0xFFFF is not erased in the input image')

    # Vmax table: {+Vmax, -Vmax} pairs must be exact negations and cover every model.
    vt = syms['vtab']
    npairs = (syms['vl_menu'] - vt) // 2
    pairs = [(code[vt - BASE + 2 * i], code[vt - BASE + 2 * i + 1]) for i in range(npairs)]
    for pos, neg in pairs:
        if ti2f(neg) != -ti2f(pos) or ti2f(pos) <= 0:
            die('vtab pair %#010x/%#010x is not {+v, -v}' % (pos, neg))
    ci = cinit_map(words)
    model_vmax = []
    for i in range(MODEL_COUNT):
        rec = ci[ci[MODEL_TABLE + 6 * i + 4] + RATING_VMAX]
        model_vmax.append(rec)
        if rec not in [p for p, _ in pairs]:
            die('model entry %d Vmax %#010x (%g V) missing from vtab' % (i, rec, ti2f(rec)))
    log.append('vtab   ' + ', '.join('%#010x/%#010x (%+.3f/%+.3f V)' % (p, n, ti2f(p), ti2f(n)) for p, n in pairs))
    log.append('models Vmax of all %d model-table entries: %s' % (
        MODEL_COUNT, ', '.join('%.3f' % ti2f(v) for v in model_vmax)))

    new = list(words)
    new[BASE:BASE + len(code)] = code
    log.append('cave   0x%04X..0x%04X (%d words) <- signed_voltage.s' % (BASE, BASE + len(code) - 1, len(code)))
    log.append('')
    log.append('word    old         new         purpose')
    for addr, old, sym, val, what in HOOKS:
        if words[addr] != old:
            die('word %#06x is %#010x, expected %#010x (%s)' % (addr, words[addr], old, what))
        nv = (val | syms[sym]) if sym and val else (syms[sym] if sym else val)
        new[addr] = nv
        log.append('0x%04X  0x%08X  0x%08X  %s%s' % (addr, old, nv, what, ' -> ' + sym if sym else ''))
    for addr, ch in VERSION_CONTEXT:
        if addr != 0xBE2E and words[addr] != ch:
            die('revision string context at %#06x changed' % addr)
    addr, old_s, new_s = COMP_ROM
    for i, (o, n) in enumerate(zip(old_s, new_s)):
        if words[addr + i] != ord(o):
            die('COMP ROM? string at %#06x is not %r' % (addr, old_s))
        new[addr + i] = ord(n)
    if words[addr + len(old_s)] != 0:
        die('COMP ROM? string is not NUL terminated')
    log.append('0x%04X  "%s"   "%s"   COMP ROM? reply (one char per word, 0x%04X..0x%04X)' % (
        addr, old_s, new_s, addr, addr + len(old_s) - 1))

    changed = [i for i in range(NWORDS) if new[i] != words[i]]
    expected = set(range(BASE, BASE + len(code))) | {h[0] for h in HOOKS} | \
        {addr + i for i, (o, n) in enumerate(zip(old_s, new_s)) if o != n}
    if set(changed) != expected:
        die('unexpected changed words: %s' % sorted(set(changed) ^ expected))
    out = struct.pack('<%dI' % NWORDS, *new)
    if os.path.abspath(a.out) == os.path.abspath(a.rom):
        die('refusing to overwrite the input image')
    open(a.out, 'wb').write(out)
    # AT27C4096 variant: PLCC pin 43 is PGM on the 27C2048 but A17 on the 27C4096,
    # so the image is duplicated into both halves.
    stem, ext = os.path.splitext(a.out)
    out4096 = stem + '_4096' + ext
    open(out4096, 'wb').write(out * 2)
    log.insert(2, 'output %s  sha256 %s' % (os.path.basename(a.out), sha256(out)))
    log.insert(3, 'output %s  sha256 %s (AT27C4096: image twice)' % (os.path.basename(out4096), sha256(out * 2)))
    log.append('')
    log.append('%d words changed: %d hook/version words, %d code words' % (
        len(changed), len(changed) - len(code), len(code)))
    os.makedirs(CACHE, exist_ok=True)
    open(os.path.join(CACHE, 'patch_log.txt'), 'w').write('\n'.join(log) + '\n')
    print('\n'.join(log))


if __name__ == '__main__':
    main()
