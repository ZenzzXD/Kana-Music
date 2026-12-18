package zen.kana.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zen.kana.app.ui.theme.KanaAppTheme

/**
 * Splash animasi "KANA": tiap huruf muncul satu per satu (fade + naik halus),
 * lalu seluruh splash memudar ke aplikasi. Semua animasi berjalan di frame
 * clock Compose → halus 60fps, tidak memblokir main thread.
 */
@Composable
fun KanaSplash(onFinished: () -> Unit) {
    val colors = KanaAppTheme.colors
    val letters = listOf("K", "A", "N", "A")
    // Animatable per huruf (0→1) + satu untuk memudar seluruh splash.
    val letterAnims = remember { List(4) { Animatable(0f) } }
    val exitAnim = remember { Animatable(1f) }
    val subtitleAnim = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        // Huruf muncul berurutan (stagger 110ms), tween 460ms halus.
        letters.forEachIndexed { i, _ ->
            launch {
                delay(i * 110L)
                letterAnims[i].animateTo(1f, tween(durationMillis = 460, easing = FastOutSlowInEasing))
            }
        }
        // Subtitle muncul setelah huruf terakhir.
        launch {
            delay(letters.size * 110L + 120L)
            subtitleAnim.animateTo(1f, tween(durationMillis = 420, easing = LinearOutSlowInEasing))
        }
        // Tahan sebentar, lalu memudar keluar.
        delay(letters.size * 110L + 900L)
        exitAnim.animateTo(0f, tween(durationMillis = 380, easing = FastOutSlowInEasing))
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exitAnim.value }
            .background(colors.background),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                letters.forEachIndexed { i, ch ->
                    val p = letterAnims[i].value
                    Text(
                        text = ch,
                        fontSize = 64.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.textPrimary,
                        letterSpacing = 2.sp,
                        modifier = Modifier.graphicsLayer {
                            alpha = p
                            translationY = (1f - p) * 36f
                            scaleX = 0.82f + 0.18f * p
                            scaleY = 0.82f + 0.18f * p
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "MUSIC PLAYER",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textMuted,
                letterSpacing = 6.sp,
                modifier = Modifier.graphicsLayer {
                    alpha = subtitleAnim.value
                    translationY = (1f - subtitleAnim.value) * 12f
                }
            )
        }
    }
}
