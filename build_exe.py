#!/usr/bin/env python3
"""Build standalone Windows StudyFlow.exe with PyInstaller.

Bundles:
  - static/ (including local vendor libs: marked, KaTeX + fonts, highlight.js, Chart.js)
  - courses/operating_system/ -> bundled_courses/operating_system (auto-seeded on first run)

Produces:
  dist/StudyFlow.exe (console window + auto-launch browser + full LAN WebUI & CLI)
"""

from __future__ import annotations

import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parent
DIST_EXE = ROOT / "dist" / "StudyFlow.exe"


def main() -> None:
    sep = ";" if os.name == "nt" else ":"
    static_dir = ROOT / "static"
    os_course_dir = ROOT / "courses" / "operating_system"

    if not static_dir.is_dir():
        raise SystemExit(f"Missing static directory: {static_dir}")
    if not os_course_dir.is_dir():
        raise SystemExit(f"Missing default course directory: {os_course_dir}")

    # Clean previous build artifacts
    for folder in (ROOT / "build", ROOT / "dist"):
        if folder.exists():
            shutil.rmtree(folder)

    hidden_imports = [
        "app.main",
        "app.routers.api",
        "app.services.course_loader",
        "app.services.course_sync",
        "app.services.hash_utils",
        "app.services.knowledge_index",
        "app.services.quiz_engine",
        "app.services.stats_service",
        "httpx",
        "cli",
        "uvicorn.logging",
        "uvicorn.loops",
        "uvicorn.loops.auto",
        "uvicorn.protocols",
        "uvicorn.protocols.http",
        "uvicorn.protocols.http.auto",
        "uvicorn.protocols.http.h11_impl",
        "uvicorn.protocols.http.httptools_impl",
        "uvicorn.protocols.websockets",
        "uvicorn.protocols.websockets.auto",
        "uvicorn.lifespan",
        "uvicorn.lifespan.on",
        "uvicorn.lifespan.off",
        "qrcode.image.svg",
        "email.mime.multipart",
        "email.mime.text",
    ]

    cmd = [
        sys.executable,
        "-m",
        "PyInstaller",
        "--onefile",
        "--console",
        "--clean",
        "--noconfirm",
        "--name",
        "StudyFlow",
        "--add-data",
        f"{static_dir}{sep}static",
        "--add-data",
        f"{os_course_dir}{sep}bundled_courses/operating_system",
    ]
    for mod in hidden_imports:
        cmd.extend(["--hidden-import", mod])
    cmd.append(str(ROOT / "run.py"))

    print("Running PyInstaller build...")
    print(" ".join(cmd))
    subprocess.run(cmd, cwd=str(ROOT), check=True)

    if not DIST_EXE.is_file():
        raise SystemExit("Build finished but dist/StudyFlow.exe was not found!")

    size_mb = DIST_EXE.stat().st_size / (1024 * 1024)
    sha256 = hashlib.sha256(DIST_EXE.read_bytes()).hexdigest()
    print("=" * 64)
    print(f"BUILD SUCCESS: {DIST_EXE}")
    print(f"Size   : {size_mb:.2f} MB")
    print(f"SHA256 : {sha256}")
    print("=" * 64)


if __name__ == "__main__":
    main()
