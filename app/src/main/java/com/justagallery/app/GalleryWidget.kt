package com.justagallery.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.justagallery.app.data.Media
import com.justagallery.app.data.Prefs
import com.justagallery.app.data.onThisDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Home screen widget: a rounded cover photo that rotates every half hour through your Favorites and today's
 * "On this day" memories, and opens that photo when tapped. Photos in the Bin, excluded folders and the Vault are
 * never used. It reads only the local Room list and the files themselves: no network.
 */
class GalleryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8000) { ids.forEach { update(context, manager, it) } }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) {
        onUpdate(context, manager, intArrayOf(id))
    }

    private class Pick(val media: Media, val label: String)

    private suspend fun candidates(context: Context): List<Pick> {
        val repo = (context.applicationContext as GalleryApp).repository
        val favorites = repo.favoriteUris()
        // Bin on Android 10 and older is a list kept by the app; on Android 11+ trashed items are not in the list at all
        val binned = context.getSharedPreferences("bin", Context.MODE_PRIVATE).getStringSet("uris", emptySet()).orEmpty()
        val usable = repo.allMedia().filter { it.uri !in binned && !it.isVideo && Prefs.visible(it) }
        val memories = onThisDay(usable).flatMap { m ->
            m.items.map { Pick(it, if (m.yearsAgo == 1) "On this day • 1 year ago" else "On this day • ${m.yearsAgo} years ago") }
        }
        val liked = usable.filter { it.uri in favorites }.map { Pick(it, "Favorite") }
        return (memories + liked).distinctBy { it.media.uri }
    }

    private suspend fun update(context: Context, manager: AppWidgetManager, id: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_gallery)
        val picks = candidates(context)
        // A new photo every 30 minutes, and each widget on the screen starts at a different one
        val slot = System.currentTimeMillis() / (30 * 60 * 1000L)
        var shown: Pick? = null
        var bitmap: Bitmap? = null
        if (picks.isNotEmpty()) {
            for (step in 0 until minOf(picks.size, 5)) { // a file that cannot be read is skipped
                val candidate = picks[((slot + id + step) % picks.size).toInt()]
                bitmap = roundedCover(context, candidate.media, manager.sizePx(id))
                if (bitmap != null) { shown = candidate; break }
            }
        }
        if (shown != null && bitmap != null) {
            views.setImageViewBitmap(R.id.widget_photo, bitmap)
            views.setTextViewText(R.id.widget_label, shown.label)
            views.setViewVisibility(R.id.widget_label, View.VISIBLE)
            views.setViewVisibility(R.id.widget_empty, View.GONE)
            val open = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(shown.media.uri), shown.media.mimeType)
                .setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            views.setImageViewBitmap(R.id.widget_photo, null)
            views.setViewVisibility(R.id.widget_label, View.GONE)
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        manager.updateAppWidget(id, views)
    }

    /** The widget's size in pixels, capped so the picture stays well under the system's size limit for widget images. */
    private fun AppWidgetManager.sizePx(id: Int): Pair<Int, Int> {
        val o = getAppWidgetOptions(id)
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val w = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 160) * d).toInt().coerceIn(200, 640)
        val h = (o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 160) * d).toInt().coerceIn(200, 640)
        return w to h
    }

    /** Reads a small, upright copy of the photo, centre-cropped to the widget and given rounded corners. */
    private fun roundedCover(context: Context, media: Media, size: Pair<Int, Int>): Bitmap? = runCatching {
        val uri = Uri.parse(media.uri)
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= size.first && bounds.outHeight / (sample * 2) >= size.second) sample *= 2
        val raw = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val turn = resolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val photo = if (turn == 0f) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height,
            Matrix().apply { postRotate(turn) }, true)
        val out = Bitmap.createBitmap(size.first, size.second, Bitmap.Config.ARGB_8888)
        val scale = maxOf(size.first.toFloat() / photo.width, size.second.toFloat() / photo.height)
        val shown = RectF(0f, 0f, size.first / scale, size.second / scale)
        shown.offset((photo.width - shown.width()) / 2f, (photo.height - shown.height()) / 2f)
        val dst = RectF(0f, 0f, size.first.toFloat(), size.second.toFloat())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                it.setLocalMatrix(Matrix().apply { setRectToRect(shown, dst, Matrix.ScaleToFit.FILL) })
            }
        }
        val radius = 22f * android.content.res.Resources.getSystem().displayMetrics.density
        Canvas(out).drawRoundRect(dst, radius, radius, paint)
        out
    }.getOrNull()
}
