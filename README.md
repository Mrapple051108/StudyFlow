# StudyFlow · 局域网移动端自适应 WebUI 刷题与复习系统

<p align="center">
  <strong>一款基于 Python (FastAPI + SQLite) 与现代扁平 WebUI 构建的本地 / 局域网多课程刷题与复习平台</strong><br/>
  支持 Windows 单文件 EXE 双击开箱即用 · 自动弹出终端与浏览器 · 手机扫码局域网碎片刷题 · GitHub 风格打卡热力图 · 知识点正则高亮溯源 · AI Agent 友好 CLI
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Python-3.11+-2563EB?style=flat-square&logo=python&logoColor=white" alt="Python 3.11+"/>
  <img src="https://img.shields.io/badge/FastAPI-WebUI-059669?style=flat-square&logo=fastapi&logoColor=white" alt="FastAPI"/>
  <img src="https://img.shields.io/badge/SQLite-Local%20First-334155?style=flat-square&logo=sqlite&logoColor=white" alt="SQLite"/>
  <img src="https://img.shields.io/badge/Windows-StudyFlow.exe-111827?style=flat-square&logo=windows&logoColor=white" alt="Windows EXE"/>
  <img src="https://img.shields.io/badge/Mobile-Responsive%20LAN-10B981?style=flat-square" alt="Mobile LAN"/>
</p>

---

## 界面实拍预览

### 桌面端体验（浅色 / 深色双主题自适应）

| 主页概览 · 今日打卡激励条 · 随机与自定义练习 | 成长档案 · GitHub 风格年度刷题热力图 · 三层成就中心 |
| :---: | :---: |
| ![桌面端主页浅色](docs/screenshots/desktop-home-light.png) | ![桌面端打卡热力图与成就深色](docs/screenshots/desktop-records-dark.png) |

| 练习结算报告 · 错误知识点占比环形图与可视化 | 沉浸式资料阅读器 · 左侧目录 TOC · 表格与 KaTeX 公式 |
| :---: | :---: |
| ![桌面端结算报告深色](docs/screenshots/desktop-report-dark.png) | ![桌面端资料阅读器浅色](docs/screenshots/desktop-reader-light.png) |

<p align="center">
  <strong>答案解析知识点正则高亮 → 点击弹出独立资料切片新页面（面包屑 + 关键词琥珀高亮 + 一键定位原文）</strong><br/>
  <img src="docs/screenshots/desktop-knowledge-popup.png" alt="知识点资料切片新页面" width="88%"/>
</p>

### 移动端适配（390×844 手机端局域网直连实拍）

| 移动端主页与激励条 | 移动端刷题热力图与成就分栏 | 移动端错题解析与知识点高亮 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/mobile-home-dark.png" alt="移动端主页" width="260"/> | <img src="docs/screenshots/mobile-records-dark.png" alt="移动端热力图与成就" width="260"/> | <img src="docs/screenshots/mobile-review-light.png" alt="移动端解析与知识点" width="260"/> |

---

## 核心特性

- **开箱即用 Windows 独立版（`StudyFlow.exe`）**
  - 前往 [Releases](https://github.com/Mrapple051108/StudyFlow/releases) 下载单个 `StudyFlow.exe`，**无需安装 Python 或任何依赖**。
  - 双击运行自动弹出终端（显示本机地址、局域网地址与 ASCII 二维码）、自动探测空闲端口并**自动唤起默认浏览器**打开 WebUI。
  - 首次运行自动在 EXE 同级目录释放内置示例课程 `courses/operating_system/`（含 **169 道操作系统题目** 与 **2 篇完整讲义**）及独立持久化数据库 `data/study_records.db`。
- **局域网直连 + 移动端碎片时间专项适配**
  - 默认监听 `0.0.0.0:8000`，手机连入同一 Wi-Fi 扫描终端或页面右上角二维码即可随时刷题。
  - 底部安全区适配、大号拇指热区、刷题左右手势切题、表格与超长 KaTeX 公式原地横向滚动、锁屏/切后台自动断点续做。
  - `Marked.js`、`KaTeX`（含全部 20 个矢量字体）、`Highlight.js`、`Chart.js`、`DOMPurify` 全部**本地化静态托管**，局域网离线环境也能毫秒级渲染公式、表格与代码。
- **灵活刷题与防篡改锁定机制**
  - **随机练习**：支持「全部题型」或「仅选择题（单选 + 多选）」一键极速开刷，题序与选项均可随机洗牌。
  - **自定义练习**：自由勾选 `单选题 / 多选题 / 简答与分析 / 综合计算 / PV编程` 并为各题型独立设置抽题配额，支持按章节、未做优先、仅刷错题、薄弱优先组卷。
  - **单题专注 + 严格锁定**：一次仅显示一题，支持上一题/下一题与答题卡；客观题提交即锁定判分，主观/计算/编程题查看参考答案后三档自评锁定（SQLite 唯一约束 + 前端只读态双重防修改）。
- **答案知识点高亮 + 新页面正则切片溯源**
  - 解析中同时展示可点击知识点胶囊与安全 DOM 正文正则内联高亮（自动跳过代码块与 KaTeX 公式）。
  - 点击任意高亮知识点直接弹出独立新页（`knowledge.html`），通过“别名映射 → Markdown 标题树语义块 → 正文上下文切片”三级引擎召回精准资料片段，并支持一键定位到完整资料对应章节。
- **GitHub 风格刷题打卡热力图 + 三层成就与多课程可视化**
  - **年度刷题打卡热力图**：按本地时区记录每日活跃度，完成任意练习即可点亮绿格，刷得越多越绿；支持年份切换、悬停/点击查看当日详情与自定义每日目标（`10 / 20 / 30 / 50 题`）。
  - **三层成就与挑战中心**：包含**日常挑战**（每日 00:00 自动刷新 + 支持手动「换一批」）、**每周挑战**（每周一 00:00 自动刷新 + 支持手动「换一批」）和 **12 枚阶段里程碑勋章** + 成长等级 XP 体系。
  - **多维可视化**：完卷错误知识点占比环形图与排序条、近 14 天刷题量与正确率双轴趋势图、跨课程与分章节掌握度对比图。
- **文件化多课程 + SHA-256 内容哈希 + AI Agent 友好 CLI**
  - 每门课程存放在 `courses/<course_id>/` 下（`.md` 资料 + `.json` 题库），自动基于内容计算稳定 `SHA-256` 哈希实现去重、增量索引与页面一键热重载。
  - 内置 `cli.py` / `studyflow.cmd`（以及 `StudyFlow.exe cli ...`），全部命令支持 `--json` 输出，方便用户或其他 AI Agent 自动定位路径、读取 Schema、脚手架建课与校验题库。

---

## 快速开始

### 方式一：下载独立 EXE 双击即用（推荐 Windows 用户）

1. 前往本仓库 [**Releases 页面**](https://github.com/Mrapple051108/StudyFlow/releases) 下载最新版 `StudyFlow.exe`。
2. 将 `StudyFlow.exe` 放到任意独立文件夹（例如 `D:\StudyFlow\StudyFlow.exe`），**双击运行**。
3. 程序将自动：
   - 弹出终端窗口并显示本机地址、局域网地址及扫码二维码；
   - 首次运行时自动在同目录生成可编辑的 `courses/`（内置操作系统 169 题与讲义）与 `data/` 目录；
   - 自动唤起默认浏览器访问 `http://127.0.0.1:8000`。
4. 手机连接同一 Wi-Fi，扫描终端或页面右上角的二维码即可在手机浏览器中随时刷题。

> **Windows 防火墙提示**：首次用手机通过局域网访问时，如弹出 Windows Defender 防火墙提示，请勾选允许“专用网络”访问，或放行 TCP `8000` 端口。

### 方式二：从源码运行（Python 3.11+）

```powershell
git clone https://github.com/Mrapple051108/StudyFlow.git
cd StudyFlow

python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt

# 启动服务（自动弹出浏览器并监听局域网 0.0.0.0:8000）
.\.venv\Scripts\python.exe run.py
```

常用启动参数：
```powershell
.\.venv\Scripts\python.exe run.py --port 8080          # 指定端口
.\.venv\Scripts\python.exe run.py --no-browser         # 仅启动服务，不自动打开浏览器
.\.venv\Scripts\python.exe run.py --reload             # 开发热重载模式
```

### 方式三：自行编译打包为单文件 `StudyFlow.exe`

```powershell
.\.venv\Scripts\python.exe -m pip install pyinstaller
.\.venv\Scripts\python.exe build_exe.py
# 生成文件位于 dist/StudyFlow.exe
```

---

## CLI 与 AI Agent 自动化扩充指南

无论是源码版（`.\studyflow.cmd` / `python cli.py`）还是独立 EXE 版（`StudyFlow.exe cli ...`），均内置完整命令行工具，**所有命令支持 `--json` 结构化输出**，方便你的 AI Agent 自动发现路径、生成新课程并校验题库：

```powershell
# 源码模式使用 .\studyflow.cmd（独立 EXE 模式将 .\studyflow.cmd 替换为 .\StudyFlow.exe cli）

.\studyflow.cmd info --json                      # 查看项目根、courses/ 目录、数据库、局域网地址与服务状态
.\studyflow.cmd courses --json                   # 列出全部课程路径、各题型库存、覆盖率与错题数
.\studyflow.cmd status operating_system --json   # 查看单课程题库文件、资料与知识点映射详情
.\studyflow.cmd schema                           # 输出标准 course.json / questions/*.json / knowledge_map.json 模板
.\studyflow.cmd init-course computer_network --name "计算机网络" --short-name "CN" --accent "#059669" --json
.\studyflow.cmd validate --json                  # 校验全部课程 JSON 结构、选项答案与正则表达式（退出码 0 通过）
.\studyflow.cmd stats --json                     # 查看成长等级、连胜、今日/本周挑战进度与各课程统计
```

扩充完新课程、题目或 `.md` 资料后，执行 `validate` 确认零错误，再点击 WebUI 右上角 **「刷新」**（或调用 `POST http://127.0.0.1:8000/api/system/reload`）即可热重载生效，无需重启服务。

---

## 课程目录与数据格式规范

```text
StudyFlow/
├── run.py                      # 服务启动入口（终端二维码 + 自动唤起浏览器 + 内置 CLI 入口）
├── cli.py / studyflow.cmd      # Agent 友好的 CLI 管理与校验工具
├── build_exe.py                # PyInstaller 单文件 EXE 打包脚本
├── app/                        # FastAPI 后端（路由、SQLite、SHA-256 哈希、正则索引、组卷与统计）
├── courses/                    # 【可扩展课程根目录】
│   └── operating_system/       # 内置示例课程：操作系统（169 题 + 2 篇完整讲义）
│       ├── course.json         # 课程元信息（id、名称、主题色、标签）
│       ├── knowledge_map.json  # 可选：知识点同义词与正则索引增强配置
│       ├── materials/*.md      # 复习资料（支持 GFM 表格、KaTeX 公式、代码块）
│       └── questions/*.json    # 题库文件（支持按题型或模块拆分为多个 JSON）
├── data/                       # 运行时持久化数据（SQLite 刷题记录与增量缓存，已加入 .gitignore）
├── docs/screenshots/           # README 实拍截图目录
├── static/                     # 现代扁平 WebUI（含本地化 vendor 渲染库）
└── tests/test_api.py           # 后端接口与核心逻辑 Pytest 单元测试
```

### 支持的题型标识（`type`）

| `type` 字段 | 题型名称 | 判分与锁定方式 |
| :--- | :--- | :--- |
| `single_choice` | 单选题 | 提交即自动判分锁定（支持选项洗牌与防误触确认模式） |
| `multiple_choice` | 多选题 | 复选多项后点击「提交答案」自动判分锁定 |
| `short_answer` | 简答 / 分析题 | 支持笔记草稿，查看参考答案后三档自评（100%/50%/0%）锁定 |
| `calculation` | 综合计算题 | 同上，支持公式与表格解析展示 |
| `coding` | PV / 编程题 | 同上，支持代码语法高亮参考实现 |

---

## 运行单元测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v tests/test_api.py
```

---

## 开源协议

本项目基于 [LICENSE](./LICENSE) 开源发布。
