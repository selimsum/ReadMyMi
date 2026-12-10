package com.example.readmymi

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class PrefsManagerTest {

    private lateinit var context: Context
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private lateinit var prefsManager: PrefsManager

    @Before
    fun setup() {
        context = mock()
        sharedPreferences = mock()
        editor = mock()

        whenever(context.getSharedPreferences("ReadMyMiPrefs", Context.MODE_PRIVATE))
            .thenReturn(sharedPreferences)
        whenever(sharedPreferences.edit()).thenReturn(editor)

        // Mock chainable editor methods
        whenever(editor.putString(any(), any())).thenReturn(editor)
        whenever(editor.putInt(any(), any())).thenReturn(editor)
        whenever(editor.putBoolean(any(), any())).thenReturn(editor)
        whenever(editor.putFloat(any(), any())).thenReturn(editor)
        whenever(editor.putLong(any(), any())).thenReturn(editor)

        prefsManager = PrefsManager(context)
    }

    @Test
    fun `getDeviceName returns stored name if exists`() {
        val mac = "00:11:22:33:44:55"
        val expectedName = "Living Room Temp"
        whenever(sharedPreferences.getString(eq("name_$mac"), any())).thenReturn(expectedName)

        val actualName = prefsManager.getDeviceName(mac)
        assertEquals(expectedName, actualName)
    }

    @Test
    fun `getDeviceName returns mac if stored name does not exist`() {
        val mac = "00:11:22:33:44:55"
        whenever(sharedPreferences.getString(eq("name_$mac"), any())).thenReturn(null)

        val actualName = prefsManager.getDeviceName(mac)
        assertEquals(mac, actualName)
    }

    @Test
    fun `setDeviceName stores name correctly`() {
        val mac = "00:11:22:33:44:55"
        val name = "Living Room Temp"

        prefsManager.setDeviceName(mac, name)

        verify(editor).putString("name_$mac", name)
        verify(editor).apply()
    }

    @Test
    fun `lastMac returns stored mac`() {
        val expectedMac = "AA:BB:CC:DD:EE:FF"
        whenever(sharedPreferences.getString(eq("last_mac"), any())).thenReturn(expectedMac)

        val actualMac = prefsManager.lastMac
        assertEquals(expectedMac, actualMac)
    }

    @Test
    fun `lastMac returns empty string if not stored`() {
        whenever(sharedPreferences.getString(eq("last_mac"), any())).thenReturn(null)

        val actualMac = prefsManager.lastMac
        assertEquals("", actualMac)
    }

    @Test
    fun `lastMac set stores mac correctly`() {
        val mac = "AA:BB:CC:DD:EE:FF"
        prefsManager.lastMac = mac

        verify(editor).putString("last_mac", mac)
        verify(editor).apply()
    }

    @Test
    fun `alertsEnabled returns stored boolean`() {
        whenever(sharedPreferences.getBoolean(eq("alerts_enabled"), any())).thenReturn(true)

        val actualEnabled = prefsManager.alertsEnabled
        assertEquals(true, actualEnabled)
    }

    @Test
    fun `alertsEnabled set stores boolean correctly`() {
        prefsManager.alertsEnabled = true

        verify(editor).putBoolean("alerts_enabled", true)
        verify(editor).apply()
    }

    @Test
    fun `getWasOffline returns stored boolean`() {
        val mac = "AA:BB:CC:DD:EE:FF"
        whenever(sharedPreferences.getBoolean(eq("was_offline_$mac"), any())).thenReturn(true)

        val actualWasOffline = prefsManager.getWasOffline(mac)
        assertEquals(true, actualWasOffline)
    }

    @Test
    fun `setWasOffline stores boolean correctly`() {
        val mac = "AA:BB:CC:DD:EE:FF"
        prefsManager.setWasOffline(mac, true)

        verify(editor).putBoolean("was_offline_$mac", true)
        verify(editor).apply()
    }

    @Test
    fun `isAlertActive returns stored boolean`() {
        val mac = "AA:BB:CC:DD:EE:FF"
        whenever(sharedPreferences.getBoolean(eq("alert_active_$mac:temp_high"), any())).thenReturn(true)

        assertEquals(true, prefsManager.isAlertActive(mac, "temp_high"))
    }

    @Test
    fun `isAlertActive defaults to false`() {
        val mac = "AA:BB:CC:DD:EE:FF"
        whenever(sharedPreferences.getBoolean(eq("alert_active_$mac:temp_high"), any())).thenReturn(false)

        assertEquals(false, prefsManager.isAlertActive(mac, "temp_high"))
    }

    @Test
    fun `setAlertActive stores boolean correctly`() {
        val mac = "AA:BB:CC:DD:EE:FF"
        whenever(editor.commit()).thenReturn(true)
        prefsManager.setAlertActive(mac, "temp_high", true)

        verify(editor).putBoolean("alert_active_$mac:temp_high", true)
        verify(editor).commit()
    }

    @Test
    fun `hasCompletedOnboarding defaults to true if lastMac is present`() {
        whenever(sharedPreferences.getString(eq("last_mac"), any())).thenReturn("AA:BB:CC:DD:EE:FF")
        whenever(sharedPreferences.getBoolean(eq("has_completed_onboarding"), eq(true))).thenReturn(true)

        assertEquals(true, prefsManager.hasCompletedOnboarding)
    }

    @Test
    fun `hasCompletedOnboarding defaults to false if lastMac is empty`() {
        whenever(sharedPreferences.getString(eq("last_mac"), any())).thenReturn("")
        whenever(sharedPreferences.getBoolean(eq("has_completed_onboarding"), eq(false))).thenReturn(false)

        assertEquals(false, prefsManager.hasCompletedOnboarding)
    }

    @Test
    fun `hasCompletedOnboarding set stores boolean correctly`() {
        prefsManager.hasCompletedOnboarding = true

        verify(editor).putBoolean("has_completed_onboarding", true)
        verify(editor).apply()
    }

    @Test
    fun `mqtt settings defaults match expected safe values`() {
        whenever(sharedPreferences.getBoolean(eq("mqtt_enabled"), eq(false))).thenReturn(false)
        whenever(sharedPreferences.getBoolean(eq("mqtt_consent_granted"), eq(false))).thenReturn(false)
        whenever(sharedPreferences.getInt(eq("mqtt_port"), eq(8883))).thenReturn(8883)
        whenever(sharedPreferences.getString(eq("mqtt_topic_prefix"), eq("readmymi"))).thenReturn("readmymi")
        whenever(sharedPreferences.getInt(eq("mqtt_publish_interval_seconds"), eq(60))).thenReturn(60)
        whenever(sharedPreferences.getString(eq("mqtt_trust_mode"), eq("system"))).thenReturn("system")

        assertEquals(false, prefsManager.mqttEnabled)
        assertEquals(false, prefsManager.mqttConsentGranted)
        assertEquals(8883, prefsManager.mqttPort)
        assertEquals("readmymi", prefsManager.mqttTopicPrefix)
        assertEquals(60, prefsManager.mqttPublishIntervalSeconds)
        assertEquals("system", prefsManager.mqttTrustMode)
    }

    @Test
    fun `mqtt settings setters persist trimmed non-sensitive values`() {
        prefsManager.mqttEnabled = true
        prefsManager.mqttConsentGranted = true
        prefsManager.mqttHost = " broker.emqx.io "
        prefsManager.mqttPort = 8883
        prefsManager.mqttTopicPrefix = " custom "
        prefsManager.mqttPublishIntervalSeconds = 120
        prefsManager.mqttTrustMode = "custom_ca"

        verify(editor).putBoolean("mqtt_enabled", true)
        verify(editor).putBoolean("mqtt_consent_granted", true)
        verify(editor).putString("mqtt_host", "broker.emqx.io")
        verify(editor).putInt("mqtt_port", 8883)
        verify(editor).putString("mqtt_topic_prefix", "custom")
        verify(editor).putInt("mqtt_publish_interval_seconds", 120)
        verify(editor).putString("mqtt_trust_mode", "custom_ca")
    }

    @Test
    fun `effectiveMqttPublishIntervalSeconds follows scanInterval when match scan mode is selected`() {
        whenever(sharedPreferences.getInt(eq("mqtt_publish_interval_seconds"), eq(60)))
            .thenReturn(PrefsManager.MQTT_PUBLISH_INTERVAL_MATCH_SCAN)
        whenever(sharedPreferences.getInt(eq("scan_interval"), eq(300))).thenReturn(900)
        assertEquals(900, prefsManager.effectiveMqttPublishIntervalSeconds)

        whenever(sharedPreferences.getInt(eq("scan_interval"), eq(300))).thenReturn(5)
        assertEquals(15, prefsManager.effectiveMqttPublishIntervalSeconds)

        whenever(sharedPreferences.getInt(eq("mqtt_publish_interval_seconds"), eq(60))).thenReturn(120)
        assertEquals(120, prefsManager.effectiveMqttPublishIntervalSeconds)
    }
}
