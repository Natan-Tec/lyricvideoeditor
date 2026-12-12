package com.pixelshell.lve

import android.graphics.*
import com.pixelshell.lve.core.Pose
import com.pixelshell.lve.core.Timed
import com.pixelshell.lve.core.anim
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

val FONTS = mapOf(
    "Sans" to Typeface.SANS_SERIF, "Condensada" to Typeface.create("sans-serif-condensed", Typeface.NORMAL),
    "Serifada" to Typeface.SERIF, "Mono" to Typeface.MONOSPACE,
    "Manuscrita" to Typeface.create("cursive", Typeface.NORMAL),
)

/** Desenha um quadro. Usado tanto no preview quanto na exportação. */
class Renderer(private val p: Project, private val lines: List<Timed>, private val image: Bitmap?) {
    private val s = p.style
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val face = Typeface.create(FONTS[s.font] ?: Typeface.SANS_SERIF, Typeface.BOLD)

    fun draw(c: Canvas, w: Int, h: Int, t: Float) {
        val u = min(w, h) / 100f
        paint.reset(); paint.isAntiAlias = true; paint.isFilterBitmap = true
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), s.bg1, s.bg2, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        if (image != null) {
            val k = max(w.toFloat() / image.width, h.toFloat() / image.height)
            val dw = image.width * k; val dh = image.height * k
            c.drawBitmap(image, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), paint)
            c.drawColor(Color.argb((s.dim * 2.55f).toInt(), 0, 0, 0))
        }
        val first = lines.firstOrNull()?.start
        if (p.title.isNotBlank() && (first == null || t < first)) {
            text(c, w, h, u, p.title, t, first ?: 1e6f, "", null)
        }
        val cur = lines.firstOrNull { t >= it.start && t < it.end }
        if (cur != null) {
            val span = min((cur.end - cur.start) * 0.95f, max(1.5f, cur.text.length * 0.25f))
            text(c, w, h, u, cur.text, t - cur.start, cur.end - cur.start, cur.next,
                if (s.karaoke) ((t - cur.start) / span).coerceIn(0f, 1f) else null)
        } else {
            val next = lines.firstOrNull { it.start > t } ?: return
            if (next.start - t <= 3f) {
                val n = ceil(next.start - t).toInt()
                paint.color = s.hiColor
                for (i in 0..2) {
                    paint.alpha = if (i < n) 255 else 45
                    c.drawCircle(w / 2f + (i - 1) * u * 5.5f, h * 0.88f, u * 1.6f, paint)
                }
            }
        }
    }

    private fun wrap(text: String, maxW: Float): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            val test = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(test) > maxW && line.isNotEmpty()) { out += line; line = word } else line = test
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun text(c: Canvas, w: Int, h: Int, u: Float, raw: String, tl: Float, d: Float, next: String, kp: Float?) {
        val dIn = min(0.5f, d / 2); val dOut = min(0.4f, d / 2)
        val pi = (tl / dIn).coerceIn(0f, 1f)
        val po = ((tl - (d - dOut)) / dOut).coerceIn(0f, 1f)
        val a = anim(s.animIn).enter(pi)
        val b = if (po > 0) anim(s.animOut).exit(po) else Pose()
        val sc = max(0f, a.sc * b.sc / 10000f)
        val op = (a.op * b.op / 10000f).coerceIn(0f, 1f)
        if (sc <= 0f || op <= 0f) return
        paint.typeface = face; paint.textSize = s.size * u; paint.textAlign = Paint.Align.LEFT
        val lines = wrap(if (s.upper) raw.uppercase() else raw, w * 0.86f)
        val lh = paint.textSize * 1.2f
        val total = lines.size * lh
        val chars = lines.sumOf { it.length }.coerceAtLeast(1)
        var filled = (kp ?: 0f) * chars
        c.save()
        c.translate(w / 2f + (a.x + b.x) * w / 100, h * s.posY / 100 + (a.y + b.y) * h / 100)
        c.rotate(a.rot + b.rot)
        c.scale(sc, sc)
        lines.forEachIndexed { i, line ->
            val width = paint.measureText(line)
            val x = -width / 2
            val y = -total / 2 + lh * (i + .5f) + paint.textSize * 0.35f
            line(c, line, x, y, s.color, op, u)
            if (filled > 0) {
                val n = min(filled, line.length.toFloat())
                val k = n.toInt()
                var fw = paint.measureText(line, 0, k)
                if (k < line.length) fw += (n - k) * paint.measureText(line, k, k + 1)
                c.save()
                c.clipRect(x - 4, y - lh, x + fw, y + lh / 2)
                paint.style = Paint.Style.FILL; paint.color = s.hiColor; paint.alpha = (op * 255).toInt()
                c.drawText(line, x, y, paint)
                c.restore()
                filled -= line.length
            }
        }
        c.restore()
        if (next.isNotEmpty() && s.showNext) {
            paint.textSize = s.size * u * 0.6f
            var y = h * s.posY / 100 + total / 2 + paint.textSize * 1.4f
            for (line in wrap(if (s.upper) next.uppercase() else next, w * 0.86f)) {
                line(c, line, (w - paint.measureText(line)) / 2, y, s.color, 0.45f * (1 - po), u * 0.6f)
                y += paint.textSize * 1.2f
            }
        }
    }

    private fun line(c: Canvas, text: String, x: Float, y: Float, color: Int, op: Float, u: Float) {
        val alpha = (op * 255).toInt()
        if (s.outline > 0) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = s.outline * u * 2
            paint.strokeJoin = Paint.Join.ROUND; paint.color = Color.BLACK; paint.alpha = alpha
            c.drawText(text, x, y, paint)
        }
        paint.style = Paint.Style.FILL; paint.color = color; paint.alpha = alpha
        c.drawText(text, x, y, paint)
    }
}
