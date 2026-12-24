# 局域网移动端自适应 WebUI 刷题与复习系统 —— 整体设计方案与开发计划 (`plan.md`)

> **工作区**：`C:\Users\17189\PycharmProjects\DoSomeTest`  
> **运行环境**：Python 3.11.9 (`.venv`)  
> **定位**：面向多课程、支持局域网移动端碎片时间刷题、资料沉浸式阅读、知识点正则溯源跳转与错题可视化的现代化扁平风格本地 WebUI 系统。

---

## 1. 核心目标与设计原则

1. **碎片时间极致友好（Mobile-First + LAN Ready）**：
   - 后端默认监听 `0.0.0.0:8000` 开放至局域网，启动自动输出局域网 IP 与访问二维码，手机扫码即可秒开刷题。
   - 移动端优先交互：单题专注视图、大号拇指热区、iOS/Android 安全区适配（`env(safe-area-inset-bottom)`）、左右手势切题、断点续做（锁屏或切后台不丢进度）。
2. **多课程可扩展与内容哈希治理**：
   - 所有课程均以纯文件（`.json` / `.md`）存放在 `courses/<course_id>/` 下，支持新增课程、增补题目、追加资料后一键热重载生效。
   - 引入基于 `SHA-256` 的稳定内容哈希（题目哈希 `q_hash`、资料哈希 `doc_hash`、知识点哈希 `kp_hash`），实现去重、增量索引、顺序无关的历史记录绑定与精准错题追踪。
3. **答案解析与复习资料闭环联动**：
   - 答题锁定后即时展示答案与解析；解析中的知识点自动高亮（胶囊标签 + 正文正则内联高亮）。
   - 点击任意高亮知识点，弹出新页面（独立标签页）展示该知识点在当前课程复习资料中的精准切片片段（支持 Markdown + LaTeX 数学公式 + 代码高亮），并可一键定位到完整资料对应章节。
4. **现代化、高级、扁平视觉美学**：
   - 借鉴 Swiss / Linear / Apple Editorial 的现代扁平极简美学：低饱和度中性灰底 + 高对比度纯白/深墨卡片 + 细 hairline 边框 + 克制的主强调色（可随课程主题色动态切换）+ 丝滑的微交互动效（卡片入场、选项状态反馈、进度条与图表动画），支持浅色/深色模式一键切换。
5. **零前端构建负担 & 局域网离线秒开**：
   - 后端采用 `FastAPI + Uvicorn + SQLite`，前端采用原生 ES Modules + 本地化静态依赖（`marked`、`KaTeX`、`highlight.js`、`Chart.js`、`DOMPurify` 全部本地托管在 `static/vendor/`），手机连局域网无需公网 CDN 即可毫秒级加载。

---

## 2. 技术栈选型

| 层级 | 选型 | 选择理由 |
| :--- | :--- | :--- |
| **Web 框架** | **FastAPI** + **Uvicorn** | 高性能异步框架、Pydantic 强校验、天然支持 `0.0.0.0` 局域网开放与 OpenAPI 文档 |
| **持久化存储** | **SQLite**（Python 内置 `sqlite3`） | 零配置单文件存储（`data/study_records.db`），可靠保存会话进度、逐题作答、错题本、收藏与统计 |
| **内容仓库** | **文件系统（`courses/`）** | `.json` 存结构化题库、`.md` 存复习资料，人类可读、易版本管理、极易扩充 |
| **前端架构** | **原生 HTML5 + CSS3 + ES Modules** | 无需 Node.js 编译链，直接由 FastAPI 托管；极致轻量，响应式适配手机/平板/PC |
| **文档与公式渲染** | **Marked.js + KaTeX + Highlight.js + DOMPurify** | 完美渲染 GFM 表格、操作系统计算公式（LaTeX）、PV 伪代码高亮，并确保 XSS 安全 |
| **数据可视化** | **Chart.js** | 轻量美观的环形图/横向柱状图/雷达图，支持移动端触摸高亮与点击图元下钻知识点 |

---

## 3. 项目目录架构规划

```text
C:\Users\17189\PycharmProjects\DoSomeTest\
├── run.py                          # 一键启动脚本（探测局域网 IP + 终端二维码 + 启动 Uvicorn）
├── requirements.txt                # Python 依赖清单
├── plan.md                         # 本方案与开发计划文档
├── README.md                       # 项目说明、使用手册与扩充规范
├── app/
│   ├── __init__.py
│   ├── main.py                     # FastAPI 实例、路由挂载、静态文件托管、启动索引初始化
│   ├── config.py                   # 全局配置（目录路径、监听端口、局域网 IP 探测）
│   ├── db.py                       # SQLite 初始化、表结构迁移与连接管理
│   ├── models/
│   │   ├── course.py               # 课程、资料元数据、题库统计模型
│   │   ├── question.py             # 题目、选项、作答提交、自评与判分模型
│   │   └── session.py              # 练习会话、报告统计、错误知识点聚合模型
│   ├── services/
│   │   ├── hash_utils.py           # SHA-256 规范化内容哈希（q_hash / doc_hash / kp_hash）
│   │   ├── course_loader.py        # 扫描 courses/、校验 schema、增量构建内存与磁盘缓存、热重载
│   │   ├── knowledge_index.py      # 知识点三层检索与正则高亮引擎（显式映射 + 标题树 + 正文切片）
│   │   ├── quiz_engine.py          # 组卷引擎（随机/自定义配额/错题优先/乱序/锁定校验）
│   │   └── stats_service.py        # 会话得分统计、错误知识点占比计算、错题本与长期趋势
│   └── routers/
│       ├── system.py               # 健康检查、局域网地址/二维码数据、热重载接口
│       ├── courses.py              # 课程列表、课程详情、题型统计
│       ├── materials.py            # 资料列表、Markdown 原文获取、章节目录提取
│       ├── knowledge.py            # 知识点切片查询、关联题目与资料定位接口
│       ├── quiz.py                 # 创建练习会话、获取单题、提交并锁定作答、完成结算报告
│       └── records.py              # 历史练习记录、错题本、收藏夹、总体学习统计
├── courses/                        # 【可扩展课程总目录】
│   └── operating_system/           # 首期内置示例课程：操作系统
│       ├── course.json             # 课程元信息
│       ├── knowledge_map.json      # 知识点别名与正则索引配置（可选，缺省自动从题库与标题构建）
│       ├── materials/              # 复习资料（.md）
│       │   ├── 01_操作系统复习知识点.md
│       │   └── 02_练习题精讲与专题复习.md
│       └── questions/              # 题库目录（支持多个 .json 自动聚合）
│           ├── choice_bank.json    # 单选题库
│           ├── short_answer.json   # 简答与分析题库
│           ├── calculation.json    # 综合计算题库
│           └── pv_coding.json      # PV 同步互斥编程题库
├── data/                           # 运行时数据目录（与 courses 分离，避免污染题库）
│   ├── study_records.db            # SQLite 历史记录与错题本数据库
│   └── index_cache.json            # 基于文件哈希的索引缓存
├── scripts/
│   └── import_os_materials.py      # 一次性/可重复导入脚本：将现有 4 份操作系统复习 MD 转为标准课程数据
└── static/                         # WebUI 前端资源
    ├── index.html                  # 主界面（SPA）
    ├── knowledge.html              # 知识点资料切片独立新页面（点击高亮知识点弹出）
    ├── css/
    │   ├── tokens.css              # 设计系统 Token（浅/深色、字号、圆角、阴影、动效曲线）
    │   ├── layout.css              # 移动端底部栏 + 桌面端侧栏/居中容器布局
    │   └── components.css          # 扁平卡片、选项交互、答题卡抽屉、Markdown/KaTeX 排版
    ├── js/
    │   ├── api.js                  # 统一 Fetch API 客户端
    │   ├── store.js                # 全局状态 + 本地缓存（断点续做、主题、当前课程）
    │   ├── markdown.js             # Markdown + KaTeX + 代码高亮 + 知识点正则高亮渲染器
    │   ├── home.js                 # 主菜单（课程切换、快捷随机练习、自定义练习配置面板）
    │   ├── quiz.js                 # 单题刷题页（锁定判分、自评、手势/快捷键、答题卡）
    │   ├── report.js               # 结算与数据可视化报告（得分、错误知识点占比图、错题复盘）
    │   ├── reader.js               # 资料阅读页（文件列表、MD 渲染、目录 TOC、锚点跳转、页内搜索）
    │   ├── knowledge_page.js       # knowledge.html 独立知识点片段页脚本
    │   └── app.js                  # 路由调度、弹窗/通知、热重载与二维码分享模态框
    └── vendor/                     # 本地化前端库（marked, katex, highlight.js, chart.js, dompurify）
```

---

## 4. 数据规范与哈希编码设计

### 4.1 稳定内容哈希（Content Hashing）策略
所有资源均通过确定性规范化（去除首尾空白、统一换行 `\n`、标准化 JSON 键序）后计算 `SHA-256`：

| 对象 | 哈希输入组成 | 格式与长度 | 核心用途 |
| :--- | :--- | :--- | :--- |
| **题目 `q_hash`** | `course_id \| type \| norm(stem) \| norm(options)` | `q_` + 12位 hex（全哈希同时留存） | ① 自动去重；② 调整文件位置/顺序后历史错题记录不丢失；③ 作为作答锁定与错题本主键 |
| **资料 `doc_hash`** | `relative_path \| file_bytes` | `d_` + 12位 hex | ① 增量缓存校验（未改动不重建索引）；② 追踪资料修订版本 |
| **知识点 `kp_hash`** | `course_id \| norm_lower(kp_name)` | `k_` + 10位 hex | ① 跨题型错误知识点聚合；② 知识点弹窗页稳定 URL 参数 |

> 若题目 JSON 中未手写 `id`，加载器自动使用 `q_hash` 作为稳定唯一 ID；若人工指定了 `custom_id`（如 `OS-MCQ-001`），则同时保留 `custom_id`（供展示）与 `q_hash`（供底层绑定与去重）。

### 4.2 `course.json` 元数据格式
```json
{
  "id": "operating_system",
  "name": "操作系统",
  "short_name": "OS",
  "description": "进程管理、线程与IPC、处理机调度、同步死锁、内存虚存、I/O与磁盘调度",
  "accent_color": "#2563EB",
  "icon": "cpu",
  "version": "1.0.0",
  "tags": ["计算机专业课", "408核心", "期末复习"]
}
```

### 4.3 题库 `.json` 统一结构（支持任意扩充）
每个题库 JSON 文件包含一个 `questions` 数组（或直接为题目数组），支持 5 种标准题型：`single_choice`（单选）、`multiple_choice`（多选）、`short_answer`（简答/分析）、`calculation`（计算）、`coding`（伪代码/PV 编程）：

```json
{
  "module": "内存管理与虚拟存储",
  "questions": [
    {
      "type": "single_choice",
      "module": "内存管理与虚拟存储",
      "difficulty": "medium",
      "stem": "某分页系统配有快表（TLB），访问快表需 `20ns`，访问内存需 `100ns`，快表命中率为 `90%`。按串行查找计算，系统有效访问时间（EAT）为（ ）",
      "options": [
        { "key": "A", "text": "110ns" },
        { "key": "B", "text": "128ns" },
        { "key": "C", "text": "130ns" },
        { "key": "D", "text": "140ns" }
      ],
      "answer": "C",
      "explanation": "串行查询下，有效访问时间 $\\text{EAT} = 0.9\\times(20+100) + 0.1\\times(20+200) = 130\\,\\text{ns}$。快表（TLB）用于降低地址变换的时间开销。",
      "knowledge_points": ["快表(TLB)", "有效访问时间(EAT)", "基本分页"],
      "source": "高频选择题集 #44"
    }
  ]
}
```

- **主观题（`short_answer` / `calculation` / `coding`）**：无 `options` 字段，`answer` 为标准答案 Markdown（支持表格、LaTeX、代码块），`key_points` 可选列出踩分要点，供用户提交后对照自评。

### 4.4 `knowledge_map.json`（可选增强配置）
允许为高频同义词/缩写配置更精准的正则召回规则与指定优先资料章节：
```json
{
  "快表(TLB)": {
    "aliases": ["TLB", "快表", "联想寄存器"],
    "regex": "快表|TLB|联想寄存器",
    "preferred_docs": ["01_操作系统复习知识点.md"]
  },
  "银行家算法": {
    "aliases": ["银行家", "安全序列", "安全性检查"],
    "regex": "银行家算法|安全序列|安全性(检查|检验)"
  }
}
```
> 若新课程没有手写 `knowledge_map.json`，系统会自动基于题库 `knowledge_points` 与资料 Markdown 标题自动生成默认正则规则，做到**零配置开箱即用**。

---

## 5. 核心功能模块详细设计

### 5.1 主菜单与全局导航
- **顶部栏（桌面）/ 顶部精简栏 + 底部 Tab 栏（移动端）**：
  - **课程切换器**：一键切换 `courses/` 下所有课程，展示当前课程名称、题库总数、资料数、综合正确率。
  - **四大核心入口**：
    1. **随机练习**：一键即刷，提供快捷题量胶囊（`5题 / 10题 / 15题 / 20题`），全题型随机抽取打乱。
    2. **自定义练习**：
       - **题型多选 + 数量配额**：勾选任意题型（如仅勾选“选择题”碎片速刷，或勾选“计算题 + PV 编程题”深度演练），每个已勾选题型提供滑块 + 预设快捷值（`5 / 10 / 15 / 全部`），实时显示该题型库存上限与本次总题数。
       - **进阶筛选（可折叠）**：按章节模块筛选、抽题策略（全部随机 / 优先未做 / 仅刷错题 / 优先薄弱知识点）、是否打乱选择题选项顺序。
    3. **资料阅读**：罗列当前课程 `materials/` 下全部 `.md` 文档（卡片展示标题、章节数、预计阅读时长、上次阅读进度）；点击进入沉浸式 Markdown 阅读器，支持 KaTeX 公式、GFM 表格、代码高亮、可折叠 TOC 目录导航、页内关键字查找、字号缩放。
    4. **学习档案（错题本 & 统计）** *(增强模块)*：汇总历史刷题记录、一键重刷错题本、查看全课程长期知识点薄弱排行。
  - **局域网同步与快捷工具**：顶栏提供“🔄 热重载刷新”按钮（新添资料/题目无需重启）与“📱 手机扫码”按钮（弹窗显示局域网 URL + 二维码）。

### 5.2 单题沉浸式刷题引擎（状态机与防改锁定）
- **严格单题展示**：一次只渲染一道题，顶部显示细腻进度条与 `当前题号 / 总题数`。
- **随机打乱机制**：
  - 每次创建练习会话，在后端对抽出的题单执行 Fisher-Yates 洗牌；
  - 若开启“选项乱序”，选择题选项也随机重排并自动映射 `A/B/C/D`，后端保存映射表以确保判分与历史回显一致。
- **作答即锁定规则（不可修改结果）**：
  - **客观题（单选/多选）**：支持两种交互偏好——“点击直接提交”（极速刷题）或“选中后点确认提交”（防移动端误触）；一旦提交，后端立即判分并写入 SQLite，前端将本题切换为 `LOCKED` 状态，禁用全部选项按钮，高亮正确选项（绿）与误选项（红），平滑展开答案解析。
  - **主观题（简答/计算/编程）**：提供可选的笔记/草稿文本框（手机上也可不打字、在纸上算完直接点“核对参考答案”）；点击后展示参考答案、分步解析与踩分点，由用户点选三档自评（`完全掌握 100%` / `部分正确 50%` / `未掌握 0%`）；选定自评后立即 `LOCKED`，不允许二次修改，并实时计入本次得分与错误知识点统计。
- **自由翻阅与答题卡**：
  - 底部固定 `上一题` / `答题卡` / `下一题`（最后一题变为 `交卷并查看报告`）；
  - 切回已作答的上一题时，以**锁定只读态**完整呈现当时所选、正确答案与解析；未作答题可先跳过，待后续从答题卡补做，但任何**已作答题均不可修改**。
  - 移动端支持左右滑动（Swipe）翻题；PC 端支持 `← / →` 翻题、`1-4` 快捷选答案、`Enter` 下一题。

### 5.3 答案知识点高亮与新页面正则切片溯源
1. **解析区双重知识点交互**：
   - **知识点标签栏**：题目关联的 `knowledge_points` 渲染为带 `#` 图标的扁平高亮胶囊，一目了然。
   - **正文内联正则高亮**：解析 Markdown 渲染完成后，利用当前课程的知识点正则词典（跳过 `<code>`、`<pre>`、`.katex` 节点防止破坏代码与公式！）将正文中的知识点关键词包裹为 `<a class="kp-highlight" data-kp="...">` 高亮元素。
2. **点击弹出新页面（`knowledge.html`）**：
   - 使用 `window.open('/knowledge.html?course=...&kp=...', '_blank')` 弹出独立新页面（移动端为新标签页，顶部带“关闭返回刷题”按钮）。
   - **后端三级智能召回算法（`knowledge_index.py`）**：
     - **Step 1（解析 Markdown 标题树）**：将课程下所有 `.md` 按 `# / ## / ### / ####` 拆分为带层级面包屑与行号的语义块（Section）；
     - **Step 2（多级匹配与打分）**：
       1. 优先匹配 `knowledge_map.json` 中定义的别名/正则，命中小节标题的权重最高（展示完整小节内容）；
       2. 次优对正文段落执行不区分大小写的正则匹配，提取命中段落及其前后上下文段落，自动高亮匹配关键词；
       3. 按相关性得分降序返回 Top-K 资料片段（含来源文件名、章节面包屑、高亮片段、精确锚点 ID）。
     - **Step 3（新页面呈现与延伸）**：新页面对每个命中片段做完整 Markdown + KaTeX 渲染，标注来源文档与章节路径，并提供“在完整资料中打开此章节”按钮，方便需要深度学习时一键展开全文。

### 5.4 结算报告与数据可视化
完成全部题目（或提前交卷）后，进入结算统计页：
1. **核心成绩总览卡**：百分制/原始总分、正确率环形进度动效、正确/半对/错误/未答题数、总用时与平均每题耗时。
2. **可视化图表区（Chart.js 响应式自适应）**：
   - **图 1：本次作答错误知识点占比（环形图 + 排序横向进度条）** —— 统计本次所有答错（或未掌握/部分正确）题目涉及的知识点频次与百分比占比；**每个知识点条均可直接点击弹出资料片段复习**！
   - **图 2：各题型得分率对比图（柱状图）** —— 直观对比单选、简答、计算、PV 编程的得分表现。
   - **图 3：各章节模块正确率分布（横向条形图）** —— 快速识别薄弱章节。
3. **快捷闭环操作**：
   - `一键重练本次错题`（立即生成仅含本次错题的新会话）；
   - `展开本次错题详析`（快速回看所有错题及高亮知识点）；
   - `返回主菜单`。

---

## 6. 数据库表设计（SQLite：`data/study_records.db`）

1. **`quiz_sessions`**（练习会话表）
   - `session_id` (PK), `course_id`, `mode` (`random`/`custom`/`mistakes`), `config_json`, `question_hashes_json`, `option_orders_json`, `status` (`in_progress`/`completed`), `total_questions`, `score`, `max_score`, `started_at`, `completed_at`, `duration_sec`
2. **`session_answers`**（逐题作答锁定表）
   - `id` (PK), `session_id` (FK), `q_hash`, `q_type`, `user_answer_json`, `is_correct` (`1`/`0.5`/`0`), `earned_score`, `max_score`, `knowledge_points_json`, `locked` (`1`), `answered_at`, `time_spent_sec`
   - 联合唯一索引 `(session_id, q_hash)`，从数据库层强制保证**一旦作答锁定无法修改**！
3. **`question_stats`**（跨会话题目熟练度与错题本表）
   - `course_id`, `q_hash` (复合主键), `attempts`, `correct_count`, `wrong_count`, `last_result`, `is_bookmarked`, `in_mistake_book`, `last_practiced_at`
4. **`reading_progress`**（资料阅读进度表）
   - `course_id`, `doc_hash`, `doc_path`, `scroll_ratio`, `last_heading_id`, `updated_at`

---

## 7. API 接口契约一览

| 方法 | 路径 | 功能说明 |
| :--- | :--- | :--- |
| `GET` | `/api/system/info` | 获取本机局域网访问 URL、端口号、二维码 SVG/DataURL、服务状态 |
| `POST` | `/api/system/reload` | 触发热重载：重新扫描 `courses/` 目录并增量更新哈希与知识点索引 |
| `GET` | `/api/courses` | 获取全部课程列表及题库统计、资料数量、整体掌握度 |
| `GET` | `/api/courses/{course_id}/summary` | 获取单课程各题型库存、各模块分布、错题数、历史统计 |
| `GET` | `/api/courses/{course_id}/materials` | 获取课程下全部复习资料列表（含 doc_hash、目录、阅读进度） |
| `GET` | `/api/courses/{course_id}/materials/{doc_hash}` | 获取指定 Markdown 资料全文、TOC 目录树及元数据 |
| `GET` | `/api/courses/{course_id}/knowledge/search` | 按知识点名/正则查询匹配的资料片段切片（供 `knowledge.html` 调用） |
| `POST` | `/api/quiz/sessions` | 创建新练习会话（随机/自定义配额/错题重练），返回打乱后的题目元数据 |
| `GET` | `/api/quiz/sessions/{session_id}` | 恢复会话状态（支持断点续做，已锁定的题附带答案解析，未答的题隐藏答案） |
| `POST` | `/api/quiz/sessions/{session_id}/answer` | 提交单题作答或主观题自评，后端校验防篡改锁定并返回答案、解析与高亮知识点 |
| `POST` | `/api/quiz/sessions/{session_id}/finish` | 结束练习并生成得分统计与可视化聚合报告 |
| `GET` | `/api/quiz/sessions/{session_id}/report` | 获取已完成会话的完整统计报告（含错误知识点占比数据） |
| `GET` | `/api/courses/{course_id}/mistakes` | 获取错题本列表与薄弱知识点汇总 |
| `POST` | `/api/courses/{course_id}/bookmark` | 切换题目收藏/移出错题本状态 |

---

## 8. UI/UX 视觉与动效规格

- **视觉风格**：现代扁平极简（Modern Flat Editorial），拒绝花哨渐变与厚重立体拟物；使用干净的色彩层级（浅色模式底色 `#F7F8FA`、卡片 `#FFFFFF`、细边框 `1px solid #E5E7EB`；深色模式底色 `#0F1117`、卡片 `#181B23`、细边框 `#272B36`）。
- **字体排印**：正文 `Inter / PingFang SC / Microsoft YaHei` 无衬线清晰层级，代码与十六进制地址使用 `JetBrains Mono / Consolas`，数学公式统一由 KaTeX 矢量排版。
- **交互动效（克制而细腻）**：
  - 切题过渡：轻微水平位移动效（`200ms cubic-bezier(0.22, 1, 0.36, 1)`）；
  - 选项点击反馈：轻缩放微压感（`scale(0.985)`），判对呈现清脆绿框徽标，判错呈现温和左右轻抖（`shake 260ms`）；
  - 解析展开：平滑高度淡入（`fadeSlideUp 220ms`）；
  - 知识点高亮词：柔和浅蓝/琥珀底色 + 虚线下划线，hover/点击时平滑强调，引导用户点击溯源。
- **移动端专项适配**：
  - 断点 `< 768px` 自动启用底部固定导航栏与单列卡片流；
  - 表格与长 LaTeX 公式包裹横向可滚动容器（`overflow-x: auto`），绝不撑破手机屏幕宽度；
  - 按钮高度 $\ge 44\text{px}$，符合人体工学单手拇指操作。

---

## 9. 分阶段实施路线图

| 阶段 | 核心交付物 | 验证标准 |
| :--- | :--- | :--- |
| **Phase 1：工程骨架与数据导入** | 安装 FastAPI/Uvicorn 依赖；搭好目录结构；编写 `hash_utils.py`、`db.py`、`course_loader.py` 及 `scripts/import_os_materials.py`，将现有 4 份操作系统复习 MD 与题库导入 `courses/operating_system/` | 运行导入脚本无报错；加载器成功扫描课程、生成全部 `q_hash`/`doc_hash` 并落盘缓存 |
| **Phase 2：后端核心引擎与 API** | 实现 `knowledge_index.py`（三级正则切片引擎）、`quiz_engine.py`（组卷、打乱、锁定防修改）、`stats_service.py`（统计与错题可视化数据）及全部 REST 路由 | 接口单测通过：重复提交同题被拒绝（锁定生效）；自定义配额精确抽题；知识点正则精准返回资料片段 |
| **Phase 3：前端静态依赖与现代扁平 UI** | 本地化 `vendor/` 库；实现浅/深色主题系统、主菜单（课程切换/随机/自定义/资料阅读/学习档案）、沉浸式刷题页、答题卡与结算图表页 | 桌面端与移动端（375px 模拟视图）排版无溢出，表格/公式/代码完美渲染，动效流畅 |
| **Phase 4：知识点高亮弹窗与资料阅读器** | 完成解析正文安全正则高亮插件、`knowledge.html` 独立弹窗页、完整 Markdown 资料阅读器（TOC 跳转 + 页内搜索 + 进度记忆） | 点击解析内任意高亮知识点可弹出新页展示精准资料切片，并可跳回全文对应章节 |
| **Phase 5：局域网联调与端到端验收** | 完成 `run.py`（自动探测局域网 IP + 二维码）、热重载测试、全流程自动化测试与真实浏览器检查（桌面+移动端视口） | 局域网地址可访问；完整跑通“选课 → 自定义刷题 → 锁定查看解析 → 弹新页看知识点 → 交卷看错误知识点占比图 → 资料阅读”闭环 |

---

## 10. 未来可平滑演进的扩展点

- **更多题型**：填空题、判断题、一题多问复合大题只需扩展 `type` 与前端对应渲染器。
- **艾宾浩斯间隔复习（SM-2）**：利用已有的 `question_stats` 与 `q_hash`，可随时接入间隔重复推荐算法。
- **AI 错题诊断导出**：一键导出本次作答的错题 JSON（含 `q_hash` 与错误知识点分布），便于交给大模型生成针对性补弱专题。
- **多用户/多设备区分**：后续若需多人共用同一局域网服务，只需在 `quiz_sessions` 表加 `user_id` 字段即可无缝升级。
