package com.example.readmymi.mqtt

import com.example.readmymi.AppLogger
import com.example.readmymi.SensorData
import com.example.readmymi.data.MqttOutboxEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class MqttPublisher(
    private val scope: CoroutineScope,
    private val configProvider: () -> MqttConfig,
    private val credentialsProvider: () -> MqttCredentials,
    private val outbox: MqttOutboxRepository,
    private val transportFactory: () -> MqttTransport,
    private val throttler: MqttPublishThrottler = MqttPublishThrottler(),
    private val backoff: ReconnectBackoff = ReconnectBackoff(),
    private val networkMonitor: MqttNetworkMonitor? = null,
    private val onAcquireWakeLock: () -> Unit = {},
    private val onReleaseWakeLock: () -> Unit = {},
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxHistoryPayloadBytes: Int = MqttPayloadSerializer.MAX_HISTORY_PAYLOAD_BYTES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val logger: (String) -> Unit = { AppLogger.log("MQTT", it) }
) {
    companion object {
        private const val MAX_OUTBOX_ROWS = 50_000
        private const val OUTBOX_BATCH_SIZE = 500
    }

    private val _status = MutableStateFlow(MqttStatusSnapshot(state = MqttConnectionState.Disabled))
    val status: StateFlow<MqttStatusSnapshot> = _status.asStateFlow()

    private val lifecycleLock = Any()
    private val publishMutex = Mutex()
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var supervisorJob: Job? = null

    @Volatile
    private var activeTransport: MqttTransport? = null

    @Volatile
    private var activeConfig: MqttConfig? = null

    fun start() {
        reloadConfig()
    }

    fun reloadConfig() {
        val config = configProvider()
        refreshPendingCountAsync()

        if (!config.enabled || !config.consentGranted) {
            stopSupervisorAndDisconnect(MqttConnectionState.Disabled, lastError = null)
            return
        }

        if (!config.isValidForConnect()) {
            stopSupervisorAndDisconnect(
                MqttConnectionState.Error("Invalid MQTT broker configuration"),
                lastError = "Invalid MQTT broker configuration"
            )
            return
        }

        synchronized(lifecycleLock) {
            supervisorJob?.cancel()
            activeConfig = config
            networkMonitor?.start(
                onAvailable = { wakeSignal.trySend(Unit) },
                onLost = { wakeSignal.trySend(Unit) }
            )
            supervisorJob = scope.launch(ioDispatcher) {
                runSupervisorLoop(config)
            }
        }
    }

    fun stopSync() {
        val jobToCancel: Job?
        synchronized(lifecycleLock) {
            jobToCancel = supervisorJob
            supervisorJob = null
            networkMonitor?.stop()
        }
        jobToCancel?.cancel()

        val transportToClose = activeTransport
        val configAtStop = activeConfig ?: configProvider()
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(2_500L) {
                publishMutex.withLock {
                    val t = activeTransport ?: transportToClose
                    if (t != null) {
                        if (t.isConnected) {
                            try {
                                val statusTopic = MqttPayloadSerializer.statusTopic(configAtStop.topicPrefix)
                                val offlinePayload = MqttPayloadSerializer
                                    .serializeStatusOffline(clock(), isLwt = false)
                                    .toByteArray(Charsets.UTF_8)
                                t.publish(statusTopic, offlinePayload, qos = 1, retained = true)
                            } catch (e: Throwable) {
                                logger("Failed to publish offline status: ${sanitizeMessage(e.message, credentialsProvider())}")
                            }
                            t.disconnect(1_500L)
                        }
                        t.close()
                        if (activeTransport === t) {
                            activeTransport = null
                        }
                    }
                }
            } ?: run {
                transportToClose?.close()
                activeTransport = null
            }
        }
        _status.update { it.copy(state = MqttConnectionState.Disabled, lastError = null) }
    }

    fun onScanCycleStarted() {
        val config = configProvider()
        if (config.enabled && config.consentGranted && config.matchScanInterval) {
            throttler.resetPublishWindow()
        }
    }

    fun onSensorReading(data: SensorData) {
        val config = configProvider()
        if (!config.enabled || !config.consentGranted) return
        if (data.isCachedReading) return
        if (!throttler.shouldAcceptForPublish(data, config.publishIntervalSeconds, nowMs = clock())) {
            return
        }

        scope.launch(ioDispatcher) {
            processAcceptedReading(data, config)
        }
    }

    fun onHistorySynced(readings: List<SensorData>) {
        val config = configProvider()
        if (!config.enabled || !config.consentGranted) return
        val nonCached = readings.filter { !it.isCachedReading }
        if (nonCached.isEmpty()) return

        scope.launch(ioDispatcher) {
            val entities = nonCached.map {
                MqttOutboxEntity(
                    macAddress = MqttPayloadSerializer.normalizeMac(it.macAddress),
                    temperature = it.temperature,
                    humidity = it.humidity,
                    battery = it.battery.coerceIn(0, 100),
                    timestamp = it.timestamp,
                    isCachedReading = false
                )
            }
            outbox.insertAll(entities)
            outbox.trimToMaxRows(MAX_OUTBOX_ROWS)
            updatePendingCount()
            if (activeTransport?.isConnected == true) {
                publishMutex.withLock {
                    drainOutboxLocked(activeConfig ?: config)
                }
            }
        }
    }

    suspend fun testPublish(
        config: MqttConfig,
        credentials: MqttCredentials,
        latestReading: SensorData?
    ): MqttTestResult {
        if (!config.consentGranted) {
            return MqttTestResult(false, "Explicit MQTT consent is required before connecting.")
        }
        if (!config.isValidForConnect()) {
            return MqttTestResult(false, "Please enter a valid broker host, port, and CA settings.")
        }

        val currentTransport = activeTransport
        val currentConfig = activeConfig
        if (currentTransport != null && currentTransport.isConnected && currentConfig == config) {
            return publishMutex.withLock {
                try {
                    onAcquireWakeLock()
                    val now = clock()
                    val statusTopic = MqttPayloadSerializer.statusTopic(config.topicPrefix)
                    currentTransport.publish(
                        topic = statusTopic,
                        payload = MqttPayloadSerializer.serializeStatusOnline(now).toByteArray(Charsets.UTF_8),
                        qos = 1,
                        retained = true
                    )
                    if (latestReading != null && !latestReading.isCachedReading &&
                        throttler.isNewerForState(latestReading.macAddress, latestReading.timestamp)
                    ) {
                        val stateTopic = MqttPayloadSerializer.stateTopic(config.topicPrefix, latestReading.macAddress)
                        currentTransport.publish(
                            topic = stateTopic,
                            payload = MqttPayloadSerializer.serializeState(latestReading).toByteArray(Charsets.UTF_8),
                            qos = 1,
                            retained = true
                        )
                        throttler.markStatePublished(latestReading.macAddress, latestReading.timestamp)
                    }
                    _status.update { it.copy(lastPublishTimestampMs = now, lastError = null) }
                    MqttTestResult(true, "Test publish succeeded on active connection.")
                } catch (e: Throwable) {
                    val safeMsg = sanitizeMessage(e.message ?: e.javaClass.simpleName, credentials)
                    MqttTestResult(false, "Test publish failed: $safeMsg")
                } finally {
                    onReleaseWakeLock()
                }
            }
        }

        val tempTransport = transportFactory()
        val testConfig = config.copy(clientId = "${config.clientId}-test")
        logger("Testing TLS publish to ${testConfig.host}:${testConfig.port}...")
        return try {
            onAcquireWakeLock()
            val now = clock()
            val lwtTopic = MqttPayloadSerializer.statusTopic(testConfig.topicPrefix)
            val lwtPayload = MqttPayloadSerializer.serializeStatusOffline(now, isLwt = true).toByteArray(Charsets.UTF_8)
            tempTransport.connect(
                config = testConfig,
                credentials = credentials,
                lwtTopic = lwtTopic,
                lwtPayload = lwtPayload,
                onConnectionLost = {}
            )
            tempTransport.publish(
                topic = lwtTopic,
                payload = MqttPayloadSerializer.serializeStatusOnline(now).toByteArray(Charsets.UTF_8),
                qos = 1,
                retained = true
            )
            if (latestReading != null && !latestReading.isCachedReading) {
                val stateTopic = MqttPayloadSerializer.stateTopic(testConfig.topicPrefix, latestReading.macAddress)
                tempTransport.publish(
                    topic = stateTopic,
                    payload = MqttPayloadSerializer.serializeState(latestReading).toByteArray(Charsets.UTF_8),
                    qos = 1,
                    retained = true
                )
            }
            tempTransport.publish(
                topic = lwtTopic,
                payload = MqttPayloadSerializer.serializeStatusOffline(clock(), isLwt = false).toByteArray(Charsets.UTF_8),
                qos = 1,
                retained = true
            )
            tempTransport.disconnect(1_000L)
            MqttTestResult(true, "Connected over TLS and published test message.")
        } catch (e: Throwable) {
            val safeMsg = sanitizeMessage(e.message ?: e.javaClass.simpleName, credentials)
            logger("Test publish failed: $safeMsg")
            MqttTestResult(false, "Test publish failed: $safeMsg")
        } finally {
            tempTransport.close()
            onReleaseWakeLock()
        }
    }

    private suspend fun processAcceptedReading(data: SensorData, config: MqttConfig) {
        val currentTransport = activeTransport
        if (currentTransport == null || !currentTransport.isConnected) {
            enqueueReading(data)
            return
        }

        publishMutex.withLock {
            val transport = activeTransport
            val effectiveConfig = activeConfig ?: config
            if (transport != null && transport.isConnected &&
                outbox.count() == 0 &&
                throttler.isNewerForState(data.macAddress, data.timestamp)
            ) {
                var acquired = false
                try {
                    onAcquireWakeLock()
                    acquired = true
                    val topic = MqttPayloadSerializer.stateTopic(effectiveConfig.topicPrefix, data.macAddress)
                    val payload = MqttPayloadSerializer.serializeState(data).toByteArray(Charsets.UTF_8)
                    transport.publish(topic, payload, qos = 1, retained = true)
                    throttler.markStatePublished(data.macAddress, data.timestamp)
                    _status.update {
                        it.copy(
                            lastPublishTimestampMs = clock(),
                            lastError = null
                        )
                    }
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val safeMsg = sanitizeMessage(e.message ?: e.javaClass.simpleName, credentialsProvider())
                    logger("Live publish failed, queuing in outbox: $safeMsg")
                    _status.update { it.copy(lastError = safeMsg) }
                } finally {
                    if (acquired) onReleaseWakeLock()
                }
            }

            enqueueReadingLocked(data)
            if (transport != null && transport.isConnected) {
                drainOutboxLocked(effectiveConfig)
            }
        }
    }

    private suspend fun enqueueReading(data: SensorData) {
        publishMutex.withLock {
            enqueueReadingLocked(data)
        }
    }

    private suspend fun enqueueReadingLocked(data: SensorData) {
        outbox.insert(
            MqttOutboxEntity(
                macAddress = MqttPayloadSerializer.normalizeMac(data.macAddress),
                temperature = data.temperature,
                humidity = data.humidity,
                battery = data.battery.coerceIn(0, 100),
                timestamp = data.timestamp,
                isCachedReading = data.isCachedReading
            )
        )
        outbox.trimToMaxRows(MAX_OUTBOX_ROWS)
        updatePendingCount()
    }

    private suspend fun runSupervisorLoop(config: MqttConfig) {
        disconnectAndCloseActiveTransport()
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            val latestConfig = configProvider()
            if (!latestConfig.enabled || !latestConfig.consentGranted || !latestConfig.isValidForConnect()) {
                break
            }

            if (networkMonitor?.isNetworkAvailable() == false) {
                _status.update { it.copy(state = MqttConnectionState.WaitingForNetwork) }
                logger("Waiting for network before connecting MQTT.")
                waitForWakeSignal()
                continue
            }

            _status.update { it.copy(state = MqttConnectionState.Connecting) }
            logger("Connecting to ${config.host}:${config.port} (TLS, trust=${config.trustMode.prefValue})...")
            val transport = transportFactory()
            val credentials = credentialsProvider()
            val connectionLostChannel = Channel<String>(Channel.CONFLATED)

            var connectedOk = false
            var wakeHeld = false
            try {
                onAcquireWakeLock()
                wakeHeld = true

                val connectTs = clock()
                val statusTopic = MqttPayloadSerializer.statusTopic(config.topicPrefix)
                val lwtPayload = MqttPayloadSerializer
                    .serializeStatusOffline(connectTs, isLwt = true)
                    .toByteArray(Charsets.UTF_8)

                transport.connect(
                    config = config,
                    credentials = credentials,
                    lwtTopic = statusTopic,
                    lwtPayload = lwtPayload,
                    onConnectionLost = { reason ->
                        connectionLostChannel.trySend(reason)
                    }
                )

                publishMutex.withLock {
                    activeTransport = transport
                    activeConfig = config
                }

                // Publish retained online status
                publishMutex.withLock {
                    val onlineTs = clock()
                    transport.publish(
                        topic = statusTopic,
                        payload = MqttPayloadSerializer.serializeStatusOnline(onlineTs).toByteArray(Charsets.UTF_8),
                        qos = 1,
                        retained = true
                    )
                }

                connectedOk = true
                attempt = 0
                val connectedSince = clock()
                _status.update {
                    it.copy(
                        state = MqttConnectionState.Connected(connectedSince),
                        lastError = null
                    )
                }
                logger("Connected to ${config.host}:${config.port} over TLS.")

                // Backfill queued outbox readings in chronological order
                publishMutex.withLock {
                    drainOutboxLocked(config)
                }
            } catch (e: TimeoutCancellationException) {
                transport.close()
                val safeErr = sanitizeMessage(e.message ?: "MQTT connection timed out", credentials)
                logger("MQTT connection timed out: $safeErr")
                _status.update { it.copy(lastError = safeErr) }
            } catch (e: CancellationException) {
                transport.close()
                throw e
            } catch (e: Throwable) {
                transport.close()
                val safeErr = sanitizeMessage(e.message ?: e.javaClass.simpleName, credentials)
                logger("MQTT connection failed: $safeErr")
                _status.update { it.copy(lastError = safeErr) }
            } finally {
                if (wakeHeld) {
                    onReleaseWakeLock()
                }
            }

            if (connectedOk) {
                val lostReason = waitWhileConnected(transport, connectionLostChannel)
                publishMutex.withLock {
                    if (activeTransport === transport) {
                        activeTransport = null
                    }
                }
                transport.close()
                if (!currentCoroutineContext().isActive) break
                val safeReason = sanitizeMessage(lostReason, credentials)
                logger("MQTT connection lost: $safeReason")
                _status.update { it.copy(lastError = safeReason) }
            }

            if (!currentCoroutineContext().isActive) break
            attempt++
            val retryDelayMs = backoff.nextDelayMs(attempt)
            val currentErr = _status.value.lastError
            _status.update {
                it.copy(
                    state = MqttConnectionState.Reconnecting(
                        attempt = attempt,
                        nextRetryDelayMs = retryDelayMs,
                        lastError = currentErr
                    )
                )
            }
            logger("Reconnecting MQTT in ${retryDelayMs}ms (attempt $attempt).")
            waitForDelayOrNetworkSignal(retryDelayMs)
        }
    }

    private suspend fun waitWhileConnected(
        transport: MqttTransport,
        connectionLostChannel: Channel<String>
    ): String {
        while (currentCoroutineContext().isActive) {
            val received = connectionLostChannel.tryReceive().getOrNull()
            if (received != null) return received
            if (!transport.isConnected) return "Transport disconnected"
            val result = withTimeoutOrNull(5_000L) {
                connectionLostChannel.receive()
            }
            if (result != null) return result
        }
        return "Service stopped"
    }

    private suspend fun waitForWakeSignal() {
        while (wakeSignal.tryReceive().isSuccess) {
            // drain stale signals
        }
        wakeSignal.receive()
    }

    private suspend fun waitForDelayOrNetworkSignal(delayMs: Long) {
        while (wakeSignal.tryReceive().isSuccess) {
            // drain stale signals
        }
        withTimeoutOrNull(delayMs) {
            wakeSignal.receive()
        }
    }

    private suspend fun drainOutboxLocked(config: MqttConfig) {
        val transport = activeTransport ?: return
        if (!transport.isConnected) return

        val newestPerMac = mutableMapOf<String, MqttOutboxEntity>()
        var acquired = false
        try {
            onAcquireWakeLock()
            acquired = true

            while (transport.isConnected) {
                val batch = outbox.getOldestBatch(OUTBOX_BATCH_SIZE)
                if (batch.isEmpty()) break

                var failedInBatch = false
                val groupedByMac = batch.groupBy { MqttPayloadSerializer.normalizeMac(it.macAddress) }
                for ((mac, entries) in groupedByMac) {
                    val chunks = MqttPayloadSerializer.chunkHistoryEntries(entries, maxHistoryPayloadBytes)
                    val historyTopic = MqttPayloadSerializer.historyTopic(config.topicPrefix, mac)
                    for (chunk in chunks) {
                        if (!transport.isConnected) {
                            failedInBatch = true
                            break
                        }
                        try {
                            transport.publish(
                                topic = historyTopic,
                                payload = chunk.payload.toByteArray(Charsets.UTF_8),
                                qos = 1,
                                retained = false
                            )
                            outbox.deleteByIds(chunk.ids)
                            updatePendingCount()
                            _status.update { it.copy(lastPublishTimestampMs = clock(), lastError = null) }
                            val existingNewest = newestPerMac[mac]
                            if (existingNewest == null || chunk.newestEntry.timestamp > existingNewest.timestamp) {
                                newestPerMac[mac] = chunk.newestEntry
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            val safeMsg = sanitizeMessage(e.message ?: e.javaClass.simpleName, credentialsProvider())
                            logger("History backfill publish failed: $safeMsg")
                            _status.update { it.copy(lastError = safeMsg) }
                            failedInBatch = true
                            break
                        }
                    }
                    if (failedInBatch) break
                }

                if (failedInBatch) break
            }

            if (transport.isConnected && outbox.count() == 0) {
                for ((mac, newest) in newestPerMac) {
                    if (!newest.isCachedReading && throttler.isNewerForState(mac, newest.timestamp)) {
                        val stateData = SensorData(
                            macAddress = mac,
                            temperature = newest.temperature,
                            humidity = newest.humidity,
                            battery = newest.battery,
                            timestamp = newest.timestamp,
                            isCachedReading = false
                        )
                        try {
                            val stateTopic = MqttPayloadSerializer.stateTopic(config.topicPrefix, mac)
                            transport.publish(
                                topic = stateTopic,
                                payload = MqttPayloadSerializer.serializeState(stateData).toByteArray(Charsets.UTF_8),
                                qos = 1,
                                retained = true
                            )
                            throttler.markStatePublished(mac, newest.timestamp)
                            _status.update { it.copy(lastPublishTimestampMs = clock(), lastError = null) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            val safeMsg = sanitizeMessage(e.message ?: e.javaClass.simpleName, credentialsProvider())
                            logger("Post-backfill retained state publish failed: $safeMsg")
                        }
                    }
                }
            }
        } finally {
            if (acquired) {
                onReleaseWakeLock()
            }
        }
    }

    private suspend fun disconnectAndCloseActiveTransport() {
        publishMutex.withLock {
            val existing = activeTransport ?: return
            activeTransport = null
            if (existing.isConnected) {
                existing.disconnect(1_000L)
            }
            existing.close()
        }
    }

    private fun stopSupervisorAndDisconnect(targetState: MqttConnectionState, lastError: String?) {
        val jobToCancel: Job?
        synchronized(lifecycleLock) {
            jobToCancel = supervisorJob
            supervisorJob = null
            activeConfig = null
            networkMonitor?.stop()
        }
        jobToCancel?.cancel()

        val t = activeTransport
        if (t != null) {
            scope.launch(ioDispatcher) {
                publishMutex.withLock {
                    val active = activeTransport ?: t
                    val cfg = configProvider()
                    if (active.isConnected) {
                        try {
                            val statusTopic = MqttPayloadSerializer.statusTopic(cfg.topicPrefix)
                            active.publish(
                                topic = statusTopic,
                                payload = MqttPayloadSerializer.serializeStatusOffline(clock(), isLwt = false).toByteArray(Charsets.UTF_8),
                                qos = 1,
                                retained = true
                            )
                        } catch (_: Throwable) {
                        }
                        active.disconnect(1_500L)
                    }
                    active.close()
                    if (activeTransport === active) {
                        activeTransport = null
                    }
                }
            }
        }
        _status.update { it.copy(state = targetState, lastError = lastError) }
    }

    private fun refreshPendingCountAsync() {
        scope.launch(ioDispatcher) {
            updatePendingCount()
        }
    }

    private suspend fun updatePendingCount() {
        val count = try {
            outbox.count()
        } catch (_: Throwable) {
            0
        }
        _status.update { it.copy(pendingOutboxCount = count) }
    }

    private fun sanitizeMessage(raw: String?, credentials: MqttCredentials): String {
        var msg = raw?.trim().orEmpty()
        if (msg.isEmpty()) return "Unknown MQTT error"
        if (credentials.username.isNotEmpty()) {
            msg = msg.replace(credentials.username, "[redacted]")
        }
        if (credentials.password.isNotEmpty()) {
            msg = msg.replace(credentials.password, "[redacted]")
        }
        return msg
    }
}
