# StudyFlow Android 移植方案与实施计划（PLAN.md）

> **目标工作区**：`C:\Users\17189\IdeaProjects\StudyFlow`  
> **参考源系统**：StudyFlow Python/FastAPI + WebUI v1.1.0（`C:\Users\17189\PycharmProjects\DoSomeTest` / `Mrapple051108/StudyFlow`）  
> **核心目标**：将 StudyFlow 全部核心逻辑与交互体验完整移植为原生 Android 应用（Kotlin + Jetpack Compose），做到**离线独立运行、功能 100% 对等、哈希与远端同步协议字节级兼容、UI 现代扁平且流畅**。

---

## 1. 当前环境勘察与前置改造诊断

在动工前对目标目录与本机环境进行核查，发现以下 3 个必须在 **Phase 0** 解决的关键现状：

1. **当前工程为纯 Kotlin/JVM 骨架**：`C:\Users\17189\IdeaProjects\StudyFlow` 目前由 IntelliJ IDEA 2026.3.2 创建，仅包含 `kotlin("jvm") 2.4.21`、`Gradle 9.9.4`、`jvmToolchain(25)` 与单文件 `Main.kt`，尚未引入 Android Gradle Plugin（AGP）和 Jetpack Compose。
2. **本机 JDK 版本偏新（JDK 25 / 26）**：当前系统默认 Java 为 JDK 26、IntelliJ JBR 为 JDK 25。AGP 8.x 与 Android D8/R8 工具链官方稳定要求 **JDK 17 或 JDK 21**，必须在 `gradle.properties` 中显式固定 Gradle 运行于 JDK 21（可通过 Foojay/本地自动拉取 JDK 21），避免编译期字节码不兼容。
3. **本机尚未配置 Android SDK**：`ANDROID_HOME` 与 `ANDROID_SDK_ROOT` 当前为空，且未安装 `android` CLI。Phase 0 需安装官方 `android` CLI 并拉取最小完整 SDK 组件（`platforms/android-35`、`build-tools/35.0.0`、`platform-tools`，按需补齐 AVD 模拟器镜像），生成 `local.properties`。

---

## 2. 总体架构与模块划分

采用 **双模块 Clean Architecture（`:core` + `:app`）**，清晰隔离「平台无关的刷题/同步/统计核心引擎」与「Android 持久化/Compose UI 壳层」：

```text
StudyFlow/
├── settings.gradle.kts                 # include(":core", ":app")
├── build.gradle.kts                    # 统一插件版本声明
├── gradle/libs.versions.toml           # Version Catalog 集中管理依赖版本
├── core/                               # 【纯 Kotlin JVM 模块】零 Android 依赖，毫秒级单测
│   └── src/main/kotlin/com/studyflow/core/
│       ├── hash/HashUtils.kt           # q_/d_/k_/c_/sync_sha256（与 Python 字节级一致）
│       ├── model/                      # Course, QuestionPack, Question, Material, Stats, Sync 模型
│       ├── loader/CourseLoader.kt      # 目录解析、题型继承、跨题单去重与多归属
│       ├── knowledge/KnowledgeIndex.kt # Markdown 分节、正则建词库、打分检索与摘要截取
│       ├── quiz/QuizEngine.kt          # 策略抽题、题单过滤、选项乱序、客观判分
│       ├── stats/StatsCalculator.kt    # 热力图(次数/正确率)、连胜、XP、日常/每周/阶段成就
│       └── sync/SyncDiffEngine.kt      # 三方哈希比对、manifest 解析、路径安全校验
└── app/                                # 【Android 应用模块】Room + OkHttp + Jetpack Compose
    └── src/main/
        ├── assets/
        │   ├── bundled_courses/operating_system/   # 预置 243 题操作系统课程
        │   └── reader_engine/                      # 离线 marked + DOMPurify + KaTeX + hljs
        └── kotlin/com/studyflow/app/
            ├── StudyFlowApp.kt         # AppContainer 依赖装配与首次启动课程释放
            ├── MainActivity.kt         # Edge-to-Edge + 主题监听 + NavHost
            ├── data/
            │   ├── db/                 # StudyFlowDatabase (Room WAL), Entities, DAOs
            │   ├── prefs/              # SettingsStore (DataStore) + TokenVault (Keystore)
            │   ├── repo/               # CourseRepository, QuizRepository, StatsRepository, SyncRepository
            │   └── sync/               # OkHttpCourseSyncClient + FileBackupManager + SafCourseImporter
            └── ui/
                ├── theme/              # ColorTokens (1:1 tokens.css), Typography, Shapes, StudyFlowTheme
                ├── navigation/         # Type-Safe Routes + AppScaffold (顶栏 + 移动端底栏)
                ├── components/         # RichMarkdownView, HeatmapCanvas, DonutChartCanvas, CourseSwitcherSheet
                ├── home/               # HomeScreen + HomeViewModel (随机/自定义/题单选择/连胜横幅)
                ├── quiz/               # QuizScreen + QuizViewModel + AnswerSheet + KnowledgeTraceSheet
                ├── report/             # ReportScreen + ReportViewModel
                ├── reader/             # ReaderScreen + ReaderViewModel (资料列表/离线阅读/TOC/检索)
                ├── records/            # RecordsScreen + RecordsViewModel (双模热力图/分层成就/错题本)
                └── sync/               # SyncModalSheet + SyncViewModel (按需检查/按文件勾选/仓库设置)
```

### 为什么拆分纯 Kotlin `:core` 模块？
1. **哈希一致性可直接用黄金用例校验**：在 `:core:test` 中直接用 Python 产出的操作系统题库跑哈希比对断言（验证 243 道题的 `q_hash`、2 篇文档的 `doc_hash`、课程总指纹 `c_5030959479ac` 与 Python 100% 比特级一致），毫秒级反馈，不依赖模拟器。
2. **核心算法完全解耦**：抽题策略、三方同步 Diff、成就轮换算法与 Android 生命周期解耦，维护成本极低。

---

## 3. 关键技术选型与深度权衡

### 3.1 依赖版本矩阵（Version Catalog `libs.versions.toml`）

| 组件 | 推荐版本 | 选型理由 |
| :--- | :--- | :--- |
| Gradle / AGP | Gradle `8.11.1` / AGP `8.9.1` | 稳定支持 `compileSdk 35`、Kotlin 2.1 与 KSP，避开 Gradle 9 生态插件尚未全面适配的风险 |
| Kotlin / KSP | Kotlin `2.1.20` / KSP `2.1.20-1.0.32` | 内置 Compose Compiler Gradle 插件，Room KSP 编译快且稳定 |
| Jetpack Compose BOM | `2025.04.01`（Material 3 + Icons Extended） | 最新稳定 Material 3、自适应动画、ModalBottomSheet 与 HorizontalPager |
| Navigation Compose | `2.8.9` | 原生支持 `@Serializable` 类型安全路由 |
| Room | `2.7.1`（KSP） | 原生支持 Kotlin Coroutines / Flow / SQLite WAL 模式 |
| DataStore | `1.1.4` | 替代 SharedPreferences，协程安全读写主题与同步配置 |
| kotlinx-serialization | `1.8.1` | 零反射高性能 JSON 解析，支持严格 UTF-8 与自定义多态字段（如 `answer` 为 `String` 或 `List<String>`） |
| OkHttp | `4.12.0` | 原生支持 HTTP 代理、超时控制、流式下载与 `MockWebServer` 离线测试 |
| AndroidX WebKit | `1.13.0` | 提供 `WebViewAssetLoader` 安全本地虚拟域名加载离线 KaTeX 字体与 JS，无 `file://` CORS 限制 |

### 3.2 富文本 / 数学公式 / 代码高亮渲染选型（核心难点方案）

StudyFlow 的操作系统讲义和计算题包含大量 **Markdown 表格 + 复杂 KaTeX 公式（矩阵/分式/多行推导/上下标）+ 代码块 + 知识点高亮可点击胶囊 + 目录大纲精准定位**。纯原生 Compose Markdown 库在复杂 LaTeX 和表格排版上容易折行错位或缺少公式支持。

因此采用 **分层混合渲染方案**：
1. **轻量卡片与选项（纯文本 / 无复杂公式）**：直接使用 Jetpack Compose 原生 `Text` + `AnnotatedString`（支持点击知识点 `LinkAnnotation` 触发溯源），零 WebView 开销、列表滑动 120fps。
2. **含公式/表格/代码块的题干解析 & 全文资料阅读器（`ReaderScreen` / `KnowledgeTraceSheet`）**：
   - 将原项目已验证完备的离线 `marked.min.js` + `DOMPurify` + `KaTeX`（含 20 个 `.woff2` 字体）+ `highlight.js` + CJK 加粗修复脚本打包进 `app/src/main/assets/reader_engine/`。
   - 通过 `WebViewAssetLoader` 映射为本地 `https://appassets.androidplatform.net/assets/...`，**100% 离线、零网络请求**。
   - 通过 `@JavascriptInterface` 双向桥接：
     - `AndroidBridge.onKnowledgePointClick(kpName, kpHash)` → 弹出原生 Compose `KnowledgeTraceSheet`；
     - `AndroidBridge.onScrollProgress(ratio, headingId)` → 节流写入 Room `reading_progress`；
     - `evaluateJavascript("window.sfJumpToHeading(...)")` / `window.sfSearch(...)` / `window.sfSetTheme(...)` → 目录跳转、页内高亮、明暗主题秒级同步。

### 3.3 哈希协议字节级兼容规范（与 Python `hash_utils.py` 100% 对齐）

为确保 Android 客户端能无缝同步 `Mrapple051108/StudyFlow` 仓库且保持学习记录跨端可迁移，`HashUtils.kt` 严格复现以下 5 项算法：

1. `normalizeText(text)`：统一 `\r\n`/`\r` → `\n`，`trim()`，并将非换行空白序列折叠为单空格。
2. `computeQuestionHash(courseId, qType, stem, options)`：
   - 对 `options` 字典按键名排序（`key`, `text`）并以紧凑无空格 JSON（`separators=(",", ":")`, `ensure_ascii=False`）序列化 `[courseId, qType, normalizedStem, normalizedOptions]`，UTF-8 SHA-256 → `q_${hex.take(12)}`。
3. `computeDocHash(relPath, rawBytes)`：`SHA-256(relPath.toByteArray(UTF_8) + byteArrayOf(0) + rawBytes)` → `d_${hex.take(12)}`。
4. `computeKpHash(courseId, kpName)`：`SHA-256("$courseId|${normalizeText(kpName).lowercase()}")` → `k_${hex.take(10)}`。
5. `computeSyncFileHash(relPath, rawBytes)` & `computeCourseHash(fileHashes)`：
   - 文本后缀（`.json/.md/.txt/.yml/.yaml/.csv`）去 UTF-8 BOM（`EF BB BF`）并规范化 CRLF/CR → LF 后计算 64 位 SHA-256；
   - `fileHashes` 按 POSIX 路径升序拼接 `"$path\u0000$sha\n"` 计算 SHA-256 → `c_${hex.take(12)}`。

### 3.4 Room 数据库 Schema 映射（1:1 对应原 `app/db.py`）

保留原 SQLite WAL 模式的全部 5 张表，字段语义完全一致，便于未来支持桌面版 ↔ 安卓版学习数据库互导：

| Room Entity / 表名 | 主键与索引 | 核心职责 |
| :--- | :--- | :--- |
| `QuizSessionEntity` (`quiz_sessions`) | PK: `session_id`; IDX: `(course_id, started_at DESC)` | 会话配置（含 `pack_ids`）、题序、选项乱序映射、状态（`in_progress`/`completed`）、得分与耗时 |
| `SessionAnswerEntity` (`session_answers`) | PK: `id`; UNIQUE: `(session_id, q_hash)` | 每题作答内容、锁定标志、得分、知识点快照与单题耗时 |
| `QuestionStatEntity` (`question_stats`) | PK: `(course_id, q_hash)` | 累计作答/对/错次数、`last_result`、收藏标志、`in_mistake_book`（答对即清零毕业） |
| `ReadingProgressEntity` (`reading_progress`) | PK: `(course_id, doc_hash)` | 文档阅读滚动比例 `scroll_ratio` 与最后停留标题 `last_heading_id` |
| `UserSettingEntity` (`user_settings`) | PK: `key` | 每日刷题目标（`daily_goal`）、日常/每周挑战轮换计数器（`quest_rot_*`）等 |

### 3.5 设计系统（1:1 移植 `tokens.css` 到 Material 3 `StudyFlowTheme`）

- **色彩系统**：保留浅色画布 `#F7F8FA` / 卡片 `#FFFFFF` / 1dp 细边框 `#E5E7EB` 与深色画布 `#0F1117` / 卡片 `#171A23` / 细边框 `#262B38`；动态注入当前课程 `accent_color`（默认 `#2563EB`）。
- **语义反馈色**：正确 `#10B981`、部分/警告 `#F59E0B`、错误 `#EF4444`。
- **双色系热力图色板**：
  - 绿色（练习次数 `0/1/2/3/4+`）：浅色 `#EBEDF0 / #9BE9A8 / #40C463 / #30A14E / #216E39`；深色 `#161B22 / #0E4429 / #006D32 / #26A641 / #39D353`。
  - 蓝色（平均正确率 `无/<50%/50-69%/70-84%/≥85%`）：浅色 `#EBEDF0 / #BFDBFE / #60A5FA / #2563EB / #1D4ED8`；深色 `#161B22 / #0C2D6B / #1D4ED8 / #3B82F6 / #60A5FA`。
- **交互质感**：取消厚重阴影，采用扁平细边框 + 12~16dp 圆角 + 轻触觉反馈（`LocalHapticFeedback`）+ 平滑状态过渡动画。

---

## 4. 分阶段实施路线图（Roadmap）

### Phase 0：Android 环境初始化与双模块 Gradle 工程搭建
- **任务**：
  1. 使用 `android-cli` 技能安装 `android` CLI 与 Android SDK（`platforms/android-35`、`build-tools/35.0.0`、`platform-tools`），配置本地 JDK 21 供 Gradle 使用。
  2. 将 `C:\Users\17189\IdeaProjects\StudyFlow` 升级为标准的双模块 Android + Kotlin 工程（`:core` + `:app`），建立 `gradle/libs.versions.toml`、`local.properties`、AndroidManifest 与基础 `StudyFlowTheme`。
  3. 拷贝预置课程 `operating_system`（10 套题单 / 243 题 / 2 篇讲义）到 `app/src/main/assets/bundled_courses/operating_system/`，拷贝离线前端阅读引擎依赖（`marked` / `DOMPurify` / `KaTeX` + 字体 / `highlight.js`）到 `app/src/main/assets/reader_engine/`。
- **验收标准**：`./gradlew :core:test :app:assembleDebug` 零报错编出可运行的初始 Debug APK。

### Phase 1：纯 Kotlin 核心引擎（`:core`）与字节级哈希一致性验证
- **任务**：
  1. 实现 `HashUtils.kt`、`CourseLoader.kt`（含题型子目录优先加载、类型继承、跨题单去重与多归属 `packs`）。
  2. 实现 `KnowledgeIndex.kt`（Markdown 分节、词库构建、正则打分、上下文摘要截取）。
  3. 实现 `QuizEngine.kt`（随机/仅选择/自定义配额+题单筛选/错题专项/重练错题、选项乱序、判分规则）。
  4. 实现 `StatsCalculator.kt`（绿/蓝双热力图等级、连胜计算、Lv.1~Lv.6 XP 等级、日常/每周可刷新挑战与 12 项阶段里程碑）。
  5. 实现 `SyncDiffEngine.kt`（规范化哈希、三方比对状态机、路径穿越拦截、安全归档规则）。
- **验收标准**：`:core:test` 全部通过；使用真实操作系统 243 题数据跑跨语言黄金哈希用例，验证 **`q_hash`（243 条）、`doc_hash`（2 条）、`course_hash`（`c_5030959479ac`）与 Python 版 100% 完全一致**。

### Phase 2：Room 数据库、DataStore 配置与仓储层（`:app/data`）
- **任务**：
  1. 实现 Room 5 张表 Entity、DAO、`StudyFlowDatabase`（开启 WAL 模式与外键约束）。
  2. 实现 `CourseAssetSeeder`（首次启动原子释放预置课程并写入 `seeded_once` 标志，避免用户主动删除预置课程后重启又被自动还原；同时提供手动「恢复预置课程」入口）。
  3. 实现 `SettingsStore`（DataStore 存主题、当前课程、同步配置）与 `TokenVault`（Android Keystore 加密存储可选 GitHub Token）。
  4. 实现 `CourseRepository`（含 **课程本地占用空间计算与安全删除**：删除 `filesDir/courses/<course_id>/` 与 `filesDir/sync_backups/<course_id>/` 释放磁盘空间，支持可选级联清除该课程在 Room 中的 `quiz_sessions`/`session_answers`/`question_stats`/`reading_progress`，删除当前活跃课程时自动平滑切换至剩余课程或展示空态引导）、`QuizRepository`（含答对即移出错题本事务）、`StatsRepository` 与 `BackupManager`（支持导出/导入学习记录备份）。
- **验收标准**：Room 单元测试覆盖会话创建、锁题防改、错题自动毕业、阅读进度保存、成就轮换持久化及课程删除（保留记录 / 彻底清除双模式）。

### Phase 3：主框架、主题系统与主页（HomeScreen）
- **任务**：
  1. 搭建 `StudyFlowTheme`（明暗双主题 + 动态课程 `accent_color`）与 `AppScaffold`（顶栏课程胶囊切换器——展示各课程磁盘占用并支持带二次确认的「删除课程释放空间」、云端同步图标、热重载、明暗切换 + 底部 3 Tab 导航）。
  2. 实现 `HomeScreen`：未完成会话续刷横幅、4 格核心统计条、今日打卡与连胜横幅（含 Compose `Canvas` 近 10 周迷你热力图与等级/挑战胶囊）、随机练习卡片（含「仅选择题」开关）、资料与错题快捷卡、自定义练习卡片（含按题型分组的 **「题单范围」多选与实时库存联动**、题型配额滑块、高级模块与策略筛选）。
- **验收标准**：主页在竖屏手机与平板尺寸下无溢出、题单勾选与库存联动丝滑、明暗切换即时生效。

### Phase 4：沉浸刷题页（QuizScreen）、知识点溯源与结算报告（ReportScreen）
- **任务**：
  1. 实现 `QuizScreen`：沉浸顶栏进度条与计时器、5 大题型作答卡片（单选、多选、简答/计算/PV 编程三档自评）、答后锁定与结果动画、答题卡 `ModalBottomSheet`、收藏/错题切换。
  2. 实现解析区知识点高亮胶囊 + 原生 `KnowledgeTraceSheet`（正则命中讲义原文片段渲染、匹配词高亮、一键跳至资料阅读器对应章节）。
  3. 实现 `ReportScreen`：得分进度环、错误知识点占比 Compose `Canvas` 环形图、按题型统计、错题一键重练与全题解析复盘列表。
- **验收标准**：完整走通单选/多选/主观题提交、锁题不可修改、错题重做答对自动移出、知识点点击溯源与报告图表渲染。

### Phase 5：离线资料阅读器（ReaderScreen）与错题统计成就中心（RecordsScreen）
- **任务**：
  1. 实现 `ReaderScreen`：资料清单（阅读进度条与预计时长）+ 离线 `WebViewAssetLoader` 渲染器（KaTeX 公式 + 表格 + 代码高亮 + TOC 抽屉跳转 + 页内检索高亮 + 滚动防抖保存进度）。
  2. 实现 `RecordsScreen`：
     - Compose `Canvas` 年度打卡热力图（支持横向滚动、年份切换、点击查看当日明细、每日目标设置、**绿色「练习次数」↔ 蓝色「正确率」二段开关**）；
     - 分层成就与挑战中心（Lv 经验条、日常/每周「换一批」+ 倒计时、阶段里程碑勋章墙）；
     - 课程掌握度统计、近 14 天趋势柱状图、错题本明细与一键错题专练、最近练习历史回看报告。
- **验收标准**：复杂公式与长表格在 390dp 宽度屏幕上可流畅横向滚动且不撑破外层布局；热力图双模式切换与成就刷新响应准确。

### Phase 6：远程课程仓库同步中心（SyncModalSheet）与本地课程导入
- **任务**：
  1. 实现 `OkHttpCourseSyncClient`（严格按需联网拉取 `courses/manifest.json`、404 降级 GitHub Trees API、支持 HTTP 代理与 Raw 镜像前缀、SHA-256 二次校验、JSON 语法校验、冲突自动备份到 `filesDir/sync_backups/`、原子落盘并刷新内存课程）。
  2. 实现 `SyncModalSheet`：打开仅展示本地课程与指纹（零联网请求），点击「检查远端更新」后展示筛选标签、按题型分组的题单明细与哈希对比、默认零勾选（支持单课程/单文件选择或「暂不更新」放弃）、自建本地题单免冲突标注、仓库源设置抽屉。
  3. 增加 Android SAF 本地导入入口（支持导入 `.zip` 课程包或外部文件夹到 `filesDir/courses/`）。
- **验收标准**：`MockWebServer` 集成测试覆盖全部 5 种同步状态、SHA-256 篡改拦截、路径穿越拦截、冲突备份与学习数据库零污染；实测直连 `Mrapple051108/StudyFlow` 识别 10 套操作系统题单为 `已最新 ✓`。

### Phase 7：模拟器/真机端到端验证与 Release APK 打包
- **任务**：
  1. 通过 `android` CLI 在 AVD 模拟器或真机上部署运行，使用 `android screen` / `android layout` 逐页检查主页、自定义题单、刷题、知识溯源、报告、阅读器、双模热力图与同步中心（含浅色/深色主题）。
  2. 配置 R8/ProGuard 混淆规则（保护 `kotlinx-serialization` 模型、Room 实体与 WebView JS Bridge），构建签名 Release APK。
  3. 完善 `README.md` 实机截图与使用说明。

---

## 5. 关键风险与规避策略

| 风险项 | 影响 | 规避措施 |
| :--- | :--- | :--- |
| **JDK 25/26 与 AGP 兼容性** | Gradle 同步或 Dex 编译失败 | Phase 0 明确下载/绑定 JDK 21 作为 `org.gradle.java.home`，并与系统全局 JDK 26 隔离 |
| **KaTeX / 长公式移动端溢出与卡顿** | 刷题卡片掉帧或阅读器排版错乱 | 仅对含公式/代码块/表格的内容启用离线复用 WebView 池，纯文本题干全用原生 Compose 渲染；WebView 内复用已验证的 `.katex { overflow-x: auto }` 响应式 CSS |
| **国内网络拉取 GitHub `manifest.json` 超时** | 远端课程检查失败 | 严格按需点击才联网（不拖慢启动），同步设置原生支持自定义 HTTP 代理与 Raw 加速镜像前缀，失败给出明确中文引导 |
| **跨平台哈希不一致（CRLF/LF、JSON 键序）** | 桌面版与安卓版同步误报冲突 | 在 `:core:test` 建立 Python ↔ Kotlin 黄金哈希对照测试集，强制验证 `q_`/`d_`/`k_`/`c_`/`sync_sha256` 逐字符相等 |
| **APK 体积膨胀** | 安装包过大 | 预置课程与 KaTeX 离线资源总计约 2.5MB；开启 R8 资源压缩（`isMinifyEnabled = true`、`isShrinkResources = true`），控制 Release APK 在 12~18 MB 左右 |
