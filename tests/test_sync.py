import json
from pathlib import Path

from fastapi import HTTPException
from fastapi.testclient import TestClient
import httpx
import pytest

from app import config, db
from app.main import app
from app.services import course_sync
from app.services.course_loader import registry
from app.services.hash_utils import compute_sync_file_hash


def _write_course_files(root: Path, course_id: str, files: dict[str, bytes]) -> Path:
    cdir = root / course_id
    for rel, content in files.items():
        target = cdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(content)
    return cdir


def _json_bytes(obj: object) -> bytes:
    return (json.dumps(obj, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def _sample_course_files(
    course_id: str,
    name: str,
    md_text: str = "# 讲义\n\n## 第一章\n内容。\n",
    extra_questions: list[dict] | None = None,
) -> dict[str, bytes]:
    questions = [
        {
            "type": "single_choice",
            "module": "第一章",
            "difficulty": "easy",
            "stem": f"{course_id} 示例题目 1",
            "options": [
                {"key": "A", "text": "选项A"},
                {"key": "B", "text": "选项B"},
            ],
            "answer": "A",
            "explanation": "解析 1",
            "knowledge_points": ["考点1"],
        }
    ]
    if extra_questions:
        questions.extend(extra_questions)
    return {
        "course.json": _json_bytes(
            {
                "id": course_id,
                "name": name,
                "short_name": course_id[:4].upper(),
                "description": f"{name} 描述",
                "accent_color": "#2563EB",
                "version": "1.0.0",
            }
        ),
        "materials/01_intro.md": md_text.encode("utf-8"),
        "questions/bank.json": _json_bytes({"questions": questions}),
    }


def _make_mock_client(url_map: dict[str, tuple[int, bytes]]) -> httpx.Client:
    def handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        if url in url_map:
            status, body = url_map[url]
            return httpx.Response(status, content=body)
        return httpx.Response(404, json={"message": "Not Found"})

    return httpx.Client(transport=httpx.MockTransport(handler))


@pytest.fixture()
def env(tmp_path: Path, monkeypatch):
    courses_dir = tmp_path / "local_courses"
    remote_dir = tmp_path / "remote_courses"
    data_dir = tmp_path / "data"
    courses_dir.mkdir(parents=True, exist_ok=True)
    remote_dir.mkdir(parents=True, exist_ok=True)
    data_dir.mkdir(parents=True, exist_ok=True)

    monkeypatch.setattr(config, "COURSES_DIR", courses_dir)
    monkeypatch.setattr(config, "DATA_DIR", data_dir)
    monkeypatch.setattr(config, "DB_PATH", data_dir / "study_records.db")
    monkeypatch.setattr(config, "INDEX_CACHE_PATH", data_dir / "index_cache.json")

    db.init_db()
    registry.reload()
    with TestClient(app) as tc:
        yield {
            "client": tc,
            "courses_dir": courses_dir,
            "remote_dir": remote_dir,
            "data_dir": data_dir,
        }


def test_sync_file_hash_normalizes_crlf_lf_and_bom():
    lf_md = "# 标题\n第一行\n第二行\n".encode("utf-8")
    crlf_md = "# 标题\r\n第一行\r\n第二行\r\n".encode("utf-8")
    bom_crlf_md = b"\xef\xbb\xbf" + crlf_md
    assert compute_sync_file_hash("materials/a.md", lf_md) == compute_sync_file_hash(
        "materials/a.md", crlf_md
    )
    assert compute_sync_file_hash("materials/a.md", lf_md) == compute_sync_file_hash(
        "materials/a.md", bom_crlf_md
    )

    lf_json = b'{\n  "a": 1\n}\n'
    crlf_json = b'{\r\n  "a": 1\r\n}\r\n'
    assert compute_sync_file_hash("course.json", lf_json) == compute_sync_file_hash(
        "course.json", crlf_json
    )

    # Binary files must NOT be newline-normalized
    bin_a = b"\x89PNG\r\n\x1a\n"
    bin_b = b"\x89PNG\n\x1a\n"
    assert compute_sync_file_hash("materials/pic.png", bin_a) != compute_sync_file_hash(
        "materials/pic.png", bin_b
    )


def test_build_manifest_data_is_deterministic(tmp_path: Path):
    remote_dir = tmp_path / "courses"
    _write_course_files(remote_dir, "os_demo", _sample_course_files("os_demo", "操作系统"))

    m1 = course_sync.build_manifest_data(remote_dir)
    m2 = course_sync.build_manifest_data(remote_dir)
    assert m1["schema_version"] == 1
    assert len(m1["courses"]) == 1
    c1, c2 = m1["courses"][0], m2["courses"][0]
    assert c1["course_hash"].startswith("c_")
    assert c1["course_hash"] == c2["course_hash"]
    assert c1["course_full_hash"] == c2["course_full_hash"]
    assert c1["files"]["materials/01_intro.md"]["doc_hash"].startswith("d_")
    assert c1["files"]["materials/01_intro.md"]["title"] == "讲义"
    assert c1["files"]["questions/bank.json"]["question_count"] == 1
    assert len(c1["files"]["questions/bank.json"]["question_hashes"]) == 1

    out_path = course_sync.write_manifest_file(remote_dir)
    assert out_path == remote_dir / "manifest.json"
    assert b"\r\n" not in out_path.read_bytes()


def test_local_overview_and_config_secret_isolation(env):
    tc: TestClient = env["client"]
    _write_course_files(env["courses_dir"], "local_os", _sample_course_files("local_os", "本地 OS"))
    registry.reload()

    # GET /api/sync/local works completely offline
    local_res = tc.get("/api/sync/local")
    assert local_res.status_code == 200
    body = local_res.json()
    assert len(body["local_courses"]) == 1
    assert body["local_courses"][0]["id"] == "local_os"
    assert body["local_courses"][0]["course_hash"].startswith("c_")
    assert body["local_courses"][0]["question_count"] == 1

    # PUT/GET /api/sync/config stores token but never leaks it in GET
    put_res = tc.put(
        "/api/sync/config",
        json={
            "repo": "octocat/studyflow-test",
            "branch": "main",
            "mirror_prefix": "https://mirror.example.com/",
            "proxy_url": "http://127.0.0.1:7890",
            "use_system_proxy": False,
            "token": "ghp_super_secret_token",
        },
    )
    assert put_res.status_code == 200
    put_data = put_res.json()
    assert put_data["has_token"] is True
    assert "token" not in put_data
    assert put_data["mirror_prefix"] == "https://mirror.example.com"

    get_res = tc.get("/api/sync/config")
    assert get_res.status_code == 200
    get_data = get_res.json()
    assert get_data["has_token"] is True
    assert "token" not in get_data
    assert get_data["repo"] == "octocat/studyflow-test"

    # Invalid repo rejected
    bad_repo = tc.put("/api/sync/config", json={"repo": "not-valid-repo"})
    assert bad_repo.status_code == 400

    # Clear token works
    clear_res = tc.put("/api/sync/config", json={"clear_token": True})
    assert clear_res.status_code == 200
    assert clear_res.json()["has_token"] is False


def test_check_remote_courses_classifies_all_statuses(env, monkeypatch):
    tc: TestClient = env["client"]
    local_dir = env["courses_dir"]
    remote_dir = env["remote_dir"]

    # 1. not_installed: only in remote
    new_files = _sample_course_files("cn_new", "计算机网络")
    _write_course_files(remote_dir, "cn_new", new_files)

    # 2. up_to_date: identical in both
    same_files = _sample_course_files("ds_same", "数据结构")
    _write_course_files(local_dir, "ds_same", same_files)
    _write_course_files(remote_dir, "ds_same", same_files)

    # 3. update_available: remote updated, local matches .sync_state.json base
    base_files = _sample_course_files("os_upd", "操作系统")
    updated_files = _sample_course_files(
        "os_upd",
        "操作系统",
        extra_questions=[
            {
                "type": "single_choice",
                "module": "第一章",
                "difficulty": "medium",
                "stem": "os_upd 新增远程题 2",
                "options": [
                    {"key": "A", "text": "1"},
                    {"key": "B", "text": "2"},
                ],
                "answer": "B",
                "explanation": "解析 2",
                "knowledge_points": ["考点2"],
            }
        ],
    )
    os_upd_local = _write_course_files(local_dir, "os_upd", base_files)
    _write_course_files(remote_dir, "os_upd", updated_files)
    base_hashes = {
        rel: compute_sync_file_hash(rel, raw) for rel, raw in base_files.items()
    }
    course_sync._write_sync_state(
        os_upd_local, course_sync.get_sync_config(), base_hashes
    )

    # 4. local_modified: conflict because local differs from remote AND base
    orig_files = _sample_course_files("db_conf", "数据库", md_text="# DB 原始讲义\n")
    local_mod_files = _sample_course_files("db_conf", "数据库", md_text="# DB 本地修改版\n")
    remote_mod_files = _sample_course_files("db_conf", "数据库", md_text="# DB 远程修改版\n")
    db_conf_local = _write_course_files(local_dir, "db_conf", local_mod_files)
    _write_course_files(remote_dir, "db_conf", remote_mod_files)
    course_sync._write_sync_state(
        db_conf_local,
        course_sync.get_sync_config(),
        {rel: compute_sync_file_hash(rel, raw) for rel, raw in orig_files.items()},
    )

    # 5. local_only: only in local
    _write_course_files(local_dir, "my_local", _sample_course_files("my_local", "自建课程"))

    manifest = course_sync.build_manifest_data(remote_dir)
    cfg = course_sync.get_sync_config()
    manifest_url = course_sync._raw_url(cfg, "courses/manifest.json")
    mock_client = _make_mock_client({manifest_url: (200, _json_bytes(manifest))})
    monkeypatch.setattr(course_sync, "_build_httpx_client", lambda *a, **kw: mock_client)

    res = tc.post("/api/sync/check")
    assert res.status_code == 200
    by_id = {c["id"]: c for c in res.json()["courses"]}

    assert by_id["cn_new"]["status"] == "not_installed"
    assert by_id["ds_same"]["status"] == "up_to_date"
    assert by_id["os_upd"]["status"] == "update_available"
    assert by_id["os_upd"]["diff_summary"]["files_to_update"] == 1
    assert by_id["os_upd"]["diff_summary"]["questions_added"] == 1
    assert by_id["db_conf"]["status"] == "local_modified"
    assert by_id["db_conf"]["diff_summary"]["files_conflict"] == 1
    assert by_id["my_local"]["status"] == "local_only"


def test_apply_sync_selective_backup_and_preserves_db(env, monkeypatch):
    tc: TestClient = env["client"]
    local_dir = env["courses_dir"]
    remote_dir = env["remote_dir"]

    # Seed existing study record in DB before sync
    with db.connection(write=True) as conn:
        conn.execute(
            "INSERT INTO user_settings (key, value, updated_at) VALUES (?, ?, ?)",
            ("daily_goal", "42", db.utc_now()),
        )

    # Local course has conflict file + untouched extra local file
    local_files = _sample_course_files("os_sync", "操作系统", md_text="# 本地改动讲义\n")
    local_files["materials/local_note.md"] = "# 我的私人笔记\n".encode("utf-8")
    _write_course_files(local_dir, "os_sync", local_files)

    remote_os_files = _sample_course_files("os_sync", "操作系统", md_text="# 远程新讲义\n")
    _write_course_files(remote_dir, "os_sync", remote_os_files)

    new_cn_files = _sample_course_files("cn_sync", "计算机网络")
    _write_course_files(remote_dir, "cn_sync", new_cn_files)

    manifest = course_sync.build_manifest_data(remote_dir)
    cfg = course_sync.get_sync_config()
    url_map = {
        course_sync._raw_url(cfg, "courses/manifest.json"): (200, _json_bytes(manifest))
    }
    for rel, raw in remote_os_files.items():
        url_map[course_sync._raw_url(cfg, f"courses/os_sync/{rel}")] = (200, raw)
    for rel, raw in new_cn_files.items():
        url_map[course_sync._raw_url(cfg, f"courses/cn_sync/{rel}")] = (200, raw)

    mock_client = _make_mock_client(url_map)
    monkeypatch.setattr(course_sync, "_build_httpx_client", lambda *a, **kw: mock_client)

    # Apply: download full new course cn_sync + explicitly overwrite 1 conflict file in os_sync
    res = tc.post(
        "/api/sync/apply",
        json={
            "selections": [
                {"course_id": "cn_sync"},
                {"course_id": "os_sync", "files": ["materials/01_intro.md"]},
            ],
            "create_backup": True,
        },
    )
    assert res.status_code == 200
    payload = res.json()
    assert payload["status"] == "ok"
    assert payload["courses_loaded"] == 2
    assert payload["total_questions"] == 2

    # Private local note untouched
    assert (local_dir / "os_sync" / "materials" / "local_note.md").read_text(
        encoding="utf-8"
    ) == "# 我的私人笔记\n"
    # Overwritten file updated
    assert (local_dir / "os_sync" / "materials" / "01_intro.md").read_text(
        encoding="utf-8"
    ) == "# 远程新讲义\n"
    # Backup created under data/sync_backups/os_sync/<timestamp>/materials/01_intro.md
    backups = list((env["data_dir"] / "sync_backups" / "os_sync").rglob("01_intro.md"))
    assert len(backups) == 1
    assert backups[0].read_text(encoding="utf-8") == "# 本地改动讲义\n"
    # .sync_state.json written for both courses
    assert (local_dir / "cn_sync" / ".sync_state.json").is_file()
    assert (local_dir / "os_sync" / ".sync_state.json").is_file()
    # Existing DB setting preserved
    with db.connection() as conn:
        row = conn.execute(
            "SELECT value FROM user_settings WHERE key = 'daily_goal'"
        ).fetchone()
    assert row is not None and row["value"] == "42"


def test_tampered_sha256_rejected_without_corrupting_local(env, monkeypatch):
    tc: TestClient = env["client"]
    local_dir = env["courses_dir"]
    remote_dir = env["remote_dir"]

    original_md = "# 原始安全内容\n"
    _write_course_files(local_dir, "sec_os", _sample_course_files("sec_os", "安全 OS", md_text=original_md))
    _write_course_files(remote_dir, "sec_os", _sample_course_files("sec_os", "安全 OS", md_text="# 预期远程内容\n"))

    manifest = course_sync.build_manifest_data(remote_dir)
    cfg = course_sync.get_sync_config()
    url_map = {
        course_sync._raw_url(cfg, "courses/manifest.json"): (200, _json_bytes(manifest)),
        course_sync._raw_url(cfg, "courses/sec_os/materials/01_intro.md"): (
            200,
            "# 被篡改的响应\n".encode("utf-8"),
        ),
    }
    mock_client = _make_mock_client(url_map)
    monkeypatch.setattr(course_sync, "_build_httpx_client", lambda *a, **kw: mock_client)

    res = tc.post(
        "/api/sync/apply",
        json={"selections": [{"course_id": "sec_os", "files": ["materials/01_intro.md"]}]},
    )
    assert res.status_code == 502
    assert (local_dir / "sec_os" / "materials" / "01_intro.md").read_text(
        encoding="utf-8"
    ) == original_md


def test_path_traversal_rejected(env, monkeypatch):
    tc: TestClient = env["client"]
    remote_dir = env["remote_dir"]
    _write_course_files(remote_dir, "safe_os", _sample_course_files("safe_os", "Safe OS"))
    manifest = course_sync.build_manifest_data(remote_dir)
    cfg = course_sync.get_sync_config()
    mock_client = _make_mock_client(
        {course_sync._raw_url(cfg, "courses/manifest.json"): (200, _json_bytes(manifest))}
    )
    monkeypatch.setattr(course_sync, "_build_httpx_client", lambda *a, **kw: mock_client)

    res = tc.post(
        "/api/sync/apply",
        json={"selections": [{"course_id": "safe_os", "files": ["../evil.json"]}]},
    )
    assert res.status_code == 400
    with pytest.raises(HTTPException) as exc_info:
        course_sync._validate_rel_path(".hidden/secret.json")
    assert exc_info.value.status_code == 400


def test_sync_exposes_pack_metadata_and_keeps_custom_pack_local_only(env, monkeypatch):
    tc: TestClient = env["client"]
    local_dir = env["courses_dir"]
    remote_dir = env["remote_dir"]

    remote_pack_rel = "questions/single_choice/01_core.json"
    remote_pack_content = _json_bytes(
        {
            "pack_id": "os_sc_core",
            "title": "核心单选综合题单",
            "focus": "全章高频单选",
            "difficulty": "medium",
            "tags": ["高频"],
            "questions": [
                {
                    # Omits "type" -> inherited from single_choice/ folder
                    "module": "进程",
                    "stem": "远程单选 1",
                    "options": [{"key": "A", "text": "a"}, {"key": "B", "text": "b"}],
                    "answer": "A",
                    "explanation": "ok",
                }
            ],
        }
    )
    course_meta = _json_bytes({"id": "os_pack", "name": "操作系统"})
    _write_course_files(
        remote_dir,
        "os_pack",
        {"course.json": course_meta, remote_pack_rel: remote_pack_content},
    )

    custom_pack_rel = "questions/single_choice/my_custom.json"
    custom_pack_content = _json_bytes(
        {
            "pack_id": "my_custom_sc",
            "title": "我的自建题单",
            "focus": "个人易错题",
            "difficulty": "hard",
            "tags": ["自建"],
            "questions": [
                {
                    "module": "内存",
                    "stem": "自建单选 1",
                    "options": [{"key": "A", "text": "x"}, {"key": "B", "text": "y"}],
                    "answer": "B",
                    "explanation": "ok",
                }
            ],
        }
    )
    _write_course_files(
        local_dir,
        "os_pack",
        {
            "course.json": course_meta,
            remote_pack_rel: remote_pack_content,
            custom_pack_rel: custom_pack_content,
        },
    )

    manifest = course_sync.build_manifest_data(remote_dir)
    # Verify manifest inherits type from folder and embeds pack metadata
    rf = manifest["courses"][0]["files"][remote_pack_rel]
    assert rf["pack_id"] == "os_sc_core"
    assert rf["title"] == "核心单选综合题单"
    assert rf["type_folder"] == "single_choice"
    assert rf["primary_type"] == "single_choice"
    assert rf["focus"] == "全章高频单选"
    assert rf["difficulty"] == "medium"
    assert rf["question_count"] == 1
    assert len(rf["question_hashes"]) == 1

    cfg = course_sync.get_sync_config()
    mock_client = _make_mock_client(
        {course_sync._raw_url(cfg, "courses/manifest.json"): (200, _json_bytes(manifest))}
    )
    monkeypatch.setattr(course_sync, "_build_httpx_client", lambda *a, **kw: mock_client)

    res = tc.post("/api/sync/check")
    assert res.status_code == 200
    c = res.json()["courses"][0]
    assert c["status"] == "up_to_date"
    assert c["diff_summary"]["files_conflict"] == 0
    assert c["diff_summary"]["files_local_only"] == 1

    files_by_path = {f["path"]: f for f in c["files"]}
    assert files_by_path[remote_pack_rel]["title"] == "核心单选综合题单"
    assert files_by_path[remote_pack_rel]["type_folder"] == "single_choice"
    assert files_by_path[remote_pack_rel]["difficulty"] == "medium"
    assert files_by_path[remote_pack_rel]["focus"] == "全章高频单选"
    assert files_by_path[custom_pack_rel]["status"] == "local_only"
    assert files_by_path[custom_pack_rel]["title"] == "我的自建题单"


def test_deprecated_files_cleanup_respects_local_modifications(env, monkeypatch):
    tc: TestClient = env["client"]
    local_dir = env["courses_dir"]
    remote_dir = env["remote_dir"]

    course_meta = _json_bytes({"id": "legacy_os", "name": "旧版迁移测试"})
    new_pack_rel = "questions/single_choice/01_core.json"
    new_pack_bytes = _json_bytes(
        {
            "pack_id": "core_sc",
            "title": "新核心单选",
            "questions": [
                {
                    "module": "第一章",
                    "stem": "新题目",
                    "options": [{"key": "A", "text": "a"}, {"key": "B", "text": "b"}],
                    "answer": "A",
                    "explanation": "ok",
                }
            ],
        }
    )
    _write_course_files(
        remote_dir,
        "legacy_os",
        {"course.json": course_meta, new_pack_rel: new_pack_bytes},
    )

    unmodified_legacy_rel = "questions/choice_bank.json"
    unmodified_legacy_bytes = _json_bytes({"type": "single_choice", "questions": []})
    unmodified_sha = compute_sync_file_hash(unmodified_legacy_rel, unmodified_legacy_bytes)

    modified_legacy_rel = "questions/short_answer.json"
    orig_sa_bytes = _json_bytes({"type": "short_answer", "questions": []})
    orig_sa_sha = compute_sync_file_hash(modified_legacy_rel, orig_sa_bytes)
    user_mod_sa_bytes = _json_bytes(
        {
            "type": "short_answer",
            "questions": [{"stem": "用户自加简答", "answer": "答案"}],
        }
    )

    _write_course_files(
        local_dir,
        "legacy_os",
        {
            "course.json": course_meta,
            unmodified_legacy_rel: unmodified_legacy_bytes,
            modified_legacy_rel: user_mod_sa_bytes,
        },
    )

    manifest = course_sync.build_manifest_data(remote_dir)
    manifest["courses"][0]["deprecated_files"] = [
        {"path": unmodified_legacy_rel, "sha256": unmodified_sha},
        {"path": modified_legacy_rel, "sha256": orig_sa_sha},
    ]

    cfg = course_sync.get_sync_config()
    url_map = {
        course_sync._raw_url(cfg, "courses/manifest.json"): (200, _json_bytes(manifest)),
        course_sync._raw_url(cfg, f"courses/legacy_os/{new_pack_rel}"): (200, new_pack_bytes),
    }
    mock_client = _make_mock_client(url_map)
    monkeypatch.setattr(course_sync, "_build_httpx_client", lambda *a, **kw: mock_client)

    res = tc.post(
        "/api/sync/apply",
        json={"selections": [{"course_id": "legacy_os"}], "create_backup": True},
    )
    assert res.status_code == 200
    updated = res.json()["updated_courses"][0]
    assert unmodified_legacy_rel in updated["removed_deprecated"]
    assert modified_legacy_rel not in updated["removed_deprecated"]

    # Unmodified legacy file removed and archived under sync_backups/.../deprecated/
    assert not (local_dir / "legacy_os" / unmodified_legacy_rel).exists()
    archived = list(
        (env["data_dir"] / "sync_backups" / "legacy_os").rglob("choice_bank.json")
    )
    assert len(archived) == 1

    # User-modified legacy file preserved untouched!
    assert (local_dir / "legacy_os" / modified_legacy_rel).is_file()
    assert (local_dir / "legacy_os" / modified_legacy_rel).read_bytes() == user_mod_sa_bytes
