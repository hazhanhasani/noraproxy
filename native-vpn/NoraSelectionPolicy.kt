package com.v2ray.ang.ui.main

import android.content.SharedPreferences

/** Pure route-selection safety contract for the pinned MainActivity integration. */
internal object NoraSelectionPolicy {
    fun shouldChange(currentGuid: String?, nextGuid: String): Boolean =
        nextGuid.isNotBlank() && currentGuid != nextGuid

    /** MainActivity.SelectServer restarts Xray; only use while already connected. */
    fun mustRestart(isRunning: Boolean): Boolean = isRunning

    /** The aggregate tab has no subscription of its own. Never cross two concrete groups. */
    fun replacement(changes: Map<String, Map<String, String>>, group: String, guid: String): String? =
        if (group.isEmpty()) changes.values.mapNotNull { it[guid] }.singleOrNull()
        else changes[group]?.get(guid)

    fun rekeyCountry(country: String?, old: String, replacement: String): String? =
        if (country == "UNKNOWN:$old") "UNKNOWN:$replacement" else country

    /** Use only exact refresh replacements. Never transfer a bookmark by country or label. */
    fun rekeyRouteIds(ids: Iterable<String>, changes: Map<String, String>): List<String> =
        ids.map { changes[it] ?: it }.filter { it.isNotBlank() }.distinct()
}

/** Store only local IDs. An explicit selection must survive process death and group changes. */
internal object NoraRoutePreferences {
    const val FILE = "nora_route"
    private const val FAVORITES = "favorite_guids"

    fun favorites(prefs: SharedPreferences): Set<String> =
        prefs.getStringSet(FAVORITES, emptySet())?.toSet().orEmpty()

    fun saveFavorites(prefs: SharedPreferences, ids: Set<String>) =
        prefs.edit().putStringSet(FAVORITES, ids.toSet()).apply()

    fun recent(prefs: SharedPreferences, group: String): List<String> =
        prefs.getString("recent_guids:$group", "").orEmpty().split(",")
            .filter { it.isNotBlank() }.distinct().take(12)

    fun saveRecent(prefs: SharedPreferences, group: String, ids: List<String>) =
        prefs.edit().putString("recent_guids:$group", ids.distinct().take(12).joinToString(",")).apply()

    fun pin(prefs: SharedPreferences, group: String): String? =
        prefs.getString("manual_guid:$group", null)?.takeIf { it.isNotBlank() }

    fun save(prefs: SharedPreferences, group: String, country: String?, manualGuid: String?) {
        prefs.edit().putString("preferred_country:$group", country)
            .putString("manual_guid:$group", manualGuid).apply()
    }

    fun rekey(prefs: SharedPreferences, group: String, changes: Map<String, String>) {
        if (changes.isEmpty()) return
        val favorites = favorites(prefs)
        val updatedFavorites = NoraSelectionPolicy.rekeyRouteIds(favorites, changes).toSet()
        if (updatedFavorites != favorites) saveFavorites(prefs, updatedFavorites)
        for (view in listOf(group, "").distinct()) {
            val recent = recent(prefs, view)
            val updatedRecent = NoraSelectionPolicy.rekeyRouteIds(recent, changes)
            if (updatedRecent != recent) saveRecent(prefs, view, updatedRecent)
            val country = prefs.getString("preferred_country:$view", null)
            val manual = pin(prefs, view)
            val old = manual ?: country?.takeIf { it.startsWith("UNKNOWN:") }?.substringAfter(':') ?: continue
            val next = changes[old] ?: continue
            save(prefs, view, NoraSelectionPolicy.rekeyCountry(country, old, next), next.takeIf { manual != null })
        }
    }
}
