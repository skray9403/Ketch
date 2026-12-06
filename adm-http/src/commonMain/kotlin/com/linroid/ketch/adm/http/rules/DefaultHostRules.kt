package com.linroid.ketch.adm.http.rules

/**
 * Built-in ADM-style site workaround rules for commonly throttled or quirky file hosts and
 * social media CDNs.
 *
 * All rules use low negative priority (`-100`) so any user-defined or runtime-registered rule
 * takes precedence automatically.
 */
fun defaultSiteWorkaroundRules(): List<HostRule> = listOf(
  // MediaFire rejects HEAD probes on signed download links and throttles aggressive bursts.
  HostRule(
    id = "builtin:mediafire",
    hostPattern = "*.mediafire.com",
    priority = -100,
    userAgent = MOBILE_CHROME_UA,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 4,
    respectRetryAfter = true,
  ),
  // Pixeldrain enforces strict per-IP rate limits and returns 429 with Retry-After on bursts.
  HostRule(
    id = "builtin:pixeldrain-sub",
    hostPattern = "*.pixeldrain.com",
    priority = -100,
    userAgent = MOBILE_CHROME_UA,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 2,
    minRequestIntervalMs = 250L,
    respectRetryAfter = true,
  ),
  HostRule(
    id = "builtin:pixeldrain-apex",
    hostPattern = "pixeldrain.com",
    priority = -100,
    userAgent = MOBILE_CHROME_UA,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 2,
    minRequestIntervalMs = 250L,
    respectRetryAfter = true,
  ),
  // Gofile signed store nodes require a standard browser User-Agent and ranged GET probing.
  HostRule(
    id = "builtin:gofile",
    hostPattern = "*.gofile.io",
    priority = -100,
    userAgent = MOBILE_CHROME_UA,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 4,
    respectRetryAfter = true,
  ),
  // Internet Archive throttles high-concurrency clients with 503/429 responses.
  HostRule(
    id = "builtin:archive-sub",
    hostPattern = "*.archive.org",
    priority = -100,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 4,
    minRequestIntervalMs = 150L,
    respectRetryAfter = true,
  ),
  HostRule(
    id = "builtin:archive-apex",
    hostPattern = "archive.org",
    priority = -100,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 4,
    minRequestIntervalMs = 150L,
    respectRetryAfter = true,
  ),
  // Instagram / Meta CDN media URLs require mobile Chrome UA and ranged GET probing.
  HostRule(
    id = "builtin:cdninstagram",
    hostPattern = "*.cdninstagram.com",
    priority = -100,
    userAgent = MOBILE_CHROME_UA,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 4,
    respectRetryAfter = true,
  ),
  HostRule(
    id = "builtin:fbcdn",
    hostPattern = "*.fbcdn.net",
    priority = -100,
    userAgent = MOBILE_CHROME_UA,
    allowAuthoritativeHead = false,
    maxConcurrentRequestsPerHost = 4,
    respectRetryAfter = true,
  ),
)

private const val MOBILE_CHROME_UA =
  "Mozilla/5.0 (Linux; Android 15; Pixel 8a) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
