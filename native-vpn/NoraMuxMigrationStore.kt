package com.v2ray.ang.ui.main

/** A storage adapter calls this under its cross-process profile index lock. */
internal object NoraMuxMigrationStore {
    sealed interface Snapshot {
        data object Missing : Snapshot
        data object Corrupt : Snapshot
        data class Existing(val ids: List<String>, val legacy: NoraMuxProfileMigration.Legacy) : Snapshot
    }
    interface Storage {
        fun completed(): Boolean
        fun snapshot(): Snapshot
        fun currentIds(): List<String>
        fun saveSnapshot(ids: List<String>, legacy: NoraMuxProfileMigration.Legacy): Boolean
        fun read(id: String): String?
        fun write(id: String, raw: String): Boolean
        fun complete(): Boolean
    }
    data class Outcome(val completed: Boolean, val rewritten: Int = 0, val review: Int = 0, val invalid: Int = 0)
    fun migrate(storage: Storage, legacy: NoraMuxProfileMigration.Legacy): Outcome {
        if (storage.completed()) return Outcome(true)
        val snapshot = when (val previous = storage.snapshot()) {
            Snapshot.Corrupt -> return Outcome(false)
            is Snapshot.Existing -> previous
            Snapshot.Missing -> Snapshot.Existing(storage.currentIds().distinct(), legacy).also {
                if (!storage.saveSnapshot(it.ids, it.legacy)) return Outcome(false)
            }
        }
        var rewritten = 0
        var review = 0
        var invalid = 0
        for (id in snapshot.ids) {
            val raw = storage.read(id) ?: continue // deleted after an interrupted migration
            when (val result = NoraMuxProfileMigration.plan(raw, snapshot.legacy)) {
                NoraMuxProfileMigration.Result.Keep -> Unit
                NoraMuxProfileMigration.Result.Invalid -> invalid++
                is NoraMuxProfileMigration.Result.Rewrite -> {
                    if (!storage.write(id, result.json)) return Outcome(false, rewritten, review, invalid)
                    rewritten++
                    if (result.review != null) review++
                }
            }
        }
        return Outcome(storage.complete(), rewritten, review, invalid)
    }
}
