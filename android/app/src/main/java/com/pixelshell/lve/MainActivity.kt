package com.pixelshell.lve

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelshell.lve.core.*
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.max

private val Violet = Color(0xFF8B6CFF)
private val Pink = Color(0xFFFF4F9A)
private val Muted = Color(0xFF9494B0)
private val Panel = Color(0xFF191926)
private val Theme = darkColorScheme(primary = Violet, secondary = Pink, onPrimary = Color.White,
    background = Color(0xFF0E0E16), surface = Color(0xFF0E0E16), surfaceVariant = Panel,
    surfaceContainer = Panel, secondaryContainer = Color(0xFF2D2652))

class Editor(private val activity: ComponentActivity) {
    private val prefs = activity.getSharedPreferences("lve", 0)
    var project by mutableStateOf(runCatching { Project.fromJson(prefs.getString("project", "{}")!!) }.getOrDefault(Project()))
        private set
    var time by mutableFloatStateOf(0f)
    var playing by mutableStateOf(false)
        private set
    var selected by mutableIntStateOf(0)
    var image by mutableStateOf<Bitmap?>(null)
        private set
    var audioLength by mutableFloatStateOf(0f)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set
    var message by mutableStateOf("")
    private var player: MediaPlayer? = null
    @Volatile private var cancelled = false

    init { loadImage(); loadAudio() }

    val duration: Float
        get() = if (audioLength > 0) audioLength
        else max(10f, (project.lines.mapNotNull { it.start }.maxOrNull() ?: 0f) + 7f)

    fun update(p: Project) { project = p; prefs.edit().putString("project", p.toJson()).apply() }
    fun style(s: Style) = update(project.copy(style = s))
    fun lyrics(text: String) {
        update(project.copy(lyrics = text, lines = Timeline.parseLyrics(text, project.lines)))
        selected = selected.coerceIn(0, max(0, project.lines.size - 1))
    }

    private fun setStart(i: Int, value: Float?) =
        update(project.copy(lines = project.lines.mapIndexed { k, l -> if (k == i) l.copy(start = value) else l }))
    fun mark() {
        if (selected !in project.lines.indices) return
        setStart(selected, max(0f, time - 0.2f))
        if (selected < project.lines.lastIndex) selected++
    }
    fun undo() {
        val i = if (project.lines.getOrNull(selected)?.start != null) selected else selected - 1
        if (i < 0) return
        setStart(i, null); selected = i
    }
    fun nudge(delta: Float) {
        val start = project.lines.getOrNull(selected)?.start ?: return
        setStart(selected, max(0f, start + delta)); seek(start + delta)
    }
    fun clearTimes() { update(project.copy(lines = project.lines.map { it.copy(start = null) })); selected = 0; seek(0f) }

    fun toggle() { if (playing) pause() else play() }
    private fun play() {
        if (time >= duration - 0.05f) seek(0f)
        player?.start(); playing = true
    }
    fun pause() { if (playing) player?.pause(); playing = false }
    fun seek(t: Float) {
        time = t.coerceIn(0f, duration)
        player?.seekTo((time * 1000).toLong(), MediaPlayer.SEEK_CLOSEST)
    }
    fun tick(seconds: Float) {
        val p = player
        time = if (p != null) p.currentPosition / 1000f else time + seconds
        if (time >= duration) { time = duration; pause() }
    }

    private fun name(uri: Uri): String = activity.contentResolver.query(uri, null, null, null, null)?.use {
        val c = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (it.moveToFirst() && c >= 0) it.getString(c) else null
    } ?: "arquivo"

    private fun copy(uri: Uri, prefix: String): String {
        activity.filesDir.listFiles { f -> f.name.startsWith(prefix) }?.forEach { it.delete() }
        val file = File(activity.filesDir, "$prefix-${System.currentTimeMillis()}")
        activity.contentResolver.openInputStream(uri)!!.use { i -> file.outputStream().use { i.copyTo(it) } }
        return file.path
    }

    fun pickAudio(uri: Uri) = attempt {
        pause()
        update(project.copy(audio = copy(uri, "audio"), audioName = name(uri)))
        loadAudio(); time = 0f
    }
    fun pickImage(uri: Uri) = attempt { update(project.copy(image = copy(uri, "image"))); loadImage() }
    fun removeImage() { update(project.copy(image = null)); image = null }
    fun importLrc(uri: Uri) = attempt {
        val lines = Lrc.parse(activity.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
        check(lines.isNotEmpty()) { "Não encontrei letra nesse arquivo" }
        update(project.copy(lyrics = lines.joinToString("\n") { it.text }, lines = lines)); selected = 0
    }
    private fun attempt(block: () -> Unit) {
        message = ""
        runCatching(block).onFailure { message = "Não deu certo: ${it.message}" }
    }

    private fun loadImage() {
        image = project.image?.let { path ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            var sample = 1
            while (max(o.outWidth, o.outHeight) / sample > 2560) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
    private fun loadAudio() {
        player?.release(); player = null; audioLength = 0f
        val path = project.audio ?: return
        runCatching {
            val p = MediaPlayer().apply { setDataSource(path); prepare() }
            player = p; audioLength = p.duration / 1000f
        }.onFailure { message = "Não consegui abrir esse áudio" }
    }

    fun export() {
        pause(); cancelled = false; progress = 0f; message = ""
        val p = project; val img = image; val d = duration
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            val result = runCatching {
                Exporter.export(activity.applicationContext, p, img, d, { !cancelled }) { v -> activity.runOnUiThread { if (progress != null) progress = v } }
            }
            activity.runOnUiThread {
                progress = null
                message = result.fold({ "Vídeo salvo em $it" }, { "Erro: ${it.message}" })
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    fun cancel() { cancelled = true }
    fun release() { cancelled = true; player?.release(); player = null }
}

class MainActivity : ComponentActivity() {
    private lateinit var editor: Editor
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        editor = Editor(this)
        setContent { MaterialTheme(colorScheme = Theme) { App(editor) } }
    }
    override fun onPause() { super.onPause(); editor.pause() }
    override fun onDestroy() { editor.release(); super.onDestroy() }
}

private val TABS = listOf("✎" to "Letra", "⏱" to "Sincronizar", "✦" to "Visual", "⬇" to "Exportar")

@Composable
fun App(e: Editor) {
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(e.playing) {
        var last = withFrameNanos { it }
        while (e.playing) withFrameNanos { e.tick((it - last) / 1e9f); last = it }
    }
    Scaffold(bottomBar = {
        NavigationBar {
            TABS.forEachIndexed { i, (icon, label) ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i },
                    icon = { Text(icon, fontSize = 20.sp) }, label = { Text(label) })
            }
        }
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Preview(e)
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledIconButton(onClick = { e.toggle() }) { Text(if (e.playing) "❚❚" else "▶") }
                Slider(e.time, { e.seek(it) }, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 0f..e.duration)
                Text(Timeline.format(e.time), color = Muted, fontSize = 12.sp)
            }
            if (e.message.isNotEmpty()) Text(e.message, Modifier.padding(horizontal = 16.dp), color = Pink, fontSize = 13.sp)
            Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                when (tab) { 0 -> LyricsTab(e); 1 -> SyncTab(e); 2 -> StyleTab(e); else -> ExportTab(e) }
            }
        }
    }
}

@Composable
private fun Preview(e: Editor) {
    val p = e.project
    val (w, h) = p.size(540)
    val timed = remember(p.lines, e.duration) { Timeline.build(p.lines, e.duration) }
    val renderer = remember(p, timed, e.image) { Renderer(p, timed, e.image) }
    Box(Modifier.fillMaxWidth().height(230.dp).padding(12.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.aspectRatio(w.toFloat() / h).clip(RoundedCornerShape(14.dp))) {
            val t = e.time
            drawIntoCanvas {
                val c = it.nativeCanvas
                c.save(); c.scale(size.width / w, size.height / h)
                renderer.draw(c, w, h, t)
                c.restore()
            }
        }
    }
}

@Composable
private fun picker(type: String, onPick: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(GetContent()) { if (it != null) onPick(it) }
    return { launcher.launch(type) }
}

@Composable
private fun LyricsTab(e: Editor) {
    val audio = picker("audio/*") { e.pickAudio(it) }
    val lrc = picker("*/*") { e.importLrc(it) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(audio, Modifier.fillMaxWidth()) { Text(if (e.project.audio == null) "Escolher música" else "♪ ${e.project.audioName}", maxLines = 1) }
        OutlinedTextField(e.project.title, { e.update(e.project.copy(title = it)) }, Modifier.fillMaxWidth(), label = { Text("Título") }, singleLine = true)
        OutlinedTextField(e.project.lyrics, { e.lyrics(it) }, Modifier.fillMaxWidth(), label = { Text("Letra (uma linha por verso)") }, minLines = 8)
        TextButton(lrc) { Text("Importar .lrc ou .txt") }
    }
}

@Composable
private fun SyncTab(e: Editor) {
    val list = rememberLazyListState()
    LaunchedEffect(e.selected) { if (e.project.lines.isNotEmpty()) list.animateScrollToItem(max(0, e.selected - 1)) }
    Column {
        if (e.project.lines.isEmpty()) Text("Cole a letra na aba Letra.", Modifier.weight(1f).padding(16.dp), color = Muted)
        else LazyColumn(Modifier.weight(1f), state = list) {
            itemsIndexed(e.project.lines) { i, line ->
                val on = i == e.selected
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (on) Color(0xFF2D2652) else Panel)
                    .clickable { e.selected = i; line.start?.let { e.seek(it) } }.padding(12.dp)) {
                    Text(line.text, Modifier.weight(1f), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                    Text(line.start?.let { Timeline.format(it) } ?: "—", color = Muted)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ e.undo() }) { Text("↶ Desfazer") }
            TextButton({ e.nudge(-0.1f) }) { Text("−0,1s") }
            TextButton({ e.nudge(0.1f) }) { Text("+0,1s") }
            TextButton({ e.clearTimes() }) { Text("Limpar") }
        }
        Button({ e.mark() }, Modifier.fillMaxWidth().height(60.dp).padding(bottom = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Pink)) { Text("MARCAR LINHA", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun <T> Chips(title: String, options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    Text(title, color = Muted, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) -> FilterChip(value == current, { onPick(value) }, { Text(label) }) }
    }
}

@Composable
private fun Colors(title: String, current: Int, onPick: (Int) -> Unit) {
    Text(title, color = Muted, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(0xFFFFFFFF, 0xFFFFD84D, 0xFFFF4F9A, 0xFF8B6CFF, 0xFF4FD8FF, 0xFF7CF0C0, 0xFFFF8A3D, 0xFF5A1A6B, 0xFF1B1B3A, 0xFF0B0B14, 0xFF000000)
            .forEach { v ->
                val color = v.toInt()
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(color))
                    .border(if (color == current) 3.dp else 1.dp, if (color == current) Violet else Muted, CircleShape)
                    .clickable { onPick(color) })
            }
    }
}

@Composable
private fun Setting(title: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(title, color = Muted, fontSize = 12.sp)
    Slider(value, onChange, valueRange = range)
}

@Composable
private fun Toggle(title: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f)); Switch(value, onChange)
    }
}

@Composable
private fun StyleTab(e: Editor) {
    val s = e.project.style
    val image = picker("image/*") { e.pickImage(it) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Chips("Fonte", FONTS.keys.map { it to it }, s.font) { e.style(s.copy(font = it)) }
        Chips("Entrada", ANIMS.map { it.name to it.name }, s.animIn) { e.style(s.copy(animIn = it)) }
        Chips("Saída", ANIMS.map { it.name to it.name }, s.animOut) { e.style(s.copy(animOut = it)) }
        Setting("Tamanho do texto", s.size, 3f..18f) { e.style(s.copy(size = it)) }
        Setting("Posição vertical", s.posY, 10f..90f) { e.style(s.copy(posY = it)) }
        Setting("Contorno", s.outline, 0f..2.5f) { e.style(s.copy(outline = it)) }
        Colors("Cor do texto", s.color) { e.style(s.copy(color = it)) }
        Colors("Cor do karaokê", s.hiColor) { e.style(s.copy(hiColor = it)) }
        Toggle("Efeito karaokê", s.karaoke) { e.style(s.copy(karaoke = it)) }
        Toggle("Mostrar próxima linha", s.showNext) { e.style(s.copy(showNext = it)) }
        Toggle("MAIÚSCULAS", s.upper) { e.style(s.copy(upper = it)) }
        Colors("Fundo (cima)", s.bg1) { e.style(s.copy(bg1 = it)) }
        Colors("Fundo (baixo)", s.bg2) { e.style(s.copy(bg2 = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(image) { Text("Imagem de fundo") }
            if (e.project.image != null) TextButton({ e.removeImage() }) { Text("Remover") }
        }
        if (e.project.image != null) Setting("Escurecer imagem", s.dim, 0f..90f) { e.style(s.copy(dim = it)) }
    }
}

@Composable
private fun ExportTab(e: Editor) {
    val p = e.project
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chips("Formato", listOf("16:9" to "16:9 YouTube", "9:16" to "9:16 Shorts", "1:1" to "1:1"), p.aspect) { e.update(p.copy(aspect = it)) }
        Chips("Qualidade", listOf(360, 480, 720, 1080).map { it to "${it}p" }, p.res) { e.update(p.copy(res = it)) }
        Chips("Quadros por segundo", listOf(24, 30, 60).map { it to "$it" }, p.fps) { e.update(p.copy(fps = it)) }
        val progress = e.progress
        if (progress == null) {
            Button({ e.export() }, Modifier.fillMaxWidth().height(56.dp), enabled = p.lines.any { it.start != null },
                colors = ButtonDefaults.buttonColors(containerColor = Pink)) { Text("Exportar MP4", fontWeight = FontWeight.Bold) }
            if (p.lines.none { it.start != null }) Text("Marque o tempo de pelo menos uma linha antes.", color = Muted)
        } else {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Text("Exportando ${(progress * 100).toInt()}%. Deixe o app aberto.", color = Muted)
            TextButton({ e.cancel() }) { Text("Cancelar") }
        }
    }
}
