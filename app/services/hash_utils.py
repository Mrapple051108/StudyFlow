import hashlib
import json
from pathlib import Path
import re

TEXT_SYNC_EXTENSIONS = {".json", ".md", ".txt", ".yml", ".yaml", ".csv"}
ALLOWED_SYNC_EXTENSIONS = TEXT_SYNC_EXTENSIONS | {
    ".png",
    ".jpg",
    ".jpeg",
    ".webp",
    ".gif",
    ".svg",
}


def normalize_text(text: str) -> str:
    text = text.replace("\r\n", "\n").replace("\r", "\n").strip()
    return re.sub(r"[^\S\n\v\f\x85\u2028\u2029]+", " ", text)


def compute_question_hash(
    course_id: str, q_type: str, stem: str, options: list | None
) -> tuple[str, str]:
    normalized_options = [
        {key: normalize_text(value) if isinstance(value, str) else value
         for key, value in option.items()}
        if isinstance(option, dict)
        else normalize_text(option) if isinstance(option, str) else option
        for option in (options or [])
    ]
    payload = json.dumps(
        [course_id, q_type, normalize_text(stem), normalized_options],
        ensure_ascii=False,
        sort_keys=True,
        separators=(",", ":"),
    )
    full = hashlib.sha256(payload.encode("utf-8")).hexdigest()
    return f"q_{full[:12]}", full


def compute_doc_hash(rel_path: str, raw_bytes: bytes) -> tuple[str, str]:
    full = hashlib.sha256(rel_path.encode("utf-8") + b"\0" + raw_bytes).hexdigest()
    return f"d_{full[:12]}", full


def compute_kp_hash(course_id: str, kp_name: str) -> str:
    payload = f"{course_id}|{normalize_text(kp_name).lower()}"
    return f"k_{hashlib.sha256(payload.encode('utf-8')).hexdigest()[:10]}"


def compute_sync_file_hash(rel_path: str, raw_bytes: bytes) -> str:
    ext = Path(rel_path).suffix.lower()
    data = raw_bytes
    if ext in TEXT_SYNC_EXTENSIONS:
        if data.startswith(b"\xef\xbb\xbf"):
            data = data[3:]
        data = data.replace(b"\r\n", b"\n").replace(b"\r", b"\n")
    return hashlib.sha256(data).hexdigest()


def compute_course_hash(file_hashes: dict[str, str]) -> tuple[str, str]:
    normalized = sorted(
        (rel_path.replace("\\", "/"), sha256)
        for rel_path, sha256 in file_hashes.items()
    )
    payload = "".join(f"{path}\0{sha256}\n" for path, sha256 in normalized).encode(
        "utf-8"
    )
    full = hashlib.sha256(payload).hexdigest()
    return f"c_{full[:12]}", full
