package com.v2ray.ang.ui.main

internal enum class NoraThemeSeason { SPRING, SUMMER, AUTUMN, WINTER }
internal enum class NoraThemeDaypart { DAWN, SUNRISE, MORNING, NOON, AFTERNOON, SUNSET, EVENING, MIDNIGHT }
internal enum class NoraThemeOccasion { NONE, YALDA, NOWRUZ, GREGORIAN_NEW_YEAR }

/** Calendar fields are already in the device's current local zone; months are one-based. */
internal data class NoraThemeClock(
    val month: Int,
    val day: Int,
    val minuteOfDay: Int,
    val persianMonth: Int?,
    val persianDay: Int?
)

internal data class NoraThemeScene(
    val season: NoraThemeSeason,
    val daypart: NoraThemeDaypart,
    val occasion: NoraThemeOccasion
)

/** Pure fallback rules. This module neither needs an Android Context nor knows about a VPN route. */
internal object NoraDynamicThemeResolver {
    fun resolve(clock: NoraThemeClock, latitude: Double? = null): NoraThemeScene {
        val northern = when (clock.month) {
            in 3..5 -> NoraThemeSeason.SPRING
            in 6..8 -> NoraThemeSeason.SUMMER
            in 9..11 -> NoraThemeSeason.AUTUMN
            else -> NoraThemeSeason.WINTER
        }
        val season = if (latitude != null && latitude in -90.0..<0.0) {
            when (northern) {
                NoraThemeSeason.SPRING -> NoraThemeSeason.AUTUMN
                NoraThemeSeason.SUMMER -> NoraThemeSeason.WINTER
                NoraThemeSeason.AUTUMN -> NoraThemeSeason.SPRING
                NoraThemeSeason.WINTER -> NoraThemeSeason.SUMMER
            }
        } else northern

        val minutes = clock.minuteOfDay
        val daypart = when (minutes) {
            in 300..359 -> NoraThemeDaypart.DAWN
            in 360..419 -> NoraThemeDaypart.SUNRISE
            in 420..659 -> NoraThemeDaypart.MORNING
            in 660..839 -> NoraThemeDaypart.NOON
            in 840..1019 -> NoraThemeDaypart.AFTERNOON
            in 1020..1139 -> NoraThemeDaypart.SUNSET
            in 1140..1379 -> NoraThemeDaypart.EVENING
            else -> NoraThemeDaypart.MIDNIGHT
        }
        val yalda = (clock.persianMonth == 9 && clock.persianDay == 30 && minutes >= 1080) ||
            (clock.persianMonth == 10 && clock.persianDay == 1 && minutes < 360)
        val occasion = when {
            yalda -> NoraThemeOccasion.YALDA
            clock.persianMonth == 1 && clock.persianDay in 1..3 -> NoraThemeOccasion.NOWRUZ
            (clock.month == 1 && clock.day == 1) ||
                (clock.month == 12 && clock.day == 31 && minutes >= 1080) -> NoraThemeOccasion.GREGORIAN_NEW_YEAR
            else -> NoraThemeOccasion.NONE
        }
        return NoraThemeScene(season, daypart, occasion)
    }
}
