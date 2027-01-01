"""Install the private, durable Mux migration on the pinned upstream storage boundary."""
from pathlib import Path


def apply_mux_migration_overlay(app: Path, replace):
    base = app / "src/main/java/com/v2ray/ang"
    mmkv = base / "handler/MmkvManager.kt"
    replace(mmkv, "import com.v2ray.ang.ui.main.NoraMuxRefreshPolicy\n",
            """import com.v2ray.ang.ui.main.NoraMuxRefreshPolicy
import com.v2ray.ang.ui.main.NoraMuxMigrationStore
import com.v2ray.ang.ui.main.NoraMuxProfileMigration
import com.v2ray.ang.ui.main.NoraMuxSnapshotCodec
import java.io.File
""")
    replace(mmkv, '    private const val KEY_WEBDAV_CONFIG = "WEBDAV_CONFIG"\n',
            '''    private const val KEY_WEBDAV_CONFIG = "WEBDAV_CONFIG"
    private const val KEY_NORA_MUX_MIGRATION = "nora_legacy_mux_migration_v1"
    private const val NORA_MUX_MIGRATION_COMPLETE = "complete"
''')
    anchor = "    private fun removeProfilePayloads(guids: Collection<String>) {\n"
    replace(mmkv, anchor, '''    /** Both app and service processes use the existing MAIN index lock. */
    fun ensureNoraMuxMigration(): Boolean = withProfileIndexLock {
        ensureNoraMuxMigrationLocked()
    }

    private fun ensureNoraMuxMigrationLocked(): Boolean {
        return try {
            val state = settingsStorage.decodeString(KEY_NORA_MUX_MIGRATION)
            if (state == NORA_MUX_MIGRATION_COMPLETE) return true
            val snapshot = if (state == null && settingsStorage.containsKey(KEY_NORA_MUX_MIGRATION))
                NoraMuxMigrationStore.Snapshot.Corrupt else NoraMuxSnapshotCodec.decode(state)
            val legacy = when (snapshot) {
                NoraMuxMigrationStore.Snapshot.Corrupt -> return false
                is NoraMuxMigrationStore.Snapshot.Existing -> snapshot.legacy
                NoraMuxMigrationStore.Snapshot.Missing -> {
                    fun readLegacy(key: String): String? {
                        val value = settingsStorage.decodeString(key)
                        require(value != null || !settingsStorage.containsKey(key))
                        return value
                    }
                    NoraMuxProfileMigration.Legacy(
                        settingsStorage.decodeBool("pref_mux_enabled", false),
                        readLegacy("pref_mux_concurrency"), readLegacy("pref_mux_xudp_concurrency"),
                        readLegacy("pref_mux_xudp_quic"),
                    )
                }
            }
            val storage = object : NoraMuxMigrationStore.Storage {
                override fun completed() = false
                override fun snapshot() = snapshot
                override fun currentIds(): List<String> {
                    val keys = profileFullStorage.allKeys()
                    require(keys != null || profileFullStorage.count() == 0L)
                    return keys.orEmpty().toList()
                }
                override fun saveSnapshot(ids: List<String>, legacy: NoraMuxProfileMigration.Legacy): Boolean {
                    val encoded = NoraMuxSnapshotCodec.encode(
                        NoraMuxMigrationStore.Snapshot.Existing(ids, legacy)) ?: return false
                    if (!settingsStorage.encode(KEY_NORA_MUX_MIGRATION, encoded)) return false
                    settingsStorage.sync()
                    return true
                }
                override fun read(id: String): String? {
                    val raw = profileFullStorage.decodeString(id)
                    require(raw != null || !profileFullStorage.containsKey(id))
                    return raw
                }
                override fun write(id: String, raw: String) = profileFullStorage.encode(id, raw)
                override fun complete(): Boolean {
                    // The marker is durable only after every profile write is durable.
                    profileFullStorage.sync()
                    if (!settingsStorage.encode(KEY_NORA_MUX_MIGRATION, NORA_MUX_MIGRATION_COMPLETE)) return false
                    settingsStorage.sync()
                    return true
                }
            }
            NoraMuxMigrationStore.migrate(storage, legacy).completed
        } catch (_: Exception) {
            // Fixed diagnostic only; never log private profile IDs, payloads or old preferences.
            Log.e(TAG, "Nora legacy multiplex migration is pending")
            false
        }
    }

    /** Snapshot consistent profile data; restore must not race migration or an index replacement. */
    fun backupNoraToDirectory(path: String): Long = withProfileIndexLock {
        MMKV.backupAllToDirectory(path)
    }

    private fun pairedBackupFiles(folder: File): Int {
        val files = folder.walkTopDown().filter { it.isFile }.toList()
        val payloads = files.filterNot { it.name.endsWith(".crc") }
        require(payloads.all { File(it.parentFile, it.name + ".crc").isFile })
        require(files.size == payloads.size * 2)
        return payloads.size
    }

    /** Back up before touching the archive. A failed restore never starts the service. */
    fun restoreNoraBackup(path: String): Boolean = withProfileIndexLock {
        val source = File(path)
        // Do not mix restored legacy profiles with the completion marker from another backup.
        val mandatory = listOf(ID_MAIN, ID_PROFILE_FULL_CONFIG, ID_SETTING)
        if (!mandatory.all { File(source, it).isFile && File(source, "$it.crc").isFile })
            return@withProfileIndexLock false
        val expected = try { pairedBackupFiles(source) } catch (_: Exception) { return@withProfileIndexLock false }
        if (expected < mandatory.size) return@withProfileIndexLock false
        val parent = source.parentFile ?: return@withProfileIndexLock false
        val rollback = File(parent, "nora-before-restore-" + Utils.getUuid())
        if (!rollback.mkdir()) return@withProfileIndexLock false
        var retainRollback = false
        try {
            // Ensure the mandatory stores exist before capture, even on a fresh install.
            mainStorage.sync()
            profileFullStorage.sync()
            settingsStorage.sync()
            val captured = MMKV.backupAllToDirectory(rollback.absolutePath)
            val rollbackExpected = pairedBackupFiles(rollback)
            if (captured != rollbackExpected.toLong() || !mandatory.all {
                    File(rollback, it).isFile && File(rollback, "$it.crc").isFile
                }) return@withProfileIndexLock false
            val restored = try {
                MMKV.restoreAllFromDirectory(source.absolutePath) == expected.toLong() &&
                    ensureNoraMuxMigrationLocked()
            } catch (_: Exception) { false }
            if (restored) return@withProfileIndexLock true
            val rolledBack = try {
                MMKV.restoreAllFromDirectory(rollback.absolutePath) == rollbackExpected.toLong()
            } catch (_: Exception) { false }
            if (!rolledBack) {
                retainRollback = true
                // Refuse to generate core configs from a potentially mixed restored state.
                settingsStorage.encode(KEY_NORA_MUX_MIGRATION, "restore-failed")
                settingsStorage.sync()
                Log.e(TAG, "Nora backup rollback needs recovery")
            }
            false
        } catch (_: Exception) {
            false
        } finally {
            if (!retainRollback) rollback.deleteRecursively()
        }
    }

''' + anchor)
    # Mutation starts only after migration is durable, under the same FILE lock.
    replace(mmkv, '        withProfileIndexLock {\n            requireStorageWrite(\n                profileFullStorage.encode(key,',
            '''        withProfileIndexLock {
            requireStorageWrite(ensureNoraMuxMigrationLocked(), "Nora legacy Mux migration is pending")
            requireStorageWrite(
                profileFullStorage.encode(key,''')
    replace(mmkv, '        withProfileIndexLock {\n            val replacedServers = if (append) {',
            '''        withProfileIndexLock {
            requireStorageWrite(ensureNoraMuxMigrationLocked(), "Nora legacy Mux migration is pending")
            val replacedServers = if (append) {''')
    # Serialize deletion operations as well; no orphan can be resurrected during a retry.
    for name in ("removeServer", "removeServerViaSubid", "removeServers", "removeAllServer"):
        text = mmkv.read_text()
        start = text.index("    fun " + name + "(")
        body_start = text.index(" {\n", start)
        end = text.index("\n    }", body_start)
        declaration = text[start:body_start]
        body = text[body_start+3:end]
        body = body.replace("encodeServerList(serverList, subId)", "persistServerList(serverList, subId)")
        body = body.replace("encodeServerList(mutableListOf(), sub.guid)", "persistServerList(mutableListOf(), sub.guid)")
        body = body.replace("            return\n", "            return@withProfileIndexLock\n")
        body = body.replace("if (guids.isEmpty()) return", "if (guids.isEmpty()) return@withProfileIndexLock")
        body = body.replace("        return count", "        count")
        if name != "removeAllServer":
            declaration += ": Unit"
            body += "\n        Unit"
        updated = declaration + " = withProfileIndexLock {\n" + body + "\n    }"
        replace(mmkv, text[start:end+6], updated)
    app_file = base / "AngApplication.kt"
    replace(app_file, "        MmkvManager.initialize(this)\n",
            "        MmkvManager.initialize(this)\n        MmkvManager.ensureNoraMuxMigration()\n")
    core = base / "core/CoreConfigManager.kt"
    for name in ("getV2rayConfig", "getV2rayConfig4Speedtest"):
        anchor = f"    fun {name}(context: Context, guid: String): ConfigResult {{\n        try {{\n"
        replace(core, anchor, anchor + '''            if (!MmkvManager.ensureNoraMuxMigration()) return ConfigResult(
                status = false, guid = guid, errorMessage = "Nora legacy Mux migration is pending")
''')
    # The upstream JVM SubscriptionIndexTest uses in-memory MMKV mocks. Model
    # the newly required durable settings journal, rather than bypassing it or
    # relaxing any original import/replacement/selection assertions.
    index_test = app / "src/test/java/com/v2ray/ang/handler/SubscriptionIndexTest.kt"
    replace(index_test, "    private val profileValues = mutableMapOf<String, String>()\n",
            "    private val profileValues = mutableMapOf<String, String>()\n"
            "    private val settingsValues = mutableMapOf<String, String>()\n")
    replace(index_test, "listOf(main to mainValues, subs to subValues, profiles to profileValues)",
            "listOf(main to mainValues, subs to subValues, profiles to profileValues, settings to settingsValues)")
    replace(index_test, "            whenever(storage.allKeys()).thenAnswer { values.keys.toTypedArray() }\n",
            "            whenever(storage.allKeys()).thenAnswer { values.keys.toTypedArray() }\n"
            "            whenever(storage.containsKey(any())).thenAnswer { values.containsKey(it.getArgument<String>(0)) }\n")
    replace(index_test, "        private val settings: MMKV = mock()",
            "        private val settings: MMKV = nativeSafeMock()")
    replace(index_test, '        assertEquals(1 to 0, importLink(""))\n',
            '        assertEquals(1 to 0, importLink(""))\n'
            '        assertEquals("complete", settingsValues["nora_legacy_mux_migration_v1"])\n')
    replace(index_test, '        assertEquals(1 to 0, importLink("a"))\n',
            '        assertEquals(1 to 0, importLink("a"))\n'
            '        assertEquals("complete", settingsValues["nora_legacy_mux_migration_v1"])\n')
    backup = base / "vm/BackupViewModel.kt"
    replace(backup, "MMKV.backupAllToDirectory(snapshot.absolutePath)", "MmkvManager.backupNoraToDirectory(snapshot.absolutePath)")
    replace(backup, "MMKV.restoreAllFromDirectory(backupDir.absolutePath) <= 0", "!MmkvManager.restoreNoraBackup(backupDir.absolutePath)")
    replace(backup, "import com.tencent.mmkv.MMKV\n", "")
