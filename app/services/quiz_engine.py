import json
import random
import sqlite3
import uuid
from typing import Any

from fastapi import HTTPException

from app import db
from app.services.course_loader import Course, option_key, registry

TYPE_LABELS: dict[str, str] = {
    "single_choice": "单选题",
    "multiple_choice": "多选题",
    "short_answer": "简答与分析",
    "calculation": "综合计算",
    "coding": "PV/编程题",
}
SUBJECTIVE_TYPES = {"short_answer", "calculation", "coding"}
OBJECTIVE_TYPES = {"single_choice", "multiple_choice"}


def _parse_self_grade(raw: Any) -> float:
    if isinstance(raw, str):
        mapping = {"correct": 1.0, "partial": 0.5, "wrong": 0.0, "1": 1.0, "0.5": 0.5, "0": 0.0}
        val = mapping.get(raw.strip().lower())
        if val is not None:
            return val
    elif isinstance(raw, (int, float)) and not isinstance(raw, bool):
        fval = float(raw)
        if fval in (0.0, 0.5, 1.0):
            return fval
    raise HTTPException(400, "主观题自评等级无效，仅支持 correct/partial/wrong 或 1.0/0.5/0.0")


def _load_question_stats(course_id: str) -> dict[str, dict]:
    with db.connection() as conn:
        rows = conn.execute(
            "SELECT * FROM question_stats WHERE course_id = ?", (course_id,)
        ).fetchall()
    return {row["q_hash"]: dict(row) for row in rows}


def _prioritize_pool(
    pool: list[dict], stats_map: dict[str, dict], strategy: str, rng: random.Random
) -> list[dict]:
    items = list(pool)
    rng.shuffle(items)
    if strategy == "unseen_first":
        items.sort(key=lambda q: stats_map.get(q["q_hash"], {}).get("attempts", 0))
    elif strategy == "mistakes_only":
        items = [q for q in items if stats_map.get(q["q_hash"], {}).get("in_mistake_book", 0) == 1]
    elif strategy == "weak_first":
        def weak_key(q: dict) -> tuple[int, float, int]:
            st = stats_map.get(q["q_hash"])
            if not st:
                return (1, 0.5, 0)
            att = st["attempts"] or 0
            wrong = st["wrong_count"] or 0
            in_mb = st["in_mistake_book"] or 0
            ratio = (wrong / att) if att > 0 else 0.0
            return (0 if in_mb else 1, -ratio, -wrong)
        items.sort(key=weak_key)
    return items


def _mapped_options_and_answer(
    question: dict, option_order: list[str] | None
) -> tuple[list[dict], Any]:
    raw_options = question.get("options") or []
    q_type = question["type"]
    if q_type not in OBJECTIVE_TYPES or not raw_options:
        return [], question["correct_answer"]

    by_orig = {opt["key"]: opt["text"] for opt in raw_options}
    if not option_order:
        return list(raw_options), question["correct_answer"]

    mapped_options = []
    orig_to_new: dict[str, str] = {}
    for idx, orig_key in enumerate(option_order):
        if orig_key not in by_orig:
            continue
        new_key = option_key(idx)
        orig_to_new[orig_key] = new_key
        mapped_options.append({"key": new_key, "text": by_orig[orig_key]})

    if q_type == "single_choice":
        orig_ans = str(question["correct_answer"] or "").strip().upper()
        mapped_ans = orig_to_new.get(orig_ans, orig_ans)
    else:
        orig_list = question["correct_answer"] if isinstance(question["correct_answer"], list) else []
        mapped_ans = sorted(orig_to_new.get(k, k) for k in orig_list)

    return mapped_options, mapped_ans


def _build_question_item(
    course: Course,
    index: int,
    question: dict,
    option_order: list[str] | None,
    answer_row: dict | None,
    stat_row: dict | None,
    force_reveal: bool = False,
) -> dict:
    mapped_options, mapped_correct = _mapped_options_and_answer(question, option_order)
    locked = answer_row is not None
    show_solution = locked or force_reveal

    item: dict[str, Any] = {
        "index": index,
        "q_hash": question["q_hash"],
        "type": question["type"],
        "type_label": TYPE_LABELS.get(question["type"], question["type"]),
        "module": question["module"],
        "difficulty": question["difficulty"],
        "stem": question["stem"],
        "options": mapped_options if question["type"] in OBJECTIVE_TYPES else None,
        "source": question.get("source") or "",
        "is_bookmarked": bool(stat_row["is_bookmarked"]) if stat_row else False,
        "in_mistake_book": bool(stat_row["in_mistake_book"]) if stat_row else False,
        "locked": locked,
        "user_answer": json.loads(answer_row["user_answer_json"]) if locked else None,
        "is_correct": answer_row["is_correct"] if locked else None,
        "earned_score": answer_row["earned_score"] if locked else None,
        "max_score": answer_row["max_score"] if locked else 1.0,
        "time_spent_sec": answer_row["time_spent_sec"] if locked else 0,
        "correct_answer": mapped_correct if show_solution else None,
        "explanation": question.get("explanation", "") if show_solution else None,
        "key_points": question.get("key_points") or [] if show_solution else None,
        "knowledge_points": (
            course.knowledge_points(question.get("knowledge_points") or [])
            if show_solution
            else None
        ),
    }
    return item


def create_session(
    course_id: str,
    mode: str = "random",
    total_count: int = 15,
    type_quotas: dict[str, int] | None = None,
    allowed_types: list[str] | None = None,
    modules: list[str] | None = None,
    pack_ids: list[str] | None = None,
    strategy: str = "all_random",
    shuffle_options: bool = True,
    source_session_id: str | None = None,
) -> dict:
    course = registry.get(course_id)
    stats_map = _load_question_stats(course_id)
    rng = random.Random()

    all_questions = list(course.questions.values())
    if pack_ids:
        pack_set = set(pack_ids)
        all_questions = [
            q for q in all_questions if any(pid in (q.get("packs") or []) for pid in pack_set)
        ]
    if modules:
        mod_set = set(modules)
        all_questions = [q for q in all_questions if q["module"] in mod_set]
    if allowed_types:
        type_set = set(allowed_types)
        all_questions = [q for q in all_questions if q["type"] in type_set]

    selected: list[dict] = []

    if mode == "retry_session":
        if not source_session_id:
            raise HTTPException(400, "重练错题模式缺少 source_session_id")
        with db.connection() as conn:
            src = conn.execute(
                "SELECT * FROM quiz_sessions WHERE session_id = ?", (source_session_id,)
            ).fetchone()
            if not src:
                raise HTTPException(404, "原练习会话不存在")
            q_hashes = json.loads(src["question_hashes_json"])
            ans_rows = conn.execute(
                "SELECT q_hash, is_correct FROM session_answers WHERE session_id = ?",
                (source_session_id,),
            ).fetchall()
        ans_map = {r["q_hash"]: r["is_correct"] for r in ans_rows}
        wrong_hashes = [
            qh for qh in q_hashes if qh in course.questions and (qh not in ans_map or ans_map[qh] < 1.0)
        ]
        selected = [course.questions[qh] for qh in wrong_hashes]
        rng.shuffle(selected)

    elif mode == "mistakes":
        mistake_pool = [
            q for q in all_questions
            if stats_map.get(q["q_hash"], {}).get("in_mistake_book", 0) == 1
        ]
        rng.shuffle(mistake_pool)
        limit = total_count if (total_count and total_count > 0) else len(mistake_pool)
        selected = mistake_pool[:limit]

    elif mode == "custom":
        quotas = type_quotas or {}
        picked_hashes: set[str] = set()
        for q_type, count in quotas.items():
            if not count or count <= 0:
                continue
            type_pool = [q for q in all_questions if q["type"] == q_type and q["q_hash"] not in picked_hashes]
            ordered = _prioritize_pool(type_pool, stats_map, strategy, rng)
            chosen = ordered[:count]
            for q in chosen:
                picked_hashes.add(q["q_hash"])
                selected.append(q)
        rng.shuffle(selected)

    else:  # random
        ordered = _prioritize_pool(all_questions, stats_map, strategy, rng)
        limit = max(1, total_count or 15)
        selected = ordered[:limit]
        rng.shuffle(selected)

    if not selected:
        raise HTTPException(400, "当前筛选条件下没有可用题目，请放宽题型、题单、章节或策略限制")

    question_hashes = [q["q_hash"] for q in selected]
    option_orders: dict[str, list[str]] = {}
    if shuffle_options:
        for q in selected:
            if q["type"] in OBJECTIVE_TYPES and q.get("options"):
                orig_keys = [opt["key"] for opt in q["options"]]
                rng.shuffle(orig_keys)
                option_orders[q["q_hash"]] = orig_keys

    session_id = f"s_{uuid.uuid4().hex[:12]}"
    now = db.utc_now()
    config_payload = {
        "mode": mode,
        "total_count": total_count,
        "type_quotas": type_quotas or {},
        "allowed_types": allowed_types or [],
        "modules": modules or [],
        "pack_ids": pack_ids or [],
        "strategy": strategy,
        "shuffle_options": shuffle_options,
        "source_session_id": source_session_id,
    }
    max_score = float(len(question_hashes))

    with db.connection(write=True) as conn:
        conn.execute(
            """
            INSERT INTO quiz_sessions (
                session_id, course_id, mode, config_json, question_hashes_json,
                option_orders_json, status, total_questions, earned_score, max_score, started_at
            ) VALUES (?, ?, ?, ?, ?, ?, 'in_progress', ?, 0.0, ?, ?)
            """,
            (
                session_id,
                course_id,
                mode,
                json.dumps(config_payload, ensure_ascii=False),
                json.dumps(question_hashes, ensure_ascii=False),
                json.dumps(option_orders, ensure_ascii=False),
                len(question_hashes),
                max_score,
                now,
            ),
        )

    return get_session_view(session_id)


def get_session_view(session_id: str) -> dict:
    with db.connection() as conn:
        sess = conn.execute(
            "SELECT * FROM quiz_sessions WHERE session_id = ?", (session_id,)
        ).fetchone()
        if not sess:
            raise HTTPException(404, "练习会话不存在")
        ans_rows = conn.execute(
            "SELECT * FROM session_answers WHERE session_id = ?", (session_id,)
        ).fetchall()
        stat_rows = conn.execute(
            "SELECT * FROM question_stats WHERE course_id = ?", (sess["course_id"],)
        ).fetchall()

    course = registry.get(sess["course_id"])
    q_hashes: list[str] = json.loads(sess["question_hashes_json"])
    option_orders: dict[str, list[str]] = json.loads(sess["option_orders_json"])
    ans_map = {r["q_hash"]: dict(r) for r in ans_rows}
    stat_map = {r["q_hash"]: dict(r) for r in stat_rows}
    is_completed = sess["status"] == "completed"

    items = []
    for idx, qh in enumerate(q_hashes):
        q = course.questions.get(qh)
        if not q:
            continue
        items.append(
            _build_question_item(
                course,
                idx,
                q,
                option_orders.get(qh),
                ans_map.get(qh),
                stat_map.get(qh),
                force_reveal=is_completed,
            )
        )

    return {
        "session_id": sess["session_id"],
        "course_id": sess["course_id"],
        "course_name": course.metadata["name"],
        "mode": sess["mode"],
        "status": sess["status"],
        "total_questions": len(items),
        "answered_count": len(ans_map),
        "started_at": sess["started_at"],
        "completed_at": sess["completed_at"],
        "questions": items,
    }


def reveal_subjective(session_id: str, q_hash: str) -> dict:
    with db.connection() as conn:
        sess = conn.execute(
            "SELECT * FROM quiz_sessions WHERE session_id = ?", (session_id,)
        ).fetchone()
    if not sess:
        raise HTTPException(404, "练习会话不存在")

    q_hashes = json.loads(sess["question_hashes_json"])
    if q_hash not in q_hashes:
        raise HTTPException(404, "该题目不属于当前会话")

    course = registry.get(sess["course_id"])
    q = course.questions.get(q_hash)
    if not q:
        raise HTTPException(404, "题目在题库中不存在")
    if q["type"] not in SUBJECTIVE_TYPES:
        raise HTTPException(400, "客观题需先提交作答后才能查看参考答案")

    return {
        "q_hash": q_hash,
        "correct_answer": q["correct_answer"],
        "explanation": q.get("explanation", ""),
        "key_points": q.get("key_points") or [],
        "knowledge_points": course.knowledge_points(q.get("knowledge_points") or []),
    }


def submit_answer(
    session_id: str,
    q_hash: str,
    user_answer: Any,
    self_grade: Any = None,
    time_spent_sec: int = 0,
) -> dict:
    with db.connection(write=True) as conn:
        sess = conn.execute(
            "SELECT * FROM quiz_sessions WHERE session_id = ?", (session_id,)
        ).fetchone()
        if not sess:
            raise HTTPException(404, "练习会话不存在")
        if sess["status"] == "completed":
            raise HTTPException(409, "本次练习已交卷锁定，不可修改作答")

        q_hashes: list[str] = json.loads(sess["question_hashes_json"])
        if q_hash not in q_hashes:
            raise HTTPException(404, "该题目不属于当前会话")

        existing = conn.execute(
            "SELECT 1 FROM session_answers WHERE session_id = ? AND q_hash = ?",
            (session_id, q_hash),
        ).fetchone()
        if existing:
            raise HTTPException(409, "本题已作答锁定，不可修改结果")

        course = registry.get(sess["course_id"])
        q = course.questions.get(q_hash)
        if not q:
            raise HTTPException(404, "题目在题库中不存在")

        option_orders: dict[str, list[str]] = json.loads(sess["option_orders_json"])
        opt_order = option_orders.get(q_hash)
        _, mapped_correct = _mapped_options_and_answer(q, opt_order)

        q_type = q["type"]
        if q_type == "single_choice":
            if not user_answer or not isinstance(user_answer, str):
                raise HTTPException(400, "请选择一个选项")
            normalized_user = user_answer.strip().upper()
            is_correct = 1.0 if normalized_user == mapped_correct else 0.0
            stored_user_answer: Any = normalized_user
        elif q_type == "multiple_choice":
            if isinstance(user_answer, str):
                picks = sorted({c.strip().upper() for c in user_answer.replace(",", " ").split() if c.strip()})
            elif isinstance(user_answer, list):
                picks = sorted({str(c).strip().upper() for c in user_answer if str(c).strip()})
            else:
                raise HTTPException(400, "请至少选择一个选项")
            if not picks:
                raise HTTPException(400, "请至少选择一个选项")
            expected_set = set(mapped_correct if isinstance(mapped_correct, list) else [])
            is_correct = 1.0 if set(picks) == expected_set else 0.0
            stored_user_answer = picks
        elif q_type in SUBJECTIVE_TYPES:
            is_correct = _parse_self_grade(self_grade)
            stored_user_answer = "" if user_answer is None else str(user_answer)
        else:
            raise HTTPException(400, f"不支持的题型: {q_type}")

        max_score = 1.0
        earned_score = is_correct
        now = db.utc_now()
        kp_names = q.get("knowledge_points") or []
        spent = max(0, int(time_spent_sec or 0))

        try:
            conn.execute(
                """
                INSERT INTO session_answers (
                    session_id, q_hash, q_type, user_answer_json, is_correct,
                    earned_score, max_score, knowledge_points_json, locked, answered_at, time_spent_sec
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?)
                """,
                (
                    session_id,
                    q_hash,
                    q_type,
                    json.dumps(stored_user_answer, ensure_ascii=False),
                    is_correct,
                    earned_score,
                    max_score,
                    json.dumps(kp_names, ensure_ascii=False),
                    now,
                    spent,
                ),
            )
        except sqlite3.IntegrityError as exc:
            raise HTTPException(409, "本题已作答锁定，不可修改结果") from exc

        # Update cross-session question_stats
        cur_stat = conn.execute(
            "SELECT * FROM question_stats WHERE course_id = ? AND q_hash = ?",
            (sess["course_id"], q_hash),
        ).fetchone()
        is_full_correct = 1 if is_correct >= 1.0 else 0
        is_wrong = 1 if is_correct < 1.0 else 0
        if cur_stat:
            new_mistake_flag = 1 if is_wrong else 0
            conn.execute(
                """
                UPDATE question_stats
                SET attempts = attempts + 1,
                    correct_count = correct_count + ?,
                    wrong_count = wrong_count + ?,
                    last_result = ?,
                    in_mistake_book = ?,
                    last_practiced_at = ?
                WHERE course_id = ? AND q_hash = ?
                """,
                (
                    is_full_correct,
                    is_wrong,
                    is_correct,
                    new_mistake_flag,
                    now,
                    sess["course_id"],
                    q_hash,
                ),
            )
        else:
            conn.execute(
                """
                INSERT INTO question_stats (
                    course_id, q_hash, attempts, correct_count, wrong_count,
                    last_result, is_bookmarked, in_mistake_book, last_practiced_at
                ) VALUES (?, ?, 1, ?, ?, ?, 0, ?, ?)
                """,
                (
                    sess["course_id"],
                    q_hash,
                    is_full_correct,
                    is_wrong,
                    is_correct,
                    is_wrong,
                    now,
                ),
            )

        # Update session running score
        conn.execute(
            "UPDATE quiz_sessions SET earned_score = earned_score + ? WHERE session_id = ?",
            (earned_score, session_id),
        )

        ans_row = dict(
            conn.execute(
                "SELECT * FROM session_answers WHERE session_id = ? AND q_hash = ?",
                (session_id, q_hash),
            ).fetchone()
        )
        stat_row = dict(
            conn.execute(
                "SELECT * FROM question_stats WHERE course_id = ? AND q_hash = ?",
                (sess["course_id"], q_hash),
            ).fetchone()
        )

    idx = q_hashes.index(q_hash)
    return _build_question_item(course, idx, q, opt_order, ans_row, stat_row, force_reveal=True)
