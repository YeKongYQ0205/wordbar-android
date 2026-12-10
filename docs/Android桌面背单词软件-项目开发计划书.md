# Android 桌面背单词助手（WordBar Android）项目开发计划书

> **文档性质**：可直接执行的工程级项目开发与实施计划书（兼顾人工开发与 Agent 任务化执行）  
> **参考原型**：[jonesli/desktop-word-helper](https://github.com/jonesli/desktop-word-helper)（Electron 复刻《不知不觉背单词》，v1.1.0）  
> **产品形态**：**全局悬浮条为主（一期核心） + 主屏桌面小组件为辅（二期补齐）**  
> **发布定位**：个人自用 + 开源项目（MIT License，纯离线、零账号、零遥测）  
> **预计周期**：单人全栈开发 4 周（28 天，分 M0–M5 六个可独立验证的里程碑）

---

## 一、项目概述与核心设计决策

### 1.1 项目目标

将桌面端《不知不觉背单词》的核心理念——**“在不打断当前手机操作的前提下，利用碎片视觉余光潜移默化记单词”**——原生移植并重构到 Android 平台：

1. **一期（核心）**：通过 `WindowManager` 全局悬浮条 + 前台服务，在刷信息流、看文章、聊天或浏览桌面时常驻一条半透明词条（跑马灯滚动 / 定时静止双模式），以触屏手势替代鼠标悬停与滚轮，做到**低侵入、易收纳、息屏零耗电**。
2. **二期（辅助）**：通过 Jetpack Glance 桌面小组件提供 `4×1` 紧凑条与 `4×2` 卡片两种主屏形态，与悬浮条**共享同一套词库、队列、进度与主题配置**，任意一端标记“认识/收藏/切词”，另一端实时同步。
3. **开源与离线**：100% 本地离线运行，无需后端服务器或登录；兼容原项目 7 套词库（48,905 词）JSON 格式，并支持导入自定义词书与导出学习数据备份。

### 1.2 与原项目 `desktop-word-helper` 的能力对照与演进

| 能力模块 | 原项目（Electron 桌面端） | Android 版方案 | 差异与升级说明 |
| :--- | :--- | :--- | :--- |
| **核心载体** | Electron 无框透明置顶 `BrowserWindow` | `TYPE_APPLICATION_OVERLAY` 悬浮条 + Jetpack Glance 桌面小组件 | 新增主屏小组件；悬浮条支持屏幕边缘吸边收纳为迷你耳标 |
| **展示模式** | 跑马灯滚动（`scroll`） / 定时静止（`flash`） | 完全保留双模式 + 底部今日进度细条 | 跑马灯基于 Compose `withFrameNanos` + GPU `graphicsLayer`，息屏自动停帧 |
| **查看详情** | 鼠标悬停（`mouseenter`）延迟展开/收起 | **单击词条区**展开/收起悬浮详情卡，点击外部自动收起 | 移动端无悬停态；详情卡自动规避刘海屏、状态栏与屏幕底边 |
| **切词与控制** | 鼠标滚轮 + 全局快捷键 + 浮动条按钮 | **左右滑动切词** + 浮动条可定制按钮 + 通知栏按钮 + 下拉快捷磁贴 | 用 Android `TileService` 与通知栏操作替代桌面托盘与全局快捷键 |
| **窗口位置与宽度** | 自由拖动 + 右缘拖宽（320–1000px） | 自由拖动 + 左右吸边耳标 + 设置页/长按快捷调节宽度比例（60%–98%） | 避免手机窄屏上细小拖边手柄难以按准的问题 |
| **词库加载** | 启动时整包 `fs.readFileSync` + `JSON.parse`（最大 4.5MB） | **构建期转 SQLite（`word_catalog.db`）+ Room 只读预打包** | 启动毫秒级、队列仅存 `IntArray` ID（< 50KB 内存），杜绝移动端 OOM 与卡顿 |
| **单词状态模型** | 单字段 `s: known \| unknown \| fav`（**原版缺陷**：收藏后点认识/不熟悉会被 `fav` 覆盖） | **拆分独立字段**：`mastery (NEW / UNKNOWN / KNOWN)` + `isFavorite: Boolean` | 修复状态覆盖缺陷，并支持「不熟悉词本」「收藏夹」独立专项复习 |
| **复习队列** | 随机 / 顺序 + 跳过已认识 + 整轮结束后重建 | 保留原版模式 + 可选「不熟悉词短期回流加权」开关（默认关闭） | 既保留纯净复刻体验，也解决词库大时生词隔太久才复现的痛点 |
| **语音朗读** | 浏览器 `window.speechSynthesis` | Android `TextToSpeech` + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` | 听歌时自动压低背景音量不中断播放；缺失英文语音包时平滑提示引导 |
| **数据统计** | 连续打卡、今日展示、近 7 天柱状图、各状态计数 | 完整保留 + 支持近 7 天 / 30 天切换 + JSON 导出/导入备份 | 方便换机迁移，并可与原桌面端 `config.json` 互相迁移进度 |
| **系统适配** | Windows 开机自启 + 系统托盘 | 前台通知保活 + Android 14/15 `specialUse` 合规 + 国产 ROM 权限引导 + 横屏自动收边 | 解决 Android 端权限、杀后台、横屏看视频遮挡三大痛点 |

### 1.3 技术栈选型与决策说明

以下为默认推荐并锁定在本计划中的技术栈（纯原生 Android，无跨端桥接损耗）：

| 层次 | 选型 | 推荐版本 / 目标 | 选型理由 |
| :--- | :--- | :--- | :--- |
| **开发语言** | Kotlin | 2.2+（AGP 9 内置 Kotlin） | Android 官方首选，协程 + `StateFlow` 天然契合悬浮条与小组件双端响应式同步 |
| **构建工具** | Android Gradle Plugin + KSP | AGP `9.0+` / JDK 17 / `compileSdk = 36` / `targetSdk = 35` / `minSdk = 26` | `minSdk 26`（Android 8.0+）原生支持 `TYPE_APPLICATION_OVERLAY` 与通知渠道；AGP 9 内置 Kotlin 且全面迁移至 KSP（不再使用 `kotlin-android` 与 `kapt`） |
| **主应用 & 悬浮条 UI** | Jetpack Compose + Material 3 | Compose BOM `2026.02+` + `kotlin.plugin.compose` | 声明式状态驱动、GPU 动画流畅、主应用与悬浮条共享同一套 Theme 与单词详情组件 |
| **桌面小组件** | Jetpack Glance AppWidget | `androidx.glance:glance-appwidget:1.2.0` | 官方 Compose 风格小组件框架，低样板代码且易于响应状态更新 |
| **本地数据库** | Room（双库分离） | `androidx.room:room-*:2.8.5`（KSP） | 只读词库 `word_catalog.db` 与用户数据 `user_learning.db` 物理分离，升级词库零风险 |
| **偏好配置** | Jetpack DataStore (Preferences) | `androidx.datastore:datastore-preferences:1.3.0` | 异步非阻塞、强类型 Flow，避免 `SharedPreferences` 跨组件读写卡顿 |
| **后台调度** | WorkManager | `androidx.work:work-runtime-ktx:2.10+` | 驱动桌面小组件低功耗周期刷新（最小 15 分钟），遵循 Doze 模式 |
| **依赖注入** | 手动 `AppContainer`（无注解处理器） | 纯 Kotlin 构造函数注入 | 仅约 15 个核心单例，无需 Hilt/Dagger 编译期魔术；在 `Service`、`TileService`、`GlanceActionCallback` 中获取依赖极其直接且无 AGP 升级兼容风险 |
| **JSON 解析** | `kotlinx.serialization-json` | `1.8+` | 无反射、编译期生成解析器、APK 增量极小，用于词库导入与进度备份 |
| **词库构建脚本** | Python 3（标准库 `sqlite3` + `json`） | Python 3.10+ | 零第三方依赖，一键将 `desktop-word-helper` 的 7 套 JSON 编译为只读 `word_catalog.db` |

### 1.4 全局约束（Global Constraints）

每个任务的实现与验收都必须满足以下全局红线：

1. **SDK 与兼容性**：`minSdk = 26`、`targetSdk = 35`、`compileSdk = 36`；Android 14/15/16 严禁触发 `SecurityException` 或 `ForegroundServiceStartNotAllowedException`。
2. **零网络强依赖**：应用主流程不申请 `INTERNET` 权限（纯离线自用与开源纯净版；若未来扩展在线词库下载再通过可选构建变体引入）。
3. **息屏零耗电**：屏幕熄灭或锁屏期间，悬浮条帧循环（`withFrameNanos`）与定时切换协程必须完全挂起，不持有任何 `WakeLock`。
4. **内存与流畅度**：悬浮条常驻运行 PSS 内存 ≤ 45MB；跑马灯滚动在 60Hz/120Hz 屏幕上无肉眼掉帧；冷启动至悬浮条就绪 ≤ 600ms。
5. **不抢焦点原则**：悬浮条在收起态与滚动态必须保持 `FLAG_NOT_FOCUSABLE`，绝不抢占宿主 App（微信、浏览器、输入框）的软键盘焦点与返回键。
6. **双端强一致**：悬浮条与桌面小组件的所有读写必须经过同一个 `WordPlaybackCoordinator` 与 Room/DataStore 单一数据源，严禁各自维护独立词序状态。
7. **开源合规**：Git 仓库默认仅提交 MIT 协议的示例小词库（`sample_dict.db`，约 50 词），完整 7 套词库通过仓库内置脚本本地一键编译打包，并在 `NOTICE.md` 中完整注明原始词库出处与“仅供个人学习使用”声明。

---

## 二、产品需求与移动端交互规格

### 2.1 全局悬浮条交互状态机

悬浮条在屏幕上存在 6 个核心状态，任意时刻状态唯一明确：

```mermaid
stateDiagram-v2
    [*] --> HIDDEN
    HIDDEN --> BAR_SCROLL : "启动服务 (mode=SCROLL)"
    HIDDEN --> BAR_FLASH : "启动服务 (mode=FLASH)"

    BAR_SCROLL --> PAUSED : "点暂停 / 息屏"
    BAR_FLASH --> PAUSED : "点暂停 / 息屏"
    PAUSED --> BAR_SCROLL : "恢复 (mode=SCROLL)"
    PAUSED --> BAR_FLASH : "恢复 (mode=FLASH)"

    BAR_SCROLL --> CARD_EXPANDED : "单击词条区"
    BAR_FLASH --> CARD_EXPANDED : "单击词条区"
    PAUSED --> CARD_EXPANDED : "单击词条区"
    CARD_EXPANDED --> BAR_SCROLL : "点击外部 / 再点词条 (mode=SCROLL)"
    CARD_EXPANDED --> BAR_FLASH : "点击外部 / 再点词条 (mode=FLASH)"

    BAR_SCROLL --> EDGE_DOCKED : "拖至屏幕左右边缘 / 横屏自动避让 / 点收边"
    BAR_FLASH --> EDGE_DOCKED : "拖至屏幕左右边缘 / 横屏自动避让 / 点收边"
    CARD_EXPANDED --> EDGE_DOCKED : "点收边 / 横屏自动避让"
    EDGE_DOCKED --> BAR_SCROLL : "轻点耳标 (mode=SCROLL)"
    EDGE_DOCKED --> BAR_FLASH : "轻点耳标 (mode=FLASH)"

    BAR_SCROLL --> HIDDEN : "通知栏隐藏 / 磁贴关闭 / 停止服务"
    BAR_FLASH --> HIDDEN : "通知栏隐藏 / 磁贴关闭 / 停止服务"
    EDGE_DOCKED --> HIDDEN : "通知栏隐藏 / 磁贴关闭 / 停止服务"
```

### 2.2 触屏手势与交互映射

| 触发位置 | 手势操作 | 行为定义 |
| :--- | :--- | :--- |
| **浮动条文字区** | 单击 | 展开 / 收起详情卡片（展开时自动冻结滚动或倒计时）；若开启“单击即发音”，展开前同步朗读 |
| **浮动条文字区** | 左滑（`dx < -48dp`） | 切换到**下一个词**（触觉轻反馈 `HapticFeedbackConstants.CLOCK_TICK`） |
| **浮动条文字区** | 右滑（`dx > 48dp`） | 切换到**上一个词** |
| **浮动条任意非按钮区** | 拖动（位移超 `touchSlop` 且纵向移动或持续拖拽） | 实时跟随手指移动位置；松手时若贴近屏幕左右边缘 `< 20dp`，自动收缩为**边缘半透明耳标（`Aa`）**；否则持久化新坐标 `(xFraction, yPx)` |
| **浮动条任意非按钮区** | 长按（`> 450ms`） | 弹出快捷浮层条：暂停/继续、切换滚动/定时模式、收边为耳标、打开设置 |
| **边缘耳标（`Aa`）** | 轻点 | 恢复展开为悬浮条（回到上次停留的 Y 轴位置） |
| **边缘耳标（`Aa`）** | 上下拖动 | 调整耳标停靠的纵向高度，避开系统侧滑返回热区 |
| **详情卡片外部区域** | 点击 | 依赖 `FLAG_WATCH_OUTSIDE_TOUCH` 接收 `ACTION_OUTSIDE`，自动收起卡片并恢复播放 |
| **详情卡片内部** | 点击美音/英音音标胶囊 | 立即使用对应口音（`en-US` / `en-GB`）朗读当前单词 |
| **详情卡片底部按钮** | 点击「认识 / 不熟悉 / 收藏」 | 写入 Room，浮动条短暂闪现状态 Toast 提示（600ms），点认识/不熟悉后自动切下一词 |

### 2.3 界面草图（ASCII Wireframe）

```text
[1] 悬浮条（收起态，高度 42dp，圆角胶囊，底部 2dp 今日目标进度条）
+-------------------------------------------------------------------+
| (Aa)  abruptly  /əˈbrʌptli/  adv. 突然地    [||] [✓] [✗] [❯]      |
| =====================-------------------------------------------- |
+-------------------------------------------------------------------+

[2] 悬浮详情卡（点击词条区向下展开；若悬浮条位于屏幕下半部则自动向上展开）
+-------------------------------------------------------------------+
| (Aa)  abruptly  /əˈbrʌptli/  adv. 突然地    [||] [✓] [✗] [★]      |
+-------------------------------------------------------------------+
| abruptly                                           [第 12/4544 词] |
| [US /ə'brʌptli/ 🔊]   [UK /ə'brʌptlɪ/ 🔊]                         |
|                                                                   |
| adv.  突然地；唐突地                                               |
|                                                                   |
| | ...by stopping abruptly and completely...                       |
| | 真题 2017.6 阅读理解                                             |
|                                                                   |
| [   ✓ 认识   ]   [   ✗ 不熟悉   ]   [  ★ 收藏  ]                  |
| 今日已展示 28 / 50 次                                    [设置 ⚙] |
+-------------------------------------------------------------------+

[3] 边缘吸附耳标（宽 26dp x 高 44dp，半透明贴边）
             +---+
             |Aa |  <-- 轻点展开，上下可拖
             +---+

[4] 桌面小组件 4x1（主屏紧凑条）
+-------------------------------------------------------------------+
| [‹]  abruptly  /əˈbrʌptli/  adv. 突然地              [🔊] [✓] [›] |
+-------------------------------------------------------------------+

[5] 桌面小组件 4x2（主屏标准卡片）
+-------------------------------------------------------------------+
| CET4 · 今日 28/50                                    [★] [🔊] [⚙] |
| abruptly   /əˈbrʌptli/                                            |
| adv. 突然地；唐突地                                                |
| "...stopping abruptly and completely..."                          |
| [ ‹ 上一个 ]          [ ✓ 认识 ]          [ 下一个 › ]             |
+-------------------------------------------------------------------+
```

### 2.4 主应用 4 Tab 信息架构

| Tab | 页面名称 | 核心内容与交互 |
| :--- | :--- | :--- |
| **Tab 1** | **控制（Home）** | 顶部大号悬浮条主开关 + 实时样式预览条；**权限健康检查卡**（悬浮窗权限 / 通知权限 / 电池优化忽略 / 国产 ROM 自启动引导，一键跳转）；今日进度圆环与当前词库快速切换；快捷添加桌面小组件按钮（`AppWidgetManager.requestPinAppWidget`） |
| **Tab 2** | **词库（Dicts）** | 7 套内置词库双列卡片（词数 + 已掌握进度条）；上方「生词本（不熟悉）」「收藏夹」「已认识」专项复习入口；顶部词库内全文搜索（按英文前缀/中文模糊查词并可试听）；右上角「导入 JSON/CSV 词书」按钮 |
| **Tab 3** | **统计（Stats）** | 4×2 指标网格（连续打卡天、今日展示、已认识、不熟悉、累计展示、收藏、接触词汇、当前词库进度）；近 7 天 / 30 天 Canvas 自绘柱状图（点击柱子显示当日展示数与标记数）；导入/导出学习记录 JSON 备份 |
| **Tab 4** | **设置（Settings）** | 分 5 组：① 展示模式（滚动/定时、滚动速度 `20–140 dp/s`、停留秒数 `2–60s`）；② 学习策略（顺序/随机、跳过已认识、不熟悉词短期回流、每日目标 `10–2000`）；③ 发音（自动发音、美音/英音、隐藏音标与发音、音乐压低、TTS 语音包检测）；④ 外观与按钮（5 套原版主题色 + 跟随系统动态色、字号 `13–22sp`、不透明度 `50%–100%`、条宽度比例、8 个按钮独立开关）；⑤ 行为与系统（横屏自动收边、软键盘避让、开机提醒恢复、清空进度、开源协议与词库致谢） |

### 2.5 系统级快捷入口

1. **常驻前台通知**：低打扰静默渠道（`IMPORTANCE_LOW`），展示当前单词与释义，提供 3 个通知动作按钮：`显示/隐藏`、`暂停/继续`、`下一个`。
2. **下拉快捷磁贴（`QuickSettings TileService`）**：系统下拉控制中心添加“桌面背单词”磁贴，点击直接开启/关闭悬浮条（若未授权则拉起权限引导页）。
3. **App Shortcuts**：长按桌面图标支持“开关悬浮条”“查看收藏夹”“学习统计”。

---

## 三、系统架构与项目目录结构

### 3.1 分层架构图

```mermaid
flowchart TD
    subgraph UI["表现层（Presentation / Entry Points）"]
        MainApp["MainActivity (Compose 4-Tab)"]
        OverlaySvc["OverlayWordService (ForegroundService + ComposeView)"]
        GlanceWidget["WordBarWidget & CompactWidget (Jetpack Glance)"]
        QSTile["WordBarTileService (Quick Settings)"]
    end

    subgraph Domain["协调与核心引擎层（Domain / Engine）"]
        Coordinator["WordPlaybackCoordinator (单一状态源 StateFlow)"]
        Queue["StudyQueueEngine (IntArray 队列 + 不熟悉加权)"]
        Speech["SpeechEngine (Android TTS + AudioFocus)"]
        WidgetSync["WidgetSyncBridge (节流通知 Glance 刷新)"]
    end

    subgraph Data["数据层（Data / Persistence）"]
        Repo["WordRepository"]
        CatalogDB["CatalogDatabase (word_catalog.db 只读 Room)"]
        UserDB["UserDatabase (user_learning.db 读写 Room)"]
        Prefs["SettingsRepository (Preferences DataStore)"]
        Importer["DictImporterExporter (JSON / CSV 导入与进度备份)"]
    end

    MainApp --> Coordinator
    OverlaySvc --> Coordinator
    GlanceWidget --> Coordinator
    QSTile --> OverlaySvc

    Coordinator --> Queue
    Coordinator --> Speech
    Coordinator --> WidgetSync
    Coordinator --> Repo
    Coordinator --> Prefs

    WidgetSync --> GlanceWidget
    Repo --> CatalogDB
    Repo --> UserDB
    MainApp --> Importer
    Importer --> UserDB
```

### 3.2 完整工程目录树

采用**单 App 模块 + 清晰按职责分包**结构（单人开发编译快、无过度模块化样板；未来如需拆分 KMP/多模块可直接按包抽离）：

```text
wordbar-android/
├── gradle/
│   └── libs.versions.toml                     # 统一版本目录
├── tools/
│   └── build_dict_db.py                       # 将 desktop-word-helper JSON 编译为 word_catalog.db
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/
│       │   │   └── databases/
│       │   │       └── word_catalog.db        # 预打包只读词库（仓库默认带 sample，脚本生成全量版）
│       │   └── java/io/github/wordbar/
│       │       ├── WordBarApplication.kt      # 持有 AppContainer + 通知渠道初始化
│       │       ├── di/
│       │       │   └── AppContainer.kt        # 手动依赖注入容器
│       │       ├── model/
│       │       │   ├── WordModels.kt          # WordEntry, TransItem, SentenceItem, ExamItem, DictMeta
│       │       │   ├── ProgressModels.kt      # MasteryStatus, WordProgress, DailyStat, StatsSummary
│       │       │   ├── SettingsModels.kt      # DisplaySettings, DisplayMode, PlayOrder, Accent, ThemePreset, BarButtons
│       │       │   └── PlaybackState.kt       # PlaybackSnapshot（悬浮条与小组件共享快照）
│       │       ├── data/
│       │       │   ├── catalog/
│       │       │   │   ├── CatalogDatabase.kt # 只读预打包 Room DB
│       │       │   │   ├── CatalogEntities.kt # DictBookEntity, CatalogWordEntity
│       │       │   │   └── CatalogDao.kt
│       │       │   ├── user/
│       │       │   │   ├── UserDatabase.kt    # 读写用户进度/统计/自定义词书 Room DB
│       │       │   │   ├── UserEntities.kt    # WordProgressEntity, DailyStatEntity, CustomBookEntity, CustomWordEntity
│       │       │   │   └── UserDao.kt
│       │       │   ├── prefs/
│       │       │   │   └── SettingsRepository.kt
│       │       │   ├── WordRepository.kt      # 聚合 Catalog + User 双库访问
│       │       │   └── DictImporterExporter.kt # 兼容 desktop-word-helper JSON/CSV 导入与备份
│       │       ├── engine/
│       │       │   ├── StudyQueueEngine.kt    # 纯 Kotlin 学习队列与回流算法（零 Android 依赖，100% 可单测）
│       │       │   ├── WordPlaybackCoordinator.kt # 唯一播放状态源，协调切词/标记/统计/发声/同步小组件
│       │       │   └── SpeechEngine.kt        # TTS 封装 + AudioFocus 压低 + 语音包检查
│       │       ├── overlay/
│       │       │   ├── OverlayLifecycleOwner.kt   # WindowManager 承载 ComposeView 的生命周期桥
│       │       │   ├── OverlayWindowController.kt # WindowManager LayoutParams、坐标约束、展开/收边动画
│       │       │   ├── OverlayWordService.kt      # specialUse 前台服务 + 通知栏控制 + 息屏/旋转广播监听
│       │       │   ├── OverlayGestures.kt         # 拖拽 / 左右滑 / 单击 / 长按手势仲裁逻辑
│       │       │   ├── ui/
│       │       │   │   ├── FloatingBarContent.kt  # 跑马灯 + 定时静止条 + 可定制按钮 + 底部进度条
│       │       │   │   ├── WordDetailCard.kt      # 悬浮展开详情卡
│       │       │   │   └── EdgeDockPill.kt        # 边缘半隐藏耳标
│       │       │   └── ScreenStateReceiver.kt     # 息屏/亮屏/解锁广播处理
│       │       ├── widget/
│       │       │   ├── WordBarCompactWidget.kt    # Glance 4x1 紧凑条小组件
│       │       │   ├── WordBarCardWidget.kt       # Glance 4x2 标准卡片小组件
│       │       │   ├── WidgetReceivers.kt         # GlanceAppWidgetReceiver 注册
│       │       │   ├── WidgetActions.kt           # 上一词/下一词/认识/收藏/朗读 ActionCallback
│       │       │   ├── WidgetSyncBridge.kt        # 防抖刷新小组件桥接
│       │       │   └── WidgetRefreshWorker.kt     # WorkManager 周期刷新
│       │       ├── system/
│       │       │   ├── WordBarTileService.kt      # 下拉快捷磁贴
│       │       │   ├── BootReminderReceiver.kt    # 开机恢复（Android 15+ 安全通知引导）
│       │       │   ├── PermissionHelper.kt        # 悬浮窗/通知/电池优化检测与跳转
│       │       │   └── RomGuideProvider.kt        # HyperOS/ColorOS/OriginOS/HarmonyOS 保活引导文案与 Intent
│       │       └── ui/
│       │           ├── MainActivity.kt
│       │           ├── theme/
│       │           │   ├── WordBarTheme.kt        # 5 套原版主题色 + 动态取色令牌
│       │           │   └── ThemePalette.kt
│       │           ├── navigation/
│       │           │   └── MainNavHost.kt         # 4 Tab 底部导航
│       │           ├── home/HomeScreen.kt
│       │           ├── dicts/DictsScreen.kt       # 词库列表 + 搜索 + 专项词本 + 导入弹窗
│       │           ├── stats/StatsScreen.kt       # 指标卡 + Canvas 7/30天柱状图 + 备份恢复
│       │           └── settings/SettingsScreen.kt # 全量设置项
│       └── test/java/io/github/wordbar/           # JVM 单元测试（快速回归）
│           ├── engine/StudyQueueEngineTest.kt
│           ├── engine/WordPlaybackCoordinatorTest.kt
│           ├── overlay/OverlayGestureMathTest.kt
│           ├── data/DictImporterExporterTest.kt
│           └── data/StatsCalculatorTest.kt
├── .github/workflows/
│   ├── ci.yml                                     # PR/Push 自动跑单测 + Debug 构建
│   └── release.yml                                # 打 tag 自动构建并发布 Release APK
├── LICENSE                                        # MIT
├── NOTICE.md                                      # 开源词库数据来源与个人学习使用声明
└── README.md
```

### 3.3 核心模块契约与接口签名

所有实现任务均围绕以下强类型契约展开，确保模块间解耦、方法签名全局一致：

```kotlin
// model/WordModels.kt
@Serializable
data class TransItem(val pos: String = "", val tran: String)

@Serializable
data class SentenceItem(val en: String, val cn: String = "")

@Serializable
data class ExamItem(val en: String, val src: String = "")

data class WordEntry(
    val id: Long,
    val dictKey: String,
    val word: String,
    val wordLower: String,
    val usPhonetic: String,
    val ukPhonetic: String,
    val trans: List<TransItem>,
    val sentences: List<SentenceItem>,
    val exams: List<ExamItem>,
)

data class DictMeta(
    val key: String,
    val name: String,
    val totalCount: Int,
    val knownCount: Int,
    val isCustom: Boolean,
)

// model/ProgressModels.kt
enum class MasteryStatus { NEW, UNKNOWN, KNOWN }

data class WordProgress(
    val wordLower: String,
    val mastery: MasteryStatus = MasteryStatus.NEW,
    val isFavorite: Boolean = false,
    val seenCount: Int = 0,
    val unknownStreak: Int = 0,
    val lastUpdatedMillis: Long = 0L,
)

// model/PlaybackState.kt
data class PlaybackSnapshot(
    val currentWord: WordEntry? = null,
    val currentProgress: WordProgress? = null,
    val dictKey: String = "CET4",
    val dictName: String = "大学英语四级",
    val queueIndex: Int = 0,        // 1-based 展示序号
    val queueTotal: Int = 0,
    val todayShown: Int = 0,
    val dailyGoal: Int = 50,
    val isPaused: Boolean = false,
    val isOverlayRunning: Boolean = false,
    val toastMessage: String? = null,
)

// engine/StudyQueueEngine.kt（纯 Kotlin，支持固定 Random 种子测试）
class StudyQueueEngine(private val random: kotlin.random.Random = kotlin.random.Random.Default) {
    fun rebuild(
        orderedIds: LongArray,
        progressById: Map<Long, WordProgress>,
        order: PlayOrder,
        skipKnown: Boolean,
        boostUnknown: Boolean,
    )
    fun currentId(): Long?
    fun nextId(): Pair<Long?, Boolean> // (nextWordId, wrappedAround)
    fun prevId(): Long?
    fun enqueueSoon(wordId: Long, offsetRange: IntRange = 3..8) // 标记不熟悉后短期回流
    fun position(): Pair<Int, Int> // (1-based index, total)
}

// engine/WordPlaybackCoordinator.kt
interface WordPlaybackCoordinator {
    val snapshot: StateFlow<PlaybackSnapshot>
    val settings: StateFlow<DisplaySettings>
    suspend fun ensureInitialized()
    suspend fun switchDict(dictKey: String) // 支持 "CET4" 等词库及虚拟集 "@FAV" / "@UNKNOWN"
    suspend fun nextWord(countAsShown: Boolean = true): WordEntry?
    suspend fun prevWord(): WordEntry?
    suspend fun markMastery(wordLower: String, status: MasteryStatus)
    suspend fun toggleFavorite(wordLower: String): Boolean
    fun setPaused(paused: Boolean)
    fun togglePaused()
    fun speakCurrent(accentOverride: Accent? = null)
    suspend fun resetAllProgress()
}

// engine/SpeechEngine.kt
interface SpeechEngine {
    val availability: StateFlow<TtsAvailability> // READY, MISSING_ENGLISH_VOICE, UNAVAILABLE
    fun speak(text: String, accent: Accent, duckAudio: Boolean)
    fun stop()
    fun release()
}
```

---

## 四、数据模型、词库管线与存储设计

### 4.1 双 Room 数据库设计（物理分离）

#### A. 只读词库数据库：`word_catalog.db`（`CatalogDatabase`）

打包于 `app/src/main/assets/databases/word_catalog.db`，Room 配置 `.createFromAsset("databases/word_catalog.db").fallbackToDestructiveMigration(dropAllTables = true)`（只读无用户数据，词库版本号递增时直接无缝覆盖重建）：

```sql
CREATE TABLE dict_books (
    dict_key    TEXT NOT NULL PRIMARY KEY,  -- e.g. 'CET4', 'CET6', 'KaoYan', 'TOEFL', 'TOEIC', 'IELTS', 'GRE'
    name        TEXT NOT NULL,              -- e.g. '大学英语四级'
    word_count  INTEGER NOT NULL,
    sort_order  INTEGER NOT NULL
);

CREATE TABLE catalog_words (
    id          INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
    dict_key    TEXT NOT NULL,
    seq_index   INTEGER NOT NULL,           -- 词书内原始顺序，支持顺序模式
    word        TEXT NOT NULL,
    word_lower  TEXT NOT NULL,
    us_phonetic TEXT NOT NULL DEFAULT '',
    uk_phonetic TEXT NOT NULL DEFAULT '',
    trans_json  TEXT NOT NULL,              -- JSON: [{"pos":"adv","tran":"突然地"}]
    sents_json  TEXT NOT NULL DEFAULT '[]', -- JSON: [{"en":"...","cn":"..."}]
    exams_json  TEXT NOT NULL DEFAULT '[]'  -- JSON: [{"en":"...","src":"..."}]
);

CREATE INDEX idx_catalog_dict_seq ON catalog_words(dict_key, seq_index);
CREATE INDEX idx_catalog_word_lower ON catalog_words(word_lower);
```

> **体积与性能估算**：原项目 7 套 JSON 合计 10.7MB（48,905 词），转为 SQLite 并执行 `VACUUM` 后约 **8.5–9.5MB**；APK 内资产经 ZIP 压缩后增量仅约 **2.8–3.2MB**。单次查询当前词按 `PRIMARY KEY (id)` 耗时 `< 0.5ms`，拉取某词库全部 `id` 列表仅需读取 `LongArray`（10,367 词 ≈ 82KB）。

#### B. 读写用户数据库：`user_learning.db`（`UserDatabase`）

存储用户进度、每日打卡统计和自定义导入词书，永久保留、严格做版本迁移与 JSON 备份：

```sql
CREATE TABLE word_progress (
    word_lower          TEXT NOT NULL PRIMARY KEY, -- 跨词库共享掌握度（与原项目一致）
    mastery             TEXT NOT NULL DEFAULT 'NEW', -- 'NEW' | 'UNKNOWN' | 'KNOWN'
    is_favorite         INTEGER NOT NULL DEFAULT 0,  -- 0 | 1（与 mastery 解耦）
    seen_count          INTEGER NOT NULL DEFAULT 0,
    unknown_streak      INTEGER NOT NULL DEFAULT 0,
    last_updated_millis INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_progress_mastery ON word_progress(mastery);
CREATE INDEX idx_progress_favorite ON word_progress(is_favorite);

CREATE TABLE daily_stats (
    date_key     TEXT NOT NULL PRIMARY KEY, -- 'YYYY-MM-DD'（按设备本地时区）
    shown_count  INTEGER NOT NULL DEFAULT 0,
    marked_count INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE custom_books (
    dict_key       TEXT NOT NULL PRIMARY KEY, -- 前缀 'custom_' + uuid8
    name           TEXT NOT NULL,
    word_count     INTEGER NOT NULL,
    created_millis INTEGER NOT NULL
);

CREATE TABLE custom_words (
    id          INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, -- 编码时加上 1_000_000_000L 偏移避免与 catalog id 冲突
    dict_key    TEXT NOT NULL,
    seq_index   INTEGER NOT NULL,
    word        TEXT NOT NULL,
    word_lower  TEXT NOT NULL,
    us_phonetic TEXT NOT NULL DEFAULT '',
    uk_phonetic TEXT NOT NULL DEFAULT '',
    trans_json  TEXT NOT NULL,
    sents_json  TEXT NOT NULL DEFAULT '[]',
    exams_json  TEXT NOT NULL DEFAULT '[]'
);

CREATE INDEX idx_custom_dict_seq ON custom_words(dict_key, seq_index);
```

### 4.2 `SettingsDataStore` 配置项全表

| Key | 类型 | 默认值 | 取值范围 / 枚举 | 对应原项目项 |
| :--- | :--- | :--- | :--- | :--- |
| `dict_key` | String | `"CET4"` | 任意内置/自定义/虚拟词库 key | `settings.dict` |
| `display_mode` | String | `"SCROLL"` | `SCROLL` \| `FLASH` | `settings.mode` |
| `stay_sec` | Int | `10` | `2..60`（秒） | `settings.staySec` |
| `scroll_speed_dp` | Int | `55` | `20..140`（dp/s） | `settings.speed` |
| `play_order` | String | `"RAND"` | `SEQ` \| `RAND` | `settings.order` |
| `skip_known` | Boolean | `true` | `true` / `false` | `settings.skipKnown` |
| `boost_unknown` | Boolean | `false` | `true` / `false`（不熟悉短期回流） | Android 新增 |
| `auto_speak` | Boolean | `false` | `true` / `false` | `settings.autoSpeak` |
| `tap_to_speak` | Boolean | `false` | `true` / `false` | Android 新增 |
| `accent` | String | `"US"` | `US` \| `UK` | `settings.accent` |
| `hide_pron` | Boolean | `false` | `true` / `false` | `settings.hidePron` |
| `duck_audio` | Boolean | `true` | `true` / `false`（朗读压低背景音） | Android 新增 |
| `theme_preset` | String | `"BLUE"` | `BLUE` \| `PURPLE` \| `GREEN` \| `ORANGE` \| `DARK` \| `DYNAMIC` | `settings.theme` |
| `font_size_sp` | Int | `15` | `12..22`（sp） | `settings.fontSize` |
| `bar_opacity` | Float | `0.92f` | `0.50f..1.00f` | `settings.opacity` |
| `bar_width_fraction` | Float | `0.86f` | `0.60f..0.98f` | `pos.width` 移动端适配 |
| `bar_buttons_mask` | Int | `0b10110100` | 8 位 bitmask（默认显示：暂停/认识/不熟悉/收边，其余可在设置开启） | `settings.btn` |
| `daily_goal` | Int | `50` | `10..2000` | `settings.dailyGoal` |
| `overlay_x_fraction` | Float | `0.5f` | `0.0f..1.0f` | `pos.x` |
| `overlay_y_px` | Int | `120` | 屏幕安全区 Y 像素 | `pos.y` |
| `auto_dock_landscape` | Boolean | `true` | 横屏看视频/游戏自动收边耳标 | Android 新增 |
| `boot_reminder` | Boolean | `false` | 开机后通知恢复悬浮条 | `settings.autoStart` 适配 |

### 4.3 词库编译管线（`tools/build_dict_db.py`）与开源合规策略

为兼顾**个人自用开箱即用**和**公开开源合规**：

1. **Git 仓库默认状态**：仅提交 `tools/sample_dict.json`（50 个 MIT/CC0 公共示例词）以及脚本生成的 `word_catalog.db` 占位版，确保任何开发者 `git clone` 后无需额外操作即可直接编译运行。
2. **个人自用完整词库构建**：提供无第三方依赖的 `tools/build_dict_db.py`，支持两种输入模式：
   - **本地目录模式**：`python tools/build_dict_db.py --source-dir ../desktop-word-helper/assets/dict --out app/src/main/assets/databases/word_catalog.db`
   - **远程拉取模式**：`python tools/build_dict_db.py --from-github jonesli/desktop-word-helper --out app/src/main/assets/databases/word_catalog.db`
   - 脚本功能：解析 `index.json` 与 7 套词库 JSON -> 清洗 HTML 标签（如真题例句中的 `<b>` 标签）-> 写入 Room 兼容 Schema（含正确的 `room_master_table` 哈希或由 Room 预打包校验表）-> 执行 `PRAGMA journal_mode=DELETE; VACUUM;` 生成最小体积只读库。
3. **运行时导入**：App 内置 `DictImporterExporter`，允许用户在手机上通过系统文件选择器（SAF `ActivityResultContracts.OpenDocument`）直接导入 `desktop-word-helper` 格式 `.json` 或两列/三列 `.csv` 词库到 `custom_books` / `custom_words`。

---

## 五、Android 核心技术难点与工程避坑方案

### 5.1 `WindowManager` 承载 Jetpack Compose 的完整实现

在 `Service` 中使用 `ComposeView` 挂载到 `WindowManager` 时，若缺少三棵 ViewTree Owner 会直接抛 `IllegalStateException: ViewTreeLifecycleOwner not found`。必须实现专用 `OverlayLifecycleOwner`：

```kotlin
class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    fun onCreate() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
```

**关键 `WindowManager.LayoutParams` 配置**：
- `type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY`（`minSdk 26` 统一可用）
- `format = PixelFormat.TRANSLUCENT`
- `gravity = Gravity.TOP or Gravity.START`
- **收起态 flags**：`FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCH_MODAL or FLAG_LAYOUT_NO_LIMITS`（允许耳标贴边；Y 坐标通过代码严格夹紧在 `[statusBarHeight, screenHeight - navBarHeight - barHeight]` 之间）
- **卡片展开态 flags**：追加 `FLAG_WATCH_OUTSIDE_TOUCH`，在根容器的 `onTouchEvent` 中捕获 `MotionEvent.ACTION_OUTSIDE` 立即收起详情卡，无需抢占键盘焦点！
- **刘海屏适配（API 28+）**：`layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`，同时读取 `WindowMetrics.windowInsets.displayCutout` 保证默认初始 Y 坐标避开挖孔/状态栏。

### 5.2 Android 14 / 15 / 16 前台服务合规与防崩溃设计

1. **Manifest 必须声明**：
   - `SYSTEM_ALERT_WINDOW`
   - `FOREGROUND_SERVICE`
   - `FOREGROUND_SERVICE_SPECIAL_USE`
   - `POST_NOTIFICATIONS`（Android 13+）
   - `RECEIVE_BOOT_COMPLETED`（可选开机提醒）
   - `<service android:name=".overlay.OverlayWordService" android:foregroundServiceType="specialUse" android:exported="false">` 内附带：
     ```xml
     <property
         android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
         android:value="Always-on-top floating vocabulary learning bar displayed over other apps per user toggle." />
     ```
2. **Android 15（API 35+）可见悬浮窗约束处理**：
   - 从 Android 15 起，仅持有 `SYSTEM_ALERT_WINDOW` 已**不能**在纯后台（如 `BOOT_COMPLETED` 广播）直接调用 `startForegroundService()`，否则立刻抛出 `ForegroundServiceStartNotAllowedException`。
   - **工程解决方案**：
     - 用户主动点击 App 内开关或下拉 `TileService` 启动服务时属于前台豁免，直接 `ContextCompat.startForegroundService()` 并调用 `ServiceCompat.startForeground(this, NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`。
     - 开机广播 `BootReminderReceiver` 不在 Android 15+ 强拉前台服务，而是发送一条高优先级静默快捷通知“点击一键恢复桌面背单词悬浮条”，点击通知（`PendingIntent`）即以前台交互身份拉起服务，**100% 合规且零崩溃**。
     - 所有 `startForegroundService` 调用外层统一 `try-catch (ForegroundServiceStartNotAllowedException)`，兜底弹通知提示用户点击恢复。

### 5.3 触屏手势冲突仲裁（拖动 vs 左右滑 vs 单击）

如果直接把 `Modifier.clickable` 和 `WindowManager` 拖拽混用，极易出现“想点展开却拖偏了”或“想左滑切词却拖着窗口跑”。必须采用统一的 `pointerInput` 状态机：

1. `ACTION_DOWN`：记录 `downRawX, downRawY, downTime`，启动 450ms 长按定时器。
2. `ACTION_MOVE`：计算总位移 `(dx, dy)`：
   - 若位移超过 `touchSlop`（`ViewConfiguration.get(ctx).scaledTouchSlop`），取消长按，进入方向锁定判定：
     - 若处于“快速横向轻扫候选”（`|dx| > |dy| * 1.8` 且耗时 `< 220ms` 且未进入拖拽态），暂不移动窗口，抬手时若 `|dx| >= 48dp` 触发**上一词 / 下一词**；
     - 若纵向位移明显、或按住移动超过 `220ms`、或起点位于左侧 `Aa` 拖拽手柄区，立即锁定为**窗口拖拽态**，实时调用 `windowManager.updateViewLayout()` 更新坐标。
3. `ACTION_UP`：
   - 未超 `touchSlop` 且未触发长按 -> 判定为**单击**（切换展开/收起详情卡）。
   - 处于窗口拖拽态 -> 判断左右边缘距离 `< 20dp` 则触发吸边动画切换为 `EDGE_DOCKED`，否则保存新坐标至 DataStore。

### 5.4 息屏零耗电、横屏避让与国产 ROM 适配

1. **息屏休眠**：`OverlayWordService` 动态注册 `ACTION_SCREEN_OFF`、`ACTION_SCREEN_ON`、`ACTION_USER_PRESENT`。收到 `SCREEN_OFF` 时设置 `isScreenInteractive = false`，Compose 跑马灯 `LaunchedEffect` 与 Flash 定时协程自动退出，**CPU 零唤醒**；解锁收到 `USER_PRESENT` 自动恢复。
2. **横屏/全屏避让**：在 `OverlayWordService.onConfigurationChanged` 中监测 `ORIENTATION_LANDSCAPE`，若用户开启 `auto_dock_landscape`，自动将悬浮条收纳为边缘耳标，切回竖屏时自动还原展开，刷横屏视频/玩游戏零遮挡。
3. **国产 ROM 权限与保活引导矩阵**（`RomGuideProvider.kt`）：
   - 检测 `Build.MANUFACTURER`（Xiaomi/Redmi/POCO、OPPO/OnePlus/Realme、vivo/iQOO、Huawei/Honor、Samsung、AOSP）。
   - 在首页“权限健康卡片”给出三项可检测状态：① 悬浮窗权限（`Settings.canDrawOverlays`）；② 通知权限（`NotificationManagerCompat.areNotificationsEnabled`）；③ 电池优化白名单（`PowerManager.isIgnoringBatteryOptimizations`），并提供对应品牌的后台锁定/自启动图文步骤提示（不偷偷使用黑产保活手段，尊重开源透明原则）。

### 5.5 TTS 离线发音与音频焦点管理

- 单例 `SpeechEngine` 懒加载初始化 `TextToSpeech`，避免主线程阻塞。
- 每次朗读前通过 `AudioManager.requestAudioFocus` 请求 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`（API 26+ `AudioFocusRequest.Builder`），并在 `UtteranceProgressListener.onDone / onError` 中立即 `abandonAudioFocusRequest`，保证边听播客/音乐边背单词时**只短暂压低音乐音量、绝不中断音乐**。
- `onInit` 回调中检查 `isLanguageAvailable(Locale.US)` 与 `Locale.UK`：若返回 `LANG_MISSING_DATA` 或 `LANG_NOT_SUPPORTED`，更新状态为 `MISSING_ENGLISH_VOICE`，在设置页提示并支持调用 `TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA` 跳转系统下载语音包；朗读触发时静默提示而非崩溃。

### 5.6 悬浮条与桌面小组件双向同步

- `WordPlaybackCoordinator` 是唯一的词序、标记与设置状态源。
- 任意入口（悬浮条按钮、主 App 词库页切换词书、桌面小组件点击「认识/下一词」）均调用 `WordPlaybackCoordinator` 的方法。
- Coordinator 状态变更后：
  1. `snapshot: StateFlow<PlaybackSnapshot>` 瞬间驱动悬浮条 Compose 重组（0ms 延迟）；
  2. 通过 `WidgetSyncBridge`（150ms 防抖合并）异步触发 `WordBarCompactWidget().updateAll(context)` 与 `WordBarCardWidget().updateAll(context)`，避免快速连续切词引发小组件频繁 IPC 刷新。
- **进程被杀后的小组件独立运行**：当悬浮条未开启且 App 进程被系统回收后，用户点击桌面小组件「下一个 / 认识 / 发音」，Glance `ActionCallback` 拉起进程、`AppContainer` 调用 `coordinator.ensureInitialized()` 从 DataStore + Room 恢复上次的词库与位置，完成操作后回写进度并刷新小组件，全程无感无缝。

---

## 六、分阶段里程碑与可直接执行的任务清单

> **执行约定**：本计划书按 TDD（先单测、后实现、再验证提交）拆分为 6 个里程碑（M0–M5）、共 16 个原子任务。每完成一个任务都对应一次可编译、可通过测试的 Git Commit。

### Milestone 0：工程脚手架与词库编译管线（Day 1–2）

#### Task 0.1：初始化 Android Gradle 工程与 Version Catalog
- **Files**:
  - Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`
  - Create: `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`
  - Create: `app/src/main/java/io/github/wordbar/WordBarApplication.kt`
- **Interfaces**:
  - Produces: 可编译的空壳 Android App（AGP 9 内置 Kotlin + `kotlin.plugin.compose` + KSP + Room + DataStore + Glance + `kotlinx-serialization`）
- **Steps**:
  - [ ] 初始化 Git 仓库与 `.gitignore`（忽略 `.gradle/`、`build/`、`local.properties`、`*.jks`），创建 MIT `LICENSE` 与 `NOTICE.md`。
  - [ ] 配置 `gradle/libs.versions.toml` 与 `app/build.gradle.kts`：`compileSdk = 36`, `targetSdk = 35`, `minSdk = 26`, `JavaVersion.VERSION_17`，启用 Compose 与 `kotlinx.serialization`，配置 KSP 处理 `room-compiler`（注意 AGP 9 不声明 `org.jetbrains.kotlin.android` 与 `kapt`）。
  - [ ] 在 `AndroidManifest.xml` 中预先声明核心权限（`SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`）与 `WordBarApplication`。
  - [ ] 运行 `./gradlew assembleDebug` 验证构建链路完全打通。
  - [ ] Commit: `chore: scaffold Android project with AGP 9, Compose, Room, DataStore, and Glance`

#### Task 0.2：编写词库编译脚本 `tools/build_dict_db.py` 并生成预打包只读库
- **Files**:
  - Create: `tools/build_dict_db.py`
  - Create: `tools/sample_dict.json`（50 词 MIT 示例库，供开源仓库直接构建）
  - Create: `tools/test_build_dict_db.py`
  - Output: `app/src/main/assets/databases/word_catalog.db`
- **Interfaces**:
  - Produces: 严格符合 §4.1 `dict_books` & `catalog_words` 表结构与索引的 SQLite 文件（含 HTML 标签清洗与 `VACUUM` 压缩）
- **Steps**:
  - [ ] 编写 `tools/test_build_dict_db.py`：验证脚本解析 `desktop-word-helper` 风格 JSON（含 `<b>` 真题标签、缺失音标、重复大小写词条去重）并产出正确表结构、索引和行数。
  - [ ] 运行 `python -m unittest tools/test_build_dict_db.py` 确认初始失败。
  - [ ] 实现 `tools/build_dict_db.py`：支持 `--sample`（编译 `sample_dict.json`）、`--source-dir <path>`（编译本地 `desktop-word-helper/assets/dict`）、`--from-github jonesli/desktop-word-helper`（直接拉取 7 套词库 48,905 词编译）。DDL 字段类型、非空约束、`DEFAULT` 值与索引名严格对齐 Room `@Entity` 声明（Task 1.1 开启 `room.schemaLocation` 后用单测核对 `createFromAsset` 校验零报错）。
  - [ ] 运行单测确认全部通过；执行 `python tools/build_dict_db.py --sample --out app/src/main/assets/databases/word_catalog.db` 生成仓库默认库；可选在本地用 `--from-github` 验证 48,905 词构建耗时与最终体积。
  - [ ] Commit: `feat(tools): add dictionary JSON to SQLite compiler with unit tests`

---

### Milestone 1：数据层、学习队列引擎与播放协调器（Day 3–6）

#### Task 1.1：定义核心领域模型与双 Room 数据库
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/model/WordModels.kt`
  - Create: `app/src/main/java/io/github/wordbar/model/ProgressModels.kt`
  - Create: `app/src/main/java/io/github/wordbar/model/SettingsModels.kt`
  - Create: `app/src/main/java/io/github/wordbar/model/PlaybackState.kt`
  - Create: `app/src/main/java/io/github/wordbar/data/catalog/CatalogEntities.kt`, `CatalogDao.kt`, `CatalogDatabase.kt`
  - Create: `app/src/main/java/io/github/wordbar/data/user/UserEntities.kt`, `UserDao.kt`, `UserDatabase.kt`
  - Create: `app/src/main/java/io/github/wordbar/data/WordRepository.kt`
  - Test: `app/src/test/java/io/github/wordbar/data/StatsCalculatorTest.kt`
- **Interfaces**:
  - Produces: `CatalogDatabase`, `UserDatabase`, `WordRepository`（支持内置词库、自定义词库、`@FAV` 收藏夹、`@UNKNOWN` 不熟悉词本统一查询与搜索，及 `StatsCalculator` 连续打卡/近 7 天/30 天统计计算）
- **Steps**:
  - [ ] 编写 `StatsCalculatorTest`：覆盖今日打卡、昨日已打今天未打保持连击、跨月跨年连续天数、空记录返回 0、近 7 天与近 30 天零值补齐。
  - [ ] 运行 `./gradlew testDebugUnitTest --tests "*.StatsCalculatorTest"` 确认失败。
  - [ ] 实现领域模型、双 Room 数据库与 `WordRepository`（注意自定义词 ID 统一采用 `CUSTOM_ID_OFFSET = 1_000_000_000L` 与内置词彻底隔离）。
  - [ ] 运行单测与 `./gradlew assembleDebug`（验证 KSP Room Schema 编译零警告）。
  - [ ] Commit: `feat(data): implement dual Room databases, models, and stats calculator`

#### Task 1.2：实现 `SettingsRepository`（DataStore）与设置边界保护
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/data/prefs/SettingsRepository.kt`
  - Test: `app/src/test/java/io/github/wordbar/data/SettingsClampTest.kt`
- **Interfaces**:
  - Produces: `SettingsRepository`（暴露 `settings: Flow<DisplaySettings>` 及 `update { ... }` 原子更新，所有数值自动做范围夹紧）
- **Steps**:
  - [ ] 编写 `SettingsClampTest`：验证 `staySec` 夹紧 `[2, 60]`、`scrollSpeedDp` 夹紧 `[20, 140]`、`barOpacity` 夹紧 `[0.5f, 1f]`、`dailyGoal` 夹紧 `[10, 2000]`、按钮 bitmask 编解码无损往返。
  - [ ] 实现 `SettingsRepository` 与 `BarButtons` 位掩码转换。
  - [ ] 运行 `./gradlew testDebugUnitTest --tests "*.SettingsClampTest"` 确认通过。
  - [ ] Commit: `feat(prefs): add DataStore SettingsRepository with bounds clamping`

#### Task 1.3：实现核心学习队列引擎 `StudyQueueEngine`
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/engine/StudyQueueEngine.kt`
  - Test: `app/src/test/java/io/github/wordbar/engine/StudyQueueEngineTest.kt`
- **Interfaces**:
  - Consumes: `WordProgress`, `MasteryStatus`, `PlayOrder`
  - Produces: `StudyQueueEngine`
- **Steps**:
  - [ ] 编写 `StudyQueueEngineTest` 覆盖关键场景：
    - 顺序模式保持原序列、随机模式（固定种子）打乱且不遗漏；
    - `skipKnown = true` 过滤已认识词；**全词库全部标记认识后自动回退全量循环不返回空队列**；
    - `nextId()` 到达末尾自动回环并上报 `wrappedAround = true`；`prevId()` 从索引 0 回绕到末尾；
    - `boostUnknown = true` 时，调用 `enqueueSoon(id, 3..5)` 将该生词插到前方 3–5 步位置且不无限膨胀队列长度（上限 1.5 倍池长）；
    - 空词库安全返回 `null` 不抛 `ArithmeticException` / `IndexOutOfBoundsException`。
  - [ ] 运行单测确认失败，随后实现 `StudyQueueEngine`。
  - [ ] 运行 `./gradlew testDebugUnitTest --tests "*.StudyQueueEngineTest"` 全部通过。
  - [ ] Commit: `feat(engine): implement StudyQueueEngine with skip-known and unknown boost`

#### Task 1.4：实现 `SpeechEngine`、`WordPlaybackCoordinator` 与 `AppContainer`
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/engine/SpeechEngine.kt`
  - Create: `app/src/main/java/io/github/wordbar/engine/WordPlaybackCoordinator.kt`
  - Create: `app/src/main/java/io/github/wordbar/di/AppContainer.kt`
  - Modify: `app/src/main/java/io/github/wordbar/WordBarApplication.kt`
  - Test: `app/src/test/java/io/github/wordbar/engine/WordPlaybackCoordinatorTest.kt`
- **Interfaces**:
  - Consumes: `WordRepository`, `SettingsRepository`, `StudyQueueEngine`, `WidgetSyncBridge`（先用 no-op 回调接口解耦，M4 接入真实 Glance 刷新）
  - Produces: `WordPlaybackCoordinator`, `SpeechEngine`, `AppContainer`
- **Steps**:
  - [ ] 编写 `WordPlaybackCoordinatorTest`（使用内存 Fake Repository & Fake SpeechEngine）：
    - 验证切换词库重建队列并推送最新 `PlaybackSnapshot`；
    - 验证标记 `KNOWN` 与 `toggleFavorite` **互相独立不覆盖**（修复原版核心 bug）；
    - 验证 `nextWord(countAsShown = true)` 正确累加今日展示次数，且当 `autoSpeak = true && !hidePron` 时自动触发朗读；
    - 验证队列走完一轮自动触发按最新进度重建（刚标认识的词在下一轮被跳过）；
    - 验证 `resetAllProgress()` 清空统计并重置当前进度。
  - [ ] 实现 `SpeechEngine`（含 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`、语音包检测）与 `WordPlaybackCoordinator`（使用 `Mutex` 串行化状态变更防止悬浮条/小组件并发切词竞态）。
  - [ ] 装配 `AppContainer` 并在 `WordBarApplication.onCreate()` 初始化通知渠道。
  - [ ] 运行 `./gradlew testDebugUnitTest` 确认全部 JVM 单测通过。
  - [ ] Commit: `feat(engine): add WordPlaybackCoordinator, SpeechEngine, and AppContainer`

---

### Milestone 2：全局悬浮条核心实现（Day 7–13）

#### Task 2.1：悬浮窗生命周期桥、WindowManager 控制器与手势仲裁
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/overlay/OverlayLifecycleOwner.kt`
  - Create: `app/src/main/java/io/github/wordbar/overlay/OverlayGestures.kt`
  - Create: `app/src/main/java/io/github/wordbar/overlay/OverlayWindowController.kt`
  - Test: `app/src/test/java/io/github/wordbar/overlay/OverlayGestureMathTest.kt`
- **Interfaces**:
  - Produces: `OverlayLifecycleOwner`, `OverlayGestureClassifier`（纯数学分类器可单测）, `OverlayWindowController`（`show()`, `hide()`, `setExpanded(Boolean)`, `setEdgeDocked(Boolean, DockSide)`, `updatePosition(x, y)`）
- **Steps**:
  - [ ] 编写 `OverlayGestureMathTest`：测试单击（位移 `< slop`）、左滑/右滑切词（水平速滑超过 `48dp` 且角度满足横向比）、拖拽（纵向移动或超 `220ms`）、边缘吸附判定（距左右边缘 `< 20dp` 返回 `LEFT`/`RIGHT`）、坐标安全区夹紧（不超出状态栏/刘海/底部导航栏）与卡片上/下展开方向自动计算（悬浮条位于屏幕下半部时卡片向上展开）。
  - [ ] 实现 `OverlayLifecycleOwner`、`OverlayGestures` 与 `OverlayWindowController`（展开态自动追加 `FLAG_WATCH_OUTSIDE_TOUCH` 监听外部点击收起；收起态严格保持 `FLAG_NOT_FOCUSABLE`）。
  - [ ] 运行 `./gradlew testDebugUnitTest --tests "*.OverlayGestureMathTest"` 通过。
  - [ ] Commit: `feat(overlay): add OverlayLifecycleOwner, WindowController, and gesture classifier`

#### Task 2.2：悬浮条 UI（跑马灯 / 定时双引擎 + 详情卡 + 边缘耳标）
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/ui/theme/ThemePalette.kt`
  - Create: `app/src/main/java/io/github/wordbar/overlay/ui/FloatingBarContent.kt`
  - Create: `app/src/main/java/io/github/wordbar/overlay/ui/WordDetailCard.kt`
  - Create: `app/src/main/java/io/github/wordbar/overlay/ui/EdgeDockPill.kt`
- **Interfaces**:
  - Consumes: `PlaybackSnapshot`, `DisplaySettings`, `ThemePalette`
  - Produces: 完整的 Compose 悬浮 UI 树，接收 `isScreenInteractive: Boolean` 控制帧动画启停
- **Steps**:
  - [ ] 定义 `ThemePalette.kt`：精确还原原项目 5 套渐变主题色（Blue `#3F7BFF→#5F8DFF`、Purple `#7C4DFF→#9C6DFF`、Green `#0FA968→#2EC284`、Orange `#F2711C→#FF9A3C`、Dark `#2B2F3A→#3A4050`）+ 第 6 套 Material You 动态取色。
  - [ ] 实现 `FloatingBarContent.kt`：
    - **Scroll 模式**：`LaunchedEffect(wordId, isPaused, isExpanded, isScreenInteractive, speedDp)` 内基于 `withFrameNanos` 驱动 `offsetPx` 从容器右缘平滑平移至 `-textWidth`，滚完触发 `onNextWord()`；采用 `Modifier.graphicsLayer { translationX = offsetPx }` 避免每帧触发重组与重新测量！
    - **Flash 模式**：居中省略号/两行自适应展示，使用单协程倒计时，暂停/展开/息屏时冻结剩余时间。
    - 底部 2dp 今日目标进度细条；按 `barButtonsMask` 动态渲染控制按钮；标记时短暂闪现 600ms 状态提示。
  - [ ] 实现 `WordDetailCard.kt`：展示完整单词、US/UK 可点击发声胶囊、多词性释义、普通例句与真题例句（带蓝色左边框）、底部「认识 / 不熟悉 / 收藏」大按钮、进度计数与设置跳转。
  - [ ] 实现 `EdgeDockPill.kt`：26dp × 44dp 半透明贴边 `Aa` 耳标，支持轻点展开与上下拖拽调整高度。
  - [ ] 运行 `./gradlew assembleDebug` 确认编译通过。
  - [ ] Commit: `feat(overlay): build floating bar marquee/flash UI, detail card, and edge dock pill`

#### Task 2.3：`OverlayWordService`（Android 14/15 `specialUse` 合规 + 息屏/横屏适配）
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/overlay/ScreenStateReceiver.kt`
  - Create: `app/src/main/java/io/github/wordbar/overlay/OverlayWordService.kt`
  - Modify: `app/src/main/AndroidManifest.xml`
- **Interfaces**:
  - Consumes: `WordPlaybackCoordinator`, `OverlayWindowController`
  - Produces: `OverlayWordService`（支持 Intent Action：`ACTION_START`, `ACTION_STOP`, `ACTION_TOGGLE_VISIBILITY`, `ACTION_TOGGLE_PAUSE`, `ACTION_NEXT_WORD`, `ACTION_SPEAK`）
- **Steps**:
  - [ ] 在 `AndroidManifest.xml` 注册 `OverlayWordService`（`foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`）。
  - [ ] 实现 `OverlayWordService`：
    - 启动时先校验 `Settings.canDrawOverlays(this)`，无权限则优雅自停不崩溃；
    - 使用 `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)` 挂起低打扰常驻通知，通知栏实时同步当前词与释义并提供「显示/隐藏」「暂停/继续」「下一词」按钮；
    - 注册 `ScreenStateReceiver`（息屏停帧、解锁恢复）并在 `onConfigurationChanged` 中响应横屏自动收边与竖屏自动恢复；
    - 封装静态 `startSafely(context)` 方法，捕获 `ForegroundServiceStartNotAllowedException` 并降级发引导通知。
  - [ ] 真机/模拟器实测验证命令：
    ```powershell
    ./gradlew installDebug
    adb shell appops set io.github.wordbar SYSTEM_ALERT_WINDOW allow
    adb shell am start-foreground-service -n io.github.wordbar/.overlay.OverlayWordService -a io.github.wordbar.ACTION_START
    ```
    检查：悬浮条正常浮在其他 App 上方、跑马灯顺滑、点词展开详情卡、点外部自动收起、拖到右缘自动吸边、息屏后再亮屏无缝恢复、打字时不抢键盘焦点。
  - [ ] Commit: `feat(overlay): implement specialUse OverlayWordService with screen and orientation handling`

---

### Milestone 3：主应用 4 Tab UI、词库导入导出与系统入口（Day 14–18）

#### Task 3.1：权限检测工具、国产 ROM 保活引导与首页控制中心（Home Tab）
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/system/PermissionHelper.kt`
  - Create: `app/src/main/java/io/github/wordbar/system/RomGuideProvider.kt`
  - Create: `app/src/main/java/io/github/wordbar/ui/theme/WordBarTheme.kt`
  - Create: `app/src/main/java/io/github/wordbar/ui/navigation/MainNavHost.kt`
  - Create: `app/src/main/java/io/github/wordbar/ui/home/HomeScreen.kt`
  - Create: `app/src/main/java/io/github/wordbar/ui/MainActivity.kt`
  - Modify: `app/src/main/AndroidManifest.xml`
- **Steps**:
  - [ ] 实现 `PermissionHelper`（检测悬浮窗、通知、电池优化白名单及构造安全跳转 `Intent`）与 `RomGuideProvider`（覆盖小米 HyperOS、OPPO ColorOS、vivo OriginOS、华为 HarmonyOS、三星及原生 Android 保活提示）。
  - [ ] 实现 `MainActivity` + `MainNavHost`（4 Tab：控制 / 词库 / 统计 / 设置）与 `HomeScreen`：包含大号悬浮条主开关、实时可交互外观预览条、权限状态检查卡片、今日目标进度环、快捷切换词库/模式。
  - [ ] 确认未授悬浮窗权限时点击开关直接弹出友好说明并跳转系统设置，返回页面自动重新检测（`Lifecycle.Event.ON_RESUME`）并自动拉起悬浮条。
  - [ ] Commit: `feat(ui): add MainActivity, 4-tab navigation, HomeScreen, and ROM permission guide`

#### Task 3.2：词库管理、全文搜索与 JSON/CSV 导入导出（Dicts Tab）
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/data/DictImporterExporter.kt`
  - Create: `app/src/main/java/io/github/wordbar/ui/dicts/DictsScreen.kt`
  - Test: `app/src/test/java/io/github/wordbar/data/DictImporterExporterTest.kt`
- **Interfaces**:
  - Consumes: `WordRepository`, `WordPlaybackCoordinator`
  - Produces: `DictImporterExporter`（支持导入 `desktop-word-helper` JSON / CSV / TXT，支持导出与导入学习进度备份 JSON，且兼容原桌面端 `config.json` 的 `progress` 与 `stats` 导入）
- **Steps**:
  - [ ] 编写 `DictImporterExporterTest`：验证标准 `desktop-word-helper` JSON 导入、含表头/无表头/带引号逗号的 CSV 导入、非法格式报错信息明确、学习进度导出后再导入完全一致、兼容导入原桌面端 `config.json`。
  - [ ] 实现 `DictImporterExporter`（大文件流式分批每 500 条写入一个 Room 事务，防止内存峰值与 ANR）。
  - [ ] 实现 `DictsScreen`：内置 7 套词库双列网格 + 自定义词书列表（支持长按删除）+ 顶部「不熟悉词本 / 收藏夹 / 已认识」芯片入口 + 词内搜索与点击试听 + SAF 文件导入按钮。
  - [ ] 运行 `./gradlew testDebugUnitTest --tests "*.DictImporterExporterTest"` 通过。
  - [ ] Commit: `feat(dicts): add dictionary screen, search, and JSON/CSV import-export`

#### Task 3.3：学习统计图表与完整设置页（Stats & Settings Tabs）
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/ui/stats/StatsScreen.kt`
  - Create: `app/src/main/java/io/github/wordbar/ui/settings/SettingsScreen.kt`
- **Steps**:
  - [ ] 实现 `StatsScreen`：4×2 指标卡片网格、基于 Compose `Canvas` 自绘的近 7 天 / 30 天交互式柱状图（点击单柱高亮并显示当日展示与标记详情）、导出/导入学习进度备份按钮。
  - [ ] 实现 `SettingsScreen`：完整覆盖 §4.2 所有设置项（双模式参数滑块、学习策略、发音与 TTS 检测按钮、主题色圆点与透明/字号/宽度调节、8 个悬浮条按钮独立开关、横屏自动收边、清空进度二次确认弹窗、关于与开源致谢）。
  - [ ] 所有设置修改即时流式生效到正在运行的悬浮条（无需重启服务）。
  - [ ] Commit: `feat(ui): implement StatsScreen chart and full SettingsScreen`

#### Task 3.4：下拉快捷磁贴、App Shortcuts 与开机恢复提醒
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/system/WordBarTileService.kt`
  - Create: `app/src/main/java/io/github/wordbar/system/BootReminderReceiver.kt`
  - Create: `app/src/main/res/xml/shortcuts.xml`
  - Modify: `app/src/main/AndroidManifest.xml`
- **Steps**:
  - [ ] 实现 `WordBarTileService`：与 `OverlayWordService` 运行状态同步（`STATE_ACTIVE` / `STATE_INACTIVE`），点击一键启停；若无悬浮窗权限则调用 `startActivityAndCollapse()`（兼容 API 34+ `PendingIntent` 重载）拉起授权页。
  - [ ] 实现 `BootReminderReceiver`：仅在用户开启 `boot_reminder` 时生效，发送静默可点击恢复通知（完美规避 Android 15+ 后台启动 FGS 异常）。
  - [ ] 添加 `shortcuts.xml`（快捷入口：开关悬浮条、收藏夹、学习统计）。
  - [ ] 真机验证下拉栏添加磁贴后一键启停悬浮条。
  - [ ] Commit: `feat(system): add Quick Settings Tile, App Shortcuts, and Android 15-safe boot reminder`

---

### Milestone 4：二期主屏桌面小组件与双端同步（Day 19–23）

#### Task 4.1：实现 Jetpack Glance `4×1` 紧凑条与 `4×2` 标准卡片小组件
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/widget/WordBarCompactWidget.kt`
  - Create: `app/src/main/java/io/github/wordbar/widget/WordBarCardWidget.kt`
  - Create: `app/src/main/java/io/github/wordbar/widget/WidgetReceivers.kt`
  - Create: `app/src/main/java/io/github/wordbar/widget/WidgetActions.kt`
  - Create: `app/src/main/res/xml/widget_compact_info.xml`
  - Create: `app/src/main/res/xml/widget_card_info.xml`
  - Modify: `app/src/main/AndroidManifest.xml`
- **Interfaces**:
  - Consumes: `WordPlaybackCoordinator`, `DisplaySettings`, `ThemePalette`
  - Produces: 两个独立的桌面小组件及 `ActionCallback`（上一词、下一词、标认识、切换收藏、TTS 发音、打开主界面）
- **Steps**:
  - [ ] 配置 `widget_compact_info.xml`（`targetCellWidth=4, targetCellHeight=1, resizeMode=horizontal`）与 `widget_card_info.xml`（`targetCellWidth=4, targetCellHeight=2, resizeMode=horizontal|vertical`），支持透明圆角与用户选择的主题配色。
  - [ ] 实现 `WidgetActions.kt`：每个 `ActionCallback.onAction` 均通过 `(context.applicationContext as WordBarApplication).container.coordinator` 执行 `ensureInitialized()` 后再变更状态，确保冷进程下点击小组件照常响应。
  - [ ] 实现 `WordBarCompactWidget` 与 `WordBarCardWidget`，从 `coordinator.snapshot` 与 `settings` 直接渲染当前词、音标、释义、（4×2 含首条例句）与今日进度。
  - [ ] Commit: `feat(widget): add 4x1 compact and 4x2 card Jetpack Glance widgets`

#### Task 4.2：双端实时同步桥接、WorkManager 定时刷新与一键添桌
- **Files**:
  - Create: `app/src/main/java/io/github/wordbar/widget/WidgetSyncBridge.kt`
  - Create: `app/src/main/java/io/github/wordbar/widget/WidgetRefreshWorker.kt`
  - Modify: `app/src/main/java/io/github/wordbar/di/AppContainer.kt`
  - Modify: `app/src/main/java/io/github/wordbar/ui/home/HomeScreen.kt`
- **Steps**:
  - [ ] 实现 `WidgetSyncBridge`：防抖 150ms 合并更新请求，仅在桌面已放置至少一个小组件实例时才调用 Glance `updateAll()`，零无效 IPC。
  - [ ] 将真实 `WidgetSyncBridge` 注入 `WordPlaybackCoordinator`，实现双向同步（悬浮条点“认识” -> 桌面小组件立刻切到下一词；桌面小组件点“收藏” -> 悬浮条星标立刻高亮）。
  - [ ] 实现 `WidgetRefreshWorker`（`PeriodicWorkRequestBuilder(..., 15, TimeUnit.MINUTES)`）：仅在桌面存在小组件且悬浮条未运行时自动轮换下一个词（避免与正在滚动的悬浮条争抢词序）。
  - [ ] 在 `HomeScreen` 接入 `AppWidgetManager.requestPinAppWidget` 一键将小组件固定到手机主屏。
  - [ ] 真机双向同步实测验证：同时开启悬浮条与主屏 `4×2` 小组件，交替在两边点击“下一词 / 认识 / 收藏 / 换主题”，确认两端状态始终一致。
  - [ ] Commit: `feat(widget): wire bidirectional WidgetSyncBridge and WorkManager refresh`

---

### Milestone 5：深度调优、CI/CD 与开源 v1.0.0 发布（Day 24–28）

#### Task 5.1：R8 混淆规则、APK 瘦身与性能功耗基准验收
- **Files**:
  - Modify: `app/build.gradle.kts`, `app/proguard-rules.pro`
- **Steps**:
  - [ ] 开启 Release 构建 `isMinifyEnabled = true`、`isShrinkResources = true`，补充 `kotlinx.serialization` 与 Room 必要 keep 规则。
  - [ ] 使用完整 7 套词库编译 Release APK，验证：
    ```powershell
    python tools/build_dict_db.py --from-github jonesli/desktop-word-helper --out app/src/main/assets/databases/word_catalog.db
    ./gradlew assembleRelease testReleaseUnitTest
    ```
  - [ ] 用 Android Studio Profiler / `adb shell dumpsys meminfo io.github.wordbar` 验证常驻悬浮条 PSS 内存 ≤ 45MB，息屏 30 分钟后 `adb shell dumpsys batterystats` 确认无异常 WakeLock 与后台 CPU 唤醒。
  - [ ] Commit: `perf(release): enable R8 shrinking and verify proguard rules`

#### Task 5.2：GitHub Actions CI/CD 与开源仓库文档完善
- **Files**:
  - Create: `.github/workflows/ci.yml`
  - Create: `.github/workflows/release.yml`
  - Create: `README.md`, `CONTRIBUTING.md`, `NOTICE.md`
- **Steps**:
  - [ ] 配置 `ci.yml`：每次 Push / PR 自动运行 Python 词库脚本单测、`./gradlew testDebugUnitTest`、`./gradlew lintDebug`、`./gradlew assembleDebug`。
  - [ ] 配置 `release.yml`：推送 `v*` tag 自动构建并上传已签名的 Release APK（含精简内置 Demo 版及构建说明，签名密钥通过 GitHub Secrets 注入）。
  - [ ] 完善 `README.md`（功能截图/GIF、与 `desktop-word-helper` 的致谢与差异、一键自建完整 7 套词库 APK 命令、国产 ROM 保活配置指南、MIT 协议与词库版权声明）。
  - [ ] Commit: `docs(oss): add CI/CD workflows, README, NOTICE, and release pipeline`

---

## 七、Review Focus：最易翻车的 8 个边界场景与验收清单

以下 8 类场景在真实 Android 手机上最容易导致崩溃或体验崩坏，**必须全部覆盖单测或真机验收**：

1. **Android 15+ 后台启动前台服务崩溃**：在 Android 15/16 设备重启或后台状态下触发恢复逻辑，不得抛 `ForegroundServiceStartNotAllowedException`，必须安全降级为可点击通知。（归属 Task 2.3 / 3.4）
2. **全词库全部标记“认识”后卡死或除零异常**：当 `skipKnown = true` 且当前词库所有词均被标为 `KNOWN` 时，`StudyQueueEngine` 必须回退至全量池循环并提示“本词库已全部掌握”，绝不返回空或崩溃。（归属 Task 1.3 单测）
3. **收藏与掌握度互相覆盖**：对已收藏单词点击“认识”或“不熟悉”，不得清除 `isFavorite`；取消收藏也不得重置 `mastery`。（归属 Task 1.4 单测）
4. **悬浮窗抢占软键盘焦点与返回键**：在微信/浏览器打开输入框打字时，悬浮条必须始终保持 `FLAG_NOT_FOCUSABLE`，不得弹出后收起键盘或拦截宿主 App 的返回手势。（归属 Task 2.1 / 2.3 真机测试）
5. **系统字体缩放 / 刘海屏 / 横竖屏切换导致悬浮条飞出屏幕**：在设置超大系统字体、挖孔屏顶部、横屏转竖屏后，坐标必须自动夹紧在当前屏幕安全区内，绝不丢失到可视区域之外。（归属 Task 2.1 单测 + 真机测试）
6. **无英文 TTS 语音包的国产精简 ROM**：设备未装英文 TTS 引擎时，点击发音或开启自动发音绝不抛出未捕获异常，设置页显示清晰安装引导。（归属 Task 1.4 / 3.3）
7. **超长词条或超长释义撑爆悬浮条与小组件**：如 GRE 长难词配 5 条词性释义时，Scroll 模式能完整滚动显示，Flash 模式与 `4×1` 小组件优雅单行/两行截断不遮挡右侧控制按钮。（归属 Task 2.2 / 4.1）
8. **悬浮条与小组件并发操作竞态**：用户在桌面刚点击小组件“下一个”，100ms 内又通过通知栏点“认识”，`WordPlaybackCoordinator` 内部 `Mutex` 必须保证操作按序执行且两端最终词条完全一致。（归属 Task 1.4 / 4.2）

### 量化验收指标汇总

| 验收维度 | 目标指标 | 验证方式 |
| :--- | :--- | :--- |
| **冷启动到悬浮条显示** | ≤ 600ms（中端机） | `adb shell am start -W` + Logcat 首帧时间戳 |
| **悬浮条常驻内存（PSS）** | ≤ 45MB（含 7 套词库切换后） | `adb shell dumpsys meminfo io.github.wordbar` |
| **息屏后台耗电** | 无 WakeLock，帧循环挂起，CPU 唤醒 ≈ 0 次/小时 | `adb shell dumpsys batterystats` |
| **APK 体积（Release R8）** | 仅 Demo 词库 ≤ 6MB；含全部 7 套 4.9 万词 ≤ 10MB | `apkanalyzer apk file-size` |
| **核心引擎单测覆盖** | `StudyQueueEngine`、`Coordinator`、`Stats`、`Importer`、`GestureMath` 关键分支 100% 绿灯 | `./gradlew testDebugUnitTest` |

---

## 八、后续演进路线（v1.1+ 可选规划）

在 v1.0.0 稳定自用并开源后，可按需增量演进（不阻塞首版交付）：

1. **v1.1 记忆算法增强**：在不破坏原版轻量模式的前提下，新增可选 **FSRS / 简化 SM-2 复习模式**，根据遗忘曲线安排复习优先级。
2. **v1.2 跨端同步**：支持通过 **WebDAV（坚果云/自建）** 同步 `user_learning` 进度 JSON，并与 PC 端 `desktop-word-helper` 的 `config.json` 双向同步进度，做到“电脑上班背、手机通勤接着背”。
3. **v1.3 高级词库生态**：支持一键导入 Anki `.apkg` / 欧路词典生词本，支持在浏览器/阅读器中通过 Android 文本选择菜单（`ACTION_PROCESS_TEXT`）一键把陌生词划词加入“生词本”。
4. **v1.4 智能免打扰白名单**：基于可选无障碍或使用情况统计权限（默认不申请），在指定 App（如全屏游戏、视频 App、相机）前台运行时自动收边隐藏，切出自动恢复。
