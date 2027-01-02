package app.noraproxy.hiddifyqa

import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hiddify.core.SetupOptions
import com.hiddify.core.addGrpcClientPublicKey
import com.hiddify.core.close as closeCore
import com.hiddify.core.formatBytes
import com.hiddify.core.getServerPublicKey
import com.hiddify.core.setup as setupCore
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.ConnectException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Dedicated disposable QA package. No VPN service, TUN, production account, or user files. */
@RunWith(AndroidJUnit4::class)
class NativeBridgeTest {
    @Test fun exactAarLoadsAndRequiresLocalClientCertificate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        assertEquals("app.noraproxy.hiddifyqa", target.packageName)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertTrue(formatBytes(1024).isNotBlank()) // real JNI call
        val localhost = InetAddress.getByName("127.0.0.1")
        val port = ServerSocket(0, 1, localhost).use { it.localPort }
        val dir = target.filesDir.resolve("bridge-proof").apply { mkdirs() }
        val mode = 1 // GRPC_NORMAL, mTLS (not either insecure mode)
        try {
            setupCore(SetupOptions(basePath = dir.absolutePath, workingDir = dir.absolutePath,
                tempDir = dir.absolutePath, listen = "127.0.0.1:$port",
                secret = java.util.UUID.randomUUID().toString(), debug = false, mode = mode,
                fixAndroidStack = false, memoryLimit = 0, lowMemory = false,
                appVersion = "1", appMarketingVersion = "1.0"))
            val serverCert = CertificateFactory.getInstance("X.509").generateCertificate(
                ByteArrayInputStream(getServerPublicKey())) as X509Certificate
            val fixtures = instrumentation.context.assets
            val password = "local-test".toCharArray()
            val identity = KeyStore.getInstance("PKCS12").apply {
                fixtures.open("client.p12").use { load(it, password) }
            }
            val clientPem = fixtures.open("client.pem").use { it.readBytes() }
            addGrpcClientPublicKey(clientPem)
            val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(identity, password)
            }
            password.fill('\u0000')
            val trusted = trust(serverCert, manager.keyManagers)
            socket(trusted, localhost, port).use {
                it.startHandshake()
                assertTrue(it.session.isValid)
                assertArrayEquals(serverCert.encoded, it.session.peerCertificates.first().encoded)
            }
            val unregistered = trust(serverCert, emptyArray())
            try {
                socket(unregistered, localhost, port).use { it.startHandshake() }
                fail("mTLS accepted a connection with no client certificate")
            } catch (_: SSLException) {
                // Refused at the actual TLS handshake while the real listener is up.
            }
            socket(trusted, localhost, port).use { it.startHandshake() }
            println("Hiddify JNI and authenticated local TLS passed; unauthenticated TLS rejected.")
        } finally {
            closeCore(mode)
        }
        val deadline = SystemClock.elapsedRealtime() + 5_000
        var closed = false
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                Socket().use { it.connect(InetSocketAddress(localhost, port), 300) }
                SystemClock.sleep(100)
            } catch (_: ConnectException) {
                closed = true
                break
            }
        }
        assertTrue("core listener survived close", closed)
    }

    private fun trust(cert: X509Certificate, keys: Array<KeyManager>): SSLContext {
        val trusted = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("only-this-ephemeral-core", cert)
        }
        val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }
        return SSLContext.getInstance("TLS").apply { init(keys, tm.trustManagers, SecureRandom()) }
    }

    private fun socket(context: SSLContext, address: InetAddress, port: Int): SSLSocket =
        (context.socketFactory.createSocket() as SSLSocket).apply {
            // TLS 1.2 requires the server's client-certificate decision during handshake.
            enabledProtocols = arrayOf("TLSv1.2")
            soTimeout = 5_000
            connect(InetSocketAddress(address, port), 5_000)
        }
}
