package id.laju.core.designsystem

// Exact Quiet Performance semantic palette & scale from docs/DESIGN.md §3.1 & §4.1.
// No dynamic color by default, no random gradients, no glow/glassmorphism.
data class LajuPalette(
    val background: Int,
    val surface: Int,
    val surfaceMuted: Int,
    val onSurface: Int,
    val onSurfaceMuted: Int,
    val primary: Int,
    val onPrimary: Int,
    val outlineSubtle: Int,
    val outlineStrong: Int,
    val positive: Int,
    val warning: Int,
    val negative: Int,
    val info: Int,
)

object LajuTokens {
    // Light Mode: Soft Ivory + Burnt Tangerine
    val Light = LajuPalette(
        background = 0xFFF5F3EE.toInt(),
        surface = 0xFFFCFBF8.toInt(),
        surfaceMuted = 0xFFEAE8E2.toInt(),
        onSurface = 0xFF212522.toInt(),
        onSurfaceMuted = 0xFF626760.toInt(),
        primary = 0xFFB84320.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        outlineSubtle = 0xFFDDDFD8.toInt(),
        outlineStrong = 0xFF7D827A.toInt(),
        positive = 0xFF356B4F.toInt(),
        warning = 0xFF80531B.toInt(),
        negative = 0xFFA52F35.toInt(),
        info = 0xFF315E85.toInt(),
    )

    // Dark Mode: Soft Charcoal + Burnt Tangerine
    val Dark = LajuPalette(
        background = 0xFF191B1D.toInt(),
        surface = 0xFF232628.toInt(),
        surfaceMuted = 0xFF2C3032.toInt(),
        onSurface = 0xFFEDEEE9.toInt(),
        onSurfaceMuted = 0xFFA8AEA8.toInt(),
        primary = 0xFFFF9B76.toInt(),
        onPrimary = 0xFF1B1D1F.toInt(),
        outlineSubtle = 0xFF383D3F.toInt(),
        outlineStrong = 0xFF858D89.toInt(),
        positive = 0xFF94CBAA.toInt(),
        warning = 0xFFE8BA78.toInt(),
        negative = 0xFFFF999E.toInt(),
        info = 0xFFA2C9EA.toInt(),
    )

    // Typography scale in sp (DESIGN §4.1)
    object TextSizeSp {
        const val METRIC_HERO = 48f
        const val METRIC_PRIMARY = 40f
        const val METRIC_SECONDARY = 24f
        const val DISPLAY = 32f
        const val TITLE = 26f
        const val SECTION = 20f
        const val BODY = 16f
        const val ACTION = 16f
        const val LABEL = 14f
        const val CAPTION = 13f
    }

    // Spacing & accessibility baseline (DESIGN §5 & WCAG)
    object SpacingDp {
        const val XS = 4
        const val SM = 8
        const val MD = 16
        const val LG = 24
        const val XL = 32
        const val MIN_TOUCH_TARGET = 48
        const val CARD_RADIUS = 16
        const val BUTTON_RADIUS = 12
    }
}
