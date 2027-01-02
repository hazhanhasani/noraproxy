package com.v2ray.ang.ui.main

import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.Utils
import java.util.Locale

/** An ISO 3166-1 location, with a few commonly used non-ISO location aliases. */
internal data class NoraCountry(val code: String, val name: String, val flag: String)

internal data class NoraNode(
    val guid: String,
    val countryCode: String,
    val countryName: String,
    val flag: String,
    val latencyMs: Long,
    val displayName: String = "",
    val protocol: String = "",
    val launchable: Boolean = true,
    val subscriptionId: String = "",
    val endpoint: NoraEndpoint? = null,
    val muxReview: String? = null
)

internal enum class NoraListOrder(val label: String) {
    Smart("پیش‌فرض"), Ping("کمترین پینگ"), Name("نام کشور"), Count("تعداد سرور");

    fun arrange(routes: List<NoraNode>): List<NoraNode> {
        val entries = NoraRouteSelector.locationsInOrder(routes)
        return when (this) {
            Smart -> entries
            Ping -> NoraRouteSelector.rank(entries)
            Name -> entries.sortedBy { it.countryName }
            Count -> {
                val counts = entries.groupingBy { it.locationGroup }.eachCount()
                entries.sortedByDescending { counts.getValue(it.locationGroup) }
            }
        }
    }
}

internal val NoraNode.locationGroup: String
    get() = if (countryCode.startsWith("UNKNOWN:")) "UNKNOWN" else countryCode

internal enum class NoraQualityFilter(val label: String) {
    All("همه"), Fast("تا ۱۵۰ ms"), Usable("۱۵۱ تا ۳۵۰ ms"), Slow("بیش از ۳۵۰ ms"),
    NoResponse("بی‌پاسخ"), Unmeasured("سنجش نشده");

    fun matches(route: NoraNode): Boolean = when {
        this == All -> true
        route.muxReview != null -> false
        else -> when (this) {
            NoraQualityFilter.All -> true
            NoraQualityFilter.Fast -> route.latencyMs in 1L..150L
            NoraQualityFilter.Usable -> route.latencyMs in 151L..350L
            NoraQualityFilter.Slow -> route.latencyMs > 350L
            NoraQualityFilter.NoResponse -> route.latencyMs < 0L
            NoraQualityFilter.Unmeasured -> route.latencyMs == 0L
        }
    }
}

internal data class NoraRouteCounts(val responding: Int, val unanswered: Int, val unknown: Int) {
    val total get() = responding + unanswered + unknown

    companion object {
        fun from(routes: List<NoraNode>): NoraRouteCounts {
            var responding = 0
            var unanswered = 0
            var unknown = 0
            for (route in routes) {
                if (!route.launchable) continue
                when {
                    route.latencyMs > 0 -> responding++
                    route.latencyMs < 0 -> unanswered++
                    else -> unknown++
                }
            }
            return NoraRouteCounts(responding, unanswered, unknown)
        }
    }
}

internal object NoraRouteSelector {
    private val persian = Locale.forLanguageTag("fa")
    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    private val diacritics = Regex("[\\u064B-\\u065F\\u0670]")
    private fun normalize(text: String): String = text.lowercase(Locale.ROOT)
        .replace('ي', 'ی').replace('ك', 'ک').replace('‌', ' ')
        .replace(diacritics, "").replace(punctuation, " ").trim()

    // Normalize only the public labels used for search, never an import payload.
    private fun searchKey(value: String): String = buildString {
        for (c in normalize(value)) append(when (c) {
            in '۰'..'۹' -> '0' + (c - '۰')
            in '٠'..'٩' -> '0' + (c - '٠')
            else -> c
        })
    }

    private fun flag(code: String): String =
        String(Character.toChars(0x1F1E6 + (code[0] - 'A'))) +
            String(Character.toChars(0x1F1E6 + (code[1] - 'A')))

    // Android/Java ships the full ISO inventory, including dependent territories.
    private val regions: Map<String, Locale> = Locale.getISOCountries()
        .associateWith { code -> Locale.Builder().setRegion(code).build() }
    private val countries: Map<String, NoraCountry> = regions.mapValues { (code, locale) ->
        val localized = locale.getDisplayCountry(persian)
        val english = locale.getDisplayCountry(Locale.ENGLISH)
        NoraCountry(code, localized.takeUnless { it.isBlank() || it.equals(code, true) } ?: english, flag(code))
    } + mapOf("XK" to NoraCountry("XK", "کوزوو", "🇽🇰"))

    internal val supportedCountryCount: Int get() = countries.size

    /** Common tags seen in subscription names, plus Persian and historic variants. */
    private val extraAliases: Map<String, List<String>> = mapOf(
        "US" to listOf("usa", "u s a", "america", "آمریکا", "ایالات متحده", "new york", "los angeles"),
        "GB" to listOf("uk", "britain", "great britain", "england", "scotland", "wales", "انگلیس", "انگلستان", "بریتانیا", "london"),
        "DE" to listOf("germany", "deutschland", "آلمان", "frankfurt", "berlin", "munich"),
        "NL" to listOf("holland", "netherlands", "هلند", "amsterdam", "rotterdam"),
        "AE" to listOf("uae", "u a e", "emirates", "امارات", "دبی", "dubai", "abu dhabi"),
        "TR" to listOf("turkey", "turkiye", "türkiye", "ترکیه", "استانبول", "istanbul", "ankara"),
        "RU" to listOf("russia", "روسیه", "moscow", "مسکو"),
        "KR" to listOf("south korea", "republic of korea", "کره جنوبی", "seoul"),
        "KP" to listOf("north korea", "کره شمالی"),
        "CN" to listOf("china", "چین", "beijing", "shanghai"),
        "TW" to listOf("taiwan", "تایوان", "taipei"),
        "HK" to listOf("hong kong", "هنگ کنگ"),
        "IR" to listOf("iran", "ایران", "tehran", "تهران"),
        "FR" to listOf("france", "فرانسه", "paris", "پاریس"),
        "FI" to listOf("finland", "فنلاند", "helsinki"),
        "SE" to listOf("sweden", "سوئد", "stockholm"),
        "NO" to listOf("norway", "نروژ", "oslo"),
        "DK" to listOf("denmark", "دانمارک", "copenhagen"),
        "CH" to listOf("switzerland", "swiss", "سوئیس", "زوریخ", "zurich"),
        "AT" to listOf("austria", "اتریش", "vienna"),
        "ES" to listOf("spain", "اسپانیا", "madrid"),
        "IT" to listOf("italy", "ایتالیا", "rome", "milan"),
        "JP" to listOf("japan", "ژاپن", "tokyo", "توکیو"),
        "SG" to listOf("singapore", "سنگاپور"),
        "IN" to listOf("india", "هند", "mumbai"),
        "CA" to listOf("canada", "کانادا", "toronto", "تورنتو", "montreal"),
        "AU" to listOf("australia", "استرالیا", "sydney", "melbourne"),
        "NZ" to listOf("new zealand", "نیوزیلند", "auckland"),
        "BR" to listOf("brazil", "brasil", "برزیل", "sao paulo"),
        "AR" to listOf("argentina", "آرژانتین"),
        "UA" to listOf("ukraine", "اوکراین", "kyiv", "kiev"),
        "PL" to listOf("poland", "لهستان", "warsaw"),
        "CZ" to listOf("czechia", "czech republic", "جمهوری چک", "چک", "prague"),
        "RO" to listOf("romania", "رومانی"),
        "HU" to listOf("hungary", "مجارستان"),
        "SA" to listOf("saudi arabia", "عربستان", "riyadh", "ksa"),
        "QA" to listOf("qatar", "قطر", "doha"),
        "BH" to listOf("bahrain", "بحرین"),
        "IQ" to listOf("iraq", "عراق", "baghdad"),
        "EG" to listOf("egypt", "مصر", "cairo"),
        "ZA" to listOf("south africa", "آفریقای جنوبی"),
        "XK" to listOf("kosovo", "کوزوو"),
        "CI" to listOf("ivory coast", "cote d ivoire", "ساحل عاج"),
        "CD" to listOf("dr congo", "drc", "democratic republic of the congo")
    )

    private data class Matcher(val key: String, val country: NoraCountry, val regex: Regex)
    private val patterns: List<Matcher> = countries.values.flatMap { country ->
        val locale = regions[country.code]
        val names = listOfNotNull(
            country.code,
            locale?.let { runCatching { it.getISO3Country() }.getOrNull() },
            country.name,
            locale?.getDisplayCountry(Locale.ENGLISH),
            locale?.getDisplayCountry(locale)
        ) + extraAliases[country.code].orEmpty()
        names.mapNotNull { raw ->
            val key = normalize(raw)
            if (key.isBlank()) null else Matcher(
                key, country,
                Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(key) + "(?![\\p{L}\\p{N}])")
            )
        }
    }.distinctBy { it.country.code to it.key }.sortedByDescending { it.key.length }

    fun country(code: String?): NoraCountry? = countries[code]

    /** GeoIP of the configured endpoint describes ingress only, even when it is a relay. */
    fun ingressLabel(route: NoraNode): String =
        if (route.countryCode.startsWith("UNKNOWN")) "کشور نامشخص" else "ورودی: ${route.countryName}"

    /** Only a successful current-route proxy measurement may identify the active exit.
     * Never substitute the entrance GeoIP, the server remark or its flag for egress.
     */
    fun homeCountry(
        route: NoraNode?, connected: Boolean, currentRoute: NoraProbeRoute?, probe: NoraProbeState, autoExit: NoraExitSnapshot? = null
    ): NoraCountry {
        if (connected) {
            val automatic = country(autoExit?.verifiedCountry(currentRoute?.guid))
            if (automatic != null) return automatic.copy(name = "خروجی: ${automatic.name}")
            if (autoExit?.guid == currentRoute?.guid && autoExit?.phase == NoraExitPhase.Measuring)
                return NoraCountry("UNKNOWN", "در حال سنجش خروجی", "🌐")
            // Legacy HTTP/latency responses cannot prove forced active egress.
            return NoraCountry("UNKNOWN", "کشور خروجی تأیید نشده", "🌐")
        }
        return route?.let { NoraCountry(it.countryCode, ingressLabel(it), it.flag) }
            ?: NoraCountry("UNKNOWN", "بدون لوکیشن", "🌐")
    }

    /** Profile labels are searchable, but cannot supply location evidence. */
    fun endpointCountry(endpoint: NoraEndpoint?, guid: String): NoraCountry =
        country(endpoint?.country) ?: NoraCountry("UNKNOWN:$guid", "کشور نامشخص", "🌐")

    /** For typed search aliases and flags only. */
    internal fun identify(label: String, unknownKey: String = ""): NoraCountry {
        var index = 0
        while (index < label.length) {
            val first = label.codePointAt(index)
            val next = index + Character.charCount(first)
            if (first in 0x1F1E6..0x1F1FF && next < label.length) {
                val second = label.codePointAt(next)
                if (second in 0x1F1E6..0x1F1FF) {
                    val code = "" + ('A' + (first - 0x1F1E6)) + ('A' + (second - 0x1F1E6))
                    countries[code]?.let { return it }
                }
            }
            index = next
        }
        val normalized = normalize(label)
        patterns.firstOrNull { it.regex.containsMatchIn(normalized) }?.let { return it.country }
        return NoraCountry("UNKNOWN:" + unknownKey, "کشور نامشخص", "🌐")
    }

    /**
     * Searches local country labels and ISO aliases. Never fetches the network
     * or inspects private proxy credentials. Favorites are keyed by exact profile GUID; filtering never overrides measured latency order.
     */
    internal fun searchLocations(
        locations: List<NoraNode>,
        query: String,
        favorites: Set<String>,
        favoritesOnly: Boolean = false,
        preserveOrder: Boolean = false,
        quality: NoraQualityFilter = NoraQualityFilter.All,
        includeProtocol: Boolean = false
    ): List<NoraNode> {
        val raw = query.take(80).trim()
        val term = searchKey(raw)
        val flagCode = if (raw.isNotEmpty() && raw.codePointAt(0) in 0x1F1E6..0x1F1FF)
            identify(raw).code.takeUnless { it.startsWith("UNKNOWN:") } else null
        // A flag in a provider's remark is searchable as a label. It is not GeoIP evidence.
        val queriedFlag = flagCode?.let(::flag)
        // Resolve matching aliases once per query instead of re-running every
        // country regex for every visible server. This matters with large
        // subscriptions and frequent search-as-you-type recompositions.
        val matchingCountries = if (term.isEmpty()) emptySet() else patterns.asSequence()
            .filter { pattern ->
                pattern.key == term || (term.length >= 3 && pattern.key.contains(term))
            }.map { it.country.code }.toSet()
        val filtered = locations.filter { node ->
            quality.matches(node) && (!favoritesOnly || node.guid in favorites) &&
                (flagCode == null || node.countryCode == flagCode ||
                    (queriedFlag != null && node.displayName.contains(queriedFlag))) &&
                when {
                    raw.isEmpty() -> true
                    term.isEmpty() -> flagCode != null || node.displayName.contains(raw)
                    else -> node.countryCode.lowercase(Locale.ROOT) == term ||
                        node.countryCode in matchingCountries || searchKey(node.countryName).contains(term) ||
                        searchKey(node.displayName).contains(term) ||
                        (includeProtocol && searchKey(node.protocol).contains(term))
                }
        }
        return if (preserveOrder) filtered else rank(filtered)
    }

    // The upstream All tab uses an empty ID. MMKV interprets an empty ID passed
    // to decodeServerList as Default, so choose the aggregate index explicitly.
    fun groupGuids(
        groupId: String,
        all: () -> List<String> = { MmkvManager.decodeAllServerList() },
        single: (String) -> List<String> = { MmkvManager.decodeServerList(it) }
    ): List<String> = (if (groupId.isEmpty()) all() else single(groupId)).distinct()

    fun load(groupId: String, launchableOnly: Boolean = false): List<NoraNode> =
        groupGuids(groupId).mapNotNull { guid ->
            val profile = MmkvManager.decodeServerConfig(guid) ?: return@mapNotNull null
            // Match LauncherManager's lightweight checks. Xray still owns full validation.
            val review = profile.noraMuxReason()
            val launchable = review == null && (profile.configType.isComplexType() ||
                Utils.isValidUrl(profile.server) || Utils.isPureIpAddress(profile.server.orEmpty()))
            if (launchableOnly && !launchable) return@mapNotNull null
            val endpoint = NoraMeasurements.read(guid, profile)
            val country = endpointCountry(endpoint, guid)
            NoraNode(
                guid, country.code, country.name, country.flag,
                if (review != null) 0L else MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L,
                displayName = profile.remarks.take(160).filterNot { it.isISOControl() }
                    .trim().takeUnless { "://" in it }.orEmpty(),
                protocol = profile.configType.name,
                launchable = launchable,
                subscriptionId = profile.subscriptionId,
                endpoint = endpoint,
                muxReview = review
            )
        }

    // Measured native delay (>0ms) beats untested (0), which beats failed (<0).
    private val latencyOrder =
        compareBy<NoraNode> { if (it.latencyMs > 0L) 0 else if (it.latencyMs == 0L) 1 else 2 }
            .thenBy { if (it.latencyMs > 0L) it.latencyMs else Long.MAX_VALUE }
            .thenBy { it.guid }

    fun rank(nodes: List<NoraNode>): List<NoraNode> = nodes.sortedWith(latencyOrder)

    /** An aggregate tab has no quota. Only use the subscription of the displayed route. */
    fun usageGroup(groupId: String, displayed: NoraNode?): String? =
        groupId.takeIf { it.isNotBlank() } ?: displayed?.subscriptionId?.takeIf { it.isNotBlank() }

    fun bestForCountry(nodes: List<NoraNode>, countryCode: String?): NoraNode? =
        nodes.asSequence().filter { it.launchable && (countryCode == null || it.countryCode == countryCode) }
            .minWithOrNull(latencyOrder)

    /** Keep an explicit card selection exact through native start and revalidation. */
    fun forConnection(nodes: List<NoraNode>, countryCode: String?, pinnedGuid: String?): NoraNode? =
        if (pinnedGuid == null) bestForCountry(nodes, countryCode)
        else nodes.firstOrNull {
            it.launchable && it.guid == pinnedGuid && (countryCode == null || it.countryCode == countryCode)
        }

    /** Keep each launchable or reviewable configuration visible; review is never eligible for a connection. */
    fun locationsInOrder(nodes: List<NoraNode>): List<NoraNode> =
        nodes.filter { it.launchable || it.muxReview != null }.distinctBy { it.guid }

    /** Number identical display labels for disambiguation, stable across list sorting. */
    fun locationTitles(nodes: List<NoraNode>): Map<String, String> =
        locationsInOrder(nodes).groupBy { it.displayName.ifBlank { "سرور بدون نام" } }
            .flatMap { (label, matches) ->
                matches.sortedBy { it.guid }.mapIndexed { index, route ->
                    val suffix = (index + 1).toString().map { '۰' + (it - '0') }.joinToString("")
                    route.guid to if (matches.size == 1) label else "$label ($suffix)"
                }
            }.toMap()

    /** Migrate each old country bookmark to at most one exact, currently visible route. */
    fun legacyRouteIds(nodes: List<NoraNode>, countries: Iterable<String>): Map<String, String> =
        countries.mapNotNull { code ->
            nodes.firstOrNull { it.launchable && it.countryCode == code }?.let { code to it.guid }
        }.toMap()

    fun bestInOrder(nodes: List<NoraNode>, countryCode: String?): NoraNode? =
        nodes.firstOrNull { it.launchable && (countryCode == null || it.countryCode == countryCode) }

    fun forConnectionInOrder(
        nodes: List<NoraNode>,
        countryCode: String?,
        pinnedGuid: String?
    ): NoraNode? = if (pinnedGuid == null) bestInOrder(nodes, countryCode)
    else nodes.firstOrNull {
        it.launchable && it.guid == pinnedGuid && (countryCode == null || it.countryCode == countryCode)
    }

    fun locations(nodes: List<NoraNode>): List<NoraNode> =
        locationsInOrder(rank(nodes))
}
