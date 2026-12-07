package com.linroid.ketch.app.android

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Material Quick Settings tile that toggles Pause / Resume All downloads via [KetchService]
 * without opening the app.
 */
class KetchQuickSettingsTile : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    refreshTile()
  }

  override fun onClick() {
    super.onClick()
    val intent = Intent(this, KetchService::class.java).apply {
      action = KetchService.ACTION_TOGGLE_PAUSE_ALL
    }
    runCatching { startForegroundService(intent) }
    refreshTile()
  }

  private fun refreshTile() {
    val tile = qsTile ?: return
    tile.label = "Ketch"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      tile.subtitle = "Pause / Resume"
    }
    tile.state = Tile.STATE_INACTIVE
    tile.updateTile()
  }
}
