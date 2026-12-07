package com.v2ray.ang.ui.main

/** User-facing automatic route objective, based only on measured Xray results. */
internal enum class NoraSelectionGoal(
    val title: String,
    val description: String
) {
    FASTEST("سریع‌ترین", "کمترین تأخیر اندازه‌گیری‌شده؛ مناسب استفاده روزمره"),
    MOST_STABLE("پایدارترین", "اولویت با قابلیت اطمینان، افت کمتر و کیفیت ثبت‌شده"),
    GAMING("بازی", "اولویت با جیتر کمتر و سپس پینگ پایین‌تر"),
    STREAMING("تماشای ویدئو", "اولویت با افت کمتر، جیتر پایین‌تر و اتصال پایدار"),
    FIRST_WORKING("اولین سرور سالم", "اولین سرور پاسخ‌گو در ترتیب اشتراک انتخاب می‌شود");

    companion object {
        fun fromStorage(value: String?): NoraSelectionGoal =
            entries.firstOrNull { it.name == value } ?: FASTEST
    }
}

/**
 * Hiddify-inspired selection goals implemented on Nora's existing Xray probes.
 * Missing jitter is never presented as a measured value; current latency is only
 * used as a deterministic fallback until enough real samples exist.
 */
internal object NoraSelectionGoalPolicy {
    fun rank(
        nodes: List<NoraNode>,
        qualityByGuid: Map<String, NoraRouteQuality> = emptyMap(),
        goal: NoraSelectionGoal = NoraSelectionGoal.FASTEST
    ): List<NoraNode> {
        if (nodes.size < 2) return nodes
        val originalOrder = nodes.withIndex().associate { it.value.guid to it.index }

        fun reachability(node: NoraNode): Int = when {
            node.latencyMs > 0L -> 0
            node.latencyMs == 0L -> 1
            else -> 2
        }

        fun latency(node: NoraNode): Long =
            qualityByGuid[node.guid]?.takeIf { it.isReliable }?.medianLatencyMs
                ?.takeIf { it > 0L }
                ?: node.latencyMs.takeIf { it > 0L }
                ?: Long.MAX_VALUE

        fun reliableQuality(node: NoraNode): NoraRouteQuality? =
            qualityByGuid[node.guid]?.takeIf { it.isReliable }

        fun stability(node: NoraNode): Int =
            reliableQuality(node)?.score ?: if (node.latencyMs > 0L) 50 else 0

        fun packetLoss(node: NoraNode): Int =
            reliableQuality(node)?.packetLossPercent
                ?: when {
                    node.latencyMs > 0L -> 0
                    node.latencyMs < 0L -> 100
                    else -> 50
                }

        fun jitter(node: NoraNode): Long =
            reliableQuality(node)?.jitterMs ?: latency(node)

        val comparator: Comparator<NoraNode> = when (goal) {
            NoraSelectionGoal.FASTEST ->
                compareBy<NoraNode> { reachability(it) }
                    .thenBy { latency(it) }
                    .thenBy { jitter(it) }
                    .thenBy { packetLoss(it) }

            NoraSelectionGoal.MOST_STABLE ->
                compareBy<NoraNode> { reachability(it) }
                    .thenByDescending { stability(it) }
                    .thenBy { packetLoss(it) }
                    .thenBy { jitter(it) }
                    .thenBy { latency(it) }

            NoraSelectionGoal.GAMING ->
                compareBy<NoraNode> { reachability(it) }
                    .thenBy { jitter(it) }
                    .thenBy { latency(it) }
                    .thenBy { packetLoss(it) }

            NoraSelectionGoal.STREAMING ->
                compareBy<NoraNode> { reachability(it) }
                    .thenBy { packetLoss(it) }
                    .thenBy { jitter(it) }
                    .thenBy { latency(it) }

            NoraSelectionGoal.FIRST_WORKING ->
                compareBy<NoraNode> { reachability(it) }
                    .thenBy { originalOrder[it.guid] ?: Int.MAX_VALUE }
        }

        return nodes.sortedWith(
            comparator
                .thenBy { originalOrder[it.guid] ?: Int.MAX_VALUE }
                .thenBy { it.guid }
        )
    }
}
