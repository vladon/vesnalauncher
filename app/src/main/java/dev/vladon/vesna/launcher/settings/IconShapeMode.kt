package dev.vladon.vesna.launcher.settings

internal enum class IconShapeMode(val preferenceValue: String) {
    SYSTEM("system"), ROUND("round"), SQUIRCLE("squircle"), ROUNDED_SQUARE("rounded_square"),
    FLOWER("flower"), SQUARE("square"), TEARDROP("teardrop"), PEBBLE("pebble"),
    VESSEL("vessel"), PENTAGON("pentagon"), HEXAGON_FLAT("hexagon_flat"),
    HEXAGON_POINT("hexagon_point"), HEPTAGON("heptagon"), OCTAGON("octagon"),
    CROP("crop"), CUSTOM("custom"),
}

internal enum class IconCornerType { ROUND, SQUIRCLE, CROP }
internal data class IconCorner(val type: IconCornerType = IconCornerType.ROUND, val percent: Int = 100)
internal data class CustomIconShape(val corners: List<IconCorner> = List(4) { IconCorner() })
