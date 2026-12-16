package com.v2ray.ang.ui.main

/** Independent of Android so release selection and the upgrade boundary are testable. */
internal object NoraReleasePolicy {
    private val supported = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    private val versionPattern = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})(-dev)?$""")

    private fun order(version: String): Long? {
        val fields = versionPattern.matchEntire(version)?.groupValues ?: return null
        return (fields[1].toLong() * 1_000_000 + fields[2].toLong() * 1_000 +
            fields[3].toLong()) * 2 + if (fields[4].isEmpty()) 1L else 0L
    }

    fun shouldShow(previous: String?, current: String, firstInstall: Long, lastUpdate: Long): Boolean {
        val target = order(current) ?: return false
        // 0.2.43 and earlier have no marker. Distinguish an upgrade from a fresh install.
        val seen = previous?.let(::order) ?: return firstInstall > 0 && lastUpdate > firstInstall
        return target > seen
    }

    fun changes(versions: List<String>, previous: String?, current: String): List<String> {
        val target = current.removeSuffix("-dev")
        val end = order(target) ?: return emptyList()
        val seen = previous?.let(::order) ?: (end - 1)
        return versions.filter { version -> order(version)?.let { it > seen && it <= end } == true }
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
        return if (versionPattern.matches(target)) version == target else query in key
    }

    // Only the preferred ABI is safe to assume; don't cross over to a translated ABI.
    // Older Nora updaters take the first NoraProxy-*.apk, so reserve that name for universal.
    fun packageNames(version: String, abis: List<String>): List<String> = buildList {
        abis.firstOrNull()?.takeIf { it in supported }?.let { add("NoraLite-$version-$it.apk") }
        add("NoraProxy-$version.apk")
    }
}
