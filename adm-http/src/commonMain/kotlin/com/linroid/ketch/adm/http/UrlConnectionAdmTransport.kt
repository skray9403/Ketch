package com.linroid.ketch.adm.http

import com.linroid.ketch.adm.http.probe.AdmProbe
import com.linroid.ketch.adm.http.ratelimit.RetryAfterParser
import com.linroid.ketch.api.KetchError
import com.linroid.ketch.api.Proxy
import com.linroid.ketch.api.ProxyAddress
import com.linroid.ketch.core.engine.ServerInfo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/** Configuration for [UrlConnectionAdmTransport]. */
data class UrlConnectionTransportConfig(
  val connectTimeoutMs: Int = 15_000,
  val readTimeoutMs: Int = 30_000,
  val streamBufferSize: Int = ADM_SOCKET_RCVBUF_BYTES,
  val coalesceWindowMs: Long = 20L,
) {
  init {
    require(connectTimeoutMs > 0) { "connectTimeoutMs must be positive: $connectTimeoutMs" }
    require(readTimeoutMs > 0) { "readTimeoutMs must be positive: $readTimeoutMs" }
    require(streamBufferSize > 0) { "streamBufferSize must be positive: $streamBufferSize" }
    require(coalesceWindowMs >= 0L) { "coalesceWindowMs must be non-negative: $coalesceWindowMs" }
  }
}

/**
 * Concrete Android/JVM [AdmHttpTransport] backed by [HttpURLConnection] with zero Ktor dependency.
 *
 * Always disables automatic redirect following (`instanceFollowRedirects = false`) and preserves
 * multi-valued response headers (such as multiple `Set-Cookie` headers) so [AdmRedirectHandler]
 * owns the entire redirect, cookie, host-rule, and rate-limit lifecycle.
 *
 * @param connectionOpener optional hook to open an [HttpURLConnection] (e.g. bound to a specific
 *   Android `Network` via `network.openConnection(url)`).
 */
class UrlConnectionAdmTransport(
  private val config: UrlConnectionTransportConfig = UrlConnectionTransportConfig(),
  private val proxy: Proxy = Proxy.System,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val connectionOpener: (URL, java.net.Proxy?) -> HttpURLConnection = { url, javaProxy ->
    (if (javaProxy != null) url.openConnection(javaProxy) else url.openConnection()) as HttpURLConnection
  },
) : AdmHttpTransport {

  override val supportsProxies: Boolean = true

  override fun withProxy(proxy: Proxy): AdmHttpTransport =
    if (proxy == this.proxy) {
      this
    } else {
      UrlConnectionAdmTransport(config, proxy, ioDispatcher, connectionOpener)
    }

  override suspend fun execute(request: AdmRequest): AdmResponse = withContext(ioDispatcher) {
    val conn = openConnection(request, range = null)
    try {
      sendBodyIfPresent(conn, request.body)
      val status = conn.responseCode
      val headers = extractHeaders(conn)
      val body = if (request.method.equals("HEAD", ignoreCase = true) || isRedirectStatus(status)) {
        ByteArray(0)
      } else {
        readBoundedBytes(selectStream(conn, status), request.maxBodyBytes)
      }
      val serverInfo = if (request.method.equals("HEAD", ignoreCase = true)) {
        buildServerInfo(headers, request.url)
      } else {
        null
      }
      AdmResponse(
        status = status,
        headers = headers,
        body = body,
        url = request.url,
        serverInfo = serverInfo,
      )
    } catch (e: KetchError) {
      throw e
    } catch (e: IOException) {
      throw KetchError.Network(cause = e)
    } finally {
      conn.disconnect()
    }
  }

  override suspend fun openStream(request: AdmRequest): AdmResponse = withContext(ioDispatcher) {
    val conn = openConnection(request, range = null)
    var keepOpen = false
    try {
      sendBodyIfPresent(conn, request.body)
      val status = conn.responseCode
      val headers = extractHeaders(conn)
      if (isRedirectStatus(status) || request.method.equals("HEAD", ignoreCase = true)) {
        AdmResponse(
          status = status,
          headers = headers,
          url = request.url,
          serverInfo = if (request.method.equals("HEAD", ignoreCase = true)) buildServerInfo(headers, request.url) else null,
        )
      } else {
        val stream = selectStream(conn, status)
        if (stream == null) {
          AdmResponse(status = status, headers = headers, url = request.url)
        } else {
          keepOpen = true
          AdmResponse(
            status = status,
            headers = headers,
            url = request.url,
            streamingBody = InputStreamResponseBody(conn, stream, ioDispatcher),
          )
        }
      }
    } catch (e: KetchError) {
      throw e
    } catch (e: IOException) {
      throw KetchError.Network(cause = e)
    } finally {
      if (!keepOpen) {
        conn.disconnect()
      }
    }
  }

  override suspend fun stream(
    request: AdmRequest,
    range: LongRange?,
    onData: suspend (ByteArray) -> Unit,
  ): AdmResponse = withContext(ioDispatcher) {
    val conn = try {
      openConnection(request, range = range)
    } catch (e: IOException) {
      throw KetchError.Network(cause = e)
    }
    var drainedCleanly = false
    try {
      val (status, headers) = try {
        sendBodyIfPresent(conn, request.body)
        conn.responseCode to extractHeaders(conn)
      } catch (e: IOException) {
        throw KetchError.Network(cause = e)
      }

      val response = AdmResponse(status = status, headers = headers, url = request.url)
      if (isRedirectStatus(status)) {
        return@withContext response
      }

      when (status) {
        in 200..299 -> {
          val input = selectStream(conn, status)
          if (input != null) {
            val buffer = ByteArray(config.streamBufferSize)
            val coalesceWindowNs = config.coalesceWindowMs * 1_000_000L
            var filled = 0
            var firstByteNs = 0L
            input.use { stream ->
              while (true) {
                currentCoroutineContext().ensureActive()
                val read = try {
                  stream.read(buffer, filled, buffer.size - filled)
                } catch (e: IOException) {
                  throw KetchError.Network(cause = e)
                }
                if (read < 0) {
                  if (filled > 0) {
                    onData(buffer.copyOf(filled))
                    filled = 0
                  }
                  drainedCleanly = true
                  break
                }
                if (read > 0) {
                  if (filled == 0 && coalesceWindowNs > 0L) {
                    firstByteNs = System.nanoTime()
                  }
                  filled += read
                  val shouldFlush =
                    filled >= buffer.size ||
                      coalesceWindowNs == 0L ||
                      (System.nanoTime() - firstByteNs) >= coalesceWindowNs
                  if (shouldFlush) {
                    onData(buffer.copyOf(filled))
                    filled = 0
                  }
                }
              }
            }
          } else {
            drainedCleanly = true
          }
          return@withContext response
        }
        416 -> throw AdmProbe.build416Error(response)
        429 -> throw AdmProbe.build429Error(response)
        else -> {
          val directive = RetryAfterParser.parseResponse(response, System.currentTimeMillis())
          throw KetchError.Http(
            code = status,
            statusMessage = conn.responseMessage ?: "HTTP $status",
            retryAfterSeconds = directive?.retryAfterSeconds,
            rateLimitRemaining = RetryAfterParser.parseRateLimitRemaining(response),
          )
        }
      }
    } finally {
      // Only tear down the underlying socket when the stream was aborted/errored.
      // Closing a cleanly drained InputStream returns the TCP/TLS socket to the
      // keep-alive pool so subsequent segment/tail-steal requests skip TLS handshakes.
      if (!drainedCleanly) {
        runCatching { conn.disconnect() }
      }
    }
  }

  private fun openConnection(request: AdmRequest, range: LongRange?): HttpURLConnection {
    val url = URI(request.url).toURL()
    val javaProxy = resolveJavaProxy(url.host)
    val conn = connectionOpener(url, javaProxy)
    if (conn is HttpsURLConnection) {
      conn.sslSocketFactory = Http11TunedSslSocketFactory.shared(conn.sslSocketFactory)
    }
    conn.instanceFollowRedirects = false
    conn.connectTimeout = config.connectTimeoutMs
    conn.readTimeout = config.readTimeoutMs
    conn.useCaches = false
    conn.requestMethod = request.method.uppercase()

    var hasProxyAuth = false
    var hasAcceptEncoding = false
    var hasUserAgent = false
    for ((name, value) in request.headers) {
      if (name.equals("proxy-authorization", ignoreCase = true)) {
        hasProxyAuth = true
      }
      if (name.equals("accept-encoding", ignoreCase = true)) {
        hasAcceptEncoding = true
      }
      if (name.equals("user-agent", ignoreCase = true)) {
        hasUserAgent = true
      }
      if (range != null && name.equals("range", ignoreCase = true)) {
        continue
      }
      conn.addRequestProperty(name, value)
    }

    if (!hasAcceptEncoding) {
      // Prevent Android/JVM HttpURLConnection from injecting Accept-Encoding: gzip,
      // which can force on-the-fly compression or break clean byte-range streaming.
      conn.setRequestProperty("Accept-Encoding", "identity")
    }

    if (!hasUserAgent) {
      // Default to a standard mobile browser User-Agent instead of Dalvik/2.1.0 so CDNs
      // and file hosts do not throttle or 403 default Android Java HTTP clients.
      conn.setRequestProperty(
        "User-Agent",
        "Mozilla/5.0 (Linux; Android 15; Pixel 8a) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
      )
    }

    if (range != null) {
      conn.setRequestProperty("Range", "bytes=${range.first}-${range.last}")
    }

    if (!hasProxyAuth && proxy is Proxy.Manual && !proxy.bypasses(url.host)) {
      val addr = proxy.address
      if (addr.type == ProxyAddress.Type.HTTP && addr.username != null) {
        val creds = "${addr.username}:${addr.password.orEmpty()}"
        conn.setRequestProperty("Proxy-Authorization", "Basic ${encodeBase64(creds.toByteArray(Charsets.UTF_8))}")
      }
    }

    val body = request.body
    if (body?.contentType != null && request.header("content-type") == null) {
      conn.setRequestProperty("Content-Type", body.contentType)
    }
    return conn
  }

  private suspend fun sendBodyIfPresent(conn: HttpURLConnection, body: AdmRequestBody?) {
    if (body == null) return
    val bytes = when (body) {
      is AdmRequestBody.Replayable -> body.bytes
      is AdmRequestBody.OneShot -> body.readBytes()
    }
    conn.doOutput = true
    conn.setFixedLengthStreamingMode(bytes.size)
    conn.outputStream.use { out ->
      out.write(bytes)
      out.flush()
    }
  }

  private fun resolveJavaProxy(host: String): java.net.Proxy? = when (proxy) {
    Proxy.System -> null
    Proxy.Direct -> java.net.Proxy.NO_PROXY
    is Proxy.Manual -> {
      if (proxy.bypasses(host)) {
        java.net.Proxy.NO_PROXY
      } else {
        val addr = proxy.address
        val type = when (addr.type) {
          ProxyAddress.Type.HTTP -> java.net.Proxy.Type.HTTP
          ProxyAddress.Type.SOCKS5 -> java.net.Proxy.Type.SOCKS
        }
        java.net.Proxy(type, InetSocketAddress.createUnresolved(addr.host, addr.port))
      }
    }
  }

  private fun extractHeaders(conn: HttpURLConnection): Map<String, List<String>> {
    val raw = conn.headerFields ?: return emptyMap()
    val result = LinkedHashMap<String, MutableList<String>>()
    for ((key, values) in raw) {
      if (key == null || values.isNullOrEmpty()) continue
      val lower = key.lowercase()
      val bucket = result.getOrPut(lower) { ArrayList(values.size) }
      for (v in values) {
        if (v != null) bucket.add(v)
      }
    }
    return result
  }

  private fun selectStream(conn: HttpURLConnection, status: Int): InputStream? =
    try {
      if (status in 200..399) conn.inputStream else conn.errorStream
    } catch (_: IOException) {
      conn.errorStream
    }

  private fun readBoundedBytes(stream: InputStream?, maxBytes: Int): ByteArray {
    if (stream == null || maxBytes <= 0) return ByteArray(0)
    val out = ByteArrayOutputStream(minOf(maxBytes, 8192))
    val buf = ByteArray(minOf(maxBytes, 8192))
    var remaining = maxBytes
    stream.use { input ->
      while (remaining > 0) {
        val n = input.read(buf, 0, minOf(buf.size, remaining))
        if (n < 0) break
        if (n > 0) {
          out.write(buf, 0, n)
          remaining -= n
        }
      }
    }
    return out.toByteArray()
  }

  private fun buildServerInfo(headers: Map<String, List<String>>, finalUrl: String): ServerInfo {
    val contentLength = headers["content-length"]?.firstOrNull()?.toLongOrNull() ?: -1L
    val acceptRanges = headers["accept-ranges"]?.firstOrNull()?.equals("bytes", ignoreCase = true) == true
    return ServerInfo(
      contentLength = contentLength,
      acceptRanges = acceptRanges,
      etag = headers["etag"]?.firstOrNull(),
      lastModified = headers["last-modified"]?.firstOrNull(),
      contentDisposition = headers["content-disposition"]?.firstOrNull(),
      contentType = headers["content-type"]?.firstOrNull(),
      url = finalUrl,
    )
  }

  private fun isRedirectStatus(status: Int): Boolean =
    status == 301 || status == 302 || status == 303 || status == 307 || status == 308

  companion object {
    init {
      // Raise Android/JVM HttpURLConnection's default 5-connection-per-host pool limit
      // so 8–16 concurrent download segments and tail-steals reuse warm TLS connections.
      runCatching {
        if (System.getProperty("http.maxConnections") == null) {
          System.setProperty("http.maxConnections", "32")
        }
        if (System.getProperty("http.keepAlive") == null) {
          System.setProperty("http.keepAlive", "true")
        }
      }
    }

    private const val BASE64_ALPHABET =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    internal fun encodeBase64(bytes: ByteArray): String {
      if (bytes.isEmpty()) return ""
      val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
      var i = 0
      while (i < bytes.size) {
        val b0 = bytes[i++].toInt() and 0xFF
        val hasB1 = i < bytes.size
        val b1 = if (hasB1) bytes[i++].toInt() and 0xFF else 0
        val hasB2 = i < bytes.size
        val b2 = if (hasB2) bytes[i++].toInt() and 0xFF else 0
        val triple = (b0 shl 16) or (b1 shl 8) or b2
        sb.append(BASE64_ALPHABET[(triple ushr 18) and 0x3F])
        sb.append(BASE64_ALPHABET[(triple ushr 12) and 0x3F])
        sb.append(if (hasB1) BASE64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
        sb.append(if (hasB2) BASE64_ALPHABET[triple and 0x3F] else '=')
      }
      return sb.toString()
    }
  }
}

private class InputStreamResponseBody(
  private val conn: HttpURLConnection,
  private val input: InputStream,
  private val ioDispatcher: CoroutineDispatcher,
) : AdmResponseBody {
  private val closed = AtomicBoolean(false)
  private var reusableBuf: ByteArray? = null

  override suspend fun readChunk(maxBytes: Int): ByteArray? {
    if (closed.get() || maxBytes <= 0) return null
    return withContext(ioDispatcher) {
      if (closed.get()) return@withContext null
      try {
        val buf = reusableBuf?.takeIf { it.size == maxBytes } ?: ByteArray(maxBytes).also { reusableBuf = it }
        val n = input.read(buf)
        when {
          n < 0 -> null
          else -> buf.copyOf(n)
        }
      } catch (e: IOException) {
        if (closed.get()) null else throw KetchError.Network(cause = e)
      }
    }
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      reusableBuf = null
      runCatching { input.close() }
      runCatching { conn.disconnect() }
    }
  }
}
