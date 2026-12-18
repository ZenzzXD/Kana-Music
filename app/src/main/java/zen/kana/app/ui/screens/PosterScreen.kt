package zen.kana.app.ui.screens

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zen.kana.app.data.model.Track
import zen.kana.app.data.poster.PosterRenderer
import zen.kana.app.data.poster.PosterRepository
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography
import java.io.File
import java.io.FileOutputStream

/**
 * Halaman "Buat Poster Lagu".
 * User memilih foto + memasukkan maksimal 4 lagu, lalu poster digenerate
 * (port auralys-poster.js) dan bisa disimpan/dibagikan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosterScreen(viewModel: zen.kana.app.viewmodel.MusicViewModel, modifier: Modifier = Modifier) {
    val colors = KanaAppTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var photoUri by remember { mutableStateOf<Uri?>(null) }
    val songInputs = remember { mutableStateListOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    var resultBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf("") }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) { photoUri = uri; resultBitmap = null; errorMsg = null } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
    ) {
        Spacer(modifier = Modifier.height(18.dp))
        Text("Buat Poster Lagu", style = Typography.headlineLarge, color = colors.textPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "Pilih foto, masukkan maksimal 4 lagu. Cover diambil otomatis dari Deezer/iTunes.",
            style = Typography.bodyMedium, color = colors.textMuted
        )
        Spacer(modifier = Modifier.height(18.dp))

        // ── Foto ──
        Text("Foto", style = Typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.card)
                .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                .clickable {
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
            contentAlignment = Alignment.Center
        ) {
            val uri = photoUri
            if (uri != null) {
                val bmp = remember(uri) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Foto terpilih",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.Image, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Ketuk untuk pilih foto", style = Typography.bodyMedium, color = colors.textMuted)
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ── Lagu ──
        Text("Lagu (maks 4)", style = Typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
        Spacer(modifier = Modifier.height(8.dp))
        songInputs.forEachIndexed { index, value ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { songInputs[index] = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Judul artis (mis. Yellow Coldplay)", color = colors.textMuted, fontSize = 13.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.border,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        cursorColor = colors.accent
                    ),
                    textStyle = Typography.bodyMedium
                )
                if (songInputs.size > 1) {
                    IconButton(onClick = { songInputs.removeAt(index) }) {
                        Icon(Icons.Default.Close, contentDescription = "Hapus", tint = colors.textMuted)
                    }
                }
            }
        }
        if (songInputs.size < 4) {
            TextButton(onClick = { songInputs.add("") }) {
                Icon(Icons.Default.Add, contentDescription = null, tint = colors.accent)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Tambah lagu", color = colors.accent)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ── Tombol generate ──
        val canGenerate = photoUri != null && songInputs.any { it.isNotBlank() } && !isGenerating
        zen.kana.app.ui.design.LiquidGlassButton(
            onClick = {
                val queries = songInputs.map { it.trim() }.filter { it.isNotBlank() }.take(4)
                if (queries.isEmpty() || photoUri == null) return@LiquidGlassButton
                isGenerating = true; errorMsg = null; resultBitmap = null
                scope.launch {
                    try {
                        val photo = withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(photoUri!!)?.use { BitmapFactory.decodeStream(it) }
                        }
                        if (photo == null) { errorMsg = "Foto tidak bisa dibaca"; isGenerating = false; return@launch }
                        statusText = "Mencari lagu…"
                        val songs = mutableListOf<PosterRepository.PosterSong>()
                        queries.forEachIndexed { i, q ->
                            statusText = "Mencari lagu ${i + 1}/${queries.size}…"
                            songs.add(PosterRepository.resolveSong(q))
                        }
                        statusText = "Menggambar poster…"
                        val poster = withContext(Dispatchers.Default) {
                            PosterRenderer.render(context, photo, songs)
                        }
                        resultBitmap = poster
                        statusText = ""
                    } catch (e: Exception) {
                        errorMsg = e.message ?: "Gagal membuat poster"
                    } finally {
                        isGenerating = false
                    }
                }
            },
            enabled = canGenerate,
            emphasized = true,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(18.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)
        ) {
            if (isGenerating) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.textPrimary)
                Spacer(modifier = Modifier.width(10.dp))
                Text(statusText.ifBlank { "Memproses…" })
            } else {
                Text("Buat Poster", fontWeight = FontWeight.Bold)
            }
        }

        errorMsg?.let {
            Spacer(modifier = Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = Typography.bodySmall)
        }

        // ── Preview hasil ──
        resultBitmap?.let { bmp ->
            Spacer(modifier = Modifier.height(20.dp))
            Text("Hasil", style = Typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Poster",
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.FillWidth
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                zen.kana.app.ui.design.LiquidGlassButton(
                    onClick = { savePosterToGallery(context, bmp) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.textPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Simpan", color = colors.textPrimary)
                    }
                }
                zen.kana.app.ui.design.LiquidGlassButton(
                    onClick = { sharePoster(context, bmp) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(18.dp),
                    emphasized = true,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.textPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Bagikan", color = colors.textPrimary)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(120.dp))
    }
}

/* ── simpan ke galeri (MediaStore) ── */
private fun savePosterToGallery(context: Context, bmp: Bitmap) {
    try {
        val name = "kana_poster_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Kana")
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.use { os ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os)
            }
            android.widget.Toast.makeText(context, "Poster disimpan ke Galeri/Kana", android.widget.Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Gagal menyimpan: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/* ── bagikan poster via FileProvider ── */
private fun sharePoster(context: Context, bmp: Bitmap) {
    try {
        val dir = File(context.cacheDir, "posters").apply { mkdirs() }
        val file = File(dir, "kana_poster.png")
        FileOutputStream(file).use { os -> bmp.compress(Bitmap.CompressFormat.PNG, 100, os) }
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan poster"))
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Gagal membagikan: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}
