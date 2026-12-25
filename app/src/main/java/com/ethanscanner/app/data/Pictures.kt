package com.ethanscanner.app.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.ethanscanner.app.core.Box
import com.ethanscanner.app.core.Page
import com.ethanscanner.app.core.PhotoCleaner
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

object Pictures {
    const val MAX_SIDE = 2400
    const val MAX_PDF_PAGES = 60

    fun load(resolver: ContentResolver, uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { d, info, _ ->
            val s = MAX_SIDE.toFloat() / max(info.size.width, info.size.height)
            if (s < 1) d.setTargetSize((info.size.width * s).roundToInt().coerceAtLeast(1), (info.size.height * s).roundToInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // pixels must be readable
        }

    fun decode(jpeg: ByteArray, maxSide: Int = Int.MAX_VALUE): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        var n = 1
        while (max(o.outWidth, o.outHeight) / (n * 2) >= maxSide) n *= 2
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = n })
            ?: throw IOException("This picture could not be opened.")
    }

    fun shrink(b: Bitmap, side: Int): Bitmap {
        val s = side.toFloat() / max(b.width, b.height)
        return if (s >= 1) b else Bitmap.createScaledBitmap(b, max(1, (b.width * s).roundToInt()), max(1, (b.height * s).roundToInt()), true)
    }

    fun jpeg(b: Bitmap, quality: Int): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    fun pdfPages(resolver: ContentResolver, uri: Uri, each: (Bitmap) -> Unit) {
        val fd = resolver.openFileDescriptor(uri, "r") ?: throw IOException("This PDF could not be opened.")
        fd.use {
            val pdf = try { PdfRenderer(it) } catch (e: SecurityException) { throw IOException("This PDF has a password. Remove it and try again.") }
            pdf.use { r ->
                if (r.pageCount > MAX_PDF_PAGES) throw IOException("This PDF has ${r.pageCount} pages. The limit is $MAX_PDF_PAGES.")
                for (i in 0 until r.pageCount) r.openPage(i).use { p ->
                    val s = 2000f / max(p.width, p.height)
                    val b = Bitmap.createBitmap(max(1, (p.width * s).toInt()), max(1, (p.height * s).toInt()), Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    each(b)
                }
            }
        }
    }

    fun isFaded(b: Bitmap): Boolean {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return PhotoCleaner.isFaded(px, b.width, b.height)
    }

    /** The finished page: turned, cleaned up, with hidden areas painted solid black. */
    fun finish(original: Bitmap, page: Page): Bitmap {
        val turned = if (page.turns % 4 == 0) original
        else Bitmap.createBitmap(original, 0, 0, original.width, original.height, Matrix().apply { postRotate(90f * page.turns) }, true)
        val w = turned.width; val h = turned.height
        val px = IntArray(w * h); turned.getPixels(px, 0, w, 0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(PhotoCleaner.clean(px, w, h, page.look), 0, w, 0, 0, w, h)
        paint(out, page.masks.map { it.turned(page.turns) })
        return out
    }

    /** Turns a slightly crooked page level. [slope] is how far its lines of print drop per pixel across. */
    fun level(b: Bitmap, slope: Float): Bitmap {
        val angle = Math.toDegrees(atan(slope.toDouble())).toFloat()
        if (abs(angle) !in 0.3f..10f) return b
        val a = Math.toRadians(abs(angle).toDouble())
        val w = (b.width * cos(a) + b.height * sin(a)).roundToInt(); val h = (b.height * cos(a) + b.width * sin(a)).roundToInt()
        val m = Matrix().apply { postTranslate((w - b.width) / 2f, (h - b.height) / 2f); postRotate(-angle, w / 2f, h / 2f) }
        // New corners get a very blurred copy of the photo, so they clean up to the same white as the paper beside them.
        val soft = Bitmap.createScaledBitmap(b, 12, 12, true)
        val shader = BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix(m).apply { preScale(b.width / 12f, b.height / 12f) })
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            val c = Canvas(it)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
            c.drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
    }

    fun paint(b: Bitmap, boxes: List<Box>) {
        val c = Canvas(b); val ink = Paint().apply { color = Color.BLACK }
        boxes.forEach { c.drawRect(it.x * b.width, it.y * b.height, (it.x + it.w) * b.width, (it.y + it.h) * b.height, ink) }
    }

    fun findCorners(b: Bitmap): List<Pair<Float, Float>>? {
        val s = shrink(b, 220)
        val px = IntArray(s.width * s.height); s.getPixels(px, 0, s.width, 0, 0, s.width, s.height)
        return PhotoCleaner.findCorners(px, s.width, s.height)
    }

    /** Pulls the four corners (fractions; TL, TR, BR, BL) out to a straight rectangle. */
    fun flatten(b: Bitmap, corners: List<Pair<Float, Float>>): Bitmap {
        val p = corners.map { it.first * b.width to it.second * b.height }
        fun len(i: Int, j: Int) = hypot(p[i].first - p[j].first, p[i].second - p[j].second)
        val w = max(len(0, 1), len(3, 2)).roundToInt().coerceIn(32, MAX_SIDE)
        val h = max(len(0, 3), len(1, 2)).roundToInt().coerceIn(32, MAX_SIDE)
        val m = Matrix()
        val ok = m.setPolyToPoly(p.flatMap { listOf(it.first, it.second) }.toFloatArray(), 0,
            floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4)
        if (!ok) throw IOException("Those corners do not make a page. Move them and try again.")
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            Canvas(it).drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
    }
}
