package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.PengelolaPreferensi
import com.example.model.InfoBaterai
import com.example.model.JenisStatusPengisian
import java.util.Locale

/**
 * Widget beranda 2x1 transparan ringan untuk memantau persentase, suhu, voltase, dan status cas.
 */
class BatteryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val info = InfoBaterai.dariIntent(context, sticky)
        for (id in appWidgetIds) {
            perbaruiSatuWidget(context, appWidgetManager, id, info)
        }
    }

    companion object {
        fun perbaruiSemua(context: Context, info: InfoBaterai) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BatteryWidgetProvider::class.java))
            if (ids.isEmpty()) return
            for (id in ids) {
                perbaruiSatuWidget(context, manager, id, info)
            }
        }

        private fun perbaruiSatuWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            info: InfoBaterai
        ) {
            val pengaturan = PengelolaPreferensi(context).bacaPengaturan()
            val views = RemoteViews(context.packageName, R.layout.widget_baterai)

            val labelStatus = when (info.statusPengisian) {
                JenisStatusPengisian.MENGISI -> "Mengisi Daya"
                JenisStatusPengisian.PENUH -> "Baterai Penuh"
                else -> "Target ${pengaturan.targetPersen}%"
            }

            views.setTextViewText(R.id.widget_persen, "${info.persentase}%")
            views.setTextColor(R.id.widget_persen, pengaturan.warnaAksen.hexUtama)
            views.setTextViewText(R.id.widget_status, labelStatus)
            views.setTextViewText(
                R.id.widget_detail,
                "${String.format(Locale.US, "%.1f", info.suhuCelsius)}°C • ${String.format(Locale.US, "%.2f", info.voltaseVolt)}V"
            )

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                99,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_akar, pendingIntent)

            runCatching { manager.updateAppWidget(widgetId, views) }
        }
    }
}
