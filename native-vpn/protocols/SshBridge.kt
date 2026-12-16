package com.v2ray.ang.ui.main

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Private, per-session HEV endpoint. CONNECT is SSH direct-tcpip. HEV command 5
 * carries datagrams over the local TCP stream. Only DNS is translated to TCP.
 */
internal class SshBridge(private val ssh: SshSession, private val dns: String) : Closeable {
    private val listener = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    private val pool = ThreadPoolExecutor(0, 97, 30, TimeUnit.SECONDS, SynchronousQueue())
    private val deadlines = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    val port get() = listener.localPort
    val token = UUID.randomUUID().toString()
    val replies = AtomicLong()
    val alive get() = !listener.isClosed && ssh.alive && !pool.isShutdown

    fun start() {
        pool.execute {
            try {
                while (!listener.isClosed) {
                    val socket = listener.accept()
                    clients.add(socket)
                    try {
                        pool.execute {
                            try { socket.use { serve(it) } }
                            catch (_: Exception) { /* A rejected destination closes only this stream. */ }
                            finally { clients.remove(socket) }
                        }
                    } catch (_: java.util.concurrent.RejectedExecutionException) {
                        clients.remove(socket)
                        socket.close()
                    }
                }
            } catch (_: java.io.IOException) { listener.close() }
        }
    }

    private fun DataInputStream.bytes(length: Int) = ByteArray(length).also { readFully(it) }
    private fun serve(socket: Socket) {
        socket.soTimeout = 12_000
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        require(input.read() == 5 && 2.toByte() in input.bytes(input.readUnsignedByte()))
        output.writeShort(0x0502)
        require(input.read() == 1 && input.bytes(input.readUnsignedByte()).decodeToString() == "nora")
        require(MessageDigest.isEqual(input.bytes(input.readUnsignedByte()), token.encodeToByteArray()))
        output.writeShort(0x0100)
        require(input.read() == 5)
        val command = input.read()
        require(input.read() == 0)
        val host = when (input.read()) {
            1 -> InetAddress.getByAddress(input.bytes(4)).hostAddress
            4 -> InetAddress.getByAddress(input.bytes(16)).hostAddress
            3 -> input.bytes(input.readUnsignedByte()).decodeToString()
            else -> return
        } ?: return
        val port = input.readUnsignedShort()
        val success = byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0)
        if (command == 5) {
            output.write(success)
            socket.soTimeout = 60_000
            dnsFrames(input, output)
            return
        }
        require(command == 1 && port != 0 && validHost(host))
        val channel = ssh.channel(host, port)
        try {
            val upstream = channel.outputStream
            val downstream = channel.inputStream
            channel.connect(12_000)
            output.write(success)
            socket.soTimeout = 300_000
            pool.execute {
                try {
                    upstream.use {
                        val buffer = ByteArray(16384)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            it.write(buffer, 0, count)
                            it.flush()
                        }
                    }
                }
                catch (_: Exception) { channel.disconnect() }
            }
            downstream.copyTo(output)
        } finally { channel.disconnect() }
    }

    private fun dnsFrames(input: DataInputStream, output: DataOutputStream) {
        while (true) {
            val size = input.readUnsignedShort()
            val headerSize = input.readUnsignedByte()
            require(size in 12..4096 && headerSize in listOf(10, 22))
            val address = input.bytes(headerSize - 3)
            val packet = input.bytes(size)
            if (address[address.size - 2].toInt() != 0 || address.last().toInt() != 53) continue
            val channel = ssh.channel(dns, 53)
            val timeout = deadlines.schedule({ channel.disconnect() }, 10, TimeUnit.SECONDS)
            try {
                val query = DataOutputStream(channel.outputStream)
                val response = DataInputStream(channel.inputStream)
                channel.connect(8_000)
                query.writeShort(size)
                query.write(packet)
                query.flush()
                val count = response.readUnsignedShort()
                require(count in 12..8192)
                val answer = response.bytes(count)
                require(answer[0] == packet[0] && answer[1] == packet[1])
                output.writeShort(count)
                output.writeByte(headerSize)
                output.write(address)
                output.write(answer)
                replies.incrementAndGet()
            } finally {
                timeout.cancel(false)
                channel.disconnect()
            }
        }
    }

    override fun close() {
        try { listener.close() } catch (_: Exception) { }
        clients.forEach { try { it.close() } catch (_: Exception) { } }
        deadlines.shutdownNow()
        pool.shutdownNow()
    }
}
