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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ChartBeat(val timeMs: Long, val row: Int)
data class ImportedChart(val title: String, val artist: String, val beats: List<ChartBeat>, val audio: File?)

class MainActivity : ComponentActivity() {
    private var player: MediaPlayer? = null
    private var chart by mutableStateOf<ImportedChart?>(null)
    private var wallpaperUri by mutableStateOf<Uri?>(null)
    private var wallpaperBitmap by mutableStateOf<ImageBitmap?>(null)
    private var status by mutableStateOf("导入 .rdzip / .zip / .rdlevel 谱面开始")
    private var running by mutableStateOf(false)
    private var score by mutableIntStateOf(0)
    private var lastDelta by mutableStateOf("—")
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
        setContent {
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
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().background(Color(0xFF101419)))
                        wallpaperBitmap?.let { bitmap ->
                            Image(bitmap = bitmap, contentDescription = "自定义背景壁纸",
                                modifier = Modifier.fillMaxSize().alpha(0.58f), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.30f)))
                        }
                        Column(
                        Modifier.fillMaxSize().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)
                    ) {
                        Text("RHYTHM DOCTOR", color = Color(0xFF71E5D2), fontSize = 13.sp)
                        Text("节奏医生 Mobile", fontSize = 27.sp)
                        Text(status, color = Color(0xFFB8C5CC))
                        if (!running) {
                            OutlinedButton(onClick = { wallpaperPicker.launch(arrayOf("image/*")) }) { Text("选择背景壁纸") }
                            if (wallpaperUri != null) {
                                TextButton(onClick = {
                                    wallpaperUri = null
                                    wallpaperBitmap = null
                                    getSharedPreferences("doctor_settings", MODE_PRIVATE).edit().remove("wallpaper_uri").apply()
                                }) { Text("恢复默认背景") }
                            }
                        }
                        Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !running) { Text("导入自定义谱面") }
                        chart?.let { c ->
                            Text(c.title, fontSize = 21.sp)
                            Text(c.artist.ifBlank { "未知作者" }, color = Color.Gray)
                            Text("识别到 ${c.beats.size} 个节拍", color = Color(0xFF71E5D2))
                            Button(onClick = { startGame() }, enabled = c.beats.isNotEmpty()) { Text("开始练习") }
                        }
                        if (running) {
                            Text("准备好，在每个心跳点按下！", color = Color(0xFF71E5D2))
                            Text("得分  $score", fontSize = 28.sp)
                            Text("最近判定  $lastDelta")
                            Button(
                                onClick = { onTap() },
                                modifier = Modifier.fillMaxWidth().height(150.dp),
                                shape = RoundedCornerShape(24.dp)
                            ) { Text("按下 / TAP", fontSize = 28.sp) }
                            OutlinedButton(onClick = { stopGame() }) { Text("结束") }
                        }
                        Text("轻量模式 · 极简背景 · 离线谱面", color = Color.Gray, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    private fun importChart(uri: Uri) {
        try {
            val dir = File(cacheDir, "charts/${System.currentTimeMillis()}").apply { mkdirs() }
            val name = queryName(uri)
            val source = contentResolver.openInputStream(uri) ?: error("无法读取文件")
            val bytes = source.use { it.readBytes() }
            val levelFile: File
            if (name.endsWith(".rdzip", true) || name.endsWith(".zip", true)) {
                ZipInputStream(bytes.inputStream()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory && !entry.name.startsWith("/") && !entry.name.contains("../")) {
                            val out = File(dir, entry.name)
                            out.parentFile?.mkdirs()
                            out.outputStream().use { zip.copyTo(it) }
                        }
                        zip.closeEntry()
                    }
                }
                levelFile = dir.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".rdlevel", true) }
                    ?: error("压缩包中没有找到 .rdlevel 文件")
            } else {
                levelFile = File(dir, "import.rdlevel").apply { writeBytes(bytes) }
            }
            val json = JSONObject(levelFile.readText())
            val settings = json.optJSONObject("settings") ?: JSONObject()
            val events = json.optJSONArray("events") ?: error("谱面缺少 events")
            val bpmEvents = mutableListOf<Pair<Int, Double>>()
            val beatEvents = mutableListOf<Triple<Int, Double, Int>>()
            var songName: String? = null
            for (i in 0 until events.length()) {
                val e = events.optJSONObject(i) ?: continue
                val type = e.optString("type")
                val bar = e.optInt("bar", 1).coerceAtLeast(1)
                val beat = e.optDouble("beat", 1.0)
                if (type == "SetBeatsPerMinute") bpmEvents += bar to e.optDouble("beatsPerMinute", 120.0)
                if (type == "PlaySong") {
                    songName = e.optString("filename").takeIf { it.isNotBlank() }
                        ?: e.optJSONObject("song")?.optString("filename")
                }
                if (type == "AddClassicBeat" || type == "AddFreeTimeBeat" || type == "AddOneshotBeat") {
                    beatEvents += Triple(bar, beat, e.optInt("row", 0))
                }
            }
            val sortedTempo = bpmEvents.sortedBy { it.first }
            fun timeAt(bar: Int, beat: Double): Long {
                var seconds = 0.0
                var currentBpm = 120.0
                var currentBar = 1
                for ((tempoBar, bpm) in sortedTempo) {
                    if (tempoBar >= bar) break
                    seconds += (tempoBar - currentBar) * 4.0 * 60.0 / currentBpm
                    currentBar = tempoBar
                    currentBpm = bpm
                }
                seconds += (bar - currentBar) * 4.0 * 60.0 / currentBpm
                seconds += (beat - 1.0) * 60.0 / currentBpm
                return (seconds * 1000.0).toLong()
            }
            val beats = beatEvents.map { ChartBeat(timeAt(it.first, it.second), it.third) }.sortedBy { it.timeMs }
            val audio = songName?.let { File(levelFile.parentFile, it) }?.takeIf { it.exists() }
            chart = ImportedChart(
                settings.optString("song", levelFile.nameWithoutExtension),
                settings.optString("artist"), beats, audio
            )
            status = if (beats.isEmpty()) "谱面已读取，但没有识别到基础节拍事件" else "谱面导入成功"
        } catch (e: Exception) {
            status = "导入失败：${e.message ?: "文件格式暂不支持"}"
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
        lastDelta = "—"
        beatIndex = 0
        tapCount = 0
        startAt = SystemClock.elapsedRealtime()
        running = true
        player?.start()
        status = if (player == null) "练习中（无伴奏计时）" else "练习中"
    }

    private fun onTap() {
        val c = chart ?: return
        if (!running || c.beats.isEmpty()) return
        val now = player?.currentPosition?.toLong() ?: (SystemClock.elapsedRealtime() - startAt)
        while (beatIndex < c.beats.size && c.beats[beatIndex].timeMs < now - 180) beatIndex++
        if (beatIndex >= c.beats.size) {
            lastDelta = "谱面结束"
            return
        }
        val delta = now - c.beats[beatIndex].timeMs
        if (abs(delta) <= 150) {
            score += if (abs(delta) <= 45) 100 else if (abs(delta) <= 90) 70 else 40
            lastDelta = "${if (delta >= 0) "+" else ""}${delta} ms · 命中"
            beatIndex++
        } else if (delta > 150) {
            lastDelta = "${delta} ms · 偏晚"
        } else {
            lastDelta = "${delta} ms · 偏早"
        }
        tapCount++
    }

    private fun stopGame() {
        running = false
        player?.pause()
        status = "本局结束 · 已判定 $tapCount 次"
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
