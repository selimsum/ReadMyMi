package com.example.readmymi.mqtt

import com.example.readmymi.SensorData
import com.example.readmymi.data.MqttOutboxEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.eclipse.paho.client.mqttv3.MqttException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLHandshakeException

@OptIn(ExperimentalCoroutinesApi::class)
class MqttPublisherTest {

    private data class PublishedMsg(
        val topic: String,
        val payload: String,
        val qos: Int,
        val retained: Boolean
    )

    private class FakeTransport(
        var connectError: Throwable? = null,
        var failPublishForTopic: ((String) -> Boolean)? = null
    ) : MqttTransport {
        override var isConnected: Boolean = false
        val published = mutableListOf<PublishedMsg>()
        var connectCount = 0
        var disconnectCount = 0
        var closeCount = 0
        var lastLwtTopic: String? = null
        var lastLwtPayload: String? = null
        private var lostCallback: ((String) -> Unit)? = null

        override suspend fun connect(
            config: MqttConfig,
            credentials: MqttCredentials,
            lwtTopic: String,
            lwtPayload: ByteArray,
            onConnectionLost: (String) -> Unit
        ) {
            connectCount++
            lastLwtTopic = lwtTopic
            lastLwtPayload = lwtPayload.toString(Charsets.UTF_8)
            connectError?.let { throw it }
            isConnected = true
            lostCallback = onConnectionLost
        }

        override suspend fun publish(topic: String, payload: ByteArray, qos: Int, retained: Boolean) {
            if (!isConnected) throw IllegalStateException("Not connected")
            if (failPublishForTopic?.invoke(topic) == true) {
                throw RuntimeException("Simulated publish failure")
            }
            published.add(PublishedMsg(topic, payload.toString(Charsets.UTF_8), qos, retained))
        }

        override suspend fun disconnect(quiesceTimeoutMs: Long) {
            disconnectCount++
            isConnected = false
        }

        override fun close() {
            closeCount++
            isConnected = false
        }

        fun simulateDrop(reason: String = "Connection reset") {
            isConnected = false
            lostCallback?.invoke(reason)
        }
    }

    private class FakeOutboxRepository : MqttOutboxRepository {
        private val nextId = AtomicLong(1L)
        private val rows = mutableListOf<MqttOutboxEntity>()

        override suspend fun insert(entry: MqttOutboxEntity): Long {
            val duplicate = rows.any { it.macAddress == entry.macAddress && it.timestamp == entry.timestamp }
            if (duplicate) return -1L
            val id = nextId.getAndIncrement()
            rows.add(entry.copy(id = id))
            return id
        }

        override suspend fun insertAll(entries: List<MqttOutboxEntity>) {
            entries.forEach { insert(it) }
        }

        override suspend fun getOldestBatch(limit: Int): List<MqttOutboxEntity> {
            return rows.sortedWith(compareBy<MqttOutboxEntity>({ it.timestamp }, { it.id })).take(limit)
        }

        override suspend fun deleteByIds(ids: List<Long>) {
            val idSet = ids.toSet()
            rows.removeAll { it.id in idSet }
        }

        override suspend fun count(): Int = rows.size

        override suspend fun trimToMaxRows(maxRows: Int) {
            if (rows.size > maxRows) {
                val keep = rows.sortedWith(
                    compareByDescending<MqttOutboxEntity> { it.timestamp }.thenByDescending { it.id }
                )
                    .take(maxRows)
                    .map { it.id }
                    .toSet()
                rows.removeAll { it.id !in keep }
            }
        }
    }

    private class FakeNetworkMonitor(var available: Boolean = true) : MqttNetworkMonitor {
        override fun isNetworkAvailable(): Boolean = available
        override fun start(onAvailable: () -> Unit, onLost: () -> Unit) = Unit
        override fun stop() = Unit
    }

    private fun sampleConfig(enabled: Boolean = true, consent: Boolean = true) = MqttConfig(
        enabled = enabled,
        consentGranted = consent,
        host = "broker.emqx.example.com",
        port = 8883,
        topicPrefix = "readmymi",
        publishIntervalSeconds = 60,
        trustMode = MqttTrustMode.SYSTEM,
        clientId = "readmymi-test"
    )

    @Test
    fun `disabled or unconsented publisher never connects or enqueues`() = runTest {
        val transport = FakeTransport()
        val outbox = FakeOutboxRepository()
        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { sampleConfig(enabled = false, consent = false) },
            credentialsProvider = { MqttCredentials("user", "secret") },
            outbox = outbox,
            transportFactory = { transport },
            networkMonitor = FakeNetworkMonitor(true),
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        publisher.start()
        publisher.onSensorReading(
            SensorData("AA:BB:CC:DD:EE:FF", temperature = 22.5, humidity = 45.0, battery = 80, timestamp = 1_000L)
        )
        runCurrent()

        assertEquals(0, transport.connectCount)
        assertEquals(0, outbox.count())
        assertEquals(MqttConnectionState.Disabled, publisher.status.value.state)
    }

    @Test
    fun `live reading publishes retained state while cached reading is ignored`() = runTest {
        val transport = FakeTransport()
        val outbox = FakeOutboxRepository()
        var now = 100_000L
        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { sampleConfig() },
            credentialsProvider = { MqttCredentials("alice", "s3cr3t") },
            outbox = outbox,
            transportFactory = { transport },
            networkMonitor = FakeNetworkMonitor(true),
            clock = { now },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        publisher.start()
        advanceTimeBy(100)
        runCurrent()
        assertTrue(transport.isConnected)

        // Cached reading must never publish to state or enter outbox
        publisher.onSensorReading(
            SensorData("AA:BB:CC:DD:EE:FF", temperature = 21.0, humidity = 40.0, battery = 85, timestamp = 100_000L, isCachedReading = true)
        )
        runCurrent()
        assertEquals(0, outbox.count())
        assertFalse(transport.published.any { it.topic.endsWith("/state") })

        // Live reading publishes retained state immediately
        publisher.onSensorReading(
            SensorData("aa:bb:cc:dd:ee:ff", temperature = 22.35, humidity = 43.2, battery = 87, timestamp = 100_000L, isCachedReading = false)
        )
        advanceTimeBy(100)
        runCurrent()

        val stateMsgs = transport.published.filter { it.topic == "readmymi/AA:BB:CC:DD:EE:FF/state" }
        assertEquals(1, stateMsgs.size)
        assertEquals(1, stateMsgs[0].qos)
        assertTrue(stateMsgs[0].retained)
        assertEquals(
            "{\"mac\":\"AA:BB:CC:DD:EE:FF\",\"temp_c\":22.35,\"hum\":43.2,\"batt\":87,\"ts\":100000,\"cached\":false}",
            stateMsgs[0].payload
        )
        assertEquals(0, outbox.count())
    }

    @Test
    fun `offline outage buffers readings and backfills chronologically on reconnect without duplicates`() = runTest {
        val transports = mutableListOf<FakeTransport>()
        val firstTransport = FakeTransport(connectError = RuntimeException("Network down"))
        val secondTransport = FakeTransport()
        transports.add(firstTransport)
        transports.add(secondTransport)
        var transportIdx = 0

        val outbox = FakeOutboxRepository()
        var now = 1_000L
        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { sampleConfig() },
            credentialsProvider = { MqttCredentials("user1", "pass1") },
            outbox = outbox,
            transportFactory = { transports[(transportIdx++).coerceAtMost(transports.lastIndex)] },
            backoff = ReconnectBackoff(initialDelayMs = 500L, maxDelayMs = 1_000L, jitterFactor = 0.0),
            networkMonitor = FakeNetworkMonitor(true),
            clock = { now },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        publisher.start()
        advanceTimeBy(50)
        runCurrent()

        // While offline, enqueue 3 readings (out of order + 1 duplicate)
        now = 60_000L
        publisher.onSensorReading(SensorData("AA:BB:CC:DD:EE:FF", temperature = 20.1, humidity = 40.0, battery = 90, timestamp = 60_000L))
        now = 120_000L
        publisher.onSensorReading(SensorData("AA:BB:CC:DD:EE:FF", temperature = 20.3, humidity = 41.0, battery = 89, timestamp = 120_000L))
        // Duplicate via history sync
        publisher.onHistorySynced(
            listOf(
                SensorData("AA:BB:CC:DD:EE:FF", temperature = 20.2, humidity = 40.5, battery = 90, timestamp = 90_000L),
                SensorData("AA:BB:CC:DD:EE:FF", temperature = 20.3, humidity = 41.0, battery = 89, timestamp = 120_000L)
            )
        )
        runCurrent()
        assertEquals(3, outbox.count())

        // Advance past reconnect backoff -> secondTransport connects and drains outbox
        advanceTimeBy(600)
        runCurrent()

        assertTrue(secondTransport.isConnected)
        assertEquals(0, outbox.count())

        val historyMsgs = secondTransport.published.filter { it.topic == "readmymi/AA:BB:CC:DD:EE:FF/history" }
        assertEquals(1, historyMsgs.size)
        assertEquals(1, historyMsgs[0].qos)
        assertFalse(historyMsgs[0].retained)
        assertEquals(
            "[{\"ts\":60000,\"temp_c\":20.1,\"hum\":40,\"batt\":90}," +
                "{\"ts\":90000,\"temp_c\":20.2,\"hum\":40.5,\"batt\":90}," +
                "{\"ts\":120000,\"temp_c\":20.3,\"hum\":41,\"batt\":89}]",
            historyMsgs[0].payload
        )

        val stateMsgs = secondTransport.published.filter { it.topic == "readmymi/AA:BB:CC:DD:EE:FF/state" }
        assertEquals(1, stateMsgs.size)
        assertTrue(stateMsgs[0].retained)
        assertEquals(
            "{\"mac\":\"AA:BB:CC:DD:EE:FF\",\"temp_c\":20.3,\"hum\":41,\"batt\":89,\"ts\":120000,\"cached\":false}",
            stateMsgs[0].payload
        )
    }

    @Test
    fun `partial failure during backfill retains unacked entries in outbox`() = runTest {
        val outbox = FakeOutboxRepository()
        outbox.insertAll(
            listOf(
                MqttOutboxEntity(macAddress = "AA:BB:CC:DD:EE:FF", temperature = 21.0, humidity = 41.0, battery = 88, timestamp = 1_000L),
                MqttOutboxEntity(macAddress = "AA:BB:CC:DD:EE:FF", temperature = 22.0, humidity = 42.0, battery = 88, timestamp = 2_000L)
            )
        )

        var historyAttempts = 0
        val transport = FakeTransport(
            failPublishForTopic = { topic ->
                if (topic.endsWith("/history")) {
                    historyAttempts++
                    historyAttempts == 2 // fail second chunk
                } else {
                    false
                }
            }
        )

        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { sampleConfig() },
            credentialsProvider = { MqttCredentials("user", "pass") },
            outbox = outbox,
            transportFactory = { transport },
            networkMonitor = FakeNetworkMonitor(true),
            maxHistoryPayloadBytes = 60, // forces 1 item per chunk
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        publisher.start()
        advanceTimeBy(100)
        runCurrent()

        // First item succeeded and was deleted; second failed and remains in outbox
        assertEquals(1, outbox.count())
        val remaining = outbox.getOldestBatch(10)
        assertEquals(2_000L, remaining.single().timestamp)
    }

    @Test
    fun `credentials never leak in logs, status errors, or toString`() = runTest {
        val secretUser = "super_secret_user_99"
        val secretPass = "ultra_secret_password_!42"
        val logs = mutableListOf<String>()
        val transport = FakeTransport(
            connectError = RuntimeException("Auth failed for $secretUser with $secretPass")
        )
        val creds = MqttCredentials(secretUser, secretPass)
        val cfg = sampleConfig()

        assertFalse(creds.toString().contains(secretUser))
        assertFalse(creds.toString().contains(secretPass))
        assertFalse(cfg.toString().contains(secretUser))
        assertFalse(cfg.toString().contains(secretPass))

        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { cfg },
            credentialsProvider = { creds },
            outbox = FakeOutboxRepository(),
            transportFactory = { transport },
            networkMonitor = FakeNetworkMonitor(true),
            ioDispatcher = StandardTestDispatcher(testScheduler),
            logger = { logs.add(it) }
        )

        publisher.start()
        advanceTimeBy(100)
        runCurrent()

        val lastError = publisher.status.value.lastError.orEmpty()
        assertFalse(lastError.contains(secretUser))
        assertFalse(lastError.contains(secretPass))
        logs.forEach { line ->
            assertFalse(line.contains(secretUser))
            assertFalse(line.contains(secretPass))
        }
    }

    @Test
    fun `stopSync publishes retained offline status and disconnects cleanly`() = runTest {
        val transport = FakeTransport()
        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { sampleConfig() },
            credentialsProvider = { MqttCredentials("u", "p") },
            outbox = FakeOutboxRepository(),
            transportFactory = { transport },
            networkMonitor = FakeNetworkMonitor(true),
            clock = { 500_000L },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        publisher.start()
        advanceTimeBy(100)
        runCurrent()
        assertTrue(transport.isConnected)
        assertEquals("readmymi/status", transport.lastLwtTopic)
        assertEquals("{\"online\":false,\"ts\":500000,\"lwt\":true}", transport.lastLwtPayload)

        publisher.stopSync()

        val statusMsgs = transport.published.filter { it.topic == "readmymi/status" }
        assertEquals(2, statusMsgs.size)
        assertEquals("{\"online\":true,\"ts\":500000}", statusMsgs[0].payload)
        assertEquals("{\"online\":false,\"ts\":500000}", statusMsgs[1].payload)
        assertTrue(statusMsgs[1].retained)
        assertEquals(1, transport.disconnectCount)
        assertEquals(1, transport.closeCount)
        assertEquals(MqttConnectionState.Disabled, publisher.status.value.state)
    }

    @Test
    fun `connect timeouts transition to Reconnecting and recover on retry`() = runTest {
        var attemptCount = 0
        val thirdTransport = FakeTransport()
        val timeoutTransport = object : MqttTransport {
            override val isConnected: Boolean = false
            override suspend fun connect(
                config: MqttConfig,
                credentials: MqttCredentials,
                lwtTopic: String,
                lwtPayload: ByteArray,
                onConnectionLost: (String) -> Unit
            ) {
                attemptCount++
                when (attemptCount) {
                    1 -> withTimeout(10L) { delay(5_000L) } // throws TimeoutCancellationException
                    2 -> throw SocketTimeoutException("MQTT connect timed out after 25s")
                }
            }
            override suspend fun publish(topic: String, payload: ByteArray, qos: Int, retained: Boolean) = Unit
            override suspend fun disconnect(quiesceTimeoutMs: Long) = Unit
            override fun close() = Unit
        }

        val logs = mutableListOf<String>()
        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { sampleConfig() },
            credentialsProvider = { MqttCredentials("test_user", "test_pass") },
            outbox = FakeOutboxRepository(),
            transportFactory = {
                if (attemptCount < 2) timeoutTransport else thirdTransport
            },
            backoff = ReconnectBackoff(initialDelayMs = 500L, maxDelayMs = 500L, jitterFactor = 0.0),
            networkMonitor = FakeNetworkMonitor(true),
            ioDispatcher = StandardTestDispatcher(testScheduler),
            logger = { logs.add(it) }
        )

        publisher.start()
        advanceTimeBy(20L)
        runCurrent()
        assertTrue(publisher.status.value.state is MqttConnectionState.Reconnecting)

        // Second attempt fails with SocketTimeoutException
        advanceTimeBy(500L)
        runCurrent()
        assertTrue(publisher.status.value.state is MqttConnectionState.Reconnecting)
        assertTrue(publisher.status.value.lastError.orEmpty().contains("timed out"))

        // Third attempt succeeds
        advanceTimeBy(500L)
        runCurrent()
        assertTrue(thirdTransport.isConnected)
        assertTrue(publisher.status.value.state is MqttConnectionState.Connected)
        assertTrue(logs.any { it.contains("Connecting to broker.emqx.example.com:8883") })
    }

    @Test
    fun `PahoMqttTransport sanitizeError extracts nested root cause and redacts credentials`() {
        val creds = MqttCredentials("alice_secret", "pass_secret_123")
        val sslErr = MqttException(
            MqttException.REASON_CODE_CLIENT_EXCEPTION.toInt(),
            SSLHandshakeException("Chain validation failed for alice_secret using pass_secret_123")
        )
        val sanitizedSsl = PahoMqttTransport.sanitizeError(sslErr, creds)
        assertTrue(sanitizedSsl.contains("SSLHandshakeException"))
        assertFalse(sanitizedSsl.contains("alice_secret"))
        assertFalse(sanitizedSsl.contains("pass_secret_123"))

        val dnsErr = MqttException(
            MqttException.REASON_CODE_SERVER_CONNECT_ERROR.toInt(),
            UnknownHostException("Unable to resolve host")
        )
        val sanitizedDns = PahoMqttTransport.sanitizeError(dnsErr, creds)
        assertTrue(sanitizedDns.contains("UnknownHostException: Unable to resolve host"))
    }

    @Test
    fun `matchScanInterval publishes first reading per scan cycle immediately and throttles duplicates within same scan`() = runTest {
        val transport = FakeTransport()
        val outbox = FakeOutboxRepository()
        var now = 100_000L
        val config = sampleConfig().copy(publishIntervalSeconds = 900, matchScanInterval = true)

        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { config },
            credentialsProvider = { MqttCredentials("test_user", "test_pass") },
            outbox = outbox,
            transportFactory = { transport },
            networkMonitor = FakeNetworkMonitor(true),
            clock = { now },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        publisher.start()
        advanceTimeBy(100)
        runCurrent()
        assertTrue(transport.isConnected)

        // Scan 1: first reading publishes immediately; second reading 5s later in same scan is throttled
        publisher.onScanCycleStarted()
        publisher.onSensorReading(SensorData("AA:BB:CC:DD:EE:FF", temperature = 22.0, humidity = 45.0, battery = 90, timestamp = now))
        now += 5_000L
        publisher.onSensorReading(SensorData("AA:BB:CC:DD:EE:FF", temperature = 22.1, humidity = 45.0, battery = 90, timestamp = now))
        advanceTimeBy(100)
        runCurrent()

        assertEquals(1, transport.published.count { it.topic.endsWith("/state") })

        // Scan 2 starts: even if <900s elapsed (e.g. manual refresh or clock drift), next reading publishes immediately
        now += 850_000L
        publisher.onScanCycleStarted()
        publisher.onSensorReading(SensorData("AA:BB:CC:DD:EE:FF", temperature = 22.5, humidity = 46.0, battery = 89, timestamp = now))
        advanceTimeBy(100)
        runCurrent()

        assertEquals(2, transport.published.count { it.topic.endsWith("/state") })
    }

    @Test
    fun `fixed publishInterval ignores onScanCycleStarted`() = runTest {
        val transport = FakeTransport()
        val outbox = FakeOutboxRepository()
        var now = 100_000L
        val config = sampleConfig().copy(publishIntervalSeconds = 300, matchScanInterval = false)

        val publisher = MqttPublisher(
            scope = backgroundScope,
            configProvider = { config },
            credentialsProvider = { MqttCredentials("test_user", "test_pass") },
            outbox = outbox,
            transportFactory = { transport },
            networkMonitor = FakeNetworkMonitor(true),
            clock = { now },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        publisher.start()
        advanceTimeBy(100)
        runCurrent()

        publisher.onScanCycleStarted()
        publisher.onSensorReading(SensorData("AA:BB:CC:DD:EE:FF", temperature = 22.0, humidity = 45.0, battery = 90, timestamp = now))
        advanceTimeBy(100)
        runCurrent()

        now += 60_000L
        publisher.onScanCycleStarted()
        publisher.onSensorReading(SensorData("AA:BB:CC:DD:EE:FF", temperature = 22.2, humidity = 45.0, battery = 90, timestamp = now))
        advanceTimeBy(100)
        runCurrent()

        assertEquals(1, transport.published.count { it.topic.endsWith("/state") })
    }
}
