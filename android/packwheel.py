"""Assemble an Android wheel from a pure-python tree plus a prebuilt extension.

usage: packwheel.py <sdist_dir> <name> <version> <out_dir> <pkg>... -- <so_src>:<dest_rel>...
"""

import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

TAG = "cp314-cp314-android_24_arm64_v8a"


def main() -> None:
    sdist, name, version, out = sys.argv[1:5]
    rest = sys.argv[5:]
    split = rest.index("--")
    pkgs, sos = rest[:split], rest[split + 1 :]
    src = Path(sdist)
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp) / f"{name}-{version}"
        root.mkdir()
        for pkg in pkgs:
            shutil.copytree(
                src / pkg,
                root / pkg,
                ignore=shutil.ignore_patterns("*.c", "*.h", "__pycache__"),
            )
        for spec in sos:
            so, dest = spec.split(":")
            shutil.copy2(so, root / dest)
        info = root / f"{name}-{version}.dist-info"
        info.mkdir()
        shutil.copy2(src / "PKG-INFO", info / "METADATA")
        (info / "WHEEL").write_text(
            "Wheel-Version: 1.0\nGenerator: packwheel\nRoot-Is-Purelib: false\n"
            f"Tag: {TAG}\n"
        )
        (info / "top_level.txt").write_text("\n".join(pkgs) + "\n")
        subprocess.run(
            [sys.executable, "-m", "wheel", "pack", str(root), "-d", out], check=True
        )


if __name__ == "__main__":
    main()
