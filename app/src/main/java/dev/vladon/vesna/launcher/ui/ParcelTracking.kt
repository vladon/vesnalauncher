package dev.vladon.vesna.launcher.ui

/** Check the printed identifier, not shipment status. No carrier lookup while typing. */
internal fun isUpsParcelNumber(query: String): Boolean {
    if (query.length != 18 || !query.startsWith("1Z") || query.last() !in '0'..'9') return false
    var sum = query.last() - '0'
    for (index in 2 until query.lastIndex) {
        val value = when (val c = query[index]) {
            in '0'..'9' -> c - '0'
            in 'A'..'Z' -> c - 'A' + 2 // The units digit cycles from A=2 through I=0.
            else -> return false
        }
        sum += if (index % 2 == 0) value else 2 * value
    }
    return sum % 10 == 0
}
