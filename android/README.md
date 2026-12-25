# StudyFlow Android

> **StudyFlow 移动端原生版本** — 基于 **Kotlin + Jetpack Compose** 构建的离线优先智能刷题与复习资料系统，完整移植 StudyFlow WebUI（v1.1.0）全部核心能力，并与桌面版 / GitHub 课程仓库（`Mrapple051108/StudyFlow`）保持 **100% 数据格式与内容哈希协议兼容**。

---

## 核心特性

### 1. 纯本地离线刷题，告别局域网依赖
- 内置完整课程引擎、题库解析器、正则知识点检索引擎与本地 Room（SQLite WAL）数据库，无需启动 PC 服务端、无需同一 Wi-Fi，地铁/通勤等碎片时间随手即刷。
- 首次启动自动从安装包 `assets/bundled_courses/` 释放预置课程（默认包含操作系统 **243 道题 / 10 套题单 / 2 篇复习讲义 / 45 组正则知识映射**）。

### 2. 全功能对等移植（覆盖原 WebUI v1.1.0 全部特性）
- **多课程与题型题单分层管理**
  - 完全兼容 `courses/<course_id>/questions/<题型>/<题单>.json` 与旧扁平目录，支持单选、多选、简答、综合计算、PV/编程 5 大题型。
  - 支持每门课程独立主题强调色（`accent_color`），顶栏胶囊一键切换课程。
  - **课程删除与空间释放**：支持查看每门已安装课程的本地磁盘占用并一键删除课程目录及对应同步备份以释放空间；删除前二次确认，默认保留该课程的刷题/错题记录（重新下载后进度无缝衔接），也可勾选「同时清除学习记录」彻底清理。
- **随机练习 & 自定义专项练习**
  - **随机练习**：支持「全部题型」或「仅选择题（单选+多选）」极速开刷，未完成会话支持断点续刷。
  - **自定义练习**：支持按题型分组的 **「题单范围」多选**（实时联动可用库存）、各题型配额滑块与步进器、章节模块筛选、抽题策略（全随机 / 优先未做 / 优先错题 / 薄弱优先）与选项乱序。
- **沉浸式刷题与知识点溯源闭环**
  - 答题页自动隐藏底部导航栏，一题一屏，支持滑动/按钮切题、答题卡快速跳转、收藏与错题标记。
  - 客观题提交即锁定、主观题展开参考答案后三档自评；答后解析自动高亮知识点胶囊，点击直接弹出 **知识点溯源面板**，通过正则索引直达复习资料原文片段并可一键跳转至对应章节。
  - 错题专项复习中答对的题目自动移出错题本，错题计数实时同步。
- **离线 Markdown + KaTeX 数学公式 + 代码高亮资料阅读器**
  - 完整支持复杂表格、行内/块级 LaTeX 公式、代码语法高亮、目录大纲（TOC）跳转、页内关键词检索与阅读进度自动持久化。
- **数据可视化、GitHub 风格热力图与分层成就体系**
  - **结算报告**：得分环、错误知识点占比环形图（Compose `Canvas`）、按题型得分统计、错题一键重练。
  - **年度刷题打卡热力图**：支持近一年 / 按年份切换，错题统计页配备 **「练习次数（绿）/ 平均正确率（蓝）」二段开关**，首页配备近 10 周迷你热力图与今日目标进度条。
  - **分层成就中心**：`Lv.1 ~ Lv.6` 经验等级、可手动「换一批」且按周期自动刷新的日常/每周挑战、12 项阶段里程碑勋章。
- **远程课程仓库与哈希一致性选择性同步**
  - 顶栏云端同步入口，**严格按需联网**（打开弹窗仅读本地课程与指纹，点击「检查远端更新」才拉取 `courses/manifest.json`，404 自动降级 GitHub Trees API）。
  - **绝不强制同步**：基于 LF/BOM 规范化 SHA-256 的三方哈希比对，默认零勾选，按题型分组展示题单差异；用户自建本地题单自动识别为「仅本地 · 不冲突」，冲突覆盖前自动备份且全程零影响个人学习记录。
  - 内置仓库源设置（支持自定义 `owner/repo`、分支、HTTP 代理、Raw 镜像前缀与加密保存的私有库 Token）。
- **Android 原生体验增强**
  - 现代扁平 Swiss / Linear 视觉体系（1:1 移植浅色/深色双主题 Token、Edge-to-Edge 全面屏适配、微动效与触觉反馈）。
  - 支持通过 Android 系统文件选择器（SAF）直接导入本地课程 ZIP 包或目录，并支持个人学习数据备份导出/导入。

---

## 技术选型总览

| 分层 | 选型方案 | 说明 |
| :--- | :--- | :--- |
| **开发语言** | Kotlin 2.1.x + Coroutines / Flow | 现代异步状态流，零阻塞文件扫描、数据库读写与网络同步 |
| **UI 框架** | Jetpack Compose (BOM) + Material 3 | 声明式原生 UI，1:1 复刻 StudyFlow 扁平设计语言与明暗双主题 |
| **页面导航** | Navigation Compose（Type-Safe Routes） | 编译期类型安全路由，刷题页自动沉浸隐藏底栏 |
| **架构模式** | Clean Architecture + UDF (MVVM/MVI) | 拆分为纯 Kotlin 领域层 `:core`（可脱离模拟器高速单测）与 `:app`（Android 壳层） |
| **本地持久化** | Room (SQLite WAL) + KSP + DataStore | 1:1 映射原版 5 张表结构；敏感 Token 使用 Android Keystore 加密存储 |
| **JSON 与哈希** | kotlinx-serialization-json + `MessageDigest("SHA-256")` | 与 Python 后端字节级对齐 `q_` / `d_` / `k_` / `c_` / `sync_sha256` 哈希 |
| **网络同步** | OkHttp 4.12 | 支持按需拉取、HTTP 代理、Raw 镜像前缀、流式校验与原子落盘 |
| **富文本 / 公式渲染** | 混合引擎（Compose 原生 + 本地离线 KaTeX WebView） | 纯文本题目零开销原生渲染；讲义阅读器与含复杂公式/表格内容复用离线 `marked + KaTeX + highlight.js` 本地资源，100% 保证公式与表格零失真 |
| **热力图与图表** | 纯 Jetpack Compose `Canvas` | 零第三方图表重依赖，自绘 53×7 贡献热力图、环形图、14 天柱状图与进度环 |
| **依赖注入** | 轻量 `AppContainer` 构造注入 | 零注解编译耗时，构建速度极快，单测替换 Mock 零成本 |

---

## 系统架构图

```mermaid
flowchart TB
    subgraph UI["表现层 (:app · Jetpack Compose)"]
        Nav["Navigation Compose 路由壳"]
        Home["主页 (随机/自定义/题单选择/迷你热力图)"]
        Quiz["沉浸刷题页 (单/多选/主观自评/答题卡/知识溯源Sheet)"]
        Report["结算报告页 (Canvas环形图/解析复盘)"]
        Reader["资料阅读器 (离线KaTeX引擎/TOC/页内检索)"]
        Records["错题统计与成就 (绿蓝双模热力图/日常每周阶段成就)"]
        SyncUI["远程课程同步中心 (按需检查/按文件选择/代理镜像设置)"]
    end

    subgraph Core["纯 Kotlin 领域与业务引擎 (:core · JVM 可直接单测)"]
        Hash["HashUtils (q_/d_/k_/c_/LF规范化SHA-256)"]
        Loader["CourseLoader (题型目录/题单去重/多归属)"]
        KIndex["KnowledgeIndex (正则分段/打分排序/摘要截取)"]
        QEngine["QuizEngine (策略抽题/选项乱序/判分/错题毕业)"]
        Stats["StatsEngine (热力图/连胜/XP/日常每周里程碑)"]
        Sync["CourseSyncEngine (manifest/Trees兜底/三方Diff/备份原子落盘)"]
    end

    subgraph Data["数据与存储层 (:app)"]
        Room[("Room SQLite (WAL)\n5张学习记录表")]
        Files[("应用私有目录 filesDir/courses/\n与 sync_backups/")]
        Prefs[("DataStore + Keystore\n主题/设置/同步源")]
        Net["OkHttp 4.12\n(GitHub Raw / API / 镜像 / 代理)"]
    end

    UI --> Core
    Core --> Room
    Core --> Files
    Core --> Prefs
    Sync --> Net
```

---

## 课程目录结构（与桌面版完全一致）

应用私有数据目录 `context.filesDir/courses/` 下遵循与 StudyFlow Desktop / GitHub 仓库完全一致的目录规范：

```text
courses/
├── manifest.json                         # 远端清单（同步校验索引）
└── operating_system/
    ├── course.json                       # 课程元信息（id/name/accent_color/tags）
    ├── knowledge_map.json                # 知识点别名与正则映射表
    ├── .sync_state.json                  # 本地同步基线快照（三方比对用）
    ├── materials/                        # Markdown 复习资料
    │   ├── 01_操作系统复习知识点.md
    │   └── 02_练习题精讲与专题复习.md
    └── questions/                        # 按题型分目录存放独立题单
        ├── single_choice/
        │   ├── 01_核心单选综合题单.json
        │   └── 02_进阶陷阱与408真题风单选.json
        ├── multiple_choice/
        ├── short_answer/
        ├── calculation/
        └── coding/
```

---

## 开发环境要求与构建说明

- **Android SDK**：`compileSdk = 35`、`targetSdk = 35`、`minSdk = 26`（Android 8.0+）
- **JDK**：**JDK 21**（或 JDK 17，用于 AGP / Kotlin / Compose 编译；注意避免直接以 JDK 25/26 运行 Android Gradle 构建）
- **构建工具**：Gradle 8.11+ / AGP 8.9+ / Kotlin 2.1.20 / KSP 2.1.20-1.0.32
- **常用命令**（工程完成 Phase 0 转换后）：
  ```bash
  # 运行纯 Kotlin 核心引擎与哈希一致性单元测试（无需模拟器）
  ./gradlew :core:test

  # 编译 Debug APK
  ./gradlew :app:assembleDebug

  # 安装并启动到已连接的真机或模拟器
  android run
  ```

详细的架构拆解、数据库映射、哈希协议一致性规范及分阶段实施路线图见 [PLAN.md](./PLAN.md)。
