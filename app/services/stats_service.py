import json
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta, timezone

from fastapi import HTTPException

from app import db
from app.services.course_loader import TYPE_ORDER, registry
from app.services.quiz_engine import TYPE_LABELS, _build_question_item


def _parse_iso(ts: str | None) -> datetime | None:
    if not ts:
        return None
    try:
        return datetime.fromisoformat(ts)
    except ValueError:
        return None


def _compute_report(session_id: str, finalize: bool = False) -> dict:
    with db.connection(write=finalize) as conn:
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

        valid_hashes = [qh for qh in q_hashes if qh in course.questions]
        max_score = float(len(valid_hashes))
        earned_score = sum(ans_map[qh]["earned_score"] for qh in valid_hashes if qh in ans_map)

        duration_sec = sess["duration_sec"]
        completed_at = sess["completed_at"]
        if finalize and sess["status"] != "completed":
            completed_at = db.utc_now()
            start_dt = _parse_iso(sess["started_at"])
            end_dt = _parse_iso(completed_at)
            if start_dt and end_dt:
                duration_sec = max(1, int((end_dt - start_dt).total_seconds()))
            else:
                duration_sec = sum(r["time_spent_sec"] for r in ans_rows)
            conn.execute(
                """
                UPDATE quiz_sessions
                SET status = 'completed',
                    earned_score = ?,
                    max_score = ?,
                    completed_at = ?,
                    duration_sec = ?
                WHERE session_id = ?
                """,
                (earned_score, max_score, completed_at, duration_sec, session_id),
            )
        elif not completed_at:
            start_dt = _parse_iso(sess["started_at"])
            if start_dt:
                duration_sec = max(0, int((datetime.now(timezone.utc) - start_dt).total_seconds()))

    correct_count = 0
    partial_count = 0
    wrong_count = 0
    unanswered_count = 0

    kp_error_counter: Counter[str] = Counter()
    kp_meta: dict[str, str] = {}
    type_agg: dict[str, dict[str, float]] = defaultdict(lambda: {"total": 0, "earned": 0.0, "max_score": 0.0})
    module_agg: dict[str, dict[str, float]] = defaultdict(lambda: {"total": 0, "earned": 0.0, "max_score": 0.0})
    items = []

    for idx, qh in enumerate(valid_hashes):
        q = course.questions[qh]
        ar = ans_map.get(qh)
        sr = stat_map.get(qh)
        item = _build_question_item(
            course, idx, q, option_orders.get(qh), ar, sr, force_reveal=True
        )
        items.append(item)

        q_type = q["type"]
        mod = q["module"]
        type_agg[q_type]["total"] += 1
        type_agg[q_type]["max_score"] += 1.0
        module_agg[mod]["total"] += 1
        module_agg[mod]["max_score"] += 1.0

        if ar is None:
            unanswered_count += 1
        else:
            sc = ar["is_correct"]
            type_agg[q_type]["earned"] += ar["earned_score"]
            module_agg[mod]["earned"] += ar["earned_score"]
            if sc >= 1.0:
                correct_count += 1
            elif sc > 0.0:
                partial_count += 1
                for kp in course.knowledge_points(q.get("knowledge_points") or []):
                    kp_error_counter[kp["kp_hash"]] += 1
                    kp_meta[kp["kp_hash"]] = kp["name"]
            else:
                wrong_count += 1
                for kp in course.knowledge_points(q.get("knowledge_points") or []):
                    kp_error_counter[kp["kp_hash"]] += 1
                    kp_meta[kp["kp_hash"]] = kp["name"]

    total_kp_errors = sum(kp_error_counter.values())
    wrong_knowledge_points = [
        {
            "name": kp_meta[kp_hash],
            "kp_hash": kp_hash,
            "error_count": count,
            "share_pct": round((count / total_kp_errors) * 100, 1) if total_kp_errors > 0 else 0.0,
        }
        for kp_hash, count in kp_error_counter.most_common()
    ]

    type_breakdown = [
        {
            "type": qt,
            "label": TYPE_LABELS.get(qt, qt),
            "total": int(agg["total"]),
            "earned": round(agg["earned"], 2),
            "max_score": round(agg["max_score"], 2),
            "accuracy_pct": round((agg["earned"] / agg["max_score"]) * 100, 1)
            if agg["max_score"] > 0
            else 0.0,
        }
        for qt, agg in type_agg.items()
    ]

    module_breakdown = [
        {
            "module": mod,
            "total": int(agg["total"]),
            "earned": round(agg["earned"], 2),
            "max_score": round(agg["max_score"], 2),
            "accuracy_pct": round((agg["earned"] / agg["max_score"]) * 100, 1)
            if agg["max_score"] > 0
            else 0.0,
        }
        for mod, agg in module_agg.items()
    ]
    module_breakdown.sort(key=lambda m: (m["accuracy_pct"], -m["total"]))

    percentage = round((earned_score / max_score) * 100, 1) if max_score > 0 else 0.0

    return {
        "session_id": sess["session_id"],
        "course_id": sess["course_id"],
        "course_name": course.metadata["name"],
        "mode": sess["mode"],
        "status": "completed" if finalize else sess["status"],
        "total_questions": len(valid_hashes),
        "answered_count": len(ans_map),
        "correct_count": correct_count,
        "partial_count": partial_count,
        "wrong_count": wrong_count,
        "unanswered_count": unanswered_count,
        "earned_score": round(earned_score, 2),
        "max_score": round(max_score, 2),
        "percentage": percentage,
        "duration_sec": duration_sec,
        "started_at": sess["started_at"],
        "completed_at": completed_at,
        "wrong_knowledge_points": wrong_knowledge_points,
        "type_breakdown": type_breakdown,
        "module_breakdown": module_breakdown,
        "items": items,
    }


def finish_session(session_id: str) -> dict:
    return _compute_report(session_id, finalize=True)


def get_session_report(session_id: str) -> dict:
    return _compute_report(session_id, finalize=False)


def list_courses_with_stats() -> list[dict]:
    with db.connection() as conn:
        stat_rows = conn.execute(
            """
            SELECT course_id,
                   COUNT(*) AS attempted_count,
                   SUM(attempts) AS total_attempts,
                   SUM(correct_count) AS total_correct,
                   SUM(CASE WHEN in_mistake_book = 1 THEN 1 ELSE 0 END) AS mistake_count
            FROM question_stats
            GROUP BY course_id
            """
        ).fetchall()
    by_course = {r["course_id"]: dict(r) for r in stat_rows}

    result = []
    for course in registry.all():
        st = by_course.get(course.id, {})
        total_attempts = st.get("total_attempts") or 0
        total_correct = st.get("total_correct") or 0
        accuracy = round((total_correct / total_attempts) * 100, 1) if total_attempts > 0 else None
        result.append(
            {
                **course.metadata,
                "question_count": len(course.questions),
                "material_count": len(course.materials),
                "mistake_count": int(st.get("mistake_count") or 0),
                "attempted_count": int(st.get("attempted_count") or 0),
                "accuracy_rate": accuracy,
            }
        )
    return result


def get_course_summary(course_id: str) -> dict:
    course = registry.get(course_id)
    with db.connection() as conn:
        stat_rows = conn.execute(
            "SELECT * FROM question_stats WHERE course_id = ?", (course_id,)
        ).fetchall()
        sess_rows = conn.execute(
            """
            SELECT session_id, mode, status, total_questions, earned_score, max_score,
                   started_at, completed_at, duration_sec
            FROM quiz_sessions
            WHERE course_id = ?
            ORDER BY started_at DESC
            LIMIT 10
            """,
            (course_id,),
        ).fetchall()

    stat_map = {r["q_hash"]: dict(r) for r in stat_rows}

    type_counts: dict[str, int] = {k: 0 for k in TYPE_LABELS}
    module_counts: Counter[str] = Counter()
    kp_q_counts: Counter[str] = Counter()
    kp_wrong_counts: Counter[str] = Counter()
    kp_names: dict[str, str] = {}

    for qh, q in course.questions.items():
        qt = q["type"]
        type_counts[qt] = type_counts.get(qt, 0) + 1
        module_counts[q["module"]] += 1
        st = stat_map.get(qh)
        wrong_c = int(st["wrong_count"]) if st else 0
        for kp in course.knowledge_points(q.get("knowledge_points") or []):
            kp_q_counts[kp["kp_hash"]] += 1
            kp_wrong_counts[kp["kp_hash"]] += wrong_c
            kp_names[kp["kp_hash"]] = kp["name"]

    mistake_count = sum(1 for qh in course.questions if stat_map.get(qh, {}).get("in_mistake_book") == 1)
    bookmark_count = sum(1 for qh in course.questions if stat_map.get(qh, {}).get("is_bookmarked") == 1)
    total_attempts = sum(int(st["attempts"]) for qh, st in stat_map.items() if qh in course.questions)
    total_correct = sum(int(st["correct_count"]) for qh, st in stat_map.items() if qh in course.questions)

    recent_sessions = []
    for r in sess_rows:
        ms = r["max_score"] or 0.0
        pct = round((r["earned_score"] / ms) * 100, 1) if ms > 0 else 0.0
        recent_sessions.append({**dict(r), "score": r["earned_score"], "percentage": pct})

    kp_list = [
        {
            "kp_hash": kph,
            "name": kp_names[kph],
            "question_count": kp_q_counts[kph],
            "wrong_count": kp_wrong_counts[kph],
        }
        for kph in kp_q_counts
    ]
    kp_list.sort(key=lambda x: (-x["wrong_count"], -x["question_count"], x["name"]))

    type_rank = {t: i for i, t in enumerate(TYPE_ORDER)}
    packs = [
        p.metadata()
        for p in sorted(
            course.question_packs.values(),
            key=lambda p: (
                type_rank.get(p.primary_type or p.type_folder, len(TYPE_ORDER)),
                p.rel_path,
            ),
        )
    ]

    return {
        "course": {
            **course.metadata,
            "question_count": len(course.questions),
            "material_count": len(course.materials),
            "mistake_count": mistake_count,
            "attempted_count": sum(1 for qh in course.questions if qh in stat_map),
            "accuracy_rate": round((total_correct / total_attempts) * 100, 1) if total_attempts > 0 else None,
        },
        "total_questions": len(course.questions),
        "type_counts": type_counts,
        "type_labels": TYPE_LABELS,
        "packs": packs,
        "modules": [{"name": name, "count": cnt} for name, cnt in module_counts.items()],
        "knowledge_points": kp_list,
        "material_count": len(course.materials),
        "mistake_count": mistake_count,
        "bookmark_count": bookmark_count,
        "recent_sessions": recent_sessions,
    }


def get_course_mistakes(course_id: str) -> list[dict]:
    course = registry.get(course_id)
    with db.connection() as conn:
        rows = conn.execute(
            """
            SELECT * FROM question_stats
            WHERE course_id = ? AND in_mistake_book = 1
            ORDER BY wrong_count DESC, last_practiced_at DESC
            """,
            (course_id,),
        ).fetchall()

    mistakes = []
    for r in rows:
        q = course.questions.get(r["q_hash"])
        if not q:
            continue
        mistakes.append(
            {
                "q_hash": q["q_hash"],
                "type": q["type"],
                "type_label": TYPE_LABELS.get(q["type"], q["type"]),
                "module": q["module"],
                "difficulty": q["difficulty"],
                "stem": q["stem"],
                "options": q.get("options") if q["type"] in ("single_choice", "multiple_choice") else None,
                "correct_answer": q["correct_answer"],
                "explanation": q.get("explanation", ""),
                "knowledge_points": course.knowledge_points(q.get("knowledge_points") or []),
                "source": q.get("source") or "",
                "attempts": r["attempts"],
                "correct_count": r["correct_count"],
                "wrong_count": r["wrong_count"],
                "is_bookmarked": bool(r["is_bookmarked"]),
                "in_mistake_book": bool(r["in_mistake_book"]),
                "last_practiced_at": r["last_practiced_at"],
            }
        )
    return mistakes


def update_question_flags(
    course_id: str,
    q_hash: str,
    is_bookmarked: bool | None = None,
    in_mistake_book: bool | None = None,
) -> dict:
    course = registry.get(course_id)
    if q_hash not in course.questions:
        raise HTTPException(404, "题目不存在")

    now = db.utc_now()
    with db.connection(write=True) as conn:
        cur = conn.execute(
            "SELECT * FROM question_stats WHERE course_id = ? AND q_hash = ?",
            (course_id, q_hash),
        ).fetchone()
        if cur:
            new_bm = int(is_bookmarked) if is_bookmarked is not None else cur["is_bookmarked"]
            new_mb = int(in_mistake_book) if in_mistake_book is not None else cur["in_mistake_book"]
            conn.execute(
                """
                UPDATE question_stats
                SET is_bookmarked = ?, in_mistake_book = ?
                WHERE course_id = ? AND q_hash = ?
                """,
                (new_bm, new_mb, course_id, q_hash),
            )
        else:
            new_bm = int(is_bookmarked) if is_bookmarked is not None else 0
            new_mb = int(in_mistake_book) if in_mistake_book is not None else 0
            conn.execute(
                """
                INSERT INTO question_stats (
                    course_id, q_hash, attempts, correct_count, wrong_count,
                    last_result, is_bookmarked, in_mistake_book, last_practiced_at
                ) VALUES (?, ?, 0, 0, 0, NULL, ?, ?, ?)
                """,
                (course_id, q_hash, new_bm, new_mb, now),
            )

    return {
        "status": "ok",
        "q_hash": q_hash,
        "is_bookmarked": bool(new_bm),
        "in_mistake_book": bool(new_mb),
    }


def get_course_history(course_id: str, limit: int = 30) -> list[dict]:
    registry.get(course_id)
    with db.connection() as conn:
        rows = conn.execute(
            """
            SELECT session_id, course_id, mode, status, total_questions,
                   earned_score, max_score, started_at, completed_at, duration_sec
            FROM quiz_sessions
            WHERE course_id = ?
            ORDER BY started_at DESC
            LIMIT ?
            """,
            (course_id, limit),
        ).fetchall()
    sessions = []
    for r in rows:
        ms = r["max_score"] or 0.0
        pct = round((r["earned_score"] / ms) * 100, 1) if ms > 0 else 0.0
        sessions.append({**dict(r), "score": r["earned_score"], "percentage": pct})
    return sessions


def _local_date(ts: str | None) -> date | None:
    dt = _parse_iso(ts)
    if dt is None:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone().date()


def get_daily_goal() -> int:
    with db.connection() as conn:
        row = conn.execute(
            "SELECT value FROM user_settings WHERE key = 'daily_goal'"
        ).fetchone()
    if row:
        try:
            return max(5, min(200, int(row["value"])))
        except ValueError:
            pass
    return 20


def set_daily_goal(goal: int) -> int:
    clamped = max(5, min(200, int(goal)))
    now = db.utc_now()
    with db.connection(write=True) as conn:
        conn.execute(
            """
            INSERT INTO user_settings (key, value, updated_at)
            VALUES ('daily_goal', ?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
            """,
            (str(clamped), now),
        )
    return clamped


def _heat_level(sessions: int, questions: int) -> int:
    """Color depth driven by completed practice sessions count (0 / 1 / 2 / 3 / 4+)."""
    if sessions <= 0 and questions <= 0:
        return 0
    if sessions <= 1:
        return 1
    if sessions == 2:
        return 2
    if sessions == 3:
        return 3
    return 4


def _accuracy_level(accuracy: float, questions: int) -> int:
    """Blue heatmap depth driven by daily average accuracy (<50% / 50-69% / 70-84% / 85%+)."""
    if questions <= 0:
        return 0
    if accuracy < 50.0:
        return 1
    if accuracy < 70.0:
        return 2
    if accuracy < 85.0:
        return 3
    return 4


def _get_setting_int(key: str, default: int = 0) -> int:
    with db.connection() as conn:
        row = conn.execute("SELECT value FROM user_settings WHERE key = ?", (key,)).fetchone()
    if row:
        try:
            return int(row["value"])
        except ValueError:
            pass
    return default


def _set_setting(key: str, value: str) -> None:
    now = db.utc_now()
    with db.connection(write=True) as conn:
        conn.execute(
            """
            INSERT INTO user_settings (key, value, updated_at)
            VALUES (?, ?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
            """,
            (key, value, now),
        )


def _period_keys(now_local: datetime) -> tuple[str, str, int, int]:
    today = now_local.date()
    daily_key = today.isoformat()
    iso = today.isocalendar()
    weekly_key = f"{iso.year}-W{iso.week:02d}"

    next_midnight = datetime(today.year, today.month, today.day, tzinfo=now_local.tzinfo) + timedelta(days=1)
    secs_daily = max(60, int((next_midnight - now_local).total_seconds()))

    days_to_monday = 7 - today.weekday()
    next_monday = datetime(today.year, today.month, today.day, tzinfo=now_local.tzinfo) + timedelta(days=days_to_monday)
    secs_weekly = max(60, int((next_monday - now_local).total_seconds()))
    return daily_key, weekly_key, secs_daily, secs_weekly


def refresh_quest_rotation(scope: str) -> dict:
    if scope not in ("daily", "weekly"):
        raise HTTPException(400, "scope 仅支持 daily 或 weekly")
    now_local = datetime.now().astimezone()
    daily_key, weekly_key, _, _ = _period_keys(now_local)
    setting_key = f"quest_rot_{scope}_{daily_key if scope == 'daily' else weekly_key}"
    cur = _get_setting_int(setting_key, 0)
    _set_setting(setting_key, str(cur + 1))
    ov = get_activity_overview()
    return {
        "status": "ok",
        "scope": scope,
        "rotation": cur + 1,
        "achievement_groups": ov["achievement_groups"],
    }


def _select_rotated(pool: list[dict], seed_str: str, rotation: int, count: int = 4) -> list[dict]:
    if len(pool) <= count:
        return pool
    # Deterministic per-period shuffle shifted by rotation so every manual refresh yields a fresh combo
    import hashlib
    order = sorted(
        range(len(pool)),
        key=lambda i: hashlib.sha256(f"{seed_str}|{pool[i]['id']}".encode("utf-8")).hexdigest(),
    )
    shift = (rotation * 2) % len(pool)
    rotated = order[shift:] + order[:shift]
    # Keep unlocked items surfaced cleanly while rotating the active slate
    chosen_indices = rotated[:count]
    return [pool[i] for i in chosen_indices]


def _compute_level_info(total_xp: int) -> dict:
    tiers = [
        (0, "初学启程"),
        (100, "稳步进阶"),
        (250, "自律笃行"),
        (450, "题海精进"),
        (700, "融会贯通"),
        (1000, "学科大师"),
    ]
    level = 1
    title = tiers[0][1]
    cur_floor = 0
    next_cap = tiers[1][0]
    for idx, (xp_req, t_name) in enumerate(tiers):
        if total_xp >= xp_req:
            level = idx + 1
            title = t_name
            cur_floor = xp_req
            next_cap = tiers[idx + 1][0] if idx + 1 < len(tiers) else xp_req + 500
    span = max(1, next_cap - cur_floor)
    cur_in_level = max(0, total_xp - cur_floor)
    return {
        "total_xp": total_xp,
        "level": level,
        "title": title,
        "current_level_xp": cur_in_level,
        "next_level_xp": span,
        "progress_pct": min(100, round((cur_in_level / span) * 100)),
    }


def get_activity_overview(year: int | None = None) -> dict:
    daily_goal = get_daily_goal()
    now_local = datetime.now().astimezone()
    today = now_local.date()
    week_start = today - timedelta(days=today.weekday())  # Monday of current ISO week
    daily_key, weekly_key, secs_daily, secs_weekly = _period_keys(now_local)

    with db.connection() as conn:
        sess_rows = conn.execute(
            """
            SELECT session_id, course_id, mode, status, total_questions,
                   earned_score, max_score, started_at, completed_at, duration_sec
            FROM quiz_sessions
            ORDER BY started_at ASC
            """
        ).fetchall()
        ans_rows = conn.execute(
            """
            SELECT a.session_id, s.course_id, a.q_hash, a.q_type, a.is_correct, a.earned_score, a.answered_at
            FROM session_answers a
            JOIN quiz_sessions s ON s.session_id = a.session_id
            """
        ).fetchall()
        stat_rows = conn.execute("SELECT * FROM question_stats").fetchall()
        read_rows = conn.execute("SELECT course_id, doc_hash, scroll_ratio, updated_at FROM reading_progress").fetchall()

    courses_list = registry.all()
    course_name_map = {c.id: c.metadata["name"] for c in courses_list}
    course_q_map = {c.id: c.questions for c in courses_list}

    # Aggregate daily activity by LOCAL calendar date
    daily: dict[date, dict] = defaultdict(
        lambda: {
            "sessions": 0,
            "questions": 0,
            "earned": 0.0,
            "courses": Counter(),
        }
    )

    completed_sessions = 0
    perfect_sessions = 0
    today_high_acc_sessions = 0
    today_perfect_sessions = 0
    week_sessions = 0
    total_duration_sec = 0
    course_completed_sessions: Counter[str] = Counter()
    course_last_date: dict[str, date] = {}
    years_seen: set[int] = {today.year}

    for s in sess_rows:
        if s["status"] != "completed":
            continue
        completed_sessions += 1
        course_completed_sessions[s["course_id"]] += 1
        total_duration_sec += int(s["duration_sec"] or 0)
        ms = float(s["max_score"] or 0.0)
        es = float(s["earned_score"] or 0.0)
        is_perf = s["total_questions"] >= 5 and ms > 0 and es >= ms
        is_high = s["total_questions"] >= 5 and ms > 0 and (es / ms) >= 0.8
        if is_perf:
            perfect_sessions += 1

        d = _local_date(s["completed_at"] or s["started_at"])
        if d:
            years_seen.add(d.year)
            daily[d]["sessions"] += 1
            if d == today:
                if is_perf:
                    today_perfect_sessions += 1
                if is_high:
                    today_high_acc_sessions += 1
            if week_start <= d <= today:
                week_sessions += 1
            prev = course_last_date.get(s["course_id"])
            if prev is None or d > prev:
                course_last_date[s["course_id"]] = d

    total_answered = 0
    total_earned = 0.0
    today_correct_count = 0
    today_subjective_count = 0
    week_questions = 0
    week_earned = 0.0
    week_modules: set[str] = set()
    all_modules_touched: set[str] = set()

    for a in ans_rows:
        total_answered += 1
        earned_val = float(a["earned_score"] or 0.0)
        total_earned += earned_val
        q_meta = course_q_map.get(a["course_id"], {}).get(a["q_hash"])
        mod_name = f"{a['course_id']}:{q_meta['module']}" if q_meta else ""
        if mod_name:
            all_modules_touched.add(mod_name)

        d = _local_date(a["answered_at"])
        if d:
            years_seen.add(d.year)
            daily[d]["questions"] += 1
            daily[d]["earned"] += earned_val
            daily[d]["courses"][a["course_id"]] += 1
            if d == today:
                if float(a["is_correct"] or 0.0) >= 1.0:
                    today_correct_count += 1
                if a["q_type"] in ("short_answer", "calculation", "coding"):
                    today_subjective_count += 1
            if week_start <= d <= today:
                week_questions += 1
                week_earned += earned_val
                if mod_name:
                    week_modules.add(mod_name)
            prev = course_last_date.get(a["course_id"])
            if prev is None or d > prev:
                course_last_date[a["course_id"]] = d

    today_materials_read = sum(
        1 for r in read_rows if _local_date(r["updated_at"]) == today and float(r["scroll_ratio"] or 0.0) > 0.01
    )
    week_active_days = sum(
        1
        for d, info in daily.items()
        if week_start <= d <= today and (info["questions"] > 0 or info["sessions"] > 0)
    )
    week_accuracy = round((week_earned / week_questions) * 100, 1) if week_questions > 0 else 0.0

    # Active dates & streaks
    active_dates = sorted(
        d for d, info in daily.items() if info["questions"] > 0 or info["sessions"] > 0
    )
    active_set = set(active_dates)

    # Current streak: counts consecutive days ending today (or yesterday if today not started yet)
    current_streak = 0
    cursor = today if today in active_set else (today - timedelta(days=1))
    while cursor in active_set:
        current_streak += 1
        cursor -= timedelta(days=1)

    longest_streak = 0
    run = 0
    prev_d: date | None = None
    for d in active_dates:
        if prev_d is not None and d == prev_d + timedelta(days=1):
            run += 1
        else:
            run = 1
        if run > longest_streak:
            longest_streak = run
        prev_d = d

    max_daily_questions = max((info["questions"] for info in daily.values()), default=0)
    today_info = daily.get(today, {"sessions": 0, "questions": 0, "earned": 0.0, "courses": Counter()})
    today_questions = int(today_info["questions"])
    today_sessions = int(today_info["sessions"])
    today_accuracy = (
        round((today_info["earned"] / today_questions) * 100, 1) if today_questions > 0 else 0.0
    )
    today_goal_pct = min(100, round((today_questions / daily_goal) * 100)) if daily_goal > 0 else 0

    # Build GitHub-style heatmap date range (Sunday-aligned start so grid columns align cleanly)
    if year is not None:
        range_start = date(year, 1, 1)
        range_end = date(year, 12, 31)
    else:
        # Rolling 52 weeks + current partial week ending today
        days_since_sunday = (today.weekday() + 1) % 7
        range_start = today - timedelta(days=52 * 7 + days_since_sunday)
        range_end = today

    heatmap = []
    period_questions = 0
    period_sessions = 0
    cur = range_start
    while cur <= range_end:
        info = daily.get(cur)
        q_cnt = int(info["questions"]) if info else 0
        s_cnt = int(info["sessions"]) if info else 0
        earned_day = float(info["earned"]) if info else 0.0
        period_questions += q_cnt
        period_sessions += s_cnt
        acc = round((earned_day / q_cnt) * 100, 1) if q_cnt > 0 else 0.0
        day_courses = (
            [
                {"id": cid, "name": course_name_map.get(cid, cid), "questions": cnt}
                for cid, cnt in info["courses"].most_common()
            ]
            if info
            else []
        )
        heatmap.append(
            {
                "date": cur.isoformat(),
                "weekday": (cur.weekday() + 1) % 7,  # 0=Sun .. 6=Sat (GitHub convention)
                "sessions": s_cnt,
                "questions": q_cnt,
                "accuracy": acc,
                "level": _heat_level(s_cnt, q_cnt),
                "accuracy_level": _accuracy_level(acc, q_cnt),
                "courses": day_courses,
            }
        )
        cur += timedelta(days=1)

    # Recent 14 days trend
    recent_14_days = []
    for offset in range(13, -1, -1):
        d = today - timedelta(days=offset)
        info = daily.get(d)
        q_cnt = int(info["questions"]) if info else 0
        s_cnt = int(info["sessions"]) if info else 0
        earned_day = float(info["earned"]) if info else 0.0
        recent_14_days.append(
            {
                "date": d.isoformat(),
                "label": f"{d.month:02d}/{d.day:02d}",
                "questions": q_cnt,
                "sessions": s_cnt,
                "accuracy": round((earned_day / q_cnt) * 100, 1) if q_cnt > 0 else None,
            }
        )

    # Multi-course overview + per-module breakdown
    stats_by_course: dict[str, dict[str, dict]] = defaultdict(dict)
    for st in stat_rows:
        stats_by_course[st["course_id"]][st["q_hash"]] = dict(st)

    courses_overview = []
    courses_practiced = 0
    for c in courses_list:
        cmap = stats_by_course.get(c.id, {})
        total_q = len(c.questions)
        attempted_unique = sum(1 for qh in c.questions if qh in cmap and cmap[qh]["attempts"] > 0)
        tot_att = sum(int(cmap[qh]["attempts"]) for qh in c.questions if qh in cmap)
        tot_cor = sum(int(cmap[qh]["correct_count"]) for qh in c.questions if qh in cmap)
        mistakes_c = sum(1 for qh in c.questions if qh in cmap and cmap[qh]["in_mistake_book"] == 1)
        if tot_att > 0 or course_completed_sessions[c.id] > 0:
            courses_practiced += 1

        mod_tot: Counter[str] = Counter()
        mod_att_u: Counter[str] = Counter()
        mod_att_sum: Counter[str] = Counter()
        mod_cor_sum: Counter[str] = Counter()
        for qh, q in c.questions.items():
            m = q["module"]
            mod_tot[m] += 1
            st = cmap.get(qh)
            if st and st["attempts"] > 0:
                mod_att_u[m] += 1
                mod_att_sum[m] += int(st["attempts"])
                mod_cor_sum[m] += int(st["correct_count"])

        modules_breakdown = [
            {
                "name": m,
                "total": mod_tot[m],
                "attempted": mod_att_u[m],
                "coverage_pct": round((mod_att_u[m] / mod_tot[m]) * 100, 1) if mod_tot[m] > 0 else 0.0,
                "accuracy_pct": round((mod_cor_sum[m] / mod_att_sum[m]) * 100, 1)
                if mod_att_sum[m] > 0
                else None,
            }
            for m in mod_tot
        ]

        last_d = course_last_date.get(c.id)
        courses_overview.append(
            {
                "id": c.id,
                "name": c.metadata["name"],
                "short_name": c.metadata.get("short_name", c.id),
                "accent_color": c.metadata.get("accent_color", "#2563EB"),
                "total_questions": total_q,
                "attempted_unique": attempted_unique,
                "coverage_pct": round((attempted_unique / total_q) * 100, 1) if total_q > 0 else 0.0,
                "total_attempts": tot_att,
                "correct_attempts": tot_cor,
                "accuracy_pct": round((tot_cor / tot_att) * 100, 1) if tot_att > 0 else None,
                "completed_sessions": int(course_completed_sessions[c.id]),
                "mistake_count": mistakes_c,
                "last_active_date": last_d.isoformat() if last_d else None,
                "modules": modules_breakdown,
            }
        )

    overall_accuracy = round((total_earned / total_answered) * 100, 1) if total_answered > 0 else 0.0
    max_course_coverage = max((c["coverage_pct"] for c in courses_overview), default=0.0)

    # Three-tier Achievements: Daily (refreshable), Weekly (refreshable), Milestone (permanent)
    def make_badge(
        bid: str,
        title: str,
        desc: str,
        icon: str,
        prog: int,
        target: int,
        unlocked: bool,
        xp: int,
        category: str,
        unit: str = "",
    ) -> dict:
        return {
            "id": bid,
            "category": category,
            "title": title,
            "desc": desc,
            "icon": icon,
            "xp": xp,
            "unit": unit,
            "unlocked": unlocked,
            "progress": min(prog, target),
            "target": target,
            "progress_pct": min(100, round((prog / target) * 100)) if target > 0 else 0,
        }

    daily_pool = [
        make_badge("daily_warmup", "热身开刷", "今日完成至少 1 场完整练习", "spark", today_sessions, 1, today_sessions >= 1, 20, "daily", "场"),
        make_badge("daily_goal", "今日达标", f"今日刷满每日目标 {daily_goal} 题", "target", today_questions, daily_goal, today_questions >= daily_goal, 30, "daily", "题"),
        make_badge("daily_correct_10", "精准输出", "今日累计答对至少 10 道题", "bolt", today_correct_count, 10, today_correct_count >= 10, 25, "daily", "题"),
        make_badge("daily_multi_sessions", "碎片连刷", "今日利用碎片时间完成 3 场练习", "flame", today_sessions, 3, today_sessions >= 3, 30, "daily", "场"),
        make_badge("daily_high_acc", "稳健发挥", "今日完成 1 场 ≥5 题且正确率 ≥80% 的练习", "shield", today_high_acc_sessions, 1, today_high_acc_sessions >= 1, 35, "daily", "场"),
        make_badge("daily_perfect", "完美一局", "今日拿到 1 场 ≥5 题满分练习", "star", today_perfect_sessions, 1, today_perfect_sessions >= 1, 40, "daily", "场"),
        make_badge("daily_subjective", "深度攻坚", "今日完成至少 2 道简答/计算/编程题", "trophy", today_subjective_count, 2, today_subjective_count >= 2, 35, "daily", "题"),
        make_badge("daily_read", "温故知新", "今日阅读并推进至少 1 篇复习资料", "crown", today_materials_read, 1, today_materials_read >= 1, 20, "daily", "篇"),
    ]
    daily_rot = _get_setting_int(f"quest_rot_daily_{daily_key}", 0)
    daily_active = _select_rotated(daily_pool, f"daily|{daily_key}", daily_rot, count=4)

    weekly_pool = [
        make_badge("weekly_days_3", "三日打卡", "本周累计活跃打卡 3 天", "flame", week_active_days, 3, week_active_days >= 3, 60, "weekly", "天"),
        make_badge("weekly_questions_60", "周刷六十", "本周累计完成 60 道练习题", "bolt", week_questions, 60, week_questions >= 60, 70, "weekly", "题"),
        make_badge("weekly_sessions_8", "八场实战", "本周累计完成 8 场练习", "spark", week_sessions, 8, week_sessions >= 8, 60, "weekly", "场"),
        make_badge("weekly_modules_4", "全面开花", "本周涉猎至少 4 个不同章节模块", "target", len(week_modules), 4, len(week_modules) >= 4, 65, "weekly", "章"),
        make_badge("weekly_days_5", "五日全勤", "本周累计活跃打卡 5 天", "crown", week_active_days, 5, week_active_days >= 5, 90, "weekly", "天"),
        make_badge("weekly_questions_150", "百五冲刺", "本周累计完成 150 道练习题", "trophy", week_questions, 150, week_questions >= 150, 100, "weekly", "题"),
        make_badge(
            "weekly_accuracy_75",
            "稳步提分",
            "本周刷满 25 题且综合正确率 ≥75%",
            "shield",
            int(week_accuracy) if week_questions >= 25 else week_questions,
            75 if week_questions >= 25 else 25,
            week_questions >= 25 and week_accuracy >= 75.0,
            85,
            "weekly",
            "%" if week_questions >= 25 else "题",
        ),
    ]
    weekly_rot = _get_setting_int(f"quest_rot_weekly_{weekly_key}", 0)
    weekly_active = _select_rotated(weekly_pool, f"weekly|{weekly_key}", weekly_rot, count=4)

    milestones = [
        make_badge("first_session", "初露锋芒", "完成第 1 次练习打卡", "spark", completed_sessions, 1, completed_sessions >= 1, 50, "milestone", "场"),
        make_badge("daily_goal_ever", "目标达成", f"单日刷满 {daily_goal} 题达成每日目标", "target", max_daily_questions, daily_goal, max_daily_questions >= daily_goal, 60, "milestone", "题"),
        make_badge("questions_50", "半百试炼", "累计完成 50 道练习题", "bolt", total_answered, 50, total_answered >= 50, 80, "milestone", "题"),
        make_badge("questions_200", "两百题斩", "累计完成 200 道练习题", "trophy", total_answered, 200, total_answered >= 200, 150, "milestone", "题"),
        make_badge("questions_500", "五百题王", "累计完成 500 道练习题", "crown", total_answered, 500, total_answered >= 500, 250, "milestone", "题"),
        make_badge("streak_3", "三日连击", "历史连续 3 天完成刷题打卡", "flame", longest_streak, 3, longest_streak >= 3, 80, "milestone", "天"),
        make_badge("streak_7", "自律一周", "历史连续 7 天保持刷题节奏", "flame", longest_streak, 7, longest_streak >= 7, 150, "milestone", "天"),
        make_badge("streak_21", "习惯养成", "历史连续 21 天坚持打卡", "crown", longest_streak, 21, longest_streak >= 21, 300, "milestone", "天"),
        make_badge("perfect_run", "满分通关", "单次 ≥5 题练习取得 100% 满分", "star", perfect_sessions, 1, perfect_sessions >= 1, 100, "milestone", "次"),
        make_badge("perfect_5", "五连满分", "累计取得 5 次 ≥5 题满分练习", "star", perfect_sessions, 5, perfect_sessions >= 5, 200, "milestone", "次"),
        make_badge(
            "high_accuracy",
            "稳扎稳打",
            "累计刷满 30 题且综合正确率 ≥80%",
            "shield",
            int(overall_accuracy) if total_answered >= 30 else total_answered,
            80 if total_answered >= 30 else 30,
            total_answered >= 30 and overall_accuracy >= 80.0,
            120,
            "milestone",
            "%" if total_answered >= 30 else "题",
        ),
        make_badge("course_half", "半程精通", "任一课程题库刷题覆盖率达到 50%", "trophy", int(max_course_coverage), 50, max_course_coverage >= 50.0, 150, "milestone", "%"),
    ]

    total_xp = (
        sum(a["xp"] for a in milestones if a["unlocked"])
        + sum(a["xp"] for a in daily_active if a["unlocked"])
        + sum(a["xp"] for a in weekly_active if a["unlocked"])
    )
    xp_info = _compute_level_info(total_xp)

    achievement_groups = {
        "daily": {
            "period_key": daily_key,
            "label": "日常挑战",
            "reset_hint": "每日 00:00 自动刷新",
            "seconds_until_reset": secs_daily,
            "rotation": daily_rot,
            "completed_count": sum(1 for a in daily_active if a["unlocked"]),
            "total_count": len(daily_active),
            "items": daily_active,
        },
        "weekly": {
            "period_key": weekly_key,
            "label": "每周挑战",
            "reset_hint": "每周一 00:00 自动刷新",
            "seconds_until_reset": secs_weekly,
            "rotation": weekly_rot,
            "completed_count": sum(1 for a in weekly_active if a["unlocked"]),
            "total_count": len(weekly_active),
            "items": weekly_active,
        },
        "milestone": {
            "period_key": "lifetime",
            "label": "阶段里程碑",
            "reset_hint": "永久累计成就",
            "seconds_until_reset": None,
            "rotation": 0,
            "completed_count": sum(1 for a in milestones if a["unlocked"]),
            "total_count": len(milestones),
            "items": milestones,
        },
        "xp": xp_info,
    }

    return {
        "selected_year": year,
        "available_years": sorted(years_seen, reverse=True),
        "today_date": today.isoformat(),
        "daily_goal": daily_goal,
        "today_questions": today_questions,
        "today_sessions": today_sessions,
        "today_accuracy": today_accuracy,
        "today_goal_met": today_questions >= daily_goal,
        "today_goal_pct": today_goal_pct,
        "current_streak": current_streak,
        "longest_streak": longest_streak,
        "active_days": len(active_dates),
        "total_sessions": completed_sessions,
        "total_answered": total_answered,
        "overall_accuracy": overall_accuracy,
        "total_duration_sec": total_duration_sec,
        "period_questions": period_questions,
        "period_sessions": period_sessions,
        "courses_practiced": courses_practiced,
        "heatmap": heatmap,
        "recent_14_days": recent_14_days,
        "courses_overview": courses_overview,
        "achievements": milestones,
        "achievement_groups": achievement_groups,
    }
