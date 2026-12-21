package com.v2ray.ang.ui.main

import java.time.Instant
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraThemeAstronomyTest {
    private fun instant(value: String) = Instant.parse(value).toEpochMilli()
    private fun newYork(date: String, zone: String = "America/New_York") =
        NoraThemeAstronomy.solarTimes(date, zone, 40.75, -74.0) as NoraSolarTimes.Normal

    @Test fun exactEquinoxAndIranFixturesMatchClimateReference() {
        val ny = newYork("2026-03-20")
        assertEquals(1_774_004_460_000L, ny.sunriseUtcMs)
        assertEquals(1_774_026_240_000L, ny.noonUtcMs)
        assertEquals(1_774_048_020_000L, ny.sunsetUtcMs)
        assertEquals(listOf(421, 784, 1147), listOf(ny.sunriseLocalMinute, ny.noonLocalMinute, ny.sunsetLocalMinute))
        val tehran = NoraThemeAstronomy.solarTimes("2026-12-21", "Asia/Tehran", 35.75, 51.5) as NoraSolarTimes.Normal
        assertEquals(instant("2026-12-21T03:40:00Z"), tehran.sunriseUtcMs)
        assertEquals(430, tehran.sunriseLocalMinute)
    }

    @Test fun eachDisplayTimeUsesItsZoneOffsetAndDateCanSpanUtcDays() {
        val daylight = newYork("2026-03-08")
        val fixed = newYork("2026-03-08", "Etc/GMT+5")
        assertEquals(instant("2026-03-08T11:21:00Z"), daylight.sunriseUtcMs)
        assertEquals(fixed.sunriseUtcMs, daylight.sunriseUtcMs)
        assertEquals(60, daylight.sunriseLocalMinute - fixed.sunriseLocalMinute)
        val island = NoraThemeAstronomy.solarTimes("2026-03-20", "Pacific/Kiritimati", 2.0, -157.5) as NoraSolarTimes.Normal
        assertEquals(instant("2026-03-19T16:35:00Z"), island.sunriseUtcMs)
        assertEquals(395, island.sunriseLocalMinute)
    }

    @Test fun explicitPolarModesDoNotInventEvents() {
        assertEquals(NoraSolarTimes.PolarDay, NoraThemeAstronomy.solarTimes("2026-06-21", "Europe/Oslo", 69.75, 19.0))
        assertEquals(NoraSolarTimes.PolarNight, NoraThemeAstronomy.solarTimes("2026-12-21", "Europe/Oslo", 69.75, 19.0))
        assertEquals(NoraSolarTimes.PolarDay, NoraThemeAstronomy.solarTimes("2026-12-21", "Antarctica/McMurdo", -90.0, 166.0))
        assertNull(NoraThemeAstronomy.solarDaypart(0, NoraSolarTimes.PolarNight))
    }

    @Test fun badOrSkippedDatesAndCoordinatesFallBack() {
        for (date in listOf("2026-02-30","2025-02-29","1900-03-20","2100-03-20","2026-3-20","2026-03-20T12:00Z")) {
            assertEquals(NoraSolarTimes.ClockFallback, NoraThemeAstronomy.solarTimes(date, "UTC", 40.75, -74.0), date)
        }
        assertEquals(NoraSolarTimes.ClockFallback, NoraThemeAstronomy.solarTimes("2011-12-30", "Pacific/Apia", -13.75, -171.75))
        assertEquals(NoraSolarTimes.ClockFallback, NoraThemeAstronomy.solarTimes("2026-03-20", "not-a-zone", 40.75, -74.0))
        assertEquals(NoraSolarTimes.ClockFallback, NoraThemeAstronomy.solarTimes("2026-03-20", "UTC", null, -74.0))
        assertEquals(NoraSolarTimes.ClockFallback, NoraThemeAstronomy.solarTimes("2026-03-20", "UTC", Double.NaN, -74.0))
        assertEquals(NoraSolarTimes.ClockFallback, NoraThemeAstronomy.solarTimes("2026-03-20", "UTC", 40.75, Double.POSITIVE_INFINITY))
        assertEquals(NoraSolarTimes.ClockFallback, NoraThemeAstronomy.solarTimes("2026-03-20", "UTC", 90.1, -74.0))
    }

    @Test fun playbackWalksEverySolarPhaseWithoutMidnightWrap() {
        val normal = newYork("2026-03-20")
        val minute = 60_000L
        fun phase(t: Long) = NoraThemeAstronomy.solarDaypart(t, normal)
        assertEquals(NoraThemeDaypart.MIDNIGHT, phase(normal.sunriseUtcMs - 61 * minute))
        assertEquals(NoraThemeDaypart.DAWN, phase(normal.sunriseUtcMs - 60 * minute))
        assertEquals(NoraThemeDaypart.SUNRISE, phase(normal.sunriseUtcMs))
        assertEquals(NoraThemeDaypart.MORNING, phase(normal.sunriseUtcMs + 60 * minute))
        assertEquals(NoraThemeDaypart.NOON, phase(normal.noonUtcMs))
        assertEquals(NoraThemeDaypart.AFTERNOON, phase(normal.noonUtcMs + 80 * minute))
        assertEquals(NoraThemeDaypart.SUNSET, phase(normal.sunsetUtcMs))
        assertEquals(NoraThemeDaypart.EVENING, phase(normal.sunsetUtcMs + 30 * minute))
        assertEquals(NoraThemeDaypart.MIDNIGHT, phase(normal.sunsetUtcMs + 180 * minute))
        assertNull(NoraThemeAstronomy.solarDaypart(normal.noonUtcMs, normal.copy(sunriseUtcMs = normal.noonUtcMs)))
        assertNull(NoraThemeAstronomy.solarDaypart(Long.MAX_VALUE, normal))
    }

    @Test fun utcMoonPhaseIncludesDatesBeforeEpochAndRejectsUnsupportedTime() {
        val new = NoraThemeAstronomy.lunarPhase(instant("2000-01-06T18:14:00Z"))!!
        assertEquals(NoraMoonPhase.NEW, new.phase)
        assertEquals(0.0, new.illuminated, 1e-12)
        val full = NoraThemeAstronomy.lunarPhase(instant("2000-01-21T04:40:00Z"))!!
        assertEquals(NoraMoonPhase.FULL, full.phase)
        assertEquals(.9987637450154789, full.illuminated, 1e-12)
        assertTrue(full.waxing)
        val earlier = NoraThemeAstronomy.lunarPhase(instant("1999-12-23T17:31:00Z"))!!
        assertEquals(NoraMoonPhase.FULL, earlier.phase)
        assertEquals(.993891208164996, earlier.illuminated, 1e-12)
        assertFalse(earlier.waxing)
        assertNull(NoraThemeAstronomy.lunarPhase(Long.MIN_VALUE))
        assertNull(NoraThemeAstronomy.lunarPhase(instant("2100-01-01T00:00:00Z")))
    }
}
