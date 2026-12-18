package zen.kana.app.ui.design

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import zen.kana.app.ui.theme.KanaAppTheme

/**
 * Liquid Glass Button ala Apple: kaca tembus pandang dengan kilau specular,
 * rim tepi cahaya, dan respons tekan pegas (interactive glass).
 *
 * @param tint warna dasar kaca (default transparan netral).
 * @param emphasized true = tint aksen (tombol utama), false = kaca bening.
 */
@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(50),
    enabled: Boolean = true,
    emphasized: Boolean = false,
    tint: Color? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val colors = KanaAppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.45f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "lg_content_alpha"
    )

    val base = tint ?: if (emphasized) colors.accent else colors.card

    GlassSurface(
        modifier = modifier.clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled
        ) { onClick() },
        shape = shape,
        tint = base,
        borderAlpha = if (emphasized) 0.55f else 0.4f,
        interactive = true,
        interactionSource = interaction
    ) {
        Box(
            modifier = Modifier
                .padding(contentPadding)
                .graphicsLayer { alpha = contentAlpha },
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

/** Versi ikon bulat (rasio 1:1) dari liquid glass button. */
@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    LiquidGlassButton(
        onClick = onClick,
        modifier = modifier.size(size),
        enabled = enabled,
        emphasized = emphasized,
        shape = CircleShape,
        contentPadding = PaddingValues(0.dp),
        content = content
    )
}
