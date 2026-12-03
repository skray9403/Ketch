package com.linroid.ketch.adm.http.rules

import com.linroid.ketch.adm.http.cookies.CookieMatcher
import java.util.concurrent.atomic.AtomicLong

/** Result of resolving a URL against [HostRuleRegistry] together with the observed rule version. */
data class HostRuleResolution(
  val rule: HostRule?,
  val version: Long,
)

/**
 * Thread-safe registry of [HostRule]s with monotonic [version] tracking for [ProbeCache]
 * invalidation and deterministic specificity-based matching.
 *
 * Matching specificity order (highest wins):
 * 1. Exact host match over wildcard (`*.example.com`)
 * 2. Longer normalized host pattern (e.g. `*.cdn.example.com` over `*.example.com`)
 * 3. Longer `pathPrefix` (any `pathPrefix` over `null`)
 * 4. Higher [HostRule.priority]
 * 5. More recent registration order
 */
class HostRuleRegistry(
  initialRules: List<HostRule> = emptyList(),
) {
  private data class RegisteredRule(
    val rule: HostRule,
    val registrationOrder: Long,
  )

  private val lock = Any()
  private val rulesById = LinkedHashMap<String, RegisteredRule>()
  private val versionSeq = AtomicLong(0L)
  private val orderSeq = AtomicLong(0L)

  private val specificityComparator: Comparator<RegisteredRule> =
    compareByDescending<RegisteredRule> { !it.rule.parsedPattern.isWildcard }
      .thenByDescending { it.rule.parsedPattern.normalizedHost.length }
      .thenByDescending { it.rule.normalizedPathPrefix?.length ?: -1 }
      .thenByDescending { it.rule.priority }
      .thenByDescending { it.registrationOrder }

  init {
    if (initialRules.isNotEmpty()) {
      for (rule in initialRules) {
        rulesById[rule.id] = RegisteredRule(rule, orderSeq.incrementAndGet())
      }
      versionSeq.incrementAndGet()
    }
  }

  /** Monotonic version incremented on every mutation (`register`, `remove`, `clear`). */
  val version: Long get() = versionSeq.get()

  /** Inserts or replaces a [HostRule] by [HostRule.id] and increments [version]. */
  fun register(rule: HostRule): Long = synchronized(lock) {
    rulesById[rule.id] = RegisteredRule(rule, orderSeq.incrementAndGet())
    versionSeq.incrementAndGet()
  }

  /** Inserts or replaces multiple [HostRule]s atomically and increments [version] once. */
  fun registerAll(rules: Collection<HostRule>): Long = synchronized(lock) {
    if (rules.isEmpty()) return versionSeq.get()
    for (rule in rules) {
      rulesById[rule.id] = RegisteredRule(rule, orderSeq.incrementAndGet())
    }
    versionSeq.incrementAndGet()
  }

  /** Removes a rule by [id]. Increments [version] only if a rule was actually removed. */
  fun remove(id: String): Boolean = synchronized(lock) {
    val removed = rulesById.remove(id) != null
    if (removed) {
      versionSeq.incrementAndGet()
    }
    removed
  }

  /** Clears all rules. Increments [version] only if the registry was non-empty. */
  fun clear() {
    synchronized(lock) {
      if (rulesById.isNotEmpty()) {
        rulesById.clear()
        versionSeq.incrementAndGet()
      }
    }
  }

  /** Returns an immutable snapshot of all registered rules. */
  fun snapshot(): List<HostRule> = synchronized(lock) {
    rulesById.values.map { it.rule }
  }

  /** Resolves the most specific [HostRule] matching [url], or `null` if none match. */
  fun resolve(url: String): HostRule? = resolveWithVersion(url).rule

  /** Resolves the most specific [HostRule] matching [url] along with the current [version]. */
  fun resolveWithVersion(url: String): HostRuleResolution {
    val parsed = CookieMatcher.parseUrl(url)
      ?: return HostRuleResolution(rule = null, version = versionSeq.get())
    return resolveForHostAndPath(parsed.host, parsed.path)
  }

  /** Resolves the most specific [HostRule] matching [host] and [path]. */
  fun resolveForHostAndPath(host: String, path: String = "/"): HostRuleResolution =
    synchronized(lock) {
      val currentVersion = versionSeq.get()
      val normalizedHost = HostPattern.normalizeHost(host)
      val normalizedPath = path.ifEmpty { "/" }
      var best: RegisteredRule? = null
      for (candidate in rulesById.values) {
        if (!candidate.rule.matches(normalizedHost, normalizedPath)) continue
        if (best == null || specificityComparator.compare(candidate, best) < 0) {
          best = candidate
        }
      }
      HostRuleResolution(rule = best?.rule, version = currentVersion)
    }
}
