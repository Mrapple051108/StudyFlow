# StudyFlow

<p align="center">
  <strong>多端离线优先智能刷题与资料复习系统（Windows WebUI + Android 原生 App）</strong><br/>
  Windows 单文件 EXE 双击即用 · Android 原生 Kotlin/Compose 离线刷题 · GitHub 远程课程按需同步 · GitHub 风格打卡热力图 · 知识点正则溯源 · AI Agent 友好 CLI
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Python-3.11+-2563EB?style=flat-square&logo=python&logoColor=white" alt="Python 3.11+"/>
  <img src="https://img.shields.io/badge/FastAPI-WebUI-059669?style=flat-square&logo=fastapi&logoColor=white" alt="FastAPI"/>
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin Jetpack Compose"/>
  <img src="https://img.shields.io/badge/Android-APK-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android APK"/>
  <img src="https://img.shields.io/badge/Windows-StudyFlow.exe-111827?style=flat-square&logo=windows&logoColor=white" alt="Windows EXE"/>
  <img src="https://img.shields.io/badge/SQLite%20%2F%20Room-Local%20First-334155?style=flat-square&logo=sqlite&logoColor=white" alt="SQLite / Room"/>
</p>

---

## 核心亮点

- **Android 原生客户端（[`android/`](./android/README.md)）**：基于 **Kotlin + Jetpack Compose + Room WAL** 打造的纯本地离线原生 App（R8 瘦身 Release APK 仅约 `2.58 MB`），告别局域网依赖，地铁/通勤随时开刷；与桌面版及本仓库 `courses/` 保持 **100% 题库格式与 SHA-256 哈希协议兼容**，内置离线 Markdown + KaTeX 公式渲染、知识点行内高亮与章节直达、绿/蓝双模打卡热力图、分层成就中心、按需远程同步与课程空间清理。
- **双击开箱即用（`StudyFlow.exe`）**：在 [Releases](https://github.com/Mrapple051108/StudyFlow/releases) 下载单文件可执行程序，无需安装 Python；运行后自动弹出终端（附本机/局域网地址与 ASCII 二维码）、自动避让占用端口并**自动唤起浏览器**；首启自动释放内置操作系统课程（**243 题 / 10 套题单** + 2 篇完整讲义）供体验与自由扩充。
- **远程课程按需同步 & 题型题单分层管理**：顶栏一键打开远程课程中心，仅在主动点击「检查更新」时拉取 `courses/manifest.json`，基于 SHA-256 哈希做三方比对、按需勾选更新（绝不覆盖自建题单与学习记录）；题库支持 `questions/<题型>/<题单>.json` 分层目录与自定义按题单筛题。
- **局域网直连 + 移动端碎片化体验**：默认监听 `0.0.0.0:8000`，手机连同一 Wi-Fi 扫码即刷；所有前端渲染库（`Marked`、`KaTeX` 含 20 个字体、`Highlight.js`、`Chart.js`、`DOMPurify`）全部**本地离线托管**，局域网毫秒级加载。
- **单题专注 + 严格锁定防修改**：随机练习支持「全部题型」或「仅选择题（单选+多选）」；自定义练习支持按题型勾选并独立配额（单选/多选/简答/计算/PV编程）；客观题提交即锁定，主观题核对参考答案并三档自评锁定。
- **答案知识点高亮 + 新页面正则溯源**：解析正文自动进行安全正则高亮，点击任意知识点直接弹出独立新页展示讲义精准切片（支持公式、表格与面包屑导航），并可一键定位到完整讲义对应章节。
- **GitHub 风格打卡热力图 + 三层成就体系**：按本地时区记录每日打卡绿格，刷得越多越绿；内置每日目标、连续打卡（Streak）、**日常挑战 / 每周挑战（自动重置 + 手动换一批）**、**12 枚阶段里程碑勋章**、成长等级 XP 以及多维可视化图表。
- **文件化多课程 + SHA-256 哈希 + AI Agent CLI**：课程以纯 `.json` / `.md` 文件存放，支持页面一键热重载；内置 `cli.py` / `studyflow.cmd` / `StudyFlow.exe cli`，全命令支持 `--json` 输出，方便外部 AI Agent 自动发现路径、生成课程与校验题库。

---

## 界面预览（桌面端）

### 1. 主页概览 · 今日打卡激励条 · 随机与自定义练习

顶部一键切换课程、刷新题库、生成局域网扫码二维码与切换浅/深色主题；首页直接呈现今日打卡进度、迷你 10 周活跃条、日常/每周挑战入口，以及支持「仅刷选择题」的极速随机练习。

<p align="center">
  <img src="docs/screenshots/desktop-home-light.png" alt="桌面端主页（浅色主题）" width="100%"/>
</p>

---

### 2. 单题沉浸刷题 · 提交锁定 · 知识点内联高亮

一次只展示一道题，支持上一题/下一题与答题卡跳转；提交后立即锁定不可篡改，解析中的知识点词条自动高亮为可点击链接，下方附带关联知识点胶囊。

<p align="center">
  <img src="docs/screenshots/desktop-quiz-light.png" alt="桌面端单题刷题与锁定解析" width="100%"/>
</p>

---

### 3. 知识点点击溯源 · 独立讲义切片新页面

点击解析中任意高亮知识点后，直接弹出独立新页面，通过「别名映射 → Markdown 标题树 → 正文上下文正则」三级引擎精准召回讲义切片，高亮匹配关键词并支持一键跳转原文对应章节。

<p align="center">
  <img src="docs/screenshots/desktop-knowledge-popup.png" alt="知识点资料切片弹窗页面" width="100%"/>
</p>

---

### 4. GitHub 风格年度刷题热力图 · 三层成就与挑战中心

完成练习即可点亮对应日期的绿格，刷得越多颜色越深；下方提供成长等级与经验进度条，支持在 **日常挑战（可换一批）**、**每周挑战（可换一批）** 与 **阶段里程碑（12 枚永久勋章）** 之间切换。

<p align="center">
  <img src="docs/screenshots/desktop-records-dark.png" alt="桌面端打卡热力图与三层成就中心（深色主题）" width="100%"/>
</p>

---

### 5. 练习结算报告 · 错误知识点占比与多维可视化

交卷后即时生成得分环、错误知识点占比环形图与可点击薄弱项排行条、各题型得分率与各章节模块正确率柱状图，并支持一键仅重练本次错题。

<p align="center">
  <img src="docs/screenshots/desktop-report-dark.png" alt="桌面端练习结算可视化报告（深色主题）" width="100%"/>
</p>

---

### 6. 沉浸式资料阅读器 · 左侧大纲 TOC · 表格与公式渲染

罗列当前课程全部 Markdown 讲义，自动解析左侧吸顶目录大纲，完整支持 GFM 表格、KaTeX 数学公式、代码高亮、页内关键词检索与阅读进度记忆。

<p align="center">
  <img src="docs/screenshots/desktop-reader-light.png" alt="桌面端资料阅读器（浅色主题）" width="100%"/>
</p>

---

## 界面预览（移动端 390×844 局域网实拍）

### 移动端主页 · 今日目标与底部导航

<p align="center">
  <img src="docs/screenshots/mobile-home-dark.png" alt="移动端主页（深色主题）" width="360"/>
</p>

---

### 移动端单题刷题 · 锁定解析与拇指固定操作栏

支持左右滑动切题，底部固定拇指热区操作栏，解析内知识点可直接点开新标签页查阅讲义。

<p align="center">
  <img src="docs/screenshots/mobile-quiz-light.png" alt="移动端单题刷题与锁定解析" width="360"/>
</p>

---

### 移动端打卡热力图与成就分栏

热力图自动滚至最新一周并支持容器内流畅横滑，零页面横向溢出。

<p align="center">
  <img src="docs/screenshots/mobile-records-dark.png" alt="移动端刷题热力图与成就中心" width="360"/>
</p>

---

## 快速开始

### 方式一：Android 原生客户端（离线刷题，推荐手机用户）

1. 前往 [**Releases 页面**](https://github.com/Mrapple051108/StudyFlow/releases) 下载最新版 `StudyFlow-Android.apk` 直接安装到手机。
2. 首次启动自动释放内置操作系统课程（243 题 / 10 套题单 / 2 篇讲义），全程离线零依赖；也可在 App 顶栏点击云端同步按钮，按需拉取本仓库后续新增课程与题单。
3. 如需自行编译 Android 版源码，详见 [android/README.md](./android/README.md)（需要 JDK 21 与 Android SDK 35）：
   ```powershell
   cd android
   .\gradlew.bat :core:test
   .\gradlew.bat :app:assembleRelease
   ```

### 方式二：下载独立 EXE 双击即用（推荐 Windows 用户）

1. 前往 [**Releases 页面**](https://github.com/Mrapple051108/StudyFlow/releases) 下载最新版 `StudyFlow.exe`。
2. 放入任意独立文件夹（如 `D:\StudyFlow\StudyFlow.exe`），**双击运行**。
3. 程序将自动弹出终端窗口（显示本机/局域网地址及扫码二维码）、首启释放可编辑的 `courses/` 与 `data/` 目录，并自动唤起浏览器访问 WebUI。
4. 手机连接同一 Wi-Fi 扫描二维码即可随时刷题。

> **Windows 防火墙提示**：首次用手机通过局域网访问时，如被 Windows Defender 防火墙拦截，勾选允许“专用网络”或放行 TCP `8000` 端口即可。

### 方式三：从源码运行桌面 WebUI（Python 3.11+）

```powershell
git clone https://github.com/Mrapple051108/StudyFlow.git
cd StudyFlow

python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt

# 启动服务（自动弹出浏览器并开放局域网 0.0.0.0:8000）
.\.venv\Scripts\python.exe run.py
```

常用参数：
```powershell
.\.venv\Scripts\python.exe run.py --port 8080      # 指定监听端口
.\.venv\Scripts\python.exe run.py --no-browser     # 仅启动服务，不自动打开浏览器
.\.venv\Scripts\python.exe run.py --reload         # 开发热重载模式
```

### 方式四：自行编译单文件 EXE

```powershell
.\.venv\Scripts\python.exe -m pip install pyinstaller
.\.venv\Scripts\python.exe build_exe.py
# 生成文件位于 dist/StudyFlow.exe
```

---

## CLI 与 AI Agent 自动化扩充指南

源码版（`.\studyflow.cmd` / `python cli.py`）与独立 EXE 版（`.\StudyFlow.exe cli`）均内置命令行工具，**所有命令支持 `--json` 输出**，便于用户或其他 AI Agent 自动定位路径、创建课程与校验题库：

```powershell
# 源码模式用 .\studyflow.cmd；独立 EXE 模式替换为 .\StudyFlow.exe cli

.\studyflow.cmd info --json                      # 查看项目根、courses/、数据库、局域网地址与服务状态
.\studyflow.cmd courses --json                   # 列出全部课程路径、各题型库存、覆盖率与错题数
.\studyflow.cmd status operating_system --json   # 查看单课程题库文件、资料与知识点映射详情
.\studyflow.cmd schema                           # 输出标准 course.json / questions/*.json / knowledge_map.json 模板
.\studyflow.cmd init-course computer_network --name "计算机网络" --short-name "CN" --accent "#059669" --json
.\studyflow.cmd validate --json                  # 校验全部课程 JSON 结构、选项答案与正则表达式（退出码 0 通过）
.\studyflow.cmd stats --json                     # 查看成长等级、连胜、日常/每周挑战进度与各课程统计
```

扩充完新课程、题目或 `.md` 资料后，运行 `validate` 确认通过，再点击 WebUI 右上角 **「刷新」**（或调用 `POST http://127.0.0.1:8000/api/system/reload`）即可热重载生效。

---

## 项目目录结构

```text
StudyFlow/
├── android/                    # 【Android 原生客户端】Kotlin + Jetpack Compose + Room（详见 android/README.md）
│   ├── core/                   # 纯 Kotlin JVM 领域与业务引擎（哈希/题库/索引/统计/同步，可脱离模拟器单测）
│   └── app/                    # Compose UI、Room WAL、离线 KaTeX/Markdown 引擎与同步中心
├── run.py                      # 桌面端服务启动入口（终端二维码 + 自动唤起浏览器 + 内置 CLI 入口）
├── cli.py / studyflow.cmd      # Agent 友好的 CLI 管理与校验工具
├── build_exe.py                # PyInstaller 单文件 EXE 打包脚本
├── app/                        # FastAPI 后端（路由、SQLite、SHA-256 哈希、正则索引、组卷与统计）
├── courses/                    # 【跨端共享可扩展课程根目录 & 远程同步源】
│   ├── manifest.json           # 远程课程清单（GitHub Actions 自动维护 SHA-256 指纹）
│   └── operating_system/       # 内置示例课程：操作系统（243 题 / 10 套题单 + 2 篇完整讲义）
│       ├── course.json         # 课程元信息（id、名称、主题色、标签）
│       ├── knowledge_map.json  # 可选：知识点同义词与正则索引增强配置
│       ├── materials/*.md      # 复习资料（支持 GFM 表格、KaTeX 公式、代码块）
│       └── questions/<题型>/*.json # 按题型分目录存放的多套题单 JSON
├── docs/screenshots/           # README 实拍截图目录
├── static/                     # 现代扁平 WebUI（含本地化 vendor 渲染库）
└── tests/test_api.py           # 后端接口与核心逻辑 Pytest 单元测试
```

---

## 运行单元测试

```powershell
.\.venv\Scripts\python.exe -m pytest -v tests/test_api.py
```

---

## 开源协议

本项目基于 [LICENSE](./LICENSE) 开源发布。
