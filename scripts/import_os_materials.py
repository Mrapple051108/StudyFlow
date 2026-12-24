"""Import the four OS review documents into the local course directory."""

import argparse
from collections import Counter
import json
from pathlib import Path
import re
import textwrap
import unicodedata


SOURCE_DIR = Path(r"C:\Users\17189\Documents\报告\操作系统复习")
DESTINATION = Path(__file__).resolve().parents[1] / "courses" / "operating_system"
SOURCE_FILES = (
    "1.操作系统复习知识点.md",
    "2.操作系统模拟练习题.md",
    "3.练习题精讲与专题复习.md",
    "4.操作系统高频选择题刷题集.md",
)
DOCS = ("01_操作系统复习知识点.md", "02_练习题精讲与专题复习.md")
COURSE = {
    "id": "operating_system",
    "name": "操作系统",
    "short_name": "OS",
    "description": "进程管理、线程与IPC、处理机调度、同步互斥与死锁、内存与虚拟存储、I/O与磁盘调度、文件管理",
    "accent_color": "#2563EB",
    "icon": "cpu",
    "version": "1.0.0",
    "tags": ["计算机专业课", "408核心", "期末复习"],
}
MODULES = (
    "进程管理", "线程与IPC", "处理机调度", "同步互斥与死锁",
    "内存管理与虚拟存储", "I/O与磁盘调度", "文件管理",
)
BANKS = {
    "single_choice": "choice_bank.json",
    "short_answer": "short_answer.json",
    "calculation": "calculation.json",
    "coding": "pv_coding.json",
}

# The short identifiers are used only in the source-number annotations below.
# Each row provides a canonical tag followed by literal search aliases.
TOPICS = """
state|进程五状态模型|五状态模型|进程状态转换|就绪态|阻塞态|执行态→就绪态
process|进程与程序|程序与进程|进程实体|动态执行过程
pcb|进程控制块(PCB)|进程控制块|PCB|进程上下文|CPU 现场
primitive|进程控制原语|创建原语|唤醒原语|阻塞原语|进程撤销|进程创建
suspend|挂起态|七状态模型|挂起态|阻塞挂起|就绪挂起|Suspended
thread|进程与线程|线程机制|线程切换|线程与进程|线程控制块|TCB
private|线程私有与共享资源|线程私有|线程栈|线程共享|线程的栈
model|线程实现与映射模型|用户级线程|内核级线程|ULT|KLT|多对一|一对一|多对多
ipc|进程间通信(IPC)|进程间通信|进程通信|IPC
pipe|匿名管道(pipe)|匿名管道|pipe()|半双工|fd[0]|fd[1]
message|消息队列|按消息类型|消息队列
shared|共享内存|共享内存|Shared Memory|shmat|shmdt
signal|信号(Signal)|信号机制|异步通知|SIGINT|SIGCHLD|SIGSEGV
when|进程调度时机|调度时机|引起进程调度|内核程序临界区|调度切换
metrics|调度准则与指标|周转时间|响应时间|调度准则|吞吐量|处理机利用率
fcfs|FCFS调度|FCFS|先来先服务
sjf|短进程优先与最短剩余时间优先|SJF|SPF|SRTN|SRTF|短作业优先|短进程优先|最短剩余时间
hrrn|高响应比优先(HRRN)|HRRN|高响应比优先
rr|时间片轮转(RR)|RR|时间片轮转|队尾最短进程
priority|优先级调度|优先级调度|优先权调度|高优先级抢占
rt|实时调度(EDF/LLF)|EDF|LLF|RMS|最早截止时间|最低松弛度|最小松弛度|速率单调
starve|饥饿|饥饿现象|饥饿|Starvation
sync|同步机制四准则|空闲让进|忙则等待|有限等待|让权等待|临界区互斥
hardware|硬件互斥原语|TestAndSet|TSL|Swap 指令|关中断|硬件方法
pv|信号量与PV操作|信号量|PV 操作|P/V 操作|PV 编程|生产者-消费者
dead|死锁与四个必要条件|死锁|循环等待|请求和保持|不剥夺|不可剥夺
prevent|死锁预防|顺序资源分配|死锁预防|顺序加锁|一次性申请
bound|无死锁资源界限|同类资源|不发生死锁的最大|死锁临界
banker|银行家算法|银行家算法|安全序列|安全性检查|安全状态
load|重定位与程序装入|重定位|绝对装入|可重定位装入|动态运行时装入
partition|动态分区分配(FF/BF)|动态分区|首次适应|最佳适应|最坏适应|外部碎片
paging|基本分页|基本分页|页内偏移|页号|页表项|物理块号
tlb|快表与有效访问时间(TLB/EAT)|快表|TLB|EAT|有效访问时间|有效存取时间
levels|多级页表与虚拟自映射|多级页表|二级分页|页目录|单级页表虚拟|自映射|PTE_VA
segment|基本分段|基本分段|段表|段内偏移|段长|段号
local|程序局部性与工作集|局部性原理|时间局部性|空间局部性|工作集|抖动|颠簸|Thrashing
fault|缺页中断|缺页中断|缺页异常|Page Fault|请求分页|缺页率
replace|页面置换与Belady异常|页面置换|OPT|LRU|Belady|栈式算法
interrupt|中断处理|中断处理|硬件中断|中断服务程序|中断驱动
driver|设备驱动程序与DMA|设备驱动程序|设备独立性|DMA|直接存储器存取
buffer|I/O缓冲与SPOOLing|单缓冲区|双缓冲区|单双缓冲|SPOOLing|假脱机|输入井|输出井
disk|磁盘访问与调度|平均寻道时间|旋转延迟|磁盘访问时间|磁盘调度|SSTF|SCAN|C-SCAN|LOOK
inode|文件物理结构与混合索引|文件物理结构|索引分配|混合索引|间接地址|i-node|inode
link|硬链接与软链接|硬链接|软链接|符号链接|Hard Link|Symbolic Link
file|空闲空间位示图与打开文件表|位示图|Bitmap|打开文件表|文件描述符|open()
""".strip()

# Rows follow the numbering in each source. Semicolons separate questions.
HIGH_TOPICS = """
process pcb; state when; state pv; state primitive pv; suspend state pcb; primitive pcb; pcb when; primitive interrupt; primitive signal
thread private; private thread; thread pcb tlb; model thread; model thread; pipe ipc; message ipc; shared ipc pv; signal ipc
starve fcfs rr hrrn; rr fcfs; when sync; sjf metrics; sjf metrics priority; hrrn metrics; rr metrics; rt metrics; rt priority
sync hardware; pv dead buffer; prevent dead; pv state; pv sync; bound dead; bound dead; bound dead; banker dead
load suspend; partition load; fault interrupt paging; local fault replace; paging load; paging load; paging levels; tlb paging; levels paging; levels paging; replace fault; replace fault
driver interrupt; driver interrupt; buffer driver; buffer driver; disk metrics; disk starve; disk fcfs
inode file; link inode; inode file; file inode; file inode
"""
MOCK_TOPICS = """
state when; pcb process; state when interrupt; private thread; model thread; model thread; pipe ipc; ipc message shared signal; when sync; rt metrics; pv state; hardware sync; paging segment tlb levels; replace fault; disk starve
thread pcb state; ipc shared pv; sync pv; dead prevent; local load; driver interrupt
sjf priority rr metrics; pv sync buffer; bound banker dead; partition load; paging segment levels; levels tlb paging; replace fault; buffer disk
"""
COURSE_TOPICS = (
    "state when; pcb state; primitive pcb; primitive when; state priority when; process pcb; pcb process; primitive signal; state primitive; state when",
    "ipc shared pv; model thread; thread private tlb; pipe ipc; private thread; model thread; model thread; model thread; model thread; message ipc; private thread; signal ipc; shared pv ipc",
    "when state; metrics fcfs rr rt; rt priority; sjf metrics; fcfs rr sjf priority; rr metrics; priority when",
    "sync pv; hardware sync; pv sync; dead prevent; pv state; pv sync; bound dead; pv sync buffer; pv sync; banker dead; dead prevent",
    "load paging; load partition; tlb levels; tlb paging; paging load; segment load; partition load; levels paging; local fault; paging fault; tlb fault; replace fault; levels paging",
    "interrupt driver; driver interrupt; buffer driver; disk metrics; disk fcfs; disk metrics",
)


def make_knowledge_map():
    names = {}
    knowledge = {}
    for row in TOPICS.splitlines():
        code, name, *aliases = row.split("|")
        names[code] = name
        aliases = list(dict.fromkeys([name, *aliases]))
        alternatives = []
        for alias in sorted(aliases, key=len, reverse=True):
            # Escape only metacharacters shared by Python and JavaScript.
            pattern = re.sub(r"([\\.^$*+?{}\[\]()|])", r"\\\1", alias)
            pattern = re.sub(r"\s+", lambda _: r"\s*", pattern)
            # ASCII boundaries allow tags adjacent to Chinese text.
            if re.match(r"[A-Za-z0-9]", alias):
                pattern = r"(?<![A-Za-z0-9_])" + pattern
            if re.search(r"[A-Za-z0-9]$", alias):
                pattern += r"(?![A-Za-z0-9_])"
            alternatives.append(pattern)
        knowledge[name] = {
            "aliases": aliases,
            "regex": "(?:" + "|".join(alternatives) + ")",
            "preferred_docs": [DOCS[0]] if code in {"inode", "link", "file"} else list(DOCS),
        }
    return names, knowledge


def tag_rows(text):
    return [row.split() for row in re.split(r";|\n", text) if row.strip()]


def section(text, heading):
    before, found, after = re.split(rf"(?m)^{heading}[^\n]*\n", text, maxsplit=1) if False else text.partition(heading)
    if not found:
        raise ValueError(f"Missing section {heading}")
    return before, after.partition("\n")[2]


def blocks(text, pattern):
    """Return heading captures and full body through the next matching heading."""
    matches = list(re.finditer(pattern, text, re.MULTILINE))
    return [
        (match.groups(), clean(text[match.end():matches[index + 1].start() if index + 1 < len(matches) else len(text)]))
        for index, match in enumerate(matches)
    ]


def clean(text):
    # Remove section separators at question boundaries, preserving inner Markdown.
    return re.sub(r"(?:\n[ \t]*---[ \t]*)+$", "", text.rstrip()).strip("\n")


def unwrap(text):
    """Remove a source list item's two-space indentation from its continuation."""
    first, _, rest = text.partition("\n")
    return clean(first.strip() + "\n" + textwrap.dedent(rest.rstrip())).strip("\n")


def question(kind, module, difficulty, stem, answer, explanation, tags, source, options=None):
    item = {
        "type": kind, "module": MODULES[module - 1], "difficulty": difficulty,
        "stem": stem.strip(), "answer": answer.strip(), "explanation": explanation.strip(),
        "knowledge_points": tags, "source": source,
    }
    if options is not None:
        item["options"] = [{"key": key, "text": value.strip()} for key, value in options]
    return item


def numbered_choices(text, answer_text, annotations, module_for, source):
    explanations = {}
    for (number, letter), body in blocks(answer_text, r"^- \*\*(\d+)\. ([A-D])\*\*：[ \t]*"):
        # The next module heading lies between the final explanation and the next answer.
        explanations[int(number)] = (letter, re.split(r"\n#{2,6} ", body, maxsplit=1)[0].strip())

    # Confirm the source's answer table agrees with its per-question explanations.
    table = []
    numbers = []
    for line in answer_text.splitlines():
        if line.startswith("| 题号 |"):
            numbers = [int(cell.strip()) for cell in line.split("|")[2:-1]]
        elif line.startswith("| **答案** |"):
            table.extend(zip(numbers, re.findall(r"\*\*([A-D])\*\*", line), strict=True))
    expected = list(range(1, len(annotations) + 1))
    if [number for number, _ in table] != expected or dict(table) != {n: a for n, (a, _) in explanations.items()}:
        raise ValueError(f"Inconsistent answer keys in {source}")

    parsed = []
    for (number, label), body in blocks(text, r"^\*\*(\d+)\.(?: (\[计算\]))?\*\*[ \t]*"):
        number = int(number)
        body = re.split(r"\n#{2,6} ", body, maxsplit=1)[0]
        stem = body.split("\n- A. ", 1)[0]
        options = blocks(body, r"^- ([A-D])\.[ \t]+")
        letter, explanation = explanations[number]
        parsed.append(question(
            "single_choice", module_for(number), "medium" if label or (source == "全真模拟卷" and number == 10) else "easy",
            stem, letter, explanation, annotations[number - 1], f"{source} #{number}",
            [(key, value) for (key,), value in options],
        ))
    if [int(item["source"].split("#")[-1]) for item in parsed] != expected:
        raise ValueError(f"Unexpected question numbering in {source}")
    return parsed


def resolve_tags(tag_codes: list[str], code_to_name: dict[str, str]) -> list[str]:
    return list(dict.fromkeys(code_to_name[c] for c in tag_codes if c in code_to_name))


def parse_high_freq(text: str, code_to_name: dict[str, str]) -> list[dict]:
    q_part, a_part = section(text, "## 参考答案与逐题精简解析")
    ann = [resolve_tags(row, code_to_name) for row in tag_rows(HIGH_TOPICS)]

    def mod_for(n: int) -> int:
        if n <= 9:
            return 1
        if n <= 18:
            return 2
        if n <= 27:
            return 3
        if n <= 36:
            return 4
        if n <= 48:
            return 5
        if n <= 55:
            return 6
        return 7

    return numbered_choices(q_part, a_part, ann, mod_for, "高频选择题集")


def parse_mock_exam(text: str, code_to_name: dict[str, str]) -> list[dict]:
    ann_rows = [resolve_tags(row, code_to_name) for row in tag_rows(MOCK_TOPICS)]
    choice_ann = ann_rows[:15]
    short_ann = ann_rows[15:21]
    calc_ann = ann_rows[21:29]

    part1_rest = section(text, "## 第一部分：单项选择题")[1]
    p1_q, rest = section(part1_rest, "## 第二部分：简答与分析题")
    p2_q, rest = section(rest, "## 第三部分：综合计算与 PV 编程题")
    p3_q, ans_all = section(rest, "## 第四部分：参考答案与详尽解析")

    ans_p1, ans_rest = section(ans_all, "### 二、简答与分析题参考答案")
    ans_p2, ans_p3 = section(ans_rest, "### 三、综合计算与 PV 编程题参考答案")

    def mod_choice(n: int) -> int:
        if n <= 3:
            return 1
        if n <= 8:
            return 2
        if n <= 10:
            return 3
        if n <= 12:
            return 4
        if n <= 14:
            return 5
        return 6

    items = numbered_choices(p1_q, ans_p1, choice_ann, mod_choice, "全真模拟卷")

    # Part 2: Short answers (16..21)
    short_mods = [2, 2, 4, 4, 5, 6]
    p2_qs = {int(num): body for (num,), body in blocks(p2_q, r"^\*\*(\d+)\.[ \t]*（\d+[ \t]*分）\*\*[ \t]*")}
    p2_as = {int(num): body for (num,), body in blocks(ans_p2, r"^\*\*(\d+)\.[ \t]*参考要点\*\*[：:][ \t]*")}
    for idx, num in enumerate(range(16, 22)):
        stem = p2_qs[num]
        ans = p2_as[num]
        items.append(
            question(
                "short_answer",
                short_mods[idx],
                "medium",
                stem,
                ans,
                ans,
                short_ann[idx],
                f"全真模拟卷 #{num}",
            )
        )

    # Part 3: Calculations & PV coding (22..29)
    calc_mods = [3, 4, 4, 5, 5, 5, 5, 6]
    p3_qs = {int(num): (title.strip(), body) for (num, title), body in blocks(p3_q, r"^### (\d+)\.[ \t]*([^\n]+)")}
    p3_as = {int(num): body for (num,), body in blocks(ans_p3, r"^#### (\d+)\.[ \t]*[^\n]+")}
    for idx, num in enumerate(range(22, 30)):
        title, body = p3_qs[num]
        ans = p3_as[num]
        kind = "coding" if num == 23 else "calculation"
        diff = "hard" if num in (23, 27) else "medium"
        stem = f"**{title}**\n\n{body}"
        items.append(
            question(
                kind,
                calc_mods[idx],
                diff,
                stem,
                ans,
                ans,
                calc_ann[idx],
                f"全真模拟卷 #{num}",
            )
        )

    return items


def parse_inline_options(raw_stem: str) -> tuple[str, list[tuple[str, str]]]:
    m = re.search(r"(?:^|\n)[ \t]*A\.\s+", raw_stem)
    if not m:
        return raw_stem, []
    stem = raw_stem[: m.start()].strip()
    opt_line = raw_stem[m.start() :].strip()
    # Options separated by full-width space \u3000 or newline before B./C./D.
    parts = re.split(r"(?:[\u3000\n]+|\s{2,})(?=[B-D]\.\s+)", opt_line)
    opts = []
    for p in parts:
        pm = re.match(r"^([A-D])\.\s+(.*)$", p.strip(), re.DOTALL)
        if pm:
            opts.append((pm.group(1), pm.group(2).strip()))
    return stem, opts


def parse_course_original(text: str, code_to_name: dict[str, str]) -> list[dict]:
    _, body = section(text, "## 第二部分：60 道原练习题逐题精讲")
    mod_tags = [
        [resolve_tags(row, code_to_name) for row in tag_rows(row_str)]
        for row_str in COURSE_TOPICS
    ]

    calc_ids = {
        "3-4", "3-5", "3-6", "3-7",
        "4-5", "4-6", "4-7", "4-10",
        "5-4", "5-5", "5-6", "5-7", "5-8", "5-10", "5-11", "5-12", "5-13",
        "6-3", "6-4", "6-5", "6-6",
    }
    coding_ids = {"4-8", "4-9"}

    items = []
    for (mod_s, num_s, header), qbody in blocks(
        body, r"^#### 【(\d+)-(\d+)】([^\n]+)"
    ):
        mod_i = int(mod_s)
        num_i = int(num_s)
        qid = f"{mod_i}-{num_i}"
        tags = mod_tags[mod_i - 1][num_i - 1]
        # Strip trailing module heading if present at end of block
        qbody = re.split(r"\n### 模块", qbody, maxsplit=1)[0].strip()

        # Extract `- **原题**：...`
        m_stem = re.search(
            r"^- \*\*原题\*\*[：:][ \t]*(.*?)(?=\n- \*\*(?:标准答案|答案|分步解答|标准解答)\*\*)",
            qbody,
            re.DOTALL | re.MULTILINE,
        )
        if not m_stem:
            raise ValueError(f"Cannot find stem in 原题 {qid}")
        raw_stem = unwrap(m_stem.group(1))
        rest_after_stem = qbody[m_stem.end() :].strip()

        if "单选" in header:
            stem, opts = parse_inline_options(raw_stem)
            if len(opts) != 4:
                raise ValueError(f"Expected 4 options for 原题 {qid}, got {len(opts)}: {raw_stem}")
            m_ans = re.search(r"^- \*\*答案\*\*[：:][ \t]*\*\*([A-D])\*\*(.*)$", rest_after_stem, re.MULTILINE)
            if not m_ans:
                raise ValueError(f"Cannot find answer letter for 原题 {qid}")
            ans_letter = m_ans.group(1)
            trailing = m_ans.group(2).strip()
            m_exp = re.search(r"^- \*\*解析\*\*[：:][ \t]*(.*)$", rest_after_stem, re.DOTALL | re.MULTILINE)
            exp = unwrap(m_exp.group(1)) if m_exp else trailing.lstrip("（(").rstrip("）)。")
            fallback_explanations = {
                "2-5": "同一进程内的多个线程共享进程地址空间（代码段、数据段、全局变量、堆空间和打开的文件描述符），而每个线程私有自己的线程栈、程序计数器（PC）和寄存器上下文。",
                "2-8": "用户级线程（ULT）完全由用户空间线程库管理、内核不可见，内核每次只给进程分配一个 CPU，因此无法利用多处理器实现真正并行执行。",
                "2-9": "在内核级线程（KLT）实现下，内核直接调度各个线程，单个线程发起阻塞式 I/O 时仅该线程阻塞，同进程内其他内核线程仍可继续调度运行；而在用户级线程实现下，一个线程阻塞会导致整个进程被内核阻塞。",
                "2-11": "同一进程内的多个线程共享进程的地址空间、代码段、数据段和打开的文件描述符，但每个线程拥有各自独立的栈（用户栈/内核栈）与寄存器上下文。",
                "2-13": "共享内存本身不提供任何同步与互斥保护，多个进程并发读写同一块共享内存会产生竞态条件，因此必须配合信号量或互斥锁等同步互斥机制来保证数据一致性。",
            }
            if not exp:
                exp = fallback_explanations.get(qid, "请结合对应知识点与参考选项内容理解本题核心概念。")
            items.append(
                question(
                    "single_choice",
                    mod_i,
                    "easy",
                    stem,
                    ans_letter,
                    exp,
                    tags,
                    f"课程原题 #{qid}",
                    opts,
                )
            )
        else:
            kind = "coding" if qid in coding_ids else ("calculation" if qid in calc_ids else "short_answer")
            diff = "hard" if qid in {"4-8", "4-9", "5-13"} else ("medium" if kind == "calculation" else "easy")
            # Clean leading `- **标准答案**：` etc. into neat Markdown
            clean_ans = re.sub(
                r"^- \*\*(标准答案|分步解答|标准解答|答案)\*\*[：:][ \t]*",
                "",
                rest_after_stem,
                count=1,
                flags=re.MULTILINE,
            )
            clean_ans = textwrap.dedent(clean_ans).strip()
            items.append(
                question(
                    kind,
                    mod_i,
                    diff,
                    raw_stem,
                    clean_ans,
                    clean_ans,
                    tags,
                    f"课程原题 #{qid}",
                )
            )

    return items


def dedupe_questions(items: list[dict]) -> list[dict]:
    seen = set()
    unique = []
    for item in items:
        norm_stem = re.sub(r"\s+", " ", unicodedata.normalize("NFKC", item["stem"])).strip().lower()
        key = (item["type"], norm_stem)
        if key in seen:
            continue
        seen.add(key)
        unique.append(item)
    return unique


def validate(items: list[dict], knowledge_map: dict) -> None:
    assert len(items) >= 120, f"Expected >= 120 questions, got {len(items)}"
    for item in items:
        assert item["stem"].strip(), f"Empty stem in {item['source']}"
        assert item["answer"].strip(), f"Empty answer in {item['source']}"
        assert item["knowledge_points"], f"Empty KPs in {item['source']}"
        for kp in item["knowledge_points"]:
            assert kp in knowledge_map, f"Unknown KP {kp} in {item['source']}"
        if item["type"] == "single_choice":
            opts = item.get("options") or []
            assert [o["key"] for o in opts] == ["A", "B", "C", "D"], f"Bad options in {item['source']}"
            assert all(o["text"].strip() for o in opts), f"Empty option text in {item['source']}"
            assert item["answer"] in {"A", "B", "C", "D"}, f"Bad answer in {item['source']}"
            assert item["explanation"].strip(), f"Empty explanation in {item['source']}"


def main() -> None:
    parser = argparse.ArgumentParser(description="Import OS review documents into courses/operating_system")
    parser.add_argument("--source", type=Path, default=SOURCE_DIR)
    parser.add_argument("--dest", type=Path, default=DESTINATION)
    args = parser.parse_args()

    src: Path = args.source
    dst: Path = args.dest
    (dst / "materials").mkdir(parents=True, exist_ok=True)
    (dst / "questions").mkdir(parents=True, exist_ok=True)

    # 1. course.json
    (dst / "course.json").write_text(json.dumps(COURSE, ensure_ascii=False, indent=2), encoding="utf-8")

    # 2. Copy materials
    (dst / "materials" / DOCS[0]).write_text(
        (src / SOURCE_FILES[0]).read_text(encoding="utf-8-sig"), encoding="utf-8"
    )
    (dst / "materials" / DOCS[1]).write_text(
        (src / SOURCE_FILES[2]).read_text(encoding="utf-8-sig"), encoding="utf-8"
    )

    # 3. knowledge_map.json
    code_to_name, knowledge_map = make_knowledge_map()
    (dst / "knowledge_map.json").write_text(
        json.dumps(knowledge_map, ensure_ascii=False, indent=2), encoding="utf-8"
    )

    # 4. Parse all 3 question sources
    high_items = parse_high_freq((src / SOURCE_FILES[3]).read_text(encoding="utf-8-sig"), code_to_name)
    mock_items = parse_mock_exam((src / SOURCE_FILES[1]).read_text(encoding="utf-8-sig"), code_to_name)
    course_items = parse_course_original((src / SOURCE_FILES[2]).read_text(encoding="utf-8-sig"), code_to_name)

    all_items = dedupe_questions([*high_items, *mock_items, *course_items])
    validate(all_items, knowledge_map)

    by_type: dict[str, list[dict]] = {k: [] for k in BANKS}
    for item in all_items:
        by_type[item["type"]].append(item)

    for q_type, filename in BANKS.items():
        payload = {"type": q_type, "questions": by_type[q_type]}
        (dst / "questions" / filename).write_text(
            json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8"
        )

    counts = Counter(item["type"] for item in all_items)
    print(f"Successfully imported OS course into {dst}")
    print(f"Knowledge map entries: {len(knowledge_map)}")
    for q_type, filename in BANKS.items():
        print(f"  {filename:20s}: {counts[q_type]} questions")
    print(f"Total unique questions: {len(all_items)}")


if __name__ == "__main__":
    main()
