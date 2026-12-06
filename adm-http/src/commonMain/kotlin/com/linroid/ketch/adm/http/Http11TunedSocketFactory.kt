package com.linroid.ketch.adm.http

import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal const val ADM_SOCKET_RCVBUF_BYTES: Int = 512 * 1024

/**
 * Wraps a base [SSLSocketFactory] so each download segment opens an independent HTTP/1.1 TCP
 * connection with a large receive window instead of multiplexing all segments onto one HTTP/2
 * socket (eliminating TCP head-of-line blocking on mobile 5G/Wi-Fi).
 */
internal class Http11TunedSslSocketFactory(
  private val delegate: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
  private val rcvBufBytes: Int = ADM_SOCKET_RCVBUF_BYTES,
) : SSLSocketFactory() {

  override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
  override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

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

  private fun tune(socket: Socket): Socket = socket.apply {
    runCatching { receiveBufferSize = rcvBufBytes }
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
}

internal class TunedPlainSocketFactory(
  private val delegate: SocketFactory = SocketFactory.getDefault(),
  private val rcvBufBytes: Int = ADM_SOCKET_RCVBUF_BYTES,
) : SocketFactory() {
  override fun createSocket(host: String, port: Int): Socket = tune(delegate.createSocket(host, port))
  override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
    tune(delegate.createSocket(host, port, localHost, localPort))
  override fun createSocket(host: InetAddress, port: Int): Socket = tune(delegate.createSocket(host, port))
  override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
    tune(delegate.createSocket(address, port, localAddress, localPort))

  private fun tune(socket: Socket): Socket = socket.apply {
    runCatching { receiveBufferSize = rcvBufBytes }
    runCatching { tcpNoDelay = true }
    runCatching { keepAlive = true }
  }
}
