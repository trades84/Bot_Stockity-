package com.trades84.botstockity

data class FactorDisplaySnapshot(
    val value: String,
    val label: String,
    val detail: String
)

data class LastScanDisplaySnapshot(
    val signal: String,
    val score: String,
    val buy: String,
    val difference: String,
    val sell: String,
    val reason: String,
    val factors: Map<String, FactorDisplaySnapshot>,
    val marketFilterStatus: String,
    val marketFilterCandle: String,
    val captureResult: String,
    val scanStartedElapsed: Long,
    val expiryAtElapsed: Long,
    val buyTimerAtScan: String,
    val expiryTimerAtScan: String,
    val buyTimerAtDisplay: String,
    val expiryTimerAtDisplay: String
)

class LastScanDisplayState {
    private var saved: LastScanDisplaySnapshot? = null
    var expired: Boolean = false
        private set

    fun save(snapshot: LastScanDisplaySnapshot) {
        saved = snapshot
        expired = false
    }

    fun current(nowElapsed: Long): LastScanDisplaySnapshot? {
        val value = saved ?: return null
        if (value.expiryAtElapsed > 0L && nowElapsed >= value.expiryAtElapsed) {
            saved = null
            expired = true
            return null
        }
        return value
    }

    fun clear() {
        saved = null
        expired = false
    }

    fun ageSeconds(nowElapsed: Long): Long? =
        saved?.let { ((nowElapsed - it.scanStartedElapsed).coerceAtLeast(0L) / 1000L) }
}
