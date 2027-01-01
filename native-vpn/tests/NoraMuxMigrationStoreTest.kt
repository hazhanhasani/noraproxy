package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraMuxMigrationStoreTest {
    private class Memory : NoraMuxMigrationStore.Storage {
        var done = false
        var saved: NoraMuxMigrationStore.Snapshot.Existing? = null
        val rows = linkedMapOf("a" to """{"configType":"VLESS"}""", "b" to """{"configType":"VMESS"}""")
        var fail: String? = null
        var writes = 0
        override fun completed() = done
        override fun snapshot() = saved ?: NoraMuxMigrationStore.Snapshot.Missing
        override fun currentIds() = rows.keys.toList()
        override fun saveSnapshot(ids: List<String>, legacy: NoraMuxProfileMigration.Legacy): Boolean { saved = NoraMuxMigrationStore.Snapshot.Existing(ids, legacy); return true }
        override fun read(id: String) = rows[id]
        override fun write(id: String, raw: String): Boolean {
            if (id == fail) return false
            rows[id] = raw; writes++; return true
        }
        override fun complete(): Boolean { done = true; return true }
    }
    private val legacy = NoraMuxProfileMigration.Legacy(true, "8", "8", "reject")

    @Test fun interruptedMigrationDoesNotTouchNewProfileOrRewriteMigratedPayload() {
        val storage = Memory(); storage.fail = "b"
        assertFalse(NoraMuxMigrationStore.migrate(storage, legacy).completed)
        assertEquals(1, storage.writes)
        val already = storage.rows.getValue("a")
        storage.rows["new"] = """{"configType":"VLESS","remarks":"later import"}"""
        val later = storage.rows.getValue("new")
        storage.fail = null
        assertTrue(NoraMuxMigrationStore.migrate(storage, legacy).completed)
        assertEquals(2, storage.writes)
        assertEquals(already, storage.rows.getValue("a"))
        assertEquals(later, storage.rows.getValue("new"))
        assertTrue(NoraMuxMigrationStore.migrate(storage, legacy).completed)
        assertEquals(2, storage.writes)
    }

    @Test fun resumedMigrationUsesTheOriginalGlobalSettingsSnapshot() {
        val storage = Memory(); storage.fail = "b"
        assertFalse(NoraMuxMigrationStore.migrate(storage, legacy).completed)
        storage.fail = null
        assertTrue(NoraMuxMigrationStore.migrate(storage, legacy.copy(tcp = "256")).completed)
        val b = com.google.gson.JsonParser.parseString(storage.rows.getValue("b")).asJsonObject
        assertEquals(128, b.get("muxMaxInnerConns").asInt)
    }

    @Test fun invalidExistingDataIsPreservedAndNotHiddenByDestructiveFallback() {
        val storage = Memory(); storage.rows["broken"] = "{bad"
        val outcome = NoraMuxMigrationStore.migrate(storage, legacy)
        assertTrue(outcome.completed)
        assertEquals(1, outcome.invalid)
        assertEquals("{bad", storage.rows.getValue("broken"))
    }
}
