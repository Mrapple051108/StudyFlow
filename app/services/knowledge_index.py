import re
from dataclasses import dataclass
from typing import TYPE_CHECKING

from app.services.hash_utils import compute_kp_hash, normalize_text

if TYPE_CHECKING:
    from app.services.course_loader import Course, Material

HEADING = re.compile(r"^ {0,3}(#{1,4})[ \t]+(.*)$")
FENCE = re.compile(r"^ {0,3}(`{3,}|~{3,})(.*)$")
PARAGRAPH_BREAK = re.compile(r"\n[ \t]*\n")
SNIPPET_LIMIT = 4500


@dataclass(frozen=True)
class Section:
    doc_hash: str
    doc_title: str
    filename: str
    heading_id: str
    level: int
    heading_text: str
    breadcrumb: tuple[str, ...]
    markdown: str
    start_line: int


def markdown_headings(markdown: str) -> list[dict]:
    headings = []
    fence = None
    for line_number, line in enumerate(markdown.splitlines(), 1):
        marker = FENCE.match(line)
        if fence:
            if (marker and marker[1][0] == fence[0]
                    and len(marker[1]) >= len(fence) and not marker[2].strip()):
                fence = None
            continue
        if marker:
            fence = marker[1]
            continue
        match = HEADING.match(line)
        if match:
            heading = re.sub(r"[ \t]+#+[ \t]*$", "", match[2]).strip()
            if heading:
                headings.append({
                    "id": f"sec-{len(headings)}", "level": len(match[1]),
                    "text": heading, "start_line": line_number,
                })
    return headings


def split_sections(doc: "Material") -> list[Section]:
    lines = doc.markdown.splitlines(keepends=True)
    headings = doc.headings
    if not headings or headings[0]["start_line"] > 1:
        headings = [{"id": "", "level": 0, "text": "", "start_line": 1}, *headings]

    sections = []
    parents = []
    for index, heading in enumerate(headings):
        level = heading["level"]
        while parents and parents[-1]["level"] >= level:
            parents.pop()
        if level:
            parents.append(heading)
        start = heading["start_line"] - 1
        end = headings[index + 1]["start_line"] - 1 if index + 1 < len(headings) else len(lines)
        markdown = "".join(lines[start:end])
        if markdown.strip():
            sections.append(Section(
                doc.doc_hash, doc.title, doc.filename, heading["id"], level,
                heading["text"], tuple(parent["text"] for parent in parents),
                markdown, start + 1,
            ))
    return sections


def _term_parts(name: str) -> list[str]:
    match = re.fullmatch(r"(.+?)\s*[(（]([^()（）]+)[)）]", name)
    return [part.strip() for part in match.groups()] if match else []


def build_terms(course: "Course") -> list[dict]:
    terms = {}
    names = set()

    def add(name: str, metadata: dict) -> None:
        name = normalize_text(name)
        if not name or name.casefold() in names:
            return
        aliases = list(dict.fromkeys([*metadata.get("aliases", []), *_term_parts(name)]))
        pattern = metadata.get("regex") or "|".join(
            re.escape(value) for value in dict.fromkeys([name, *aliases])
        )
        terms[name] = {
            "name": name, "kp_hash": compute_kp_hash(course.id, name),
            "aliases": aliases, "regex": pattern,
        }
        names.add(name.casefold())
        names.update(alias.casefold() for alias in aliases)

    for name, metadata in course.knowledge_map.items():
        add(name, metadata)
    for question in course.questions.values():
        for name in question["knowledge_points"]:
            add(name, {})
    for section in course.sections:
        heading = re.sub(r"^(?:第[\d一二三四五六七八九十]+[章节]|\d+(?:\.\d+)*[.、]?)\s+", "",
                         section.heading_text).strip()
        if len(heading) >= 2:
            add(heading, {})
    return list(terms.values())


def term_lookup(terms: list[dict]) -> dict[str, dict]:
    lookup = {term["name"].casefold(): term for term in terms}
    for term in terms:
        for alias in term["aliases"]:
            lookup.setdefault(alias.casefold(), term)
    return lookup


def _cap_markdown(markdown: str) -> str:
    markdown = markdown.rstrip()
    if len(markdown) <= SNIPPET_LIMIT:
        return markdown
    boundaries = list(PARAGRAPH_BREAK.finditer(markdown, 0, SNIPPET_LIMIT))
    if boundaries and boundaries[-1].start() > SNIPPET_LIMIT // 2:
        return markdown[:boundaries[-1].start()].rstrip() + "\n\n…"
    return markdown[:SNIPPET_LIMIT].rstrip() + "\n\n…"


def _body_snippet(markdown: str, regex: re.Pattern) -> str:
    paragraphs = PARAGRAPH_BREAK.split(markdown.strip("\n"))
    selected = set()
    for index, paragraph in enumerate(paragraphs):
        if regex.search(paragraph):
            selected.update(range(max(0, index - 1), min(len(paragraphs), index + 2)))
    if not selected:
        return _cap_markdown(markdown)
    chunks = []
    previous = -1
    for index in sorted(selected):
        if previous >= 0 and index > previous + 1:
            chunks.append("…")
        chunks.append(paragraphs[index])
        previous = index
    return _cap_markdown("\n\n".join(chunks))


def search_knowledge(course: "Course", query: str, kp_hash: str | None = None,
                     limit: int = 8) -> dict:
    query = normalize_text(query)
    term = next((term for term in course.terms if term["kp_hash"] == kp_hash), None)
    if term is None:
        term = course.terms_by_name.get(query.casefold())
    if term is None and not query:
        return {"query": query, "term": None, "matches": [], "related_question_count": 0}
    pattern = term["regex"] if term else re.escape(query)
    try:
        regex = re.compile(pattern, re.IGNORECASE)
    except re.error:
        regex = re.compile(re.escape(query or term["name"]), re.IGNORECASE)
    preferred = course.knowledge_map.get(term["name"], {}).get("preferred_docs", []) if term else []

    candidates = []
    sections = course.sections
    for index, section in enumerate(sections):
        end = index + 1
        if regex.search(section.heading_text):
            while (end < len(sections) and sections[end].doc_hash == section.doc_hash
                   and sections[end].level > section.level):
                end += 1
            score = 100
            if (section.filename in preferred
                    or course.materials[section.doc_hash].rel_path in preferred):
                score += 20
            if section.level <= 2 or regex.fullmatch(section.heading_text):
                score += 10
            markdown = _cap_markdown("".join(part.markdown for part in sections[index:end]))
        else:
            count = len(regex.findall(section.markdown))
            if not count:
                continue
            density = min(9, count * 500 / max(1, len(section.markdown)))
            score = 40 + min(30, count * 8) + density
            markdown = _body_snippet(section.markdown, regex)
        candidates.append((score, index, end, markdown))

    matches = []
    used = set()
    for score, index, end, markdown in sorted(candidates, key=lambda match: (-match[0], match[1])):
        if len(matches) >= limit:
            break
        covered = range(index, end)
        if not used.isdisjoint(covered):
            continue
        section = sections[index]
        used.update(covered)
        matches.append({
            "doc_hash": section.doc_hash, "doc_title": section.doc_title,
            "filename": section.filename, "heading_id": section.heading_id,
            "level": section.level, "heading_text": section.heading_text,
            "breadcrumb": list(section.breadcrumb), "start_line": section.start_line,
            "markdown": markdown, "score": round(score, 2),
        })

    related = sum(
        bool(regex.search(question["explanation"])
             or any(regex.search(name) or (term and course.terms_by_name.get(name.casefold()) == term)
                    for name in question["knowledge_points"]))
        for question in course.questions.values()
    )
    return {"query": query, "term": term, "matches": matches, "related_question_count": related}
