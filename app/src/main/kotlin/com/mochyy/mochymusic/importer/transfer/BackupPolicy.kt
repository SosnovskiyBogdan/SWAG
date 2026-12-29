package com.mochyy.mochymusic.importer.transfer

internal object BackupPolicy {
    private val credentials = Regex("password|passwd|secret|accesstoken|refreshtoken|authtoken|apikey|privatekey|authorization|cookie|credentials|bearer|sessionkey|oauth|jwt|loginverifier|clientsession")
    private val secretValue = Regex("""(?i)(?:^|[?&\s"{])(?:bearer\s+|(?:access[_-]?token|refresh[_-]?token|api[_-]?key|authorization|cookie|password|token|key)["']?\s*[:=])""")

    fun sensitive(name: String): Boolean {
        val normalized = name.lowercase().filter { it.isLetterOrDigit() }
        return credentials.containsMatchIn(normalized) || normalized.endsWith("token") || normalized.endsWith("session")
    }

    fun exclude(name: String, value: Any?): Boolean =
        sensitive(name) || when (value) {
            is String -> secretValue.containsMatchIn(value)
            is Set<*> -> value.any { it is String && secretValue.containsMatchIn(it) }
            else -> false
        }

    fun supported(format: Int, latest: Int, database: Int, current: Int) =
        format in 1..latest && database in 1..current
}
