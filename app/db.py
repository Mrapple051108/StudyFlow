import sqlite3
from contextlib import contextmanager
from datetime import datetime, timezone

from app import config

SCHEMA = """
CREATE TABLE IF NOT EXISTS quiz_sessions (
    session_id TEXT PRIMARY KEY,
    course_id TEXT NOT NULL,
    mode TEXT NOT NULL,
    config_json TEXT NOT NULL,
    question_hashes_json TEXT NOT NULL,
    option_orders_json TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'in_progress',
    total_questions INTEGER NOT NULL,
    earned_score REAL NOT NULL DEFAULT 0.0,
    max_score REAL NOT NULL DEFAULT 0.0,
    started_at TEXT NOT NULL,
    completed_at TEXT,
    duration_sec INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS session_answers (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    session_id TEXT NOT NULL REFERENCES quiz_sessions(session_id),
    q_hash TEXT NOT NULL,
    q_type TEXT NOT NULL,
    user_answer_json TEXT NOT NULL,
    is_correct REAL NOT NULL,
    earned_score REAL NOT NULL,
    max_score REAL NOT NULL,
    knowledge_points_json TEXT NOT NULL,
    locked INTEGER NOT NULL DEFAULT 1,
    answered_at TEXT NOT NULL,
    time_spent_sec INTEGER NOT NULL DEFAULT 0,
    UNIQUE(session_id, q_hash)
);
CREATE TABLE IF NOT EXISTS question_stats (
    course_id TEXT NOT NULL,
    q_hash TEXT NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    correct_count INTEGER NOT NULL DEFAULT 0,
    wrong_count INTEGER NOT NULL DEFAULT 0,
    last_result REAL,
    is_bookmarked INTEGER NOT NULL DEFAULT 0,
    in_mistake_book INTEGER NOT NULL DEFAULT 0,
    last_practiced_at TEXT,
    PRIMARY KEY(course_id, q_hash)
);
CREATE TABLE IF NOT EXISTS reading_progress (
    course_id TEXT NOT NULL,
    doc_hash TEXT NOT NULL,
    doc_path TEXT NOT NULL,
    scroll_ratio REAL NOT NULL DEFAULT 0.0,
    last_heading_id TEXT DEFAULT '',
    updated_at TEXT NOT NULL,
    PRIMARY KEY(course_id, doc_hash)
);
CREATE TABLE IF NOT EXISTS user_settings (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL,
    updated_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS quiz_sessions_course_history
    ON quiz_sessions(course_id, started_at DESC);
"""


@contextmanager
def connection(*, write: bool = False):
    db = sqlite3.connect(config.DB_PATH, timeout=10)
    db.row_factory = sqlite3.Row
    try:
        db.execute("PRAGMA foreign_keys = ON")
        db.execute("BEGIN IMMEDIATE" if write else "BEGIN")
        with db:
            yield db
    finally:
        db.close()


def init_db() -> None:
    config.DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    with connection() as db:
        # WAL mode persists in the database and must be set outside a transaction.
        db.commit()
        db.execute("PRAGMA journal_mode = WAL")
        db.executescript(SCHEMA)


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()
