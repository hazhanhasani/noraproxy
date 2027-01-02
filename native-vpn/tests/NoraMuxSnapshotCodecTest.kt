package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraMuxSnapshotCodecTest {
    private val legacy = NoraMuxProfileMigration.Legacy(true, "0", "-1", "reject")
    private val snapshot = NoraMuxMigrationStore.Snapshot.Existing(listOf("alpha-1", "beta_2"), legacy)

    @Test fun exactSnapshotRoundTripPreservesNullAndLegacyValues() {
        for (original in listOf(snapshot, snapshot.copy(ids = emptyList(),
                legacy = legacy.copy(enabled = false, tcp = null, udp = null, udp443 = null)))) {
            val text = requireNotNull(NoraMuxSnapshotCodec.encode(original))
            assertEquals(original, NoraMuxSnapshotCodec.decode(text))
        }
        assertEquals(NoraMuxMigrationStore.Snapshot.Missing, NoraMuxSnapshotCodec.decode(null))
    }

    @Test fun corruptUnknownAndDuplicateDataNeverBecomeMissingOrValid() {
        val valid = requireNotNull(NoraMuxSnapshotCodec.encode(snapshot))
        val corrupt = listOf("", "null", "{}", valid + "{}", valid.dropLast(1),
            valid.replace("\"version\":1", "\"version\":2"),
            valid.replace("\"version\":1", "\"version\":1,\"version\":1"),
            valid.replace("\"enabled\":true", "\"enabled\":\"true\""),
            valid.replace("\"enabled\":true", "\"enabled\":true,\"enabled\":false"),
            valid.replace("\"beta_2\"", "\"alpha-1\""),
            valid.replace("\"beta_2\"", "null"),
            valid.replace("\"beta_2\"", "\"bad/id\""),
            valid.replace("\"beta_2\"", "\"xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx\""),
            valid.replace("\"reject\"", "\"xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx\""))
        for (raw in corrupt) assertEquals(NoraMuxMigrationStore.Snapshot.Corrupt, NoraMuxSnapshotCodec.decode(raw))
    }

    @Test fun encodeRejectsAmbiguousOrExcessiveSnapshots() {
        assertNull(NoraMuxSnapshotCodec.encode(snapshot.copy(ids = listOf("alpha-1", "alpha-1"))))
        assertNull(NoraMuxSnapshotCodec.encode(snapshot.copy(ids = listOf(""))))
        assertNull(NoraMuxSnapshotCodec.encode(snapshot.copy(ids = listOf("path/to/id"))))
        assertNull(NoraMuxSnapshotCodec.encode(snapshot.copy(ids = (0..20_000).map(Int::toString))))
        assertNull(NoraMuxSnapshotCodec.encode(snapshot.copy(legacy = legacy.copy(tcp = "1".repeat(129)))))
        assertEquals(NoraMuxMigrationStore.Snapshot.Corrupt,
            NoraMuxSnapshotCodec.decode(" ".repeat(4 * 1024 * 1024 + 1)))
    }
}
