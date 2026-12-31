package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NoraDynamicThemeResolverTest {
    private fun resolve(
        month: Int = 12, day: Int = 21, hour: Int = 18, minute: Int = 0,
        persianMonth: Int? = null, persianDay: Int? = null, latitude: Double? = null
    ) = NoraDynamicThemeResolver.resolve(
        NoraThemeClock(month, day, hour * 60 + minute, persianMonth, persianDay), latitude
    )

    @Test fun astronomicalUnknownUsesOfflineHourBoundaries() {
        val hours = listOf(0 to NoraThemeDaypart.MIDNIGHT, 5 to NoraThemeDaypart.DAWN,
            6 to NoraThemeDaypart.SUNRISE, 7 to NoraThemeDaypart.MORNING, 11 to NoraThemeDaypart.NOON,
            14 to NoraThemeDaypart.AFTERNOON, 17 to NoraThemeDaypart.SUNSET, 19 to NoraThemeDaypart.EVENING,
            23 to NoraThemeDaypart.MIDNIGHT)
        hours.forEach { (hour, expected) -> assertEquals(expected, resolve(hour = hour).daypart) }
        assertEquals(NoraThemeDaypart.EVENING, resolve(hour = 22, minute = 59).daypart)
        assertEquals(NoraThemeDaypart.MIDNIGHT, resolve(hour = 4, minute = 59).daypart)
    }

    @Test fun countryOrVpnIsNotUsedAndSouthernHemisphereFlipsSeason() {
        val months = listOf(3 to NoraThemeSeason.SPRING, 6 to NoraThemeSeason.SUMMER,
            9 to NoraThemeSeason.AUTUMN, 12 to NoraThemeSeason.WINTER)
        months.forEach { (month, expected) -> assertEquals(expected, resolve(month = month).season) }
        assertEquals(NoraThemeSeason.SUMMER, resolve(latitude = -33.0).season)
        assertEquals(NoraThemeSeason.WINTER, resolve(latitude = Double.NaN).season)
        assertEquals(NoraThemeSeason.WINTER, resolve(latitude = -99.0).season)
    }

    @Test fun yaldaIsAnOvernightWindowAndWinsConflicts() {
        assertEquals(NoraThemeOccasion.NONE, resolve(hour = 17, minute = 59, persianMonth = 9, persianDay = 30).occasion)
        assertEquals(NoraThemeOccasion.YALDA, resolve(persianMonth = 9, persianDay = 30).occasion)
        assertEquals(NoraThemeOccasion.YALDA, resolve(hour = 5, minute = 59, persianMonth = 10, persianDay = 1).occasion)
        assertEquals(NoraThemeOccasion.NONE, resolve(hour = 6, persianMonth = 10, persianDay = 1).occasion)
        assertEquals(NoraThemeOccasion.YALDA, resolve(month = 1, day = 1, persianMonth = 9, persianDay = 30).occasion)
    }

    @Test fun nowruzEndsAtFourthDayAndGregorianNewYearWorksWithoutPersianCalendar() {
        for (day in 1..3) {
            assertEquals(NoraThemeOccasion.NOWRUZ, resolve(month = 3, persianMonth = 1, persianDay = day).occasion)
        }
        assertEquals(NoraThemeOccasion.NONE, resolve(month = 3, persianMonth = 1, persianDay = 4).occasion)
        assertEquals(NoraThemeOccasion.GREGORIAN_NEW_YEAR, resolve(month = 1, day = 1).occasion)
    }
    @Test fun gregorianCelebrationStartsOnNewYearsEveAtLocalSixPm() {
        assertEquals(NoraThemeOccasion.NONE, resolve(month = 12, day = 31, hour = 17, minute = 59).occasion)
        assertEquals(NoraThemeOccasion.GREGORIAN_NEW_YEAR, resolve(month = 12, day = 31, hour = 18).occasion)
        assertEquals(NoraThemeOccasion.GREGORIAN_NEW_YEAR, resolve(month = 1, day = 1, hour = 23, minute = 59).occasion)
        assertEquals(NoraThemeOccasion.NONE, resolve(month = 1, day = 2, hour = 0).occasion)
    }
    @Test fun immersiveArtworkPreservesOccasionsAndQuietRules() {
        val winter = resolve(month = 12, day = 15, hour = 20)
        val normal = NoraLayer()
        assertEquals("snow", noraAtmosphereId(winter, normal, "heavy-snow"))
        assertEquals("rain", noraAtmosphereId(winter, normal, "heavy-rain"))
        assertEquals("fog", noraAtmosphereId(winter, normal, "fog"))
        assertEquals("night", noraAtmosphereId(winter, normal, "sunny"))
        assertEquals("winter_clear", noraAtmosphereId(winter.copy(daypart = NoraThemeDaypart.NOON), normal, "sunny"))
        val festive = winter.copy(occasion = NoraThemeOccasion.GREGORIAN_NEW_YEAR)
        assertEquals("new_year", noraAtmosphereId(festive, normal, "snow"))
        assertEquals("yalda", noraAtmosphereId(winter.copy(occasion = NoraThemeOccasion.YALDA), normal, null))
        assertEquals("nowruz", noraAtmosphereId(winter.copy(occasion = NoraThemeOccasion.NOWRUZ), normal, null))
        assertEquals(null, noraAtmosphereId(festive, normal.copy(effect = "still"), "snow"))
        assertEquals(null, noraAtmosphereId(festive, normal.copy(intensity = 0), "snow"))
    }
}
