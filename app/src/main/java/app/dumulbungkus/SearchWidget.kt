package app.dumulbungkus

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * v0.36.96: widget layar utama berupa satu kolom cari untuk browser mini. Widget standar (RemoteViews), tanpa pustaka tambahan:
 * gambarnya dipegang launcher, app tidak berjalan selama widget hanya tampil. Tidak ada pembaruan berkala (updatePeriodMillis = 0);
 * isinya statis, jadi tidak ada timer, polling, atau layanan latar. Ketukan membuka [SearchWidgetActivity] (kotak ketik kecil), yang
 * meneruskan hasilnya ke [BrowserActivity].
 */
class SearchWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, SearchWidgetActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_search)
            views.setOnClickPendingIntent(R.id.widget_root, open)
            manager.updateAppWidget(id, views)
        }
    }
}
