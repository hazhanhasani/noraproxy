package com.v2ray.ang.ui.main

import java.io.InputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.floor

internal data class NoraLayer(
    val scene: String = "nora", val light: String? = null, val dark: String? = null,
    val effect: String = "auto", val intensity: Int = 36, val weather: Boolean = true,
    val asset: String? = null, val id: String? = null
) {
    val landscape get() = scene.takeIf { it in landscapes }
    companion object {
        val landscapes = setOf("sanandaj","rasht","tehran","isfahan","shiraz","tabriz","caspian","gulf","desert")
    }
}

internal class NoraCalendarEngine(input: InputStream) {
    private class Event(val f: List<String>) {
        val month = f[2].toInt()
        val days = f[3].toInt()..f[4].toInt()
        val minutes = f[5].toInt() until f[6].toInt()
        val audience = f[7].split(',')
        val priority = f[8].toInt()
        val layer = NoraLayer(f[9], f[10], f[11], f[12], f[13].toInt(), id = f[0])
    }
    private val events = input.bufferedReader().useLines { lines ->
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { Event(it.split(' ')) }
            .sortedWith(compareByDescending<Event> { it.priority }.thenBy { it.f[0] }).toList()
    }

    fun resolve(clock: NoraThemeClock, daysSinceEpoch: Int, lastTuesday: Boolean,
                where: NoraRegionalTheme, manifest: NoraThemeManifest?, now: Long): NoraLayer {
        // Tabular Hijri date for decoration, never a statement about local moon sighting.
        val elapsed = daysSinceEpoch + 492148
        val year = (30 * elapsed + 10646) / 10631
        var day = elapsed - 354 * (year - 1) - (3 + 11 * year) / 30 + 1
        var month = 1
        while (month < 12 && day > 29 + month % 2) { day -= 29 + month % 2; month++ }
        val country = where.country
        val area = if (where.region != null) "$country/${where.region}" else null
        val match = events.firstOrNull {
            clock.minuteOfDay in it.minutes && when (it.f[1]) {
                "p" -> clock.persianMonth == it.month && clock.persianDay in it.days
                "t" -> lastTuesday
                "h" -> month == it.month && day in it.days
                else -> clock.month == it.month && clock.day in it.days
            } && ("*" in it.audience || country in it.audience || area in it.audience)
        }
        val scope = country?.let { NoraThemeRegion(it, where.region, where.city) }
        val rule = manifest?.takeIf { now >= it.issuedAt && now < it.expiresAt }
            ?.rules?.asSequence()?.filter { it.matches(now, scope) }
            ?.minWithOrNull(compareByDescending<NoraThemeRule> { it.priority }.thenBy { it.id })
        if (rule != null && (match == null || rule.priority >= match.priority)) return rule.layer()
        return match?.layer ?: NoraLayer()
    }
}

/** Offline editorial artwork only. It never asserts a literal location or forecast. */
internal fun noraAtmosphereId(scene: NoraThemeScene, layer: NoraLayer, weather: String?): String? {
    if (layer.effect == "still" || layer.intensity == 0) return null
    when (scene.occasion) {
        NoraThemeOccasion.GREGORIAN_NEW_YEAR -> return "new_year"
        NoraThemeOccasion.YALDA -> return "yalda"
        NoraThemeOccasion.NOWRUZ -> return "nowruz"
        NoraThemeOccasion.NONE -> Unit
    }
    val night = scene.daypart == NoraThemeDaypart.EVENING || scene.daypart == NoraThemeDaypart.MIDNIGHT
    val effect = weather ?: layer.effect.takeUnless { it == "auto" }
    return when (effect) {
        "light-snow", "snow", "heavy-snow", "blizzard" -> "snow"
        "light-rain", "rain", "heavy-rain", "sleet", "storm", "thunder" -> "rain"
        "cloudy", "fog", "partly-cloudy" -> "fog"
        "dust" -> "dust"
        "very-cold" -> "winter_clear"
        "stars", "sparks" -> "night"
        "very-hot" -> "sun"
        "sunny" -> if (night) "night" else if (scene.season == NoraThemeSeason.WINTER) "winter_clear" else "sun"
        "petals" -> "spring"
        "leaves" -> "autumn"
        "seeds" -> "yalda"
        else -> when (scene.season) {
            NoraThemeSeason.SPRING -> "spring"
            NoraThemeSeason.SUMMER -> if (night) "night" else "sun"
            NoraThemeSeason.AUTUMN -> "autumn"
            NoraThemeSeason.WINTER -> "snow"
        }
    }
}

internal object NoraWeatherPolicy {
    fun cell(lat: Double, lon: Double): String {
        require(lat in -90.0..90.0 && lon in -180.0..180.0)
        val y = floor(lat * 4 + .5).toInt() + 360
        val x = if (y == 0 || y == 720) 720 else (floor(lon * 4 + .5).toInt() + 720) % 1440
        return String.format(Locale.ROOT, "y%03d-x%04d", y, x)
    }
    fun effect(condition: String?, precipitation: String?, wind: String?, temperature: String?): String? {
        val rain = precipitation ?: condition
        return when {
            condition == "thunder" -> "thunder"
            wind == "storm" && rain?.endsWith("snow") == true -> "blizzard"
            wind == "storm" -> "storm"
            rain?.endsWith("snow") == true -> rain
            rain?.endsWith("sleet") == true -> "sleet"
            rain in listOf("light-rain","heavy-rain","rain") -> rain
            condition in listOf("dust","fog") -> condition
            temperature in listOf("very-hot","very-cold") -> temperature
            wind == "wind" -> "wind"
            condition in listOf("partly-cloudy","cloudy","sunny") -> condition
            else -> null
        }
    }
}

/** Offline rings in hundredths of a degree. No network geocoder or persistent recent-place data. */
internal class NoraBoundaryMap(input: InputStream) {
    private class Polygon(fields: List<String>) {
        val country = fields[0]
        val region = fields[1].takeUnless { it == "-" }
        private val rings = fields.drop(2).map { line -> line.split(',').map(String::toInt).toIntArray() }
        private val outer = rings.first()
        private val xs = outer.indices.step(2)
        private val minX = xs.minOf { outer[it] }
        private val maxX = xs.maxOf { outer[it] }
        private val minY = xs.minOf { outer[it+1] }
        private val maxY = xs.maxOf { outer[it+1] }

        fun contains(x: Double, y: Double): Boolean {
            if (x < minX || x > maxX || y < minY || y > maxY) return false
            var inside = false
            for (p in rings) {
                var j = p.size - 2
                for (i in p.indices step 2) {
                    if ((p[i+1] > y) != (p[j+1] > y) &&
                        x < (p[j] - p[i]) * (y - p[i+1]) / (p[j+1] - p[i+1]) + p[i]) inside = !inside
                    j = i
                }
            }
            return inside
        }
    }
    private val polygons = GZIPInputStream(input).bufferedReader().useLines { lines ->
        lines.map { Polygon(it.split(' ')) }.toList()
    }
    fun locate(lat: Double, lon: Double, observed: Long): NoraThemeAreaEvidence? {
        val hit = polygons.filter { it.contains(lon * 100, lat * 100) }
        val country = hit.map { it.country }.distinct().singleOrNull() ?: return null
        return NoraThemeAreaEvidence(country, hit.mapNotNull { it.region }.distinct().singleOrNull(), observed)
    }
}
