package com.nejuni.lsd

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.media.ThumbnailUtils
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

/** Async thumbnails: APK icons, images and videos. Supports Low-RAM sizing via [setLowMemory]. */
object Thumbs {
    private val IMG = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    private val VID = setOf("mp4", "mkv", "webm", "3gp", "mov")

    @Volatile
    private var lowMemory = false

    private val normalCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt()).coerceAtLeast(4096)
    private val lowCacheKb = (normalCacheKb / 3).coerceAtLeast(2048)

    private val pool = Executors.newFixedThreadPool(3)
    private val cache = object : LruCache<String, Bitmap>(normalCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun setLowMemory(low: Boolean) {
        lowMemory = low
        val target = if (low) lowCacheKb else normalCacheKb
        cache.resize(target)
        if (low) cache.trimToSize(target)
    }

    /** Drops every cached thumbnail (used while the player is on screen or manually from Settings). */
    fun clear() = cache.evictAll()

    fun cacheCount(): Int = cache.snapshot().size

    fun canThumb(ext: String) = ext == "apk" || ext in IMG || ext in VID

    fun cachedBitmap(e: Entry): Bitmap? = cache.get(e.file.path + "|" + e.modified)

    fun loadBitmap(
        ctx: Context,
        e: Entry,
        ext: String,
        cancelled: java.util.concurrent.atomic.AtomicBoolean,
        onLoaded: (Bitmap?) -> Unit,
    ) {
        val key = e.file.path + "|" + e.modified
        cache.get(key)?.let {
            onLoaded(it)
            return
        }
        val app = ctx.applicationContext
        val targetEdge = if (lowMemory) 96 else 160
        pool.execute {
            if (cancelled.get()) return@execute
            val bmp = try {
                decode(app, e.file, ext, targetEdge)
            } catch (_: Throwable) {
                null
            }
            if (bmp != null) {
                cache.put(key, bmp)
                if (!cancelled.get()) Bg.main.post { if (!cancelled.get()) onLoaded(bmp) }
            }
        }
    }

    fun load(ctx: Context, e: Entry, ext: String, iv: ImageView) {
        val key = e.file.path + "|" + e.modified
        iv.tag = key
        val hit = cache.get(key)
        if (hit != null) {
            apply(iv, hit, ext)
            return
        }
        val app = ctx.applicationContext
        val targetEdge = if (lowMemory) 96 else 160
        pool.execute {
            if (iv.tag != key) return@execute
            val bmp = try {
                decode(app, e.file, ext, targetEdge)
            } catch (_: Throwable) {
                null
            }
            if (bmp != null) {
                cache.put(key, bmp)
                Bg.main.post { if (iv.tag == key) apply(iv, bmp, ext) }
            }
        }
    }

    private fun apply(iv: ImageView, bmp: Bitmap, ext: String) {
        iv.imageTintList = null
        val pad = if (ext == "apk") iv.dp(4) else 0
        iv.setPadding(pad, pad, pad, pad)
        iv.scaleType = if (ext == "apk") ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        iv.setImageBitmap(bmp)
    }

    private fun decode(ctx: Context, f: File, ext: String, edge: Int): Bitmap? = when {
        ext == "apk" -> {
            val local = if (f is PrivilegedFile) Vfs.stageReadableFile(ctx, f) else f
            apkIcon(ctx, local, edge)
        }
        ext in IMG -> decodeImage(f, edge)
        ext in VID -> {
            val local = if (f is PrivilegedFile) Vfs.stageReadableFile(ctx, f) else f
            ThumbnailUtils.createVideoThumbnail(local, Size(edge, edge), null)
        }
        else -> null
    }

    @Suppress("DEPRECATION")
    private fun apkIcon(ctx: Context, f: File, edge: Int): Bitmap? {
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(f.path, 0) ?: return null
        val ai = info.applicationInfo ?: return null
        ai.sourceDir = f.path
        ai.publicSourceDir = f.path
        val d: Drawable = ai.loadIcon(pm) ?: return null
        val iconPx = minOf(edge, 128)
        val b = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, iconPx, iconPx)
        d.draw(Canvas(b))
        return b
    }

    private fun decodeImage(f: File, edge: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        Vfs.openIn(f).use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= edge && o.outHeight / (s * 2) >= edge) s *= 2
        return Vfs.openIn(f).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
    }
}
