#!/usr/bin/env python3
"""StudyFlow Agent-Friendly CLI.

Inspect workspace paths, courses, question banks, validation status, schemas,
and learning stats, or scaffold new courses cleanly from terminal or AI agents.
"""

from __future__ import annotations

import argparse
from collections import Counter
import json
from pathlib import Path
import re
import socket
import sys

from app import config, db
from app.services import course_sync, quiz_engine, stats_service
from app.services.course_loader import KNOWN_TYPE_FOLDERS, TYPE_ORDER, _read_json, registry

if hasattr(sys.stdout, "reconfigure"):
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass


def _is_port_open(host: str, port: int) -> bool:
    try:
        with socket.create_connection((host, port), timeout=0.4):
            return True
    except OSError:
        return False


def _print_json(data: dict | list) -> None:
    print(json.dumps(data, ensure_ascii=False, indent=2))


def cmd_info(args: argparse.Namespace) -> int:
    db.init_db()
    courses = registry.reload()
    lan_ip = config.detect_lan_ip()
    port = args.port
    running = _is_port_open("127.0.0.1", port)
    venv_python = config.BASE_DIR / ".venv" / "Scripts" / "python.exe"

    payload = {
        "app_name": "StudyFlow",
        "project_root": str(config.BASE_DIR),
        "courses_dir": str(config.COURSES_DIR),
        "data_dir": str(config.DATA_DIR),
        "db_path": str(config.DB_PATH),
        "static_dir": str(config.STATIC_DIR),
        "run_script": str(config.BASE_DIR / "run.py"),
        "cli_script": str(config.BASE_DIR / "cli.py"),
        "python_venv": str(venv_python) if venv_python.is_file() else sys.executable,
        "local_url": f"http://127.0.0.1:{port}",
        "lan_url": f"http://{lan_ip}:{port}",
        "server_running": running,
        "course_count": len(courses),
        "total_questions": sum(len(c.questions) for c in courses),
        "total_materials": sum(len(c.materials) for c in courses),
        "supported_question_types": quiz_engine.TYPE_LABELS,
    }
    if args.json:
        _print_json(payload)
        return 0

    print("=== StudyFlow 系统位置与运行状态 ===")
    print(f"项目根目录   : {payload['project_root']}")
    print(f"课程总目录   : {payload['courses_dir']}")
    print(f"数据与数据库 : {payload['db_path']}")
    print(f"Python 环境  : {payload['python_venv']}")
    print(f"启动入口     : {payload['run_script']}")
    print(f"本机 / 局域网: {payload['local_url']}  |  {payload['lan_url']}")
    print(f"服务状态     : {'运行中 (port ' + str(port) + ')' if running else '未启动'}")
    print(f"已加载资源   : {payload['course_count']} 门课程 / {payload['total_questions']} 道题 / {payload['total_materials']} 篇资料")
    return 0


def cmd_courses(args: argparse.Namespace) -> int:
    db.init_db()
    registry.reload()
    rows = stats_service.list_courses_with_stats()
    overview_by_id = {
        c["id"]: c for c in stats_service.get_activity_overview()["courses_overview"]
    }
    enriched = []
    for r in rows:
        course = registry.get(r["id"])
        type_counts = Counter(q["type"] for q in course.questions.values())
        ov = overview_by_id.get(r["id"], {})
        enriched.append(
            {
                "id": r["id"],
                "name": r["name"],
                "short_name": r.get("short_name", r["id"]),
                "path": str(config.COURSES_DIR / r["id"]),
                "materials_dir": str(config.COURSES_DIR / r["id"] / "materials"),
                "questions_dir": str(config.COURSES_DIR / r["id"] / "questions"),
                "question_count": r["question_count"],
                "type_counts": {k: type_counts.get(k, 0) for k in quiz_engine.TYPE_LABELS},
                "material_count": r["material_count"],
                "knowledge_map_entries": len(course.knowledge_map),
                "attempted_unique": ov.get("attempted_unique", 0),
                "coverage_pct": ov.get("coverage_pct", 0.0),
                "accuracy_rate": r["accuracy_rate"],
                "mistake_count": r["mistake_count"],
            }
        )

    if args.json:
        _print_json({"courses_dir": str(config.COURSES_DIR), "courses": enriched})
        return 0

    if not enriched:
        print(f"暂无课程。可在 {config.COURSES_DIR} 下使用 `python cli.py init-course <id> --name <名称>` 创建。")
        return 0

    print(f"=== 课程清单 ({len(enriched)} 门) · 根目录: {config.COURSES_DIR} ===")
    for c in enriched:
        tc = c["type_counts"]
        acc = f"{c['accuracy_rate']}%" if c["accuracy_rate"] is not None else "--"
        print(
            f"- [{c['id']}] {c['name']}  |  路径: {c['path']}\n"
            f"    题库: {c['question_count']} 题 (单选:{tc['single_choice']} 多选:{tc['multiple_choice']} "
            f"简答:{tc['short_answer']} 计算:{tc['calculation']} 编程:{tc['coding']})  "
            f"资料: {c['material_count']} 篇  知识点映射: {c['knowledge_map_entries']} 条\n"
            f"    刷题进度: 已覆盖 {c['attempted_unique']}/{c['question_count']} ({c['coverage_pct']}%)  "
            f"正确率: {acc}  错题本: {c['mistake_count']}"
        )
    return 0


def cmd_status(args: argparse.Namespace) -> int:
    db.init_db()
    registry.reload()
    course = registry.get(args.course_id)
    folder = config.COURSES_DIR / course.id
    summary = stats_service.get_course_summary(course.id)

    q_files = []
    q_dir = folder / "questions"
    if q_dir.is_dir():
        for p in sorted(q_dir.rglob("*.json")):
            raw = _read_json(p)
            rows = raw.get("questions") if isinstance(raw, dict) else raw
            q_files.append(
                {
                    "file": p.relative_to(folder).as_posix(),
                    "abs_path": str(p),
                    "raw_count": len(rows) if isinstance(rows, list) else 0,
                }
            )

    mat_files = [
        {
            "file": m.rel_path,
            "abs_path": str(folder / m.rel_path),
            "doc_hash": m.doc_hash,
            "title": m.title,
            "headings": len(m.headings),
            "chars": m.char_count,
        }
        for m in course.materials.values()
    ]

    unmapped_kps = sorted(
        {
            kp
            for q in course.questions.values()
            for kp in q.get("knowledge_points", [])
            if course.knowledge_map and kp not in course.knowledge_map
        }
    )

    q_packs = [
        p.metadata()
        for p in sorted(
            course.question_packs.values(),
            key=lambda p: (
                TYPE_ORDER.index(p.primary_type) if p.primary_type in TYPE_ORDER else len(TYPE_ORDER),
                p.rel_path,
            ),
        )
    ]

    payload = {
        "course_id": course.id,
        "name": course.metadata["name"],
        "path": str(folder),
        "course_json": str(folder / "course.json"),
        "knowledge_map_json": str(folder / "knowledge_map.json"),
        "knowledge_map_count": len(course.knowledge_map),
        "total_unique_questions": len(course.questions),
        "type_counts": summary["type_counts"],
        "modules": summary["modules"],
        "question_packs": q_packs,
        "question_files": q_files,
        "material_files": mat_files,
        "unmapped_knowledge_points": unmapped_kps,
        "mistake_count": summary["mistake_count"],
        "bookmark_count": summary["bookmark_count"],
    }

    if args.json:
        _print_json(payload)
        return 0

    print(f"=== 课程详情: {payload['name']} ({payload['course_id']}) ===")
    print(f"目录路径 : {payload['path']}")
    print(f"唯一题数 : {payload['total_unique_questions']}  |  知识点映射: {payload['knowledge_map_count']} 条")
    print(f"题型分布 : {payload['type_counts']}")
    print("章节模块 :")
    for m in payload["modules"]:
        print(f"  - {m['name']}: {m['count']} 题")
    print(f"题单清单 ({len(q_packs)}):")
    for pk in q_packs:
        print(
            f"  - [{pk['pack_id']}] {pk['title']} | {pk['type_folder'] or 'flat'} | "
            f"{pk['difficulty']} | {pk['question_count']} 题 | {pk['focus']}"
        )
    print("题库文件 :")
    for qf in q_files:
        print(f"  - {qf['file']} ({qf['raw_count']} 条)")
    print("资料文件 :")
    for mf in mat_files:
        print(f"  - {mf['file']} [{mf['doc_hash']}] {mf['title']} ({mf['headings']} 节)")
    if unmapped_kps:
        print(f"未在 knowledge_map.json 登记的知识点 ({len(unmapped_kps)}): {', '.join(unmapped_kps)}")
    return 0


def cmd_validate(args: argparse.Namespace) -> int:
    errors: list[str] = []
    warnings: list[str] = []
    checked_courses = 0
    checked_questions = 0

    if not config.COURSES_DIR.is_dir():
        errors.append(f"课程总目录不存在: {config.COURSES_DIR}")
    else:
        folders = (
            [config.COURSES_DIR / args.course_id]
            if args.course_id
            else sorted(p for p in config.COURSES_DIR.iterdir() if p.is_dir() and not p.name.startswith("."))
        )
        valid_types = set(quiz_engine.TYPE_LABELS.keys())
        for folder in folders:
            if not folder.is_dir():
                errors.append(f"指定课程目录不存在: {folder}")
                continue
            checked_courses += 1
            cid = folder.name
            cjson = folder / "course.json"
            if not cjson.is_file():
                warnings.append(f"[{cid}] 缺少 course.json（将自动按目录名推断）")
            else:
                try:
                    meta = _read_json(cjson)
                    if not isinstance(meta, dict) or not meta.get("name"):
                        errors.append(f"[{cid}] course.json 缺少有效的 name 字段")
                except Exception as exc:
                    errors.append(f"[{cid}] course.json 解析失败: {exc}")

            km_path = folder / "knowledge_map.json"
            km_keys: set[str] = set()
            if km_path.is_file():
                try:
                    km = _read_json(km_path)
                    if not isinstance(km, dict):
                        errors.append(f"[{cid}] knowledge_map.json 必须是对象")
                    else:
                        for k, v in km.items():
                            km_keys.add(k)
                            if isinstance(v, dict) and v.get("regex"):
                                try:
                                    re.compile(v["regex"])
                                except re.error as rex:
                                    errors.append(f"[{cid}] knowledge_map '{k}' 正则无效: {rex}")
                except Exception as exc:
                    errors.append(f"[{cid}] knowledge_map.json 解析失败: {exc}")

            q_dir = folder / "questions"
            if not q_dir.is_dir():
                warnings.append(f"[{cid}] 缺少 questions/ 目录")
            else:
                for qp in sorted(q_dir.rglob("*.json")):
                    try:
                        raw = _read_json(qp)
                    except Exception as exc:
                        errors.append(f"[{cid}] {qp.name} JSON 解析失败: {exc}")
                        continue
                    is_dict = isinstance(raw, dict)
                    rows = raw.get("questions") if is_dict else raw
                    if not isinstance(rows, list):
                        errors.append(f"[{cid}] {qp.name} 缺少 questions 数组")
                        continue
                    rel_parts = qp.relative_to(folder).parts
                    type_folder = rel_parts[1] if len(rel_parts) >= 3 else ""
                    default_type = str(raw.get("type") or "").strip().lower() if is_dict else ""
                    if not default_type and type_folder in KNOWN_TYPE_FOLDERS:
                        default_type = type_folder
                    for idx, q in enumerate(rows, 1):
                        checked_questions += 1
                        loc = f"[{cid}] {qp.name}#{idx}"
                        if not isinstance(q, dict):
                            errors.append(f"{loc} 不是对象")
                            continue
                        qt = str(q.get("type") or default_type).strip().lower()
                        if qt not in valid_types:
                            errors.append(f"{loc} 不支持的题型 '{qt}'")
                        if not str(q.get("stem") or "").strip():
                            errors.append(f"{loc} 缺少 stem 题干")
                        if qt in ("single_choice", "multiple_choice"):
                            opts = q.get("options") or []
                            if len(opts) < 2:
                                errors.append(f"{loc} 选择题选项不足 2 个")
                            keys = {str(o.get("key", "")).strip().upper() for o in opts if isinstance(o, dict)}
                            ans = q.get("answer", q.get("correct_answer"))
                            if qt == "single_choice":
                                if str(ans or "").strip().upper() not in keys:
                                    errors.append(f"{loc} 单选答案 '{ans}' 不在选项键 {sorted(keys)} 中")
                            else:
                                ans_list = ans if isinstance(ans, list) else []
                                if len(ans_list) < 1 or not all(str(a).strip().upper() in keys for a in ans_list):
                                    errors.append(f"{loc} 多选答案 '{ans}' 无效或不在选项键 {sorted(keys)} 中")
                        else:
                            if not str(q.get("answer", q.get("correct_answer")) or "").strip():
                                errors.append(f"{loc} 缺少参考答案 answer")
                        kps = q.get("knowledge_points") or []
                        if not kps:
                            warnings.append(f"{loc} 未填写 knowledge_points")
                        elif km_keys:
                            for kp in kps:
                                if kp not in km_keys:
                                    warnings.append(f"{loc} 知识点 '{kp}' 未在 knowledge_map.json 中显式定义")

    payload = {
        "valid": len(errors) == 0,
        "checked_courses": checked_courses,
        "checked_questions": checked_questions,
        "error_count": len(errors),
        "warning_count": len(warnings),
        "errors": errors,
        "warnings": warnings[:50],
    }
    if args.json:
        _print_json(payload)
    else:
        status = "PASS (全部校验通过)" if payload["valid"] else "FAIL (存在格式错误)"
        print(f"=== StudyFlow 题库校验: {status} ===")
        print(f"已校验: {checked_courses} 门课程 / {checked_questions} 条题目 | 错误: {len(errors)} | 警告: {len(warnings)}")
        for e in errors:
            print(f"  [ERROR] {e}")
        for w in warnings[:20]:
            print(f"  [WARN]  {w}")
    return 0 if payload["valid"] else 1


def cmd_schema(args: argparse.Namespace) -> int:
    schema_doc = {
        "courses_dir": str(config.COURSES_DIR),
        "directory_layout": {
            "course_folder": "courses/<course_id>/",
            "course_metadata": "courses/<course_id>/course.json",
            "knowledge_map": "courses/<course_id>/knowledge_map.json (optional)",
            "materials": "courses/<course_id>/materials/*.md",
            "questions": "courses/<course_id>/questions/<type_folder>/<pack>.json",
            "type_folders": list(TYPE_ORDER),
        },
        "course_json_example": {
            "id": "computer_network",
            "name": "计算机网络",
            "short_name": "CN",
            "description": "物理层、数据链路层、网络层、传输层、应用层核心考点",
            "accent_color": "#059669",
            "icon": "network",
            "version": "1.0.0",
            "tags": ["408核心", "期末复习"],
        },
        "question_types": quiz_engine.TYPE_LABELS,
        "pack_metadata_fields": {
            "pack_id": "稳定唯一题单 ID（可选，未填时由相对路径自动生成）",
            "title": "题单展示名称（可选，未填时取文件名）",
            "type": "题单默认题型（可选，位于 <type_folder>/ 下时自动继承目录名）",
            "focus": "题单定位与考点覆盖说明",
            "difficulty": "难度等级：easy / medium / hard",
            "tags": "标签字符串数组，如 [\"高频考点\", \"真题风格\"]",
        },
        "question_file_example": {
            "pack_id": "cn_single_choice_transport",
            "title": "传输层基础单选",
            "type": "single_choice",
            "focus": "TCP/UDP 连接管理、拥塞控制与流量控制高频单选",
            "difficulty": "medium",
            "tags": ["传输层", "高频考点"],
            "questions": [
                {
                    "module": "传输层",
                    "difficulty": "easy",
                    "stem": "TCP 协议建立连接需要经过几次握手？",
                    "options": [
                        {"key": "A", "text": "2 次"},
                        {"key": "B", "text": "3 次"},
                        {"key": "C", "text": "4 次"},
                        {"key": "D", "text": "1 次"},
                    ],
                    "answer": "B",
                    "explanation": "TCP 通过三次握手同步序列号并确认双方收发能力。",
                    "knowledge_points": ["TCP三次握手"],
                    "source": "自建题库 #1",
                },
                {
                    "type": "multiple_choice",
                    "module": "传输层",
                    "difficulty": "medium",
                    "stem": "TCP 拥塞控制包含哪些核心算法？（ ）",
                    "options": [
                        {"key": "A", "text": "慢开始"},
                        {"key": "B", "text": "拥塞避免"},
                        {"key": "C", "text": "快重传与快恢复"},
                        {"key": "D", "text": "CSMA/CD"},
                    ],
                    "answer": ["A", "B", "C"],
                    "explanation": "CSMA/CD 属于数据链路层协议，其余三项属于 TCP 拥塞控制。",
                    "knowledge_points": ["TCP拥塞控制"],
                    "source": "自建题库 #2",
                },
            ],
        },
        "knowledge_map_example": {
            "TCP三次握手": {
                "aliases": ["三次握手", "SYN", "连接建立"],
                "regex": "三次握手|SYN|连接建立",
                "preferred_docs": ["01_复习知识点.md"],
            }
        },
        "after_editing_tip": "新增/修改课程或题库后，执行 `python cli.py validate` 校验，并调用 `POST http://127.0.0.1:8000/api/system/reload` 或点击 WebUI 右上角刷新按钮立即热重载。",
    }
    _print_json(schema_doc)
    return 0


def cmd_init_course(args: argparse.Namespace) -> int:
    cid = re.sub(r"[^a-zA-Z0-9_-]", "_", args.course_id.strip())
    if not cid:
        print("错误：course_id 不能为空", file=sys.stderr)
        return 1
    folder = config.COURSES_DIR / cid
    if folder.exists() and not args.force:
        print(f"错误：课程目录已存在 {folder}（如需覆盖元信息请加 --force）", file=sys.stderr)
        return 1

    (folder / "materials").mkdir(parents=True, exist_ok=True)
    for tf in TYPE_ORDER:
        (folder / "questions" / tf).mkdir(parents=True, exist_ok=True)

    meta = {
        "id": cid,
        "name": args.name,
        "short_name": args.short_name or cid[:4].upper(),
        "description": args.desc or f"{args.name} 课程复习资料与题库",
        "accent_color": args.accent,
        "icon": "book",
        "version": "1.0.0",
        "tags": [t.strip() for t in args.tags.split(",") if t.strip()],
    }
    (folder / "course.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")

    km_path = folder / "knowledge_map.json"
    if not km_path.exists():
        km_path.write_text("{}\n", encoding="utf-8")

    md_path = folder / "materials" / f"01_{args.name}复习知识点.md"
    if not md_path.exists():
        md_path.write_text(f"# {args.name} 复习知识点\n\n## 一、核心概念\n\n在此编写课程讲义（支持 Markdown 表格、KaTeX 公式与代码块）。\n", encoding="utf-8")

    q_path = folder / "questions" / "single_choice" / "01_基础单选题单.json"
    if not q_path.exists():
        pack_scaffold = {
            "pack_id": f"{cid}_single_choice_basic",
            "title": "基础单选题单",
            "type": "single_choice",
            "focus": f"{args.name} 核心概念与高频基础单选",
            "difficulty": "medium",
            "tags": ["基础单选"],
            "questions": [],
        }
        q_path.write_text(json.dumps(pack_scaffold, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    result = {
        "status": "created",
        "course_id": cid,
        "path": str(folder),
        "files": [
            str(folder / "course.json"),
            str(km_path),
            str(md_path),
            str(q_path),
        ],
    }
    if args.json:
        _print_json(result)
    else:
        print(f"已创建课程骨架: {args.name} ({cid})")
        print(f"目录位置: {folder}")
        print("下一步：向 materials/ 放入 .md 资料、向 questions/ 写入 .json 题目，再执行 `python cli.py validate` 校验。")
    return 0


def cmd_stats(args: argparse.Namespace) -> int:
    db.init_db()
    registry.reload()
    ov = stats_service.get_activity_overview()
    groups = ov.get("achievement_groups") or {}
    xp = groups.get("xp") or {}
    summary = {
        "today_date": ov["today_date"],
        "daily_goal": ov["daily_goal"],
        "today_questions": ov["today_questions"],
        "today_sessions": ov["today_sessions"],
        "today_goal_met": ov["today_goal_met"],
        "current_streak": ov["current_streak"],
        "longest_streak": ov["longest_streak"],
        "active_days": ov["active_days"],
        "total_sessions": ov["total_sessions"],
        "total_answered": ov["total_answered"],
        "overall_accuracy": ov["overall_accuracy"],
        "level": xp,
        "daily_quests": f"{groups.get('daily', {}).get('completed_count', 0)}/{groups.get('daily', {}).get('total_count', 0)}",
        "weekly_quests": f"{groups.get('weekly', {}).get('completed_count', 0)}/{groups.get('weekly', {}).get('total_count', 0)}",
        "unlocked_milestones": [a["title"] for a in ov["achievements"] if a["unlocked"]],
        "courses_overview": [
            {
                "id": c["id"],
                "name": c["name"],
                "coverage_pct": c["coverage_pct"],
                "accuracy_pct": c["accuracy_pct"],
                "completed_sessions": c["completed_sessions"],
                "mistake_count": c["mistake_count"],
            }
            for c in ov["courses_overview"]
        ],
    }
    if args.json:
        _print_json(summary)
        return 0

    print("=== StudyFlow 刷题打卡统计 ===")
    print(f"成长等级 : Lv.{xp.get('level', 1)} {xp.get('title', '')} ({xp.get('total_xp', 0)} XP)")
    print(f"今日 ({ov['today_date']}): 已刷 {ov['today_questions']} / {ov['daily_goal']} 题（完成 {ov['today_sessions']} 次）{' ✅ 已达标' if ov['today_goal_met'] else ''}")
    print(f"连续打卡 : 当前 {ov['current_streak']} 天 | 最长 {ov['longest_streak']} 天 | 累计活跃 {ov['active_days']} 天")
    print(f"挑战进度 : 日常 {summary['daily_quests']} | 每周 {summary['weekly_quests']} | 阶段里程碑 {len(summary['unlocked_milestones'])}/{len(ov['achievements'])}")
    print(f"总计战绩 : {ov['total_sessions']} 场练习 | {ov['total_answered']} 题 | 综合正确率 {ov['overall_accuracy']}%")
    print(f"已解锁阶段勋章: {', '.join(summary['unlocked_milestones']) or '暂无'}")
    for c in summary["courses_overview"]:
        acc = f"{c['accuracy_pct']}%" if c["accuracy_pct"] is not None else "--"
        print(f"  - {c['name']} ({c['id']}): 覆盖 {c['coverage_pct']}% | 正确率 {acc} | 错题 {c['mistake_count']}")
    return 0


def cmd_build_manifest(args: argparse.Namespace) -> int:
    target = course_sync.write_manifest_file()
    data = json.loads(target.read_text(encoding="utf-8"))
    courses = data.get("courses") or []
    total_files = sum(len(c.get("files") or {}) for c in courses)
    payload = {
        "status": "ok",
        "output_path": str(target),
        "schema_version": data.get("schema_version", 1),
        "generated_at": data.get("generated_at", ""),
        "course_count": len(courses),
        "total_files": total_files,
        "courses": [
            {
                "id": c["id"],
                "name": c["name"],
                "course_hash": c["course_hash"],
                "file_count": len(c.get("files") or {}),
                "question_count": c.get("question_count", 0),
                "material_count": c.get("material_count", 0),
            }
            for c in courses
        ],
    }
    if args.json:
        _print_json(payload)
        return 0

    print("=== StudyFlow 课程清单生成完成 ===")
    print(f"输出文件 : {payload['output_path']}")
    print(f"课程统计 : {payload['course_count']} 门课程 / {payload['total_files']} 个文件")
    for c in payload["courses"]:
        print(
            f"  - [{c['id']}] {c['name']} | hash={c['course_hash']} | "
            f"文件:{c['file_count']} 题:{c['question_count']} 资料:{c['material_count']}"
        )
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="studyflow",
        description="StudyFlow CLI — 查看系统位置、课程与题库状态、校验格式、初始化课程（支持 --json 供 AI Agent 调用）",
    )
    sub = parser.add_subparsers(dest="command", required=True)

    p_info = sub.add_parser("info", help="查看系统路径、虚拟环境、局域网地址与服务状态")
    p_info.add_argument("--port", type=int, default=config.DEFAULT_PORT)
    p_info.add_argument("--json", action="store_true", help="输出结构化 JSON")
    p_info.set_defaults(func=cmd_info)

    p_courses = sub.add_parser("courses", help="列出全部课程及其目录、题型库存与刷题进度")
    p_courses.add_argument("--json", action="store_true", help="输出结构化 JSON")
    p_courses.set_defaults(func=cmd_courses)

    p_status = sub.add_parser("status", help="查看指定课程的详细题库文件、资料与知识点映射状态")
    p_status.add_argument("course_id", help="课程 ID（如 operating_system）")
    p_status.add_argument("--json", action="store_true", help="输出结构化 JSON")
    p_status.set_defaults(func=cmd_status)

    p_val = sub.add_parser("validate", help="校验课程与题库 JSON/正则格式是否合法")
    p_val.add_argument("course_id", nargs="?", default=None, help="可选：仅校验指定课程 ID")
    p_val.add_argument("--json", action="store_true", help="输出结构化 JSON")
    p_val.set_defaults(func=cmd_validate)

    p_schema = sub.add_parser("schema", help="输出课程与题库标准 JSON Schema 模板（便于 Agent 生成数据）")
    p_schema.set_defaults(func=cmd_schema)

    p_init = sub.add_parser("init-course", help="一键脚手架创建新课程目录与标准骨架文件")
    p_init.add_argument("course_id", help="英文/下划线课程 ID，如 computer_network")
    p_init.add_argument("--name", required=True, help="课程显示名称，如 计算机网络")
    p_init.add_argument("--short-name", default="", help="课程简称，如 CN")
    p_init.add_argument("--accent", default="#2563EB", help="主题强调色，如 #059669")
    p_init.add_argument("--desc", default="", help="课程简介")
    p_init.add_argument("--tags", default="", help="逗号分隔标签，如 408核心,期末复习")
    p_init.add_argument("--force", action="store_true", help="目录已存在时仍覆盖 course.json")
    p_init.add_argument("--json", action="store_true", help="输出结构化 JSON")
    p_init.set_defaults(func=cmd_init_course)

    p_stats = sub.add_parser("stats", help="查看打卡连胜、今日目标与各课程刷题统计")
    p_stats.add_argument("--json", action="store_true", help="输出结构化 JSON")
    p_stats.set_defaults(func=cmd_stats)

    p_manifest = sub.add_parser("build-manifest", help="扫描 courses/ 并生成 courses/manifest.json 同步清单")
    p_manifest.add_argument("--json", action="store_true", help="输出结构化 JSON")
    p_manifest.set_defaults(func=cmd_build_manifest)

    return parser


def main() -> None:
    parser = build_parser()
    args = parser.parse_args()
    raise SystemExit(args.func(args))


if __name__ == "__main__":
    main()
