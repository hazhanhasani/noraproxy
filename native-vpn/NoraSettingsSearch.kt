package com.v2ray.ang.ui.main

/** Match Persian/Arabic keyboard variants and mixed Persian + Latin terms locally. */
internal object NoraSettingsSearch {
    private val marks = Regex("[\\u064B-\\u065F\\u0670\\u0640]")
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    private fun normalize(text: String): String = text.lowercase()
        .replace('ي', 'ی').replace('ى', 'ی').replace('ك', 'ک')
        .replace('آ', 'ا').replace(marks, "").replace(separators, " ").trim()
        .let { value ->
            buildString(value.length) {
                for (c in value) append(when (c) {
                    in '۰'..'۹' -> '0' + (c - '۰')
                    in '٠'..'٩' -> '0' + (c - '٠')
                    else -> c
                })
            }
        }

    fun matches(query: String, vararg fields: String): Boolean {
        val words = normalize(query.take(80))
        if (words.isEmpty()) return true
        val searchable = normalize(fields.joinToString(" ")).replace(" ", "")
        return words.split(' ').all { it in searchable }
    }
}
