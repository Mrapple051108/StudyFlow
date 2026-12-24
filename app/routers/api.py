from typing import Any

from fastapi import APIRouter, HTTPException, Query, Request
from pydantic import BaseModel, Field

from app import config, db
from app.services import course_sync, knowledge_index, quiz_engine, stats_service
from app.services.course_loader import registry

router = APIRouter(prefix="/api")


class ReadingProgressIn(BaseModel):
    scroll_ratio: float = Field(ge=0.0, le=1.0)
    last_heading_id: str = ""


class CreateSessionIn(BaseModel):
    course_id: str
    mode: str = "random"
    total_count: int = 15
    type_quotas: dict[str, int] = Field(default_factory=dict)
    allowed_types: list[str] = Field(default_factory=list)
    modules: list[str] = Field(default_factory=list)
    pack_ids: list[str] = Field(default_factory=list)
    strategy: str = "all_random"
    shuffle_options: bool = True
    source_session_id: str | None = None


class SubmitAnswerIn(BaseModel):
    q_hash: str
    user_answer: Any = None
    self_grade: Any = None
    time_spent_sec: int = 0


class QuestionFlagsIn(BaseModel):
    q_hash: str
    is_bookmarked: bool | None = None
    in_mistake_book: bool | None = None


class DailyGoalIn(BaseModel):
    daily_goal: int = Field(ge=5, le=200)


class RefreshQuestIn(BaseModel):
    scope: str = Field(pattern="^(daily|weekly)$")


class SyncConfigIn(BaseModel):
    repo: str | None = None
    branch: str | None = None
    mirror_prefix: str | None = None
    proxy_url: str | None = None
    use_system_proxy: bool | None = None
    token: str | None = None
    clear_token: bool = False


class SyncSelectionItem(BaseModel):
    course_id: str
    files: list[str] = Field(default_factory=list)


class SyncApplyIn(BaseModel):
    selections: list[SyncSelectionItem] = Field(default_factory=list)
    create_backup: bool = True


@router.get("/system/info")
def system_info(request: Request):
    lan_ip = config.detect_lan_ip()
    port = request.url.port or config.DEFAULT_PORT
    lan_url = f"http://{lan_ip}:{port}"
    local_url = f"http://127.0.0.1:{port}"
    courses = registry.all()
    return {
        "app_name": "StudyFlow",
        "host": config.DEFAULT_HOST,
        "port": port,
        "lan_ip": lan_ip,
        "local_url": local_url,
        "lan_url": lan_url,
        "qr_svg": config.generate_qr_svg(lan_url),
        "course_count": len(courses),
        "total_questions": sum(len(c.questions) for c in courses),
    }


@router.post("/system/reload")
def reload_system():
    try:
        courses = registry.reload()
    except ValueError as exc:
        raise HTTPException(400, str(exc)) from exc
    return {
        "status": "ok",
        "courses_loaded": len(courses),
        "total_questions": sum(len(c.questions) for c in courses),
        "total_materials": sum(len(c.materials) for c in courses),
        "reloaded_at": db.utc_now(),
    }


@router.get("/courses")
def list_courses():
    return {"courses": stats_service.list_courses_with_stats()}


@router.get("/courses/{course_id}/summary")
def course_summary(course_id: str):
    return stats_service.get_course_summary(course_id)


@router.get("/courses/{course_id}/materials")
def list_materials(course_id: str):
    course = registry.get(course_id)
    with db.connection() as conn:
        rows = conn.execute(
            "SELECT * FROM reading_progress WHERE course_id = ?", (course_id,)
        ).fetchall()
    prog_map = {r["doc_hash"]: dict(r) for r in rows}

    items = []
    for mat in course.materials.values():
        prog = prog_map.get(mat.doc_hash, {})
        items.append(
            {
                "doc_hash": mat.doc_hash,
                "filename": mat.filename,
                "title": mat.title,
                "rel_path": mat.rel_path,
                "char_count": mat.char_count,
                "read_minutes": mat.read_minutes,
                "heading_count": len(mat.headings),
                "scroll_ratio": float(prog.get("scroll_ratio") or 0.0),
                "last_heading_id": prog.get("last_heading_id") or "",
                "updated_at": prog.get("updated_at") or "",
            }
        )
    return {"materials": items}


@router.get("/courses/{course_id}/materials/{doc_hash}")
def material_detail(course_id: str, doc_hash: str):
    course = registry.get(course_id)
    mat = course.materials.get(doc_hash)
    if not mat:
        raise HTTPException(404, "复习资料不存在")
    with db.connection() as conn:
        prog = conn.execute(
            "SELECT * FROM reading_progress WHERE course_id = ? AND doc_hash = ?",
            (course_id, doc_hash),
        ).fetchone()
    return {
        "doc_hash": mat.doc_hash,
        "filename": mat.filename,
        "title": mat.title,
        "rel_path": mat.rel_path,
        "content": mat.markdown,
        "toc": [{"id": h["id"], "level": h["level"], "text": h["text"]} for h in mat.headings],
        "scroll_ratio": float(prog["scroll_ratio"]) if prog else 0.0,
        "last_heading_id": prog["last_heading_id"] if prog else "",
    }


@router.put("/courses/{course_id}/materials/{doc_hash}/progress")
def save_reading_progress(course_id: str, doc_hash: str, body: ReadingProgressIn):
    course = registry.get(course_id)
    mat = course.materials.get(doc_hash)
    if not mat:
        raise HTTPException(404, "复习资料不存在")
    now = db.utc_now()
    with db.connection(write=True) as conn:
        conn.execute(
            """
            INSERT INTO reading_progress (course_id, doc_hash, doc_path, scroll_ratio, last_heading_id, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(course_id, doc_hash) DO UPDATE SET
                doc_path = excluded.doc_path,
                scroll_ratio = excluded.scroll_ratio,
                last_heading_id = excluded.last_heading_id,
                updated_at = excluded.updated_at
            """,
            (course_id, doc_hash, mat.rel_path, body.scroll_ratio, body.last_heading_id, now),
        )
    return {"status": "ok", "doc_hash": doc_hash, "scroll_ratio": body.scroll_ratio}


@router.get("/courses/{course_id}/knowledge/terms")
def knowledge_terms(course_id: str):
    course = registry.get(course_id)
    return {"terms": course.terms}


@router.get("/courses/{course_id}/knowledge/search")
def knowledge_search(
    course_id: str,
    q: str = Query(default=""),
    kp_hash: str | None = Query(default=None),
    limit: int = Query(default=8, ge=1, le=20),
):
    course = registry.get(course_id)
    res = knowledge_index.search_knowledge(course, q, kp_hash=kp_hash, limit=limit)
    term = res["term"]
    snippets = []
    for m in res["matches"]:
        is_heading = m["score"] >= 100
        snippets.append(
            {
                "doc_hash": m["doc_hash"],
                "doc_title": m["doc_title"],
                "filename": m["filename"],
                "heading_id": m["heading_id"],
                "breadcrumb": m["breadcrumb"],
                "match_type": "heading" if is_heading else "content",
                "score": m["score"],
                "markdown": m["markdown"],
            }
        )
    return {
        "course_id": course.id,
        "course_name": course.metadata["name"],
        "query": term["name"] if term else res["query"],
        "matched_regex": term["regex"] if term else res["query"],
        "aliases": term["aliases"] if term else [],
        "snippets": snippets,
        "related_question_count": res["related_question_count"],
    }


@router.post("/quiz/sessions")
def create_quiz_session(body: CreateSessionIn):
    return quiz_engine.create_session(
        course_id=body.course_id,
        mode=body.mode,
        total_count=body.total_count,
        type_quotas=body.type_quotas,
        allowed_types=body.allowed_types,
        modules=body.modules,
        pack_ids=body.pack_ids,
        strategy=body.strategy,
        shuffle_options=body.shuffle_options,
        source_session_id=body.source_session_id,
    )


@router.get("/quiz/sessions/{session_id}")
def get_quiz_session(session_id: str):
    return quiz_engine.get_session_view(session_id)


@router.post("/quiz/sessions/{session_id}/reveal/{q_hash}")
def reveal_question(session_id: str, q_hash: str):
    return quiz_engine.reveal_subjective(session_id, q_hash)


@router.post("/quiz/sessions/{session_id}/answer")
def submit_answer(session_id: str, body: SubmitAnswerIn):
    return quiz_engine.submit_answer(
        session_id=session_id,
        q_hash=body.q_hash,
        user_answer=body.user_answer,
        self_grade=body.self_grade,
        time_spent_sec=body.time_spent_sec,
    )


@router.post("/quiz/sessions/{session_id}/finish")
def finish_quiz_session(session_id: str):
    return stats_service.finish_session(session_id)


@router.get("/quiz/sessions/{session_id}/report")
def quiz_report(session_id: str):
    return stats_service.get_session_report(session_id)


@router.get("/courses/{course_id}/mistakes")
def course_mistakes(course_id: str):
    return {"mistakes": stats_service.get_course_mistakes(course_id)}


@router.post("/courses/{course_id}/question-flags")
def course_question_flags(course_id: str, body: QuestionFlagsIn):
    return stats_service.update_question_flags(
        course_id=course_id,
        q_hash=body.q_hash,
        is_bookmarked=body.is_bookmarked,
        in_mistake_book=body.in_mistake_book,
    )


@router.get("/courses/{course_id}/history")
def course_history(course_id: str, limit: int = Query(default=30, ge=1, le=100)):
    return {"sessions": stats_service.get_course_history(course_id, limit=limit)}


@router.get("/stats/overview")
def stats_overview(year: int | None = Query(default=None, ge=2020, le=2100)):
    return stats_service.get_activity_overview(year=year)


@router.put("/settings/daily-goal")
def update_daily_goal(body: DailyGoalIn):
    new_goal = stats_service.set_daily_goal(body.daily_goal)
    return {"status": "ok", "daily_goal": new_goal}


@router.post("/achievements/refresh")
def refresh_achievements(body: RefreshQuestIn):
    return stats_service.refresh_quest_rotation(body.scope)


@router.get("/sync/config")
def get_sync_config_api():
    return course_sync.get_sync_config(include_secret=False)


@router.put("/sync/config")
def update_sync_config_api(body: SyncConfigIn):
    return course_sync.save_sync_config(body.model_dump())


@router.get("/sync/local")
def get_sync_local_api():
    return course_sync.get_local_sync_overview()


@router.post("/sync/check")
def check_sync_api():
    return course_sync.check_remote_courses()


@router.post("/sync/apply")
def apply_sync_api(body: SyncApplyIn):
    return course_sync.apply_course_sync(
        selections=[item.model_dump() for item in body.selections],
        create_backup=body.create_backup,
    )
