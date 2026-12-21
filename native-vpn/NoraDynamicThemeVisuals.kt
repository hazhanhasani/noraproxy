package com.v2ray.ang.ui.main

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal enum class NoraThemeMotif { PETALS, SUN, LEAVES, SNOW, SEEDS, STARS }

internal data class NoraAmbientPalette(
    val sky: Color,
    val globe: Color,
    val halo: Color,
    val ink: Color,
    val motif: NoraThemeMotif,
    val isNight: Boolean
)

/** All tones are decorative; none are used for controls, labels, text or VPN status. */
internal fun noraAmbientPalette(scene: NoraThemeScene, dark: Boolean, layer: NoraLayer = NoraLayer()): NoraAmbientPalette {
    val (seasonTone, seasonMotif) = when (scene.season) {
        NoraThemeSeason.SPRING -> Color(0xFF65CEB7) to NoraThemeMotif.PETALS
        NoraThemeSeason.SUMMER -> Color(0xFFEFB36C) to NoraThemeMotif.SUN
        NoraThemeSeason.AUTUMN -> Color(0xFFDB9152) to NoraThemeMotif.LEAVES
        NoraThemeSeason.WINTER -> Color(0xFFA9D7FC) to NoraThemeMotif.SNOW
    }
    val (tone, motif) = when (scene.occasion) {
        NoraThemeOccasion.YALDA -> Color(0xFFD974A2) to NoraThemeMotif.SEEDS
        NoraThemeOccasion.NOWRUZ -> Color(0xFF62D8CC) to NoraThemeMotif.PETALS
        NoraThemeOccasion.GREGORIAN_NEW_YEAR -> Color(0xFFF7C978) to NoraThemeMotif.STARS
        NoraThemeOccasion.NONE -> seasonTone to seasonMotif
    }
    val night = scene.daypart == NoraThemeDaypart.EVENING || scene.daypart == NoraThemeDaypart.MIDNIGHT
    val phaseTone = when (scene.daypart) {
        NoraThemeDaypart.DAWN -> Color(0xFF685F8F)
        NoraThemeDaypart.SUNRISE -> Color(0xFFB48084)
        NoraThemeDaypart.MORNING -> Color(0xFF4CABC1)
        NoraThemeDaypart.NOON -> Color(0xFF76C2E5)
        NoraThemeDaypart.AFTERNOON -> Color(0xFF5E989E)
        NoraThemeDaypart.SUNSET -> Color(0xFFA16982)
        NoraThemeDaypart.EVENING -> Color(0xFF565E98)
        NoraThemeDaypart.MIDNIGHT -> Color(0xFF344077)
    }
    val custom = (if (dark) layer.dark else layer.light)?.let { Color(0xFF000000L or it.toLong(16)) }
    val halo = lerp(custom ?: tone, phaseTone, if (night) .28f else .20f)
    return NoraAmbientPalette(
        sky = lerp(Color(0xFF10234D), halo, if (night) .16f else .22f),
        globe = if (scene.occasion == NoraThemeOccasion.YALDA) Color(0xFF892548) else lerp(Color(0xFF10458D), halo, if (night) .22f else .32f),
        halo = halo,
        ink = halo.copy(alpha = if (dark) .12f else .14f),
        motif = motif,
        isNight = night
    )
}

/** Cache the complete wash, rather than scheduling decorative animation every frame. */
internal fun Modifier.noraAmbientWash(palette: NoraAmbientPalette): Modifier = drawWithCache {
    val radius = maxOf(size.width * .58f, 1f)
    val wash = Brush.radialGradient(
        listOf(palette.ink, palette.ink.copy(alpha = palette.ink.alpha * .36f), Color.Transparent),
        center = Offset(size.width * .76f, size.height * .17f),
        radius = radius
    )
    onDrawBehind { drawRect(wash) }
}
