package zen.kana.app.ui.design

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import zen.kana.app.data.settings.InterfaceStyle
import zen.kana.app.ui.theme.KanaAppTheme

/**
 * Material Liquid Glass ala Apple (iOS 26) dalam Compose.
 *
 * Meniru sifat optik kaca asli sesuai dokumentasi Apple:
 *  - tembus pandang: konten di belakang menembus lapisan kaca (tint tipis),
 *  - pantulan cahaya: highlight specular di tepi atas-kiri dan rim tepi,
 *  - bayangan dalam lembut di tepi bawah agar terasa tebal,
 *  - responsif saat ditekan (interactive): skala pegas + kilau menguat.
 *
 * Catatan: blur backdrop nyata butuh RenderEffect (API 31+) dan konten di
 * belakangnya; di sini material dibangun dari lapisan gradien + rim cahaya
 * sehingga tetap konsisten di semua perangkat.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(KanaDesignTokens.Radius.Large),
    tint: Color? = null,
    borderAlpha: Float = 0.35f,
    interactive: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = KanaAppTheme.colors
    val isDark = colors.isDark
    val isGlass = colors.interfaceStyle == InterfaceStyle.LIQUID_GLASS
    val baseTint = tint ?: colors.card

    val source = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (interactive && pressed) 0.965f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "glass_press_scale"
    )

    /* Lapisan material: isi kaca → kilau lensa → rim cahaya → bayangan dalam. */
    val fillTop: Color
    val fillBottom: Color
    if (isGlass) {
        fillTop = baseTint.copy(alpha = if (isDark) 0.42f else 0.72f)
        fillBottom = baseTint.copy(alpha = if (isDark) 0.24f else 0.55f)
    } else {
        fillTop = baseTint.copy(alpha = if (isDark) 0.55f else 0.85f)
        fillBottom = baseTint.copy(alpha = if (isDark) 0.30f else 0.65f)
    }

    /* Highlight specular dari sumber cahaya kiri-atas, meredup ke kanan-bawah. */
    val lensHighlight = Brush.linearGradient(
        0.0f to Color.White.copy(alpha = if (isDark) 0.22f else 0.55f),
        0.30f to Color.White.copy(alpha = if (isDark) 0.06f else 0.18f),
        0.55f to Color.Transparent,
        0.85f to Color.White.copy(alpha = if (isDark) 0.05f else 0.12f),
        1.0f to Color.White.copy(alpha = if (isDark) 0.10f else 0.22f)
    )

    /* Rim tepi: tepi atas terang (cahaya), tepi bawah lebih redup. */
    val rim = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = borderAlpha * (if (isDark) 1.5f else 1.2f)),
            Color.White.copy(alpha = borderAlpha * 0.25f),
            Color.White.copy(alpha = borderAlpha * 0.55f)
        )
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(fillTop, fillBottom)))
            .background(lensHighlight)
            .background(
                /* Bayangan dalam di tepi bawah: kaca terasa berdimensi. */
                Brush.verticalGradient(
                    0.72f to Color.Transparent,
                    1.0f to Color.Black.copy(alpha = if (isDark) 0.18f else 0.06f)
                )
            )
            .border(width = if (isGlass) 1.dp else 0.8.dp, brush = rim, shape = shape),
        content = content
    )
}
