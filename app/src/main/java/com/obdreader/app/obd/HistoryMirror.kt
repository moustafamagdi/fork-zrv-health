package com.obdreader.app.obd

/** Resolve a interrupted dual-write without guessing which independently modified copy is newer. */
object HistoryMirror {
    enum class Action { CURRENT, IMPORT_LEGACY, FINISH_MIRROR, CONFLICT }
    fun action(currentLegacy: String, committed: String?, pendingFrom: String?): Action {
        if (committed == null) return Action.IMPORT_LEGACY
        if (pendingFrom != null) {
            return if (currentLegacy == committed || currentLegacy == pendingFrom) Action.FINISH_MIRROR else Action.CONFLICT
        }
        return if (currentLegacy == committed) Action.CURRENT else Action.IMPORT_LEGACY
    }
}
