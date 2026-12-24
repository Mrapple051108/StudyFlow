import json
import tempfile
from dataclasses import dataclass, field
from pathlib import Path
from threading import RLock

from fastapi import HTTPException

from app import config
from app.services.hash_utils import compute_doc_hash, compute_kp_hash, compute_question_hash, normalize_text
from app.services.knowledge_index import Section, build_terms, markdown_headings, split_sections, term_lookup


@dataclass(frozen=True)
class Material:
    rel_path: str
    filename: str
    title: str
    doc_hash: str
    full_hash: str
    char_count: int
    read_minutes: int
    markdown: str
    headings: list[dict]

    def metadata(self) -> dict:
        return {
            "doc_hash": self.doc_hash, "full_hash": self.full_hash,
            "filename": self.filename, "path": self.rel_path, "title": self.title,
            "char_count": self.char_count, "read_minutes": self.read_minutes,
            "section_count": len(self.headings),
            "toc": [dict(id=h["id"], level=h["level"], text=h["text"]) for h in self.headings],
        }


@dataclass
class Course:
    id: str
    metadata: dict
    materials: dict[str, Material]
    questions: dict[str, dict]
    knowledge_map: dict
    sections: list[Section] = field(default_factory=list)
    terms: list[dict] = field(default_factory=list)
    terms_by_name: dict[str, dict] = field(default_factory=dict)

    def knowledge_points(self, names: list[str]) -> list[dict]:
        points = {}
        for name in names:
            term = self.terms_by_name.get(name.casefold())
            kp_hash = term["kp_hash"] if term else compute_kp_hash(self.id, name)
            points[kp_hash] = {"name": term["name"] if term else name, "kp_hash": kp_hash}
        return list(points.values())


def _read_json(path: Path):
    try:
        return json.loads(path.read_text(encoding="utf-8-sig"))
    except (UnicodeError, ValueError) as exc:
        raise ValueError(f"{path.name} 包含无效的 JSON 或 UTF-8 内容") from exc


def _strings(value) -> list[str]:
    if isinstance(value, str):
        value = [value]
    if not isinstance(value, list):
        return []
    return list(dict.fromkeys(normalize_text(item) for item in value
                              if isinstance(item, str) and item.strip()))


def _load_materials(folder: Path) -> dict[str, Material]:
    materials = {}
    for path in sorted((folder / "materials").rglob("*.md"), key=lambda p: p.relative_to(folder).as_posix()):
        rel_path = path.relative_to(folder).as_posix()
        raw = path.read_bytes()
        markdown = raw.decode("utf-8-sig").replace("\r\n", "\n").replace("\r", "\n")
        doc_hash, full_hash = compute_doc_hash(rel_path, raw)
        headings = markdown_headings(markdown)
        title = next((h["text"] for h in headings if h["level"] == 1), path.stem)
        materials[doc_hash] = Material(
            rel_path, path.name, title, doc_hash, full_hash, len(markdown),
            max(1, round(len(markdown) / 450)), markdown, headings,
        )
    return materials


def option_key(index: int) -> str:
    key = ""
    index += 1
    while index:
        index, letter = divmod(index - 1, 26)
        key = chr(ord("A") + letter) + key
    return key


def _options(value) -> list[dict]:
    if isinstance(value, dict):
        value = [{"key": key, "text": text} for key, text in value.items()]
    if not isinstance(value, list):
        return []
    options = []
    for index, option in enumerate(value):
        key = option_key(index)
        if isinstance(option, dict):
            key = str(option.get("key") or key).strip().upper()
            option = option.get("text", "")
        options.append({"key": key, "text": str(option).strip()})
    return options


def multiple_keys(value, option_keys) -> list[str]:
    if isinstance(value, str):
        value = value.strip().upper()
        if value in option_keys:
            return [value]
        for separator in (",", "，", "、", ";", "；"):
            value = value.replace(separator, " ")
        words = value.split()
        if len(words) == 1 and all(key in option_keys for key in words[0]):
            return list(words[0])
        return words
    if isinstance(value, list):
        return [str(key).strip().upper() for key in value]
    return []


def _load_questions(folder: Path, course_id: str) -> dict[str, dict]:
    questions = {}
    for path in sorted((folder / "questions").rglob("*.json"), key=lambda p: p.relative_to(folder).as_posix()):
        payload = _read_json(path)
        rows = payload.get("questions") if isinstance(payload, dict) else payload
        if not isinstance(rows, list):
            raise ValueError(f"{path.name} 缺少题目数组")
        module = payload.get("module") if isinstance(payload, dict) else None
        for row in rows:
            if not isinstance(row, dict):
                raise ValueError(f"{path.name} 包含无效题目")
            stem = str(row.get("stem") or "").strip()
            q_type = str(row.get("type") or "").strip().lower()
            if not stem or not q_type:
                raise ValueError(f"{path.name} 中的题目缺少题干或题型")
            options = _options(row.get("options"))
            answer = row.get("answer", row.get("correct_answer"))
            if q_type == "single_choice":
                answer = str(answer or "").strip().upper()
            elif q_type == "multiple_choice":
                answer = multiple_keys(answer, {option["key"] for option in options})
            q_hash, full_hash = compute_question_hash(course_id, q_type, stem, options)
            questions.setdefault(q_hash, {
                "q_hash": q_hash, "full_hash": full_hash, "stem": stem, "type": q_type,
                "module": normalize_text(str(row.get("module") or module or path.stem)),
                "difficulty": row.get("difficulty") or "medium",
                "options": options, "correct_answer": answer,
                "explanation": str(row.get("explanation") or ""),
                "key_points": row.get("key_points") or [],
                "knowledge_points": _strings(row.get("knowledge_points")),
                "source": row.get("source") or "",
            })
    return questions


def _load_course(folder: Path) -> Course:
    metadata_path = folder / "course.json"
    metadata = _read_json(metadata_path) if metadata_path.is_file() else {}
    if not isinstance(metadata, dict):
        raise ValueError(f"{folder.name}/course.json 必须是 JSON 对象")
    course_id = str(metadata.get("id") or folder.name).strip()
    metadata = {
        "short_name": course_id, "description": "", "accent_color": "#2563EB", "tags": [],
        **metadata,
        "id": course_id, "name": metadata.get("name") or folder.name.replace("_", " "),
    }

    knowledge_path = folder / "knowledge_map.json"
    knowledge_map = {}
    if knowledge_path.is_file():
        payload = _read_json(knowledge_path)
        if not isinstance(payload, dict):
            raise ValueError(f"{folder.name}/knowledge_map.json 必须是 JSON 对象")
        for name, details in payload.items():
            if isinstance(details, dict):
                knowledge_map[normalize_text(name)] = {
                    "aliases": _strings(details.get("aliases")),
                    "regex": str(details.get("regex") or ""),
                    "preferred_docs": _strings(details.get("preferred_docs")),
                }

    course = Course(course_id, metadata, _load_materials(folder),
                    _load_questions(folder, course_id), knowledge_map)
    course.sections = [section for doc in course.materials.values() for section in split_sections(doc)]
    course.terms = build_terms(course)
    course.terms_by_name = term_lookup(course.terms)
    return course


class CourseRegistry:
    def __init__(self):
        self._lock = RLock()
        self._courses: dict[str, Course] = {}

    def reload(self) -> list[Course]:
        with self._lock:
            courses = {}
            if config.COURSES_DIR.is_dir():
                for folder in sorted(config.COURSES_DIR.iterdir()):
                    if folder.is_dir() and not folder.name.startswith("."):
                        course = _load_course(folder)
                        if course.id in courses:
                            raise ValueError(f"课程 ID 重复：{course.id}")
                        courses[course.id] = course
            self._write_cache(courses)
            self._courses = courses
            return list(courses.values())

    def all(self) -> list[Course]:
        with self._lock:
            return list(self._courses.values())

    def get(self, course_id: str) -> Course:
        with self._lock:
            course = self._courses.get(course_id)
        if course is None:
            raise HTTPException(404, "课程不存在")
        return course

    @staticmethod
    def _write_cache(courses: dict[str, Course]) -> None:
        cache = config.INDEX_CACHE_PATH
        cache.parent.mkdir(parents=True, exist_ok=True)
        summary = {
            "courses": [{
                "id": course.id, "name": course.metadata["name"],
                "question_count": len(course.questions), "material_count": len(course.materials),
                "term_count": len(course.terms),
                "question_hashes": list(course.questions), "doc_hashes": list(course.materials),
            } for course in courses.values()],
        }
        with tempfile.NamedTemporaryFile(
            dir=cache.parent, encoding="utf-8", mode="w", delete=False
        ) as output:
            temp_path = Path(output.name)
            try:
                json.dump(summary, output, ensure_ascii=False, indent=2)
                output.close()
                temp_path.replace(cache)
            finally:
                output.close()
                temp_path.unlink(missing_ok=True)


registry = CourseRegistry()
