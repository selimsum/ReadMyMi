package com.example.readmymi.mqtt

import com.example.readmymi.AppLogger
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.MqttPingSender
import org.eclipse.paho.client.mqttv3.internal.ClientComms
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PahoMqttTransport(
    private val onAcquireWakeLock: () -> Unit,
    private val onReleaseWakeLock: () -> Unit
) : MqttTransport {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 25_000L
        private const val PUBLISH_TIMEOUT_MS = 15_000L
        private const val DISCONNECT_TIMEOUT_MS = 2_000L
        private const val KEEP_ALIVE_SECONDS = 60

        internal fun sanitizeError(t: Throwable?, credentials: MqttCredentials? = null): String {
            if (t == null) return "Unknown MQTT error"
            val name = t.javaClass.simpleName
            val msg = t.message?.trim().orEmpty()
            val cause = t.cause
            val base = if (msg.isNotEmpty()) "$name: $msg" else name
            var formatted = if (cause != null && cause !== t) {
                val rootCause = generateSequence(cause) { next ->
                    next.cause?.takeIf { it !== next }
                }.last()
                val causeName = rootCause.javaClass.simpleName
                val causeMsg = rootCause.message?.trim().orEmpty()
                val causePart = if (causeMsg.isNotEmpty()) "$causeName: $causeMsg" else causeName
                if (!base.contains(causePart)) "$base (cause: $causePart)" else base
            } else {
                base
            }
            if (credentials != null) {
                if (credentials.username.isNotEmpty()) {
                    formatted = formatted.replace(credentials.username, "[redacted]")
                }
                if (credentials.password.isNotEmpty()) {
                    formatted = formatted.replace(credentials.password, "[redacted]")
                }
            }
            return formatted
        }
    }

    @Volatile
    private var client: MqttAsyncClient? = null
    private var lastCredentials: MqttCredentials? = null

    override val isConnected: Boolean
        get() = client?.isConnected == true

    override suspend fun connect(
        config: MqttConfig,
        credentials: MqttCredentials,
        lwtTopic: String,
        lwtPayload: ByteArray,
        onConnectionLost: (String) -> Unit
    ) {
        close()
        lastCredentials = credentials
        val pingSender = WakeAwarePingSender(onAcquireWakeLock, onReleaseWakeLock)
        val asyncClient = MqttAsyncClient(
            config.serverUri(),
            config.clientId,
            MemoryPersistence(),
            pingSender
        )
        client = asyncClient

        asyncClient.setCallback(object : MqttCallback {
            override fun connectionLost(cause: Throwable?) {
                onConnectionLost(sanitizeError(cause, credentials))
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) = Unit

            override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
        })

        val options = MqttConnectOptions().apply {
            mqttVersion = MqttConnectOptions.MQTT_VERSION_3_1_1
            isCleanSession = true
            isAutomaticReconnect = false
            keepAliveInterval = KEEP_ALIVE_SECONDS
            connectionTimeout = 20
            maxInflight = 20
            // Keep Paho's SNIHostName intact on Android Conscrypt (Paho 1.2.5's
            // isHttpsHostnameVerificationEnabled overwrites SSLParameters and strips SNI),
            // while still verifying server certificate hostnames via HostnameVerifier.
            isHttpsHostnameVerificationEnabled = false
            sslHostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
            socketFactory = MqttTlsFactory.createSocketFactory(config.trustMode, config.customCaPem)
            if (credentials.username.isNotEmpty()) {
                userName = credentials.username
            }
            if (credentials.password.isNotEmpty()) {
                password = credentials.password.toCharArray()
            }
            setWill(lwtTopic, lwtPayload, 1, true)
        }

        try {
            awaitAction(CONNECT_TIMEOUT_MS, "connect", credentials) { listener ->
                asyncClient.connect(options, null, listener)
            }
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override suspend fun publish(
        topic: String,
        payload: ByteArray,
        qos: Int,
        retained: Boolean
    ) {
        val activeClient = client ?: throw IllegalStateException("MQTT client is not initialized")
        if (!activeClient.isConnected) {
            throw IllegalStateException("MQTT client is not connected")
        }
        val message = MqttMessage(payload).apply {
            this.qos = qos
            isRetained = retained
        }
        awaitAction(PUBLISH_TIMEOUT_MS, "publish", lastCredentials) { listener ->
            activeClient.publish(topic, message, null, listener)
        }
    }

    override suspend fun disconnect(quiesceTimeoutMs: Long) {
        val activeClient = client ?: return
        if (!activeClient.isConnected) return
        try {
            awaitAction(DISCONNECT_TIMEOUT_MS, "disconnect", lastCredentials) { listener ->
                activeClient.disconnect(quiesceTimeoutMs, null, listener)
            }
        } catch (e: Throwable) {
            AppLogger.log("MQTT", "Disconnect notice: ${sanitizeError(e, lastCredentials)}")
        }
    }

    override fun close() {
        val activeClient = client
        client = null
        lastCredentials = null
        if (activeClient != null) {
            try {
                if (activeClient.isConnected) {
                    activeClient.disconnectForcibly(200L, 500L, false)
                }
            } catch (_: Throwable) {
            }
            try {
                activeClient.close(true)
            } catch (_: Throwable) {
            }
        }
    }

    private suspend fun awaitAction(
        timeoutMs: Long,
        operationName: String,
        credentials: MqttCredentials?,
        block: (IMqttActionListener) -> Unit
    ) {
        val completed = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Unit> { cont ->
                val listener = object : IMqttActionListener {
                    override fun onSuccess(asyncActionToken: IMqttToken?) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                        if (cont.isActive) {
                            val err = exception ?: IllegalStateException("MQTT $operationName failed")
                            cont.resumeWithException(RuntimeException(sanitizeError(err, credentials), err))
                        }
                    }
                }
                try {
                    block(listener)
                } catch (e: Throwable) {
                    if (cont.isActive) {
                        cont.resumeWithException(RuntimeException(sanitizeError(e, credentials), e))
                    }
                }
            }
            true
        }
        if (completed == null) {
            throw SocketTimeoutException("MQTT $operationName timed out after ${timeoutMs / 1000}s")
        }
    }

    private class WakeAwarePingSender(
        private val onAcquireWakeLock: () -> Unit,
        private val onReleaseWakeLock: () -> Unit
    ) : MqttPingSender {
        @Volatile
        private var comms: ClientComms? = null
        private var executor: ScheduledExecutorService? = null
        private var scheduledFuture: ScheduledFuture<*>? = null

        override fun init(comms: ClientComms) {
            this.comms = comms
        }

        override fun start() {
            stop()
            executor = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "ReadMyMi-MqttPing").apply { isDaemon = true }
            }
            val delay = comms?.keepAlive ?: (KEEP_ALIVE_SECONDS * 1000L)
            schedule(delay.coerceAtLeast(1_000L))
        }

        override fun stop() {
            scheduledFuture?.cancel(false)
            scheduledFuture = null
            executor?.shutdownNow()
            executor = null
        }

        override fun schedule(delayInMilliseconds: Long) {
            val exec = executor ?: return
            if (exec.isShutdown) return
            scheduledFuture = exec.schedule({
                val activeComms = comms ?: return@schedule
                var acquired = false
                try {
                    onAcquireWakeLock()
                    acquired = true
                    val token = activeComms.checkForActivity(object : IMqttActionListener {
                        override fun onSuccess(asyncActionToken: IMqttToken?) {
                            if (acquired) {
                                acquired = false
                                onReleaseWakeLock()
                            }
                        }

                        override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                            if (acquired) {
                                acquired = false
                                onReleaseWakeLock()
                            }
                        }
                    })
                    if (token == null && acquired) {
                        acquired = false
                        onReleaseWakeLock()
                    }
                } catch (_: Throwable) {
                    if (acquired) {
                        onReleaseWakeLock()
                    }
                }
            }, delayInMilliseconds.coerceAtLeast(1_000L), TimeUnit.MILLISECONDS)
        }
    }
}
