package zen.kana.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.ForkRight
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import zen.kana.app.BuildConfig
import zen.kana.app.R
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography

private const val KURO_URL = "https://github.com/ayashiiiyo/kuro"

@Composable
fun DeveloperPage(onDismiss: () -> Unit) {
    val colors = KanaAppTheme.colors
    val context = LocalContext.current
    val openKuro = {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(KURO_URL))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        Unit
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
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                    Text(
                        text = "Developers",
                        style = Typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.textPrimary
                    )
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val horizontalPadding = ((maxWidth - 620.dp) / 2).coerceAtLeast(20.dp)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = 8.dp,
                            bottom = 48.dp
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        item { DeveloperHero() }
                        item { Spacer(modifier = Modifier.height(30.dp)) }
                        item {
                            DeveloperSection(title = "PROJECT ORIGIN") {
                                Text(
                                    text = "Kana is a fork of Kuro, an open-source Android music player built with Jetpack Compose and AndroidX Media3.",
                                    style = Typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp),
                                    color = colors.textSecondary
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.surface)
                                        .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                                        .clickable(onClick = openKuro)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.accent.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ForkRight,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "ayashiiiyo/kuro",
                                            style = Typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = colors.textPrimary
                                        )
                                        Text(
                                            text = "github.com",
                                            style = Typography.bodySmall.copy(fontSize = 11.sp),
                                            color = colors.textMuted
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Outlined.OpenInNew,
                                        contentDescription = null,
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        item { Spacer(modifier = Modifier.height(18.dp)) }
                        item {
                            DeveloperSection(title = "BUILT WITH") {
                                StackRow(label = "Jetpack Compose", detail = "User interface")
                                StackDivider()
                                StackRow(label = "AndroidX Media3", detail = "Playback engine")
                                StackDivider()
                                StackRow(label = "NewPipe Extractor", detail = "YouTube Music source")
                                StackDivider()
                                StackRow(label = "Kotlin + Rust", detail = "App and native core")
                            }
                        }
                        item { Spacer(modifier = Modifier.height(30.dp)) }
                        item {
                            Text(
                                text = "Kana v${BuildConfig.VERSION_NAME}  \u00b7  GPL-3.0",
                                style = Typography.labelSmall.copy(fontSize = 11.sp),
                                color = colors.textMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeveloperHero() {
    val colors = KanaAppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(colors.accent.copy(alpha = 0.22f), Color.Transparent)
                        ),
                        CircleShape
                    )
            )
            Box(
                modifier = Modifier
                    .size(108.dp)
                    .border(
                        2.dp,
                        Brush.linearGradient(
                            listOf(colors.accent, Color.White.copy(alpha = 0.22f))
                        ),
                        CircleShape
                    )
                    .padding(4.dp)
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
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "ZennzDev",
            style = Typography.headlineMedium.copy(
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp
            ),
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.accent.copy(alpha = 0.14f))
                .border(1.dp, colors.accent.copy(alpha = 0.35f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(
                text = "DEVELOPER",
                style = Typography.labelSmall.copy(
                    fontSize = 9.sp,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = colors.accent
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Developer & Maintainer of Kana",
            style = Typography.bodyMedium.copy(fontSize = 13.sp),
            color = colors.textSecondary
        )
    }
}

@Composable
private fun DeveloperSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = KanaAppTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = Typography.labelSmall.copy(
                fontSize = 10.sp,
                letterSpacing = 1.2.sp,
                fontWeight = FontWeight.Bold
            ),
            color = colors.textMuted,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.card)
                .border(1.dp, colors.border.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            content = content
        )
    }
}

@Composable
private fun StackRow(label: String, detail: String) {
    val colors = KanaAppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = Typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = detail,
            style = Typography.bodySmall.copy(fontSize = 11.sp),
            color = colors.textMuted
        )
    }
}

@Composable
private fun StackDivider() {
    val colors = KanaAppTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(colors.border.copy(alpha = 0.5f))
    )
}
