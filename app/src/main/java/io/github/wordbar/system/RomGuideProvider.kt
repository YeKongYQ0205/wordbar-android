package io.github.wordbar.system

import android.os.Build

data class RomGuide(
    val brandLabel: String,
    val steps: List<String>,
)

object RomGuideProvider {

    fun currentGuide(): RomGuide {
        val m = Build.MANUFACTURER.orEmpty().lowercase()
        return when {
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> RomGuide(
                brandLabel = "小米 / Redmi（HyperOS / MIUI）",
                steps = listOf(
                    "进入「应用信息 → 权限管理」，允许「悬浮窗」与「后台弹出界面」。",
                    "进入「应用信息 → 省电策略」，设为「无限制」。",
                    "在最近任务中下拉锁定本应用，防止切换多应用后被系统清理。",
                ),
            )
            m.contains("oppo") || m.contains("oneplus") || m.contains("realme") -> RomGuide(
                brandLabel = "OPPO / 一加 / 真我（ColorOS）",
                steps = listOf(
                    "进入「应用详情 → 耗电管理」，开启「允许完全后台行为」与「允许应用自启动」。",
                    "确认「显示在其他应用上层」已开启，最近任务右上角锁定卡片。",
                ),
            )
            m.contains("vivo") || m.contains("iqoo") -> RomGuide(
                brandLabel = "vivo / iQOO（OriginOS）",
                steps = listOf(
                    "进入「i管家 → 应用管理 → 权限管理」，开启「悬浮窗」与「后台高耗电允许」。",
                    "在最近任务界面下滑卡片锁定本应用。",
                ),
            )
            m.contains("huawei") || m.contains("honor") -> RomGuide(
                brandLabel = "华为 / 荣耀（HarmonyOS / MagicOS）",
                steps = listOf(
                    "进入「设置 → 应用 → 应用启动管理」，关闭本应用自动管理并手动开启「允许后台活动」。",
                    "在「悬浮窗」权限中开启本应用。",
                ),
            )
            m.contains("samsung") -> RomGuide(
                brandLabel = "三星（One UI）",
                steps = listOf(
                    "进入「应用信息 → 电池」，选择「不受限制」。",
                    "在「出现在顶部」中允许本应用显示悬浮窗。",
                ),
            )
            else -> RomGuide(
                brandLabel = "原生 Android / 其他设备",
                steps = listOf(
                    "授予「显示在其他应用上层」与「通知」权限。",
                    "建议将电池优化设为「不受限制」，即可稳定常驻；息屏时应用自动停止动画，几乎零耗电。",
                ),
            )
        }
    }
}
