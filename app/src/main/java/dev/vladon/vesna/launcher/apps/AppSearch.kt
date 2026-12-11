package dev.vladon.vesna.launcher.apps

import dev.vladon.vesna.launcher.search.searchKey
import java.text.Normalizer

/** A searchable snapshot of the installed apps in drawer order. */
internal class AppSearch(
    private val apps: List<LauncherApp>,
    hiddenApps: Set<AppKey> = emptySet(),
) {
    private val hiddenApps = hiddenApps.toSet()
    private val browsingApps = if (this.hiddenApps.isEmpty()) apps else apps.filterNot { it.key in this.hiddenApps }
    private var labelKeys: Array<String>? = null

    fun filter(query: String?): List<LauncherApp> {
        val needle = searchKey(query.orEmpty())
        if (needle.isEmpty()) return browsingApps
        val keys = labelKeys ?: Array(apps.size) { searchKey(apps[it].label) }.also { labelKeys = it }
        val matches = ArrayList<LauncherApp>()
        val allowFuzzy = needle.codePointCount(0, needle.length) >= 4
        var fuzzyMatches: ArrayList<LauncherApp>? = null
        for (index in keys.indices) {
            if (keys[index].contains(needle)) {
                matches.add(apps[index])
            } else if (allowFuzzy && matchesFuzzyAppSearch(keys[index], needle)) {
                val fuzzy = fuzzyMatches ?: ArrayList<LauncherApp>().also { fuzzyMatches = it }
                fuzzy.add(apps[index])
            }
        }
        fuzzyMatches?.let { matches.addAll(it) }
        return matches
    }
}

/** Both inputs are normalized; callers enable fuzzy matching only for queries of four code points or more. */
internal fun matchesFuzzyAppSearch(label: String, needle: String): Boolean {
    if (needle.length > label.length + 2) return false
    var start = 0
    while (start < label.length) {
        val first = label.codePointAt(start)
        if (!isSearchMark(first)) {
            var labelIndex = start
            var queryIndex = 0
            while (labelIndex < label.length && queryIndex < needle.length) {
                val labelPoint = label.codePointAt(labelIndex)
                val queryPoint = needle.codePointAt(queryIndex)
                if (labelPoint != queryPoint) break
                labelIndex += Character.charCount(labelPoint)
                queryIndex += Character.charCount(queryPoint)
            }
            if (queryIndex == needle.length) return true

            val queryPoint = needle.codePointAt(queryIndex)
            val nextQuery = queryIndex + Character.charCount(queryPoint)
            val labelPoint = if (labelIndex < label.length) label.codePointAt(labelIndex) else -1

            // Do not evade a meaningful diacritic by dropping a query character at a span edge.
            if (label.regionMatches(labelIndex, needle, nextQuery, needle.length - nextQuery) &&
                !protectedSearchDifference(queryPoint, if (nextQuery == needle.length) labelPoint else -1) &&
                (queryIndex != 0 || start == 0 || !protectedSearchDifference(queryPoint, label.codePointBefore(start)))
            ) return true

            if (labelPoint >= 0) {
                val nextLabel = labelIndex + Character.charCount(labelPoint)
                if (label.regionMatches(nextLabel, needle, nextQuery, needle.length - nextQuery) &&
                    !protectedSearchDifference(queryPoint, labelPoint)
                ) return true
                if (!isSearchMark(labelPoint) &&
                    label.regionMatches(nextLabel, needle, queryIndex, needle.length - queryIndex)
                ) return true
                if (nextQuery < needle.length && nextLabel < label.length &&
                    needle.codePointAt(nextQuery) == labelPoint && label.codePointAt(nextLabel) == queryPoint
                ) {
                    val afterQuery = nextQuery + Character.charCount(labelPoint)
                    val afterLabel = nextLabel + Character.charCount(queryPoint)
                    if (label.regionMatches(afterLabel, needle, afterQuery, needle.length - afterQuery) &&
                        !protectedSearchDifference(queryPoint, labelPoint)
                    ) return true
                }
            }
        }
        start += Character.charCount(first)
    }
    return false
}

private fun isSearchMark(point: Int): Boolean = when (Character.getType(point)) {
    Character.NON_SPACING_MARK.toInt(),
    Character.COMBINING_SPACING_MARK.toInt(),
    Character.ENCLOSING_MARK.toInt() -> true
    else -> false
}

private fun protectedSearchDifference(first: Int, second: Int): Boolean {
    if ((first >= 0 && isSearchMark(first)) || (second >= 0 && isSearchMark(second))) return true
    if (first == second) return false
    if (first < 128 || second < 128 ||
        Character.UnicodeScript.of(first) != Character.UnicodeScript.of(second)
    ) return false
    val left = Normalizer.normalize(String(Character.toChars(first)), Normalizer.Form.NFD)
    val right = Normalizer.normalize(String(Character.toChars(second)), Normalizer.Form.NFD)
    if (left.codePointAt(0) != right.codePointAt(0) || left == right) return false

    fun onlyMarksAfterBase(text: String): Boolean {
        var index = Character.charCount(text.codePointAt(0))
        while (index < text.length) {
            val point = text.codePointAt(index)
            if (!isSearchMark(point)) return false
            index += Character.charCount(point)
        }
        return true
    }
    return onlyMarksAfterBase(left) && onlyMarksAfterBase(right)
}
