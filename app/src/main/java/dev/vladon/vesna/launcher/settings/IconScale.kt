package dev.vladon.vesna.launcher.settings

/** Icon artwork sizes offered in Settings, as percentages of the default artwork. */
internal object IconScale {
    const val DEFAULT = 100
    const val MIN = 70
    const val MAX = 200
    const val DRAWER_MIN = 70
    const val DRAWER_MAX = 200
    const val DOCK_MIN = 70
    const val DOCK_MAX = 200
    const val FOLDER_MIN = 70
    const val FOLDER_MAX = 200

    /** Enforces the Home minimum; stored values above the slider endpoint remain valid. */
    fun coerce(percent: Int): Int = percent.coerceAtLeast(MIN)
}
