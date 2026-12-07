package com.linroid.ketch.adm.http

import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal const val ADM_SOCKET_RCVBUF_BYTES: Int = 512 * 1024

/**
 * Wraps a base [SSLSocketFactory] so each download segment opens an independent HTTP/1.1 TCP
 * connection while preserving Android's connection pool & TLS session reuse (via [shared] caching
 * and delegate-based [equals]/[hashCode]) and leaving Linux TCP RWIN auto-tuning enabled on WAN.
 */
internal class Http11TunedSslSocketFactory(
  private val delegate: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
) : SSLSocketFactory() {

  override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
  override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

  override fun createSocket(): Socket = tune(delegate.createSocket())

  override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
    tune(delegate.createSocket(s, host, port, autoClose))

  override fun createSocket(host: String, port: Int): Socket =
    tune(delegate.createSocket(host, port))

  override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
    tune(delegate.createSocket(host, port, localHost, localPort))

  override fun createSocket(host: InetAddress, port: Int): Socket =
    tune(delegate.createSocket(host, port))

  override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
    tune(delegate.createSocket(address, port, localAddress, localPort))

  override fun equals(other: Any?): Boolean =
    this === other || (other is Http11TunedSslSocketFactory && delegate == other.delegate)

  override fun hashCode(): Int = delegate.hashCode()

  private fun tune(socket: Socket): Socket = socket.apply {
    runCatching { tcpNoDelay = true }
    runCatching { keepAlive = true }
    if (this is SSLSocket) {
      runCatching {
        val params = sslParameters
        params.applicationProtocols = arrayOf("http/1.1")
        sslParameters = params
      }
    }
  }

  companion object {
    private val cache = ConcurrentHashMap<SSLSocketFactory, Http11TunedSslSocketFactory>()

    fun shared(delegate: SSLSocketFactory): Http11TunedSslSocketFactory =
      (delegate as? Http11TunedSslSocketFactory)
        ?: cache.computeIfAbsent(delegate) { Http11TunedSslSocketFactory(it) }
  }
}

internal class TunedPlainSocketFactory(
  private val delegate: SocketFactory = SocketFactory.getDefault(),
) : SocketFactory() {
  override fun createSocket(): Socket = tune(delegate.createSocket())
  override fun createSocket(host: String, port: Int): Socket = tune(delegate.createSocket(host, port))
  override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
    tune(delegate.createSocket(host, port, localHost, localPort))
  override fun createSocket(host: InetAddress, port: Int): Socket = tune(delegate.createSocket(host, port))
  override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
    tune(delegate.createSocket(address, port, localAddress, localPort))

  private fun tune(socket: Socket): Socket = socket.apply {
    runCatching { tcpNoDelay = true }
    runCatching { keepAlive = true }
  }
}
