package com.v2ray.ang.ui.main

/** Independent of Android so release selection and the upgrade boundary are testable. */
internal object NoraReleasePolicy {
    private val supported = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    data class ReleaseTag(val tag: String, val prerelease: Boolean, val draft: Boolean = false)

    private val updatePattern = Regex(
        """^(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})(?:(-dev)|-beta\.([1-9][0-9]{0,8}))?$"""
    )
    private data class UpdateVersion(val core: Int, val precedence: Int) : Comparable<UpdateVersion> {
        val beta get() = precedence in 1 until Int.MAX_VALUE
        override fun compareTo(other: UpdateVersion): Int =
            compareValuesBy(this, other, { it.core }, { it.precedence })
    }

    private fun updateVersion(version: String): UpdateVersion? {
        val parts = updatePattern.matchEntire(version)?.groupValues ?: return null
        return UpdateVersion(
            parts[1].toInt() * 1_000_000 + parts[2].toInt() * 1_000 + parts[3].toInt(),
            parts[5].toIntOrNull() ?: if (parts[4].isEmpty()) Int.MAX_VALUE else 0
        )
    }

    fun updateTags(releases: List<ReleaseTag>, installed: String, betaEnabled: Boolean): List<ReleaseTag> {
        val current = updateVersion(installed) ?: return emptyList()
        return releases.mapNotNull { item ->
            if (item.draft || (!betaEnabled && item.prerelease) || !item.tag.startsWith("v")) return@mapNotNull null
            val version = updateVersion(item.tag.removePrefix("v")) ?: return@mapNotNull null
            if (version.precedence == 0 || version.beta != item.prerelease || version <= current) return@mapNotNull null
            item to version
        }.sortedByDescending { it.second }.map { it.first }
    }

    // The same SemVer ordering drives release history and candidate selection.
    // A beta debug build retains the beta version for its notes, not stable eligibility.
    private fun order(version: String): UpdateVersion? =
        updateVersion(version) ?: updateVersion(version.removeSuffix("-dev"))?.takeIf { it.beta }

    fun shouldShow(previous: String?, current: String, firstInstall: Long, lastUpdate: Long): Boolean {
        val target = order(current) ?: return false
        // 0.2.43 and earlier have no marker. Distinguish an upgrade from a fresh install.
        val seen = previous?.let(::order) ?: return firstInstall > 0 && lastUpdate > firstInstall
        return target > seen
    }

    /** The automatic post-update notice is scoped to the installed release only. */
    fun changes(versions: List<String>, previous: String?, current: String): List<String> {
        val target = current.removeSuffix("-dev")
        val end = order(current) ?: return emptyList()
        val seen = previous?.let(::order)
        if (seen != null && seen >= end) return emptyList()
        return if (target in versions) listOf(target) else emptyList()
    }

    /** Historical releases are reachable only through the explicit settings action. */
    fun history(versions: List<String>, current: String): List<String> {
        val end = order(current.removeSuffix("-dev")) ?: return emptyList()
        return versions.distinct().filter { version -> order(version)?.let { it <= end } == true }
            .sortedByDescending { order(it) }
    }

    fun searchKey(text: String): String = buildString {
        for (c in text.lowercase()) when (c) {
            in '۰'..'۹' -> append('0' + (c - '۰'))
            in '٠'..'٩' -> append('0' + (c - '٠'))
            '٫' -> append('.')
            'ي', 'ى' -> append('ی')
            'ك' -> append('ک')
            'آ' -> append('ا')
            in '\u064b'..'\u065f', '\u200c', 'ـ' -> Unit
            else -> if (!c.isWhitespace()) append(c)
        }
    }

    fun matches(version: String, key: String, query: String): Boolean {
        val target = query.removePrefix("v")
        return if (order(target) != null) version == target else query in key
    }

    // These are the only native layouts the release packager produces. Never silently
    // change the installed variant, even if a different device ABI is preferred.
    fun updatePackageName(version: String, installedAbis: Set<String>): String? = when {
        installedAbis == supported -> "NoraProxy-$version.apk"
        installedAbis.size == 1 && installedAbis.single() in supported ->
            "NoraLite-$version-${installedAbis.single()}.apk"
        else -> null
    }

    // Only the preferred ABI is safe to assume; don't cross over to a translated ABI.
    // Older Nora updaters take the first NoraProxy-*.apk, so reserve that name for universal.
    fun packageNames(version: String, abis: List<String>): List<String> = buildList {
        abis.firstOrNull()?.takeIf { it in supported }?.let { add("NoraLite-$version-$it.apk") }
        add("NoraProxy-$version.apk")
    }
}
