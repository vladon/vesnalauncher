package dev.vladon.vesna.launcher.settings

/** Workspace page indicator styles (#174). COUNTER is retained for existing preferences. */
enum class PageIndicator(val preferenceValue: String) {
    NONE("none"),
    CIRCLE("circle"),
    DOT("dot"),
    LINE("line"),
    COUNTER("counter");

    companion object {
        fun fromPreference(value: String?): PageIndicator =
            entries.firstOrNull { it.preferenceValue == value } ?: LINE
    }
}
