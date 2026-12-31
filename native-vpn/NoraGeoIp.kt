package com.v2ray.ang.ui.main

import java.io.File
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale

/**
 * Read the existing Xray GeoIPList, without another download or a second database.
 * The pinned database stores non-overlapping CIDRs in address order inside each
 * country. Index offsets only, keeping the actual address bytes file-backed.
 * Unrecognized sets (PRIVATE, CLOUDFLARE, etc.) cannot identify a country.
 */
internal class NoraGeoIp(private val data: ByteBuffer) {
    private val ranges = ArrayList<Block>()
    private class Block(val code: String, val size: Int, val offsets: IntArray, val count: Int)

    private class Reader(val data: ByteBuffer) {
        var index = 0
        fun byte() = data.get(index++).toInt() and 255
        fun number(): Int {
            var value = 0
            for (shift in 0..28 step 7) {
                val b = byte()
                require(shift < 28 || b < 8)
                value = value or ((b and 127) shl shift)
                if (b < 128) return value
            }
            error("Bad GeoIP varint")
        }
        fun end(limit: Int): Int {
            val length = number()
            require(length <= limit - index)
            return index + length
        }
    }

    init {
        require(data.limit() in 1..MAX_BYTES)
        val r = Reader(data)
        while (r.index < data.limit()) {
            require(r.byte() == 10)
            val end = r.end(data.limit())
            require(r.byte() == 10)
            val nameEnd = r.end(end)
            if (nameEnd - r.index != 2) {
                r.index = end
                continue
            }
            val code = iso("${r.byte().toChar()}${r.byte().toChar()}")
            if (code == null) {
                r.index = end
                continue
            }
            // One or two contiguous address families per country. Bound allocation even on invalid input.
            var families = 0
            var size = 0
            var offsets = IntArray(0)
            var count = 0
            while (r.index < end) {
                require(r.byte() == 18)
                val cidrEnd = r.end(end)
                require(r.byte() == 10)
                val length = r.byte()
                require(length == 4 || length == 16)
                val offset = r.index
                r.index += length
                require(r.byte() == 16 && r.number() in 1..length * 8 && r.index == cidrEnd)
                if (size != length) {
                    require(++families <= 2)
                    if (count > 0) ranges.add(Block(code, size, offsets.copyOf(count), count))
                    size = length
                    count = 0
                    offsets = IntArray(minOf(256, 1 + (end - offset) / (length + 6)))
                }
                if (count == offsets.size) offsets = offsets.copyOf(count * 2)
                offsets[count++] = offset
            }
            if (count > 0) ranges.add(Block(code, size, offsets.copyOf(count), count))
        }
    }

    private fun compare(address: ByteArray, offset: Int, prefix: Int): Int {
        var bits = prefix
        for (i in address.indices) {
            if (bits <= 0) break
            val mask = (255 shl (8 - minOf(bits, 8))) and 255
            val diff = (address[i].toInt() and mask) - (data.get(offset + i).toInt() and mask)
            if (diff != 0) return diff
            bits -= 8
        }
        return 0
    }

    fun country(address: InetAddress): String? {
        if (!isPublic(address)) return null
        val ip = address.address
        var match: String? = null
        for (block in ranges) {
            if (block.size != ip.size) continue
            var low = 0
            var high = block.count - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val offset = block.offsets[mid]
                // Protobuf varint 128 is 80 01, whose first unsigned byte already equals 128.
                val prefix = data.get(offset + ip.size + 1).toInt() and 255
                val order = compare(ip, offset, prefix)
                when {
                    order < 0 -> high = mid - 1
                    order > 0 -> low = mid + 1
                    else -> {
                        if (match != null && match != block.code) return null
                        match = block.code
                        break
                    }
                }
            }
        }
        return match
    }

    companion object {
        const val MAX_BYTES = 32 * 1024 * 1024
        private val codes = Locale.getISOCountries().toSet() + "XK"
        fun iso(raw: String?) = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it in codes }
        fun isPublic(ip: InetAddress): Boolean {
            if (ip.isLoopbackAddress || ip.isSiteLocalAddress || ip.isAnyLocalAddress ||
                ip.isLinkLocalAddress || ip.isMulticastAddress) return false
            val a = ip.address
            val first = a[0].toInt() and 255
            val second = a[1].toInt() and 255
            val third = a[2].toInt() and 255
            if (a.size == 16) return first in 32..63 &&
                !(first == 32 && second == 1 && third == 13 && a[3] == 0xb8.toByte())
            return first in 1..223 && !(first == 100 && second in 64..127) &&
                !(first == 198 && second in 18..19) &&
                !(first == 192 && second == 0 && third in setOf(0, 2)) &&
                !(first == 198 && second == 51 && third == 100) &&
                !(first == 203 && second == 0 && third == 113)
        }

        fun open(file: File): NoraGeoIp? = try {
            file.inputStream().channel.use { channel ->
                require(channel.size() in 1L..MAX_BYTES.toLong())
                NoraGeoIp(channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()))
            }
        } catch (_: Exception) { null }
    }
}
