package id.laju.preview

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

// Strive tokens, taken from design test.zip (design/preview.css). Graphite ink is the
// only brand colour. Positive, warning and negative are semantic and only appear in
// notices and the unread dot. Night is a tonal inversion of the same ink.
internal data class StudioPalette(
    val background: Long, val sky: Long, val surface: Long, val surfaceMuted: Long,
    val onSurface: Long, val onSurfaceMuted: Long, val primary: Long, val onPrimary: Long,
    val outlineSubtle: Long, val outlineStrong: Long, val dock: Long, val shadow: Long,
    val positive: Long, val warning: Long, val negative: Long,
    // Glass, sheet and hero tokens (.glass, .lens, dialog, .photos in preview.css)
    val glass: Long, val glassEdge: Long, val lens: Long, val sheet: Long, val scrim: Long,
    val heroTop: Long, val heroBottom: Long, val pageTop: Long,
    val primaryTop: Long, val primaryBottom: Long, val list: Long, val segment: Long,
)

internal val StudioPalette.dark get() = onSurface == StudioNight.onSurface

// Keep text opaque while the surfaces change together.
internal fun studioPalette(fraction: Float): StudioPalette {
    if (fraction <= 0f) return StudioDay
    if (fraction >= 1f) return StudioNight
    fun blend(a: Long, b: Long) = lerp(Color(a), Color(b), fraction).toArgb().toLong() and 0xffffffffL
    val day = StudioDay
    val night = StudioNight
    return (if (fraction < .5f) day else night).copy(
        background = blend(day.background, night.background), sky = blend(day.sky, night.sky),
        surface = blend(day.surface, night.surface), surfaceMuted = blend(day.surfaceMuted, night.surfaceMuted),
        heroTop = blend(day.heroTop, night.heroTop), heroBottom = blend(day.heroBottom, night.heroBottom),
        pageTop = blend(day.pageTop, night.pageTop), sheet = blend(day.sheet, night.sheet),
        dock = blend(day.dock, night.dock), lens = blend(day.lens, night.lens),
        glass = blend(day.glass, night.glass), list = blend(day.list, night.list),
        segment = blend(day.segment, night.segment),
    )
}

internal val StudioDay = StudioPalette(
    background = 0xfff3f6fa, sky = 0xfff3f8ff, surface = 0xffffffff, surfaceMuted = 0xffd9e0e9,
    onSurface = 0xff10151c, onSurfaceMuted = 0xff4b5460, primary = 0xff10151c, onPrimary = 0xffffffff,
    outlineSubtle = 0x1c182731, outlineStrong = 0xff657281, dock = 0xf0f4f7fb, shadow = 0x33203140,
    positive = 0xff216047, warning = 0xff874900, negative = 0xffd83a2c,
    glass = 0x94ffffff, glassEdge = 0x98ffffff, lens = 0xe6ffffff, sheet = 0xfff9fbff, scrim = 0x380a192c,
    heroTop = 0xffd3dfea, heroBottom = 0xfff3f6fa, pageTop = 0xffdbe8f4,
    primaryTop = 0xff262c35, primaryBottom = 0xff101419, list = 0xb8ffffff, segment = 0xffd9e0e9,
)

internal val StudioNight = StudioPalette(
    background = 0xff0e131a, sky = 0xff161e2a, surface = 0xff1d2633, surfaceMuted = 0xff26303d,
    onSurface = 0xfff3f8ff, onSurfaceMuted = 0xffaab6c4, primary = 0xfff3f8ff, onPrimary = 0xff10151c,
    outlineSubtle = 0x24dbe8f4, outlineStrong = 0xff93a4b7, dock = 0xf01b2430, shadow = 0x66000000,
    positive = 0xff8bd5b5, warning = 0xffffc686, negative = 0xffff7a6e,
    glass = 0x2effffff, glassEdge = 0x26ffffff, lens = 0x33ffffff, sheet = 0xff1a222d, scrim = 0x8c03070c,
    heroTop = 0xff1c2632, heroBottom = 0xff0e131a, pageTop = 0xff18222e,
    primaryTop = 0xfff6f9fd, primaryBottom = 0xffd5dde7, list = 0x1fffffff, segment = 0xff222c38,
)
