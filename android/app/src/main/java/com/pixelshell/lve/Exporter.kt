package com.pixelshell.lve

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.*
import android.opengl.*
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.pixelshell.lve.core.Timeline
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil

private const val TIMEOUT = 10_000L

/** Exporta MP4 (H.264 + AAC) mais rápido que tempo real, quadro a quadro. */
object Exporter {
    fun export(ctx: Context, p: Project, image: Bitmap?, duration: Float, alive: () -> Boolean, progress: (Float) -> Unit): String {
        val (w, h) = p.size()
        val tmp = File(ctx.cacheDir, "export.mp4")
        val aac = File(ctx.cacheDir, "audio.m4a")
        try {
            p.audio?.let { transcode(it, aac.path, alive) }
            video(p, image, duration, w, h, tmp.path, if (p.audio != null) aac.path else null, alive, progress)
            return publish(ctx, tmp, (p.title.ifBlank { "lyric-video" }).replace(Regex("[^\\p{L}\\p{N} _-]"), "") + "-${p.res}p.mp4")
        } finally {
            tmp.delete(); aac.delete()
        }
    }

    private fun publish(ctx: Context, file: File, name: String): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/LyricVideoEditor")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Sem acesso à galeria")
            ctx.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            return "Movies/LyricVideoEditor/$name"
        }
        val out = File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), name)
        file.copyTo(out, overwrite = true)
        return out.path
    }

    private fun audioTrack(ex: MediaExtractor): Int =
        (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
            ?: error("O arquivo não tem áudio")

    /** Qualquer áudio suportado pelo aparelho -> AAC em .m4a. */
    private fun transcode(input: String, output: String, alive: () -> Boolean) {
        val ex = MediaExtractor().apply { setDataSource(input) }
        val track = audioTrack(ex)
        ex.selectTrack(track)
        val inFormat = ex.getTrackFormat(track)
        val mime = inFormat.getString(MediaFormat.KEY_MIME)!!
        val dec = if (mime == "audio/raw") null else MediaCodec.createDecoderByType(mime).apply { configure(inFormat, null, null, 0); start() }
        val mux = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var enc: MediaCodec? = null
        var rate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var out = -1
        var bytes = 0L
        val info = MediaCodec.BufferInfo()

        fun drain(end: Boolean) {
            val e = enc ?: return
            while (true) {
                val i = e.dequeueOutputBuffer(info, if (end) TIMEOUT else 0)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { out = mux.addTrack(e.outputFormat); mux.start() }
                else if (i >= 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) mux.writeSampleData(out, e.getOutputBuffer(i)!!, info)
                    e.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (!end) return
            }
        }
        fun feed(pcm: ByteBuffer?, end: Boolean) {
            val e = enc ?: MediaCodec.createEncoderByType("audio/mp4a-latm").also {
                val f = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, channels)
                f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                f.setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                it.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); it.start(); enc = it
            }
            var sent = false
            while (!sent) {
                check(alive()) { "Cancelado" }
                val i = e.dequeueInputBuffer(TIMEOUT)
                if (i >= 0) {
                    val buf = e.getInputBuffer(i)!!
                    buf.clear()
                    var n = 0
                    if (pcm != null) {
                        n = minOf(buf.remaining(), pcm.remaining())
                        val slice = pcm.duplicate(); slice.limit(slice.position() + n)
                        buf.put(slice); pcm.position(pcm.position() + n)
                    }
                    val last = end && (pcm == null || !pcm.hasRemaining())
                    e.queueInputBuffer(i, 0, n, bytes * 1_000_000 / (rate * channels * 2),
                        if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    bytes += n
                    sent = pcm == null || !pcm.hasRemaining()
                }
                drain(false)
            }
        }

        if (dec == null) {
            val buf = ByteBuffer.allocate(1 shl 18)
            while (true) {
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                buf.position(0).limit(n)
                feed(buf, false)
                ex.advance()
            }
        } else {
            var inputDone = false
            while (true) {
                check(alive()) { "Cancelado" }
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(TIMEOUT)
                    if (i >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, TIMEOUT)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = dec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = dec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.size > 0) {
                        val b = dec.getOutputBuffer(o)!!
                        b.position(info.offset).limit(info.offset + info.size)
                        // copia os dados antes que drain() reutilize "info"
                        val copy = ByteBuffer.allocate(info.size).put(b); copy.flip()
                        feed(copy, false)
                    }
                    dec.releaseOutputBuffer(o, false)
                    if (end) break
                }
            }
        }
        feed(null, true)
        drain(true)
        dec?.stop(); dec?.release(); enc?.stop(); enc?.release(); mux.stop(); mux.release(); ex.release()
    }

    private fun video(p: Project, image: Bitmap?, duration: Float, w: Int, h: Int, output: String, audio: String?,
                      alive: () -> Boolean, progress: (Float) -> Unit) {
        val format = MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, mapOf(360 to 1_200_000, 480 to 2_000_000, 720 to 4_000_000, 1080 to 8_000_000)[p.res] ?: 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, p.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val enc = MediaCodec.createEncoderByType("video/avc")
        enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val gl = GlSurface(enc.createInputSurface(), w, h)
        enc.start()
        val mux = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val ex = audio?.let { path -> MediaExtractor().apply { setDataSource(path); selectTrack(audioTrack(this)) } }
        var vt = -1
        var at = -1
        val info = MediaCodec.BufferInfo()
        fun drain(end: Boolean) {
            while (true) {
                val i = enc.dequeueOutputBuffer(info, if (end) TIMEOUT else 0)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    vt = mux.addTrack(enc.outputFormat)
                    if (ex != null) at = mux.addTrack(ex.getTrackFormat(audioTrack(ex)))
                    mux.start()
                } else if (i >= 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) mux.writeSampleData(vt, enc.getOutputBuffer(i)!!, info)
                    enc.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (!end) return
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val renderer = Renderer(p, Timeline.build(p.lines, duration), image)
        val frames = ceil(duration * p.fps).toInt()
        for (f in 0 until frames) {
            check(alive()) { "Cancelado" }
            renderer.draw(canvas, w, h, f.toFloat() / p.fps)
            drain(false)
            gl.frame(bmp, f * 1_000_000_000L / p.fps)
            if (f % 10 == 0) progress(f.toFloat() / frames)
        }
        enc.signalEndOfInputStream()
        drain(true)
        if (ex != null) {
            val buf = ByteBuffer.allocate(1 shl 18)
            while (true) {
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                info.set(0, n, ex.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                mux.writeSampleData(at, buf, info)
                ex.advance()
            }
            ex.release()
        }
        enc.stop(); enc.release(); gl.release(); mux.stop(); mux.release(); bmp.recycle()
    }
}

/** Envia um Bitmap ao codificador via OpenGL, com o tempo exato de cada quadro. */
private class GlSurface(private val surface: android.view.Surface, w: Int, h: Int) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: EGLContext
    private val egl: EGLSurface
    private val quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        // x, y, u, v
        put(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f))
    }
    private var ready = false

    init {
        val v = IntArray(2)
        EGL14.eglInitialize(display, v, 0, v, 1)
        val configs = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE),
            0, configs, 0, 1, IntArray(1), 0)
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        egl = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, egl, egl, context)
        val program = GLES20.glCreateProgram()
        fun shader(type: Int, src: String) {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src); GLES20.glCompileShader(s); GLES20.glAttachShader(program, s)
        }
        shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 p;attribute vec2 t;varying vec2 v;void main(){v=t;gl_Position=vec4(p,0.,1.);}")
        shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float;varying vec2 v;uniform sampler2D s;void main(){gl_FragColor=texture2D(s,v);}")
        GLES20.glLinkProgram(program); GLES20.glUseProgram(program)
        for ((name, offset) in listOf("p" to 0, "t" to 2)) {
            val loc = GLES20.glGetAttribLocation(program, name)
            quad.position(offset)
            GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(loc)
        }
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
        for ((k, value) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, value)
        GLES20.glViewport(0, 0, w, h)
    }

    fun frame(bmp: Bitmap, timeNs: Long) {
        if (!ready) { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0); ready = true }
        else GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, egl, timeNs)
        EGL14.eglSwapBuffers(display, egl)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, egl); EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display); surface.release()
    }
}
