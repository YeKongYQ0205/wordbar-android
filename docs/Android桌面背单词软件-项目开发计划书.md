# Android 桌面背单词助手（WordBar Android v2.0）项目开发计划书

> **文档性质**：可直接执行的工程级重构设计与开发实施计划书（兼顾人工开发与 Agent 任务化 TDD 执行）
> **版本演进**：基于现有 `wordbar-android` v1.0.0（桌面悬浮条 + Glance 桌面小组件底座）全面重构为 **v2.0 极简桌面背单词体系**
> **需求依据**：`d:\桌面背单词\软件设计.txt`、14 张交互参考图及用户已确认的四大核心决策
> **核心定位**：**桌面悬浮条为学习核心（方案 A）+ 极简深浅双色 3-Tab 主应用（风格 1）+ 生词本与多自建单词本（方式 1）+ 平滑迁移与无残影分层导航（路线 1）**
> **For agentic workers**：执行本计划时按任务逐项实施 TDD（先写失败单测 → 验证失败 → 最小实现 → 单测转绿 → 原子提交），所有任务隐式遵循「全局约束」与「Review Focus」验收项。

---

## 一、项目概述与核心设计决策

### 1.1 重构目标（Intent & Why）

在保留 `wordbar-android` v1.0.0 已经实机验证的**全局桌面悬浮条、离线 TTS 发音、Glance 主屏小组件、双 Room 物理分离词库**等成熟底层能力的基础上，针对 v1.0.0 偏工具化、说明文字冗余、页面切换存在交叉淡出残影、状态体系偏重的痛点，面向终端用户进行彻底重塑：

1. **极简视觉与双主题**：全面去除应用内多余说明文字、教学引导文案与复杂状态标签；建立统一的纯极简**深色 / 浅色双主题系统**（支持跟随系统与一键切换）；为按键与收藏交互配置轻快弹簧动效与触感反馈。
2. **零残影流畅切页**：彻底消除 Compose Navigation 默认 700ms 交叉淡出（crossfade）造成的重叠残影，采用顶层 3-Tab 保活不透明切换 + 二级页面实底水平推入转场。
3. **学习模型精简重构（去「认识 / 不熟悉」，聚焦「学习 / 回顾 + 收藏单词本」）**：
   - 彻底移除「已认识 / 不熟悉」二元标记与遗忘曲线复习逻辑；
   - 主页聚焦「学习（当前词书未学习词数）」与「回顾（当前词书已学习词数）」两个核心按钮，直接驱动桌面悬浮条按未学 / 已学队列播放，展示完自动记录首次学习日期；
   - 收藏升级为**默认「生词本」+ 多自建单词本**体系，支持单击直存生词本、长按自由归类至多个自建单词本。
4. **词库检索与日期复盘闭环**：主页中部内置实时查词与搜索历史；第二页提供「在学词书（A–Z 排序）」「近日已学（今/昨/前天）」「全部已学（按日期多选筛选）」「单词本」四大词表，全线支持词表内搜索跳转定位与右上角眼标一键显/隐全部释义；第三页专注切换词书与单词统计。

### 1.2 已锁定的产品决策与工程默认决策

#### 用户已确认的核心决策
| 维度 | 已锁定方案 | 行为定义 |
| :--- | :--- | :--- |
| **学习核心载体** | **方案 A：桌面悬浮条为核心** | 点主页「学习」启动/切换悬浮条播放本词书**未学习词**，每展示完一个词并切至下一词即自动记为当日「已学习」；点「回顾」播放本词书**已学习词**；再次点击当前运行模式按钮即停止悬浮条。 |
| **收藏与单词本** | **方式 1：单击直存生词本 + 长按多本归类** | 应用内单击星标直接加入/移出默认「生词本」，零弹窗打扰；长按星标（或词本内入口）弹出多选面板自由勾选多个自建单词本。 |
| **视觉主题风格** | **风格 1：纯极简深/浅主题** | 主页与第二、第三页视觉高度统一，无背景照片；深色为纯粹黑灰 + 低对比度卡片，浅色为柔和洁白 + 轻盈卡片，深浅切换与切页零割裂。 |
| **实现技术路线** | **路线 1：平滑迁移 + 分层无残影导航** | 在现有 `wordbar-android` 上原地演进，通过 Room `Migration(1, 2)` 无损保留历史数据，复用已验证的悬浮条/TTS/小组件底层。 |

#### 工程默认决策（经独立工程评审补齐，审阅时可随时调整）
> 1. **星标状态与单点语义**：在搜索页、释义页、在学词书、近日/全部已学、悬浮条与小组件中，星标实心 `★` 严格代表「在默认生词本中」，单击稳定切换生词本、**绝不误删自建单词本归属**；在应用内长按星标随时打开多单词本选择抽屉。进入某个**自建单词本详情页**后，该页每行右侧星标代表「在当前词本中」，单击即可将该词移出当前词本，长按仍可调整全部词本归属。
> 2. **悬浮条与小组件的收藏交互**：受 Android `RemoteViews`（不支持长按）和悬浮窗 `FLAG_NOT_FOCUSABLE`（不抢键盘焦点）约束，桌面小组件与悬浮条上的星标采用**单击直存/移出生词本**，多词本归类与新建统一在主应用内完成。
> 3. **「近日已学」「全部已学」的统计范围**：与 `word_progress` 跨词库共享进度一致，采用**全局已学习词范围**（跳过已被删除的外部导入词书产生的孤立词条，保证数字与列表完全一致）；第二页入口「近日已学」角标展示**近 3 天合计词数（今天 + 昨天 + 前天）**。
> 4. **「清空全部学习记录」与备份覆盖范围**：点击「清空全部学习记录」仅清空 `word_progress`、`daily_stats` 与 `search_history`，**保留生词本、自建单词本与外部导入词书**；恢复 v3 备份选择「覆盖恢复」时同步替换单词本，但恢复旧版 v1/v2 备份或 PC `config.json` 时保留现有自建单词本。
> 5. **去除每日目标（`dailyGoal`）与悬浮条底部进度条复用**：移除原「每日展示目标」滑块与图表目标虚线以保持极简；悬浮条底部 2dp 细进度条改为展示**当前在学词书学习进度（已学习 / 总词数）**；通知栏与 4×2 桌面小组件顶部改为展示 `词书名 · 今日学习 X · 回顾 Y`。
> 6. **切词书或清空进度导致当前队列为空的兜底**：若悬浮条运行在「回顾」模式时切换到一本未学新词书或清空了进度，自动平滑回退为「学习」模式；若运行在「学习」模式时切换到已全部学完的词书，自动平滑切为「回顾」模式，避免悬浮条或小组件陷入空词状态。
> 7. **「学习」模式刚划过一个词后的「上一词」体验**：在 `WordPlaybackCoordinator` 内维护一个会话级临时回退栈（最多 50 词），在 `LEARN` 模式刚展示完并移出队列的词，用户若立刻右滑或点「上一词」可回到刚才那个词查看（回看与再次前进均**不重复计入学习数**），不会突然跳到词书最末尾。

### 1.3 技术路线对比回顾

1. **路线 1（已选定）**：保留现有 `OverlayWordService` / `OverlayWindowController` / `SpeechEngine` / `GlanceWidget` / `CatalogDatabase` 成熟底座 + `UserDatabase` 标准 `Migration(1, 2)` 无损升级 + 顶层 3-Tab 保活瞬切与二级页面实底水平滑入。工程风险最低、保留老版本数据与 PC 备份兼容、支持系统预测性返回手势。
2. **路线 2（已放弃）**：清空旧库破坏性重建 + 自研无 Navigation 路由。会丢失升级用户数据与系统返回手势支持。
3. **路线 3（已放弃）**：不改库表，复用 `last_updated_millis` 模拟学习日期、`custom_books` 复制多词本。会导致收藏覆盖学习日期、多词本数据冗余失真、旧转场仍有残影。

### 1.4 技术栈（对齐仓库 `gradle/libs.versions.toml` 现状）

| 层次 | 选型与锁定版本 | 说明 |
| :--- | :--- | :--- |
| **语言与构建** | Kotlin `2.2.21` / AGP `8.13.2` / KSP `2.2.21-2.0.5` / JDK 17 | `compileSdk = 36`, `targetSdk = 35`, `minSdk = 26` |
| **UI 与动效** | Jetpack Compose BOM `2026.06.01` + Material 3 + `material-icons-extended` | 极简深浅色令牌 + 弹簧按压与星标动效 |
| **页面导航** | `androidx.navigation:navigation-compose:2.9.8` | 顶层 3-Tab 保活容器 + 子页面零淡出实底滑入 |
| **本地数据库** | Room `2.8.5`（双库物理分离：`CatalogDatabase` v1 只读 + `UserDatabase` v2 读写） | `MIGRATION_1_2` 严格兼容 Android API 26 SQLite |
| **配置与小组件** | DataStore Preferences `1.2.1` / Jetpack Glance `1.2.0` / WorkManager `2.10.5` | 纯手动 `AppContainer` 依赖注入 |
| **序列化与测试** | `kotlinx-serialization-json:1.9.0` / JUnit `4.13.2` / `kotlinx-coroutines-test:1.10.2` | JVM 快速单测全覆盖核心数据、引擎、索引与备份逻辑 |

### 1.5 非目标（Non-Goals）与全局约束（Global Constraints）

**非目标**：本初版不提供应用内全屏翻卡背词页；不接入联网词典、柯林斯商业词典、用户登录、会员酷币与云同步；不添加词表底部“随身听/听写/随手拼/PDF导出”功能条。

**全局约束（每个任务隐式遵循）**：
1. **Android 14/15/16 合规**：`minSdk = 26`, `targetSdk = 35`, `compileSdk = 36`，严禁触发 `SecurityException` 或 `ForegroundServiceStartNotAllowedException`。
2. **零网络依赖**：不申请 `INTERNET` 权限，100% 本地离线运行。
3. **息屏零耗电与零误计时**：息屏或锁屏期间，悬浮条帧循环（`withFrameNanos`）、Flash 定时协程与学习时长计时协程全部挂起，不持有 `WakeLock`。
4. **不抢焦点原则**：悬浮条收起态与滚动态始终保持 `FLAG_NOT_FOCUSABLE`，绝不抢占宿主 App 键盘焦点与返回键。
5. **零画面残留硬约束**：所有顶层 Tab 与二级路由页面根容器必须显式绘制完全不透明背景色；所有转场禁用半透明交叉淡出（`fadeIn` / `fadeOut`）。
6. **单一事实源**：收藏归属以 `wordbook_entries` 为唯一事实源；学习进度以 `word_progress` 为唯一事实源；主应用、悬浮条、小组件全部经由 `WordPlaybackCoordinator` 与 `WordRepository` 读写。
7. **无损升级与词库隔离**：不改动 `assets/databases/word_catalog.db` 文件结构（仅在 `CatalogDao` 新增只读查询）；`UserDatabase` v1 → v2 通过显式事务迁移完整保留旧版数据。

---

## 二、极简设计系统、交互规格与信息架构

### 2.1 深浅双色极简设计令牌（`WordBarTheme.kt`）

支持 `ThemeMode.LIGHT`、`ThemeMode.DARK`、`ThemeMode.SYSTEM`，`MainActivity` 实时联动状态栏与导航栏图标亮暗（`enableEdgeToEdge` + `SystemBarStyle`）：

| 语义令牌 | 深色主题（Dark） | 浅色主题（Light） | 用途 |
| :--- | :--- | :--- | :--- |
| `background` | `#0B0D10` | `#F6F7F9` | 全页不透明底色（防止残影透出） |
| `surface` | `#15181E` | `#FFFFFF` | 卡片、搜索框、底栏、设置分组容器 |
| `surfaceVariant` | `#1E222B` | `#ECEFF4` | 按钮次级底色、芯片底色、展开态背景 |
| `outlineVariant` | `#262B35` | `#E3E7EE` | 极细 1dp 边框与分割线 |
| `onBackground` / `onSurface` | `#F2F4F8` | `#14181F` | 单词标题、主数值、主标签 |
| `onSurfaceVariant` | `#8E97A8` | `#646E7F` | 音标、次要计数、日期分组头 |
| `primary`（强调蓝） | `#3A95EC` | `#1F7AE0` | 选中态、收藏星标、进度条、激活态指示 |
| `primaryContainer` | `#16293D` | `#E6F0FC` | 激活态「学习/回顾」按钮底色、定位高亮闪烁色 |
| `destructive` | `#E55353` | `#D93B3B` | 删除确认、清空记录 |

> 悬浮条自身继续保留 `ThemePalette` 6 套配色（晴空蓝 / 优雅紫 / 青翠绿 / 活力橙 / 暗夜灰 / 跟随系统），与主应用深浅主题独立配置。

### 2.2 动效与零残影转场规范（`MinimalMotion.kt`）

1. **按压弹性动效（`bounceClickable` / `BounceSurface`）**：
   - 按下通过 `animateFloatAsState(spring(dampingRatio = 0.65f, stiffness = 650f))` 缩放至 `0.96f`，抬手回弹至 `1.0f`，并伴随轻触觉反馈；
   - 主页「学习 / 回顾」大按钮在对应悬浮条模式运行中时，呈现 `1.5dp` 强调色边框 + 右侧柔和脉动圆点（`alpha 0.35f ↔ 1.0f`, `1200ms`），清晰传达运行状态。
2. **星标收藏动效（`AnimatedStarButton`）**：
   - 单击切换收藏状态执行弹性弹跳（`1.0f → 1.28f → 1.0f`）+ 颜色平滑过渡（`180ms`）；支持 `combinedClickable(onClick, onLongClick)`。
3. **顶层 3-Tab 零残影切换**：
   - `MainTabsScreen` 维护当前 `MainTab`（`HOME` / `LIBRARY` / `STATS`），借助 `rememberSaveableStateHolder()` 保存三个 Tab 的列表滚动位置与状态；
   - 切换 Tab 时直接替换不透明内容区（**不使用 `Crossfade` 也不叠加透明旧帧**），底栏选中图标带 `0.90f → 1.0f` 轻弹簧动效，响应 < 16ms、彻底杜绝画面残留。
4. **二级页面实底水平推入转场（`NavHost`）**：
   - `enterTransition`: `slideInHorizontally(tween(200, FastOutSlowInEasing)) { it }`
   - `exitTransition`: `slideOutHorizontally(tween(200, FastOutSlowInEasing)) { -(it * 0.22f).toInt() }`（禁止 `fadeOut`）
   - `popEnterTransition`: `slideInHorizontally(tween(180, FastOutSlowInEasing)) { -(it * 0.22f).toInt() }`
   - `popExitTransition`: `slideOutHorizontally(tween(180, FastOutSlowInEasing)) { it }`
   - 每个子页面根部统一包裹 `Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background)`。

### 2.3 应用信息架构与完整路由树

```mermaid
flowchart LR
    Tabs["MainTabsScreen (3-Tab 保活底栏)"]
    Tabs --> TabHome["Tab 1: 主页 (Home)"]
    Tabs --> TabLib["Tab 2: 词书 (Library)"]
    Tabs --> TabStats["Tab 3: 统计 (Stats)"]

    TabHome -->|"左上角头像"| Settings["settings (用户设置)"]
    TabHome -->|"中部搜索框"| Search["search (查词与历史)"]
    TabHome -->|"学习 / 回顾"| Overlay["OverlayWordService (桌面悬浮条)"]

    Search -->|"点击词条"| Detail["word_detail/{wordLower} (极简释义页)"]

    TabLib -->|"在学词书"| ActiveBook["library/active_book (A-Z 全词表)"]
    TabLib -->|"近日已学"| Recent["library/recent (今/昨/前天)"]
    TabLib -->|"全部已学"| AllLearned["library/all_learned (日期分组)"]
    TabLib -->|"单词本"| Wordbooks["library/wordbooks (生词本+自建)"]

    AllLearned -->|"按日期筛选"| DateFilter["library/date_filter (日期多选)"]
    Wordbooks -->|"进入词本"| WBDetail["library/wordbook/{bookId} (词本详情)"]

    ActiveBook -->|"点击详情"| Detail
    Recent -->|"点击详情"| Detail
    AllLearned -->|"点击详情"| Detail
    WBDetail -->|"点击详情"| Detail

    TabStats -->|"换本词书"| DictPicker["DictPickerSheet (内置+导入词书)"]
```

### 2.4 全页面 ASCII 线框图

```text
[1] Tab 1：主页面（极简纯色深/浅底，无冗余说明文字）
+-----------------------------------+
|  (头像)                           |  ← 左上角 40dp 圆形用户设置入口
|                                   |
|                                   |
|     +-----------------------+     |  ← 中部搜索框（替代参考图“签到”）
|     |  🔍  搜索单词...       |     |     点击进入全屏搜索页
|     +-----------------------+     |
|                                   |
|                                   |
|    +-------------------------+    |  ← 宽占屏幕 3/4，偏下居中
|    |  学习             4895  |    |     运行 LEARN 时高亮边框 + 脉动点
|    +-------------------------+    |
|            (14dp 间距)            |
|    +-------------------------+    |  ← 宽占屏幕 3/4，位于学习下方
|    |  回顾             1113  |    |     运行 REVIEW 时高亮边框 + 脉动点
|    +-------------------------+    |
|                                   |
+-----------------------------------+
|    [🎓]        [🗂]        [📊]   |  ← 3-Tab 极简图标底栏
+-----------------------------------+

[2] 搜索页（无输入展示搜索历史；输入实时推荐联想）
+-----------------------------------+
|  [🔍 devel             (×)]  取消 |
+-----------------------------------+
|  develop   vi.vt. 发展，成长... ★ |  ← 单击星标直存生词本；长按多本归类
|  developed adj. 发达的；先进... ☆ |
|  developer n. 开发商；开发者    ☆ |
|  developing adj. 发展中的       ☆ |
+-----------------------------------+

[3] 极简单词释义页（仅单词、音标、释义、右上角收藏）
+-----------------------------------+
|  ‹                             ★  |  ← 返回 + 右上角收藏星标（长按归类）
+-----------------------------------+
|                                   |
|  develop                          |  ← 32sp 粗体
|  [美 🔊 /dɪˈveləp/]  [英 🔊 ...]  |  ← 点击朗读
|                                   |
|  vi. vt.  (使) 发展，成长；加强    |
|  vt.      开发，研制；阐明；冲洗   |
|                                   |
+-----------------------------------+

[4] Tab 2：词书入口页（4 项入口，极简卡片分组）
+-----------------------------------+
|  +-----------------------------+  |
|  | [📖] 在学词书       6023词 › |  |
|  +-----------------------------+  |
|  +-----------------------------+  |
|  | [📅] 近日已学         12词 › |  |  ← 近 3 天合计词数
|  |-----------------------------|  |
|  | [✓ ] 全部已学       1128词 › |  |  ← 全局累计已学词数
|  +-----------------------------+  |
|  +-----------------------------+  |
|  | [📒] 单词本            2本 › |  |  ← 含生词本 + 自建本总数
|  +-----------------------------+  |
+-----------------------------------+

[5] 在学词书 / 近日已学 / 全部已学 / 单词本详情（统一词表交互）
+-----------------------------------+
|  ‹   大学英语四级    [🔍] [👁]    |  ← 词内搜索定位跳转 + 眼标全显/全隐释义
+-----------------------------------+     （近日已学标题为 [今天 ▼] 下拉筛选）
|  4895词             [按日期筛选]  |  ← “按日期筛选”仅在全部已学页显示
+-----------------------------------+
|  abandon                          |  ← 默认隐藏释义（眼标打开时全显释义）
|-----------------------------------|
|  ability  /əˈbɪləti/         🔊   |  ← 单击展开：音标+朗读+释义+星标+详情
|  n. 能力，才能               ★ ›  |
|-----------------------------------|
|  able                             |
+-----------------------------------+

[6] Tab 3：词书选择与统计页
+-----------------------------------+
|  当前词书             [换本词书]  |
|  +-----------------------------+  |
|  |  大学英语四级                |  |
|  |  ████████░░░░░░░░░░░░░░░░   |  |
|  |  已学习 1129    总词数 6023  |  |
|  +-----------------------------+  |
|                                   |
|  学习统计                         |
|  +-----------------------------+  |
|  | 今日学习 18词   今日回顾 42词 |  |
|  | 累计已学 1129词 连续学习 12天 |  |
|  | 今日时长 15分   累计时长 420分|  |
|  +-----------------------------+  |
|  +-----------------------------+  |
|  | 趋势    [学习|回顾] [7天|30天]|  |
|  |   ▁ ▃ ▅ ▂ ▆ █ ▄             |  |
|  +-----------------------------+  |
+-----------------------------------+

[7] 悬浮条与悬浮详情卡（精简版，移除认识/不熟悉，仅保留收藏）
+-------------------------------------------------------------------+
| (Aa)  abruptly  /əˈbrʌptli/  adv. 突然地          [||] [★] [❯]   |
| =====================-------------------------------------------- | ← 本词书学习进度
+-------------------------------------------------------------------+
| abruptly                                           [第 12/4544 词] |
| [US /ə'brʌptli/ 🔊]   [UK /ə'brʌptlɪ/ 🔊]                         |
| adv.  突然地；唐突地                                               |
| [   ‹ 上一词   ]      [   ★ 收藏   ]      [   下一词 ›   ]         |
+-------------------------------------------------------------------+
```

### 2.5 悬浮条与「学习 / 回顾」状态机

```mermaid
stateDiagram-v2
    [*] --> IDLE : "悬浮条关闭"
    IDLE --> RUNNING_LEARN : "点主页「学习」(未学 > 0)"
    IDLE --> RUNNING_REVIEW : "点主页「回顾」(已学 > 0)"

    RUNNING_LEARN --> IDLE : "再点主页「学习」/ 磁贴关闭 / 停止服务"
    RUNNING_LEARN --> RUNNING_REVIEW : "点主页「回顾」(已学 > 0) 或未学词学完自动切换"

    RUNNING_REVIEW --> IDLE : "再点主页「回顾」/ 磁贴关闭 / 停止服务"
    RUNNING_REVIEW --> RUNNING_LEARN : "点主页「学习」(未学 > 0)"
```

- **学习判定时机**：在 `StudySessionMode.LEARN` 下，调用 `nextWord(recordStudyProgress = true)`（跑马灯滚完一轮、定时静止倒计时结束、左滑/点下一词、通知栏下一词、桌面小组件下一词）时，先将当前展示结束的词 `W` 标记为已学习（若 `W` 尚未学过，则写入 `learned_date = today`、`learned_millis = now`、`seen_count += 1`，当日 `learned_count += 1`、`shown_count += 1`），把 `W` 压入会话回退栈并移出当前未学池，再推进下一词。
- **回顾判定时机**：在 `StudySessionMode.REVIEW` 下，推进下一词时仅更新 `last_reviewed_millis = now`、`seen_count += 1`、当日 `reviewed_count += 1`、`shown_count += 1`，**绝不覆盖 `learned_date` 与 `learned_millis`**。
- **回看上一词**：在 `LEARN` 模式调用 `prevWord()` 时，优先从会话回退栈取出刚展示过的词（同时把当前词压入前进恢复栈），不取消其已学状态；再次推进经过该已学词时，因 `learned_date != null` 幂等跳过重复记学习，并从前进恢复栈无缝接回原未学队列。
- **活跃学习时长统计**：`OverlayWordService` 仅在 `overlayVisible && screenInteractive && !keyguardLocked && !snapshot.isPaused` 时累计活跃秒数，每 30 秒及暂停/息屏/销毁时批量刷新写入 `daily_stats.study_seconds`。

---

## 三、系统架构、目录变更与核心接口契约

### 3.1 Proposed Changes（按依赖层自底向上分组）

所有路径基于 `wordbar-android/app/src/main/java/io/github/wordbar/`：

#### 1. 领域模型层（`model/`）
- **[MODIFY] `model/WordModels.kt`**：移除 `VirtualDictKeys`；`DictMeta` 将 `knownCount` 更名为 `learnedCount` 并提供 `unlearnedCount`；新增 `WordbookMeta`、`SearchHistoryItem`。
- **[MODIFY] `model/ProgressModels.kt`**：移除 `MasteryStatus`；重构 `WordProgress`、`DailyStat`、`DateWordCount`、`StatsSummary`、`ActiveBookProgress` 与 `StatsCalculator`。
- **[MODIFY] `model/SettingsModels.kt`**：新增 `ThemeMode { SYSTEM, LIGHT, DARK }`、`StudySessionMode { LEARN, REVIEW }`；`DisplaySettings` 新增 `themeMode`、`sessionMode`、`userNickname`，移除 `skipKnown`、`boostUnknown`、`dailyGoal`；`BarButtons` 移除 `showKnown`、`showUnknown`，默认开启 `showPause = true, showFavorite = true, showDock = true`（兼容解码旧 bitmask）。
- **[MODIFY] `model/PlaybackState.kt`**：`PlaybackSnapshot` 新增 `sessionMode`、`isCurrentFavorite`、`activeBookLearnedCount`、`activeBookUnlearnedCount`、`activeBookTotalCount`、`todayLearned`、`todayReviewed`，移除 `canUndoMark`、`dailyGoal`、`todayShown`。

#### 2. 数据持久化层（`data/`）
- **[MODIFY] `data/catalog/CatalogDao.kt`**：新增 `getWordsForDictAlphabetical(dictKey: String)`（`ORDER BY word_lower COLLATE NOCASE ASC`）与 `getFirstWordByLower(wordLower: String)`。
- **[MODIFY] `data/user/UserEntities.kt`**：重构 `WordProgressEntity`、`DailyStatEntity`；新增 `WordbookEntity`、`WordbookEntryEntity`、`SearchHistoryEntity`；保持 `CustomBookEntity`、`CustomWordEntity` 不变。
- **[MODIFY] `data/user/UserDao.kt`**：新增日期筛选、多单词本 CRUD 与关联条目管理、搜索历史 upsert/list/trim/clear、学习时长累加、自定义词书按 A–Z 排序查询。
- **[MODIFY] `data/user/UserDatabase.kt`**：版本升至 `version = 2`，实现 `MIGRATION_1_2`（API 26 兼容建新表迁数据）与 `Callback.onCreate` 预置默认「生词本」，导出 `schemas/.../2.json`。
- **[MODIFY] `data/prefs/SettingsRepository.kt`**：新增 `theme_mode`、`session_mode`、`user_nickname` 持久化，平滑忽略废弃键。
- **[MODIFY] `data/WordRepository.kt`**：升级接口与 `RoomWordRepository`，完整支撑学习/回顾记录、活跃秒数累加、多单词本、日期筛选（自动过滤孤立词条）、A–Z 全词表、搜索历史、词书未学/已学实时计数 Flow。
- **[MODIFY] `data/DictImporterExporter.kt`**：导出升级至 `BackupPayloadV3`，兼容导入旧版 v1/v2 备份与 PC `config.json`。

#### 3. 核心播放与学习引擎层（`engine/`）
- **[DELETE] `engine/SpacedRepetition.kt`**
- **[MODIFY] `engine/StudyQueueEngine.kt`**：移除 `skipKnown`、`boostUnknown`、`enqueueSoon`、`fellBackBecauseAllKnown`，保留 `SEQ/RAND` 队列核心操作。
- **[MODIFY] `engine/WordPlaybackCoordinator.kt`**：实现 `prepareSession(mode)`、自动标记已学/回顾、会话级回退/前进栈、`LEARN` 学完自动切 `REVIEW`、切词书/清空记录空模式自动兜底、收藏状态与词书计数实时同步、`addStudySeconds`。

#### 4. 悬浮条、桌面小组件与系统入口层（`overlay/`, `widget/`, `system/`）
- **[MODIFY] `overlay/ui/FloatingBarContent.kt`**：移除认识/不熟悉按钮与撤回逻辑；星标绑定 `snapshot.isCurrentFavorite`；底部 2dp 进度条展示当前词书学习进度。
- **[MODIFY] `overlay/ui/WordDetailCard.kt`**：移除认识/不熟悉/重置/撤回与掌握度徽章，底部精简为 `上一词` / `收藏` / `下一词`。
- **[MODIFY] `overlay/ui/OverlayRoot.kt` & `overlay/OverlayWordService.kt`**：移除 mastery 回调；新增活跃亮屏学习时长协程（每 30s 及暂停/息屏/销毁刷盘）；通知栏精简为 `词书名 · 今日学习 X · 回顾 Y`。
- **[MODIFY] `widget/WordBarCompactWidget.kt`、`WordBarCardWidget.kt`、`WidgetActions.kt`、`WidgetRefreshWorker.kt`**：移除 `MarkKnownAction` / `MarkUnknownAction`；精简为「上一词 / 收藏 / 朗读 / 下一词」。
- **[MODIFY] `system/WordBarTileService.kt` & `res/xml/shortcuts.xml`**：磁贴启动自动兜底非空模式；「生词本」快捷入口直达 `library/wordbook/default_vocab`。

#### 5. 极简 UI 与无残影导航层（`ui/`）
- **[MODIFY] `ui/theme/WordBarTheme.kt`**：落地 §2.1 深浅双色极简令牌与 `ThemeMode`。
- **[NEW] `ui/components/MinimalMotion.kt`**：`bounceClickable`、`BounceSurface`、`AnimatedStarButton`、`ActivePulseDot`。
- **[NEW] `ui/components/WordbookPickerSheet.kt`**：多单词本归类底部抽屉（支持弹窗内新建单词本）。
- **[NEW] `ui/components/WordListScaffold.kt`**：统一词表内核 + `WordListRowMapper`（搜索定位跳转高亮、眼标全显/全隐释义、单击行内展开、星标单/长按）。
- **[MODIFY] `ui/navigation/MainNavHost.kt` & `ui/MainActivity.kt`**：3-Tab 保活不透明容器 + 子页面零淡出实底滑入；动态更新系统栏亮暗样式。
- **[MODIFY] `ui/home/HomeScreen.kt`**：极简主页（左上角头像、中部搜索框、偏下竖排 3/4 宽「学习 / 回顾」大按钮与运行态动效）。
- **[NEW] `ui/search/SearchScreen.kt` & `ui/detail/WordDetailScreen.kt`**：全屏查词与历史页；极简释义页。
- **[NEW] `ui/library/LibraryTabScreen.kt`、`ActiveBookWordsScreen.kt`、`RecentLearnedScreen.kt`、`AllLearnedScreen.kt`、`DateFilterScreen.kt`、`WordbooksScreen.kt`、`WordbookDetailScreen.kt`**。
- **[DELETE] `ui/dicts/DictsScreen.kt`**
- **[MODIFY] `ui/stats/StatsScreen.kt` & `ui/settings/SettingsScreen.kt`**：第三页（词书选择 + 统计概览与柱状图）；左上角用户设置页。

### 3.2 核心接口签名与契约

```kotlin
// model/SettingsModels.kt
enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class StudySessionMode { LEARN, REVIEW }

// model/ProgressModels.kt
data class WordProgress(
    val wordLower: String,
    val learnedDate: String? = null,      // 'YYYY-MM-DD'，null 表示未学
    val learnedMillis: Long = 0L,
    val lastReviewedMillis: Long = 0L,
    val seenCount: Int = 0,
) {
    val isLearned: Boolean get() = !learnedDate.isNullOrBlank()
}

data class DailyStat(
    val dateKey: String,                  // 'YYYY-MM-DD'
    val learnedCount: Int = 0,
    val reviewedCount: Int = 0,
    val studySeconds: Int = 0,
    val shownCount: Int = 0,
)

data class DateWordCount(val dateKey: String, val count: Int)

data class ActiveBookProgress(
    val dictKey: String,
    val dictName: String,
    val totalCount: Int,
    val learnedCount: Int,
) {
    val unlearnedCount: Int get() = (totalCount - learnedCount).coerceAtLeast(0)
}

// model/WordModels.kt
data class WordbookMeta(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    val wordCount: Int,
    val createdMillis: Long,
)

data class SearchHistoryItem(
    val wordLower: String,
    val displayWord: String,
    val searchedMillis: Long,
)

// model/PlaybackState.kt
data class PlaybackSnapshot(
    val currentWord: WordEntry? = null,
    val isCurrentFavorite: Boolean = false,
    val dictKey: String = "CET4",
    val dictName: String = "大学英语四级",
    val sessionMode: StudySessionMode = StudySessionMode.LEARN,
    val activeBookLearnedCount: Int = 0,
    val activeBookUnlearnedCount: Int = 0,
    val activeBookTotalCount: Int = 0,
    val queueIndex: Int = 0,
    val queueTotal: Int = 0,
    val todayLearned: Int = 0,
    val todayReviewed: Int = 0,
    val isPaused: Boolean = false,
    val isOverlayRunning: Boolean = false,
    val toastMessage: String? = null,
)

// engine/WordPlaybackCoordinator.kt
enum class SessionStartResult { STARTED, EMPTY_UNLEARNED, EMPTY_LEARNED }

interface WordPlaybackCoordinator {
    val snapshot: StateFlow<PlaybackSnapshot>
    val settings: StateFlow<DisplaySettings>
    suspend fun ensureInitialized()
    suspend fun updateSettings(transform: (DisplaySettings) -> DisplaySettings): DisplaySettings
    suspend fun switchDict(dictKey: String)
    suspend fun prepareSession(mode: StudySessionMode): SessionStartResult
    suspend fun nextWord(
        recordStudyProgress: Boolean = true,
        allowAutoSpeak: Boolean = true,
        syncWidgetImmediately: Boolean = true,
    ): WordEntry?
    suspend fun prevWord(): WordEntry?
    suspend fun toggleFavorite(wordLower: String): Boolean
    suspend fun addStudySeconds(deltaSeconds: Int)
    suspend fun jumpToWord(word: WordEntry)
    fun setPaused(paused: Boolean)
    fun togglePaused()
    fun setOverlayRunning(running: Boolean)
    fun speakCurrent(accentOverride: Accent? = null)
    fun speakText(text: String, accentOverride: Accent? = null)
    fun clearToast()
    suspend fun resetAllProgress()
    suspend fun refreshAfterExternalDataChange()
}
```

---

## 四、数据模型与 Room v1 → v2 无损迁移设计

### 4.1 `UserDatabase` v2 表结构 DDL

`CatalogDatabase`（`word_catalog.db`）保持 v1 零变更。`UserDatabase`（`user_learning.db`）升级至 `version = 2`：

```sql
-- 1. 单词学习进度表（纯学习记录，收藏完全解耦至 wordbook_entries）
CREATE TABLE word_progress (
    word_lower           TEXT NOT NULL PRIMARY KEY,
    learned_date         TEXT,                     -- 'YYYY-MM-DD'，NULL 表示未学习
    learned_millis       INTEGER NOT NULL DEFAULT 0,
    last_reviewed_millis INTEGER NOT NULL DEFAULT 0,
    seen_count           INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX idx_progress_learned_date ON word_progress(learned_date);

-- 2. 每日统计表（拆分学习、回顾与活跃时长）
CREATE TABLE daily_stats (
    date_key       TEXT NOT NULL PRIMARY KEY,      -- 'YYYY-MM-DD'
    learned_count  INTEGER NOT NULL DEFAULT 0,
    reviewed_count INTEGER NOT NULL DEFAULT 0,
    study_seconds  INTEGER NOT NULL DEFAULT 0,
    shown_count    INTEGER NOT NULL DEFAULT 0
);

-- 3. 单词本表（默认内置 id = 'default_vocab' 名称 '生词本'）
CREATE TABLE wordbooks (
    id             TEXT NOT NULL PRIMARY KEY,
    name           TEXT NOT NULL,
    is_default     INTEGER NOT NULL DEFAULT 0,
    created_millis INTEGER NOT NULL DEFAULT 0,
    sort_order     INTEGER NOT NULL DEFAULT 0
);

-- 4. 单词本-单词 多对多关联表（收藏唯一事实源）
CREATE TABLE wordbook_entries (
    book_id      TEXT NOT NULL,
    word_lower   TEXT NOT NULL,
    added_millis INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (book_id, word_lower),
    FOREIGN KEY (book_id) REFERENCES wordbooks(id) ON DELETE CASCADE
);
CREATE INDEX idx_wb_entries_word ON wordbook_entries(word_lower);
CREATE INDEX idx_wb_entries_book_added ON wordbook_entries(book_id, added_millis);

-- 5. 主页查词历史表
CREATE TABLE search_history (
    word_lower      TEXT NOT NULL PRIMARY KEY,
    display_word    TEXT NOT NULL,
    searched_millis INTEGER NOT NULL
);
CREATE INDEX idx_search_history_time ON search_history(searched_millis);

-- 6. custom_books & custom_words 保持 v1 结构不变（兼容外部 JSON/CSV 导入）
```

### 4.2 `MIGRATION_1_2` 迁移策略（严格兼容 Android API 26 SQLite）

Android 8.0–12（`minSdk = 26`）内置 SQLite 不支持 `ALTER TABLE DROP COLUMN`。迁移脚本采用标准「建新表 → 迁数据 → 删旧表 → 重命名 → 建索引」步骤：

1. 创建 `wordbooks`、`wordbook_entries`、`search_history` 表与全部索引，并预置默认生词本 `('default_vocab', '生词本', 1, 0, 0)`。
2. 将 v1 `word_progress` 中 `is_favorite = 1` 的词条迁入 `wordbook_entries`（`book_id = 'default_vocab'`，`added_millis = last_updated_millis`）。
3. 创建 `word_progress_new`，将 v1 `word_progress` 中 `mastery = 'KNOWN'` 的词条迁入并计算 `learned_date = CASE WHEN last_updated_millis > 0 THEN date(last_updated_millis / 1000, 'unixepoch', 'localtime') ELSE date('now', 'localtime') END`、`learned_millis = last_updated_millis`、`seen_count = seen_count`；丢弃仅收藏未学习的旧行（已迁至生词本）；删除旧 `word_progress`、重命名新表并建 `idx_progress_learned_date`。
4. 创建 `daily_stats_new`，复制 `date_key`、`shown_count`，将旧 `marked_count` 迁入 `learned_count`，`reviewed_count = 0`、`study_seconds = 0`；删除旧 `daily_stats` 并重命名新表。
5. `custom_books` 与 `custom_words` 完整保留。

---

## 五、Review Focus：最易翻车的 6 个边界场景与回归测试绑定

1. **收藏未学词误标为已学，或回顾覆盖首次学习日期**：在搜索页/词表/悬浮条收藏未学词不得设置 `learned_date`；次日回顾旧词不得改写原 `learned_date`。（绑定 **Task 1.2** 与 **Task 2.2** 单测）
2. **「学习」学完最后一词 / 「回顾」0 已学词 / 切词书导致当前模式为空**：学完最后一词自动切至 `REVIEW` 并提示；0 已学词启动 `REVIEW` 返回 `EMPTY_LEARNED` 拦截提示；切词书或清空进度导致当前模式池为空时自动兜底至非空模式。（绑定 **Task 2.1** 与 **Task 2.2** 单测）
3. **「学习」模式刚划过一个词后立即点「上一词」**：`prevWord()` 通过会话回退栈回到刚才刚学过的词，再次前进时不重复累加 `learned_count`。（绑定 **Task 2.2** 单测）
4. **删除自建单词本级联清理与默认「生词本」保护**：删除自建词本仅删除该词本关联条目，不影响「生词本」及其他词本；任何接口都禁止删除/改名 `default_vocab`；「清空学习记录」不破坏单词本。（绑定 **Task 1.2** 单测）
5. **词表内搜索跳转在「日期分组列表（全部已学）」中的索引定位**：带日期分组头的列表把目标 `wordLower` 精确映射到含分组头偏移量的 `LazyColumn` 行号，避免滚偏或越界。（绑定 **Task 4.1** 单测）
6. **切页残影与深浅主题状态栏反色**：快速连点底栏 3 Tab 或频繁推入/返回二级页零残影；浅色模式状态栏图标自动深色、深色模式自动浅色。（绑定 **Task 3.1** 静态审查 + 真机验收）

---

## 六、分阶段里程碑与可执行 TDD 任务清单

> **执行约定**：共 5 个里程碑（M0–M5）、13 个原子任务。每个任务都对应一次独立可编译、测试全绿的 Git Commit。

### Milestone 0：基线保护

#### Task 0.1：保全仓库现有 v1.0.0 未提交基线并创建重构分支
- **Files**: Git 操作（不改业务代码）
- **Steps**:
  - [ ] 在 `wordbar-android` 运行 `.\gradlew testDebugUnitTest` 确认当前基线可编译、测试全绿。
  - [ ] 将当前未提交的 v1.0.0 优化改动提交为基线快照，并切出 `feat/v2-minimal-redesign` 分支，确保随时可回滚至 v1.0.0。

---

### Milestone 1：数据模型、Room v1→v2 迁移与仓储升级

#### Task 1.1：重构领域模型、统计计算器与 DataStore 配置
- **Files**:
  - Modify: `model/WordModels.kt`, `model/ProgressModels.kt`, `model/SettingsModels.kt`, `model/PlaybackState.kt`
  - Modify: `data/prefs/SettingsRepository.kt`
  - Modify: `test/.../data/StatsCalculatorTest.kt`, `test/.../data/SettingsClampTest.kt`
- **Steps**:
  - [ ] 更新 `StatsCalculatorTest`：验证 `learnedCount` / `reviewedCount` / `studySeconds` 汇总、有学习或回顾均计连续学习天数、7/30 天补零对齐。
  - [ ] 更新 `SettingsClampTest`：验证 `ThemeMode` / `StudySessionMode` / `userNickname` 读写默认值，验证含废弃 `BIT_KNOWN`/`BIT_UNKNOWN` 的旧 `BarButtons` 位掩码无损解码。
  - [ ] 运行 `.\gradlew testDebugUnitTest --tests "*.StatsCalculatorTest" --tests "*.SettingsClampTest"` 确认红灯。
  - [ ] 实现 4 个模型文件与 `SettingsRepository.kt`。
  - [ ] 重跑单测确认全绿。
  - [ ] Commit: `refactor(model): simplify progress model to learned dates, wordbooks, and theme mode`

#### Task 1.2：实现 Room `UserDatabase` v2、`MIGRATION_1_2` 与 `RoomWordRepository`
- **Files**:
  - Modify: `data/catalog/CatalogDao.kt`
  - Modify: `data/user/UserEntities.kt`, `data/user/UserDao.kt`, `data/user/UserDatabase.kt`
  - Modify: `data/WordRepository.kt`
  - Modify: `test/.../data/RoomWordRepositoryTest.kt`
  - Create: `test/.../data/WordbookAndHistoryTest.kt`
- **Steps**:
  - [ ] 编写 `WordbookAndHistoryTest` 与更新 `RoomWordRepositoryTest`：
    - 收藏未学词不写 `learnedDate`、不进入近日已学；
    - 首次 `markWordLearned` 写入 `learnedDate`，后续 `recordWordReviewed` 保持原 `learnedDate` 不变；
    - 默认「生词本」自动存在且禁止删除/重命名；多单词本多对多归属；删除自建单词本仅移除本词本关联；
    - `resetAllLearningData()` 清空学习进度、每日统计与搜索历史，保留所有单词本与词本条目；
    - 搜索历史按时间倒序、重复搜索去重置顶、上限 50 条裁剪、支持清空；
    - `getLearnedWordsByDates` 自动过滤已删除外部导入词书的孤立词；`getActiveBookWordsAlphabetical` 严格 A–Z 排序；`observeActiveBookProgress` 实时联动已学/未学数。
  - [ ] 运行单测确认红灯。
  - [ ] 在 `CatalogDao` 新增 A–Z 查询；实现 `UserEntities`、`UserDao`、`UserDatabase`（含 `MIGRATION_1_2` 与 `default_vocab` 预置回调）及 `RoomWordRepository`。
  - [ ] 运行 `.\gradlew testDebugUnitTest --tests "*.RoomWordRepositoryTest" --tests "*.WordbookAndHistoryTest"` 并核对 KSP 生成 `schemas/.../UserDatabase/2.json` 零警告。
  - [ ] Commit: `feat(data): upgrade UserDatabase to v2 with wordbooks, learned dates, and search history`

#### Task 1.3：升级 `DictImporterExporter` 至 Backup v3 并保持 v1/v2/PC 兼容
- **Files**:
  - Modify: `data/DictImporterExporter.kt`
  - Modify: `test/.../data/DictImporterExporterTest.kt`, `test/.../data/SearchAndBackupMergerTest.kt`
- **Steps**:
  - [ ] 更新单测：覆盖 v3 备份往返、旧 v2 备份与 PC `config.json` 导入转换（`KNOWN` → `learnedDate`、`fav` → `default_vocab`）、`OVERWRITE` 模式导入旧备份不误删 v2 自建词本。
  - [ ] 实现 `DictImporterExporter.kt` 与 `BackupMerger`。
  - [ ] 运行 `.\gradlew testDebugUnitTest --tests "*.DictImporterExporterTest" --tests "*.SearchAndBackupMergerTest"` 确认全绿。
  - [ ] Commit: `feat(backup): upgrade backup format to v3 with wordbooks and legacy compatibility`

---

### Milestone 2：学习/回顾引擎、悬浮条与小组件同步精简

#### Task 2.1：精简 `StudyQueueEngine` 并删除 `SpacedRepetition`
- **Files**:
  - Delete: `engine/SpacedRepetition.kt`
  - Modify: `engine/StudyQueueEngine.kt`
  - Modify: `test/.../engine/StudyQueueEngineTest.kt`
- **Steps**:
  - [ ] 重写 `StudyQueueEngineTest`：覆盖 `SEQ`/`RAND` 队列、`removeAllAndAdvance` 移出当前词指向下一词、移出最后一词返回 `wrapped = true` 且 `size() == 0`、空队列保护。
  - [ ] 删除 `SpacedRepetition.kt`，精简 `StudyQueueEngine.kt`。
  - [ ] 运行 `.\gradlew testDebugUnitTest --tests "*.StudyQueueEngineTest"` 通过。
  - [ ] Commit: `refactor(engine): streamline StudyQueueEngine for Learn/Review queues`

#### Task 2.2：升级 `WordPlaybackCoordinator`（双模式队列、自动记学、会话回退栈、空模式兜底）
- **Files**:
  - Modify: `engine/WordPlaybackCoordinator.kt`
  - Modify: `test/.../engine/WordPlaybackCoordinatorTest.kt`
- **Steps**:
  - [ ] 更新 `WordPlaybackCoordinatorTest`：
    - `prepareSession(LEARN)` 仅加载未学词（全学完返回 `EMPTY_UNLEARNED`）；`prepareSession(REVIEW)` 仅加载已学词（0 已学返回 `EMPTY_LEARNED`）；
    - `LEARN` 推进自动标为当日已学、移出未学池并刷新 `activeBookLearnedCount/unlearnedCount` 与 `todayLearned`；
    - `LEARN` 学完最后一词自动切换 `REVIEW` 并提示 `"本词书已学完，切换回顾"`；
    - `LEARN` 刚推进后调用 `prevWord()` 通过回退栈回到刚学词，再次 `nextWord()` 无缝接回原未学词且不重复计学；
    - `REVIEW` 推进仅累加 `todayReviewed` 不改 `learnedDate`；
    - `switchDict()` / `resetAllProgress()` 当目标模式池为空时自动兜底切至非空模式；
    - `toggleFavorite()` 仅同步默认生词本与 `isCurrentFavorite`，不增加已学数。
  - [ ] 实现 `DefaultWordPlaybackCoordinator`。
  - [ ] 运行 `.\gradlew testDebugUnitTest --tests "*.WordPlaybackCoordinatorTest"` 通过。
  - [ ] Commit: `feat(engine): implement Learn/Review session lifecycle, back-stack, and auto-learned tracking`

#### Task 2.3：精简悬浮条 UI、增加息屏停表学习计时、同步更新 Glance 小组件与系统入口
- **Files**:
  - Modify: `overlay/ui/FloatingBarContent.kt`, `overlay/ui/WordDetailCard.kt`, `overlay/ui/OverlayRoot.kt`
  - Modify: `overlay/OverlayWordService.kt`
  - Modify: `widget/WordBarCompactWidget.kt`, `widget/WordBarCardWidget.kt`, `widget/WidgetActions.kt`, `widget/WidgetRefreshWorker.kt`
  - Modify: `system/WordBarTileService.kt`, `res/xml/shortcuts.xml`, `res/values/strings.xml`
- **Steps**:
  - [ ] 清理 `FloatingBarContent`、`WordDetailCard`、`OverlayRoot`、`OverlayWordService` 中所有认识/不熟悉按钮、徽章与撤回逻辑；底部进度条绑定当前词书已学比例；星标绑定 `snapshot.isCurrentFavorite`。
  - [ ] 在 `OverlayWordService` 新增活跃学习时长协程：仅在 `overlayVisible && screenInteractive && !keyguardLocked && !snapshot.isPaused` 时每秒计数，每 30 秒及暂停/息屏/`onDestroy` 刷盘至 `coordinator.addStudySeconds()`。
  - [ ] 更新 `WordBarCompactWidget`、`WordBarCardWidget`、`WidgetActions`：移除 `MarkKnownAction` / `MarkUnknownAction`，改为「上一词 / 收藏 / 朗读 / 下一词」，4×2 顶栏展示 `词书名 · 今日学 X · 顾 Y`。
  - [ ] 更新 `WordBarTileService` 与 `shortcuts.xml`（生词本直达 `default_vocab`）。
  - [ ] 运行 `.\gradlew testDebugUnitTest assembleDebug` 验证编译与全部单测通过。
  - [ ] Commit: `refactor(overlay,widget): remove mastery UI, add active study timer, and sync Glance widgets`

---

### Milestone 3：极简设计系统、零残影导航与主页面闭环

#### Task 3.1：极简深浅双色主题、动效组件库与无残影 3-Tab/子页面导航框架
- **Files**:
  - Modify: `ui/theme/WordBarTheme.kt`, `ui/MainActivity.kt`, `ui/navigation/MainNavHost.kt`
  - Create: `ui/components/MinimalMotion.kt`, `ui/components/WordbookPickerSheet.kt`
- **Steps**:
  - [ ] 在 `WordBarTheme.kt` 实现 §2.1 深/浅双色 `ColorScheme` 与 `ThemeMode` 解析。
  - [ ] 在 `MainActivity.kt` 按实际深浅态动态更新 `enableEdgeToEdge(statusBarStyle, navigationBarStyle)`。
  - [ ] 实现 `MinimalMotion.kt`（`bounceClickable`、`BounceSurface`、`AnimatedStarButton`、`ActivePulseDot`）与 `WordbookPickerSheet.kt`（多选归类 + 弹窗内新建词本）。
  - [ ] 重构 `MainNavHost.kt`：顶层 3-Tab 保活不透明切换 + 子页面零 `fadeIn/fadeOut` 实底水平滑入滑出（200ms / 180ms）。
  - [ ] 运行 `.\gradlew assembleDebug` 验证框架编译通过。
  - [ ] Commit: `feat(ui): build minimalist light/dark theme, motion kit, and ghost-free navigation`

#### Task 3.2：极简主页面（`HomeScreen`）、全屏搜索页（`SearchScreen`）与极简释义页（`WordDetailScreen`）
- **Files**:
  - Modify: `ui/home/HomeScreen.kt`
  - Create: `ui/search/SearchScreen.kt`
  - Create: `ui/detail/WordDetailScreen.kt`
- **Steps**:
  - [ ] 重写 `HomeScreen.kt`：左上角圆形头像入口、中部极简圆角搜索框、偏下居中竖排两个 `fillMaxWidth(0.75f)` 按钮（「学习」在上显示未学词数、「回顾」在下显示已学词数），无多余文字；接入方案 A 启停/切换悬浮条、自动权限授权拉起及运行态边框与呼吸点动效。
  - [ ] 实现 `SearchScreen.kt`：自动聚焦弹键盘；空输入显示搜索历史（含简短释义与实时星标 + 清空历史）；输入 150ms 防抖实时联想匹配；单击星标直存生词本、长按弹出 `WordbookPickerSheet`；点击词条记录历史并推入 `WordDetailScreen`。
  - [ ] 实现 `WordDetailScreen.kt`：极简布局，仅包含顶栏返回、右上角收藏星标（单/长按）、大号单词、美/英音标点击朗读胶囊与分词性释义列表。
  - [ ] 运行 `.\gradlew assembleDebug` 确认通过。
  - [ ] Commit: `feat(home,search): implement minimalist HomeScreen, SearchScreen, and WordDetailScreen`

---

### Milestone 4：第二页全套词表、第三页统计选书与用户设置

#### Task 4.1：实现统一高性能词表内核 `WordListScaffold` 与索引映射单测
- **Files**:
  - Create: `ui/components/WordListScaffold.kt`
  - Create: `test/.../ui/WordListIndexMapperTest.kt`
- **Steps**:
  - [ ] 编写 `WordListIndexMapperTest`：验证扁平 A–Z 列表与按日期分组列表构建行模型后，任意搜索命中的 `wordLower` 精确映射到含分组头偏移量的 `LazyColumn` 行号（锁定 Review Focus #5）。
  - [ ] 运行 `.\gradlew testDebugUnitTest --tests "*.WordListIndexMapperTest"` 确认红灯。
  - [ ] 实现 `WordListRowMapper` 与 `WordListScaffold.kt`（顶栏搜索框 + 选中后 `animateScrollToItem` 跳转并 1.2s 高亮自动展开、右上角眼标全显/全隐释义、单击行内展开、星标单/长按）。
  - [ ] 重跑单测确认绿灯。
  - [ ] Commit: `feat(library): build reusable WordListScaffold with in-list search jump and eye toggle`

#### Task 4.2：实现第二页（`LibraryTabScreen`）及全部二级词表页
- **Files**:
  - Create: `ui/library/LibraryTabScreen.kt`
  - Create: `ui/library/ActiveBookWordsScreen.kt`
  - Create: `ui/library/RecentLearnedScreen.kt`
  - Create: `ui/library/AllLearnedScreen.kt`
  - Create: `ui/library/DateFilterScreen.kt`
  - Create: `ui/library/WordbooksScreen.kt`
  - Create: `ui/library/WordbookDetailScreen.kt`
  - Delete: `ui/dicts/DictsScreen.kt`
- **Steps**:
  - [ ] 实现 `LibraryTabScreen.kt`：三组极简卡片（「在学词书」「近日已学 / 全部已学」「单词本」）实时显示数量。
  - [ ] 实现 `ActiveBookWordsScreen.kt`（当前词书 A–Z 全词表）、`RecentLearnedScreen.kt`（顶部今天/昨天/前天下拉选择器）、`AllLearnedScreen.kt` + `DateFilterScreen.kt`（日期倒序分组 + 年份分组日期多选筛选）、`WordbooksScreen.kt` + `WordbookDetailScreen.kt`（默认生词本 + 自建多单词本新建/重命名/删除/移出词条/搜索添加词条），全部复用 `WordListScaffold`。
  - [ ] 删除旧版 `DictsScreen.kt`，运行 `.\gradlew assembleDebug` 确认编译通过。
  - [ ] Commit: `feat(library): implement active book, recent/all learned with date filter, and multi-wordbooks`

#### Task 4.3：实现第三页（`StatsScreen` + 换本词书）与左上角「用户设置」（`SettingsScreen`）
- **Files**:
  - Modify: `ui/stats/StatsScreen.kt`
  - Modify: `ui/settings/SettingsScreen.kt`
- **Steps**:
  - [ ] 重写 `StatsScreen.kt`：上半区当前词书进度卡片 +「换本词书」底部抽屉（切换内置/导入词书、保留 JSON/CSV 本地导入与重命名/删除导入词书）；下半区统计概览（今日学习、今日回顾、累计已学、连续学习天数、今日/累计时长）+ 近 7/30 天 Canvas 柱状图（支持「学习 / 回顾」切换与点按/滑动查看明细）。
  - [ ] 重写 `SettingsScreen.kt`：顶栏返回 + 居中头像与可编辑昵称；分 4 组极简设置（外观主题含深/浅/跟随系统与悬浮条配色预览、悬浮条与发音偏好、桌面小组件与权限保活、数据备份恢复与清空记录），严格零多余说明文字。
  - [ ] 全页面文字审查，运行 `.\gradlew assembleDebug` 确认通过。
  - [ ] Commit: `feat(stats,settings): implement dict switcher stats screen and minimalist user settings`

---

### Milestone 5：全量回归验证、R8 构建与真机体验验收

#### Task 5.1：全量单测、Lint、Release R8 构建与实机验收
- **Files**:
  - Modify: `app/proguard-rules.pro`（按需核对新增 `@Serializable` 备份类 keep 规则）
- **Steps**:
  - [ ] 执行全量构建与测试命令，确保全部绿灯。
  - [ ] 按第七节清单在真机/模拟器完成逐项交互与覆盖升级验收。
  - [ ] 生成 `walkthrough.md` 交付验收报告。

---

## 七、验证与验收计划（Verification Plan）

### 7.1 Automated Tests

```powershell
# 1. 运行全部 JVM 单元测试（模型、迁移仓储、词本、搜索、备份、队列、协调器、手势、索引映射）
cd e:\工作区\Antigravity\日常-2\wordbar-android
.\gradlew testDebugUnitTest

# 2. 静态检查与 Debug / Release R8 全量构建验证
.\gradlew lintDebug assembleDebug assembleRelease
```

### 7.2 Manual Verification（真机 / 模拟器必测清单）

1. **极简深浅主题与零残影转场**：
   - 在左上角「用户设置 → 外观主题」切换深色 / 浅色 / 跟随系统，验证全应用及系统状态栏/导航栏图标同步清晰适配；
   - 快速连点底栏 3 Tab、高频推入/返回搜索页、释义页、词表页、设置页，目视确认干脆流畅、**零画面残留**；
   - 点击「学习 / 回顾」、收藏星标、卡片项，验证弹簧按压与触觉反馈自然。
2. **主页「学习 / 回顾」与悬浮条闭环（方案 A）**：
   - 核对主页布局：左上角头像、中部搜索框、偏下竖排两个 3/4 宽按钮（「学习」在上未学数、「回顾」在下已学数），页面无多余文字；
   - 点击「学习」启动悬浮条播放未学词，确认每切至下一词后主页未学 `-1`、已学 `+1`，且该词进入「近日已学 → 今天」与「全部已学」；刚切过一词后右滑「上一词」能正常回看且再次前进不重复计学；
   - 再点「学习」关闭悬浮条；点「回顾」播放已学词，确认今日回顾 `+1` 且不改写该词原学习日期；
   - 核对悬浮条、展开详情卡及 4×1 / 4×2 桌面小组件均已彻底移除「认识 / 不熟悉」，仅保留收藏星标。
3. **搜索、极简释义页与多单词本（方式 1）**：
   - 搜索页输入实时联想，点击进释义页确认仅显示单词、音标发声、释义和右上角星标；返回清空输入可见搜索历史与实时星标；
   - 单击星标直存/移出「生词本」且不增加已学数；长按星标可多选归类至自建单词本；
   - 「单词本」页新建、重命名、删除自建词本，确认「生词本」受保护不可删除。
4. **第二页词表交互**：
   - 「在学词书」按 A–Z 排序；右上角搜索图标输入查词点击后平滑跳转并高亮展开；右上角眼睛图标一键全显/全隐所有释义；
   - 「近日已学」顶部下拉筛选今天 / 昨天 / 前天准确；
   - 「全部已学」按日期多选筛选精准过滤。
5. **第三页选书、统计与覆盖升级**：
   - 「换本词书」后主页未学/已学数、第二页在学词书即时更新；
   - 悬浮条亮屏活跃运行 1 分钟后今日时长增长，息屏期间不增长；
   - 从 v1.0.0 APK 覆盖安装 v2.0，验证启动零崩溃，原有收藏已迁入「生词本」、原有已认识词已转为已学习、外部导入词书完整保留。
