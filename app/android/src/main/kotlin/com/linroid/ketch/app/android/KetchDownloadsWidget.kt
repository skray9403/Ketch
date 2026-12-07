package com.linroid.ketch.app.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Compact zero-bloat home screen widget for quick access to Ketch Expressive and
 * one-tap Pause / Resume All control.
 */
class KetchDownloadsWidget : AppWidgetProvider() {

  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
  ) {
    for (widgetId in appWidgetIds) {
      updateWidget(context, appWidgetManager, widgetId)
    }
  }

  companion object {
    fun requestUpdate(context: Context) {
      val manager = AppWidgetManager.getInstance(context)
      val ids = manager.getAppWidgetIds(ComponentName(context, KetchDownloadsWidget::class.java))
      for (id in ids) {
        updateWidget(context, manager, id)
      }
    }

    private fun updateWidget(
      context: Context,
      manager: AppWidgetManager,
      widgetId: Int,
    ) {
      val views = RemoteViews(context.packageName, R.layout.widget_ketch_downloads)

      val openIntent = Intent(context, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
      }
      val openPi = PendingIntent.getActivity(
        context,
        100,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      views.setOnClickPendingIntent(R.id.widget_root, openPi)

      val toggleIntent = Intent(context, KetchService::class.java).apply {
        action = KetchService.ACTION_TOGGLE_PAUSE_ALL
      }
      val togglePi = PendingIntent.getForegroundService(
        context,
        101,
        toggleIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      views.setOnClickPendingIntent(R.id.widget_toggle, togglePi)

      manager.updateAppWidget(widgetId, views)
    }
  }
}
