package com.example.readmymi.mqtt

enum class MqttTrustMode(val prefValue: String) {
    SYSTEM("system"),
    CUSTOM_CA("custom_ca");

    companion object {
        fun fromPrefValue(value: String?): MqttTrustMode {
            return entries.firstOrNull { it.prefValue == value } ?: SYSTEM
        }
    }
}

data class MqttCredentials(
    val username: String,
    val password: String
) {
    override fun toString(): String {
        return "MqttCredentials(hasUsername=${username.isNotEmpty()}, hasPassword=${password.isNotEmpty()})"
    }
}

data class MqttConfig(
    val enabled: Boolean,
    val consentGranted: Boolean,
    val host: String,
    val port: Int = 8883,
    val topicPrefix: String = MqttPayloadSerializer.DEFAULT_TOPIC_PREFIX,
    val publishIntervalSeconds: Int = 60,
    val matchScanInterval: Boolean = false,
    val trustMode: MqttTrustMode = MqttTrustMode.SYSTEM,
    val customCaPem: String = "",
    val clientId: String = "readmymi-android"
) {
    fun sanitizedTopicPrefix(): String = MqttPayloadSerializer.normalizePrefix(topicPrefix)

    fun serverUri(): String = "ssl://${host.trim()}:$port"

    fun isValidForConnect(): Boolean {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return false
        if (cleanHost.contains("://") || cleanHost.any { it.isWhitespace() }) return false
        if (port !in 1..65535) return false
        if (clientId.isBlank()) return false
        if (trustMode == MqttTrustMode.CUSTOM_CA && customCaPem.isBlank()) return false
        return true
    }

    override fun toString(): String {
        return "MqttConfig(enabled=$enabled, consentGranted=$consentGranted, host=${host.trim()}, port=$port, " +
            "topicPrefix=${sanitizedTopicPrefix()}, publishIntervalSeconds=$publishIntervalSeconds, " +
            "matchScanInterval=$matchScanInterval, trustMode=$trustMode, hasCustomCa=${customCaPem.isNotBlank()}, clientId=$clientId)"
    }
}

sealed class MqttConnectionState {
    data object Disabled : MqttConnectionState()
    data class Disconnected(val reason: String? = null) : MqttConnectionState()
    data object WaitingForNetwork : MqttConnectionState()
    data object Connecting : MqttConnectionState()
    data class Connected(val sinceMs: Long) : MqttConnectionState()
    data class Reconnecting(
        val attempt: Int,
        val nextRetryDelayMs: Long,
        val lastError: String? = null
    ) : MqttConnectionState()
    data class Error(val message: String) : MqttConnectionState()
}

data class MqttStatusSnapshot(
    val state: MqttConnectionState = MqttConnectionState.Disabled,
    val pendingOutboxCount: Int = 0,
    val lastPublishTimestampMs: Long? = null,
    val lastError: String? = null
)

data class MqttTestResult(
    val success: Boolean,
    val message: String
)
