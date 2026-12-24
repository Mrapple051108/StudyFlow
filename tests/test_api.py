import json
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app import config, db
from app.main import app
from app.services.course_loader import registry
from app.services.hash_utils import compute_question_hash


SAMPLE_MD = """# 测试课程讲义

## 一、内存管理

### 1.1 快表（TLB）与地址变换
快表（TLB）是一种高速联想寄存器，用于缓存活跃页表项，解决分页系统地址变换速度慢的问题。

```c
// 代码块内的伪标题不应出现在 TOC
# define MAX_TLB 64
```

### 1.2 银行家算法
银行家算法通过安全性检查寻找安全序列来避免死锁。
"""


def _seed_temp_course(courses_dir: Path) -> None:
    cdir = courses_dir / "demo_os"
    (cdir / "materials").mkdir(parents=True, exist_ok=True)
    (cdir / "questions").mkdir(parents=True, exist_ok=True)
    (cdir / "course.json").write_text(
        json.dumps(
            {
                "id": "demo_os",
                "name": "测试操作系统",
                "short_name": "OS",
                "description": "测试课程",
                "accent_color": "#2563EB",
            },
            ensure_ascii=False,
        ),
        encoding="utf-8",
    )
    (cdir / "knowledge_map.json").write_text(
        json.dumps(
            {
                "快表(TLB)": {
                    "aliases": ["TLB", "快表", "联想寄存器"],
                    "regex": "快表|TLB|联想寄存器",
                    "preferred_docs": ["01_讲义.md"],
                },
                "银行家算法": {
                    "aliases": ["银行家", "安全序列"],
                    "regex": "银行家算法|安全序列",
                },
            },
            ensure_ascii=False,
        ),
        encoding="utf-8",
    )
    (cdir / "materials" / "01_讲义.md").write_text(SAMPLE_MD, encoding="utf-8")

    q1 = {
        "type": "single_choice",
        "module": "内存管理",
        "difficulty": "easy",
        "stem": "快表（TLB）主要解决什么问题？",
        "options": [
            {"key": "A", "text": "解决内存碎片"},
            {"key": "B", "text": "加快地址变换速度"},
            {"key": "C", "text": "减少页表体积"},
            {"key": "D", "text": "防止死锁"},
        ],
        "answer": "B",
        "explanation": "快表（TLB）缓存活跃页表项，加快分页地址变换速度。",
        "knowledge_points": ["快表(TLB)"],
    }
    q2 = {
        "type": "single_choice",
        "module": "同步与死锁",
        "difficulty": "medium",
        "stem": "银行家算法属于下列哪一类死锁处理策略？",
        "options": [
            {"key": "A", "text": "死锁预防"},
            {"key": "B", "text": "死锁避免"},
            {"key": "C", "text": "死锁检测"},
            {"key": "D", "text": "鸵鸟策略"},
        ],
        "answer": "B",
        "explanation": "银行家算法通过动态检测安全序列避免死锁。",
        "knowledge_points": ["银行家算法"],
    }
    # Duplicate of q1 to verify dedup
    q1_dup = dict(q1)
    q3 = {
        "type": "calculation",
        "module": "内存管理",
        "difficulty": "medium",
        "stem": "内存访问 100ns，快表 20ns，命中率 90%，求串行 EAT。",
        "answer": "EAT = 0.9*(20+100) + 0.1*(20+200) = 130ns",
        "explanation": "串行查询先查快表，未命中再查内存页表。",
        "knowledge_points": ["快表(TLB)"],
    }
    q4 = {
        "type": "multiple_choice",
        "module": "内存管理",
        "difficulty": "medium",
        "stem": "关于快表（TLB）与银行家算法的正确说法有？",
        "options": [
            {"key": "A", "text": "快表加速地址变换"},
            {"key": "B", "text": "银行家算法避免死锁"},
            {"key": "C", "text": "快表减小页表体积"},
            {"key": "D", "text": "银行家算法用于页面置换"},
        ],
        "answer": ["A", "B"],
        "explanation": "快表加速地址变换，银行家算法用于死锁避免。",
        "knowledge_points": ["快表(TLB)", "银行家算法"],
    }
    (cdir / "questions" / "all.json").write_text(
        json.dumps({"questions": [q1, q1_dup, q2, q3, q4]}, ensure_ascii=False),
        encoding="utf-8",
    )


@pytest.fixture()
def client(tmp_path: Path, monkeypatch):
    courses_dir = tmp_path / "courses"
    data_dir = tmp_path / "data"
    _seed_temp_course(courses_dir)

    monkeypatch.setattr(config, "COURSES_DIR", courses_dir)
    monkeypatch.setattr(config, "DATA_DIR", data_dir)
    monkeypatch.setattr(config, "DB_PATH", data_dir / "study_records.db")
    monkeypatch.setattr(config, "INDEX_CACHE_PATH", data_dir / "index_cache.json")

    db.init_db()
    registry.reload()
    with TestClient(app) as tc:
        yield tc


def test_course_load_dedup_and_reload(client: TestClient):
    res = client.get("/api/courses")
    assert res.status_code == 200
    courses = res.json()["courses"]
    assert len(courses) == 1
    assert courses[0]["id"] == "demo_os"
    # 5 raw entries with 1 duplicate -> 4 unique questions
    assert courses[0]["question_count"] == 4
    assert courses[0]["material_count"] == 1

    # Deterministic hash check
    h1, _ = compute_question_hash("demo_os", "single_choice", "A  B", [{"key": "A", "text": "x"}])
    h2, _ = compute_question_hash("demo_os", "single_choice", " A B \r\n", [{"key": "A", "text": "x "}])
    assert h1 == h2 and h1.startswith("q_")

    reload_res = client.post("/api/system/reload")
    assert reload_res.status_code == 200
    assert reload_res.json()["total_questions"] == 4


def test_materials_toc_progress_and_knowledge_search(client: TestClient):
    mats = client.get("/api/courses/demo_os/materials").json()["materials"]
    assert len(mats) == 1
    doc_hash = mats[0]["doc_hash"]
    detail = client.get(f"/api/courses/demo_os/materials/{doc_hash}").json()
    toc_texts = [h["text"] for h in detail["toc"]]
    assert "1.1 快表（TLB）与地址变换" in toc_texts
    # Must ignore `# define MAX_TLB 64` inside fenced code block!
    assert all("MAX_TLB" not in t for t in toc_texts)

    # Save and reload progress
    put_res = client.put(
        f"/api/courses/demo_os/materials/{doc_hash}/progress",
        json={"scroll_ratio": 0.65, "last_heading_id": "sec-2"},
    )
    assert put_res.status_code == 200
    detail2 = client.get(f"/api/courses/demo_os/materials/{doc_hash}").json()
    assert detail2["scroll_ratio"] == pytest.approx(0.65)

    # Knowledge search via alias "TLB"
    kres = client.get("/api/courses/demo_os/knowledge/search", params={"q": "TLB"}).json()
    assert kres["query"] == "快表(TLB)"
    assert len(kres["snippets"]) >= 1
    assert kres["snippets"][0]["match_type"] == "heading"
    assert "快表（TLB）与地址变换" in kres["snippets"][0]["breadcrumb"][-1]
    assert kres["related_question_count"] == 3


def test_random_choice_only_and_multiple_choice_grading(client: TestClient):
    # Random mode restricted to single_choice + multiple_choice MUST exclude calculation!
    sres = client.post(
        "/api/quiz/sessions",
        json={
            "course_id": "demo_os",
            "mode": "random",
            "total_count": 10,
            "allowed_types": ["single_choice", "multiple_choice"],
            "shuffle_options": True,
        },
    )
    assert sres.status_code == 200
    sess = sres.json()
    sid = sess["session_id"]
    assert sess["total_questions"] == 3
    assert all(q["type"] in ("single_choice", "multiple_choice") for q in sess["questions"])

    mc = next(q for q in sess["questions"] if q["type"] == "multiple_choice")
    right_keys = sorted(
        o["key"] for o in mc["options"] if o["text"] in ("快表加速地址变换", "银行家算法避免死锁")
    )
    assert len(right_keys) == 2

    ans = client.post(
        f"/api/quiz/sessions/{sid}/answer",
        json={"q_hash": mc["q_hash"], "user_answer": right_keys, "time_spent_sec": 6},
    )
    assert ans.status_code == 200
    assert ans.json()["is_correct"] == 1.0
    assert ans.json()["locked"] is True
    assert ans.json()["correct_answer"] == right_keys

    # Locking still enforces 409 on multiple_choice
    dup = client.post(
        f"/api/quiz/sessions/{sid}/answer",
        json={"q_hash": mc["q_hash"], "user_answer": right_keys},
    )
    assert dup.status_code == 409


def test_custom_quiz_lock_subjective_and_report(client: TestClient):
    # Custom quota: 2 single_choice + 1 calculation
    sres = client.post(
        "/api/quiz/sessions",
        json={
            "course_id": "demo_os",
            "mode": "custom",
            "type_quotas": {"single_choice": 2, "calculation": 1},
            "shuffle_options": True,
        },
    )
    assert sres.status_code == 200
    sess = sres.json()
    sid = sess["session_id"]
    assert sess["total_questions"] == 3

    # Verify answers are hidden before lock
    for q in sess["questions"]:
        assert q["locked"] is False
        assert q["correct_answer"] is None
        assert q["explanation"] is None

    # Find each question
    choices = [q for q in sess["questions"] if q["type"] == "single_choice"]
    calcs = [q for q in sess["questions"] if q["type"] == "calculation"]
    assert len(choices) == 2 and len(calcs) == 1

    # Objective question CANNOT call reveal
    rev_err = client.post(f"/api/quiz/sessions/{sid}/reveal/{choices[0]['q_hash']}")
    assert rev_err.status_code == 400

    # Answer choice 0 correctly by finding the right option text after shuffle
    q0 = choices[0]
    right_key = next(
        o["key"] for o in q0["options"] if o["text"] in ("加快地址变换速度", "死锁避免")
    )
    a0 = client.post(
        f"/api/quiz/sessions/{sid}/answer",
        json={"q_hash": q0["q_hash"], "user_answer": right_key, "time_spent_sec": 5},
    )
    assert a0.status_code == 200
    assert a0.json()["locked"] is True
    assert a0.json()["is_correct"] == 1.0
    assert a0.json()["explanation"]

    # Re-submitting MUST return 409 Conflict (lock enforced!)
    dup = client.post(
        f"/api/quiz/sessions/{sid}/answer",
        json={"q_hash": q0["q_hash"], "user_answer": right_key},
    )
    assert dup.status_code == 409

    # Answer choice 1 WRONGLY
    q1 = choices[1]
    wrong_key = next(
        o["key"] for o in q1["options"] if o["text"] not in ("加快地址变换速度", "死锁避免")
    )
    a1 = client.post(
        f"/api/quiz/sessions/{sid}/answer",
        json={"q_hash": q1["q_hash"], "user_answer": wrong_key, "time_spent_sec": 8},
    )
    assert a1.status_code == 200
    assert a1.json()["is_correct"] == 0.0

    # Subjective question: reveal -> self_grade = "partial" (0.5)
    qc = calcs[0]
    rev = client.post(f"/api/quiz/sessions/{sid}/reveal/{qc['q_hash']}")
    assert rev.status_code == 200
    assert "130ns" in rev.json()["correct_answer"]

    ac = client.post(
        f"/api/quiz/sessions/{sid}/answer",
        json={"q_hash": qc["q_hash"], "user_answer": "算出了公式", "self_grade": "partial", "time_spent_sec": 20},
    )
    assert ac.status_code == 200
    assert ac.json()["is_correct"] == 0.5
    assert ac.json()["locked"] is True

    # Finish & check report
    rep = client.post(f"/api/quiz/sessions/{sid}/finish").json()
    assert rep["correct_count"] == 1
    assert rep["partial_count"] == 1
    assert rep["wrong_count"] == 1
    assert rep["earned_score"] == 1.5
    assert rep["max_score"] == 3.0
    assert rep["percentage"] == 50.0
    # Wrong + partial KPs share_pct sums to 100.0
    assert len(rep["wrong_knowledge_points"]) >= 1
    assert sum(kp["share_pct"] for kp in rep["wrong_knowledge_points"]) == pytest.approx(100.0, abs=0.2)

    # Retry session mistakes mode
    retry = client.post(
        "/api/quiz/sessions",
        json={"course_id": "demo_os", "mode": "retry_session", "source_session_id": sid},
    )
    assert retry.status_code == 200
    assert retry.json()["total_questions"] == 2

    # History returns both earned_score, score, and percentage (no NaN!)
    hist = client.get("/api/courses/demo_os/history").json()["sessions"]
    assert any(h["session_id"] == sid and h["percentage"] == 50.0 and h["score"] == 1.5 for h in hist)

    # Activity overview (GitHub heatmap: level by sessions, accuracy_level by avg accuracy)
    ov = client.get("/api/stats/overview").json()
    assert ov["total_sessions"] == 1
    assert ov["total_answered"] == 3
    assert ov["current_streak"] >= 1
    assert ov["today_questions"] == 3
    assert len(ov["heatmap"]) >= 365
    today_cell = next(cell for cell in ov["heatmap"] if cell["date"] == ov["today_date"])
    assert today_cell["sessions"] == 1
    assert today_cell["level"] == 1  # 1 completed session -> level 1
    assert today_cell["accuracy_level"] == 2  # 50% accuracy -> level 2 (50-69%)
    assert len(ov["recent_14_days"]) == 14
    assert len(ov["courses_overview"]) == 1
    assert any(a["id"] == "first_session" and a["unlocked"] is True for a in ov["achievements"])

    # Mistake book graduation: currently 2 mistakes (wrong choice + partial calc).
    # Drilling mistakes and answering 1 right should reduce mistake_count from 2 -> 1!
    m_before = client.get("/api/courses/demo_os/mistakes").json()["mistakes"]
    assert len(m_before) == 2
    msess = client.post(
        "/api/quiz/sessions",
        json={"course_id": "demo_os", "mode": "mistakes", "total_count": 10, "shuffle_options": False},
    ).json()
    msid = msess["session_id"]
    m_choice = next(q for q in msess["questions"] if q["type"] == "single_choice")
    right_m_key = next(
        o["key"] for o in m_choice["options"] if o["text"] in ("加快地址变换速度", "死锁避免")
    )
    ans_m = client.post(
        f"/api/quiz/sessions/{msid}/answer",
        json={"q_hash": m_choice["q_hash"], "user_answer": right_m_key},
    )
    assert ans_m.status_code == 200 and ans_m.json()["is_correct"] == 1.0
    m_after = client.get("/api/courses/demo_os/mistakes").json()["mistakes"]
    assert len(m_after) == 1
    assert client.get("/api/courses/demo_os/summary").json()["mistake_count"] == 1

    # Update daily goal setting
    g_res = client.put("/api/settings/daily-goal", json={"daily_goal": 30})
    assert g_res.status_code == 200
    assert g_res.json()["daily_goal"] == 30
    ov2 = client.get("/api/stats/overview").json()
    assert ov2["daily_goal"] == 30

    # Tiered achievements (daily / weekly / milestone) & refresh endpoint
    groups = ov2["achievement_groups"]
    assert groups["daily"]["total_count"] == 4
    assert groups["weekly"]["total_count"] == 4
    assert groups["milestone"]["total_count"] == 12
    assert groups["xp"]["level"] >= 1
    before_daily_ids = [i["id"] for i in groups["daily"]["items"]]

    ref_d = client.post("/api/achievements/refresh", json={"scope": "daily"})
    assert ref_d.status_code == 200
    after_daily_ids = [i["id"] for i in ref_d.json()["achievement_groups"]["daily"]["items"]]
    assert after_daily_ids != before_daily_ids

    ref_w = client.post("/api/achievements/refresh", json={"scope": "weekly"})
    assert ref_w.status_code == 200
    assert ref_w.json()["rotation"] == 1


def test_real_os_course_typed_packs_summary():
    # Load real workspace operating_system course directly without touching study_records.db
    from app.services.course_loader import _load_course

    os_folder = Path(__file__).resolve().parent.parent / "courses" / "operating_system"
    course = _load_course(os_folder)
    assert len(course.questions) >= 243
    assert len(course.question_packs) >= 10

    expected = {
        "os_single_choice_core": ("single_choice", 93),
        "os_single_choice_advanced": ("single_choice", 30),
        "os_multiple_choice_core": ("multiple_choice", 20),
        "os_multiple_choice_advanced": ("multiple_choice", 15),
        "os_short_answer_core": ("short_answer", 25),
        "os_short_answer_deep": ("short_answer", 12),
        "os_calculation_core": ("calculation", 28),
        "os_calculation_exam": ("calculation", 12),
        "os_coding_pv_core": ("coding", 3),
        "os_coding_pv_advanced": ("coding", 5),
    }
    for pid, (folder, cnt) in expected.items():
        assert pid in course.question_packs
        pk = course.question_packs[pid]
        assert pk.type_folder == folder
        assert pk.question_count == cnt
        assert pk.metadata()["pack_id"] == pid
        assert pk.metadata()["question_count"] == cnt


def test_typed_folder_inheritance_cross_pack_dedup_and_pack_filter(tmp_path: Path, monkeypatch):
    courses_dir = tmp_path / "courses"
    data_dir = tmp_path / "data"
    cdir = courses_dir / "pack_demo"
    (cdir / "materials").mkdir(parents=True, exist_ok=True)
    (cdir / "questions" / "single_choice").mkdir(parents=True, exist_ok=True)
    (cdir / "questions" / "calculation").mkdir(parents=True, exist_ok=True)
    (cdir / "course.json").write_text(
        json.dumps({"id": "pack_demo", "name": "题单测试课程"}, ensure_ascii=False),
        encoding="utf-8",
    )

    shared_q = {
        # Note: intentionally omits "type" to test inheritance from single_choice/ folder
        "module": "进程",
        "difficulty": "easy",
        "stem": "进程与程序的本质区别是什么？",
        "options": [
            {"key": "A", "text": "动态与静态"},
            {"key": "B", "text": "存储位置"},
        ],
        "answer": "A",
        "explanation": "进程是动态执行实例。",
        "knowledge_points": ["进程"],
    }
    unique_q2 = {
        "module": "内存",
        "difficulty": "medium",
        "stem": "缺页中断属于哪种中断？",
        "options": [
            {"key": "A", "text": "外中断"},
            {"key": "B", "text": "内中断（异常）"},
        ],
        "answer": "B",
        "explanation": "缺页属于故障异常。",
        "knowledge_points": ["缺页中断"],
    }
    calc_q = {
        "module": "调度",
        "difficulty": "hard",
        "stem": "计算平均周转时间。",
        "answer": "10ms",
        "explanation": "公式求解。",
        "knowledge_points": ["周转时间"],
    }

    (cdir / "questions" / "single_choice" / "01_core.json").write_text(
        json.dumps(
            {
                "pack_id": "sc_core",
                "title": "核心单选",
                "focus": "核心概念",
                "difficulty": "easy",
                "tags": ["基础"],
                "questions": [shared_q, unique_q2],
            },
            ensure_ascii=False,
        ),
        encoding="utf-8",
    )
    (cdir / "questions" / "single_choice" / "02_sprint.json").write_text(
        json.dumps(
            {
                "pack_id": "sc_sprint",
                "title": "冲刺单选",
                "focus": "高频重练",
                "difficulty": "hard",
                "tags": ["冲刺"],
                "questions": [shared_q],
            },
            ensure_ascii=False,
        ),
        encoding="utf-8",
    )
    (cdir / "questions" / "calculation" / "01_calc.json").write_text(
        json.dumps(
            {
                "pack_id": "calc_core",
                "title": "计算专项",
                "focus": "周转计算",
                "difficulty": "hard",
                "questions": [calc_q],
            },
            ensure_ascii=False,
        ),
        encoding="utf-8",
    )

    monkeypatch.setattr(config, "COURSES_DIR", courses_dir)
    monkeypatch.setattr(config, "DATA_DIR", data_dir)
    monkeypatch.setattr(config, "DB_PATH", data_dir / "study_records.db")
    monkeypatch.setattr(config, "INDEX_CACHE_PATH", data_dir / "index_cache.json")

    db.init_db()
    registry.reload()
    with TestClient(app) as tc:
        summary = tc.get("/api/courses/pack_demo/summary").json()
        assert summary["total_questions"] == 3
        packs = summary["packs"]
        assert [p["pack_id"] for p in packs] == ["sc_core", "sc_sprint", "calc_core"]

        course = registry.get("pack_demo")
        shared_hash, _ = compute_question_hash(
            "pack_demo", "single_choice", shared_q["stem"], shared_q["options"]
        )
        assert shared_hash in course.questions
        assert course.questions[shared_hash]["type"] == "single_choice"
        assert course.questions[shared_hash]["packs"] == ["sc_core", "sc_sprint"]

        # Filter session strictly by pack_ids=["sc_sprint"] -> only shared_q!
        sess_res = tc.post(
            "/api/quiz/sessions",
            json={
                "course_id": "pack_demo",
                "mode": "custom",
                "type_quotas": {"single_choice": 10, "calculation": 10},
                "pack_ids": ["sc_sprint"],
            },
        )
        assert sess_res.status_code == 200
        sess = sess_res.json()
        assert sess["total_questions"] == 1
        assert sess["questions"][0]["q_hash"] == shared_hash

        # Filter by calc_core -> only calc_q
        calc_res = tc.post(
            "/api/quiz/sessions",
            json={
                "course_id": "pack_demo",
                "mode": "random",
                "total_count": 10,
                "pack_ids": ["calc_core"],
            },
        )
        assert calc_res.status_code == 200
        assert calc_res.json()["total_questions"] == 1
        assert calc_res.json()["questions"][0]["type"] == "calculation"

        # Non-matching pack_ids + type yields 400 with helpful message mentioning 题单
        empty_res = tc.post(
            "/api/quiz/sessions",
            json={
                "course_id": "pack_demo",
                "mode": "random",
                "total_count": 5,
                "pack_ids": ["sc_sprint"],
                "allowed_types": ["calculation"],
            },
        )
        assert empty_res.status_code == 400
        assert "题单" in empty_res.json()["detail"]
