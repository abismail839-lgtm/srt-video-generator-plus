package com.abulolo.srtvideogenerator.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Cuts a sheet of several scenes (for example 3 x 3) into single pictures. Cropping only: no quality is lost. */
object SheetSplitter {
    private fun lum(c: Int) = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100

    private fun colDark(b: Bitmap, x: Int, y0: Int, y1: Int): Boolean {
        val step = ((y1 - y0) / 60).coerceAtLeast(1)
        var sum = 0L; var n = 0
        var y = y0
        while (y < y1) { sum += lum(b.getPixel(x, y)); n++; y += step }
        return n > 0 && sum / n < 50
    }

    private fun rowDark(b: Bitmap, y: Int, x0: Int, x1: Int): Boolean {
        val step = ((x1 - x0) / 60).coerceAtLeast(1)
        var sum = 0L; var n = 0
        var x = x0
        while (x < x1) { sum += lum(b.getPixel(x, y)); n++; x += step }
        return n > 0 && sum / n < 50
    }

    /** One cell of the grid with the thin dark lines between the pictures trimmed off. */
    fun cell(b: Bitmap, col: Int, row: Int, cols: Int, rows: Int): Bitmap {
        var x0 = b.width * col / cols
        var x1 = b.width * (col + 1) / cols
        var y0 = b.height * row / rows
        var y1 = b.height * (row + 1) / rows
        val maxX = ((x1 - x0) * 0.04f).toInt().coerceAtLeast(2)
        val maxY = ((y1 - y0) * 0.04f).toInt().coerceAtLeast(2)
        var t = 0
        while (t < maxX && x0 < x1 - 2 && colDark(b, x0, y0, y1)) { x0++; t++ }
        t = 0
        while (t < maxX && x1 > x0 + 2 && colDark(b, x1 - 1, y0, y1)) { x1--; t++ }
        t = 0
        while (t < maxY && y0 < y1 - 2 && rowDark(b, y0, x0, x1)) { y0++; t++ }
        t = 0
        while (t < maxY && y1 > y0 + 2 && rowDark(b, y1 - 1, x0, x1)) { y1--; t++ }
        // one more pixel on every side to hide anti-aliased edges
        if (x1 - x0 > 8) { x0++; x1-- }
        if (y1 - y0 > 8) { y0++; y1-- }
        return Bitmap.createBitmap(b, x0, y0, x1 - x0, y1 - y0)
    }

    fun savePng(context: Context, bmp: Bitmap, name: String, tree: Uri) {
        val resolver = context.contentResolver
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(
            tree, android.provider.DocumentsContract.getTreeDocumentId(tree)
        )
        val doc = android.provider.DocumentsContract.createDocument(resolver, parent, "image/png", "$name.png")
            ?: error("Cannot create $name")
        resolver.openOutputStream(doc)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun nameOf(context: Context, uri: Uri): String =
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: uri.lastPathSegment ?: ""
        } catch (_: Exception) { uri.lastPathSegment ?: "" }
}

@Composable
fun SplitterSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sheets by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var cols by remember { mutableStateOf("3") }
    var rows by remember { mutableStateOf("3") }
    val prefs = remember { ctx.getSharedPreferences("splitter", Context.MODE_PRIVATE) }
    var outDir by remember { mutableStateOf<Uri?>(prefs.getString("outDir", null)?.let { Uri.parse(it) }) }
    var upscale by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var status by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) {
            sheets = list.sortedBy { SheetSplitter.nameOf(ctx, it).lowercase() }
            status = ""
        }
    }

    val dirPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {}
            outDir = uri
            prefs.edit().putString("outDir", uri.toString()).apply()
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Image splitter", style = MaterialTheme.typography.titleMedium)
            Text(
                "Pick your sheets (for example 9 scenes in one picture). Each one is cut into single pictures and saved in the folder you choose. Each picture is named after its sheet: a sheet called a.png gives a-01, a-02 … Nothing is compressed: the pictures are saved as PNG.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(onClick = { picker.launch(arrayOf("image/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (sheets.isEmpty()) "Pick sheets" else "${sheets.size} sheet(s) picked – change")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = cols, onValueChange = { cols = it.filter(Char::isDigit).take(2) }, label = { Text("Columns") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = rows, onValueChange = { rows = it.filter(Char::isDigit).take(2) }, label = { Text("Rows") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                )
            }
            Button(onClick = { dirPicker.launch(null) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (outDir == null) "Choose the folder to save into" else "Save folder: ${outDir!!.lastPathSegment?.substringAfterLast(':') ?: "chosen"} – change")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Enlarge small pictures to 1920 wide (smooth, no new detail)", Modifier.weight(1f))
                Switch(checked = upscale, onCheckedChange = { upscale = it })
            }
            if (busy) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Button(
                enabled = !busy && sheets.isNotEmpty() && outDir != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val c = (cols.toIntOrNull() ?: 3).coerceIn(1, 10)
                    val r = (rows.toIntOrNull() ?: 3).coerceIn(1, 10)
                    val dir = outDir!!
                    val list = sheets
                    busy = true; progress = 0f; status = "Splitting…"
                    scope.launch {
                        try {
                            val saved = withContext(Dispatchers.IO) {
                                var count = 0
                                list.forEachIndexed { si, uri ->
                                    val sheet = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
                                        ?: error("Cannot read ${SheetSplitter.nameOf(ctx, uri)}")
                                    try {
                                        val prefix = SheetSplitter.nameOf(ctx, uri).substringBeforeLast('.').ifEmpty { "sheet${si + 1}" }
                                        status = "Sheet ${si + 1} of ${list.size}…"
                                        var n = 0
                                        for (row in 0 until r) for (col in 0 until c) {
                                            n++
                                            var piece = SheetSplitter.cell(sheet, col, row, c, r)
                                            if (upscale && piece.width < 1920) {
                                                val k = 1920f / piece.width
                                                val big = Bitmap.createScaledBitmap(piece, 1920, (piece.height * k).toInt().coerceAtLeast(1), true)
                                                piece.recycle(); piece = big
                                            }
                                            SheetSplitter.savePng(ctx, piece, "$prefix-${"%02d".format(n)}", dir)
                                            piece.recycle()
                                            count++
                                        }
                                    } finally { sheet.recycle() }
                                    progress = (si + 1f) / list.size
                                }
                                count
                            }
                            status = "Done: $saved pictures saved."
                        } catch (e: Exception) {
                            status = "Failed: ${e.message}"
                        } finally { busy = false }
                    }
                }
            ) { Text("Split and save") }
            if (status.isNotEmpty()) Text(status)
        }
    }
}
