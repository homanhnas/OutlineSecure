package com.outlinesecure.core.common

/**
 * Privacy-preserving logger that strips Outline keys, credentials, IPv4/IPv6 addresses,
 * and query parameters before emitting diagnostic lines.
 * Never logs sensitive user data in release builds.
 */
object SafeLogger {

    private val ssKeyRegex = Regex("ss://\\S+", RegexOption.IGNORE_CASE)
    private val ipv4Regex = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
    private val ipv6Regex = Regex("\\b(?:[0-9a-fA-F]{0,4}:){2,7}[0-9a-fA-F]{0,4}\\b")
    private val secretParamRegex = Regex("(password|secret|key|prefix|token)=[^&\\s]+", RegexOption.IGNORE_CASE)

    @Volatile
    var sink: (level: Level, tag: String, message: String) -> Unit = { _, _, _ -> }

    @Volatile
    var enabled: Boolean = false

    enum class Level { DEBUG, INFO, WARN, ERROR }

    fun sanitize(raw: String): String {
        return raw
            .replace(ssKeyRegex, "ss://[REDACTED]")
            .replace(secretParamRegex, "$1=[REDACTED]")
            .replace(ipv4Regex, "[REDACTED_IPV4]")
            .replace(ipv6Regex, "[REDACTED_IPV6]")
    }

    fun d(tag: String, message: String) = emit(Level.DEBUG, tag, message)
    fun i(tag: String, message: String) = emit(Level.INFO, tag, message)
    fun w(tag: String, message: String) = emit(Level.WARN, tag, message)
    fun e(tag: String, message: String, errorType: String? = null) {
        val suffix = if (errorType.isNullOrBlank()) "" else " ($errorType)"
        emit(Level.ERROR, tag, "$message$suffix")
    }

    private fun emit(level: Level, tag: String, message: String) {
        if (!enabled) return
        sink(level, tag, sanitize(message))
    }
}
