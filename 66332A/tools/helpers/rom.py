"""Interactive helpers for the original ROM: python3 -i tools/helpers/rom.py
R[word] is the ROM word, s(addr) reads a one-char-per-word string, find(text) locates one,
refs(value) lists words equal to value, cinit() maps RAM <- .cinit, ti2f(word) decodes a TI float."""
import os
import struct
ROM = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '66332A-A.01.03.BIN')
R = struct.unpack('<65536I', open(ROM, 'rb').read())


def s(a, n=40):
    o = ''
    for i in range(n):
        w = R[a + i]
        if w == 0:
            break
        o += chr(w) if 32 <= w < 127 else '?'
    return o


def find(txt):
    t = [ord(c) for c in txt] + [0]
    return [a for a in range(65536 - len(t)) if list(R[a:a + len(t)]) == t]


def refs(v, lo=0, hi=65536):
    return [a for a in range(lo, hi) if R[a] == v]


def cinit():
    """Return {ram_addr: (rom_src_addr, value)} from the .cinit records at 0xB877."""
    m = {}
    a = 0xB877
    while R[a]:
        n, d = R[a], R[a + 1]
        for i in range(n):
            m[d + i] = (a + 2 + i, R[a + 2 + i])
        a += 2 + n
    return m


def ti2f(w):
    """Convert a TMS320C3x 32-bit short float word to Python float."""
    e = (w >> 24) & 0xFF
    if e == 0x80:
        return 0.0
    if e & 0x80:
        e -= 256
    m = w & 0xFFFFFF
    s = (m >> 23) & 1
    f = m & 0x7FFFFF
    if s:
        return -(2.0 - f / 2.0**23) * 2.0**e if f else -(2.0**e)
    return (1.0 + f / 2.0**23) * 2.0**e
