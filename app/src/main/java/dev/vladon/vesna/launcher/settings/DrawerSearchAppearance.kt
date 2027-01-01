package dev.vladon.vesna.launcher.settings

import androidx.core.graphics.ColorUtils

internal data class DrawerSearchAppearance(
    val transparency: Int = 0,
    val wireframe: Boolean = false,
    val shadow: Boolean = false,
    val radiusDp: Int = 22,
) {
    init {
        require(transparency in 0..100 && radiusDp in 0..22)
    }

    fun fill(color: Int, background: Int): Int = when {
        wireframe || transparency == 100 -> background
        transparency == 0 -> color
        else -> ColorUtils.blendARGB(color, background, transparency / 100f)
    }

    fun encode() = "$transparency,$wireframe,$shadow,$radiusDp"

    companion object {
        val Default = DrawerSearchAppearance()

        fun decode(saved: String?): DrawerSearchAppearance {
            val parts = saved?.split(',', limit = 4) ?: return Default
            if (parts.size != 4) return Default
            return DrawerSearchAppearance(
                parts[0].toIntOrNull()?.takeIf { it in 0..100 } ?: return Default,
                parts[1].toBooleanStrictOrNull() ?: return Default,
                parts[2].toBooleanStrictOrNull() ?: return Default,
                parts[3].toIntOrNull()?.takeIf { it in 0..22 } ?: return Default,
            )
        }
    }
}
