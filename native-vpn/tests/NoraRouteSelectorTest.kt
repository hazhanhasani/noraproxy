package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraRouteSelectorTest {
    @Test fun pendingReviewRemainsVisibleButCannotBeRankedForConnectionOrQuality() {
        val ready = NoraNode("ok", "IR", "ایران", "🇮🇷", 99L, "آماده", "VLESS")
        val pending = ready.copy(guid = "review", displayName = "نیازمند بازبینی",
            latencyMs = 1L, launchable = false, muxReview = "UDP_BYPASS")
        val invalid = ready.copy(guid = "invalid", launchable = false)
        val rows = listOf(pending, ready, invalid)
        assertEquals(setOf("ok", "review"), NoraRouteSelector.locationsInOrder(rows).map { it.guid }.toSet())
        for (sort in NoraListOrder.entries) {
            assertEquals(setOf("ok", "review"), sort.arrange(rows).map { it.guid }.toSet())
        }
        assertEquals(listOf(pending), NoraRouteSelector.searchLocations(rows, "بازبینی", emptySet()))
        assertEquals(listOf(pending), NoraRouteSelector.searchLocations(listOf(pending, ready), "", setOf("review"), favoritesOnly = true))
        assertEquals(listOf(ready), NoraRouteSelector.searchLocations(listOf(pending, ready), "", emptySet(), quality = NoraQualityFilter.Fast))
        assertEquals(1, NoraRouteCounts.from(rows).total)
        assertEquals(ready, NoraRouteSelector.forConnection(rows, null, null))
        assertNull(NoraRouteSelector.forConnection(rows, null, "review"))
        assertNull(NoraRouteSelector.bestInOrder(listOf(pending), null))
    }

    @Test fun tunneledIngressNeverMasqueradesAsTheConnectedExit() {
        val iranIngress = NoraNode("tunnel", "IR", "ایران", "🇮🇷", 38L)
        val route = NoraProbeRoute("tunnel", "subscription")
        val verified = NoraProbeState(NoraProbeStatus.Completed,
            NoraProbeResult("request", route, 38L, true), exitCountry = "DE")
        val waiting = NoraRouteSelector.homeCountry(iranIngress, true, route, NoraProbeState())
        assertEquals("UNKNOWN", waiting.code)
        assertEquals("🌐", waiting.flag)
        assertEquals("UNKNOWN", NoraRouteSelector.homeCountry(iranIngress, true, route, verified).code)
        assertEquals("UNKNOWN", NoraRouteSelector.homeCountry(iranIngress, true, route,
            verified.copy(exitCountry = "IR")).code)
        assertEquals("UNKNOWN", NoraRouteSelector.homeCountry(iranIngress, true,
            route.copy(groupId = "other"), verified).code)
        assertEquals("UNKNOWN", NoraRouteSelector.homeCountry(iranIngress, true,
            route, verified.copy(status = NoraProbeStatus.Measuring)).code)
        assertEquals("UNKNOWN", NoraRouteSelector.homeCountry(iranIngress, true,
            route, verified.copy(latest = verified.latest?.copy(latencyMs = -1L))).code)
        val disconnected = NoraRouteSelector.homeCountry(iranIngress, false, route, verified)
        assertEquals("IR", disconnected.code)
        assertEquals("ورودی: ایران", disconnected.name)
    }

    @Test fun automaticExitDoesNotDependOnLatencyAndCannotCrossRoutes() {
        val route = NoraProbeRoute("A", "G")
        val ingress = NoraNode("A", "IR", "ایران", "🇮🇷", 38L)
        val session = NoraAutoExitSession()
        val pending = session.begin("A")
        assertEquals("در حال سنجش خروجی",
            NoraRouteSelector.homeCountry(ingress, true, route, NoraProbeState(), pending).name)
        assertTrue(session.claim(pending))
        val verified = session.complete(pending, "8.8.8.8", "DE")!!
        assertEquals("DE", NoraRouteSelector.homeCountry(ingress, true, route, NoraProbeState(), verified).code)
        assertEquals("UNKNOWN", NoraRouteSelector.homeCountry(ingress, true, route.copy(guid = "B"),
            NoraProbeState(), verified).code)
        assertEquals("IR", NoraRouteSelector.homeCountry(ingress, false, route, NoraProbeState(), verified).code)
    }

    @Test fun aggregateUsageFollowsOnlyTheDisplayedSubscription() {
        val server = NoraNode("route", "DE", "آلمان", "🇩🇪", 42, subscriptionId = "provider")
        assertEquals("provider", NoraRouteSelector.usageGroup("", server))
        assertEquals("chosen", NoraRouteSelector.usageGroup("chosen", null))
        assertNull(NoraRouteSelector.usageGroup("", null))
        assertNull(NoraRouteSelector.usageGroup("", server.copy(subscriptionId = "")))
    }

    @Test fun isoCoverageIncludesCountriesAndTerritories() {
        assertTrue(NoraRouteSelector.supportedCountryCount >= 240)
    }

    @Test fun recognizesNamesFlagsCodesAndVariants() {
        val cases = mapOf(
            "🇩🇪 Germany" to "DE",
            "🇫🇷 Paris" to "FR",
            "Canada Toronto" to "CA",
            "سرور ژاپن" to "JP",
            "سرور آلمان 02" to "DE",
            "UK London" to "GB",
            "USA New York" to "US",
            "🇧🇷 Brasil" to "BR",
            "NZ Auckland" to "NZ",
            "🇿🇦 South Africa" to "ZA",
            "🇵🇹 Portugal" to "PT",
            "🇲🇦 Morocco" to "MA",
            "🇮🇸 Iceland" to "IS",
            "🇰🇪 Kenya" to "KE",
            "🇻🇳 Vietnam" to "VN",
            "🇽🇰 Kosovo" to "XK"
        )
        cases.forEach { (name, code) ->
            assertEquals(code, NoraRouteSelector.identify(name).code, name)
        }
    }

    @Test fun flagsOverrideConflictingName() {
        assertEquals("DE", NoraRouteSelector.identify("🇩🇪 USA premium").code)
    }

    @Test fun searchesPersianEnglishAliasesAndIsoCodes() {
        val germany = NoraNode("de", "DE", "آلمان", "🇩🇪", 50L)
        val france = NoraNode("fr", "FR", "فرانسه", "🇫🇷", 25L)
        val canada = NoraNode("ca", "CA", "کانادا", "🇨🇦", 70L)
        val all = listOf(france, germany, canada)
        assertEquals(listOf(germany), NoraRouteSelector.searchLocations(all, "germany", emptySet()))
        assertEquals(listOf(france), NoraRouteSelector.searchLocations(all, "فرانسه", emptySet()))
        assertEquals(listOf(canada), NoraRouteSelector.searchLocations(all, "CA", emptySet()))
        val britain = NoraNode("gb", "GB", "بریتانیا", "🇬🇧", 45L)
        assertEquals(listOf(britain), NoraRouteSelector.searchLocations(all + britain, "UK", emptySet()))
        assertEquals(listOf(germany), NoraRouteSelector.searchLocations(all, "berlin", emptySet()))
        assertEquals(emptyList<NoraNode>(), NoraRouteSelector.searchLocations(all, "xyz", emptySet()))
    }

    @Test fun partialEnglishAliasMatchesEveryLocationWithThatCountry() {
        val germany = NoraNode("de-a", "DE", "آلمان", "🇩🇪", 50L)
        val duplicateGermany = NoraNode("de-b", "DE", "آلمان", "🇩🇪", 60L)
        val netherlands = NoraNode("nl", "NL", "هلند", "🇳🇱", 30L)
        assertEquals(listOf(germany, duplicateGermany),
            NoraRouteSelector.searchLocations(
                listOf(germany, duplicateGermany, netherlands), "germ", emptySet()))
        assertEquals(listOf(netherlands),
            NoraRouteSelector.searchLocations(listOf(germany, netherlands), "holland", emptySet()))
    }

    @Test fun shortPartialAliasDoesNotAccidentallyMatchEveryCountry() {
        val germany = NoraNode("de", "DE", "آلمان", "🇩🇪", 50L)
        val netherlands = NoraNode("nl", "NL", "هلند", "🇳🇱", 30L)
        val nodes = listOf(germany, netherlands)
        assertEquals(emptyList<NoraNode>(),
            NoraRouteSelector.searchLocations(nodes, "ge", emptySet()))
        assertEquals(listOf(germany),
            NoraRouteSelector.searchLocations(nodes, "DE", emptySet()))
    }

    @Test fun favoritesRemainFilterableWithoutJumpingAheadOfLowerPing() {
        val germany = NoraNode("de", "DE", "آلمان", "🇩🇪", 50L)
        val france = NoraNode("fr", "FR", "فرانسه", "🇫🇷", 25L)
        val canada = NoraNode("ca", "CA", "کانادا", "🇨🇦", 70L)
        val all = listOf(france, germany, canada)
        assertEquals(listOf(france, germany, canada),
            NoraRouteSelector.searchLocations(all, "", setOf("ca")))
        assertEquals(listOf(canada),
            NoraRouteSelector.searchLocations(all, "", setOf("ca"), true))
        assertEquals(emptyList<NoraNode>(),
            NoraRouteSelector.searchLocations(all, "Germany", setOf("ca"), true))
    }

    @Test fun everyLaunchableConfigRemainsVisibleInLatencyOrder() {
        val slow = NoraNode("de-slow", "DE", "آلمان", "🇩🇪", 150L)
        val faster = slow.copy(guid = "de-fast", latencyMs = 42L)
        val failed = slow.copy(guid = "de-failed", latencyMs = -1L)
        val untested = slow.copy(guid = "us-new", countryCode = "US", latencyMs = 0L)
        val france = slow.copy(guid = "fr", countryCode = "FR", latencyMs = 31L)
        assertEquals(listOf(france, faster, slow, untested, failed),
            NoraRouteSelector.locations(listOf(slow, failed, untested, faster, france)))
    }

    @Test fun individualCardAndNativeConnectUseTheSameGuidEvenWhenTheRankingChanges() {
        val fast = NoraNode("fast", "DE", "آلمان", "🇩🇪", 42L)
        val other = fast.copy(guid = "other", latencyMs = 150L)
        val differentCountry = fast.copy(guid = "fr", countryCode = "FR", latencyMs = 12L)
        val shown = NoraRouteSelector.locations(listOf(other, fast, differentCountry))
            .first { it.countryCode == "DE" }
        assertEquals("fast", shown.guid)
        val later = listOf(other.copy(latencyMs = 20L), fast, differentCountry)
        assertEquals("fast", NoraRouteSelector.forConnection(later, "DE", shown.guid)?.guid)
        assertEquals("other", NoraRouteSelector.forConnection(later, "DE", null)?.guid)
        assertNull(NoraRouteSelector.forConnection(later, "DE", "fr"))
        assertNull(NoraRouteSelector.forConnection(listOf(fast.copy(launchable = false)),
            "DE", fast.guid))
        assertEquals(listOf(other), NoraRouteSelector.locations(listOf(other, fast.copy(launchable = false))))
        assertNull(NoraRouteSelector.forConnection(later.filterNot { it.guid == "fast" },
            "DE", shown.guid))
    }

    @Test fun adaptiveOrderPreservesIndividualConfigsAndSearch() {
        val stable = NoraNode("stable", "DE", "آلمان", "🇩🇪", 72L)
        val fast = NoraNode("fast", "DE", "آلمان", "🇩🇪", 20L)
        val france = NoraNode("fr", "FR", "فرانسه", "🇫🇷", 30L)
        val ranked = listOf(stable, fast, france)
        assertEquals(ranked, NoraRouteSelector.locationsInOrder(ranked))
        assertEquals("stable", NoraRouteSelector.bestInOrder(ranked, "DE")?.guid)
        assertEquals("stable", NoraRouteSelector.forConnectionInOrder(ranked, "DE", null)?.guid)
        assertEquals("fast", NoraRouteSelector.forConnectionInOrder(ranked, "DE", "fast")?.guid)
        assertEquals(listOf(stable, fast),
            NoraRouteSelector.searchLocations(ranked, "Germany", emptySet(), preserveOrder = true))
    }

    @Test fun unknownLocationsRemainDistinct() {
        assertEquals("UNKNOWN:first", NoraRouteSelector.identify("server alpha", "first").code)
        assertEquals("UNKNOWN:second", NoraRouteSelector.identify("server beta", "second").code)
        assertNotEquals("US", NoraRouteSelector.identify("useless server").code)
    }

    @Test fun qualityFiltersAreAppliedToIndividualConfigs() {
        val stable = NoraNode("stable", "DE", "آلمان", "🇩🇪", 400L)
        val fast = stable.copy(guid = "fast", latencyMs = 20L)
        val failed = stable.copy(guid = "failed", latencyMs = -1L)
        val routes = listOf(stable, fast, failed)
        val matches = NoraRouteSelector.searchLocations(routes, "germany", setOf("stable", "fast", "failed"),
            favoritesOnly = true, preserveOrder = true, quality = NoraQualityFilter.Fast)
        assertEquals(listOf(fast), matches)
        assertEquals(listOf(failed), NoraRouteSelector.searchLocations(
            routes, "", emptySet(), quality = NoraQualityFilter.NoResponse))
        assertTrue(NoraRouteSelector.searchLocations(routes, "", setOf("unrelated"),
            favoritesOnly = true, quality = NoraQualityFilter.Fast).isEmpty())
    }

    @Test fun searchNormalizesNumeralsAndFindsFlagsLabelsAndProtocols() {
        val de = NoraNode("a", "DE", "آلمان", "🇩🇪", 90L, "آزمایشی 12", "VLESS")
        val fr = NoraNode("b", "FR", "فرانسه", "🇫🇷", 25L, "پاریس ۳", "VMESS")
        val routes = listOf(de, fr)
        for (term in listOf("🇩🇪", "آزمايشي ۱۲", "١٢", "🇩🇪 12")) {
            assertEquals(listOf(de), NoraRouteSelector.searchLocations(routes, term, emptySet()))
        }
        assertEquals(listOf(fr), NoraRouteSelector.searchLocations(routes, "3", emptySet()))
        assertEquals(listOf(fr), NoraRouteSelector.searchLocations(routes, "vmess", emptySet(),
            includeProtocol = true))
        assertTrue(NoraRouteSelector.searchLocations(routes, "🇫🇷 12", emptySet()).isEmpty())
    }

    @Test fun iranIngressAndUnknownRoutesStayDistinctEvenWithDuplicateRemarks() {
        val routes = (0 until 156).map { i ->
            val known = i < 152
            NoraNode("profile-$i", if (known) "IR" else "UNKNOWN:profile-$i",
                if (known) "ایران" else "کشور نامشخص", if (known) "🇮🇷" else "🌐",
                (200 - i).toLong(), if (known) "🇮🇹 Rome" else "نامشخص", "VLESS")
        }
        val all = NoraRouteSelector.locationsInOrder(routes + routes[0])
        assertEquals(156, all.size)
        assertEquals(routes.map { it.guid }, all.map { it.guid })
        for (order in NoraListOrder.entries) {
            assertEquals(156, order.arrange(routes).size)
            assertEquals(routes.map { it.guid }.toSet(), order.arrange(routes).map { it.guid }.toSet())
        }
        assertEquals("profile-155", NoraListOrder.Ping.arrange(routes).first().guid)
        val titles = NoraRouteSelector.locationTitles(all)
        assertEquals(156, titles.values.toSet().size)
        assertEquals(titles, NoraRouteSelector.locationTitles(all.reversed()))
        assertEquals(152, NoraRouteSelector.searchLocations(all, "IR", emptySet()).size)
        assertEquals(152, NoraRouteSelector.searchLocations(all, "🇮🇹 Rome", emptySet()).size)
        assertTrue(all.take(152).all { NoraRouteSelector.ingressLabel(it) == "ورودی: ایران" })
        assertEquals(4, all.count { it.countryCode.startsWith("UNKNOWN:") })
        val ids = setOf("profile-99", "profile-155")
        assertEquals(ids, NoraRouteSelector.searchLocations(all, "", ids, favoritesOnly = true)
            .map { it.guid }.toSet())
        assertEquals("profile-99", NoraRouteSelector.forConnection(all, "IR", "profile-99")?.guid)
    }

    @Test fun legacyCountryBookmarksChooseOnlyOneExactVisibleRoute() {
        val first = NoraNode("first", "IR", "ایران", "🇮🇷", 0L)
        val second = first.copy(guid = "second")
        val unknown = first.copy(guid = "unknown", countryCode = "UNKNOWN:unknown")
        assertEquals(mapOf("IR" to "first"), NoraRouteSelector.legacyRouteIds(
            listOf(first, second, unknown), listOf("IR", "DE")))
    }

    @Test fun qualityBoundariesAndCountsDoNotTreatUntestedAsFailure() {
        val routes = listOf(-1L, 0L, 1L, 150L, 151L, 350L, 351L).map {
            NoraNode(it.toString(), "DE", "آلمان", "🇩🇪", it)
        }
        val invalid = routes.first().copy(guid = "invalid", launchable = false)
        val counts = NoraRouteCounts.from(routes + invalid)
        assertEquals(NoraRouteCounts(5, 1, 1), counts)
        assertEquals(7, counts.total)
        assertEquals(listOf(7, 2, 2, 1, 1, 1),
            NoraQualityFilter.entries.map { option -> routes.count { option.matches(it) } })
    }

    @Test fun allGroupsAndDefaultHaveDifferentIndexesAndDeduplicateInOrder() {
        val all = { listOf("personal", "remote", "personal") }
        val single: (String) -> List<String> = { listOf(it) }
        assertEquals(listOf("personal", "remote"), NoraRouteSelector.groupGuids("", all, single))
        assertEquals(listOf("default"), NoraRouteSelector.groupGuids("default", all, single))
        assertEquals(listOf("remote"), NoraRouteSelector.groupGuids("remote", all, single))
    }
}
