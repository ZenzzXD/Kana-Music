package zen.kana.app.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Design tokens bergaya Convx (Glass + Cupertino HIG) untuk Kana.
 * Nilai diadaptasi dari default Convx (tint, blur, refraksi, radius).
 */
object KanaDesignTokens {

    object Glass {
        // Blur & refraksi (dp) untuk material kaca.
        const val MiniPlayerBlurDp = 2f
        const val NavBarBlurDp = 3f
        const val SheetBlurDp = 3f
        const val DialogBlurDp = 2f

        // Kekuatan lensa/refraksi (0..1 dari MaxLensDp).
        const val MaxLensDp = 48f
        const val LensHeight = 0.60f
        const val LensAmount = 0.69f

        // Saturasi & tint.
        const val Saturation = 1.6f
        const val SurfaceTintAlphaDark = 0.14f
        const val SurfaceTintAlphaLight = 0.55f
        const val HighlightAlpha = 0.38f
        const val ShadowAlpha = 0.28f

        // Opasitas kartu kaca.
        const val SurfaceOpacityDark = 0.10f
        const val SurfaceOpacityLight = 0.70f
    }

    object Radius {
        val Small = 10.dp
        val Medium = 16.dp
        val Large = 22.dp
        val Sheet = 26.dp
        val Pill = 100.dp
    }

    object Spacing {
        val Xs = 4.dp
        val Sm = 8.dp
        val Md = 12.dp
        val Lg = 16.dp
        val Xl = 24.dp
    }

    object Motion {
        const val FastMs = 160
        const val StandardMs = 260
        const val SlowMs = 420
    }

    /** Warna aksen Cupertino-ish untuk default Kana. */
    object Colors {
        val CupertinoBlue = Color(0xFF0A84FF)
        val CupertinoPink = Color(0xFFFF375F)
        val CupertinoGreen = Color(0xFF30D158)
        val CupertinoOrange = Color(0xFFFF9F0A)
        val CupertinoPurple = Color(0xFFBF5AF2)
        val CupertinoTeal = Color(0xFF64D2FF)
        val CupertinoYellow = Color(0xFFFFD60A)
        val CupertinoRed = Color(0xFFFF453A)
        val CupertinoGray = Color(0xFF8E8E93)
    }
}
