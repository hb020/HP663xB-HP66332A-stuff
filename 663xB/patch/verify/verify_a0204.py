#!/usr/bin/env python3
"""Verify the assembled B image with Ghidra 12.2 and the independent objdump listing."""
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SHARED = ROOT.parent / "66332A"
BUILD = HERE.parent / "build"
IMAGE = ROOT / "663xB-A.02.04.BIN"


def main():
    headless = os.environ.get("GHIDRA_HEADLESS", "/opt/homebrew/opt/ghidra/libexec/support/analyzeHeadless")
    scripts = {"VerifyA0204Disasm": "verify_disasm_A0204.txt", "EmulateA0204": "emulate_A0204.txt"}
    # Under home: stable Ghidra settings layout, no changes to the GUI extension installation.
    with tempfile.TemporaryDirectory(dir=Path.home(), prefix="gh663xb-") as tmp:
        config = Path(tmp) / "config"
        extensions = config / "ghidra/ghidra_12.2_PUBLIC/Extensions"
        extensions.mkdir(parents=True)
        (extensions / "TMS320C3x").symlink_to(SHARED / "ghidra/TMS320C3x", target_is_directory=True)
        args = [headless, tmp, "VerifyB", "-import", str(IMAGE), "-loader", "BinaryLoader",
                "-processor", "TMS320C3x:LE:32:default", "-noanalysis", "-scriptPath", str(HERE)]
        for script in scripts:
            args.extend(["-postScript", script + ".java", str(BUILD / "symbols.json")])
        run = subprocess.run([*args, "-deleteProject"], env={**os.environ, "XDG_CONFIG_HOME": str(config)},
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        reports = {}
        for script, filename in scripts.items():
            lines = re.findall(rf"^INFO\s+{script}\.java> (.*?) \(GhidraScript\)\s*$", run.stdout, re.M)
            if run.returncode or not lines or not re.fullmatch(r"RESULT PASS(?: \(\d+ passed, 0 failed\))?", lines[-1]):
                sys.exit(run.stdout)
            (Path(tmp) / filename).write_text("\n".join(lines) + "\n")
            reports[filename] = "\n".join(lines) + "\n"
            print(f"{script}: {lines[-1]}", flush=True)
        check = subprocess.run([sys.executable, str(SHARED / "patch/verify/compare_listing.py"),
                                "--ghidra", str(Path(tmp) / scripts["VerifyA0204Disasm"]),
                                "--lst", str(BUILD / "signed_voltage.lst"), "--symbols", str(BUILD / "symbols.json"),
                                "--image", str(IMAGE)], stdout=subprocess.PIPE, text=True)
        print(check.stdout, end="")
        check.check_returncode()
        reports["compare_listing_A0204.txt"] = check.stdout
        out = HERE / "results"
        out.mkdir(exist_ok=True)
        for name, text in reports.items():
            (out / name).write_text(text)


if __name__ == "__main__":
    main()
