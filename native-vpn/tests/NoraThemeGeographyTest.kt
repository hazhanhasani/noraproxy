package com.v2ray.ang.ui.main

import java.time.Instant
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraThemeGeographyTest {
    private val now = 120_000L
    private fun fix(latitude: Double, longitude: Double, accuracy: Double = 1500.0, elapsed: Long = now - 1000,
        area: NoraThemeAreaEvidence? = null) = NoraThemeForegroundFix(latitude, longitude, accuracy, elapsed, area)

    @Test fun disclosureChoiceNeverTreatsADeclineAsLocationConsent() {
        assertEquals(NoraThemeConsent.INTRO, NoraThemeConsent.restore(false, false))
        assertEquals(NoraThemeConsent.INTRO, NoraThemeConsent.restore(false, true))
        assertEquals(NoraThemeConsent.DECLINED, NoraThemeConsent.restore(true, false))
        assertEquals(NoraThemeConsent.REQUESTED, NoraThemeConsent.restore(true, true))
        for (state in listOf(NoraThemeConsent.LOADING, NoraThemeConsent.INTRO, NoraThemeConsent.DECLINED, 99)) {
            assertFalse(NoraThemeConsent.mayLocate(state))
        }
        assertTrue(NoraThemeConsent.mayLocate(NoraThemeConsent.REQUESTED))
    }

    @Test fun allBundledCitiesMatchTheSharedCatalogAndNothingIsNearestByDefault() {
        val expected = setOf("sanandaj", "rasht", "tehran", "isfahan", "shiraz", "tabriz")
        assertEquals(expected, NoraAndroidThemeCatalog.cities.map { it.id }.toSet())
        NoraAndroidThemeCatalog.cities.forEach { city ->
            val got = NoraThemeGeography.resolve(fix(city.latitude, city.longitude), now)
            assertEquals(NoraRegionalScope.CITY, got.scope)
            assertEquals(city.id, got.sceneId)
            assertEquals(city.region, got.region)
            assertEquals("IR", got.country)
        }
        assertEquals("nora", NoraThemeGeography.resolve(fix(37.39, 49.68), now).sceneId)
    }

    @Test fun uncertaintyAndUnverifiedAreaCannotClaimASpecificLocation() {
        assertNull(NoraThemeGeography.resolve(fix(35.31, 47.0, 8500.0), now).city)
        val gilan = NoraThemeAreaEvidence("IR", "gilan", now - 1000)
        val ambiguous = NoraThemeGeography.resolve(fix(37.35, 49.59, 3500.0, area = gilan), now)
        assertEquals("caspian", ambiguous.sceneId)
        assertNull(ambiguous.city)
        assertEquals("nora", NoraThemeGeography.resolve(fix(37.50, 49.20, area = gilan.copy(observedAtElapsedMs = now - 2000)), now).sceneId)
        assertNull(NoraThemeGeography.resolve(fix(35.69, 51.42, area = NoraThemeAreaEvidence("AF", null, now - 1000)), now).city)
        assertEquals(NoraThemeHemisphere.SOUTH, NoraThemeGeography.resolve(fix(-.2, -180.0), now).hemisphere)
        assertNull(NoraThemeGeography.resolve(fix(-.005, 179.996, 2500.0), now).hemisphere)
    }

    @Test fun permissionLossStaleFutureAndMalformedFixesFallBackWithoutSceneOrCoordinates() {
        val area = NoraThemeAreaEvidence("IR", "gilan", now - 1000)
        assertEquals(NoraRegionalTheme(), NoraThemeGeography.resolve(null, now))
        assertEquals(NoraRegionalTheme(), NoraThemeGeography.resolve(fix(37.28, 49.59, 0.0, area = area), now))
        assertEquals(NoraRegionalTheme(), NoraThemeGeography.resolve(fix(37.28, 49.59, elapsed = now + 1), now))
        assertEquals(NoraRegionalTheme(), NoraThemeGeography.resolve(fix(Double.NaN, 49.59), now))
        assertEquals(NoraRegionalTheme(), NoraThemeGeography.resolve(fix(37.28, 49.59, 50_001.0), now))
        assertEquals(NoraRegionalTheme(), NoraThemeGeography.resolve(fix(37.28, 49.59), now + 600_000))
        assertFalse(fix(37.28, 49.59).toString().contains("37.28"))
    }

    @Test fun vpnIndependentPresentationCombinesCalendarSolarLandscapeAndBoundedMoon() {
        val timestamp = Instant.parse("2026-12-21T14:30:00Z").toEpochMilli()
        val civil = NoraThemeClock(12, 21, 18*60, 9, 30)
        val fallback = NoraThemePresentationResolver.resolve(civil, "2026-12-21", "Asia/Tehran", timestamp, now, null)
        val active = NoraThemePresentationResolver.resolve(civil, "2026-12-21", "Asia/Tehran", timestamp, now, fix(35.31, 47.0))
        assertEquals(NoraThemeOccasion.YALDA, active.scene.occasion)
        assertEquals("sanandaj", active.location.sceneId)
        assertEquals(NoraThemeDaypart.SUNSET, fallback.scene.daypart)
        assertEquals(NoraThemeDaypart.EVENING, active.scene.daypart)
        assertNotNull(active.moon)
        assertEquals(active.moon, fallback.moon)
        assertTrue(active.moon!!.illuminationStep in 0..24)
        val summer = NoraThemePresentationResolver.resolve(civil, "2026-12-21", "Australia/Melbourne", timestamp, now, fix(-38.0, 145.0))
        assertEquals(NoraThemeSeason.SUMMER, summer.scene.season)
        assertEquals("nora", summer.location.sceneId)
    }
}
