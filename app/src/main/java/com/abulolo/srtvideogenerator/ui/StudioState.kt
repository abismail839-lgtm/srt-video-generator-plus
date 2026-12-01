package com.abulolo.srtvideogenerator.ui

import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** One subtitle: shown from [startMs] to [endMs]. */
data class StudioCue(val id: Long, val startMs: Long, val endMs: Long, val text: String)

/** Everything the Subtitle studio knows. Lives as long as the app screen, so switching tabs loses nothing. */
class StudioState(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = context.getSharedPreferences("studio", Context.MODE_PRIVATE)
    private val saveFile = File(context.filesDir, "studio_session.json")

    var cues by mutableStateOf<List<StudioCue>>(emptyList()); private set
    var audioUri by mutableStateOf<Uri?>(null); private set
    var srtUri by mutableStateOf<Uri?>(null); private set
    var audioName by mutableStateOf(""); private set
    var srtName by mutableStateOf(""); private set
    var loaded by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var durationMs by mutableStateOf(0L); private set
    var posMs by mutableStateOf(0L); private set
    var viewStartMs by mutableStateOf(0L); private set
    var playing by mutableStateOf(false); private set
    var selectedId by mutableStateOf<Long?>(null); private set
    var zoomSec by mutableStateOf(30f); private set
    var peaks by mutableStateOf<FloatArray?>(null); private set
    var peaksBusy by mutableStateOf(false); private set
    var status by mutableStateOf("")
    var undoCount by mutableStateOf(0); private set
    var savedInfo by mutableStateOf<String?>(null); private set
    var longLimitSec by mutableStateOf(prefs.getFloat("longLimit", 6f)); private set
    var closeOnExport by mutableStateOf(prefs.getBoolean("closeOnExport", true)); private set
    var shareEdges by mutableStateOf(prefs.getBoolean("shareEdges", false)); private set

    private val undo = ArrayList<List<StudioCue>>()
    private var nextId = 1L
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var peakJob: Job? = null
    private var saveJob: Job? = null
    private var lastTextEditId: Long? = null
    private var lastSeekAt = 0L
    private var lastScrubAt = 0L
    private var dragSnapshotTaken = false

    init { readSavedInfo() }

    // ---------------------------------------------------------------- files
    private fun keep(uri: Uri) {
        try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
    }

    fun pickAudio(uri: Uri) { keep(uri); audioUri = uri; audioName = SheetSplitter.nameOf(context, uri).substringBeforeLast('.') }
    fun pickSrt(uri: Uri) { keep(uri); srtUri = uri; srtName = SheetSplitter.nameOf(context, uri).substringBeforeLast('.') }

    private fun readText(uri: Uri): String =
        context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }

    fun load(restore: List<StudioCue>? = null, startPos: Long = 0L) {
        val au = audioUri
        if (au == null) { status = "Choose the voice-over first."; return }
        loading = true; status = "Loading…"
        scope.launch {
            try {
                val parsed: List<StudioCue> = restore
                    ?: srtUri?.let { u -> withContext(Dispatchers.IO) { parseSrt(readText(u)) } }
                    ?: emptyList()
                val mp = withContext(Dispatchers.IO) {
                    MediaPlayer().apply { setDataSource(context, au); prepare() }
                }
                stopPlayer()
                player = mp
                mp.setOnCompletionListener { playing = false }
                durationMs = mp.duration.toLong()
                var id = 1L
                cues = parsed.sortedBy { it.startMs }.map { it.copy(id = id++) }
                nextId = id
                undo.clear(); undoCount = 0; selectedId = null; lastTextEditId = null; viewStartMs = 0
                playing = false; loaded = true
                scrubTo(startPos); commitSeek()
                startTicker()
                computePeaks(au)
                scheduleSave()
                status = "Loaded ${cues.size} subtitles."
            } catch (e: Exception) {
                status = "Could not load: ${e.message}"
            } finally { loading = false }
        }
    }

    fun restore() {
        try {
            val j = JSONObject(saveFile.readText())
            audioUri = Uri.parse(j.getString("audio"))
            audioName = j.optString("audioName")
            srtName = j.optString("srtName")
            zoomSec = j.optDouble("zoom", 30.0).toFloat()
            val arr = j.getJSONArray("cues")
            val list = ArrayList<StudioCue>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += StudioCue(0, o.getLong("s"), o.getLong("e"), o.getString("t"))
            }
            load(list, j.optLong("pos", 0L))
        } catch (e: Exception) { status = "Could not restore: ${e.message}" }
    }

    private fun readSavedInfo() {
        savedInfo = try {
            if (!saveFile.exists()) null else {
                val j = JSONObject(saveFile.readText())
                "${j.optString("audioName")} · ${j.getJSONArray("cues").length()} subtitles"
            }
        } catch (_: Exception) { null }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(700)
            val au = audioUri ?: return@launch
            val snapshot = cues
            val pos = posMs
            val zoom = zoomSec
            val an = audioName; val sn = srtName
            withContext(Dispatchers.IO) {
                try {
                    val arr = JSONArray()
                    snapshot.forEach { arr.put(JSONObject().put("s", it.startMs).put("e", it.endMs).put("t", it.text)) }
                    saveFile.writeText(
                        JSONObject().put("audio", au.toString()).put("audioName", an).put("srtName", sn)
                            .put("pos", pos).put("zoom", zoom.toDouble()).put("cues", arr).toString()
                    )
                } catch (_: Exception) {}
            }
        }
    }

    // ---------------------------------------------------------------- playback
    private fun stopPlayer() {
        ticker?.cancel(); peakJob?.cancel()
        try { player?.release() } catch (_: Exception) {}
        player = null; playing = false
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(40)
                val p = player ?: continue
                if (playing) {
                    if (System.currentTimeMillis() - lastScrubAt > 250) {
                        try {
                            val win = (zoomSec * 1000f).toLong()
                            val was = posMs >= viewStartMs && posMs <= viewStartMs + win
                            setPos(p.currentPosition.toLong(), flip = was)
                        } catch (_: Exception) {}
                    }
                    if (!p.isPlaying) playing = false
                }
            }
        }
    }

    fun togglePlay() {
        val p = player ?: return
        try {
            if (playing) { p.pause(); playing = false }
            else {
                if (posMs >= durationMs - 50) { scrubTo(0); commitSeek() }
                p.start(); playing = true
            }
        } catch (_: Exception) { playing = false }
    }

    private fun setPos(ms: Long, flip: Boolean = true) {
        posMs = ms.coerceIn(0L, max(0L, durationMs))
        cueAt(posMs)?.let { selectedId = it.id }
        if (flip) {
            val win = (zoomSec * 1000f).toLong()
            if (posMs < viewStartMs || posMs > viewStartMs + (win * 0.95f).toLong()) {
                viewStartMs = max(0L, posMs - (win * 0.05f).toLong())
            }
        }
    }

    /** Move the orange line (the voice-over follows). */
    fun scrubTo(ms: Long, flip: Boolean = true) {
        lastScrubAt = System.currentTimeMillis()
        setPos(ms, flip)
        val now = System.currentTimeMillis()
        if (now - lastSeekAt > 80) { lastSeekAt = now; try { player?.seekTo(posMs, MediaPlayer.SEEK_CLOSEST) } catch (_: Exception) {} }
    }

    fun commitSeek() {
        lastSeekAt = System.currentTimeMillis()
        try { player?.seekTo(posMs, MediaPlayer.SEEK_CLOSEST) } catch (_: Exception) {}
    }

    fun tapAt(ms: Long, flip: Boolean = true) { scrubTo(ms, flip); commitSeek() }

    /** Slide the visible stretch of the timeline sideways (the orange line stays at its time). */
    fun panView(deltaMs: Float) {
        val win = (zoomSec * 1000f).toLong()
        viewStartMs = (viewStartMs + deltaMs.toLong()).coerceIn(0L, max(0L, durationMs - win / 4))
    }

    fun zoomBy(factor: Float) {
        val oldWin = zoomSec * 1000f
        zoomSec = (zoomSec / factor).coerceIn(4f, 600f)
        val newWin = zoomSec * 1000f
        viewStartMs = max(0L, (viewStartMs + (oldWin - newWin) / 2f).toLong())
        scheduleSave()
    }

    fun cueAt(ms: Long): StudioCue? = cues.firstOrNull { ms >= it.startMs && ms < it.endMs }

    // ---------------------------------------------------------------- editing
    private fun snapshot() {
        undo.add(cues)
        if (undo.size > 200) undo.removeAt(0)
        undoCount = undo.size
    }

    private fun edit(list: List<StudioCue>) {
        snapshot(); lastTextEditId = null
        cues = list
        scheduleSave()
    }

    fun editText(id: Long, text: String) {
        if (lastTextEditId != id) { snapshot(); lastTextEditId = id }
        cues = cues.map { if (it.id == id) it.copy(text = text) else it }
        scheduleSave()
    }

    /** Cuts the subtitle under the orange line. If the text cursor is inside the sentence, the words are cut there too. */
    fun split(cursor: Int, cursorCueId: Long?) {
        val c = cueAt(posMs)
        if (c == null || posMs - c.startMs < 150 || c.endMs - posMs < 150) {
            status = "Move the orange line inside a subtitle (not at its very edge), then tap Split."
            return
        }
        val t = c.text
        val useCursor = cursorCueId == c.id && cursor in 1 until t.length
        val idx = if (useCursor) cursor else {
            val frac = (posMs - c.startMs).toFloat() / (c.endMs - c.startMs)
            val guess = (t.length * frac).toInt().coerceIn(1, max(1, t.length - 1))
            val before = t.lastIndexOf(' ', guess)
            val after = t.indexOf(' ', guess)
            when {
                before <= 0 && after < 0 -> guess
                before <= 0 -> after
                after < 0 -> before
                else -> if (guess - before <= after - guess) before else after
            }
        }.coerceIn(0, t.length)
        val a = t.substring(0, idx).trim()
        val b = t.substring(idx).trim()
        val first = StudioCue(c.id, c.startMs, posMs, a)
        val second = StudioCue(nextId++, posMs, c.endMs, b)
        edit(cues.flatMap { if (it.id == c.id) listOf(first, second) else listOf(it) })
        selectedId = second.id
        status = if (useCursor) "Split at the text cursor. Now ${cues.size} subtitles." else "Split. Fix the words if needed. Now ${cues.size} subtitles."
    }

    fun addCue() {
        val p = posMs
        if (cueAt(p) != null) { status = "The orange line is on a subtitle. Move it to an empty place to add one."; return }
        val next = cues.firstOrNull { it.startMs > p }
        var end = p + 2000
        if (next != null) end = minOf(end, next.startMs)
        if (durationMs > 0) end = minOf(end, durationMs)
        if (end - p < 300) { status = "No room here for a new subtitle."; return }
        val c = StudioCue(nextId++, p, end, "New subtitle")
        edit((cues + c).sortedBy { it.startMs })
        selectedId = c.id
        status = "Subtitle added."
    }

    fun deleteSelected() {
        val id = selectedId
        if (id == null || cues.none { it.id == id }) { status = "Tap a subtitle first, then delete it."; return }
        edit(cues.filter { it.id != id })
        selectedId = null
        status = "Deleted. Now ${cues.size} subtitles."
    }

    fun undoLast() {
        if (undo.isEmpty()) { status = "Nothing to undo."; return }
        cues = undo.removeAt(undo.lastIndex)
        undoCount = undo.size
        lastTextEditId = null
        if (cues.none { it.id == selectedId }) selectedId = null
        scheduleSave()
        status = "Undone."
    }

    fun clearAll() {
        stopPlayer()
        cues = emptyList(); undo.clear(); undoCount = 0
        audioUri = null; srtUri = null; audioName = ""; srtName = ""
        selectedId = null; peaks = null; durationMs = 0; posMs = 0; viewStartMs = 0; loaded = false
        try { saveFile.delete() } catch (_: Exception) {}
        savedInfo = null
        status = "Cleared. Choose a voice-over and an SRT to start again."
    }

    private fun closed(list: List<StudioCue>): Pair<List<StudioCue>, Int> {
        val sorted = list.sortedBy { it.startMs }
        var n = 0
        val out = sorted.mapIndexed { i, c ->
            val next = sorted.getOrNull(i + 1)
            if (next != null && c.endMs != next.startMs && next.startMs > c.startMs + 50) { n++; c.copy(endMs = next.startMs) } else c
        }
        return out to n
    }

    fun closeGaps() {
        val (list, n) = closed(cues)
        if (n == 0) { status = "No gaps to close."; return }
        edit(list)
        status = "Closed $n gaps. Every subtitle now runs straight into the next one."
    }

    /** Drag one edge of a subtitle. Two subtitles that touch share the edge, so both move together. */
    fun beginDrag() { dragSnapshotTaken = false }

    fun dragEdge(id: Long, isStart: Boolean, ms: Long, snapMs: Long) {
        val list = cues
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        val c = list[i]
        val prev = list.getOrNull(i - 1)
        val next = list.getOrNull(i + 1)
        val minLen = 150L
        val out = list.toMutableList()
        if (isStart) {
            val shared = shareEdges && prev != null && c.startMs - prev.endMs <= 60
            val lo = if (prev == null) 0L else if (shared) prev.startMs + minLen else prev.endMs
            val hi = c.endMs - minLen
            var want = ms
            if (!shared && prev != null && abs(want - prev.endMs) <= snapMs) want = prev.endMs
            val b = want.coerceIn(lo, max(lo, hi))
            if (b == c.startMs) return
            if (!dragSnapshotTaken) { snapshot(); lastTextEditId = null; dragSnapshotTaken = true }
            out[i] = c.copy(startMs = b)
            if (shared) out[i - 1] = prev!!.copy(endMs = b)
        } else {
            val shared = shareEdges && next != null && next.startMs - c.endMs <= 60
            val lo = c.startMs + minLen
            val hi = if (next == null) (if (durationMs > 0) durationMs else Long.MAX_VALUE / 4)
            else if (shared) next.endMs - minLen else next.startMs
            var want = ms
            if (!shared && next != null && abs(want - next.startMs) <= snapMs) want = next.startMs
            val b = want.coerceIn(lo, max(lo, hi))
            if (b == c.endMs) return
            if (!dragSnapshotTaken) { snapshot(); lastTextEditId = null; dragSnapshotTaken = true }
            out[i] = c.copy(endMs = b)
            if (shared) out[i + 1] = next!!.copy(startMs = b)
        }
        cues = out
        scheduleSave()
    }

    // ---------------------------------------------------------------- long scenes
    fun isLong(c: StudioCue) = (c.endMs - c.startMs) > (longLimitSec * 1000f).toLong()
    fun longCount() = cues.count { isLong(it) }

    fun setLongLimit(v: Float) { longLimitSec = v; prefs.edit().putFloat("longLimit", v).apply() }
    fun changeShareEdges(v: Boolean) { shareEdges = v; prefs.edit().putBoolean("shareEdges", v).apply() }
    fun select(id: Long) { selectedId = id }
    fun changeCloseOnExport(v: Boolean) { closeOnExport = v; prefs.edit().putBoolean("closeOnExport", v).apply() }

    fun jumpTo(c: StudioCue) {
        tapAt(c.startMs + 1)
        selectedId = c.id
    }

    fun jumpToNextLong() {
        val longs = cues.filter { isLong(it) }
        if (longs.isEmpty()) { status = "No subtitle is longer than ${"%.1f".format(Locale.US, longLimitSec)} s."; return }
        val next = longs.firstOrNull { it.startMs > posMs + 500 } ?: longs.first()
        jumpTo(next)
        status = "${longs.size} long subtitles found."
    }

    // ---------------------------------------------------------------- export
    fun buildSrt(): String {
        val list = (if (closeOnExport) closed(cues).first else cues.sortedBy { it.startMs })
        val sb = StringBuilder()
        list.forEachIndexed { i, c ->
            sb.append(i + 1).append('\n')
            sb.append(srtTime(c.startMs)).append(" --> ").append(srtTime(c.endMs)).append('\n')
            sb.append(c.text.trim()).append("\n\n")
        }
        return sb.toString()
    }

    val exportName: String get() = (srtName.ifEmpty { audioName.ifEmpty { "subtitles" } }) + "_final.srt"

    fun exportTo(uri: Uri) {
        val text = buildSrt()
        val n = cues.size
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }
                status = "Exported $n subtitles" + if (closeOnExport) " (gaps closed)." else "."
            } catch (e: Exception) { status = "Export failed: ${e.message}" }
        }
    }

    // ---------------------------------------------------------------- waveform
    private fun computePeaks(uri: Uri) {
        peakJob?.cancel()
        peaks = null
        peakJob = scope.launch {
            peaksBusy = true
            delay(1500)
            val p = withContext(Dispatchers.IO) {
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                    PeakExtractor.compute(context, uri) { !isActive }
                } catch (_: Throwable) { null }
            }
            peaks = p
            peaksBusy = false
        }
    }

    fun release() {
        stopPlayer()
        scope.cancel()
    }

    companion object {
        fun srtTime(ms: Long): String {
            val m = max(0L, ms)
            return String.format(Locale.US, "%02d:%02d:%02d,%03d", m / 3_600_000, (m / 60_000) % 60, (m / 1000) % 60, m % 1000)
        }

        fun clock(ms: Long): String {
            val m = max(0L, ms)
            return String.format(Locale.US, "%d:%02d.%03d", m / 60_000, (m / 1000) % 60, m % 1000)
        }

        fun clockShort(ms: Long): String {
            val m = max(0L, ms)
            return String.format(Locale.US, "%d:%02d", m / 60_000, (m / 1000) % 60)
        }

        private val TIME = Regex("""(\d+):(\d+):(\d+)[,.](\d+)""")

        private fun parseTime(s: String): Long? {
            val m = TIME.find(s) ?: return null
            val (h, mi, se, fr) = m.destructured
            val ms = fr.take(3).padEnd(3, '0').toLong()
            return h.toLong() * 3_600_000 + mi.toLong() * 60_000 + se.toLong() * 1000 + ms
        }

        fun parseSrt(raw: String): List<StudioCue> {
            val text = raw.replace("﻿", "").replace("\r\n", "\n").replace('\r', '\n')
            val out = ArrayList<StudioCue>()
            for (block in text.split(Regex("\n\\s*\n"))) {
                val lines = block.trim().split("\n")
                val at = lines.indexOfFirst { "-->" in it }
                if (at < 0) continue
                val parts = lines[at].split("-->")
                if (parts.size < 2) continue
                val a = parseTime(parts[0]) ?: continue
                val b = parseTime(parts[1].trim().substringBefore(' ')) ?: continue
                out += StudioCue(0, a, b, lines.drop(at + 1).joinToString("\n").trim())
            }
            return out
        }
    }
}

/** Reads the whole voice-over once and keeps the loudness of every 25 ms, to draw the waveform. */
object PeakExtractor {
    const val PER_SEC = 40

    fun compute(context: Context, uri: Uri, cancelled: () -> Boolean): FloatArray? {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        var track = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break }
        }
        if (track < 0 || fmt == null) { ex.release(); return null }
        ex.selectTrack(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        try {
            val info = MediaCodec.BufferInfo()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            var peaks = FloatArray(((durUs / 1_000_000.0) * PER_SEC).toInt() + PER_SEC * 5)
            var used = 0
            var frames = 0L
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (cancelled()) return null
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(5_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5_000)
                if (oi >= 0) {
                    if (info.size > 0) {
                        val sb = codec.getOutputBuffer(oi)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val total = info.size / 2
                        val ch = max(1, channels)
                        val stride = max(1, rate / 8000)
                        var f = 0
                        val nFrames = total / ch
                        while (f < nFrames) {
                            val bucket = (((frames + f) * PER_SEC) / rate).toInt()
                            if (bucket >= peaks.size) peaks = peaks.copyOf(peaks.size * 2)
                            var m = 0
                            for (c in 0 until ch) {
                                val v = abs(sb.get(f * ch + c).toInt())
                                if (v > m) m = v
                            }
                            val fv = m / 32768f
                            if (fv > peaks[bucket]) peaks[bucket] = fv
                            if (bucket + 1 > used) used = bucket + 1
                            f += stride
                        }
                        frames += nFrames
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = codec.outputFormat
                    rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            return peaks.copyOf(max(1, used))
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            try { codec.release() } catch (_: Exception) {}
            try { ex.release() } catch (_: Exception) {}
        }
    }
}
