package com.v2ray.ang.ui.main

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keep key generation in AndroidKeyStore. Test the envelope independently of the provider. */
internal object ProfileCipher {
    private val aad = "app.noraproxy/tunnels/v1".encodeToByteArray()

    fun seal(key: SecretKey, clear: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        cipher.updateAAD(aad)
        return cipher.iv + cipher.doFinal(clear)
    }

    fun open(key: SecretKey, data: ByteArray): ByteArray {
        require(data.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(aad)
        return cipher.doFinal(data, 12, data.size - 12)
    }
}

internal data class TunnelRow(val id: String, val name: String, val kind: TunnelKind)
internal class SavedTunnel(val row: TunnelRow, val body: String, val identity: String) {
    override fun toString() = row.kind.label
}

internal fun revisedProfiles(current: List<SavedTunnel>, updated: SavedTunnel): List<SavedTunnel> {
    checkProfile(current.none { it.row.id != updated.row.id && it.row.kind == updated.row.kind &&
        it.identity == updated.identity }, "پروفایل تکراری است")
    val result = current.filterNot { it.row.id == updated.row.id } + updated
    checkProfile(result.size <= 100, "حداکثر ۱۰۰ پروفایل محلی مجاز است")
    return result
}
