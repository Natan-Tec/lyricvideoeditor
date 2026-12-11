package com.pixelshell.lve

import com.pixelshell.lve.core.Line
import org.json.JSONArray
import org.json.JSONObject

data class Style(
    val font: String = "Sans", val size: Float = 8f, val color: Int = 0xFFFFFFFF.toInt(),
    val hiColor: Int = 0xFFFFD84D.toInt(), val bg1: Int = 0xFF1B1B3A.toInt(), val bg2: Int = 0xFF0B0B14.toInt(),
    val outline: Float = 0.9f, val posY: Float = 50f, val dim: Float = 35f,
    val upper: Boolean = false, val karaoke: Boolean = true, val showNext: Boolean = true,
    val animIn: String = "Fade", val animOut: String = "Fade",
)

data class Project(
    val title: String = "", val lyrics: String = "", val lines: List<Line> = emptyList(),
    val style: Style = Style(), val audio: String? = null, val audioName: String = "",
    val image: String? = null, val aspect: String = "16:9", val res: Int = 720, val fps: Int = 30,
) {
    fun size(r: Int = res): Pair<Int, Int> {
        val long = Math.round(r * 16f / 9 / 2) * 2
        return when (aspect) { "9:16" -> r to long; "1:1" -> r to r; else -> long to r }
    }

    fun toJson(): String = JSONObject().apply {
        put("title", title); put("lyrics", lyrics); put("aspect", aspect); put("res", res); put("fps", fps)
        put("audio", audio); put("audioName", audioName); put("image", image)
        put("starts", JSONArray().also { a -> lines.forEach { a.put(it.start?.toDouble() ?: JSONObject.NULL) } })
        with(style) {
            put("font", font); put("size", size.toDouble()); put("color", color); put("hiColor", hiColor)
            put("bg1", bg1); put("bg2", bg2); put("outline", outline.toDouble()); put("posY", posY.toDouble())
            put("dim", dim.toDouble()); put("upper", upper); put("karaoke", karaoke); put("showNext", showNext)
            put("animIn", animIn); put("animOut", animOut)
        }
    }.toString()

    companion object {
        fun fromJson(s: String): Project {
            val o = JSONObject(s)
            val d = Style()
            fun f(k: String, v: Float) = o.optDouble(k, v.toDouble()).toFloat()
            val starts = o.optJSONArray("starts")
            val lyrics = o.optString("lyrics")
            val old = List(starts?.length() ?: 0) { i ->
                Line("", if (starts!!.isNull(i)) null else starts.getDouble(i).toFloat())
            }
            return Project(
                o.optString("title"), lyrics, com.pixelshell.lve.core.Timeline.parseLyrics(lyrics, old),
                Style(o.optString("font", d.font), f("size", d.size), o.optInt("color", d.color),
                    o.optInt("hiColor", d.hiColor), o.optInt("bg1", d.bg1), o.optInt("bg2", d.bg2),
                    f("outline", d.outline), f("posY", d.posY), f("dim", d.dim),
                    o.optBoolean("upper", d.upper), o.optBoolean("karaoke", d.karaoke),
                    o.optBoolean("showNext", d.showNext), o.optString("animIn", d.animIn), o.optString("animOut", d.animOut)),
                o.optString("audio").ifEmpty { null }, o.optString("audioName"), o.optString("image").ifEmpty { null },
                o.optString("aspect", "16:9"), o.optInt("res", 720), o.optInt("fps", 30),
            )
        }
    }
}
