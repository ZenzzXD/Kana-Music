package zen.kana.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import zen.kana.app.data.artist.ArtistInfoRepository
import zen.kana.app.data.model.Track
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography

/**
 * Halaman penuh Info Penyanyi.
 * Dibuka saat user menekan nama artis. Menampilkan:
 *  - Gambar/banner artis sebagai hero + foto bulat
 *  - Nama + jumlah pendengar bulanan
 *  - "Tentang" (deskripsi artis)
 *  - Daftar lagu terpopuler (klik untuk play)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistInfoPage(
    artistName: String,
    onDismiss: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onOpenCollection: (ArtistInfoRepository.ArtistCollection) -> Unit = {}
) {
    val colors = KanaAppTheme.colors
    var profile by remember(artistName) { mutableStateOf<ArtistInfoRepository.ArtistProfile?>(null) }
    var loading by remember(artistName) { mutableStateOf(true) }
    var error by remember(artistName) { mutableStateOf<String?>(null) }
    var wikiBio by remember(artistName) { mutableStateOf<zen.kana.app.data.artist.WikipediaRepository.WikiSummary?>(null) }
    var wikiLoading by remember(artistName) { mutableStateOf(true) }

    BackHandler { onDismiss() }

    LaunchedEffect(artistName) {
        loading = true; error = null; profile = null
        try {
            profile = ArtistInfoRepository.getArtistInfo(artistName)
            if (profile == null) error = "Info artis tidak ditemukan"
        } catch (e: Exception) {
            error = e.message ?: "Gagal memuat info artis"
        } finally {
            loading = false
        }
    }

    // Bio Wikipedia dimuat paralel (sumber "Tentang" tambahan).
    LaunchedEffect(artistName) {
        wikiLoading = true; wikiBio = null
        try {
            wikiBio = zen.kana.app.data.artist.WikipediaRepository.getArtistBio(artistName)
        } catch (_: Exception) {
        } finally {
            wikiLoading = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                loading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = colors.accent)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Mencari info $artistName…", style = Typography.bodyMedium, color = colors.textMuted)
                    }
                }
                error != null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(44.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(error ?: "Gagal", style = Typography.bodyMedium, color = colors.textSecondary)
                        Spacer(modifier = Modifier.height(14.dp))
                        TextButton(onClick = onDismiss) { Text("Kembali", color = colors.accent) }
                    }
                }
                profile != null -> {
                    val p = profile!!
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        // ── Hero: banner artis dengan gradient ke background ──
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(340.dp)
                            ) {
                                if (p.thumbnail != null) {
                                    AsyncImage(
                                        model = p.thumbnail,
                                        contentDescription = p.name,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(colors.card),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.Person, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(90.dp))
                                    }
                                }
                                // Gradient agar teks terbaca.
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                0.0f to colors.background.copy(alpha = 0.15f),
                                                0.55f to colors.background.copy(alpha = 0.55f),
                                                1.0f to colors.background
                                            )
                                        )
                                )
                                // Tombol kembali.
                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier
                                        .statusBarsPadding()
                                        .padding(8.dp)
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(colors.background.copy(alpha = 0.55f))
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = colors.textPrimary)
                                }
                            }
                        }

                        // ── Nama + foto bulat + subscriber ──
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .offset(y = (-46).dp)
                            ) {
                                if (p.thumbnail != null) {
                                    AsyncImage(
                                        model = p.thumbnail,
                                        contentDescription = p.name,
                                        modifier = Modifier
                                            .size(96.dp)
                                            .clip(CircleShape),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                                Text(
                                    p.name,
                                    style = Typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!p.subscriberCount.isNullOrBlank()) {
                                        Text(p.subscriberCount!!, style = Typography.bodySmall, color = colors.textMuted)
                                        Text(" · ", style = Typography.bodySmall, color = colors.textMuted)
                                    }
                                    Text("${p.songCount} lagu", style = Typography.bodySmall, color = colors.accent)
                                }
                            }
                        }

                        // ── Tentang ──
                        if (!p.description.isNullOrBlank()) {
                            item {
                                Spacer(modifier = Modifier.height(18.dp))
                                Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                                    Text("Tentang", style = Typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        p.description!!,
                                        style = Typography.bodyMedium,
                                        color = colors.textSecondary,
                                        lineHeight = 21.sp
                                    )
                                }
                            }
                        }

                        // ── Tentang (Wikipedia) ──
                        item {
                            val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                                Spacer(modifier = Modifier.height(22.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Dari Wikipedia",
                                        style = Typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        "Sumber bebas",
                                        style = Typography.bodySmall,
                                        color = colors.textMuted
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                if (wikiLoading) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.accent
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Memuat bio Wikipedia…", style = Typography.bodySmall, color = colors.textMuted)
                                    }
                                } else if (wikiBio != null) {
                                    val w = wikiBio!!
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(containerColor = colors.card)
                                    ) {
                                        Row(modifier = Modifier.padding(14.dp)) {
                                            if (!w.thumbnailUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = w.thumbnailUrl,
                                                    contentDescription = w.title,
                                                    modifier = Modifier
                                                        .size(84.dp)
                                                        .clip(RoundedCornerShape(12.dp)),
                                                    contentScale = ContentScale.Crop
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    w.title,
                                                    style = Typography.bodyMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colors.textPrimary
                                                )
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    w.extract,
                                                    style = Typography.bodySmall,
                                                    color = colors.textSecondary,
                                                    lineHeight = 19.sp,
                                                    maxLines = 6,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { uriHandler.openUri(w.pageUrl) }
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "Baca selengkapnya di Wikipedia (${w.lang.uppercase()})",
                                                style = Typography.bodySmall,
                                                color = colors.accent,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        "Bio Wikipedia tidak ditemukan.",
                                        style = Typography.bodySmall,
                                        color = colors.textMuted
                                    )
                                }
                            }
                        }

                        // ── Album / Single & EP / Playlist ──
                        if (p.albums.isNotEmpty()) {
                            item { ArtistCollectionHeader("Album", p.albums.size) }
                            items(p.albums) { collection ->
                                ArtistCollectionRow(collection, onOpenCollection)
                            }
                        }
                        if (p.singles.isNotEmpty()) {
                            item { ArtistCollectionHeader("Single & EP", p.singles.size) }
                            items(p.singles) { collection ->
                                ArtistCollectionRow(collection, onOpenCollection)
                            }
                        }
                        if (p.playlists.isNotEmpty()) {
                            item { ArtistCollectionHeader("Playlist", p.playlists.size) }
                            items(p.playlists) { collection ->
                                ArtistCollectionRow(collection, onOpenCollection)
                            }
                        }

                        // ── Semua lagu, urut jumlah ditonton ──
                        if (p.songs.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(22.dp))
                                Text(
                                    "Lagu",
                                    style = Typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 20.dp)
                                )
                                Text(
                                    "Diurutkan dari yang paling banyak ditonton",
                                    style = Typography.bodySmall,
                                    color = colors.textMuted,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            itemsIndexed(p.songs) { index, track ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPlayTrack(track) }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${index + 1}",
                                        style = Typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textMuted,
                                        modifier = Modifier.width(26.dp)
                                    )
                                    if (track.thumbnailUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = track.thumbnailUrlForDisplay(128),
                                            contentDescription = null,
                                            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(6.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            track.title,
                                            style = Typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            track.artist,
                                            style = Typography.bodySmall,
                                            color = colors.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (track.viewCount > 0L) {
                                        Text(
                                            "${formatViewCount(track.viewCount)} x ditonton",
                                            style = Typography.bodySmall,
                                            color = colors.textMuted,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        )
                                    }
                                    Icon(
                                        Icons.Outlined.PlayArrow,
                                        contentDescription = "Putar",
                                        tint = colors.accent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }

                        item { Spacer(modifier = Modifier.height(28.dp)) }
                    }
                }
            }
        }
    }
}

/** 165_000_000 → "165 jt", 781_000 → "781 rb", 1_200_000_000 → "1,2 M". */
private fun formatViewCount(count: Long): String {
    fun compact(value: Double, unit: String): String {
        val rounded = kotlin.math.round(value * 10.0) / 10.0
        val text = if (rounded % 1.0 == 0.0) rounded.toInt().toString()
            else rounded.toString().replace('.', ',')
        return "$text $unit"
    }
    return when {
        count >= 1_000_000_000L -> compact(count / 1_000_000_000.0, "M")
        count >= 1_000_000L -> compact(count / 1_000_000.0, "jt")
        count >= 1_000L -> compact(count / 1_000.0, "rb")
        else -> count.toString()
    }
}

/** Judul bagian koleksi (Album / Single & EP / Playlist). */
@Composable
private fun ArtistCollectionHeader(title: String, count: Int) {
    val colors = KanaAppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = Typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(
            "$count",
            style = Typography.bodySmall,
            color = colors.textMuted
        )
    }
}

/** Satu baris koleksi (album/single/playlist) yang bisa dibuka. */
@Composable
private fun ArtistCollectionRow(
    collection: ArtistInfoRepository.ArtistCollection,
    onOpen: (ArtistInfoRepository.ArtistCollection) -> Unit
) {
    val colors = KanaAppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(collection) }
            .padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!collection.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = collection.thumbnailUrl,
                contentDescription = collection.title,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                collection.title,
                style = Typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!collection.subtitle.isNullOrBlank()) {
                Text(
                    collection.subtitle!!,
                    style = Typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Buka",
            tint = colors.textMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}
