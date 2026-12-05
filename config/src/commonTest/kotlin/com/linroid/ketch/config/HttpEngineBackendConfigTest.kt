package com.linroid.ketch.config

import kotlin.test.Test
import kotlin.test.assertEquals

class HttpEngineBackendConfigTest {

  @Test
  fun defaultsToKtorAndRoundTripsAdm() {
    assertEquals(HttpEngineBackend.Ktor, KetchConfig().httpEngine)

    val toml = ConfigStore.toml.encodeToString(
      KetchConfig.serializer(),
      KetchConfig(httpEngine = HttpEngineBackend.Adm),
    )
    val decoded = ConfigStore.toml.decodeFromString(KetchConfig.serializer(), toml)
    assertEquals(HttpEngineBackend.Adm, decoded.httpEngine)
  }

  @Test
  fun unknownBackendFallsBackToKtor() {
    val decoded = ConfigStore.toml.decodeFromString(
      KetchConfig.serializer(),
      "httpEngine = \"future-engine\"\n",
    )
    assertEquals(HttpEngineBackend.Ktor, decoded.httpEngine)
  }
}
