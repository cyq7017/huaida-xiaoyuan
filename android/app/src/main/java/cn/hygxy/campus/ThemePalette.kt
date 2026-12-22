package cn.hygxy.campus

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * 六种预设主题色板（参考 NewClass 风格）。
 */
enum class AppThemePalette(
    val id: String,
    val label: String,
    val primaryHex: String,
    val gradStartHex: String,
    val gradEndHex: String
) {
    SKY_BLUE("sky", "晴空蓝", "#2563EB", "#3B82F6", "#6366F1"),
    CREAM_ORANGE("orange", "奶油橘猫", "#D97706", "#F59E0B", "#EA580C"),
    MINT_FOREST("mint", "薄荷森林", "#059669", "#10B981", "#0D9488"),
    SAKURA_CAMPUS("sakura", "樱花校园", "#DB2777", "#EC4899", "#F43F5E"),
    TARO_PURPLE("taro", "香芋紫", "#7C3AED", "#8B5CF6", "#6366F1"),
    MINIMAL_MONO("mono", "极简黑白", "#1E293B", "#334155", "#0F172A");

    val primaryColor: Int get() = Color.parseColor(primaryHex)
    val gradStartColor: Int get() = Color.parseColor(gradStartHex)
    val gradEndColor: Int get() = Color.parseColor(gradEndHex)

    fun createHeroDrawable(radiusDp: Float, density: Float): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(gradStartColor, gradEndColor)
        ).apply {
            cornerRadius = radiusDp * density
        }
    }

    companion object {
        fun fromId(id: String?): AppThemePalette =
            entries.firstOrNull { it.id == id } ?: SKY_BLUE
    }
}
