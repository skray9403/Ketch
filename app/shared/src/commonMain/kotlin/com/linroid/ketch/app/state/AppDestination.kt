package com.linroid.ketch.app.state

import com.linroid.ketch.app.i18n.UiText
import com.linroid.ketch.app.i18n.text
import com.linroid.ketch.app.icons.KetchIcon
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.shell_destination_browser
import ketch.app.shared.generated.resources.shell_destination_connections
import ketch.app.shared.generated.resources.shell_destination_downloads

/**
 * Top-level pages of the app shell.
 */
enum class AppDestination(val label: UiText, val icon: KetchIcon) {
  Downloads(
    Res.string.shell_destination_downloads.text(),
    KetchIcon.Active,
  ),
  Browser(
    Res.string.shell_destination_browser.text(),
    KetchIcon.Globe,
  ),
  Connections(
    Res.string.shell_destination_connections.text(),
    KetchIcon.Lanes,
  );

  companion object {
    fun visible(): List<AppDestination> = entries
  }
}
