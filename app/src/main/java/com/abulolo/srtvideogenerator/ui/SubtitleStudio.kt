package com.abulolo.srtvideogenerator.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val ORANGE = Color(0xFFFF8A3D)

/** The Tools tab: image splitter and subtitle studio. */
@Composable
fun ToolsTab(st: StudioState, modifier: Modifier = Modifier) {
    var mode by rememberSaveable { mutableStateOf(1) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("✂ Image splitter") })
            FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("✎ Subtitle studio") })
        }
        if (mode == 0) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) { SplitterSection() }
        } else {
            SubtitleStudioScreen(st, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ToolButton(icon: String, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(icon, fontSize = 20.sp)
            Text(label, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
fun SubtitleStudioScreen(st: StudioState, modifier: Modifier = Modifier) {
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) st.pickAudio(u) }
    val srtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) st.pickSrt(u) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { u -> if (u != null) st.exportTo(u) }
    var showHelp by remember { mutableStateOf(false) }
    var showList by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    if (!st.loaded) {
        Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Subtitle studio", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { showHelp = true }) { Text("ⓘ What does everything do?") }
            }
            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (st.audioUri == null) "♪ Choose the voice-over (MP3, WAV, M4A, FLAC, OGG)" else "♪ ${st.audioName}")
            }
            OutlinedButton(onClick = { srtPicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (st.srtUri == null) "T Choose the SRT file (optional)" else "T ${st.srtName}")
            }
            Button(onClick = { st.load() }, enabled = st.audioUri != null && !st.loading, modifier = Modifier.fillMaxWidth()) {
                Text(if (st.loading) "Loading…" else "Load timeline")
            }
            st.savedInfo?.let { info ->
                OutlinedButton(onClick = { st.restore() }, enabled = !st.loading, modifier = Modifier.fillMaxWidth()) {
                    Text("↺ Continue your last session: $info")
                }
            }
            if (st.status.isNotEmpty()) Text(st.status)
        }
    } else {
        Column(modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(st.audioName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text("${st.cues.size} subtitles · ${StudioState.clockShort(st.durationMs)}", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { showHelp = true }) { Text("ⓘ") }
                Button(onClick = { exporter.launch(st.exportName) }, enabled = st.cues.isNotEmpty()) { Text("Export SRT") }
            }
            TimelineView(st, Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 8.dp, vertical = 4.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { st.togglePlay() }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(if (st.playing) "⏸" else "▶") }
                Text(StudioState.clock(st.posMs), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = if (st.durationMs > 0) st.posMs.toFloat() / st.durationMs else 0f,
                    onValueChange = { st.scrubTo((it * st.durationMs).toLong()) },
                    onValueChangeFinished = { st.commitSeek() },
                    modifier = Modifier.weight(1f)
                )
                Text(StudioState.clockShort(st.durationMs), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val sel = st.cues.firstOrNull { it.id == st.selectedId }
                val idx = if (sel != null) st.cues.indexOf(sel) + 1 else 0
                val gapLabel = run {
                    val pv = st.cues.lastOrNull { it.endMs <= st.posMs }
                    val nx = st.cues.firstOrNull { it.startMs > st.posMs }
                    if (pv != null && nx != null) "GAP: no subtitle here (${"%.2f".format(Locale.US, (nx.startMs - pv.endMs) / 1000f)} s)" else "no subtitle here"
                }
                var tfv by remember { mutableStateOf(TextFieldValue("")) }
                LaunchedEffect(sel?.id, sel?.text) {
                    val want = sel?.text ?: ""
                    if (tfv.text != want) tfv = TextFieldValue(want, selection = TextRange(want.length))
                }
                Row {
                    Text("SELECTED SUBTITLE", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    Text(
                        if (sel == null) gapLabel else "#$idx · ${StudioState.clock(sel.startMs)} – ${StudioState.clock(sel.endMs)} · ${"%.1f".format(Locale.US, (sel.endMs - sel.startMs) / 1000f)} s",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                OutlinedTextField(
                    value = tfv,
                    onValueChange = { v ->
                        tfv = v
                        if (sel != null && v.text != sel.text) st.editText(sel.id, v.text)
                    },
                    enabled = sel != null,
                    placeholder = { Text("Tap a subtitle on the timeline to edit its words here.") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Tip: tap in the words where the sentence should break, move the orange line, then tap Split. The words and the time are cut together.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton("✂", "Split", Modifier.weight(1f)) {
                        st.split(if (tfv.selection.collapsed) tfv.selection.start else -1, sel?.id)
                    }
                    ToolButton("＋", "Add", Modifier.weight(1f)) { st.addCue() }
                    ToolButton("✕", "Delete", Modifier.weight(1f), enabled = sel != null) { st.deleteSelected() }
                    ToolButton("↶", if (st.undoCount > 0) "Undo ${st.undoCount}" else "Undo", Modifier.weight(1f), enabled = st.undoCount > 0) { st.undoLast() }
                    ToolButton("⟲", "Clear", Modifier.weight(1f)) { confirmClear = true }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToolButton("⇄", "Close gaps", Modifier.weight(1f)) { st.closeGaps() }
                    ToolButton("⚠", "Next long", Modifier.weight(1f)) { st.jumpToNextLong() }
                    ToolButton("☰", "List", Modifier.weight(1f)) { showList = true }
                    ToolButton("−", "Zoom out", Modifier.weight(1f)) { st.zoomBy(0.7f) }
                    ToolButton("＋", "Zoom in", Modifier.weight(1f)) { st.zoomBy(1.4f) }
                }
                if (st.status.isNotEmpty()) Text(st.status, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Close gaps automatically when exporting", Modifier.weight(1f))
                    Switch(checked = st.closeOnExport, onCheckedChange = { st.changeCloseOnExport(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Touching subtitles move together when you drag their shared edge", Modifier.weight(1f))
                    Switch(checked = st.shareEdges, onCheckedChange = { st.changeShareEdges(it) })
                }
                Column {
                    Row {
                        Text("Long subtitle: longer than", Modifier.weight(1f))
                        Text("${"%.1f".format(Locale.US, st.longLimitSec)} s · ${st.longCount()} found")
                    }
                    Slider(value = st.longLimitSec, onValueChange = { st.setLongLimit((it * 2).toInt() / 2f) }, valueRange = 2f..15f)
                }
            }
        }
    }

    if (showHelp) HelpDialog { showHelp = false }
    if (showList) {
        AlertDialog(
            onDismissRequest = { showList = false },
            confirmButton = { TextButton(onClick = { showList = false }) { Text("Close") } },
            title = { Text("All subtitles (${st.cues.size})") },
            text = {
                Box(Modifier.heightIn(max = 460.dp)) {
                    LazyColumn {
                        itemsIndexed(st.cues, key = { _, c -> c.id }) { i, c ->
                            Text(
                                "${if (st.isLong(c)) "⚠ " else ""}#${i + 1} · ${StudioState.clockShort(c.startMs)} · ${c.text}",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().clickable { st.jumpTo(c); showList = false }.padding(vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear everything?") },
            text = { Text("This removes the voice-over, the SRT and all your edits so you can start fresh. It cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; st.clearAll() }) { Text("Clear everything") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } }
        )
    }
}

@Composable
private fun HelpDialog(onClose: () -> Unit) {
    val items = listOf(
        "Timeline" to "Subtitles are the blocks, the voice-over waveform is below. The orange line in the middle is your position.",
        "The orange line" to "Shows where you are in the voice-over. It moves by itself while it plays. Grab it (the round knob) and drag it to any place. When it reaches the end of the screen, the timeline moves on.",
        "Drag the timeline" to "Slide one finger left or right on the empty part of the timeline (the waveform, the numbers or the middle of a subtitle) to look at other parts. The orange line stays at its time.",
        "Tap" to "Tap anywhere on the timeline to put the orange line there. If you tap a subtitle, it is selected so you can edit its words.",
        "Thick left edge" to "Every subtitle has a thick bar on its left side. Drag it (in the subtitle row) to change where that subtitle starts. The right side is locked. A subtitle cannot be dragged over its neighbour, and near the neighbour the edge snaps shut, so closing a gap is easy: drag the next subtitle's left edge back.",
        "Red marks" to "A red stripe between two subtitles is a gap. When the orange line is in a gap, the box says GAP.",
        "Touching subtitles move together" to "Off: a subtitle stops at its neighbour. On: if two subtitles touch, dragging their shared edge moves both, so you can shift a split point.",
        "Pinch" to "Two fingers on the timeline: spread to zoom in (more exact), pinch to zoom out (see more).",
        "▶ / ⏸" to "Play or pause the voice-over. The slider jumps anywhere in it.",
        "✂ Split" to "Cuts the subtitle under the orange line into two. If your text cursor is in the words, the words are cut at the cursor too.",
        "＋ Add" to "Adds a new subtitle at the orange line, in an empty place (up to 2 seconds long).",
        "✕ Delete" to "Deletes the selected subtitle.",
        "↶ Undo" to "Takes back your last action. Tap again to go back further. The number is how many steps you can undo.",
        "⟲ Clear" to "Removes the voice-over, the SRT and everything, so you can start fresh. Asks first.",
        "⇄ Close gaps" to "Makes every subtitle run straight into the next one, so there is no delay before the next scene.",
        "⚠ Next long" to "Jumps to the next subtitle that is longer than the limit you set below, so you can split it.",
        "☰ List" to "Shows every subtitle. Tap one to jump to it.",
        "− / ＋ Zoom" to "Same as pinching: zoom the timeline out or in.",
        "Close gaps when exporting" to "If on, the exported SRT has no gaps between subtitles, even if you did not press Close gaps.",
        "Long subtitle limit" to "Subtitles longer than this are shown in red on the timeline and found by Next long.",
        "Export SRT" to "Saves the finished SRT file (numbered 1, 2, 3 …) where you choose.",
        "Autosave" to "Your work is saved as you go. If you close the app, choose Continue your last session next time."
    )
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("What everything does") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.forEach { (name, what) ->
                    Column {
                        Text(name, fontWeight = FontWeight.Bold)
                        Text(what, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    )
}

@Composable
private fun TimelineView(st: StudioState, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val edgePx = with(density) { 18.dp.toPx() }
    val headPx = with(density) { 26.dp.toPx() }
    val barPx = with(density) { 5.dp.toPx() }
    val thinPx = with(density) { 2.dp.toPx() }
    val rulerH = with(density) { 18.dp.toPx() }
    val handleR = with(density) { 8.dp.toPx() }
    val labelStyle = TextStyle(fontSize = 10.sp, color = cs.onSurfaceVariant)
    val blockStyle = TextStyle(fontSize = 11.sp, lineHeight = 13.sp)

    Canvas(
        modifier
            .clipToBounds()
            .background(cs.surfaceVariant.copy(alpha = 0.35f))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    fun ppm() = w / (st.zoomSec * 1000f)
                    fun msAt(x: Float) = st.viewStartMs + (x / ppm()).toLong()
                    fun xAt(ms: Long) = (ms - st.viewStartMs) * ppm()

                    // 1) the finger is on the orange line: drag the line
                    val onHead = abs(down.position.x - xAt(st.posMs)) <= headPx
                    // 2) the finger is on the thick LEFT edge of a subtitle: drag its start
                    var edgeId: Long? = null
                    if (!onHead) {
                        val trackTop = rulerH + 4f
                        val trackBottom = trackTop + (size.height - rulerH) * 0.55f
                        if (down.position.y in trackTop..trackBottom) {
                            var best = Float.MAX_VALUE
                            for (c in st.cues) {
                                val xs = xAt(c.startMs)
                                if (xs < -edgePx || xs > w + edgePx) continue
                                val ds = abs(down.position.x - xs)
                                if (ds <= edgePx && ds < best) { best = ds; edgeId = c.id }
                            }
                        }
                    }
                    edgeId?.let { st.select(it) }
                    val eid = edgeId
                    st.beginDrag()
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            moved = true
                            val z = event.calculateZoom()
                            if (z != 1f) { st.zoomBy(z); event.changes.forEach { it.consume() } }
                            continue
                        }
                        val c = pressed[0]
                        if (abs(c.position.x - down.position.x) > viewConfiguration.touchSlop) moved = true
                        if (moved) {
                            when {
                                onHead -> st.scrubTo(msAt(c.position.x), flip = false)
                                eid != null -> st.dragEdge(eid, true, msAt(c.position.x), (edgePx / ppm()).toLong())
                                else -> {
                                    val dx = c.positionChange().x
                                    if (dx != 0f) st.panView(-dx / ppm())
                                }
                            }
                            c.consume()
                        }
                    }
                    if (!moved) st.tapAt(msAt(down.position.x), flip = false) else if (onHead) st.commitSeek()
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val ppm = w / (st.zoomSec * 1000f)
        val tL = st.viewStartMs.toFloat()
        val tR = tL + w / ppm
        fun xOf(ms: Float) = (ms - tL) * ppm

        val trackTop = rulerH + 4f
        val trackH = (h - rulerH) * 0.55f
        val waveTop = trackTop + trackH + 8f
        val waveBottom = h - 2f
        val waveMid = (waveTop + waveBottom) / 2f

        // ruler
        val steps = floatArrayOf(1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f, 600f)
        val stepSec = steps.firstOrNull { it * 1000f * ppm >= 80f } ?: 600f
        var t = (kotlin.math.floor(tL / (stepSec * 1000f)) * stepSec * 1000f)
        while (t < tR) {
            val x = xOf(t)
            if (t >= 0) {
                drawLine(cs.outline, Offset(x, 0f), Offset(x, rulerH - 4f), 1f)
                val lx = x + 3f
                if (lx >= 0f && lx < w - 30f) try {
                    drawText(measurer, StudioState.clockShort(t.toLong()), Offset(lx, 0f), labelStyle, size = Size(min(70f, w - lx), rulerH))
                } catch (_: Throwable) {
                }
            }
            t += stepSec * 1000f
        }

        // gaps between subtitles are marked, so you can see and close them
        for (gi in 0 until st.cues.size - 1) {
            val g0 = st.cues[gi].endMs
            val g1 = st.cues[gi + 1].startMs
            if (g1 - g0 < 30 || g1 < tL || g0 > tR) continue
            val gx0 = xOf(g0.toFloat())
            val gx1 = xOf(g1.toFloat())
            drawRect(cs.error.copy(alpha = 0.30f), Offset(gx0, trackTop), Size(max(2f, gx1 - gx0), trackH))
        }

        // subtitle blocks: thick left edge (can be dragged), thin right edge (locked)
        for (c in st.cues) {
            if (c.endMs < tL || c.startMs > tR) continue
            val x0 = xOf(c.startMs.toFloat()) + 1f
            val x1 = xOf(c.endMs.toFloat()) - 1f
            val bw = max(2f, x1 - x0)
            val isSel = c.id == st.selectedId
            val long = st.isLong(c)
            val fill = when { isSel -> cs.primary; long -> cs.errorContainer; else -> cs.primaryContainer }
            val ink = when { isSel -> cs.onPrimary; long -> cs.onErrorContainer; else -> cs.onPrimaryContainer }
            drawRoundRect(fill, Offset(x0, trackTop), Size(bw, trackH), CornerRadius(4f, 4f))
            val barColor = when { isSel -> ORANGE; long -> cs.error; else -> cs.primary }
            drawRoundRect(barColor, Offset(x0, trackTop), Size(min(barPx, bw / 2f), trackH), CornerRadius(2f, 2f))
            drawRect(cs.outline, Offset(x0 + bw - min(thinPx, bw / 2f), trackTop), Size(min(thinPx, bw / 2f), trackH))
            if (long && !isSel) drawRoundRect(cs.error, Offset(x0, trackTop), Size(bw, trackH), CornerRadius(4f, 4f), style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
            if (bw > 36f) try {
                drawText(
                    measurer, c.text, Offset(x0 + barPx + 2f, trackTop + 3f), blockStyle.copy(color = ink),
                    overflow = TextOverflow.Ellipsis, softWrap = true,
                    maxLines = max(1, ((trackH - 6f) / 13.sp.toPx()).toInt()),
                    size = Size(max(10f, bw - barPx - 6f), trackH - 6f)
                )
            } catch (_: Throwable) {
            }
            if (isSel) drawCircle(ORANGE, handleR, Offset(x0, trackTop + trackH / 2f))
        }

        // waveform
        val pk = st.peaks
        if (pk != null && pk.isNotEmpty()) try {
            val half = (waveBottom - waveTop) / 2f
            var px = 0f
            while (px < w) {
                val t0 = tL + px / ppm
                val t1 = tL + (px + 2f) / ppm
                if (t0 >= 0f) {
                    val b0 = ((t0 / 1000f) * PeakExtractor.PER_SEC).toInt().coerceIn(0, pk.size - 1)
                    val b1 = ((t1 / 1000f) * PeakExtractor.PER_SEC).toInt().coerceIn(b0, pk.size - 1)
                    var m = 0f
                    val stride = max(1, (b1 - b0) / 40)
                    var b = b0
                    while (b <= b1) { if (pk[b] > m) m = pk[b]; b += stride }
                    val a = max(1f, min(1f, m * 1.6f) * half)
                    drawLine(cs.primary.copy(alpha = 0.8f), Offset(px, waveMid - a), Offset(px, waveMid + a), 2f)
                }
                px += 2f
            }
        } catch (_: Throwable) {
        } else if (st.peaksBusy) {
            try { drawText(measurer, "Drawing the waveform…", Offset(8f, waveTop + 4f), labelStyle, size = Size(max(10f, w - 16f), 20f)) } catch (_: Throwable) {}
        }

        // the orange line (grab it and drag)
        val hx = xOf(st.posMs.toFloat())
        if (hx >= -20f && hx <= w + 20f) {
            drawLine(ORANGE, Offset(hx, 0f), Offset(hx, h), 3f)
            val tri = Path().apply {
                moveTo(hx - 9f, 0f); lineTo(hx + 9f, 0f); lineTo(hx, 14f); close()
            }
            drawPath(tri, ORANGE)
            drawCircle(ORANGE, handleR + 2f, Offset(hx, waveMid))
        }
    }
}
