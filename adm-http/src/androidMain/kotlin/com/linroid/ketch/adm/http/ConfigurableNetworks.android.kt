package com.linroid.ketch.adm.http

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.linroid.ketch.adm.http.rules.AdmEngineDefaults
import com.linroid.ketch.adm.http.rules.HostRuleRegistry
import com.linroid.ketch.adm.http.rules.defaultSiteWorkaroundRules
import com.linroid.ketch.api.NetworkInterfaceInfo
import com.linroid.ketch.api.NetworkKind
import com.linroid.ketch.core.engine.ConfigurableNetworkHttpEngine
import com.linroid.ketch.core.engine.HttpEngine
import com.linroid.ketch.core.engine.NetworkInterfaceProvider
import java.net.HttpURLConnection

/**
 * Creates an [AdmHttpEngine]-backed [ConfigurableNetworkHttpEngine] exposing available Android
 * networks and runtime selection through `KetchApi`.
 */
fun AdmHttpEngine.Companion.withNetworkInterfaces(
  connectivityManager: ConnectivityManager,
  hostRuleRegistry: HostRuleRegistry = HostRuleRegistry(defaultSiteWorkaroundRules()),
  engineDefaults: AdmEngineDefaults = AdmEngineDefaults(),
  transportConfig: UrlConnectionTransportConfig = UrlConnectionTransportConfig(),
): ConfigurableNetworkHttpEngine = ConfigurableNetworkHttpEngine(
  AdmAndroidNetworkInterfaceProvider(
    manager = connectivityManager,
    hostRuleRegistry = hostRuleRegistry,
    engineDefaults = engineDefaults,
    transportConfig = transportConfig,
  ),
)

@Suppress("DEPRECATION")
internal class AdmAndroidNetworkInterfaceProvider(
  private val manager: ConnectivityManager,
  private val hostRuleRegistry: HostRuleRegistry,
  private val engineDefaults: AdmEngineDefaults,
  private val transportConfig: UrlConnectionTransportConfig,
) : NetworkInterfaceProvider {

  override suspend fun availableInterfaces(): List<NetworkInterfaceInfo> =
    nameAdmNetworks(
      manager.allNetworks.mapNotNull { network ->
        val capabilities = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
          return@mapNotNull null
        }
        val properties = manager.getLinkProperties(network) ?: return@mapNotNull null
        AdmDiscoveredNetwork(
          id = network.networkHandle.toString(),
          kind = admNetworkKind(capabilities::hasTransport),
          interfaceName = properties.interfaceName,
          addresses = properties.linkAddresses.mapNotNull { it.address.hostAddress },
        )
      },
    ).sortedBy { it.id }

  override fun createDefaultEngine(): HttpEngine = AdmHttpEngine(
    admTransport = UrlConnectionAdmTransport(config = transportConfig),
    hostRuleRegistry = hostRuleRegistry,
    engineDefaults = engineDefaults,
  )

  override fun createEngine(networkInterface: NetworkInterfaceInfo): HttpEngine {
    val network = requireNotNull(
      manager.allNetworks.find {
        it.networkHandle.toString() == networkInterface.id && isAvailable(it)
      },
    ) { "Unknown or unavailable network: ${networkInterface.id}" }

    val boundTransport = UrlConnectionAdmTransport(
      config = transportConfig,
      connectionOpener = { url, javaProxy ->
        val conn = if (javaProxy != null) {
          network.openConnection(url, javaProxy)
        } else {
          network.openConnection(url)
        }
        conn as HttpURLConnection
      },
    )
    return AdmHttpEngine(
      admTransport = boundTransport,
      hostRuleRegistry = hostRuleRegistry,
      engineDefaults = engineDefaults,
    )
  }

  private fun isAvailable(network: Network): Boolean =
    manager.getNetworkCapabilities(network)
      ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}

internal data class AdmDiscoveredNetwork(
  val id: String,
  val kind: NetworkKind,
  val interfaceName: String?,
  val addresses: List<String>,
)

internal fun admNetworkKind(hasTransport: (Int) -> Boolean): NetworkKind = when {
  hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> NetworkKind.VPN
  hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
  hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.CELLULAR
  hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkKind.ETHERNET
  hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> NetworkKind.BLUETOOTH
  else -> NetworkKind.OTHER
}

internal fun admSettingsName(kind: NetworkKind): String? = when (kind) {
  NetworkKind.WIFI -> "Wi-Fi"
  NetworkKind.CELLULAR -> "Mobile data"
  NetworkKind.ETHERNET -> "Ethernet"
  NetworkKind.VPN -> "VPN"
  NetworkKind.BLUETOOTH -> "Bluetooth"
  NetworkKind.OTHER -> null
}

internal fun nameAdmNetworks(networks: List<AdmDiscoveredNetwork>): List<NetworkInterfaceInfo> {
  val kinds = networks.map { admSettingsName(it.kind) }
  val names = networks.mapIndexed { index, it ->
    kinds[index] ?: it.interfaceName ?: "Network ${it.id}"
  }
  val repeated = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
  return networks.mapIndexed { index, network ->
    val name = names[index]
    NetworkInterfaceInfo(
      id = network.id,
      name = if (name in repeated && kinds[index] != null && network.interfaceName != null) {
        "$name (${network.interfaceName})"
      } else {
        name
      },
      addresses = network.addresses,
      kind = network.kind,
    )
  }
}
