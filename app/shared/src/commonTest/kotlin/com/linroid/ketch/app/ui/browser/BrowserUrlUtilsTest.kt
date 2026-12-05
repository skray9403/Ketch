package com.linroid.ketch.app.ui.browser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowserUrlUtilsTest {
  @Test fun normalizeBrowserInput_preservesExplicitSchemes() {
    assertEquals("https://example.com/file.zip", normalizeBrowserInput("https://example.com/file.zip"))
    assertEquals("http://192.168.1.5:8080/a", normalizeBrowserInput("http://192.168.1.5:8080/a"))
    assertEquals("magnet:?xt=urn:btih:abc", normalizeBrowserInput("magnet:?xt=urn:btih:abc"))
  }

  @Test fun normalizeBrowserInput_addsHttpsToBareDomainsAndHttpToLocalhost() {
    assertEquals("https://f-droid.org", normalizeBrowserInput("f-droid.org"))
    assertEquals("http://localhost:8080/files", normalizeBrowserInput("localhost:8080/files"))
  }

  @Test fun normalizeBrowserInput_encodesSearchQueries() {
    assertEquals(
      "https://duckduckgo.com/?q=fedora+45+iso",
      normalizeBrowserInput("fedora 45 iso"),
    )
    assertEquals("", normalizeBrowserInput("   "))
  }

  @Test fun isDirectDownloadUrl_detectsArchivesTorrentsAndMagnets() {
    assertTrue(isDirectDownloadUrl("https://cdn.example.org/app-release.apk?token=1"))
    assertTrue(isDirectDownloadUrl("https://mirrors.kernel.org/fedora/Fedora-45.iso"))
    assertTrue(isDirectDownloadUrl("magnet:?xt=urn:btih:123456"))
    assertFalse(isDirectDownloadUrl("https://github.com/skray9403/Ketch"))
  }

  @Test fun guessDownloadFileName_prefersContentDispositionThenPath() {
    assertEquals(
      "ketch-debug.apk",
      guessDownloadFileName(
        "https://example.com/download?id=9",
        """attachment; filename="ketch-debug.apk"""",
      ),
    )
    assertEquals(
      "archive.tar.xz",
      guessDownloadFileName("https://example.com/files/archive.tar.xz?sig=abc"),
    )
    assertNull(guessDownloadFileName("https://example.com/releases/"))
  }
}
