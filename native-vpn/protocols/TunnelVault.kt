package com.v2ray.ang.ui.main

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.wireguard.config.Config
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** All callers run on IO. Only the main application process opens this vault. */
internal object TunnelVault {
    private const val ALIAS = "nora.tunnels.v1"
    private val index = MutableStateFlow<List<TunnelRow>>(emptyList())
    val rows = index.asStateFlow()
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "nora-tunnels.v1"))

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    private fun read(context: Context): List<SavedTunnel> {
        val source = file(context)
        val encrypted = try { source.readFully() } catch (e: java.io.FileNotFoundException) {
            if (source.baseFile.exists()) throw e
            return emptyList()
        }
        val bytes = ProfileCipher.open(key(false), encrypted)
        try {
            val data = JSONArray(bytes.decodeToString(throwOnInvalidSequence = true))
            return List(data.length()) { i ->
                val obj = data.getJSONObject(i)
                SavedTunnel(TunnelRow(obj.getString("id"), obj.getString("name"),
                    TunnelKind.valueOf(obj.getString("kind"))), obj.getString("body"), obj.getString("identity"))
            }
        } finally { bytes.fill(0) }
    }

    private fun commit(context: Context, data: List<SavedTunnel>) {
        val bytes = JSONArray().apply {
            data.forEach { p -> put(JSONObject().put("id", p.row.id).put("name", p.row.name)
                .put("kind", p.row.kind.name).put("body", p.body).put("identity", p.identity)) }
        }.toString().encodeToByteArray()
        val encrypted = try { ProfileCipher.seal(key(true), bytes) } finally { bytes.fill(0) }
        val target = file(context)
        val out = target.startWrite()
        try {
            out.write(encrypted)
            out.fd.sync()
            target.finishWrite(out)
        } catch (e: Exception) {
            target.failWrite(out)
            throw e
        }
        check(target.readFully().contentEquals(encrypted))
        index.value = data.map { it.row }.filter { it.kind.available }
    }

    @Synchronized fun refresh(context: Context) {
        index.value = read(context).map { it.row }.filter { it.kind.available }
    }

    @Synchronized fun get(context: Context, id: String) = read(context).single { it.row.id == id }

    private fun validateWire(spec: WireSpec) {
        if (spec.kind == TunnelKind.AMNEZIA) org.amnezia.awg.config.Config.parse(spec.text.byteInputStream())
        else Config.parse(spec.text.byteInputStream())
    }

    @Synchronized fun save(context: Context, text: String, id: String? = null, name: String? = null): TunnelRow {
        checkProfile(TunnelProfiles.detect(text)?.available != false, NATIVE_PROFILE_UNAVAILABLE)
        val spec = TunnelProfiles.parse(text)
        if (spec is WireSpec) {
            try { validateWire(spec) }
            catch (_: Exception) { throw ProfileError("موتور WireGuard این کانفیگ را نمی‌پذیرد") }
        }
        if (spec is SshSpec) {
            try { if (spec.key != null) SshSession.checkKey(spec) }
            finally {
                spec.key?.fill(0)
                spec.pin.fill(0)
            }
        }
        val data = read(context)
        if (id != null) {
            checkProfile(NativeSession.state.value.let { !it.active || it.id != id } && data.any { it.row.id == id && it.row.kind.available }, "ابتدا اتصال را قطع کنید")
        }
        val uid = id ?: UUID.randomUUID().toString()
        val title = name?.trim() ?: (spec.kind.label + " · " + uid.take(6))
        checkProfile(title.length in 1..60 && title.none { it.isISOControl() || it.category == CharCategory.FORMAT },
            "نام پروفایل معتبر نیست")
        val item = SavedTunnel(TunnelRow(uid, title, spec.kind), spec.text, spec.identity)
        commit(context, revisedProfiles(data, item))
        return item.row
    }

    // Import a snapshot without recording the panel token or overwriting local edits.
    @Synchronized fun addPanel(context: Context, profiles: List<Pair<String, String?>>): Int {
        val original = read(context)
        var next = original
        for ((body, title) in profiles) {
            if (next.size >= 100) break
            if (TunnelProfiles.detect(body) !in setOf(TunnelKind.WIREGUARD, TunnelKind.AMNEZIA)) continue
            val spec = try {
                (TunnelProfiles.parse(body) as WireSpec).also(::validateWire)
            } catch (_: Exception) { continue }
            if (next.any { it.row.kind == spec.kind && it.identity == spec.identity }) continue
            val id = UUID.randomUUID().toString()
            val row = TunnelRow(id, title ?: spec.kind.label + " · " + id.take(6), spec.kind)
            next = revisedProfiles(next, SavedTunnel(row, spec.text, spec.identity))
        }
        if (next.size > original.size) commit(context, next)
        return next.size - original.size
    }

    @Synchronized fun delete(context: Context, id: String) {
        checkProfile(NativeSession.state.value.let { !it.active || it.id != id }, "ابتدا اتصال را قطع کنید")
        val data = read(context)
        checkProfile(data.any { it.row.id == id && it.row.kind.available }, NATIVE_PROFILE_UNAVAILABLE)
        commit(context, data.filterNot { it.row.id == id })
    }
}
