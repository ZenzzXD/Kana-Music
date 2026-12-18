package zen.kana.app.ui.theme

import android.os.Build
import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import zen.kana.app.data.settings.InterfaceStyle
import zen.kana.app.data.settings.SettingsManager
import zen.kana.app.data.settings.ThemeMode
import zen.kana.app.ui.motion.KanaFlowEngine
import zen.kana.app.ui.motion.KanaFlowEngine.kanaCascadeSection
import zen.kana.app.ui.motion.KanaFlowEngine.kanaFlowPagerTransition

/**
 * Compatibility facade delegating to [KanaFlowEngine] so all screens benefit
 * from lightweight blur-free ColorOS 17-style motion.
 */
object KanaMotion {
    val EmphasizedDecelerate = KanaFlowEngine.EmphasizedDecelerate
    val EmphasizedAccelerate = KanaFlowEngine.EmphasizedAccelerate
    val StandardEasing = KanaFlowEngine.StandardEasing
    val AppleDecelerate = KanaFlowEngine.EmphasizedDecelerate

    val is64BitDevice: Boolean = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

    fun <T> appleFluidSpring(): SpringSpec<T> = KanaFlowEngine.fluidSpring()

    fun <T> appleSnappySpring(): SpringSpec<T> = KanaFlowEngine.snappySpring()

    fun <T> appleInteractiveSpring(): SpringSpec<T> = KanaFlowEngine.elasticSpring()

    fun Modifier.pagerMotionBlurTransition(
        pageOffsetProvider: () -> Float,
        @Suppress("UNUSED_PARAMETER") maxBlurPx: Float = 0f
    ): Modifier = this.kanaFlowPagerTransition(pageOffsetProvider = pageOffsetProvider)

    fun Modifier.cascadeSection(
        stage: Int,
        pageOffsetProvider: () -> Float
    ): Modifier = this.kanaCascadeSection(stage = stage, pageOffsetProvider = pageOffsetProvider)
}

@Immutable
data class KanaColors(
    val background: Color,
    val surface: Color,
    val card: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val iconPrimary: Color,
    val isDark: Boolean,
    val accent: Color = textPrimary,
    /** Gaya antarmuka aktif: monokrom klasik atau Liquid Glass. */
    val interfaceStyle: InterfaceStyle = InterfaceStyle.LIQUID_GLASS
)

val DarkKanaColors = KanaColors(
    background = Color(0xFF0B0B0F),
    surface = Color(0xFF16171C),
    card = Color(0xFF1C1E24),
    border = Color(0xFF2E3138),
    textPrimary = Color(0xFFF5F6F8),
    textSecondary = Color(0xFFAEB4BF),
    textMuted = Color(0xFF767C88),
    iconPrimary = Color(0xFFF5F6F8),
    isDark = true,
    accent = Color(0xFF0A84FF)
)

val LightKanaColors = KanaColors(
    background = Color(0xFFF2F2F7),
    surface = Color(0xFFFFFFFF),
    card = Color(0xFFF7F7FA),
    border = Color(0xFFE3E3E8),
    textPrimary = Color(0xFF0A0A0C),
    textSecondary = Color(0xFF5B6270),
    textMuted = Color(0xFF8A909C),
    iconPrimary = Color(0xFF0A0A0C),
    isDark = false,
    accent = Color(0xFF0A84FF)
)

val LocalKanaColors = staticCompositionLocalOf { DarkKanaColors }
object KanaAppTheme {
    val colors: KanaColors
        @Composable
        get() = LocalKanaColors.current
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF0A84FF),
    onPrimary = PureWhite,
    secondary = Color(0xFF64D2FF),
    onSecondary = Color(0xFF00131F),
    background = Color(0xFF0B0B0F),
    onBackground = Color(0xFFF5F6F8),
    surface = Color(0xFF16171C),
    onSurface = Color(0xFFF5F6F8),
    surfaceVariant = Color(0xFF1C1E24),
    onSurfaceVariant = Color(0xFFAEB4BF),
    outline = Color(0xFF2E3138)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0A84FF),
    onPrimary = PureWhite,
    secondary = Color(0xFF2F6BFF),
    onSecondary = PureWhite,
    background = Color(0xFFF2F2F7),
    onBackground = Color(0xFF0A0A0C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0A0A0C),
    surfaceVariant = Color(0xFFF7F7FA),
    onSurfaceVariant = Color(0xFF5B6270),
    outline = Color(0xFFE3E3E8)
)

@Composable
fun KanaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isSystemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val baseContext = LocalContext.current
    val settingsManager = remember {
        try {
            SettingsManager.getInstance()
        } catch (_: Throwable) {
            SettingsManager.init(baseContext)
        }
    }
    val currentLanguage by settingsManager.language.collectAsState()
    val localizedContext = remember(baseContext, currentLanguage) {
        settingsManager.createLocalizedContext(baseContext, currentLanguage)
    }
    val accentOption by settingsManager.accentColor.collectAsState()
    val accent = remember(accentOption, isDark) {
        Color(if (isDark) accentOption.darkColor else accentOption.lightColor)
    }
    val interfaceStyle by settingsManager.interfaceStyle.collectAsState()

    val colorScheme = (if (isDark) DarkColorScheme else LightColorScheme).copy(
        primary = accent,
        secondary = accent
    )
    val kanaColors = remember(isDark, accent, interfaceStyle) {
        val base = (if (isDark) DarkKanaColors else LightKanaColors).copy(
            accent = accent,
            interfaceStyle = interfaceStyle
        )
        if (interfaceStyle == InterfaceStyle.LIQUID_GLASS) {
            /* Material Liquid Glass: permukaan lebih transparan agar konten di
               belakangnya menembus kaca, dengan border tepi yang lebih terang. */
            base.copy(
                background = if (isDark) Color(0xFF07080B) else Color(0xFFF3F4F9),
                surface = if (isDark) Color(0xCC16171C) else Color(0xE8FFFFFF),
                card = if (isDark) Color(0xB31C1E24) else Color(0xD9FFFFFF),
                border = base.border.copy(alpha = if (isDark) 0.65f else 0.8f)
            )
        } else {
            base
        }
    }

    val activityOwner = remember(baseContext) {
        generateSequence(baseContext) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<androidx.activity.result.ActivityResultRegistryOwner>()
            .firstOrNull()
    }

    CompositionLocalProvider(
        LocalKanaColors provides kanaColors,
        LocalContext provides localizedContext,
        *(if (activityOwner != null) {
            arrayOf(androidx.activity.compose.LocalActivityResultRegistryOwner provides activityOwner)
        } else {
            emptyArray()
        })
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
