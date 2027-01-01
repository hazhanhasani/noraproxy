package app.noraproxy.xrayexitqa;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import go.Seq;
import libv2ray.CoreController;
import libv2ray.Libv2ray;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class NativeExitTest {
    private static final String HOST = "raw.githubusercontent.com";
    private static final String EXPECTED = "{\"ip\":\"8.8.8.8\",\"country_code\":\"DE\"}";

    /** Test-only peer: accept SOCKS5 traffic exclusively for the immutable public
     * synthetic fixture host. The request itself retains normal native TLS. */
    private static class FixtureProxy implements AutoCloseable {
        private final ServerSocket listener;
        private final ExecutorService exec = Executors.newCachedThreadPool();
        final AtomicInteger connects = new AtomicInteger();
        FixtureProxy() throws IOException {
            listener = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            exec.submit(() -> {
                try {
                    while (!listener.isClosed()) { Socket client = listener.accept(); exec.submit(() -> handle(client)); }
                } catch (IOException stopped) { if (!listener.isClosed()) throw new IllegalStateException(stopped); }
            });
        }
        int port() { return listener.getLocalPort(); }
        private void handle(Socket client) {
            try (Socket local = client; Socket remote = new Socket()) {
                local.setSoTimeout(12000);
                DataInputStream input = new DataInputStream(local.getInputStream());
                OutputStream output = local.getOutputStream();
                if (input.readUnsignedByte() != 5) return;
                int n = input.readUnsignedByte(); byte[] modes = new byte[n]; input.readFully(modes);
                output.write(new byte[]{5,0}); output.flush();
                if (input.readUnsignedByte()!=5 || input.readUnsignedByte()!=1 || input.readUnsignedByte()!=0 || input.readUnsignedByte()!=3) return;
                byte[] host = new byte[input.readUnsignedByte()]; input.readFully(host);
                if (!HOST.equals(new String(host,StandardCharsets.US_ASCII)) || input.readUnsignedShort()!=443) return;
                connects.incrementAndGet();
                remote.connect(new InetSocketAddress(HOST,443),5000); remote.setSoTimeout(12000);
                output.write(new byte[]{5,0,0,1,127,0,0,1,0,0}); output.flush();
                exec.submit(() -> { try { pipe(input,remote.getOutputStream()); } catch(IOException ignored) {} finally { try {remote.close();}catch(IOException ignored){} } });
                pipe(remote.getInputStream(),output);
            } catch(IOException ignored) { /* Observable failure is asserted by the caller. */ }
        }
        private static void pipe(InputStream from,OutputStream to) throws IOException {
            byte[] buf = new byte[16384]; int n;
            while ((n=from.read(buf))!=-1) { to.write(buf,0,n); to.flush(); }
        }
        @Override public void close() throws Exception { listener.close(); exec.shutdownNow(); assertTrue(exec.awaitTermination(15,TimeUnit.SECONDS)); }
    }

    private static String config(int port,String kind) throws Exception {
        JSONArray outs = new JSONArray().put(new JSONObject().put("tag","direct").put("protocol","freedom"));
        if ("socks".equals(kind)) outs.put(new JSONObject().put("tag","proxy").put("protocol","socks")
            .put("settings",new JSONObject().put("servers",new JSONArray().put(new JSONObject().put("address","127.0.0.1").put("port",port)))));
        if ("direct".equals(kind)) outs.put(new JSONObject().put("tag","proxy").put("protocol","freedom"));
        // Actual bundled geosite assets and catch-all direct emulate the normal
        // routing conflict that made conservative Android rule inference fail.
        JSONArray rules=new JSONArray().put(new JSONObject().put("type","field").put("domain",new JSONArray().put("geosite:private").put("geosite:cn").put("geosite:category-ir")).put("outboundTag","direct"))
            .put(new JSONObject().put("type","field").put("network","tcp").put("outboundTag","direct"));
        return new JSONObject().put("log",new JSONObject().put("loglevel","none")).put("inbounds",new JSONArray()).put("outbounds",outs)
            .put("routing",new JSONObject().put("domainStrategy","AsIs").put("rules",rules)).toString();
    }

    private static void rejected(CoreController core,String url) throws Exception {
        try { core.fetchNoraExit(url); fail("unsafe or unavailable exit unexpectedly succeeded"); }
        catch (Exception expected) { assertNotNull(expected); }
    }

    @Test public void actualNativeForcedOutboundWithoutAdditionalListener() throws Exception {
        String sha=InstrumentationRegistry.getArguments().getString("fixture_sha");
        assertNotNull(sha); assertTrue(sha.matches("[0-9a-f]{40}"));
        String url="https://"+HOST+"/hazhanhasani/noraproxy/"+sha+"/qa/xray-exit/fixture.json";
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Seq.setContext(context.getApplicationContext());
        Libv2ray.initCoreEnv(context.getFilesDir().getAbsolutePath(),"");
        try(FixtureProxy proxy=new FixtureProxy()) {
            CoreController core=Libv2ray.newCoreController(null);
            try {
                core.startLoop(config(proxy.port(),"socks"),0);
                assertTrue(core.getIsRunning());
                assertEquals(EXPECTED,core.fetchNoraExit(url).trim());
                assertEquals(1,proxy.connects.get());
                rejected(core,"http://"+HOST+"/unsafe");
                assertEquals(1,proxy.connects.get());
            } finally { core.stopLoop(); }
            rejected(core,url);
            for(String kind:new String[]{"direct","missing"}) {
                try { core.startLoop(config(proxy.port(),kind),0); rejected(core,url); }
                finally { core.stopLoop(); }
            }
            assertEquals(1,proxy.connects.get());
        }
    }
}
