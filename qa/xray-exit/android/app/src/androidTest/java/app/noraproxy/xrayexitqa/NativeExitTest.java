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
import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class NativeExitTest {
    private static final String HOST = "raw.githubusercontent.com";
    private static final String EXPECTED = "{\"ip\":\"8.8.8.8\",\"country_code\":\"DE\"}";

    /** Test-only peer: accept SOCKS5 traffic exclusively for the immutable public
     * synthetic fixture host. The request itself retains normal native TLS. */
    private static class FixtureProxy implements AutoCloseable {
        private final ServerSocket listener;
        private final int relayPort;
        private final ExecutorService exec = Executors.newCachedThreadPool();
        final AtomicInteger connects = new AtomicInteger();
        final AtomicInteger accepted = new AtomicInteger();
        final AtomicInteger remoteConnected = new AtomicInteger();
        final AtomicLong uploaded = new AtomicLong(), downloaded = new AtomicLong();
        final AtomicReference<String> lastStage = new AtomicReference<>("initial"), lastError = new AtomicReference<>("none");
        String evidence() { return "accept="+accepted.get()+" socks="+connects.get()+" upstream="+remoteConnected.get()
            +" up="+uploaded.get()+" down="+downloaded.get()+" stage="+lastStage.get()+" error="+lastError.get(); }

        FixtureProxy(int relayPort) throws IOException {
            this.relayPort = relayPort;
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
                accepted.incrementAndGet(); lastStage.set("accepted"); local.setSoTimeout(12000);
                DataInputStream input = new DataInputStream(local.getInputStream());
                OutputStream output = local.getOutputStream();
                if (input.readUnsignedByte() != 5) return;
                int n = input.readUnsignedByte(); byte[] modes = new byte[n]; input.readFully(modes);
                output.write(new byte[]{5,0}); output.flush(); lastStage.set("greeting");
                int ver=input.readUnsignedByte(), cmd=input.readUnsignedByte(), reserved=input.readUnsignedByte(), atyp=input.readUnsignedByte();
                if (ver!=5 || cmd!=1 || reserved!=0 || atyp!=3) {lastStage.set("unexpected-socks-version-command-address-type-"+ver+"-"+cmd+"-"+atyp); return;}
                byte[] host = new byte[input.readUnsignedByte()]; input.readFully(host);
                if (!HOST.equals(new String(host,StandardCharsets.US_ASCII)) || input.readUnsignedShort()!=443) { lastStage.set("unexpected-socks-destination"); return; }
                connects.incrementAndGet(); lastStage.set("socks-domain-validated");
                // Test-only ADB reverse: leave native end-to-end TLS and the SOCKS destination intact.
                remote.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),relayPort),5000); remote.setSoTimeout(12000); remoteConnected.incrementAndGet(); lastStage.set("upstream-connected");
                output.write(new byte[]{5,0,0,1,127,0,0,1,0,0}); output.flush();
                exec.submit(() -> { try { pipe(input,remote.getOutputStream(),uploaded); } catch(IOException ignored) {} finally { try {remote.close();}catch(IOException ignored){} } });
                pipe(remote.getInputStream(),output,downloaded);
            } catch(IOException error) { lastError.set(error.getClass().getSimpleName()); }
        }
        private static void pipe(InputStream from,OutputStream to, AtomicLong count) throws IOException {
            byte[] buf = new byte[16384]; int n;
            while ((n=from.read(buf))!=-1) { to.write(buf,0,n); to.flush(); count.addAndGet(n); }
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

    private static String fetchOrDiagnose(CoreController core,long generation,String url,FixtureProxy proxy) throws Exception {
        try { return core.fetchNoraExitOnce(generation,url); }
        catch(Exception failure) { throw new AssertionError("native="+failure.getMessage()+"; synthetic peer "+proxy.evidence(),failure); }
    }

    private static void rejected(CoreController core,long generation,String url) throws Exception {
        try { core.fetchNoraExitOnce(generation,url); fail("unsafe, stale, repeated or unavailable exit unexpectedly succeeded"); }
        catch (Exception expected) { assertNotNull(expected); }
    }

    // Actual app startup copies the library's geodata to userAssetPath.
    // The pinned Xray mmap loader requires a real file before asset fallback.
    private static void stageGeodata(Context context) throws Exception {
        String[][] files = {
            {"geoip-only-cn-private.dat","a63938a2af350871834c8274f5ca1c250c3278717d736c1d8c34677579efb063"},
            {"geoip.dat","ac3e7bb90566c300e97c7f24028636391726958ee0d566410d7db27310517f68"},
            {"geosite.dat","47af8437698219b249a615e2397a812b7845200a163a24ed866abd6fc264b155"}
        };
        for (String[] entry: files) {
            File out = new File(context.getFilesDir(),entry[0]);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input=context.getAssets().open(entry[0]); FileOutputStream output=new FileOutputStream(out)) {
                byte[] buf = new byte[16384]; int n;
                while ((n=input.read(buf))!=-1) { digest.update(buf,0,n); output.write(buf,0,n); }
            }
            StringBuilder hex=new StringBuilder();
            for(byte b:digest.digest()) hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            assertEquals(entry[0],entry[1],hex.toString());
            assertTrue(out.isFile() && out.length()>0);
        }
    }

    @Test public void actualNativeForcedOutboundWithoutAdditionalListener() throws Exception {
        String sha=InstrumentationRegistry.getArguments().getString("fixture_sha");
        assertNotNull(sha); assertTrue(sha.matches("[0-9a-f]{40}"));
        String url="https://"+HOST+"/hazhanhasani/noraproxy/"+sha+"/qa/xray-exit/fixture.json";
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        stageGeodata(context);
        Seq.setContext(context.getApplicationContext());
        Libv2ray.initCoreEnv(context.getFilesDir().getAbsolutePath(),"");
        String relay = InstrumentationRegistry.getArguments().getString("fixture_relay_port");
        assertNotNull(relay); assertTrue(relay.matches("[1-9][0-9]{0,4}"));
        int relayPort = Integer.parseInt(relay); assertTrue(relayPort > 1024 && relayPort <= 65535);
        try(FixtureProxy proxy=new FixtureProxy(relayPort)) {
            CoreController core=Libv2ray.newCoreController(null);
            assertEquals(0L,core.noraExitGeneration());
            long first;
            try {
                core.startLoop(config(proxy.port(),"socks"),0);
                assertTrue(core.getIsRunning());
                first=core.noraExitGeneration(); assertTrue(first>0);
                rejected(core,first,"http://"+HOST+"/unsafe");
                assertEquals(0,proxy.connects.get());
                assertEquals(EXPECTED,fetchOrDiagnose(core,first,url,proxy).trim());
                rejected(core,first,url);
                assertEquals(1,proxy.connects.get());
            } finally { core.stopLoop(); }
            assertEquals(0L,core.noraExitGeneration());
            rejected(core,first,url);
            try {
                core.startLoop(config(proxy.port(),"socks"),0);
                long second=core.noraExitGeneration(); assertTrue(second>first);
                rejected(core,first,url);
                assertEquals(EXPECTED,fetchOrDiagnose(core,second,url,proxy).trim());
                rejected(core,second,url);
                assertEquals(2,proxy.connects.get());
            } finally { core.stopLoop(); }
            for(String kind:new String[]{"direct","missing"}) {
                try { core.startLoop(config(proxy.port(),kind),0); rejected(core,core.noraExitGeneration(),url); }
                finally { core.stopLoop(); }
            }
            assertEquals(2,proxy.connects.get());
            assertEquals(2,proxy.remoteConnected.get());
            assertTrue(proxy.uploaded.get()>0 && proxy.downloaded.get()>0);
            android.util.Log.i("NoraExitQA", proxy.evidence());
        }
    }
}
