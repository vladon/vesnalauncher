package dev.vladon.vesna.launcher.workspace

/** The caller holds the shortcut mutation lock and has a durable recovery journal. */
internal suspend fun finalizeConfiguredPin(
    accepted: Boolean,
    confirmedLabel: () -> String?,
    commit: suspend (String) -> AppActionPinResult,
    rollback: () -> Unit,
    complete: () -> Unit,
): AppActionPinResult {
    if (!accepted) {
        rollback()
        return AppActionPinResult.UNAVAILABLE
    }
    val label = confirmedLabel()
    if (label == null) {
        rollback()
        return AppActionPinResult.UNAVAILABLE
    }
    val result = commit(label)
    if (result == AppActionPinResult.PINNED) complete() else rollback()
    return result
}
