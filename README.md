# 桌面背单词助手 Android 版（WordBar Android）

借鉴开源项目 [jonesli/desktop-word-helper](https://github.com/jonesli/desktop-word-helper)（复刻经典软件《不知不觉背单词》）设计的纯原生 Android 桌面背单词工具：**全局悬浮条为主 + 主屏桌面小组件为辅**，纯离线、零账号、零网络权限。

## 核心功能

- **全局悬浮词条（`SYSTEM_ALERT_WINDOW` + `specialUse` 前台服务）**
  - **跑马灯滚动 / 定时静止**双展示模式，底部 2dp 今日目标进度条，不抢输入法焦点；
  - **触屏手势重构**：单击词条展开/收起悬浮详情卡（点击外部自动收起）、左右滑快速切换上下词、长按弹出快捷菜单、拖至屏幕边缘自动吸边收纳为半透明 `Aa` 耳标；
  - **省电与场景适配**：息屏自动停止帧循环与计时器（零 WakeLock），横屏看视频/玩游戏自动收边避让，切回竖屏自动恢复；
  - **8 个快捷按钮独立开关**、6 套主题配色（原版 5 套渐变色 + Material You 跟随系统）、字号/透明度/宽度比例实时预览生效。
- **主屏桌面小组件（Jetpack Glance）**
  - 提供 **`4×1` 紧凑词条** 与 **`4×2` 标准卡片** 两种尺寸，与悬浮条共享同一队列与进度数据源，两端操作（切词、标记认识、收藏、朗读）实时双向同步；
  - 内置 WorkManager 周期刷新，且支持主应用一键固定到桌面。
- **词库与学习管理**
  - 双 Room 数据库物理分离：只读内置词库（`word_catalog.db`）与用户学习数据（`user_learning.db`）互不干扰；
  - 拆分掌握状态（`NEW / UNKNOWN / KNOWN`）与收藏标记（`isFavorite`），支持「不熟悉词本」「收藏夹」「已认识」专项复习与可选「不熟悉词短期回流」；
  - 支持直接导入 `desktop-word-helper` 格式 `.json` 或 `.csv` / `.txt` 词书，支持导出学习备份以及**一键迁移 PC 端 `desktop-word-helper` 的 `config.json` 学习记录**。
- **离线发音与系统快捷入口**
  - Android 原生 `TextToSpeech`（美音/英音切换 + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` 听歌不打断压低音量 + 缺失英文语音包安装引导）；
  - 下拉控制中心快捷磁贴（Quick Settings Tile）、常驻通知栏控制按钮、App Shortcuts 及适配 Android 15+ 的开机一键恢复通知。

## 构建与编译完整 7 套词库（约 4.9 万词）

### 环境要求
- JDK 17 / JDK 21
- Android SDK（`compileSdk 36`，`minSdk 26` / Android 8.0+）
- Python 3.10+（仅编译词库脚本使用，零第三方依赖）

### 1. 默认构建（内置 MIT 示例词库，50 词）

```bash
./gradlew testDebugUnitTest assembleDebug
```

### 2. 个人自用：一键打包完整 7 套词库（48,905 词）

仓库默认仅提交 MIT 协议的示例小词库。个人自用时，运行以下命令即可从 `jonesli/desktop-word-helper` 拉取四级/六级/考研/托福/托业/雅思/GRE 七套词库并编译为预打包只读 SQLite：

```bash
python tools/build_dict_db.py --from-github jonesli/desktop-word-helper --out app/src/main/assets/databases/word_catalog.db
./gradlew assembleRelease
```

如本地已有 `desktop-word-helper/assets/dict` 目录，也可用离线路径：

```bash
python tools/build_dict_db.py --source-dir /path/to/desktop-word-helper/assets/dict --out app/src/main/assets/databases/word_catalog.db
```

## 国产 ROM 权限与保活建议

- 在应用首页「权限与保活检查」卡片中，可一键授予**悬浮窗权限**、**通知权限**和**忽略电池优化**；
- 首页内置针对小米 HyperOS / OPPO ColorOS / vivo OriginOS / 华为 HarmonyOS / 三星 One UI 的对应保活步骤指引。

## 开源协议与致谢

- 代码采用 [MIT License](LICENSE) 开源；
- 产品灵感源自 [jonesli/desktop-word-helper](https://github.com/jonesli/desktop-word-helper)，词库版权与使用范围说明详见 [NOTICE.md](NOTICE.md)。
