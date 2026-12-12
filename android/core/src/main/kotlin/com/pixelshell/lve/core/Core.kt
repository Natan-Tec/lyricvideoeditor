package com.pixelshell.lve.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Estado de um instante da animação (mesmas unidades da versão web). */
data class Pose(val x: Float = 0f, val y: Float = 0f, val sc: Float = 100f, val rot: Float = 0f, val op: Float = 100f)

enum class Ease { OUT, IN, BACK, BOUNCE;
    fun apply(v: Float): Float {
        var p = v.coerceIn(0f, 1f)
        return when (this) {
            OUT -> 1 - (1 - p).pow(3)
            IN -> p * p * p
            BACK -> 1 + 2.70158f * (p - 1).pow(3) + 1.70158f * (p - 1).pow(2)
            BOUNCE -> {
                val n = 7.5625f; val d = 2.75f
                if (p < 1 / d) n * p * p
                else if (p < 2 / d) { p -= 1.5f / d; n * p * p + .75f }
                else if (p < 2.5f / d) { p -= 2.25f / d; n * p * p + .9375f }
                else { p -= 2.625f / d; n * p * p + .984375f }
            }
        }
    }
}

/** [away] é a pose fora de cena: de onde o texto entra ou para onde ele sai. */
data class Anim(val name: String, val away: Pose, val ease: Ease = Ease.OUT) {
    fun enter(p: Float) = mix(away, Pose(), ease.apply(p))
    fun exit(p: Float) = mix(Pose(), away, Ease.IN.apply(p))
    private fun mix(a: Pose, b: Pose, u: Float) = Pose(
        a.x + (b.x - a.x) * u, a.y + (b.y - a.y) * u, a.sc + (b.sc - a.sc) * u,
        a.rot + (b.rot - a.rot) * u, a.op + (b.op - a.op) * u)
}

val ANIMS = listOf(
    Anim("Fade", Pose(op = 0f)),
    Anim("Subir", Pose(y = 14f, op = 0f)),
    Anim("Descer", Pose(y = -14f, op = 0f)),
    Anim("Esquerda", Pose(x = -35f, op = 0f)),
    Anim("Direita", Pose(x = 35f, op = 0f)),
    Anim("Zoom", Pose(sc = 40f, op = 0f)),
    Anim("Elástico", Pose(sc = 30f, op = 0f), Ease.BACK),
    Anim("Quicar", Pose(y = -35f, op = 0f), Ease.BOUNCE),
    Anim("Giro", Pose(rot = -25f, sc = 60f, op = 0f)),
    Anim("Nenhuma", Pose()),
)
fun anim(name: String) = ANIMS.firstOrNull { it.name == name } ?: ANIMS[0]

data class Line(val text: String, val start: Float? = null)
data class Timed(val index: Int, val text: String, val start: Float, val end: Float, val next: String)

object Timeline {
    private val TAG = Regex("""^\[[^\]]*]$""")

    /** Refaz as linhas a partir da letra, mantendo os tempos já marcados pela posição. */
    fun parseLyrics(lyrics: String, old: List<Line>): List<Line> =
        lyrics.split('\n').map { it.trim() }.filter { it.isNotEmpty() && !TAG.matches(it) }
            .mapIndexed { i, t -> Line(t, old.getOrNull(i)?.start) }

    fun build(lines: List<Line>, duration: Float, maxDur: Float = 12f): List<Timed> {
        val s = lines.indices.filter { lines[it].start != null }.sortedBy { lines[it].start }
        return s.mapIndexed { k, i ->
            val start = lines[i].start!!
            val limit = s.getOrNull(k + 1)?.let { lines[it].start!! } ?: duration
            val end = max(min(start + maxDur, limit), start + 0.05f)
            Timed(i, lines[i].text, start, end, lines.getOrNull(i + 1)?.text ?: "")
        }
    }

    fun format(t: Float): String {
        val c = (max(t, 0f) * 100).roundToInt()
        return "%d:%02d.%02d".format(c / 6000, c / 100 % 60, c % 100)
    }
}

object Lrc {
    private val TIME = Regex("""^\[(\d+):(\d+(?:[.,]\d+)?)]\s*""")
    private val META = Regex("""^\[[a-zA-Z]+:.*]$""")

    fun parse(text: String): List<Line> {
        val timed = mutableListOf<Line>()
        val plain = mutableListOf<Line>()
        for (raw in text.removePrefix("﻿").lines()) {
            var l = raw.trim()
            if (l.isEmpty() || META.matches(l)) continue
            val times = mutableListOf<Float>()
            while (true) {
                val m = TIME.find(l) ?: break
                times += m.groupValues[1].toInt() * 60 + m.groupValues[2].replace(',', '.').toFloat()
                l = l.substring(m.value.length)
            }
            l = l.trim()
            if (l.isEmpty()) continue
            if (times.isEmpty()) plain += Line(l) else times.forEach { timed += Line(l, it) }
        }
        return if (timed.isEmpty()) plain else timed.sortedBy { it.start }
    }
}
