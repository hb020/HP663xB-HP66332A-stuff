# Saved verification results (66332A, firmware A.02.03)

These files are the output of the verification run documented in [OUTPUT_HANDLING.md](../../../../OUTPUT_HANDLING.md#verification). They are tracked in git on purpose. Unlike the 663xB results, which `verify_a0204.py` overwrites on every run, these files serve as the **reference** for the 66332A workflow:

- `diff "$P/EmulateA0203.txt" patch/verify/results/emulate_A0203.txt` must print nothing. Without this file, a fresh emulation run cannot be compared with anything.
- `compare_listing.py` run without `--ghidra` reads `verify_disasm_A0203.txt`. This allows the objdump cross-check without the 1–2 minute Ghidra run.
- The documentation quotes counts and results from these files.

| File | Content |
|---|---|
| `verify_disasm_A0203.txt` | Ghidra's disassembly of the patch code only (`0xD400..0xD55F`), the per-routine stack and register check, the hook pointer check and the new version strings. |
| `emulate_A0203.txt` | One PASS/FAIL line per emulated behaviour check, ending in `RESULT PASS`. |

Both files contain only output about the added patch code; they contain no stock ROM code or text.

After changing `signed_voltage.s`, rerun the verifiers, review the differences against these files, and then replace them. See "When changing `signed_voltage.s`" in [OUTPUT_HANDLING.md](../../../../OUTPUT_HANDLING.md#building).
