package com.nex.kill

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors

/** Memuat ikon di thread latar dan menyimpannya kecil (96px) agar scroll tetap mulus. */
object IconLoader {
    private const val SIZE = 96
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun load(ctx: Context, pkg: String, view: ImageView) {
        view.tag = pkg
        val hit = cache.get(pkg)
        if (hit != null) {
            view.setImageBitmap(hit)
            return
        }
        view.setImageDrawable(null)
        val pm = ctx.applicationContext.packageManager
        pool.execute {
            if (view.tag != pkg) return@execute // baris sudah di-recycle saat fling
            val bmp = try {
                render(pm.getApplicationIcon(pkg))
            } catch (e: Throwable) {
                null
            }
            if (bmp != null) {
                cache.put(pkg, bmp)
                main.post { if (view.tag == pkg) view.setImageBitmap(bmp) }
            }
        }
    }

    private fun render(d: Drawable): Bitmap {
        val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, SIZE, SIZE)
        d.draw(Canvas(b))
        return b
    }
}
