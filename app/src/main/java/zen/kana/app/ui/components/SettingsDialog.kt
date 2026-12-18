package zen.kana.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.ForkRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import zen.kana.app.BuildConfig
import zen.kana.app.R
import zen.kana.app.data.settings.AppLanguage
import zen.kana.app.data.settings.AudioQuality
import zen.kana.app.data.settings.AudioSubQuality
import zen.kana.app.data.settings.LyricsLanguage
import zen.kana.app.data.lyrics.providers.LyricsProviderId
import zen.kana.app.data.lyrics.providers.LyricsSelectionMode
import zen.kana.app.data.settings.SettingsManager
import zen.kana.app.data.settings.ThemeMode
import zen.kana.app.data.update.UpdateInfo
import zen.kana.app.data.update.UpdateManager
import zen.kana.app.ui.screens.DeveloperPage
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography
import kotlinx.coroutines.launch

@Composable
fun SettingsDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val viewContext = LocalView.current.context
    val colors = KanaAppTheme.colors
    val scope = rememberCoroutineScope()
    val settingsManager = remember {
        runCatching { SettingsManager.getInstance() }.getOrElse { SettingsManager.init(context) }
    }

    val currentTheme by settingsManager.themeMode.collectAsState()
    val currentAccent by settingsManager.accentColor.collectAsState()
    val currentInterfaceStyle by settingsManager.interfaceStyle.collectAsState()
    val currentLanguage by settingsManager.language.collectAsState()
    val currentLyricsLanguage by settingsManager.lyricsLanguage.collectAsState()
    val currentQuality by settingsManager.audioQuality.collectAsState()
    val currentSubQuality by settingsManager.audioSubQuality.collectAsState()
    val autoTranslate by settingsManager.autoTranslate.collectAsState()
    val islandEnabled by settingsManager.islandEnabled.collectAsState()
    val showStreamInfo by settingsManager.showStreamInfo.collectAsState()
    val islandOverlayEnabled by settingsManager.islandOverlayEnabled.collectAsState()
    var showDeveloperPage by rememberSaveable { mutableStateOf(false) }
    val downloadTreeUri by settingsManager.downloadTreeUri.collectAsState()
    val lyricsSelectionMode by settingsManager.lyricsSelectionMode.collectAsState()
    val lyricsManualProvider by settingsManager.lyricsManualProvider.collectAsState()
    val lyricsAutoOrder by settingsManager.lyricsAutoOrder.collectAsState()
    val lyricsProviderEnabled by settingsManager.lyricsProviderEnabled.collectAsState()
    var showLyricsProviderPicker by remember { mutableStateOf(false) }
    val downloadSubQuality by settingsManager.downloadSubQuality.collectAsState()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            settingsManager.setDownloadTreeUri(uri.toString())
            Toast.makeText(context, context.getString(R.string.settings_offline_folder_saved), Toast.LENGTH_SHORT).show()
        }
    }

    val calculatingLabel = stringResource(R.string.common_calculating)
    var cacheSize by remember { mutableStateOf(calculatingLabel) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var foundUpdateInfo by remember { mutableStateOf<UpdateInfo?>(null) }

    var showAudioQualityPicker by remember { mutableStateOf(false) }
    var showDownloadQualityPicker by remember { mutableStateOf(false) }
    var showAppLangPicker by remember { mutableStateOf(false) }
    var showLyricsLangPicker by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    LaunchedEffect(Unit) {
        cacheSize = settingsManager.getFormattedCacheSizeAsync()
    }

    val isIndonesianLocale = remember(currentLanguage) {
        val loc = settingsManager.resolveEffectiveLocale(currentLanguage).language.lowercase()
        loc == "in" || loc == "id"
    }

    val currentLangLabel = when (currentLanguage) {
        AppLanguage.SYSTEM -> stringResource(R.string.lang_system)
        AppLanguage.INDONESIAN -> stringResource(R.string.lang_id)
        AppLanguage.ENGLISH -> stringResource(R.string.lang_en)
        else -> currentLanguage.displayName
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        LaunchedEffect(dialogView) {
            val window = (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                ?: return@LaunchedEffect
            window.setLayout(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = colors.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = Typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(colors.card)
                            .border(1.dp, colors.border.copy(alpha = 0.6f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 28.dp)
                ) {
                    SettingsSectionHeader(text = stringResource(R.string.settings_section_audio_offline))
                    SettingsGroupCard {
                        SettingsActionRow(
                            icon = Icons.Outlined.GraphicEq,
                            title = stringResource(R.string.settings_audio_quality),
                            subtitle = "${stringResource(currentQuality.titleRes)} • ${currentSubQuality.badge}",
                            onClick = { showAudioQualityPicker = true }
                        )
                        SettingsRowDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.GraphicEq,
                            title = stringResource(R.string.settings_equalizer),
                            subtitle = stringResource(R.string.settings_equalizer_desc),
                            onClick = { showEqualizerSheet = true }
                        )
                        SettingsRowDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                SettingsIconBadge(icon = Icons.Outlined.GraphicEq)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.settings_stream_info),
                                        style = Typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_stream_info_desc),
                                        style = Typography.bodySmall,
                                        color = colors.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            zen.kana.app.ui.design.CupertinoSwitch(
                                checked = showStreamInfo,
                                onCheckedChange = { settingsManager.setShowStreamInfo(it) }
                            )
                        }
                        SettingsRowDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.Download,
                            title = stringResource(R.string.settings_download_quality),
                            subtitle = downloadSubQuality.badge,
                            onClick = { showDownloadQualityPicker = true }
                        )
                        SettingsRowDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.FolderOpen,
                            title = stringResource(R.string.settings_offline_folder),
                            subtitle = downloadTreeUri?.let {
                                runCatching { Uri.parse(it).lastPathSegment }.getOrNull() ?: it
                            } ?: stringResource(R.string.settings_offline_folder_default),
                            onClick = { folderPickerLauncher.launch(null) },
                            trailing = if (downloadTreeUri != null) {
                                {
                                    Text(
                                        text = stringResource(R.string.settings_action_reset),
                                        style = Typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.accent,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { settingsManager.setDownloadTreeUri(null) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            } else null
                        )
                        SettingsRowDivider()
                        SettingsActionRow(
                            icon = Icons.Outlined.DeleteOutline,
                            title = stringResource(R.string.settings_cache),
                            subtitle = stringResource(R.string.settings_cache_size, cacheSize),
                            onClick = {
                                scope.launch {
                                    val success = settingsManager.clearCacheAsync()
                                    if (success) {
                                        cacheSize = settingsManager.getFormattedCacheSizeAsync()
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.settings_cache_cleared),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            trailing = {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(colors.surface)
                                        .border(1.dp, colors.border, RoundedCornerShape(50))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_cache_clear),
                                        style = Typography.labelSmall,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    SettingsSectionHeader(text = stringResource(R.string.settings_section_appearance_lang))
                    SettingsGroupCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                SettingsIconBadge(icon = Icons.Outlined.Palette)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.settings_theme),
                                    style = Typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary
                                )
                            }

                            val sysThemeLabel = stringResource(R.string.settings_theme_short_system)
                            val darkThemeLabel = stringResource(R.string.settings_theme_short_dark)
                            val lightThemeLabel = stringResource(R.string.settings_theme_short_light)
                            zen.kana.app.ui.design.CupertinoSegmentedControl(
                                options = listOf(ThemeMode.SYSTEM, ThemeMode.DARK, ThemeMode.LIGHT),
                                selected = currentTheme,
                                onSelect = { settingsManager.setThemeMode(it) },
                                label = { mode ->
                                    when (mode) {
                                        ThemeMode.SYSTEM -> sysThemeLabel
                                        ThemeMode.DARK -> darkThemeLabel
                                        ThemeMode.LIGHT -> lightThemeLabel
                                    }
                                }
                            )
                        }

                        SettingsRowDivider()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                SettingsIconBadge(icon = Icons.Outlined.Palette)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Gaya Antarmuka",
                                    style = Typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary
                                )
                            }
                            zen.kana.app.ui.design.CupertinoSegmentedControl(
                                options = zen.kana.app.data.settings.InterfaceStyle.values().toList(),
                                selected = currentInterfaceStyle,
                                onSelect = { settingsManager.setInterfaceStyle(it) },
                                label = { style ->
                                    when (style) {
                                        zen.kana.app.data.settings.InterfaceStyle.KURO -> "Klasik"
                                        zen.kana.app.data.settings.InterfaceStyle.LIQUID_GLASS -> "Liquid Glass"
                                    }
                                }
                            )
                        }

                        SettingsRowDivider()

                        AccentColorRow(
                            selected = currentAccent,
                            onSelect = { settingsManager.setAccentColor(it) }
                        )

                        SettingsRowDivider()

                        SettingsActionRow(
                            icon = Icons.Outlined.Language,
                            title = stringResource(R.string.settings_language),
                            subtitle = currentLangLabel,
                            onClick = { showAppLangPicker = true }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    SettingsSectionHeader(text = stringResource(R.string.settings_section_lyrics))
                    SettingsGroupCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                SettingsIconBadge(icon = Icons.Outlined.Translate)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.settings_lyrics_trans),
                                        style = Typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_lyrics_trans_desc),
                                        style = Typography.bodySmall,
                                        color = colors.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            zen.kana.app.ui.design.CupertinoSwitch(
                                checked = autoTranslate,
                                onCheckedChange = { settingsManager.setAutoTranslate(it) }
                            )
                        }

                        AnimatedVisibility(visible = autoTranslate) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                SettingsRowDivider()
                                SettingsActionRow(
                                    icon = Icons.Outlined.Language,
                                    title = stringResource(R.string.settings_lyrics_target_lang),
                                    subtitle = "${currentLyricsLanguage.displayName} (${currentLyricsLanguage.deeplCode.uppercase()})",
                                    onClick = { showLyricsLangPicker = true }
                                )
                            }
                        }

                        SettingsRowDivider()
                        val providerSubtitle = if (lyricsSelectionMode == LyricsSelectionMode.MANUAL) {
                            "${lyricsManualProvider?.displayName ?: "None"} (Manual)"
                        } else {
                            val enabledCount = lyricsAutoOrder.count { lyricsProviderEnabled[it] ?: true }
                            "Auto • $enabledCount providers"
                        }
                        SettingsActionRow(
                            icon = Icons.Outlined.Dns,
                            title = "Lyrics Providers",
                            subtitle = providerSubtitle,
                            onClick = { showLyricsProviderPicker = true }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    SettingsSectionHeader(text = stringResource(R.string.settings_section_island))
                    SettingsGroupCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                SettingsIconBadge(icon = Icons.Outlined.PictureInPictureAlt)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.settings_island_app),
                                        style = Typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_island_app_desc),
                                        style = Typography.bodySmall,
                                        color = colors.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            zen.kana.app.ui.design.CupertinoSwitch(
                                checked = islandEnabled,
                                onCheckedChange = { settingsManager.setIslandEnabled(it) }
                            )
                        }

                        SettingsRowDivider()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                SettingsIconBadge(icon = Icons.Outlined.Layers)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.settings_island_overlay),
                                        style = Typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_island_overlay_desc),
                                        style = Typography.bodySmall,
                                        color = colors.textMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            zen.kana.app.ui.design.CupertinoSwitch(
                                checked = islandOverlayEnabled,
                                onCheckedChange = { enabled ->
                                    settingsManager.setIslandOverlayEnabled(enabled)
                                    if (enabled && !android.provider.Settings.canDrawOverlays(context)) {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${context.packageName}")
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                    }
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    SettingsSectionHeader(text = stringResource(R.string.settings_section_about))
                    SettingsGroupCard {
                        SettingsActionRow(
                            icon = Icons.Outlined.Info,
                            title = stringResource(R.string.settings_update),
                            subtitle = updateStatusMessage ?: "v${BuildConfig.VERSION_NAME}",
                            onClick = {
                                if (!isCheckingUpdate) {
                                    scope.launch {
                                        isCheckingUpdate = true
                                        updateStatusMessage = context.getString(R.string.settings_update_checking)
                                        val update = UpdateManager.getInstance(context).checkForUpdate(force = true)
                                        isCheckingUpdate = false
                                        if (update != null) {
                                            foundUpdateInfo = update
                                            updateStatusMessage = context.getString(
                                                R.string.settings_update_found,
                                                update.versionName
                                            )
                                        } else {
                                            updateStatusMessage = context.getString(R.string.settings_update_latest)
                                        }
                                    }
                                }
                            },
                            trailing = {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(colors.surface)
                                        .border(1.dp, colors.border, RoundedCornerShape(50))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (isCheckingUpdate) "…" else stringResource(R.string.settings_update_check),
                                        style = Typography.labelSmall,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    SettingsSectionHeader(text = stringResource(R.string.settings_section_developers))
                    SettingsGroupCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDeveloperPage = true }
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DeveloperAvatar()
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "ZennzDev",
                                        style = Typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(colors.accent.copy(alpha = 0.14f))
                                            .border(1.dp, colors.accent.copy(alpha = 0.35f), CircleShape)
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.settings_developer_badge),
                                            fontSize = 8.sp,
                                            letterSpacing = 1.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.accent
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = stringResource(R.string.settings_developer_role),
                                    style = Typography.bodySmall,
                                    color = colors.textMuted
                                )
                            }
                        }

                        SettingsRowDivider()

                        SettingsActionRow(
                            icon = Icons.Outlined.ForkRight,
                            title = stringResource(R.string.settings_fork_title),
                            subtitle = "github.com/ayashiiiyo/kuro",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://github.com/ayashiiiyo/kuro")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            trailing = {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInNew,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Kana v${BuildConfig.VERSION_NAME} • Media3 & Jetpack Compose",
                            style = Typography.labelSmall,
                            fontSize = 11.sp,
                            color = colors.textSecondary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.settings_about_desc),
                            style = Typography.labelSmall,
                            fontSize = 10.sp,
                            color = colors.textMuted
                        )
                    }
                }
            }
        }
    }

    if (showDeveloperPage) {
        DeveloperPage(onDismiss = { showDeveloperPage = false })
    }

    if (showEqualizerSheet) {
        EqualizerSheet(onDismiss = { showEqualizerSheet = false })
    }

    if (showAudioQualityPicker) {
        AlertDialog(
            onDismissRequest = { showAudioQualityPicker = false },
            containerColor = colors.surface.copy(alpha = 0.96f),
            title = {
                Text(
                    text = stringResource(R.string.settings_audio_quality),
                    style = Typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioQuality.values().forEach { quality ->
                        val isSelected = currentQuality == quality
                        val subOptions = remember(quality) { AudioSubQuality.optionsFor(quality) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isSelected) colors.card else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (isSelected) colors.accent else colors.border,
                                    RoundedCornerShape(14.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { settingsManager.setAudioQuality(quality) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(quality.titleRes),
                                        style = Typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = stringResource(quality.descRes),
                                        style = Typography.bodySmall,
                                        color = colors.textMuted
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = stringResource(R.string.common_selected),
                                        tint = colors.accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            AnimatedVisibility(visible = isSelected && subOptions.size > 1) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    HorizontalDivider(color = colors.border.copy(alpha = 0.6f))
                                    subOptions.forEach { sub ->
                                        val isSubSelected = currentSubQuality == sub
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (isSubSelected) colors.surface else Color.Transparent)
                                                .border(
                                                    1.dp,
                                                    if (isSubSelected) colors.accent.copy(alpha = 0.85f) else colors.border.copy(alpha = 0.45f),
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .clickable { settingsManager.setAudioSubQuality(sub) }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = sub.badge,
                                                    style = Typography.bodySmall,
                                                    fontWeight = if (isSubSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                    color = colors.textPrimary
                                                )
                                                Text(
                                                    text = if (isIndonesianLocale) sub.subtitleId else sub.subtitleEn,
                                                    style = Typography.labelSmall,
                                                    color = colors.textMuted
                                                )
                                            }
                                            if (isSubSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = colors.accent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioQualityPicker = false }) {
                    Text(stringResource(R.string.action_close), color = colors.textPrimary)
                }
            }
        )
    }

    if (showDownloadQualityPicker) {
        AlertDialog(
            onDismissRequest = { showDownloadQualityPicker = false },
            containerColor = colors.surface.copy(alpha = 0.96f),
            title = {
                Text(
                    text = stringResource(R.string.settings_download_quality),
                    style = Typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(AudioSubQuality.values().toList()) { sub ->
                        val selected = sub == downloadSubQuality
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) colors.card else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (selected) colors.accent else colors.border,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    settingsManager.setDownloadSubQuality(sub)
                                    showDownloadQualityPicker = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.badge,
                                    style = Typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = if (isIndonesianLocale) sub.subtitleId else sub.subtitleEn,
                                    style = Typography.labelSmall,
                                    color = colors.textMuted
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadQualityPicker = false }) {
                    Text(stringResource(R.string.action_close), color = colors.textPrimary)
                }
            }
        )
    }

    if (showAppLangPicker) {
        AlertDialog(
            onDismissRequest = { showAppLangPicker = false },
            title = {
                Text(
                    text = stringResource(R.string.settings_choose_language),
                    style = Typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(AppLanguage.values().toList()) { lang ->
                        val isSelected = currentLanguage == lang
                        val label = when (lang) {
                            AppLanguage.SYSTEM -> stringResource(R.string.lang_system)
                            AppLanguage.INDONESIAN -> stringResource(R.string.lang_id)
                            AppLanguage.ENGLISH -> stringResource(R.string.lang_en)
                            else -> lang.displayName
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) colors.card else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (isSelected) colors.accent else colors.border,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    settingsManager.setLanguage(lang)
                                    showAppLangPicker = false
                                    var ctx: Context? = viewContext
                                    while (ctx is ContextWrapper && ctx !is Activity) {
                                        ctx = ctx.baseContext
                                    }
                                    (ctx as? Activity)?.recreate()
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = label,
                                style = Typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = colors.textPrimary
                            )
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = stringResource(R.string.common_selected),
                                        tint = colors.background,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppLangPicker = false }) {
                    Text(stringResource(R.string.action_close), color = colors.textPrimary)
                }
            },
            containerColor = colors.surface.copy(alpha = 0.96f)
        )
    }

    if (showLyricsLangPicker) {
        LyricsLanguagePickerDialog(
            currentLyricsLanguage = currentLyricsLanguage,
            onSelectLanguage = { selected ->
                settingsManager.setLyricsLanguage(selected)
                showLyricsLangPicker = false
            },
            onDismiss = { showLyricsLangPicker = false }
        )
    }

    if (showLyricsProviderPicker) {
        LyricsProviderPickerDialog(
            selectionMode = lyricsSelectionMode,
            manualProvider = lyricsManualProvider,
            autoOrder = lyricsAutoOrder,
            enabledMap = lyricsProviderEnabled,
            onSetMode = { settingsManager.setLyricsSelectionMode(it) },
            onSetManual = { settingsManager.setLyricsManualProvider(it) },
            onMoveUp = { settingsManager.moveLyricsProviderUp(it) },
            onMoveDown = { settingsManager.moveLyricsProviderDown(it) },
            onToggleEnabled = { id, enabled -> settingsManager.setLyricsProviderEnabled(id, enabled) },
            onResetOrder = { settingsManager.resetLyricsProviderOrder() },
            onDismiss = { showLyricsProviderPicker = false }
        )
    }

    if (foundUpdateInfo != null) {
        UpdateDialog(
            updateInfo = foundUpdateInfo!!,
            onDownloadClick = {
                UpdateManager.getInstance(context).startDownloadAndInstall(foundUpdateInfo!!)
                foundUpdateInfo = null
            },
            onDismiss = {
                foundUpdateInfo = null
            }
        )
    }
}

@Composable
private fun SettingsSectionHeader(text: String) {
    val colors = KanaAppTheme.colors
    Text(
        text = text,
        style = Typography.labelSmall,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.1.sp,
        color = colors.textMuted,
        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
    )
}

@Composable
private fun SettingsGroupCard(
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = KanaAppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.6f), RoundedCornerShape(20.dp)),
        content = content
    )
}

@Composable
private fun SettingsRowDivider() {
    val colors = KanaAppTheme.colors
    HorizontalDivider(
        color = colors.border.copy(alpha = 0.5f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(start = 62.dp)
    )
}

/** Baris pemilih warna aksen: label + deretan swatch warna. */
@Composable
private fun AccentColorRow(
    selected: zen.kana.app.data.settings.AccentColor,
    onSelect: (zen.kana.app.data.settings.AccentColor) -> Unit
) {
    val colors = KanaAppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingsIconBadge(icon = Icons.Outlined.Palette)
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Warna Aksen",
                style = Typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = selected.displayName,
                style = Typography.bodySmall,
                color = colors.textMuted
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        val options = zen.kana.app.data.settings.AccentColor.values().toList()
        options.chunked(5).forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowOptions.forEach { option ->
                    val swatch = androidx.compose.ui.graphics.Color(
                        if (colors.isDark) option.darkColor else option.lightColor
                    )
                    val isSelected = option == selected
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(swatch)
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) colors.textPrimary else colors.border.copy(alpha = 0.7f),
                                shape = androidx.compose.foundation.shape.CircleShape
                            )
                            .clickable { onSelect(option) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = option.displayName,
                                tint = if (colors.isDark) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SettingsIconBadge(icon: ImageVector) {
    val colors = KanaAppTheme.colors
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = KanaAppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            SettingsIconBadge(icon = icon)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = Typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Text(
                    text = subtitle,
                    style = Typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun LyricsLanguagePickerDialog(
    currentLyricsLanguage: LyricsLanguage,
    onSelectLanguage: (LyricsLanguage) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = KanaAppTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = stringResource(R.string.settings_lyrics_target_lang),
                    style = Typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "DeepL Multi-Language Translator",
                    style = Typography.bodySmall,
                    color = colors.textMuted
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(LyricsLanguage.values().toList()) { lang ->
                    val isSelected = currentLyricsLanguage == lang
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) colors.card else Color.Transparent)
                            .border(
                                1.dp,
                                if (isSelected) colors.accent else colors.border,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectLanguage(lang) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = lang.displayName,
                                style = Typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "DeepL · ${lang.deeplCode.uppercase()}",
                                style = Typography.labelSmall,
                                color = colors.textMuted
                            )
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = stringResource(R.string.common_selected),
                                    tint = colors.background,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = colors.textPrimary)
            }
        },
        containerColor = colors.surface.copy(alpha = 0.96f)
    )
}

@Composable
fun LyricsProviderPickerDialog(
    selectionMode: LyricsSelectionMode,
    manualProvider: LyricsProviderId?,
    autoOrder: List<LyricsProviderId>,
    enabledMap: Map<LyricsProviderId, Boolean>,
    onSetMode: (LyricsSelectionMode) -> Unit,
    onSetManual: (LyricsProviderId?) -> Unit,
    onMoveUp: (LyricsProviderId) -> Unit,
    onMoveDown: (LyricsProviderId) -> Unit,
    onToggleEnabled: (LyricsProviderId, Boolean) -> Unit,
    onResetOrder: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = KanaAppTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = "Lyrics Providers",
                    style = Typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = if (selectionMode == LyricsSelectionMode.AUTO)
                        "Auto: use priority order" else
                        "Manual: ${manualProvider?.displayName ?: "none"} only",
                    style = Typography.bodySmall,
                    color = colors.textMuted
                )
            }
        },
        text = {
            Column {
                // Mode toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Selection Mode",
                        style = Typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = selectionMode == LyricsSelectionMode.AUTO,
                            onClick = { onSetMode(LyricsSelectionMode.AUTO) },
                            label = { Text("Auto") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accent,
                                selectedLabelColor = colors.background
                            )
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        FilterChip(
                            selected = selectionMode == LyricsSelectionMode.MANUAL,
                            onClick = { onSetMode(LyricsSelectionMode.MANUAL) },
                            label = { Text("Manual") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accent,
                                selectedLabelColor = colors.background
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (selectionMode == LyricsSelectionMode.AUTO) {
                    // Auto mode: show all providers in priority order with move buttons.
                    Text(
                        text = "Priority order (drag arrows to reorder)",
                        style = Typography.bodySmall,
                        color = colors.textMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        itemsIndexed(autoOrder) { index, id ->
                            val isEnabled = enabledMap[id] ?: true
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${index + 1}.",
                                    style = Typography.bodySmall,
                                    color = colors.textMuted,
                                    modifier = Modifier.width(22.dp)
                                )
                                Text(
                                    text = id.displayName,
                                    style = Typography.bodyMedium,
                                    color = if (isEnabled) colors.textPrimary else colors.textMuted,
                                    modifier = Modifier.weight(1f)
                                )
                                // Move up
                                IconButton(
                                    onClick = { onMoveUp(id) },
                                    enabled = index > 0
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Move up",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                // Move down
                                IconButton(
                                    onClick = { onMoveDown(id) },
                                    enabled = index < autoOrder.size - 1
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Move down",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                // Enable/disable toggle
                                zen.kana.app.ui.design.CupertinoSwitch(
                                    checked = isEnabled,
                                    onCheckedChange = { onToggleEnabled(id, it) }
                                )
                            }
                            if (index < autoOrder.size - 1) {
                                HorizontalDivider(color = colors.textMuted.copy(alpha = 0.2f))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onResetOrder) {
                        Text("Reset to default order", color = colors.accent)
                    }
                } else {
                    // Manual mode: pick one provider.
                    Text(
                        text = "Select primary provider",
                        style = Typography.bodySmall,
                        color = colors.textMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        items(LyricsProviderId.values().toList()) { id ->
                            val isSelected = manualProvider == id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSetManual(id) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { onSetManual(id) },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = colors.accent
                                    )
                                )
                                Text(
                                    text = id.displayName,
                                    style = Typography.bodyMedium,
                                    color = if (isSelected) colors.textPrimary else colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close), color = colors.textPrimary)
            }
        },
        containerColor = colors.surface.copy(alpha = 0.96f)
    )
}

@Composable
private fun DeveloperAvatar() {
    val colors = KanaAppTheme.colors
    val brush = remember(colors.accent) {
        Brush.linearGradient(
            colors = listOf(colors.accent, Color(0xFFBF5AF2))
        )
    }
    Box(
        modifier = Modifier
            .size(52.dp)
            .border(2.dp, brush, CircleShape)
            .padding(3.dp)
            .clip(CircleShape)
    ) {
        Image(
            painter = painterResource(R.drawable.developer_avatar),
            contentDescription = "ZennzDev",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}
