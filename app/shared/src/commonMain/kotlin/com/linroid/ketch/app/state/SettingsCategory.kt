package com.linroid.ketch.app.state

import com.linroid.ketch.app.i18n.UiText
import com.linroid.ketch.app.i18n.text
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.instance.InstanceEntry
import com.linroid.ketch.app.instance.LocalInstanceEntry
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.settings_category_bittorrent
import ketch.app.shared.generated.resources.settings_category_bittorrent_description
import ketch.app.shared.generated.resources.settings_category_downloads
import ketch.app.shared.generated.resources.settings_category_downloads_description
import ketch.app.shared.generated.resources.settings_category_general
import ketch.app.shared.generated.resources.settings_category_general_description
import ketch.app.shared.generated.resources.settings_category_network
import ketch.app.shared.generated.resources.settings_category_network_description
import ketch.app.shared.generated.resources.settings_category_notifications
import ketch.app.shared.generated.resources.settings_category_notifications_description
import ketch.app.shared.generated.resources.settings_section_app
import ketch.app.shared.generated.resources.settings_section_device
import org.jetbrains.compose.resources.StringResource

enum class SettingsSection(private val titleResource: StringResource) {
  App(Res.string.settings_section_app),
  Device(Res.string.settings_section_device);

  val title: UiText get() = titleResource.text()
}

/**
 * The 5 Settings screens: Downloads, Network, Appearance (General), Notifications, BitTorrent.
 */
enum class SettingsCategory(
  private val titleResource: StringResource,
  private val descriptionResource: StringResource,
  val icon: KetchIcon,
  val page: SettingsTarget.Page,
) {
  Downloads(
    titleResource = Res.string.settings_category_downloads,
    descriptionResource = Res.string.settings_category_downloads_description,
    icon = KetchIcon.Folder,
    page = SettingsTarget.Page.Downloads,
  ),
  Network(
    titleResource = Res.string.settings_category_network,
    descriptionResource = Res.string.settings_category_network_description,
    icon = KetchIcon.Network,
    page = SettingsTarget.Page.Network,
  ),
  General(
    titleResource = Res.string.settings_category_general,
    descriptionResource = Res.string.settings_category_general_description,
    icon = KetchIcon.Settings,
    page = SettingsTarget.Page.General,
  ),
  Notifications(
    titleResource = Res.string.settings_category_notifications,
    descriptionResource = Res.string.settings_category_notifications_description,
    icon = KetchIcon.Bell,
    page = SettingsTarget.Page.Notifications,
  ),
  BitTorrent(
    titleResource = Res.string.settings_category_bittorrent,
    descriptionResource = Res.string.settings_category_bittorrent_description,
    icon = KetchIcon.FileTorrent,
    page = SettingsTarget.Page.BitTorrent,
  );

  val titleText: UiText get() = titleResource.text()
  val descriptionText: UiText get() = descriptionResource.text()

  val section: SettingsSection
    get() = if (page.isDevicePage) SettingsSection.Device else SettingsSection.App

  companion object {
    fun of(page: SettingsTarget.Page): SettingsCategory =
      entries.firstOrNull { it.page == page } ?: Downloads

    fun visible(device: InstanceEntry?): List<SettingsCategory> {
      val local = device is LocalInstanceEntry
      return entries.filter { category ->
        when (category) {
          BitTorrent -> local
          else -> !category.page.isDevicePage || device != null
        }
      }
    }
  }
}
