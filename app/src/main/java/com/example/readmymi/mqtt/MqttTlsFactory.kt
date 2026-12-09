package com.example.readmymi.mqtt

import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

object MqttTlsFactory {

    fun parseCertificatesFromPem(pem: String): List<X509Certificate> {
        val trimmed = pem.trim()
        if (trimmed.isEmpty()) return emptyList()
        val cf = CertificateFactory.getInstance("X.509")
        val input = ByteArrayInputStream(trimmed.toByteArray(Charsets.UTF_8))
        return cf.generateCertificates(input)
            .filterIsInstance<X509Certificate>()
            .toList()
    }

    fun validateCaPem(pem: String): Result<Int> {
        return runCatching {
            val certs = parseCertificatesFromPem(pem)
            require(certs.isNotEmpty()) { "No valid X.509 certificates found in PEM." }
            certs.size
        }
    }

    fun createSocketFactory(trustMode: MqttTrustMode, customCaPem: String): SSLSocketFactory {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        when (trustMode) {
            MqttTrustMode.SYSTEM -> {
                tmf.init(null as KeyStore?)
            }
            MqttTrustMode.CUSTOM_CA -> {
                val certs = parseCertificatesFromPem(customCaPem)
                require(certs.isNotEmpty()) { "Custom CA mode selected, but no valid X.509 certificate was provided." }
                val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                    load(null, null)
                    certs.forEachIndexed { index, cert ->
                        setCertificateEntry("custom_ca_$index", cert)
                    }
                }
                tmf.init(keyStore)
            }
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, tmf.trustManagers, null)
        return Tls12PlusSocketFactory(sslContext.socketFactory)
    }

    internal class Tls12PlusSocketFactory(
        private val delegate: SSLSocketFactory
    ) : SSLSocketFactory() {

        companion object {
            private val PREFERRED_PROTOCOLS = setOf("TLSv1.3", "TLSv1.2")

            fun filterTlsProtocols(supported: Array<String>): Array<String> {
                val filtered = supported.filter { it in PREFERRED_PROTOCOLS }
                return if (filtered.isNotEmpty()) {
                    filtered.toTypedArray()
                } else {
                    supported
                }
            }
        }

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(): Socket = configure(delegate.createSocket())

        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
            configure(delegate.createSocket(s, host, port, autoClose))

        override fun createSocket(host: String, port: Int): Socket =
            configure(delegate.createSocket(host, port))

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            configure(delegate.createSocket(host, port, localHost, localPort))

        override fun createSocket(host: InetAddress, port: Int): Socket =
            configure(delegate.createSocket(host, port))

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            configure(delegate.createSocket(address, port, localAddress, localPort))

        private fun configure(socket: Socket): Socket {
            if (socket is SSLSocket) {
                socket.enabledProtocols = filterTlsProtocols(socket.supportedProtocols)
            }
            return socket
        }
    }
}
