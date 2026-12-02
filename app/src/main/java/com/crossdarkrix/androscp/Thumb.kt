package com.crossdarkrix.androscp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Image thumbnails with a two-level cache:
 * downscaled bitmaps live in an LruCache and as small JPEGs in cacheDir,
 * so both local and remote images appear quickly and only download once.
 */
object Thumbs {
    /** User setting: SettingsActivity flips this via ThemeStore. */
    var enabled = true

    private val IMAGE_EXT = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
    private const val THUMB_PX = 144
    private const val REMOTE_MAX_BYTES = 8L * 1024 * 1024

    private val memCache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.byteCount / 1024
    }
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun isImage(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in IMAGE_EXT

    fun loadLocal(ctx: Context, file: File, view: ImageView) {
        val key = "L:${file.absolutePath}:${file.lastModified()}:${file.length()}"
        start(ctx, key, view) { decodeFile(file) }
    }

    fun loadRemote(
        ctx: Context,
        fs: RemoteFs,
        sessionTag: String,
        dirPath: String,
        e: REntry,
        view: ImageView
    ) {
        if (e.size > REMOTE_MAX_BYTES) {
            view.tag = null
            return
        }
        val fullPath = joinPath(dirPath, e.name)
        val key = "R:$sessionTag:$fullPath:${e.size}:${e.mtime}"
        start(ctx, key, view) {
            val tmp = File.createTempFile("thumb", ".bin", ctx.cacheDir)
            try {
                FileOutputStream(tmp).use { out -> fs.download(fullPath, out) {} }
                decodeFile(tmp)
            } finally {
                tmp.delete()
            }
        }
    }

    private fun start(
        ctx: Context,
        key: String,
        view: ImageView,
        fetch: () -> Bitmap?
    ) {
        view.tag = key
        memCache.get(key)?.let {
            view.setImageBitmap(it)
            return
        }
        pool.execute {
            var bmp = readDisk(ctx, key)
            if (bmp == null) {
                bmp = try {
                    fetch()
                } catch (e: Exception) {
                    null
                }
                if (bmp != null) writeDisk(ctx, key, bmp)
            }
            if (bmp != null) {
                memCache.put(key, bmp)
                val ready = bmp
                main.post {
                    if (view.tag == key) view.setImageBitmap(ready)
                }
            }
        }
    }

    private fun decodeFile(f: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= THUMB_PX &&
            bounds.outHeight / (sample * 2) >= THUMB_PX
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = BitmapFactory.decodeFile(f.absolutePath, opts) ?: return null
        return squareRounded(src)
    }

    /** Center-crop to a square and round the corners, Explorer-thumbnail style. */
    private fun squareRounded(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(THUMB_PX, THUMB_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val path = Path().apply {
            addRoundRect(RectF(0f, 0f, THUMB_PX.toFloat(), THUMB_PX.toFloat()),
                18f, 18f, Path.Direction.CW)
        }
        canvas.clipPath(path)
        val left = (src.width - side) / 2
        val top = (src.height - side) / 2
        val cropped = Bitmap.createBitmap(src, left, top, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, THUMB_PX, THUMB_PX, true)
        canvas.drawBitmap(scaled, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun diskFile(ctx: Context, key: String): File {
        val dir = File(ctx.cacheDir, "thumbs").apply { mkdirs() }
        val md = MessageDigest.getInstance("MD5").digest(key.toByteArray())
        val hex = md.joinToString("") { "%02x".format(it) }
        return File(dir, "$hex.jpg")
    }

    private fun readDisk(ctx: Context, key: String): Bitmap? {
        val f = diskFile(ctx, key)
        if (!f.isFile || f.length() == 0L) return null
        return try {
            BitmapFactory.decodeFile(f.absolutePath)
        } catch (e: Exception) {
            null
        }
    }

    private fun writeDisk(ctx: Context, key: String, bmp: Bitmap) {
        try {
            FileOutputStream(diskFile(ctx, key)).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
        } catch (e: Exception) {
            // cache is best-effort
        }
    }
}
