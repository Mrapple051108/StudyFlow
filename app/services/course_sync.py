from __future__ import annotations

from collections import Counter
from datetime import datetime, timezone
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import tempfile
from typing import Any
from urllib.parse import quote

from fastapi import HTTPException
import httpx

from app import config
from app.services.course_loader import (
    KNOWN_TYPE_FOLDERS,
    _options,
    _read_json,
    _slug_pack_id,
    _strings,
    registry,
)
from app.services.hash_utils import (
    ALLOWED_SYNC_EXTENSIONS,
    compute_course_hash,
    compute_doc_hash,
    compute_question_hash,
    compute_sync_file_hash,
)
from app.services.knowledge_index import markdown_headings

DEFAULT_REPO = "Mrapple051108/StudyFlow"
DEFAULT_BRANCH = "main"
SYNC_CONFIG_PATH = config.DATA_DIR / "sync_config.json"
SYNC_BACKUPS_DIR = config.DATA_DIR / "sync_backups"
SYNC_STATE_FILENAME = ".sync_state.json"

_REPO_RE = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
_COURSE_ID_RE = re.compile(r"^[a-zA-Z0-9_-]+$")
_DRIVE_RE = re.compile(r"^[A-Za-z]:")


def _sync_config_path() -> Path:
    return config.DATA_DIR / "sync_config.json"


def _sync_backups_dir() -> Path:
    return config.DATA_DIR / "sync_backups"


def _utc_now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat()


def _atomic_write_bytes(target: Path, data: bytes) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as tmp:
        tmp_path = Path(tmp.name)
        try:
            tmp.write(data)
            tmp.flush()
            tmp.close()
            tmp_path.replace(target)
        finally:
            tmp.close()
            tmp_path.unlink(missing_ok=True)


def _atomic_write_json(target: Path, payload: Any) -> None:
    text = json.dumps(payload, ensure_ascii=False, indent=2) + "\n"
    _atomic_write_bytes(target, text.encode("utf-8"))


def _read_raw_config() -> dict[str, Any]:
    path = _sync_config_path()
    if not path.is_file():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8-sig"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def _sanitize_config(raw: dict[str, Any], include_secret: bool = False) -> dict[str, Any]:
    token = str(raw.get("token") or "")
    cfg = {
        "repo": str(raw.get("repo") or DEFAULT_REPO).strip() or DEFAULT_REPO,
        "branch": str(raw.get("branch") or DEFAULT_BRANCH).strip() or DEFAULT_BRANCH,
        "mirror_prefix": str(raw.get("mirror_prefix") or "").strip().rstrip("/"),
        "proxy_url": str(raw.get("proxy_url") or "").strip(),
        "use_system_proxy": bool(raw.get("use_system_proxy", True)),
        "has_token": bool(token),
    }
    if include_secret:
        cfg["token"] = token
    return cfg


def get_sync_config(include_secret: bool = False) -> dict[str, Any]:
    return _sanitize_config(_read_raw_config(), include_secret=include_secret)


def _validate_branch(branch: str) -> str:
    value = branch.strip()
    if (
        not value
        or value.startswith("/")
        or value.startswith("-")
        or value.endswith("/")
        or value.endswith(".")
        or ".." in value
        or "@{" in value
        or any(ch.isspace() or ch in "~^:?*[\\" for ch in value)
    ):
        raise HTTPException(400, f"无效的分支名称：{branch!r}")
    return value


def save_sync_config(updates: dict[str, Any]) -> dict[str, Any]:
    current = _read_raw_config()

    if "repo" in updates and updates["repo"] is not None:
        repo = str(updates["repo"]).strip()
        if not _REPO_RE.fullmatch(repo):
            raise HTTPException(400, "仓库格式无效，应为 owner/repo")
        current["repo"] = repo
    else:
        current.setdefault("repo", DEFAULT_REPO)

    if "branch" in updates and updates["branch"] is not None:
        current["branch"] = _validate_branch(str(updates["branch"]))
    else:
        current.setdefault("branch", DEFAULT_BRANCH)

    if "mirror_prefix" in updates and updates["mirror_prefix"] is not None:
        current["mirror_prefix"] = str(updates["mirror_prefix"]).strip().rstrip("/")
    else:
        current.setdefault("mirror_prefix", "")

    if "proxy_url" in updates and updates["proxy_url"] is not None:
        current["proxy_url"] = str(updates["proxy_url"]).strip()
    else:
        current.setdefault("proxy_url", "")

    if "use_system_proxy" in updates and updates["use_system_proxy"] is not None:
        current["use_system_proxy"] = bool(updates["use_system_proxy"])
    else:
        current.setdefault("use_system_proxy", True)

    if updates.get("clear_token") is True:
        current["token"] = ""
    elif "token" in updates and updates["token"] is not None:
        current["token"] = str(updates["token"]).strip()

    _atomic_write_json(_sync_config_path(), current)
    return _sanitize_config(current, include_secret=False)


def _validate_course_id(course_id: str) -> str:
    cid = str(course_id or "").strip()
    if not _COURSE_ID_RE.fullmatch(cid):
        raise HTTPException(400, f"无效的课程 ID：{course_id!r}")
    return cid


def _validate_rel_path(rel_path: str) -> str:
    raw = str(rel_path or "")
    if not raw or "\x00" in raw:
        raise HTTPException(400, f"无效的文件路径：{rel_path!r}")
    posix = raw.replace("\\", "/")
    if posix.startswith("/") or _DRIVE_RE.match(posix):
        raise HTTPException(400, f"禁止绝对路径或盘符路径：{rel_path!r}")
    parts = posix.split("/")
    for part in parts:
        if not part or part in (".", "..") or part.startswith("."):
            raise HTTPException(400, f"禁止非法或隐藏路径段：{rel_path!r}")
    normalized = PurePosixPath(*parts).as_posix()
    ext = PurePosixPath(normalized).suffix.lower()
    if ext not in ALLOWED_SYNC_EXTENSIONS:
        raise HTTPException(400, f"不支持的同步文件类型：{normalized}")
    return normalized


def _classify_file(rel_path: str) -> str:
    if rel_path == "course.json":
        return "meta"
    if rel_path == "knowledge_map.json":
        return "knowledge_map"
    if rel_path.startswith("materials/"):
        return "material"
    if rel_path.startswith("questions/"):
        return "questions"
    return "asset"


def scan_course_files(folder: Path) -> dict[str, dict[str, Any]]:
    result: dict[str, dict[str, Any]] = {}
    if not folder.is_dir():
        return result
    for path in sorted(folder.rglob("*"), key=lambda p: p.relative_to(folder).as_posix()):
        if not path.is_file():
            continue
        rel_parts = path.relative_to(folder).parts
        if any(part.startswith(".") for part in rel_parts):
            continue
        if path.suffix.lower() not in ALLOWED_SYNC_EXTENSIONS:
            continue
        rel_path = PurePosixPath(*rel_parts).as_posix()
        raw = path.read_bytes()
        result[rel_path] = {
            "path": rel_path,
            "kind": _classify_file(rel_path),
            "sha256": compute_sync_file_hash(rel_path, raw),
            "size": len(raw),
        }
    return result


def _extract_question_file_info(
    course_id: str, path: Path, rel_path: str = ""
) -> tuple[dict[str, str], dict[str, Any]]:
    payload = _read_json(path)
    is_dict = isinstance(payload, dict)
    rows = payload.get("questions") if is_dict else payload

    rel_norm = (rel_path or path.name).replace("\\", "/")
    rel_parts = rel_norm.split("/")
    type_folder = rel_parts[1] if len(rel_parts) >= 3 else ""
    default_type = str(payload.get("type") or "").strip().lower() if is_dict else ""
    if not default_type and type_folder in KNOWN_TYPE_FOLDERS:
        default_type = type_folder

    pack_id = (str(payload.get("pack_id") or "").strip() if is_dict else "") or _slug_pack_id(rel_norm)
    title = (str(payload.get("title") or "").strip() if is_dict else "") or path.stem
    focus = str(payload.get("focus") or "").strip() if is_dict else ""
    difficulty = str(payload.get("difficulty") or "medium").strip().lower() if is_dict else "medium"
    tags = _strings(payload.get("tags")) if is_dict else []

    seen: dict[str, str] = {}
    if isinstance(rows, list):
        for row in rows:
            if not isinstance(row, dict):
                continue
            stem = str(row.get("stem") or "").strip()
            q_type = str(row.get("type") or default_type).strip().lower()
            if not stem or not q_type:
                continue
            options = _options(row.get("options"))
            q_hash, _ = compute_question_hash(course_id, q_type, stem, options)
            seen.setdefault(q_hash, q_type)

    type_counts = Counter(seen.values())
    primary_type = default_type
    if not primary_type and type_folder in KNOWN_TYPE_FOLDERS:
        primary_type = type_folder
    if not primary_type and type_counts:
        primary_type = type_counts.most_common(1)[0][0]

    pack_meta: dict[str, Any] = {
        "pack_id": pack_id,
        "title": title,
        "type_folder": type_folder,
        "primary_type": primary_type,
        "focus": focus,
        "difficulty": difficulty,
        "tags": tags,
    }
    return seen, pack_meta


def _inspect_local_course(folder: Path) -> dict[str, Any]:
    course_id = folder.name
    meta: dict[str, Any] = {}
    meta_path = folder / "course.json"
    if meta_path.is_file():
        try:
            loaded = _read_json(meta_path)
            if isinstance(loaded, dict):
                meta = loaded
        except ValueError:
            meta = {}
    cid = str(meta.get("id") or course_id).strip() or course_id

    files = scan_course_files(folder)
    file_hashes = {rel: info["sha256"] for rel, info in files.items()}
    course_hash, course_full_hash = compute_course_hash(file_hashes)

    all_question_hashes: dict[str, str] = {}
    material_count = 0
    total_bytes = 0
    manifest_files: dict[str, dict[str, Any]] = {}

    for rel_path, info in files.items():
        total_bytes += info["size"]
        entry: dict[str, Any] = {
            "kind": info["kind"],
            "sha256": info["sha256"],
            "size": info["size"],
        }
        abs_path = folder / rel_path
        if info["kind"] == "material" and rel_path.lower().endswith(".md"):
            material_count += 1
            raw = abs_path.read_bytes()
            doc_hash, _ = compute_doc_hash(rel_path, raw)
            markdown = raw.decode("utf-8-sig", errors="replace").replace("\r\n", "\n").replace("\r", "\n")
            headings = markdown_headings(markdown)
            title = next((h["text"] for h in headings if h["level"] == 1), abs_path.stem)
            entry["title"] = title
            entry["doc_hash"] = doc_hash
        elif info["kind"] == "questions" and rel_path.lower().endswith(".json"):
            try:
                q_map, pack_meta = _extract_question_file_info(cid, abs_path, rel_path=rel_path)
            except ValueError:
                q_map, pack_meta = {}, {}
            q_hashes = sorted(q_map.keys())
            entry.update(pack_meta)
            entry["question_count"] = len(q_hashes)
            entry["question_hashes"] = q_hashes
            for qh, qt in q_map.items():
                all_question_hashes.setdefault(qh, qt)
        manifest_files[rel_path] = entry

    type_counts = dict(sorted(Counter(t for t in all_question_hashes.values() if t).items()))

    return {
        "id": cid,
        "name": str(meta.get("name") or cid.replace("_", " ")),
        "short_name": str(meta.get("short_name") or cid),
        "description": str(meta.get("description") or ""),
        "accent_color": str(meta.get("accent_color") or "#2563EB"),
        "tags": list(meta.get("tags") or []),
        "version": str(meta.get("version") or "1.0.0"),
        "course_hash": course_hash,
        "course_full_hash": course_full_hash,
        "material_count": material_count,
        "question_count": len(all_question_hashes),
        "type_counts": type_counts,
        "total_bytes": total_bytes,
        "files": manifest_files,
        "_question_hashes": set(all_question_hashes.keys()),
    }


def _read_sync_state(folder: Path) -> dict[str, Any] | None:
    state_path = folder / SYNC_STATE_FILENAME
    if not state_path.is_file():
        return None
    try:
        data = json.loads(state_path.read_text(encoding="utf-8-sig"))
        return data if isinstance(data, dict) else None
    except (OSError, ValueError):
        return None


def _write_sync_state(
    folder: Path,
    cfg: dict[str, Any],
    merged_file_hashes: dict[str, str],
) -> None:
    current = _read_sync_state(folder) or {}
    files = dict(current.get("files") or {})
    files.update(merged_file_hashes)
    course_hash, _ = compute_course_hash(files)
    payload = {
        "repo": cfg["repo"],
        "branch": cfg["branch"],
        "synced_at": _utc_now_iso(),
        "course_hash": course_hash,
        "files": dict(sorted(files.items())),
    }
    _atomic_write_json(folder / SYNC_STATE_FILENAME, payload)


def build_manifest_data(courses_dir: Path | None = None) -> dict[str, Any]:
    root = Path(courses_dir) if courses_dir is not None else config.COURSES_DIR
    courses: list[dict[str, Any]] = []
    if root.is_dir():
        for folder in sorted(root.iterdir(), key=lambda p: p.name):
            if not folder.is_dir() or folder.name.startswith("."):
                continue
            entry = _inspect_local_course(folder)
            entry.pop("_question_hashes", None)
            courses.append(entry)
    courses.sort(key=lambda c: c["id"])
    return {
        "schema_version": 1,
        "generated_at": _utc_now_iso(),
        "courses": courses,
    }


def write_manifest_file(courses_dir: Path | None = None) -> Path:
    root = Path(courses_dir) if courses_dir is not None else config.COURSES_DIR
    data = build_manifest_data(root)
    target = root / "manifest.json"
    text = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    _atomic_write_bytes(target, text.encode("utf-8"))
    return target


def get_local_sync_overview() -> dict[str, Any]:
    courses_dir = config.COURSES_DIR
    local_courses: list[dict[str, Any]] = []
    if courses_dir.is_dir():
        for folder in sorted(courses_dir.iterdir(), key=lambda p: p.name):
            if not folder.is_dir() or folder.name.startswith("."):
                continue
            info = _inspect_local_course(folder)
            state = _read_sync_state(folder)
            local_courses.append(
                {
                    "id": info["id"],
                    "name": info["name"],
                    "short_name": info["short_name"],
                    "accent_color": info["accent_color"],
                    "course_hash": info["course_hash"],
                    "material_count": info["material_count"],
                    "question_count": info["question_count"],
                    "file_count": len(info["files"]),
                    "synced_at": str(state.get("synced_at") or "") if state else "",
                }
            )
    return {
        "config": get_sync_config(include_secret=False),
        "local_courses": local_courses,
    }


def _build_httpx_client(cfg: dict[str, Any], timeout: float = 20.0) -> httpx.Client:
    headers = {"User-Agent": "StudyFlow-CourseSync/1.0"}
    token = str(cfg.get("token") or "").strip()
    if token:
        headers["Authorization"] = f"Bearer {token}"
    proxy_url = str(cfg.get("proxy_url") or "").strip()
    kwargs: dict[str, Any] = {
        "timeout": timeout,
        "follow_redirects": True,
        "headers": headers,
    }
    if proxy_url:
        kwargs["proxy"] = proxy_url
        kwargs["trust_env"] = False
    else:
        kwargs["trust_env"] = bool(cfg.get("use_system_proxy", True))
    return httpx.Client(**kwargs)


def _raw_url(cfg: dict[str, Any], repo_rel_path: str) -> str:
    encoded = "/".join(quote(seg, safe="") for seg in repo_rel_path.replace("\\", "/").split("/"))
    raw = f"https://raw.githubusercontent.com/{cfg['repo']}/{cfg['branch']}/{encoded}"
    mirror = str(cfg.get("mirror_prefix") or "").strip().rstrip("/")
    if not mirror:
        return raw
    if "{url}" in mirror:
        return mirror.replace("{url}", raw)
    if mirror.startswith("http://") or mirror.startswith("https://"):
        return f"{mirror}/{raw}"
    return raw


def _translate_http_error(exc: Exception, context: str) -> HTTPException:
    if isinstance(exc, HTTPException):
        return exc
    if isinstance(exc, httpx.HTTPStatusError):
        status = exc.response.status_code
        if status == 403:
            return HTTPException(
                502,
                f"{context}失败（HTTP 403，可能触发 GitHub API 限流或权限不足，可在设置中配置 Token 或镜像加速）",
            )
        if status == 404:
            return HTTPException(
                502,
                f"{context}失败（HTTP 404，请检查仓库名称与分支是否正确）",
            )
        return HTTPException(502, f"{context}失败（HTTP {status}）")
    if isinstance(exc, httpx.RequestError):
        return HTTPException(
            502,
            f"{context}网络连接失败：{exc}（如访问 GitHub 受限，请在同步设置中配置代理或镜像前缀）",
        )
    return HTTPException(502, f"{context}异常：{exc}")


def _fetch_remote_manifest(client: httpx.Client, cfg: dict[str, Any]) -> tuple[dict[str, Any], str]:
    manifest_url = _raw_url(cfg, "courses/manifest.json")
    try:
        resp = client.get(manifest_url)
    except httpx.RequestError as exc:
        raise _translate_http_error(exc, "获取远程课程清单") from exc

    if resp.status_code == 200:
        try:
            data = json.loads(resp.content.decode("utf-8-sig"))
        except (UnicodeError, ValueError) as exc:
            raise HTTPException(502, f"远程 manifest.json 解析失败：{exc}") from exc
        if not isinstance(data, dict) or not isinstance(data.get("courses"), list):
            raise HTTPException(502, "远程 manifest.json 格式无效")
        return data, "manifest"

    if resp.status_code != 404:
        raise _translate_http_error(
            httpx.HTTPStatusError(
                f"HTTP {resp.status_code}",
                request=resp.request,
                response=resp,
            ),
            "获取远程课程清单",
        )

    # Fallback: GitHub Git Trees API
    tree_url = f"https://api.github.com/repos/{cfg['repo']}/git/trees/{quote(cfg['branch'], safe='')}?recursive=1"
    try:
        tresp = client.get(tree_url)
        tresp.raise_for_status()
        tree_data = tresp.json()
    except Exception as exc:
        raise _translate_http_error(exc, "通过 GitHub API 获取远程课程目录") from exc

    grouped: dict[str, dict[str, dict[str, Any]]] = {}
    for item in tree_data.get("tree") or []:
        if not isinstance(item, dict) or item.get("type") != "blob":
            continue
        full_path = str(item.get("path") or "")
        if not full_path.startswith("courses/"):
            continue
        parts = full_path.split("/")
        if len(parts) < 3:
            continue
        cid = parts[1]
        if cid.startswith(".") or not _COURSE_ID_RE.fullmatch(cid):
            continue
        rel = "/".join(parts[2:])
        try:
            valid_rel = _validate_rel_path(rel)
        except HTTPException:
            continue
        grouped.setdefault(cid, {})[valid_rel] = {
            "kind": _classify_file(valid_rel),
            "sha256": "",
            "git_sha": str(item.get("sha") or ""),
            "size": int(item.get("size") or 0),
        }

    synthesized_courses: list[dict[str, Any]] = []
    for cid in sorted(grouped.keys()):
        files = grouped[cid]
        synthesized_courses.append(
            {
                "id": cid,
                "name": "",
                "short_name": "",
                "description": "",
                "accent_color": "",
                "tags": [],
                "version": "",
                "course_hash": "",
                "course_full_hash": "",
                "material_count": sum(1 for f in files.values() if f["kind"] == "material"),
                "question_count": None,
                "type_counts": {},
                "total_bytes": sum(f["size"] for f in files.values()),
                "files": files,
            }
        )
    return {
        "schema_version": 1,
        "generated_at": _utc_now_iso(),
        "courses": synthesized_courses,
    }, "github_api"


def _diff_course(
    remote_entry: dict[str, Any],
    local_folder: Path | None,
) -> dict[str, Any]:
    cid = str(remote_entry["id"])
    remote_files: dict[str, dict[str, Any]] = remote_entry.get("files") or {}

    installed = local_folder is not None and local_folder.is_dir()
    local_info = _inspect_local_course(local_folder) if installed else None
    local_files = scan_course_files(local_folder) if installed else {}
    state = _read_sync_state(local_folder) if installed else None
    base_hashes: dict[str, str] = (state.get("files") or {}) if state else {}

    file_diffs: list[dict[str, Any]] = []
    files_to_add = 0
    files_to_update = 0
    files_conflict = 0
    files_unchanged = 0
    files_local_only = 0
    download_bytes = 0

    all_paths = sorted(set(remote_files.keys()) | set(local_files.keys()))
    for rel_path in all_paths:
        r_info = remote_files.get(rel_path)
        l_info = local_files.get(rel_path)
        if r_info and not l_info:
            status = "new"
            downloadable = True
            default_selected = True
            files_to_add += 1
            download_bytes += int(r_info.get("size") or 0)
        elif l_info and not r_info:
            status = "local_only"
            downloadable = False
            default_selected = False
            files_local_only += 1
        else:
            assert r_info is not None and l_info is not None
            r_sha = str(r_info.get("sha256") or "")
            l_sha = str(l_info.get("sha256") or "")
            if r_sha and l_sha == r_sha:
                status = "unchanged"
                downloadable = False
                default_selected = False
                files_unchanged += 1
            else:
                base_sha = str(base_hashes.get(rel_path) or "")
                if base_sha and base_sha == l_sha:
                    status = "remote_updated"
                    downloadable = True
                    default_selected = True
                    files_to_update += 1
                    download_bytes += int(r_info.get("size") or 0)
                else:
                    status = "conflict"
                    downloadable = True
                    default_selected = False
                    files_conflict += 1
                    download_bytes += int(r_info.get("size") or 0)

        meta_src = r_info or l_info or {}
        diff_item: dict[str, Any] = {
            "path": rel_path,
            "kind": meta_src.get("kind") or _classify_file(rel_path),
            "status": status,
            "downloadable": downloadable,
            "default_selected": default_selected,
            "remote_sha256": str(r_info.get("sha256") or "") if r_info else "",
            "local_sha256": str(l_info.get("sha256") or "") if l_info else "",
            "base_sha256": str(base_hashes.get(rel_path) or ""),
            "size": int(r_info.get("size") or 0) if r_info else int(l_info.get("size") or 0),
            "remote_size": int(r_info.get("size") or 0) if r_info else 0,
            "local_size": int(l_info.get("size") or 0) if l_info else 0,
        }
        if diff_item["kind"] == "questions":
            local_manifest_entry = (local_info["files"].get(rel_path) or {}) if local_info else {}
            pack_src = r_info if r_info else local_manifest_entry
            diff_item.update(
                {
                    "pack_id": str(pack_src.get("pack_id") or ""),
                    "title": str(pack_src.get("title") or ""),
                    "type_folder": str(pack_src.get("type_folder") or ""),
                    "primary_type": str(pack_src.get("primary_type") or ""),
                    "focus": str(pack_src.get("focus") or ""),
                    "difficulty": str(pack_src.get("difficulty") or ""),
                    "tags": list(pack_src.get("tags") or []),
                    "question_count": pack_src.get("question_count"),
                }
            )
        file_diffs.append(diff_item)

    # Question hash diff
    remote_q_hashes: set[str] = set()
    has_remote_q_hashes = False
    for f_info in remote_files.values():
        qhs = f_info.get("question_hashes")
        if isinstance(qhs, list):
            has_remote_q_hashes = True
            remote_q_hashes.update(str(h) for h in qhs)

    if has_remote_q_hashes:
        local_q_hashes = local_info["_question_hashes"] if local_info else set()
        questions_added = len(remote_q_hashes - local_q_hashes)
        questions_removed = len(local_q_hashes - remote_q_hashes)
    else:
        questions_added = 0
        questions_removed = 0

    if not installed:
        course_status = "not_installed"
    elif files_to_add == 0 and files_to_update == 0 and files_conflict == 0:
        course_status = "up_to_date"
    elif files_conflict > 0:
        course_status = "local_modified"
    else:
        course_status = "update_available"

    return {
        "id": cid,
        "name": str(remote_entry.get("name") or (local_info["name"] if local_info else cid.replace("_", " "))),
        "short_name": str(remote_entry.get("short_name") or (local_info["short_name"] if local_info else cid)),
        "description": str(remote_entry.get("description") or (local_info["description"] if local_info else "")),
        "accent_color": str(remote_entry.get("accent_color") or (local_info["accent_color"] if local_info else "#2563EB")),
        "tags": list(remote_entry.get("tags") or (local_info["tags"] if local_info else [])),
        "version": str(remote_entry.get("version") or ""),
        "status": course_status,
        "installed": installed,
        "remote_course_hash": str(remote_entry.get("course_hash") or ""),
        "local_course_hash": local_info["course_hash"] if local_info else "",
        "remote_material_count": int(remote_entry.get("material_count") or 0),
        "local_material_count": local_info["material_count"] if local_info else 0,
        "remote_question_count": (
            int(remote_entry["question_count"])
            if remote_entry.get("question_count") is not None
            else None
        ),
        "local_question_count": local_info["question_count"] if local_info else 0,
        "synced_at": str(state.get("synced_at") or "") if state else "",
        "diff_summary": {
            "files_to_add": files_to_add,
            "files_to_update": files_to_update,
            "files_conflict": files_conflict,
            "files_unchanged": files_unchanged,
            "files_local_only": files_local_only,
            "questions_added": questions_added,
            "questions_removed": questions_removed,
            "download_bytes": download_bytes,
        },
        "files": file_diffs,
    }


def _local_only_course_entry(folder: Path) -> dict[str, Any]:
    local_info = _inspect_local_course(folder)
    state = _read_sync_state(folder)
    file_diffs = [
        {
            "path": rel_path,
            "kind": f_info["kind"],
            "status": "local_only",
            "downloadable": False,
            "default_selected": False,
            "remote_sha256": "",
            "local_sha256": f_info["sha256"],
            "base_sha256": "",
            "size": f_info["size"],
            "remote_size": 0,
            "local_size": f_info["size"],
        }
        for rel_path, f_info in sorted(local_info["files"].items())
    ]
    return {
        "id": local_info["id"],
        "name": local_info["name"],
        "short_name": local_info["short_name"],
        "description": local_info["description"],
        "accent_color": local_info["accent_color"],
        "tags": local_info["tags"],
        "version": local_info["version"],
        "status": "local_only",
        "installed": True,
        "remote_course_hash": "",
        "local_course_hash": local_info["course_hash"],
        "remote_material_count": 0,
        "local_material_count": local_info["material_count"],
        "remote_question_count": 0,
        "local_question_count": local_info["question_count"],
        "synced_at": str(state.get("synced_at") or "") if state else "",
        "diff_summary": {
            "files_to_add": 0,
            "files_to_update": 0,
            "files_conflict": 0,
            "files_unchanged": 0,
            "files_local_only": len(file_diffs),
            "questions_added": 0,
            "questions_removed": 0,
            "download_bytes": 0,
        },
        "files": file_diffs,
    }


def check_remote_courses(client: httpx.Client | None = None) -> dict[str, Any]:
    cfg = get_sync_config(include_secret=True)
    owns_client = client is None
    http = client if client is not None else _build_httpx_client(cfg)
    try:
        manifest, source = _fetch_remote_manifest(http, cfg)
    finally:
        if owns_client:
            http.close()

    courses_dir = config.COURSES_DIR
    remote_entries = manifest.get("courses") or []
    seen_ids: set[str] = set()
    compared: list[dict[str, Any]] = []

    for entry in remote_entries:
        if not isinstance(entry, dict) or not entry.get("id"):
            continue
        cid = str(entry["id"])
        seen_ids.add(cid)
        local_folder = courses_dir / cid
        compared.append(_diff_course(entry, local_folder if local_folder.is_dir() else None))

    if courses_dir.is_dir():
        for folder in sorted(courses_dir.iterdir(), key=lambda p: p.name):
            if not folder.is_dir() or folder.name.startswith("."):
                continue
            if folder.name not in seen_ids:
                compared.append(_local_only_course_entry(folder))

    status_counts = Counter(c["status"] for c in compared)
    summary = {
        "total_remote": sum(1 for c in compared if c["status"] != "local_only"),
        "not_installed": status_counts.get("not_installed", 0),
        "up_to_date": status_counts.get("up_to_date", 0),
        "update_available": status_counts.get("update_available", 0),
        "local_modified": status_counts.get("local_modified", 0),
        "local_only": status_counts.get("local_only", 0),
    }

    return {
        "source": source,
        "repo": cfg["repo"],
        "branch": cfg["branch"],
        "checked_at": _utc_now_iso(),
        "manifest_generated_at": str(manifest.get("generated_at") or ""),
        "summary": summary,
        "courses": compared,
    }


def apply_course_sync(
    selections: list[dict[str, Any]],
    create_backup: bool = True,
    client: httpx.Client | None = None,
) -> dict[str, Any]:
    if not selections:
        raise HTTPException(400, "未选择任何需要同步的课程或文件")

    cfg = get_sync_config(include_secret=True)
    owns_client = client is None
    http = client if client is not None else _build_httpx_client(cfg)

    try:
        manifest, _source = _fetch_remote_manifest(http, cfg)
        remote_map: dict[str, dict[str, Any]] = {
            str(c["id"]): c for c in (manifest.get("courses") or []) if isinstance(c, dict) and c.get("id")
        }

        timestamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        updated_courses: list[dict[str, Any]] = []
        total_files_written = 0

        for sel in selections:
            cid = _validate_course_id(sel.get("course_id", ""))
            remote_entry = remote_map.get(cid)
            if not remote_entry:
                raise HTTPException(404, f"远程仓库中不存在课程：{cid}")
            remote_files: dict[str, dict[str, Any]] = remote_entry.get("files") or {}

            requested_files = sel.get("files")
            local_folder = config.COURSES_DIR / cid
            if requested_files:
                target_paths = [_validate_rel_path(p) for p in requested_files]
                for p in target_paths:
                    if p not in remote_files:
                        raise HTTPException(400, f"课程 {cid} 的远程清单中不存在文件：{p}")
            else:
                diff = _diff_course(remote_entry, local_folder if local_folder.is_dir() else None)
                target_paths = [
                    f["path"]
                    for f in diff["files"]
                    if f["status"] in ("new", "remote_updated")
                ]

            if not target_paths:
                continue

            # Stage and verify all requested files for this course before touching local files
            with tempfile.TemporaryDirectory(prefix=f"studyflow_sync_{cid}_") as tmp_dir_str:
                tmp_dir = Path(tmp_dir_str)
                staged: list[tuple[str, Path, str]] = []

                for rel_path in target_paths:
                    valid_rel = _validate_rel_path(rel_path)
                    url = _raw_url(cfg, f"courses/{cid}/{valid_rel}")
                    try:
                        resp = http.get(url)
                        resp.raise_for_status()
                    except Exception as exc:
                        raise _translate_http_error(exc, f"下载 {cid}/{valid_rel}") from exc

                    raw = resp.content
                    actual_sha = compute_sync_file_hash(valid_rel, raw)
                    expected_sha = str((remote_files.get(valid_rel) or {}).get("sha256") or "")
                    if expected_sha and actual_sha != expected_sha:
                        raise HTTPException(
                            502,
                            f"文件校验失败（SHA-256 不匹配）：{cid}/{valid_rel}",
                        )
                    if valid_rel.lower().endswith(".json"):
                        try:
                            json.loads(raw.decode("utf-8-sig"))
                        except (UnicodeError, ValueError) as exc:
                            raise HTTPException(
                                502,
                                f"下载的 JSON 文件无效：{cid}/{valid_rel} ({exc})",
                            ) from exc

                    staged_path = tmp_dir / valid_rel
                    staged_path.parent.mkdir(parents=True, exist_ok=True)
                    staged_path.write_bytes(raw)
                    staged.append((valid_rel, staged_path, actual_sha))

                # Commit staged files to local course directory
                local_folder.mkdir(parents=True, exist_ok=True)
                backup_root = _sync_backups_dir() / cid / timestamp
                written_hashes: dict[str, str] = {}
                backed_up_files: list[str] = []

                for rel_path, staged_path, actual_sha in staged:
                    dst = local_folder / rel_path
                    dst.parent.mkdir(parents=True, exist_ok=True)
                    if dst.is_file():
                        old_raw = dst.read_bytes()
                        old_sha = compute_sync_file_hash(rel_path, old_raw)
                        if old_sha != actual_sha and create_backup:
                            bkp = backup_root / rel_path
                            bkp.parent.mkdir(parents=True, exist_ok=True)
                            shutil.copy2(dst, bkp)
                            backed_up_files.append(rel_path)
                    _atomic_write_bytes(dst, staged_path.read_bytes())
                    written_hashes[rel_path] = actual_sha
                    total_files_written += 1

                _write_sync_state(local_folder, cfg, written_hashes)

                # Safe cleanup for unmodified official deprecated legacy files
                removed_deprecated: list[str] = []
                deprecated_entries = remote_entry.get("deprecated_files") or []
                if isinstance(deprecated_entries, list):
                    for dep in deprecated_entries:
                        if not isinstance(dep, dict):
                            continue
                        dep_rel = str(dep.get("path") or "").strip()
                        dep_sha = str(dep.get("sha256") or "").strip()
                        if not dep_rel or not dep_sha:
                            continue
                        try:
                            valid_dep_rel = _validate_rel_path(dep_rel)
                        except HTTPException:
                            continue
                        dep_path = local_folder / valid_dep_rel
                        if not dep_path.is_file():
                            continue
                        local_dep_sha = compute_sync_file_hash(valid_dep_rel, dep_path.read_bytes())
                        if local_dep_sha == dep_sha:
                            if create_backup:
                                bkp = backup_root / "deprecated" / valid_dep_rel
                                bkp.parent.mkdir(parents=True, exist_ok=True)
                                shutil.copy2(dep_path, bkp)
                                backed_up_files.append(valid_dep_rel)
                            dep_path.unlink()
                            removed_deprecated.append(valid_dep_rel)

                updated_courses.append(
                    {
                        "course_id": cid,
                        "files_written": len(written_hashes),
                        "backed_up_files": backed_up_files,
                        "removed_deprecated": removed_deprecated,
                    }
                )
    finally:
        if owns_client:
            http.close()

    courses = registry.reload()
    return {
        "status": "ok",
        "updated_courses": updated_courses,
        "total_files_written": total_files_written,
        "courses_loaded": len(courses),
        "total_questions": sum(len(c.questions) for c in courses),
    }
