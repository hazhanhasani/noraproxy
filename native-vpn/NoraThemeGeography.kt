package com.v2ray.ang.ui.main

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Rationale consent is distinct from Android's system permission.
 * Old one-bit "asked" preferences fail closed rather than treating a decline as consent. */
internal object NoraThemeConsent {
    const val LOADING = -1
    const val INTRO = 0
    const val DECLINED = 1
    const val REQUESTED = 2

    fun restore(asked: Boolean, requested: Boolean): Int =
        if (!asked) INTRO else if (requested) REQUESTED else DECLINED

    fun mayLocate(consent: Int): Boolean = consent == REQUESTED
}

internal data class NoraThemeAreaEvidence(
    val country: String, val region: String?, val observedAtElapsedMs: Long
) {
    override fun toString() = "NoraThemeAreaEvidence(redacted)"
}

/** Ephemeral input supplied by the future foreground-consent owner. Never log or persist it. */
internal class NoraThemeForegroundFix(
    val latitude: Double, val longitude: Double, val accuracyMeters: Double,
    val observedAtElapsedMs: Long, val sameFixArea: NoraThemeAreaEvidence? = null
) {
    override fun toString() = "NoraThemeForegroundFix(redacted)"
}

internal data class NoraThemeCity(
    val id: String, val country: String, val region: String, val latitude: Double,
    val longitude: Double, val radiusKm: Double
)
internal enum class NoraRegionalScope { NONE, COUNTRY, REGION, CITY }
internal enum class NoraThemeHemisphere { NORTH, SOUTH }

internal data class NoraRegionalTheme(
    val scope: NoraRegionalScope = NoraRegionalScope.NONE,
    val country: String? = null,
    val region: String? = null,
    val city: String? = null,
    val sceneId: String = "nora",
    val hemisphere: NoraThemeHemisphere? = null
)

internal object NoraThemeGeography {
    private const val EARTH_KM = 6371.0088
    private const val RAD = PI / 180
    private const val STEP = .01
    private const val ROUNDING_MARGIN_KM = EARTH_KM * RAD * STEP
    private const val MAX_FIX_AGE_MS = 600_000L
    private val countryCode = Regex("[A-Z]{2}")
    private val slug = Regex("[a-z][a-z0-9]*(?:-[a-z0-9]+)*")

    fun isUsable(fix: NoraThemeForegroundFix?, nowElapsedMs: Long): Boolean =
        fix != null && fix.observedAtElapsedMs in 0..nowElapsedMs &&
            nowElapsedMs - fix.observedAtElapsedMs <= MAX_FIX_AGE_MS &&
            fix.latitude in -90.0..90.0 && fix.longitude in -180.0..180.0 &&
            fix.accuracyMeters > 0 && fix.accuracyMeters <= 50_000

    fun rounded(value: Double): Double = floor(value / STEP + .5) * STEP

    fun resolve(fix: NoraThemeForegroundFix?, nowElapsedMs: Long): NoraRegionalTheme {
        if (fix == null || !isUsable(fix, nowElapsedMs)) return NoraRegionalTheme()
        val lat = rounded(fix.latitude)
        val lon = rounded(fix.longitude)
        val uncertainty = fix.accuracyMeters / 1000 + ROUNDING_MARGIN_KM
        val hemisphere = if (abs(lat) * RAD * EARTH_KM > uncertainty) {
            if (lat < 0) NoraThemeHemisphere.SOUTH else NoraThemeHemisphere.NORTH
        } else null
        // Explicit supplied area must describe this same fix; never derive it from VPN, IP or locale.
        val area = fix.sameFixArea?.takeIf { it.observedAtElapsedMs == fix.observedAtElapsedMs }
        val country = area?.country?.takeIf { countryCode.matches(it) && it != "ZZ" }
        val region = area?.region?.takeIf { country != null && it.length <= 48 && slug.matches(it) }
        val neighbors = NoraAndroidThemeCatalog.cities.asSequence().map {
            it to distanceKm(lat, lon, it.latitude, it.longitude)
        }.filter { (city, distance) -> distance - uncertainty <= city.radiusKm }.toList()
        neighbors.singleOrNull()?.let { (city, distance) ->
            if (distance + uncertainty < city.radiusKm &&
                (country == null || country == city.country) && (region == null || region == city.region)
            ) return NoraRegionalTheme(NoraRegionalScope.CITY, city.country, city.region, city.id, city.id, hemisphere)
        }
        if (country != null && region != null) {
            val art = NoraAndroidThemeCatalog.regionScenes[country to region] ?: "nora"
            return NoraRegionalTheme(NoraRegionalScope.REGION, country, region, sceneId = art, hemisphere = hemisphere)
        }
        return if (country != null) NoraRegionalTheme(NoraRegionalScope.COUNTRY, country, hemisphere = hemisphere)
        else NoraRegionalTheme(hemisphere = hemisphere)
    }

    private fun distanceKm(latA: Double, lonA: Double, latB: Double, lonB: Double): Double {
        val deltaLat = (latB - latA) * RAD
        val deltaLon = (lonB - lonA) * RAD
        val a = sin(deltaLat / 2)
        val b = sin(deltaLon / 2)
        val h = a * a + cos(latA * RAD) * cos(latB * RAD) * b * b
        return 2 * EARTH_KM * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }
}

internal data class NoraThemeMoonGlyph(val illuminationStep: Int, val waxing: Boolean)
internal data class NoraThemePresentation(
    val scene: NoraThemeScene, val location: NoraRegionalTheme, val moon: NoraThemeMoonGlyph?, val layer: NoraLayer = NoraLayer()
)

internal object NoraThemePresentationResolver {
    /** Pure result; only the injected fresh fix can influence solar time, art, or hemisphere. */
    fun resolve(
        civil: NoraThemeClock, date: String, zoneId: String, nowUtcMs: Long, nowElapsedMs: Long,
        fix: NoraThemeForegroundFix?
    ): NoraThemePresentation {
        val geo = NoraThemeGeography.resolve(fix, nowElapsedMs)
        val seasonLatitude = when (geo.hemisphere) {
            NoraThemeHemisphere.SOUTH -> -1.0
            NoraThemeHemisphere.NORTH -> 1.0
            null -> null
        }
        val baseline = NoraDynamicThemeResolver.resolve(civil, seasonLatitude)
        val solarPhase = if (fix != null && NoraThemeGeography.isUsable(fix, nowElapsedMs)) {
            val times = NoraThemeAstronomy.solarTimes(
                date, zoneId, floor(fix.latitude * 4 + .5) / 4, floor(fix.longitude * 4 + .5) / 4
            )
            NoraThemeAstronomy.solarDaypart(nowUtcMs, times)
        } else null
        val moon = NoraThemeAstronomy.lunarPhase(nowUtcMs)?.let {
            NoraThemeMoonGlyph(floor(it.illuminated * 24 + .5).toInt().coerceIn(0, 24), it.waxing)
        }
        return NoraThemePresentation(solarPhase?.let { baseline.copy(daypart = it) } ?: baseline, geo, moon)
    }
}
