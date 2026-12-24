import io
import shutil
import socket
import sys
from pathlib import Path

import qrcode
from qrcode.image.svg import SvgPathImage

IS_FROZEN = bool(getattr(sys, "frozen", False))
BUNDLE_DIR = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent.parent))
BASE_DIR = (
    Path(sys.executable).resolve().parent
    if IS_FROZEN
    else Path(__file__).resolve().parent.parent
)

COURSES_DIR = BASE_DIR / "courses"
DATA_DIR = BASE_DIR / "data"
STATIC_DIR = BUNDLE_DIR / "static"
BUNDLED_COURSES_DIR = BUNDLE_DIR / "bundled_courses"
DB_PATH = DATA_DIR / "study_records.db"
INDEX_CACHE_PATH = DATA_DIR / "index_cache.json"
DEFAULT_HOST = "0.0.0.0"
DEFAULT_PORT = 8000


def ensure_default_courses() -> list[str]:
    """On first launch (especially in frozen EXE), seed default courses beside the executable."""
    COURSES_DIR.mkdir(parents=True, exist_ok=True)
    existing = [p for p in COURSES_DIR.iterdir() if p.is_dir() and not p.name.startswith(".")]
    if existing or not BUNDLED_COURSES_DIR.is_dir():
        return []
    copied: list[str] = []
    for src_course in sorted(BUNDLED_COURSES_DIR.iterdir()):
        if src_course.is_dir() and not src_course.name.startswith("."):
            dst_course = COURSES_DIR / src_course.name
            if not dst_course.exists():
                shutil.copytree(src_course, dst_course)
                copied.append(src_course.name)
    return copied


def detect_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            sock.connect(("8.8.8.8", 80))
            return sock.getsockname()[0]
    except OSError:
        return "127.0.0.1"


def find_available_port(preferred: int = DEFAULT_PORT, max_tries: int = 20) -> int:
    for port in range(preferred, preferred + max_tries):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
            try:
                sock.bind(("0.0.0.0", port))
                return port
            except OSError:
                continue
    return preferred


def generate_qr_svg(url: str) -> str:
    output = io.BytesIO()
    qrcode.make(url, image_factory=SvgPathImage).save(output)
    return output.getvalue().decode("utf-8")
