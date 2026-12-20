package com.qingmengye.doctor

import android.media.MediaPlayer
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile

data class ChartBeat(
    val timeMs: Long,
    val row: Int,
    val startMs: Long = timeMs,
    val pulseTimesMs: List<Long> = listOf(timeMs)
)
data class ImportedChart(val title: String, val artist: String, val beats: List<ChartBeat>, val audio: File?)
data class OnlineLevel(
    val id: String, val song: String, val artist: String, val authors: String,
    val difficulty: Int, val minBpm: Int, val maxBpm: Int, val rdzipUrl: String
)

class MainActivity : ComponentActivity() {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    companion object {
        private const val MAX_RDZIP_BYTES = 100L * 1024L * 1024L
        private const val MAX_RDZIP_EXPANDED_BYTES = 300L * 1024L * 1024L
    }
    private var player: MediaPlayer? = null
    private var chart by mutableStateOf<ImportedChart?>(null)
    private var wallpaperUri by mutableStateOf<Uri?>(null)
    private var wallpaperBitmap by mutableStateOf<ImageBitmap?>(null)
    private var showOnline by mutableStateOf(false)
    private var onlineQuery by mutableStateOf("")
    private var onlineLevels by mutableStateOf<List<OnlineLevel>>(emptyList())
    private var onlineStatus by mutableStateOf("搜索 Rhythm Café 的公开谱面")
    private var searchingOnline by mutableStateOf(false)
    private var downloadingId by mutableStateOf<String?>(null)
    private var downloadedFiles by mutableStateOf<List<File>>(emptyList())
    private var status by mutableStateOf("导入 .rdzip / .zip / .rdlevel 谱面开始")
    private var running by mutableStateOf(false)
    private var score by mutableIntStateOf(0)
    private var missCount by mutableIntStateOf(0)
    private var combo by mutableIntStateOf(0)
    private var bestCombo by mutableIntStateOf(0)
    private var lastDelta by mutableStateOf("—")
    private var playheadMs by mutableLongStateOf(0L)
    private var inputOffsetMs by mutableIntStateOf(0)
    private var startAt = 0L
    private var beatIndex = 0
    private var tapCount = 0

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importChart(uri)
    }
    private val wallpaperPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            wallpaperUri = uri
            getSharedPreferences("doctor_settings", MODE_PRIVATE).edit().putString("wallpaper_uri", uri.toString()).apply()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wallpaperUri = getSharedPreferences("doctor_settings", MODE_PRIVATE).getString("wallpaper_uri", null)?.let { Uri.parse(it) }
        inputOffsetMs = getSharedPreferences("doctor_settings", MODE_PRIVATE).getInt("input_offset_ms", 0).coerceIn(-150, 150)
        refreshDownloadedFiles()
        setContent {
            LaunchedEffect(running) {
                while (running) {
                    withFrameNanos { }
                    val chartTime = currentChartTimeMs()
                    playheadMs = chartTime
                    advanceMissedBeats(chartTime - inputOffsetMs)
                }
            }
            LaunchedEffect(wallpaperUri) {
                val uri = wallpaperUri
                wallpaperBitmap = if (uri == null) null else withContext(Dispatchers.IO) {
                    try {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        val targetW = resources.displayMetrics.widthPixels.coerceAtLeast(1)
                        val targetH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
                        var sample = 1
                        while (bounds.outWidth / (sample * 2) >= targetW &&
                            bounds.outHeight / (sample * 2) >= targetH) sample *= 2
                        val options = BitmapFactory.Options().apply { inSampleSize = sample }
                        contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
                        }
                    } catch (_: Exception) { null }
                }
            }
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF71E5D2), background = Color(0xFF101419),
                surface = Color(0xFF1A222A), onSurface = Color(0xFFEAF2F5)
            )) {
                Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
                    if (showOnline) {
                        AlertDialog(
                            onDismissRequest = { showOnline = false },
                            title = { Text("Rhythm Café 谱面中心") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = onlineQuery,
                                        onValueChange = { onlineQuery = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("歌曲名 / 作者 / 关键词") },
                                        singleLine = true,
                                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { searchOnlineLevels() })
                                    )
                                    Button(
                                        onClick = { searchOnlineLevels() },
                                        enabled = !searchingOnline && onlineQuery.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(if (searchingOnline) "正在搜索…" else "搜索谱面") }
                                    Text(onlineStatus, color = Color.Gray, fontSize = 12.sp)
                                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                                        items(onlineLevels, key = { it.id }) { level ->
                                            Column(
                                                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Text(level.song, fontSize = 15.sp)
                                                Text(
                                                    "${level.artist} · ${level.authors} · ${listOf("简单", "普通", "困难", "极难").getOrElse(level.difficulty) { "未知难度" }} · ${level.minBpm}-${level.maxBpm} BPM",
                                                    color = Color.Gray, fontSize = 11.sp
                                                )
                                                Button(
                                                    onClick = { downloadOnlineLevel(level) },
                                                    enabled = downloadingId == null,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Text(if (downloadingId == level.id) "下载并校验中…" else "下载并加入曲库")
                                                }
                                            }
                                            Divider()
                                        }
                                    }
                                    if (downloadedFiles.isNotEmpty()) {
                                        Text("本机已下载（离线可用）", color = Color(0xFF71E5D2))
                                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 110.dp)) {
                                            items(downloadedFiles, key = { it.name }) { file ->
                                                TextButton(
                                                    onClick = { loadDownloadedFile(file); showOnline = false },
                                                    modifier = Modifier.fillMaxWidth()
                                                ) { Text(file.nameWithoutExtension, maxLines = 1) }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showOnline = false }) { Text("关闭") }
                            }
                        )
                    }
                    Box(Modifier.fillMaxSize()) {
                        // Default shrine-inspired illustrated wallpaper; a user-selected image may replace it.
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(brush = Brush.verticalGradient(
                                listOf(Color(0xFF211D42), Color(0xFF65456F), Color(0xFFF0A0B7))
                            ))
                            // distant mountain silhouettes
                            val hills = Path().apply {
                                moveTo(0f, size.height * 0.72f)
                                lineTo(size.width * 0.18f, size.height * 0.52f)
                                lineTo(size.width * 0.34f, size.height * 0.70f)
                                lineTo(size.width * 0.55f, size.height * 0.48f)
                                lineTo(size.width * 0.78f, size.height * 0.72f)
                                lineTo(size.width, size.height * 0.56f)
                                lineTo(size.width, size.height)
                                lineTo(0f, size.height)
                                close()
                            }
                            drawPath(hills, Color(0xFF392D58).copy(alpha = 0.65f))
                            // torii gate
                            val gate = Color(0xFFB94F69).copy(alpha = 0.78f)
                            drawLine(gate, Offset(size.width * 0.60f, size.height * 0.43f),
                                Offset(size.width * 0.96f, size.height * 0.43f), 18f)
                            drawLine(gate, Offset(size.width * 0.57f, size.height * 0.47f),
                                Offset(size.width * 0.99f, size.height * 0.47f), 8f)
                            drawLine(gate, Offset(size.width * 0.65f, size.height * 0.45f),
                                Offset(size.width * 0.65f, size.height * 0.98f), 13f)
                            drawLine(gate, Offset(size.width * 0.91f, size.height * 0.45f),
                                Offset(size.width * 0.91f, size.height * 0.98f), 13f)
                            // soft lantern glow and drifting sakura petals
                            drawCircle(Color(0xFFFFD6B0).copy(alpha = 0.28f), size.minDimension * 0.15f,
                                Offset(size.width * 0.82f, size.height * 0.78f))
                            for (i in 0 until 34) {
                                val x = ((i * 173 + 61) % 997) / 997f * size.width
                                val y = ((i * 239 + 17) % 991) / 991f * size.height
                                drawCircle(Color(0xFFFFC5D8).copy(alpha = 0.25f + (i % 4) * 0.08f),
                                    2.5f + (i % 3) * 1.5f, Offset(x, y))
                            }
                        }
                        wallpaperBitmap?.let { bitmap ->
                            Image(bitmap = bitmap, contentDescription = "自定义背景壁纸",
                                modifier = Modifier.fillMaxSize().alpha(0.72f), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.24f)))
                        }
                        if (!running) {
                            Row(
                                Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(24.dp)
                            ) {
                                Column(
                                    Modifier.weight(0.82f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("RHYTHM DOCTOR", color = Color(0xFFFFC2D6), fontSize = 13.sp)
                                    Text("节奏医生", color = Color.White, fontSize = 34.sp)
                                    Text("在樱花与鸟居之间，跟随每一次心跳。", color = Color(0xFFF6DCE7), fontSize = 13.sp)
                                    Text(status, color = Color(0xFFFFEAF1), fontSize = 12.sp, maxLines = 2)
                                }
                                Column(
                                    Modifier.weight(1.18f),
                                    verticalArrangement = Arrangement.spacedBy(7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                                            Text("导入自定义谱面")
                                        }
                                        OutlinedButton(onClick = { showOnline = true; refreshDownloadedFiles() },
                                            modifier = Modifier.weight(1f)) { Text("在线谱面中心") }
                                    }
                                    Text("触控延迟校准：$inputOffsetMs ms", color = Color(0xFFFFEAF1), fontSize = 12.sp)
                                    Slider(
                                        value = inputOffsetMs.toFloat(),
                                        onValueChange = {
                                            inputOffsetMs = it.toInt()
                                            getSharedPreferences("doctor_settings", MODE_PRIVATE).edit()
                                                .putInt("input_offset_ms", inputOffsetMs).apply()
                                        },
                                        valueRange = -150f..150f,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    chart?.let { c ->
                                        Text(c.title, fontSize = 18.sp, color = Color.White, maxLines = 1)
                                        Text("${c.artist.ifBlank { "未知作者" }} · ${c.beats.size} 个节拍",
                                            color = Color(0xFFF6DCE7), fontSize = 12.sp, maxLines = 1)
                                        Button(onClick = { startGame() }, enabled = c.beats.isNotEmpty()) {
                                            Text("开始练习")
                                        }
                                    } ?: Text("导入谱面后即可开始练习", color = Color(0xFFF6DCE7), fontSize = 12.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { wallpaperPicker.launch(arrayOf("image/*")) }) {
                                            Text("更换背景")
                                        }
                                        if (wallpaperUri != null) {
                                            TextButton(onClick = {
                                                wallpaperUri = null
                                                wallpaperBitmap = null
                                                getSharedPreferences("doctor_settings", MODE_PRIVATE).edit()
                                                    .remove("wallpaper_uri").apply()
                                            }) { Text("恢复默认") }
                                        }
                                    }
                                }
                            }
                        } else {
                            Column(
                                Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text("跟随心跳提示，在第七拍按下", color = Color(0xFFFFD5E2))
                                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                    Text("得分  $score", fontSize = 22.sp, color = Color.White)
                                    Text("连击  $combo · 最佳 $bestCombo · 漏击 $missCount",
                                        color = Color(0xFFF6DCE7), fontSize = 13.sp)
                                    Text("最近判定  $lastDelta", color = Color.White, fontSize = 13.sp)
                                }
                                RhythmPlayfield(
                                    beats = chart?.beats.orEmpty(),
                                    playheadMs = playheadMs,
                                    modifier = Modifier.weight(1f).fillMaxWidth().pointerInput(running) {
                                        detectTapGestures { onTap() }
                                    }
                                )
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Text("点击节奏区域任意位置", color = Color(0xFFF6DCE7), fontSize = 12.sp)
                                    OutlinedButton(onClick = { stopGame() }) { Text("结束") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun importChart(uri: Uri) {
        try {
            val name = queryName(uri)
            val source = contentResolver.openInputStream(uri) ?: error("无法读取文件")
            val bytes = source.use { it.readBytes() }
            importChartBytes(name, bytes)
        } catch (e: Exception) {
            status = "导入失败：${e.message ?: "文件格式暂不支持"}"
        }
    }

    private fun importChartBytes(name: String, bytes: ByteArray): Boolean {
        try {
            val dir = File(cacheDir, "charts/${System.currentTimeMillis()}").apply { mkdirs() }
            val levelFile: File
            if (name.endsWith(".rdzip", true) || name.endsWith(".zip", true)) {
                ZipInputStream(bytes.inputStream()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val normalizedName = entry.name.replace(92.toChar(), '/')
                        val out = File(dir, normalizedName)
                        val safeRoot = dir.canonicalPath + File.separator
                        if (out.canonicalPath.startsWith(safeRoot)) {
                            if (entry.isDirectory) out.mkdirs() else {
                                out.parentFile?.mkdirs()
                                out.outputStream().use { zip.copyTo(it) }
                            }
                        }
                        zip.closeEntry()
                    }
                }
                levelFile = dir.walkTopDown().firstOrNull { it.isFile && it.name.equals("main.rdlevel", true) }
                    ?: dir.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".rdlevel", true) }
                    ?: error("压缩包中没有找到 .rdlevel 文件")
            } else {
                levelFile = File(dir, "import.rdlevel").apply { writeBytes(bytes) }
            }
            val json = JSONObject(levelFile.readText())
            val settings = json.optJSONObject("settings") ?: JSONObject()
            val events = json.optJSONArray("events") ?: error("谱面缺少 events")
            data class TimedEvent(val bar: Int, val beat: Double, val order: Int, val event: JSONObject)
            data class TempoInput(val bar: Int, val beat: Double, val order: Int, val bpm: Double)
            data class TempoPoint(val position: Double, val order: Int, val bpm: Double)
            data class MeterPoint(val bar: Int, val order: Int, val crotchets: Double)
            data class FreePattern(
                val row: Int,
                val startMs: Long,
                var pulse: Int,
                val pulseTimes: MutableList<Long>
            )
            val bpmEvents = mutableListOf<TempoInput>()
            val meterEvents = mutableListOf<MeterPoint>()
            val chartEvents = mutableListOf<TimedEvent>()
            var songName: String? = null
            for (i in 0 until events.length()) {
                val e = events.optJSONObject(i) ?: continue
                val type = e.optString("type")
                val bar = e.optInt("bar", 1).coerceAtLeast(1)
                val beat = e.optDouble("beat", 1.0).coerceAtLeast(1.0)
                if (type == "SetBeatsPerMinute") {
                    bpmEvents += TempoInput(bar, beat, i,
                        e.optDouble("beatsPerMinute", 120.0).coerceIn(1.0, 1000.0))
                }
                if (type == "SetCrotchetsPerBar") {
                    meterEvents += MeterPoint(bar, i,
                        e.optDouble("crotchetsPerBar", 4.0).coerceIn(1.0, 32.0))
                }
                if (type == "PlaySong") {
                    val song = e.optJSONObject("song")
                    songName = song?.optString("filename")?.takeIf { it.isNotBlank() }
                        ?: e.optString("filename").takeIf { it.isNotBlank() }
                    if (e.has("bpm")) {
                        bpmEvents += TempoInput(bar, 1.0, i,
                            e.optDouble("bpm", 120.0).coerceIn(1.0, 1000.0))
                    }
                }
                if (type == "AddClassicBeat" || type == "AddFreeTimeBeat" ||
                    type == "PulseFreeTimeBeat" || type == "AddOneshotBeat") {
                    chartEvents += TimedEvent(bar, beat, i, e)
                }
            }
            val sortedMeters = meterEvents.sortedWith(compareBy<MeterPoint> { it.bar }.thenBy { it.order })
            fun beatPosition(bar: Int, beat: Double): Double {
                var currentBar = 1
                var currentMeter = 4.0
                var totalBeats = 0.0
                for (meter in sortedMeters) {
                    if (meter.bar > bar) break
                    if (meter.bar > currentBar) {
                        totalBeats += (meter.bar - currentBar) * currentMeter
                        currentBar = meter.bar
                    }
                    currentMeter = meter.crotchets
                }
                totalBeats += (bar - currentBar) * currentMeter
                return totalBeats + beat - 1.0
            }
            val sortedTempo = bpmEvents.map {
                TempoPoint(beatPosition(it.bar, it.beat), it.order, it.bpm)
            }.sortedWith(compareBy<TempoPoint> { it.position }.thenBy { it.order })
            fun timeAt(bar: Int, beat: Double): Long {
                val target = beatPosition(bar, beat)
                var cursor = 0.0
                var currentBpm = 120.0
                var seconds = 0.0
                for (tempo in sortedTempo) {
                    if (tempo.position > target) break
                    if (tempo.position > cursor) {
                        seconds += (tempo.position - cursor) * 60.0 / currentBpm
                        cursor = tempo.position
                    }
                    currentBpm = tempo.bpm
                }
                if (target > cursor) seconds += (target - cursor) * 60.0 / currentBpm
                return (seconds * 1000.0).toLong()
            }
            val activeFreePatterns = mutableListOf<FreePattern>()
            val parsedBeats = mutableListOf<ChartBeat>()
            val orderedEvents = chartEvents.sortedWith(
                compareBy<TimedEvent> { timeAt(it.bar, it.beat) }.thenBy { it.order }
            )
            for (timed in orderedEvents) {
                val event = timed.event
                val type = event.optString("type")
                val row = event.optInt("row", 0)
                val eventTime = timeAt(timed.bar, timed.beat)
                when (type) {
                    "AddClassicBeat" -> {
                        val tick = event.optDouble("tick", 1.0).coerceIn(0.05, 16.0)
                        val pulses = (0..6).map { pulse -> timeAt(timed.bar, timed.beat + tick * pulse) }
                        parsedBeats += ChartBeat(pulses.last(), row, eventTime, pulses)
                    }
                    "AddFreeTimeBeat" -> {
                        val initialPulse = event.optInt("pulse", 0).coerceIn(0, 6)
                        val pattern = FreePattern(row, eventTime, initialPulse, mutableListOf(eventTime))
                        activeFreePatterns += pattern
                        if (initialPulse == 6) {
                            parsedBeats += ChartBeat(eventTime, row, eventTime, pattern.pulseTimes.toList())
                        }
                    }
                    "PulseFreeTimeBeat" -> {
                        val action = event.optString("action", "Increment")
                        val iterator = activeFreePatterns.iterator()
                        while (iterator.hasNext()) {
                            val pattern = iterator.next()
                            if (row != pattern.row) continue
                            val previousPulse = pattern.pulse
                            when (action) {
                                "Increment" -> pattern.pulse = (pattern.pulse + 1).coerceAtMost(6)
                                "Decrement" -> pattern.pulse = (pattern.pulse - 1).coerceAtLeast(0)
                                "Custom" -> pattern.pulse = event.optInt("customPulse", pattern.pulse).coerceIn(0, 6)
                                "Remove" -> { iterator.remove(); continue }
                                else -> continue
                            }
                            pattern.pulseTimes += eventTime
                            if (pattern.pulse == 6 && previousPulse != 6) {
                                parsedBeats += ChartBeat(
                                    eventTime, pattern.row, pattern.startMs, pattern.pulseTimes.toList()
                                )
                            }
                        }
                    }
                    "AddOneshotBeat" -> {
                        // A standard oneshot has one pulse lasting Tick; Interval spaces repeated oneshots.
                        // Cue-driven irregular patterns are handled separately in a later parser pass.
                        val tick = event.optDouble("tick", 1.0).coerceIn(0.05, 64.0)
                        val interval = event.optDouble("interval", tick * 2.0).coerceIn(0.05, 256.0)
                        val loops = event.optInt("loops", 1).coerceIn(1, 512)
                        for (loopIndex in 0 until loops) {
                            val loopBeat = timed.beat + loopIndex * interval
                            val pulseStart = timeAt(timed.bar, loopBeat)
                            val hitTime = timeAt(timed.bar, loopBeat + tick)
                            parsedBeats += ChartBeat(
                                hitTime, row, pulseStart, listOf(pulseStart, hitTime)
                            )
                        }
                    }
                }
            }
            val beats = parsedBeats.sortedBy { it.timeMs }
            val audio = songName?.let { File(levelFile.parentFile, it) }?.takeIf { it.exists() }
            chart = ImportedChart(
                settings.optString("song", levelFile.nameWithoutExtension),
                settings.optString("artist"), beats, audio
            )
            status = if (beats.isEmpty()) "谱面已读取，但没有识别到基础节拍事件" else "谱面导入成功"
            return true
        } catch (e: Exception) {
            status = "导入失败：${e.message ?: "文件格式暂不支持"}"
            return false
        }
    }

    private fun refreshDownloadedFiles() {
        val folder = File(filesDir, "downloaded_levels")
        downloadedFiles = folder.listFiles()?.filter { it.isFile && it.extension.equals("rdzip", true) }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    private fun searchOnlineLevels() {
        val query = onlineQuery.trim()
        if (query.isBlank()) {
            onlineStatus = "请输入歌曲名、作者或关键词"
            return
        }
        mainScope.launch {
            searchingOnline = true
            onlineStatus = "正在连接 Rhythm Café…"
            try {
                val found = withContext(Dispatchers.IO) {
                    val encoded = URLEncoder.encode(query, "UTF-8")
                    val endpoint = URL("https://rhythm.cafe/api/levels/?q=$encoded&page=1&per_page=20&peer_review=approved")
                    val connection = (endpoint.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 15000
                        readTimeout = 20000
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("User-Agent", "RhythmDoctorMobile/0.2")
                        instanceFollowRedirects = true
                    }
                    try {
                        val code = connection.responseCode
                        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                        if (code !in 200..299) error("谱面源返回 HTTP $code")
                        val root = JSONObject(response)
                        val results = root.optJSONObject("results") ?: root
                        val hits = results.optJSONArray("hits") ?: JSONArray()
                        buildList {
                            for (i in 0 until hits.length()) {
                                val item = hits.optJSONObject(i) ?: continue
                                val authorsArray = item.optJSONArray("authors") ?: JSONArray()
                                val authors = (0 until authorsArray.length()).mapNotNull { authorsArray.optString(it).takeIf { author -> author.isNotBlank() } }.joinToString(", ")
                                val id = item.optString("id")
                                val song = item.optString("song")
                                val rdzip = item.optString("rdzip_url")
                                if (id.isNotBlank() && song.isNotBlank() && rdzip.isNotBlank()) {
                                    add(OnlineLevel(
                                        id = id,
                                        song = song,
                                        artist = item.optString("artist"),
                                        authors = authors.ifBlank { "作者未知" },
                                        difficulty = item.optInt("difficulty", -1),
                                        minBpm = item.optInt("min_bpm", 0),
                                        maxBpm = item.optInt("max_bpm", 0),
                                        rdzipUrl = rdzip
                                    ))
                                }
                            }
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
                onlineLevels = found
                onlineStatus = if (found.isEmpty()) "没有找到已审核谱面，试试其他关键词" else "找到 ${found.size} 个谱面"
            } catch (e: Exception) {
                onlineStatus = "搜索失败：${e.message ?: "网络连接异常"}"
            } finally {
                searchingOnline = false
            }
        }
    }

    private fun downloadOnlineLevel(level: OnlineLevel) {
        if (downloadingId != null) return
        mainScope.launch {
            downloadingId = level.id
            onlineStatus = "正在下载「${level.song}」，检查谱包和资源…"
            try {
                val saved = withContext(Dispatchers.IO) {
                    val folder = File(filesDir, "downloaded_levels").apply { mkdirs() }
                    val safeId = level.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val target = File(folder, "${safeId}.rdzip")
                    val urls = listOf(
                        "https://rhythm.cafe/levels/${level.id}/download/",
                        level.rdzipUrl
                    ).distinct()
                    var lastError: Exception? = null
                    var validBytes: ByteArray? = null
                    for (address in urls) {
                        try {
                            val connection = (URL(address).openConnection() as HttpURLConnection).apply {
                                requestMethod = "GET"
                                connectTimeout = 20000
                                readTimeout = 30000
                                instanceFollowRedirects = true
                                setRequestProperty("Accept", "application/zip, application/octet-stream, */*")
                                setRequestProperty("User-Agent", "RhythmDoctorMobile/0.2")
                            }
                            try {
                                val code = connection.responseCode
                                if (code !in 200..299) error("下载源返回 HTTP $code")
                                val length = connection.contentLengthLong
                                if (length > MAX_RDZIP_BYTES) error("谱包超过 100 MB，已停止下载")
                                val output = ByteArrayOutputStream()
                                connection.inputStream.use { input ->
                                    val buffer = ByteArray(16 * 1024)
                                    var total = 0L
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        total += count
                                        if (total > MAX_RDZIP_BYTES) error("谱包超过 100 MB，已停止下载")
                                        output.write(buffer, 0, count)
                                    }
                                }
                                val bytes = output.toByteArray()
                                validateRdzip(bytes)
                                validBytes = bytes
                                break
                            } finally {
                                connection.disconnect()
                            }
                        } catch (e: Exception) {
                            lastError = e
                        }
                    }
                    val bytes = validBytes ?: throw (lastError ?: Exception("所有下载地址均不可用"))
                    val temp = File(folder, "${safeId}.rdzip.part")
                    temp.writeBytes(bytes)
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) {
                        temp.copyTo(target, overwrite = true)
                        temp.delete()
                    }
                    target
                }
                refreshDownloadedFiles()
                val data = withContext(Dispatchers.IO) { saved.readBytes() }
                if (!importChartBytes(saved.name, data)) {
                    error("文件已下载，但当前版本暂时无法解析这份谱面")
                }
                status = "已下载并校验：${level.song}（已保存，可离线使用）"
                onlineStatus = "下载成功，已加入本地曲库"
                showOnline = false
            } catch (e: Exception) {
                onlineStatus = "下载失败：${e.message ?: "文件无效或网络中断"}"
            } finally {
                downloadingId = null
            }
        }
    }

    private fun validateRdzip(bytes: ByteArray) {
        if (bytes.size < 22 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            error("下载内容不是完整 ZIP 谱包")
        }
        val checkFile = File.createTempFile("rdzip_check_", ".zip", cacheDir)
        try {
            checkFile.writeBytes(bytes)
            var hasMainLevel = false
            var entryCount = 0
            var expandedBytes = 0L
            ZipFile(checkFile).use { archive ->
                val entries = archive.entries()
                val buffer = ByteArray(16 * 1024)
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    entryCount++
                    if (entryCount > 3000) error("谱包包含过多文件")
                    val normalized = entry.name.replace(92.toChar(), '/')
                    if (normalized.startsWith("/") || normalized.split('/').any { it == ".." }) {
                        error("谱包包含不安全路径")
                    }
                    if (normalized.equals("main.rdlevel", true)) hasMainLevel = true
                    if (!entry.isDirectory) {
                        archive.getInputStream(entry).use { input ->
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                expandedBytes += count
                                if (expandedBytes > MAX_RDZIP_EXPANDED_BYTES) error("解压后体积过大，已停止")
                            }
                        }
                    }
                }
            }
            if (!hasMainLevel) error("谱包缺少 main.rdlevel")
        } finally {
            checkFile.delete()
        }
    }

    private fun loadDownloadedFile(file: File) {
        mainScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                importChartBytes(file.name, bytes)
                status = "已从本地曲库载入：${file.nameWithoutExtension}"
            } catch (e: Exception) {
                status = "本地谱面载入失败：${e.message}"
            }
        }
    }

    private fun queryName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val index = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return c.getString(index) ?: "chart"
            }
        }
        return uri.lastPathSegment ?: "chart"
    }

    private fun startGame() {
        val c = chart ?: return
        player?.release()
        player = try {
            c.audio?.let { MediaPlayer().apply { setDataSource(it.absolutePath); prepare() } }
        } catch (_: Exception) { null }
        score = 0
        missCount = 0
        combo = 0
        bestCombo = 0
        lastDelta = "—"
        beatIndex = 0
        tapCount = 0
        player?.start()
        startAt = SystemClock.elapsedRealtime()
        playheadMs = 0L
        running = true
        status = if (player == null) "练习中（无伴奏计时）" else "练习中"
    }


    private fun currentChartTimeMs(): Long {
        val activePlayer = player
        if (activePlayer == null) {
            return (SystemClock.elapsedRealtime() - startAt).coerceAtLeast(0L)
        }
        return try {
            val timestamp = activePlayer.getTimestamp()
            if (timestamp != null) {
                // MediaTimestamp is an anchor pair, not a continuously advancing position.
                // Project its media-time anchor forward using the corresponding monotonic system clock.
                val anchorMediaMs = timestamp.getAnchorMediaTimeUs() / 1_000L
                val elapsedSinceAnchorNs = System.nanoTime() - timestamp.getAnchorSystemNanoTime()
                val clockRate = timestamp.getMediaClockRate().toDouble()
                val projectedMs = anchorMediaMs + (elapsedSinceAnchorNs.toDouble() * clockRate / 1_000_000.0).toLong()
                projectedMs.coerceAtLeast(0L)
            } else {
                activePlayer.currentPosition.toLong().coerceAtLeast(0L)
            }
        } catch (_: Exception) {
            activePlayer.currentPosition.toLong().coerceAtLeast(0L)
        }
    }

    private fun onTap() {
        val c = chart ?: return
        if (!running || c.beats.isEmpty()) return
        val now = currentChartTimeMs() - inputOffsetMs
        while (beatIndex < c.beats.size && c.beats[beatIndex].timeMs < now - 180) beatIndex++
        if (beatIndex >= c.beats.size) {
            lastDelta = "谱面结束"
            return
        }
        val delta = now - c.beats[beatIndex].timeMs
        if (abs(delta) <= 150) {
            score += if (abs(delta) <= 45) 100 else if (abs(delta) <= 90) 70 else 40
            combo++
            bestCombo = maxOf(bestCombo, combo)
            lastDelta = "${if (delta >= 0) "+" else ""}${delta} ms · 命中"
            beatIndex++
        } else if (delta > 150) {
            lastDelta = "${delta} ms · 偏晚"
        } else {
            lastDelta = "${delta} ms · 偏早"
        }
        tapCount++
    }

    // Advance missed notes on the audio timeline, not on tap input.
    // The 150 ms window matches the outer hit judgement window.
    private fun advanceMissedBeats(chartTimeMs: Long) {
        val beats = chart?.beats ?: return
        while (beatIndex < beats.size && chartTimeMs > beats[beatIndex].timeMs + 150L) {
            val missedAt = beats[beatIndex].timeMs
            missCount++
            combo = 0
            lastDelta = "+${chartTimeMs - missedAt} ms · 漏击"
            beatIndex++
        }
    }

    private fun stopGame() {
        running = false
        player?.pause()
        status = "本局结束 · 已判定 $tapCount 次"
    }

    override fun onDestroy() {
        player?.release()
        player = null
        mainScope.cancel()
        super.onDestroy()
    }
}
