package com.linroid.ketch.app.instance

import com.linroid.ketch.api.KetchApi
import com.linroid.ketch.app.i18n.UiText
import com.linroid.ketch.app.i18n.verbatim
import com.linroid.ketch.app.platform.localDeviceNoun

/** A device entry the app shows; only the single local instance exists. */
interface InstanceEntry {
  val instance: KetchApi
  val label: String
}

/**
 * The single local instance bound directly to the embedded [KetchApi] download manager.
 */
data class LocalInstanceEntry(
  override val instance: KetchApi,
  override val label: String,
) : InstanceEntry

typealias EmbeddedInstance = LocalInstanceEntry

val InstanceEntry.displayName: UiText
  get() = label.trim().ifEmpty { null }?.let(::verbatim) ?: localDeviceNoun()

val InstanceEntry.detail: UiText
  get() = localDeviceNoun()
