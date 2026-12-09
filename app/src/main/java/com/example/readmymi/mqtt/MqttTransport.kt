package com.example.readmymi.mqtt

interface MqttTransport {
    val isConnected: Boolean

    suspend fun connect(
        config: MqttConfig,
        credentials: MqttCredentials,
        lwtTopic: String,
        lwtPayload: ByteArray,
        onConnectionLost: (String) -> Unit
    )

    suspend fun publish(
        topic: String,
        payload: ByteArray,
        qos: Int,
        retained: Boolean
    )

    suspend fun disconnect(quiesceTimeoutMs: Long = 1_500L)

    fun close()
}
