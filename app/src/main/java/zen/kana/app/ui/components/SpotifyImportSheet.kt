package zen.kana.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import zen.kana.app.data.spotify.SpotifyImport
import zen.kana.app.data.spotify.SpotifyPlaylistInfo
import zen.kana.app.data.spotify.SpotifyRow
import zen.kana.app.ui.design.GlassSurface
import zen.kana.app.ui.design.LiquidGlassButton
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography

/**
 * Import playlist Spotify — gaya glass modern, responsif, konsisten dengan Kana.
 * Alur: tempel link → baca (HTTP embed) → preview → impor & putar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyImportSheet(
    onDismiss: () -> Unit,
    onImport: (String?, List<SpotifyRow>) -> Unit
) {
    val colors = KanaAppTheme.colors
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<SpotifyPlaylistInfo?>(null) }

    BackHandler { onDismiss() }

    fun fetch(urlOrId: String) {
        val id = SpotifyImport.parsePlaylistId(urlOrId)
        if (id == null) { error = "Link/ID playlist Spotify tidak valid"; return }
        error = null; info = null; running = true
        scope.launch {
            try {
                val result = SpotifyImport.fetchPlaylist(id)
                when {
                    result == null -> error = "Gagal membaca playlist. Pastikan playlist publik."
                    result.rows.isEmpty() -> error = "Playlist tidak berisi lagu yang bisa dibaca."
                    else -> info = result
                }
            } catch (e: Exception) {
                error = e.message ?: "Gagal import playlist"
            } finally {
                running = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Latar gradien lembut (glass feel).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to colors.accent.copy(alpha = 0.10f),
                            0.4f to colors.background,
                            1f to colors.background
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
                    .widthIn(max = 600.dp)
                    .align(Alignment.TopCenter)
            ) {
                // Top bar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = colors.textPrimary)
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        "Import Spotify",
                        style = Typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    // Hero card
                    item {
                        GlassSurface(
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.accent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = colors.accent, modifier = Modifier.size(26.dp))
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Playlist Spotify → Kana", style = Typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        "Tempel link playlist publik. Lagu akan dicocokkan dan diputar sebagai antrean.",
                                        style = Typography.bodySmall, color = colors.textMuted, lineHeight = 18.sp
                                    )
                                }
                            }
                        }
                    }

                    // Input
                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it; error = null; info = null },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = false,
                            maxLines = 3,
                            enabled = !running,
                            placeholder = { Text("https://open.spotify.com/playlist/…", color = colors.textMuted, fontSize = 13.sp) },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accent,
                                unfocusedBorderColor = colors.border,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary,
                                cursorColor = colors.accent,
                                focusedContainerColor = colors.card.copy(alpha = 0.5f),
                                unfocusedContainerColor = colors.card.copy(alpha = 0.5f)
                            ),
                            textStyle = Typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidGlassButton(
                            onClick = { fetch(url) },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(18.dp),
                            enabled = !running,
                            emphasized = true,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp)
                        ) {
                            if (running) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.background)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Membaca playlist…", color = colors.background, fontWeight = FontWeight.SemiBold)
                            } else {
                                Text("Baca Playlist", color = colors.background, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    error?.let {
                        item {
                            Spacer(modifier = Modifier.height(12.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                                    .padding(12.dp)
                            ) {
                                Text(it, color = MaterialTheme.colorScheme.error, style = Typography.bodySmall)
                            }
                        }
                    }

                    // Preview
                    info?.let { playlist ->
                        item {
                            Spacer(modifier = Modifier.height(18.dp))
                            GlassSurface(
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        playlist.name ?: "Playlist Spotify",
                                        style = Typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text("${playlist.rows.size} lagu", style = Typography.bodySmall, color = colors.accent)
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            LiquidGlassButton(
                                onClick = {
                                    onImport(playlist.name, playlist.rows)
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(18.dp),
                                emphasized = false,
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                            ) {
                                Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Putar ${playlist.rows.size} lagu", color = colors.textPrimary, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                        }

                        itemsIndexed(playlist.rows.take(60)) { index, row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${index + 1}",
                                    style = Typography.bodySmall,
                                    color = colors.textMuted,
                                    modifier = Modifier.width(26.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        row.title,
                                        style = Typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (row.artists.isNotEmpty()) {
                                        Text(
                                            row.artists.joinToString(", "),
                                            style = Typography.bodySmall,
                                            color = colors.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                row.durationSec?.let { d ->
                                    Text(
                                        "%d:%02d".format(d / 60, d % 60),
                                        style = Typography.bodySmall,
                                        color = colors.textMuted
                                    )
                                }
                            }
                        }
                        if (playlist.rows.size > 60) {
                            item {
                                Text(
                                    "+${playlist.rows.size - 60} lagu lainnya",
                                    style = Typography.bodySmall,
                                    color = colors.textMuted,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                        }
                        item { Spacer(modifier = Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}
