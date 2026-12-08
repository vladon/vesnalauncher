package dev.vladon.vesna.launcher.settings

enum class PageTransition(val preferenceValue: String) {
    NONE("none"),
    SIMPLE("simple"),
    CUBE("cube"),
    CARD_STACK("card_stack"),
    TABLET("tablet"),
    REVOLVING_DOOR("revolving_door"),
    FLIP("flip"),
    FLIP_VERTICAL("flip_vertical"),
    IN_AND_OUT("in_and_out");

    companion object {
        fun fromPreference(value: String?): PageTransition = when (value) {
            "instant" -> NONE
            "slide" -> SIMPLE
            else -> entries.firstOrNull { it.preferenceValue == value } ?: SIMPLE
        }
    }
}
