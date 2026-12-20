package com.justagallery.app.ui

import com.justagallery.app.data.originalUri
import android.media.ExifInterface
import android.net.Uri
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.RectF
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

// Bitmap work and editing maths. No UI in this file.

internal val FullCrop = Rect(0f, 0f, 1f, 1f)

/** Slider values are -1..1 (0..1 when [min] is 0). The order here is the order on screen. */
internal enum class Adjustment(val label: String, val min: Int = -100) {
    Exposure("Exposure"), Brightness("Brightness"), Contrast("Contrast"), Highlights("Highlights"),
    Shadows("Shadows"), Saturation("Saturation"), Vibrance("Vibrance"), Warmth("Warmth"), Tint("Tint"), Sharpness("Sharpness", 0),
    Vignette("Vignette", 0), Blacks("Blacks"), Whites("Whites"), Midtones("Midtones"),
    Grain("Grain", 0), TiltH("Tilt H"), TiltV("Tilt V")
}

private fun tone(r: Float, g: Float, b: Float, lift: Float) = floatArrayOf(
    r, 0f, 0f, 0f, lift, 0f, g, 0f, 0f, lift, 0f, 0f, b, 0f, lift, 0f, 0f, 0f, 1f, 0f)

private fun saturation(value: Float) = ColorMatrix().apply { setSaturation(value) }.array.copyOf()

internal val EditorFilters: List<Pair<String, FloatArray>> by lazy {
    listOf(
        "Original" to tone(1f, 1f, 1f, 0f), "Vivid" to saturation(1.5f),
        "Warm" to tone(1.12f, 1.02f, 0.88f, 0f), "Cool" to tone(0.9f, 1f, 1.14f, 0f),
        "Mono" to saturation(0f), "Fade" to tone(0.82f, 0.82f, 0.82f, 35f),
        "Punch" to tone(1.3f, 1.3f, 1.3f, -38f),
        "Chrome" to tone(1.15f, 1.15f, 1.18f, -18f), "Vintage" to tone(0.95f, 0.9f, 0.78f, 22f),
        "Noir" to floatArrayOf(0.29f, 0.96f, 0.1f, 0f, -45f, 0.29f, 0.96f, 0.1f, 0f, -45f,
            0.29f, 0.96f, 0.1f, 0f, -45f, 0f, 0f, 0f, 1f, 0f),
        "Sepia" to floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
}

/** Everything that can be drawn as one colour matrix, so these sliders cost nothing per frame. */
internal fun colorMatrixFor(filter: Int, value: (Adjustment) -> Float): FloatArray {
    val m = ColorMatrix(EditorFilters[filter].second)
    val gain = 2f.pow(value(Adjustment.Exposure))
    m.postConcat(ColorMatrix(tone(gain, gain, gain, 0f)))
    val k = 1f + value(Adjustment.Contrast) * 0.5f
    val shift = 127.5f * (1 - k) + value(Adjustment.Brightness) * 80f
    m.postConcat(ColorMatrix(tone(k, k, k, shift)))
    m.postConcat(ColorMatrix().apply { setSaturation(1f + value(Adjustment.Saturation)) })
    val warm = value(Adjustment.Warmth) * 0.15f
    val tint = value(Adjustment.Tint) * 0.12f // positive is magenta, negative is green
    m.postConcat(ColorMatrix(tone(1f + warm + tint / 2, 1f - tint, 1f - warm + tint / 2, 0f)))
    return m.array.copyOf()
}

/** The adjustments that need real pixel work. */
internal data class Detail(
    val highlights: Float, val shadows: Float, val sharpness: Float,
    val blacks: Float, val whites: Float, val midtones: Float, val vibrance: Float = 0f
) {
    val isNeutral get() = highlights == 0f && shadows == 0f && sharpness == 0f &&
        blacks == 0f && whites == 0f && midtones == 0f && vibrance == 0f
}

/** Writes [source] with [d] applied into [out] (same size). Splits the rows over four coroutines. */
internal suspend fun applyDetail(source: IntArray, out: IntArray, w: Int, h: Int, d: Detail, step: Int) {
    val inLow = maxOf(0f, -d.blacks) * 60f
    val outLow = maxOf(0f, d.blacks) * 60f
    val inHigh = 255f - maxOf(0f, d.whites) * 60f
    val outHigh = 255f + minOf(0f, d.whites) * 60f
    val gamma = 2f.pow(-d.midtones)
    val levels = IntArray(256) {
        val t = ((it - inLow) / (inHigh - inLow)).coerceIn(0f, 1f)
        (outLow + t.pow(gamma) * (outHigh - outLow)).roundToInt()
    }
    val toneShift = IntArray(256) {
        val l = it / 255f
        val high = ((l - 0.35f) / 0.65f).coerceAtLeast(0f)
        val low = ((0.65f - l) / 0.65f).coerceAtLeast(0f)
        (d.highlights * 90f * high * (1f - high * 0.5f) + d.shadows * 90f * low * (1f - low * 0.5f)).roundToInt()
    }
    val amount = (d.sharpness * 160).toInt() // 256ths of the difference from the four neighbours
    val vib = (d.vibrance * 256).toInt() // 256ths; dull colours move most, vivid ones hardly at all

    coroutineScope {
        val chunk = (h + 3) / 4
        (0 until 4).map { part ->
            async(Dispatchers.Default) {
                for (y in part * chunk until minOf(h, (part + 1) * chunk)) {
                    val row = y * w
                    val up = maxOf(0, y - step) * w
                    val down = minOf(h - 1, y + step) * w
                    for (x in 0 until w) {
                        val c = source[row + x]
                        var r = levels[c shr 16 and 255]
                        var g = levels[c shr 8 and 255]
                        var b = levels[c and 255]
                        var add = toneShift[(r * 77 + g * 150 + b * 29) shr 8]
                        if (amount != 0) {
                            val n = source[up + x]
                            val s = source[down + x]
                            val e = source[row + minOf(w - 1, x + step)]
                            val o = source[row + maxOf(0, x - step)]
                            // Green carries most of the brightness, so it stands in for luminance
                            val edge = 4 * (c shr 8 and 255) - (n shr 8 and 255) - (s shr 8 and 255) -
                                (e shr 8 and 255) - (o shr 8 and 255)
                            add += edge * amount shr 9
                        }
                        r = (r + add).coerceIn(0, 255)
                        g = (g + add).coerceIn(0, 255)
                        b = (b + add).coerceIn(0, 255)
                        if (vib != 0) {
                            val top = maxOf(r, maxOf(g, b))
                            val low = minOf(r, minOf(g, b))
                            val sat = if (top == 0) 0 else (top - low) * 255 / top
                            val k = vib * (255 - sat) / 255
                            val gray = (r * 77 + g * 150 + b * 29) shr 8
                            r = (r + (((r - gray) * k) shr 8)).coerceIn(0, 255)
                            g = (g + (((g - gray) * k) shr 8)).coerceIn(0, 255)
                            b = (b + (((b - gray) * k) shr 8)).coerceIn(0, 255)
                        }
                        out[row + x] = (c and -0x1000000) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }.awaitAll()
    }
}

/** Sharpening radius that looks the same on the small preview and the full-size copy. */
internal fun sharpenStep(longEdge: Int) = (longEdge / 1280f).roundToInt().coerceAtLeast(1)

/** Rotate by quarter turns, then mirror, then (optionally) shrink so the long edge is at most [maxEdge]. */
internal fun orient(source: Bitmap, turns: Int, flip: Boolean, maxEdge: Int = Int.MAX_VALUE): Bitmap {
    val scale = minOf(1f, maxEdge.toFloat() / maxOf(source.width, source.height))
    val matrix = Matrix().apply {
        postRotate(turns * 90f)
        if (flip) postScale(-1f, 1f)
        postScale(scale, scale)
    }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}

/** How much a tilted picture must grow so its frame has no empty corners. */
internal fun straightenScale(degrees: Float, w: Int, h: Int): Float {
    val r = Math.toRadians(abs(degrees).toDouble())
    return (cos(r) + sin(r) * maxOf(w.toDouble() / h, h.toDouble() / w)).toFloat()
}

/** Turns a point (fractions of the frame) on the straightened picture back into the untilted one. */
internal fun unstraighten(p: Offset, degrees: Float, w: Int, h: Int): Offset {
    if (degrees == 0f) return p
    val r = Math.toRadians(-degrees.toDouble())
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    val grow = straightenScale(degrees, w, h)
    val x = (p.x - 0.5f) * w
    val y = (p.y - 0.5f) * h
    return Offset((x * c - y * s) / grow / w + 0.5f, (x * s + y * c) / grow / h + 0.5f)
}

/** Most the picture's edge is pushed out at full Tilt: 18% of the frame. */
internal const val KeystoneMax = 0.18f

/**
 * Where the four corners (top left, top right, bottom right, bottom left) of the picture go for horizontal tilt [h] and
 * vertical tilt [v], each -1..1, as fractions of the frame. The wider edge is pushed past the frame, so the frame is
 * always filled and no corner is left empty.
 */
internal fun keystoneQuad(h: Float, v: Float): FloatArray {
    val a = KeystoneMax * v
    val b = KeystoneMax * h
    val topX = maxOf(a, 0f)
    val bottomX = maxOf(-a, 0f)
    val leftY = maxOf(b, 0f)
    val rightY = maxOf(-b, 0f)
    return floatArrayOf(-topX, -leftY, 1f + topX, -rightY, 1f + bottomX, 1f + rightY, -bottomX, 1f + leftY)
}

/** The perspective matrix for a frame at [left], [top] of size [w] x [hgt]. */
internal fun keystoneMatrix(h: Float, v: Float, left: Float, top: Float, w: Float, hgt: Float): Matrix {
    val q = keystoneQuad(h, v)
    val src = floatArrayOf(left, top, left + w, top, left + w, top + hgt, left, top + hgt)
    val dst = FloatArray(8) { if (it % 2 == 0) left + q[it] * w else top + q[it] * hgt }
    return Matrix().also { it.setPolyToPoly(src, 0, dst, 0, 4) }
}

/** Turns a point (fractions of the frame) on the tilt-corrected picture back into the uncorrected one. */
internal fun unkeystone(p: Offset, h: Float, v: Float): Offset {
    if (h == 0f && v == 0f) return p
    val inverse = Matrix()
    if (!keystoneMatrix(h, v, 0f, 0f, 1f, 1f).invert(inverse)) return p
    val pts = floatArrayOf(p.x, p.y)
    inverse.mapPoints(pts)
    return Offset(pts[0], pts[1])
}

/** Keystone correction baked into a bitmap of unchanged size. */
private fun keystone(b: Bitmap, h: Float, v: Float): Bitmap {
    if (h == 0f && v == 0f) return b
    val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
    Canvas(out).apply {
        concat(keystoneMatrix(h, v, 0f, 0f, b.width.toFloat(), b.height.toFloat()))
        drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    return out
}

/** One grain pixel covers 1/1100 of the picture's long side, in the preview and in the saved file alike. */
internal const val GrainDivisor = 1100f
private var grainTile: Bitmap? = null

private fun grainBitmap(): Bitmap {
    grainTile?.let { return it }
    val size = 256
    val random = java.util.Random(7)
    val px = IntArray(size * size) {
        val g = random.nextInt(256)
        val alpha = abs(g - 128) * 2
        android.graphics.Color.argb(alpha, if (g >= 128) 255 else 0, if (g >= 128) 255 else 0, if (g >= 128) 255 else 0)
    }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).also { grainTile = it }
}

/** Film grain over the rectangle: speckles of light and dark, [amount] 0..1, each grain [pixel] px across. */
internal fun drawGrain(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, amount: Float, pixel: Float, keepTransparent: Boolean) {
    val shader = BitmapShader(grainBitmap(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    val scale = pixel.coerceAtLeast(0.6f)
    shader.setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(left, top) })
    val paint = Paint().apply {
        this.shader = shader
        isFilterBitmap = true
        alpha = (amount * 0.55f * 255).roundToInt().coerceIn(0, 255)
        if (keepTransparent) xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }
    canvas.drawRect(left, top, right, bottom, paint)
}

/** The same tilt as the on-screen preview, baked into a bitmap of unchanged size. */
private fun straighten(b: Bitmap, degrees: Float): Bitmap {
    if (degrees == 0f) return b
    val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
    val grow = straightenScale(degrees, b.width, b.height)
    Canvas(out).apply {
        rotate(degrees, b.width / 2f, b.height / 2f)
        scale(grow, grow, b.width / 2f, b.height / 2f)
        drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    return out
}

/** Width / height the crop box must keep, or null for a free box. It follows the photo's orientation. */
internal fun lockRatio(aspect: String, w: Int, h: Int): Float? {
    val long = when (aspect) {
        "1:1" -> 1f
        "4:5" -> 5f / 4
        "3:4" -> 4f / 3
        "16:9" -> 16f / 9
        "Original" -> return w.toFloat() / h
        else -> return null
    }
    return if (h > w) 1f / long else long
}

/** Largest centred box (fractions of the image) for the ratio. */
internal fun fitRect(ratio: Float?, w: Int, h: Int): Rect {
    if (ratio == null) return FullCrop
    val wf = minOf(1f, h * ratio / w)
    val hf = minOf(1f, w / ratio / h)
    val x = (1f - wf) / 2
    val y = (1f - hf) / 2
    return Rect(x, y, x + wf, y + hf)
}

internal fun shownRect(box: Size, w: Float, h: Float): Rect {
    val s = minOf(box.width / w, box.height / h)
    val l = (box.width - w * s) / 2
    val t = (box.height - h * s) / 2
    return Rect(l, t, l + w * s, t + h * s)
}

/** Drags one corner; [ratioN] is the locked ratio in fraction space. */
internal fun resize(r: Rect, corner: Int, p: Offset, ratioN: Float?): Rect {
    val ax = if (corner % 2 == 0) r.right else r.left
    val ay = if (corner < 2) r.bottom else r.top
    val x = p.x.coerceIn(0f, 1f)
    val y = p.y.coerceIn(0f, 1f)
    var w = abs(x - ax).coerceAtLeast(0.08f)
    var h = abs(y - ay).coerceAtLeast(0.08f)
    if (ratioN != null) {
        val maxW = if (x < ax) ax else 1f - ax
        val maxH = if (y < ay) ay else 1f - ay
        w = minOf(w, maxW, maxH * ratioN)
        h = w / ratioN
    }
    val left = if (x < ax) ax - w else ax
    val top = if (y < ay) ay - h else ay
    return Rect(left, top, left + w, top + h)
}

internal fun cropTo(b: Bitmap, r: Rect): Bitmap {
    val x = (r.left * b.width).roundToInt().coerceIn(0, b.width - 1)
    val y = (r.top * b.height).roundToInt().coerceIn(0, b.height - 1)
    val w = (r.width * b.width).roundToInt().coerceIn(1, b.width - x)
    val h = (r.height * b.height).roundToInt().coerceIn(1, b.height - y)
    return Bitmap.createBitmap(b, x, y, w, h)
}

/** One brush stroke. Points are fractions (0..1) of the original, unrotated photo. [kind]: pen, pixelate or blur. */
internal data class Mark(
    val id: Int, val kind: String, val color: Int, val size: Float, val points: List<Offset>,
    val visible: Boolean = true
)

internal fun penWidth(unit: Float, size: Float) = unit * (0.004f + 0.016f * size)
internal fun privacyRadius(unit: Float, size: Float) = unit * (0.015f + 0.05f * size)

/** The eraser removes every visible stroke it touches. */
internal fun erase(marks: List<Mark>, path: List<Offset>, size: Float): List<Mark> {
    val reach = 0.02f + size * 0.05f
    return marks.filterNot { m -> m.visible && m.points.any { p -> path.any { (it - p).getDistance() < reach } } }
}

/** Turns a point on the rotated and flipped preview back into original-photo coordinates. */
internal fun toSource(p: Offset, turns: Int, flip: Boolean): Offset {
    var x = if (flip) 1f - p.x else p.x
    var y = p.y
    repeat(turns % 4) {
        val nx = y
        y = 1f - x
        x = nx
    }
    return Offset(x, y)
}

internal fun applyMarks(source: Bitmap, marks: List<Mark>): Bitmap {
    if (marks.none { it.visible }) return source
    val out = source.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    val unit = minOf(out.width, out.height).toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    for (mark in marks) {
        if (!mark.visible) continue
        val points = mark.points.map { Offset(it.x * out.width, it.y * out.height) }
        if (mark.kind == "pen" || mark.kind == "highlight") {
            val marker = mark.kind == "highlight"
            paint.color = mark.color
            if (marker) paint.alpha = 100
            paint.strokeWidth = penWidth(unit, mark.size) * (if (marker) 3f else 1f)
            val path = Path()
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            canvas.drawPath(path, paint)
        } else {
            val radius = privacyRadius(unit, mark.size).toInt().coerceAtLeast(8)
            var last: Offset? = null
            for (p in points) {
                if (last != null && (p - last).getDistance() < radius / 2f) continue
                last = p
                obscure(out, p.x.toInt(), p.y.toInt(), radius, smooth = mark.kind == "blur")
            }
        }
    }
    return out
}

/** Covers a square around the point so text and faces cannot be read: flat blocks (pixelate) or a soft smear (blur). */
private fun obscure(b: Bitmap, cx: Int, cy: Int, r: Int, smooth: Boolean) {
    val x = (cx - r).coerceIn(0, b.width - 1)
    val y = (cy - r).coerceIn(0, b.height - 1)
    val w = minOf(2 * r, b.width - x)
    val h = minOf(2 * r, b.height - y)
    if (w < 2 || h < 2) return
    val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, x, y, w, h), maxOf(1, w / 12), maxOf(1, h / 12), true)
    Canvas(b).drawBitmap(Bitmap.createScaledBitmap(small, w, h, smooth), x.toFloat(), y.toFloat(), null)
}

/**
 * A text overlay or watermark. [x] and [y] are the centre as fractions of the finished (cropped) picture, so the text
 * stays upright whatever is rotated or cropped; [size] is 0..1.
 */
internal data class TextLayer(
    val id: Int, val text: String, val color: Int, val size: Float, val x: Float, val y: Float, val visible: Boolean = true
)

internal fun textPx(unit: Float, size: Float) = unit * (0.03f + 0.12f * size)

private fun textPaint(unit: Float, t: TextLayer) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textAlign = Paint.Align.CENTER
    typeface = Typeface.DEFAULT_BOLD
    textSize = textPx(unit, t.size)
    color = t.color
    setShadowLayer(unit * 0.006f, 0f, unit * 0.003f, 0x99000000.toInt()) // keeps light text readable on bright photos
}

/** Draws the visible texts into the box ([left], [top], [w], [h]). The same code draws the preview and the saved file. */
internal fun drawTexts(canvas: Canvas, texts: List<TextLayer>, left: Float, top: Float, w: Float, h: Float) {
    val unit = minOf(w, h)
    for (t in texts) {
        if (!t.visible || t.text.isBlank()) continue
        val paint = textPaint(unit, t)
        val lines = t.text.split('\n')
        val lineHeight = paint.textSize * 1.15f
        val metrics = paint.fontMetrics
        var y = top + t.y * h - lineHeight * (lines.size - 1) / 2f - (metrics.ascent + metrics.descent) / 2f
        for (line in lines) {
            canvas.drawText(line, left + t.x * w, y, paint)
            y += lineHeight
        }
    }
}

/** Where a text sits inside the box, for touch tests and the selection frame. */
internal fun textBounds(t: TextLayer, left: Float, top: Float, w: Float, h: Float): RectF {
    val unit = minOf(w, h)
    val paint = textPaint(unit, t)
    val lines = t.text.split('\n')
    val width = lines.maxOf { paint.measureText(it) }.coerceAtLeast(paint.textSize)
    val height = paint.textSize * 1.15f * lines.size
    val cx = left + t.x * w
    val cy = top + t.y * h
    return RectF(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2)
}

internal const val VignetteStart = 0.45f
internal const val VignetteMaxAlpha = 0.85f

/** Renders the result at the size of [source] and writes it to Pictures/JustAGallery. */
internal suspend fun saveEdit(context: Context, source: Bitmap, state: EditState, png: Boolean, from: Uri) {
    val oriented = orient(applyMarks(source, state.marks), state.turns, state.flip)
    val corrected = keystone(oriented, state.value(Adjustment.TiltH), state.value(Adjustment.TiltV))
    val cropped = cropTo(straighten(corrected, state.straighten), state.crop)
    val detail = state.detail()
    val input = if (detail.isNeutral) cropped else {
        val w = cropped.width
        val h = cropped.height
        val pixels = IntArray(w * h).also { cropped.getPixels(it, 0, w, 0, 0, w, h) }
        val result = IntArray(w * h)
        applyDetail(pixels, result, w, h, detail, sharpenStep(maxOf(oriented.width, oriented.height)))
        Bitmap.createBitmap(result, w, h, Bitmap.Config.ARGB_8888)
    }
    val out = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
    val paint = Paint().apply {
        colorFilter = ColorMatrixColorFilter(colorMatrixFor(state.filter) { state.value(it) })
    }
    val canvas = Canvas(out)
    if (!png) canvas.drawColor(android.graphics.Color.WHITE)
    canvas.drawBitmap(input, 0f, 0f, paint)
    val vignette = state.value(Adjustment.Vignette)
    if (vignette > 0f) {
        val edge = android.graphics.Color.argb((vignette * VignetteMaxAlpha * 255).roundToInt(), 0, 0, 0)
        val shade = Paint().apply {
            shader = RadialGradient(out.width / 2f, out.height / 2f, hypot(out.width / 2f, out.height / 2f),
                intArrayOf(0, 0, edge), floatArrayOf(0f, VignetteStart, 1f), Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) // leaves transparent PNG areas alone
        }
        canvas.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), shade)
    }
    val grain = state.value(Adjustment.Grain)
    if (grain > 0f) drawGrain(canvas, 0f, 0f, out.width.toFloat(), out.height.toFloat(), grain,
        maxOf(oriented.width, oriented.height) / GrainDivisor, true)
    drawTexts(canvas, state.texts, 0f, 0f, out.width.toFloat(), out.height.toFloat())

    val values = ContentValues().apply {
        put("_display_name", "Edited_${System.currentTimeMillis()}.${if (png) "png" else "jpg"}")
        put("mime_type", if (png) "image/png" else "image/jpeg")
        if (Build.VERSION.SDK_INT >= 29) {
            put("relative_path", "Pictures/JustAGallery")
            put("is_pending", 1)
        }
    }
    val resolver = context.contentResolver
    val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
    try {
        checkNotNull(resolver.openOutputStream(uri)).use {
            check(out.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it))
        }
        if (!png) copyPhotoDetails(context, from, uri) // before publishing, so the date is indexed
        if (Build.VERSION.SDK_INT >= 29)
            resolver.update(uri, ContentValues().apply { put("is_pending", 0) }, null, null)
    } catch (e: Throwable) {
        resolver.delete(uri, null, null)
        throw e
    }
}

/** Date, camera and location tags. Size and orientation are left out: the edit has its own. */
private val KeptTags = listOf(
    ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
    ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FLASH,
    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
    ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
    ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP
)

/** A failure here never loses the saved copy; it only goes without the tags. */
private fun copyPhotoDetails(context: Context, from: Uri, to: Uri) {
    runCatching {
        val source = context.contentResolver.openInputStream(originalUri(context, from))?.use { ExifInterface(it) }
            ?: return
        context.contentResolver.openFileDescriptor(to, "rw")?.use { file ->
            val copy = ExifInterface(file.fileDescriptor)
            KeptTags.forEach { tag -> source.getAttribute(tag)?.let { copy.setAttribute(tag, it) } }
            copy.saveAttributes()
        }
    }
}

/** Reads the brightness spread of the photo and returns gentle slider values that open it up. */
internal fun autoEnhance(b: Bitmap): Map<Adjustment, Float> {
    val w = b.width
    val pixels = IntArray(w * b.height).also { b.getPixels(it, 0, w, 0, 0, w, b.height) }
    val histogram = IntArray(256)
    var count = 0
    var total = 0L
    for (i in pixels.indices step 7) {
        val c = pixels[i]
        val l = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8
        histogram[l]++
        total += l
        count++
    }
    if (count == 0) return emptyMap()
    // The level below which the given share of the picture falls
    fun level(share: Float): Int {
        var seen = 0
        for (l in 0..255) {
            seen += histogram[l]
            if (seen >= count * share) return l
        }
        return 255
    }
    val mean = total / count / 255f
    return mapOf(
        Adjustment.Blacks to -(level(0.005f) / 60f).coerceAtMost(0.6f),
        Adjustment.Whites to ((255 - level(0.995f)) / 60f).coerceAtMost(0.6f),
        Adjustment.Midtones to (0.45f - mean).coerceIn(-0.2f, 0.3f),
        Adjustment.Saturation to 0.1f,
        Adjustment.Sharpness to 0.15f
    )
}
