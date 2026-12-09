package com.example.readmymi.mqtt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttTlsFactoryTest {

    companion object {
        private const val TEST_CA_PEM = """-----BEGIN CERTIFICATE-----
MIIC6jCCAdKgAwIBAgIIREuGqjPggX0wDQYJKoZIhvcNAQELBQAwGzEZMBcGA1UE
AxMQUmVhZE15TWkgVGVzdCBDQTAeFw0yNjEyMDkxODU0MDlaFw0zNjEyMDYxODU0
MDlaMBsxGTAXBgNVBAMTEFJlYWRNeU1pIFRlc3QgQ0EwggEiMA0GCSqGSIb3DQEB
AQUAA4IBDwAwggEKAoIBAQCpz+M0CZb4mb4y2F3bwKrOoAaSkIuzvZbG6P40W3LZ
MAht7AZXYq57cKWcg1wP0O8P6kAxHibQoIYqYu2vO1n3jJRMVCHY4Tants/5yK9R
UmLvNZUn+sTYFXmlOsYZp1h/0ync4eKoMC96gElSSM+hSU3qSt0L0FalPCEOnDB9
eXWupc3Mh61UuKqINDUaPQwDas8qeRGUusSH3N7qcfuGT07pjypowt1Ge2uvIcRT
mBIwC+SJ1/xk4c23Q91D/3UEi1tqbjdoDObwUdOBw9bRQhi844WZuzm7Cq7hqS2F
0cqG4xQzjTXpbnPsW47We1R0+Y/W/pPvAkSAFYTCa/lxAgMBAAGjMjAwMB0GA1Ud
DgQWBBSz7AKzWD8OEtynOXZNCJHN7orvvjAPBgNVHRMBAf8EBTADAQH/MA0GCSqG
SIb3DQEBCwUAA4IBAQCLIpgNNo60Q0W5RFkqyzGvdGSn3ZTRiM1DO4Sry5/V11i+
bRz4l8BvXHgLd/KdjUzLBWkW5FZDplm3Rlbm+hWzduHTQsropP7Zb+q4ueutCS4q
K82arwHOpTv5/0oJ32IgSQbGDwN2xRz9y9+kX3gwuzGi+JKJmV8u+C1yYSgE+Az0
JzeytLlKY3r4K10Dris55ye94U9Hmlul3AB2ZHJd52d+G4eAamuYFixDbJu5OTY+
Tm4KF7OrbyFFTIRUfuUuLKeOf4NcQWIR0wYLJ6hogAWOPQEhTbWrimFzHfAld7+T
kc+lvWqTFdKVzQZoKNhb0DchgHc7Cn15WfQ1OTqN
-----END CERTIFICATE-----"""
    }

    @Test
    fun `filterTlsProtocols keeps only TLSv1_2 and TLSv1_3`() {
        val supported = arrayOf("SSLv3", "TLSv1", "TLSv1.1", "TLSv1.2", "TLSv1.3")
        val filtered = MqttTlsFactory.Tls12PlusSocketFactory.filterTlsProtocols(supported)
        assertArrayEquals(arrayOf("TLSv1.2", "TLSv1.3"), filtered)
    }

    @Test
    fun `validateCaPem rejects empty and malformed input and accepts valid X509 PEM`() {
        assertTrue(MqttTlsFactory.validateCaPem("").isFailure)
        assertTrue(MqttTlsFactory.validateCaPem("not-a-certificate").isFailure)

        val validResult = MqttTlsFactory.validateCaPem(TEST_CA_PEM)
        assertTrue(validResult.isSuccess)
        assertEquals(1, validResult.getOrNull())
    }

    @Test
    fun `createSocketFactory succeeds for both system and custom CA modes`() {
        assertNotNull(MqttTlsFactory.createSocketFactory(MqttTrustMode.SYSTEM, ""))
        assertNotNull(MqttTlsFactory.createSocketFactory(MqttTrustMode.CUSTOM_CA, TEST_CA_PEM))
    }
}
