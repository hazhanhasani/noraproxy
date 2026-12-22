package com.v2ray.ang.ui.main

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraThemeManifestAcceptanceTest {
    private val key: KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val validator = NoraThemeManifestValidator(mapOf("fixture-v1" to key.public as ECPublicKey))
    private val now = Instant.parse("2026-12-21T12:00:00Z").toEpochMilli()
    private val expiry = Instant.parse("2027-01-20T00:00:00Z").toEpochMilli()
    private val rule = """{"id":"winter-rain","sceneId":"rasht","priority":25,"startsAt":"2026-12-20T00:00:00Z","endsAt":"2026-12-22T00:00:00.000Z","country":"IR","region":"gilan","city":"rasht"}"""

    private fun payload(revision: Long = 7, rules: String = "[$rule]") =
        """{"schemaVersion":1,"revision":$revision,"issuedAt":"2026-12-21T00:00:00.000Z","expiresAt":"2027-01-20T00:00:00Z","rules":$rules}"""

    private fun envelope(payload: String, keyId: String = "fixture-v1", alter: ((ByteArray) -> ByteArray)? = null): ByteArray {
        fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val bytes = payload.toByteArray()
        // JVM-only test emits the Worker Web Crypto fixed-width r||s format.
        val signature = Signature.getInstance("SHA256withECDSAinP1363Format").apply {
            initSign(key.private)
            update(bytes)
        }.sign()
        return """{"schemaVersion":1,"keyId":"$keyId","payload":"${encode(alter?.invoke(bytes) ?: bytes)}","signature":"${encode(signature)}"}""".toByteArray()
    }

    @Test fun acceptsExactBytesAndMatchesOnlyScopedActiveRules() {
        val manifest = validator.verify(envelope(payload()), now)!!
        assertEquals(7L, manifest.revision)
        assertNull(manifest.sceneAt(now))
        assertNull(manifest.sceneAt(now, NoraThemeRegion("IR", "gilan", "tabriz")))
        assertEquals("rasht", manifest.sceneAt(now, NoraThemeRegion("IR", "gilan", "rasht")))
        assertNull(manifest.sceneAt(Instant.parse("2026-12-22T00:00:00Z").toEpochMilli(), NoraThemeRegion("IR", "gilan", "rasht")))
    }

    @Test fun rejectsWrongKeyAlteredPayloadAndEnvelopeExtensions() {
        val plain = payload()
        assertNull(validator.verify(envelope(plain, "other"), now))
        assertNull(validator.verify(envelope(plain, alter = { it.decodeToString().replace("rasht","tehran").encodeToByteArray() }), now))
        val ok = envelope(plain).decodeToString()
        assertNull(validator.verify(ok.replace(""""schemaVersion":1""", """"schemaVersion":1,"schemaVersion":1""").encodeToByteArray(), now))
        assertNull(validator.verify(ok.replace(""""schemaVersion":1""", """"schemaVersion":1,"transport":"ignored"""").encodeToByteArray(), now))
        assertNull(validator.verify(ByteArray(67_585) { 1 }, now))
    }

    @Test fun rejectsBadSignedDataEvenWithTrustedKey() {
        val plain = payload()
        val bad = listOf(
            plain.replace("rasht","script:alert"),
            plain.replace("2026-12-20T00:00:00Z","2026-02-30T00:00:00Z"),
            plain.replace(""""priority":25""", """"priority":101"""),
            plain.replace(""""priority":25""", """"priority":25,"priority":20"""),
            plain.replace(""""priority":25""", """"priority":"25""""),
            plain.replace(""""country":"IR","region":""", """"region":"""),
            plain.replace(""""revision":7""", """"revision":9007199254740992"""),
            plain.replace(""""schemaVersion":1""", """"schemaVersion":2"""),
            plain.replace("2027-01-20T00:00:00Z","2027-01-21T00:00:00Z"),
            payload(rules = "[$rule,$rule]"),
            payload(rules = "[" + List(65) { rule.replace("winter-rain", "scene-$it") }.joinToString(",") + "]")
        )
        bad.forEach { assertNull(validator.verify(envelope(it), now), it.take(90)) }
        assertNull(validator.verify(envelope(plain), expiry))
    }

    @Test fun highestPriorityThenLexicalIdIsStableAcrossWorkerOrdering() {
        val a = rule.replace("winter-rain","a").replace("rasht","tehran").substringBefore(""","country"""") + "}"
        val b = rule.replace("winter-rain","b").substringBefore(""","country"""") + "}"
        for (rules in listOf("[$b,$a]","[$a,$b]")) {
            assertEquals("tehran", validator.verify(envelope(payload(rules = rules)), now)?.sceneAt(now))
        }
        val higher = b.replace(""""priority":25""",""""priority":26""")
        assertEquals("rasht", validator.verify(envelope(payload(rules = "[$a,$higher]")),now)?.sceneAt(now))
    }

    @Test fun invalidCandidateDoesNotReplaceGoodStateAndRestartRetainsWatermark() {
        val journal = FakeJournal()
        assertTrue(NoraThemeManifestRepository(validator, journal).accept(envelope(payload()), now))
        val restart = NoraThemeManifestRepository(validator, journal)
        assertEquals(7L, restart.current(now)?.revision)
        assertFalse(restart.accept(envelope(payload(6)), now))
        assertFalse(restart.accept(envelope(payload(7)), now))
        assertFalse(restart.accept("partial".encodeToByteArray(), now))
        assertEquals(7L, restart.current(now)?.revision)
        assertNull(restart.current(expiry))
        val newerIssued = "2027-01-20T00:00:00Z"
        val newer = payload(6).replace("2026-12-21T00:00:00.000Z",newerIssued)
            .replace(""""expiresAt":"2027-01-20T00:00:00Z"""",""""expiresAt":"2027-02-19T00:00:00Z"""")
        assertEquals(6L, validator.verify(envelope(newer), expiry)?.revision)
        assertFalse(restart.accept(envelope(newer),expiry))
        assertEquals(7L, (journal.read() as NoraManifestJournalState.Record).revision)
        val successor = newer.replace(""""revision":6""", """"revision":8""")
        assertTrue(restart.accept(envelope(successor), expiry))
        assertEquals(8L, restart.current(expiry)?.revision)
        journal.state = NoraManifestJournalState.Corrupt
        assertNull(restart.current(now))
        assertFalse(restart.accept(envelope(payload(8)),now))
    }

    @Test fun journalCodecBoundsPersistedBytesAndRevision() {
        val signed = envelope(payload())
        val stored = ByteArrayOutputStream()
        NoraManifestJournalCodec.write(DataOutputStream(stored), NoraManifestJournalState.Record(7, signed))
        val encoded = stored.toByteArray()
        fun read(bytes: ByteArray) = NoraManifestJournalCodec.read(DataInputStream(ByteArrayInputStream(bytes)))
        val loaded = read(encoded) as NoraManifestJournalState.Record
        assertEquals(7L, loaded.revision)
        assertArrayEquals(signed, loaded.envelope)
        assertEquals(NoraManifestJournalState.Corrupt, read(encoded + 1.toByte()))
        assertEquals(NoraManifestJournalState.Corrupt, read(encoded.copyOf().apply { this[12] = 1 }))
    }

    private class FakeJournal : NoraManifestJournal {
        var state: NoraManifestJournalState = NoraManifestJournalState.Empty
        override fun read() = state
        override fun write(record: NoraManifestJournalState.Record): Boolean {
            state = record
            return true
        }
    }
}
