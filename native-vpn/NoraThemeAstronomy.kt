package com.v2ray.ang.ui.main

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

internal sealed interface NoraSolarTimes {
    data object ClockFallback : NoraSolarTimes
    data object PolarDay : NoraSolarTimes
    data object PolarNight : NoraSolarTimes
    data class Normal(
        val sunriseUtcMs: Long,
        val noonUtcMs: Long,
        val sunsetUtcMs: Long,
        val sunriseLocalMinute: Int,
        val noonLocalMinute: Int,
        val sunsetLocalMinute: Int
    ) : NoraSolarTimes
}

internal enum class NoraMoonPhase {
    NEW, WAXING_CRESCENT, FIRST_QUARTER, WAXING_GIBBOUS, FULL,
    WANING_GIBBOUS, LAST_QUARTER, WANING_CRESCENT
}

internal data class NoraMoonVisual(val phase: NoraMoonPhase, val illuminated: Double, val waxing: Boolean)

/**
 * Pure API-24-native port of design/nora-dynamic-themes/climate-reference.mjs.
 * Decorative times only: NOAA equation-of-time and standard apparent zenith, no
 * terrain model. Lunar lighting uses a mean cycle, not moonrise or exact religious dates.
 * The caller owns any foreground location permission, caching, and clock fallback.
 */
internal object NoraThemeAstronomy {
    private const val MINUTE = 60_000L
    private const val DAY = 1_440 * MINUTE
    private const val RAD = PI / 180.0
    private const val SYNODIC_DAYS = 29.530588
    private const val MOON_EPOCH = 947_182_440_000L // NASA: 2000-01-06T18:14Z
    private const val MIN_UTC = -2_177_452_800_000L // 1901-01-01T00:00Z
    private const val MAX_UTC = 4_102_444_800_000L // 2100-01-01T00:00Z (exclusive)
    private val datePattern = Regex("([0-9]{4})-([0-9]{2})-([0-9]{2})")
    private val utc = TimeZone.getTimeZone("UTC")
    // java.util.TimeZone silently returns GMT for unknown IDs; invalid input must fall back.
    private val zones by lazy { TimeZone.getAvailableIDs().toHashSet() }

    fun solarTimes(civilDate: String, zoneId: String, latitude: Double?, longitude: Double?): NoraSolarTimes {
        val fallback = NoraSolarTimes.ClockFallback
        if (latitude == null || latitude !in -90.0..90.0 ||
            longitude == null || longitude !in -180.0..180.0 || zoneId !in zones
        ) return fallback
        val civil = parseDate(civilDate) ?: return fallback
        val midnight = try {
            utcMidnight(civil.year, civil.month, civil.day)
        } catch (_: IllegalArgumentException) {
            return fallback
        }
        val local = GregorianCalendar(TimeZone.getTimeZone(zoneId), Locale.ROOT)
        var selected: SolarDay? = null
        var distance = Int.MAX_VALUE
        for (delta in -2..2) {
            val solar = solarDay(midnight + delta * DAY, latitude, longitude)
            val noon = local.at(solar.noonUtcMs)
            if (noon.date != civil) continue // Also rejects skipped days (e.g. Apia 2011-12-30).
            val score = abs(noon.minute - 720)
            if (score < distance) {
                distance = score
                selected = solar
            }
        }
        val best = selected ?: return fallback
        return when (best) {
            is SolarDay.SunAllDay -> NoraSolarTimes.PolarDay
            is SolarDay.SunBelowHorizon -> NoraSolarTimes.PolarNight
            is SolarDay.NoReliableCrossings -> fallback
            is SolarDay.Crossings -> {
                val rise = local.at(best.sunriseUtcMs)
                val set = local.at(best.sunsetUtcMs)
                if (rise.date != civil || set.date != civil ||
                    !(best.sunriseUtcMs < best.noonUtcMs && best.noonUtcMs < best.sunsetUtcMs)
                ) fallback else NoraSolarTimes.Normal(
                    best.sunriseUtcMs, best.noonUtcMs, best.sunsetUtcMs,
                    rise.minute, local.at(best.noonUtcMs).minute, set.minute
                )
            }
        }
    }

    /** Pass crossings for the same local date as the instant. Null means civil-clock fallback. */
    fun solarDaypart(utcMs: Long, times: NoraSolarTimes): NoraThemeDaypart? {
        if (times !is NoraSolarTimes.Normal || !nearSupportedUtc(utcMs)) return null
        val (rise, noon, set) = times
        if (!nearSupportedUtc(rise) || !nearSupportedUtc(noon) || !nearSupportedUtc(set) ||
            !(rise < noon && noon < set)
        ) return null
        val riseLen = minOf(60 * MINUTE, (noon - rise) / 3)
        val setLen = minOf(45 * MINUTE, (set - noon) / 3)
        val noonLen = minOf(75 * MINUTE, (noon - rise) / 4, (set - noon) / 4)
        return when {
            utcMs < rise - 60 * MINUTE || utcMs >= set + 180 * MINUTE -> NoraThemeDaypart.MIDNIGHT
            utcMs < rise -> NoraThemeDaypart.DAWN
            utcMs < rise + riseLen -> NoraThemeDaypart.SUNRISE
            utcMs < noon - noonLen -> NoraThemeDaypart.MORNING
            utcMs < noon + noonLen -> NoraThemeDaypart.NOON
            utcMs < set - setLen -> NoraThemeDaypart.AFTERNOON
            utcMs < set + 30 * MINUTE -> NoraThemeDaypart.SUNSET
            else -> NoraThemeDaypart.EVENING
        }
    }

    fun lunarPhase(utcMs: Long): NoraMoonVisual? {
        if (utcMs !in MIN_UTC..<MAX_UTC) return null
        val cycles = (utcMs - MOON_EPOCH) / (DAY * SYNODIC_DAYS)
        val fraction = cycles - floor(cycles)
        val phase = NoraMoonPhase.entries[roundReference(fraction * 8).toInt() % 8]
        return NoraMoonVisual(phase, (1 - cos(2 * PI * fraction)) / 2, waxing = fraction < .5)
    }

    private fun nearSupportedUtc(ms: Long): Boolean = ms in MIN_UTC - 3 * DAY..<MAX_UTC + 3 * DAY

    private data class CivilDate(val year: Int, val month: Int, val day: Int)
    private data class CivilParts(val date: CivilDate, val minute: Int)

    private fun parseDate(date: String): CivilDate? {
        val (_, y, m, d) = datePattern.matchEntire(date)?.groupValues ?: return null
        return CivilDate(y.toInt(), m.toInt(), d.toInt()).takeIf { it.year in 1901..2099 }
    }

    private fun GregorianCalendar.at(instant: Long): CivilParts {
        timeInMillis = instant
        return CivilParts(
            CivilDate(get(Calendar.YEAR), get(Calendar.MONTH) + 1, get(Calendar.DAY_OF_MONTH)),
            get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE)
        )
    }

    private fun utcMidnight(year: Int, month: Int, day: Int): Long =
        GregorianCalendar(utc, Locale.ROOT).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, 0, 0, 0)
        }.timeInMillis

    private sealed interface SolarDay {
        val noonUtcMs: Long
        data class Crossings(
            override val noonUtcMs: Long,
            val sunriseUtcMs: Long,
            val sunsetUtcMs: Long
        ) : SolarDay
        data class SunAllDay(override val noonUtcMs: Long) : SolarDay
        data class SunBelowHorizon(override val noonUtcMs: Long) : SolarDay
        data class NoReliableCrossings(override val noonUtcMs: Long) : SolarDay
    }

    private fun solarDay(utcMidnight: Long, latitude: Double, longitude: Double): SolarDay {
        val calendar = GregorianCalendar(utc, Locale.ROOT).apply { timeInMillis = utcMidnight }
        val year = calendar.get(Calendar.YEAR)
        val start = utcMidnight(year, 1, 1)
        val days = (utcMidnight(year + 1, 1, 1) - start) / DAY
        val g = (2 * PI / days) * ((utcMidnight - start) / DAY)
        val equation = 229.18 * (.000075 + .001868 * cos(g) - .032077 * sin(g) -
            .014615 * cos(2 * g) - .040849 * sin(2 * g))
        val declination = .006918 - .399912 * cos(g) + .070257 * sin(g) -
            .006758 * cos(2 * g) + .000907 * sin(2 * g) - .002697 * cos(3 * g) + .00148 * sin(3 * g)
        val phi = latitude * RAD
        val apparentHorizon = cos(90.833 * RAD)
        val noon = utcMidnight + roundReference(720 - 4 * longitude - equation) * MINUTE
        val vertical = sin(phi) * sin(declination)
        val swing = cos(phi) * cos(declination)
        if (vertical - swing > apparentHorizon) return SolarDay.SunAllDay(noon)
        if (vertical + swing < apparentHorizon) return SolarDay.SunBelowHorizon(noon)
        if (swing < 1e-12) return SolarDay.NoReliableCrossings(noon)
        val cosH = ((apparentHorizon - vertical) / swing).coerceIn(-1.0, 1.0)
        val delta = roundReference(acos(cosH) / RAD * 4) * MINUTE
        return SolarDay.Crossings(noon, noon - delta, noon + delta)
    }

    // Mirrors ECMAScript Math.round, including negative half-minute ties.
    private fun roundReference(value: Double): Long = floor(value + .5).toLong()
}
