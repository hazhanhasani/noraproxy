package nora.bridgeqa;
import android.app.Activity;
import com.v2ray.ang.ui.main.ProductionTunFixture;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.VpnService;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import java.net.InetAddress;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.Log;

public final class BridgeProbe extends Activity {
    private static final String TAG = "NoraVPNBridge";
    private static native int verifyBoundary(ProbeService owner, long token, int ownedFd);
    private static final java.util.concurrent.atomic.AtomicLong runs = new java.util.concurrent.atomic.AtomicLong();
    private static native boolean stopLocal(long runId);
    private static native int probePayload(ProbeService owner, String nonce);
    private static native int verifyLocal(ProbeService owner, String ca, String cert, String key, String nonce, boolean cancelWhileConnecting, long runId);
    private boolean bound;
    private boolean awaitingConsent;
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            Log.i(TAG, "BRIDGE_STAGE_SERVICE_CONNECTED");
            ProbeService service = ((ProbeService.Local) binder).owner();
            boolean local = getIntent().getBooleanExtra("local_fixture", false);
            boolean cancel = getIntent().getBooleanExtra("cancel_connecting", false);
            new Thread(() -> {
                if (local) service.runLocal(cancel); else service.runProbe();
                runOnUiThread(() -> finish());
            }, local ? "nora-local-fixture" : "nora-boundary-fixture").start();
        }
        public void onServiceDisconnected(ComponentName name) {
            Log.e(TAG, "BRIDGE_BIND_FAILURE_DISCONNECTED");
        }
    };
    public void onCreate(Bundle state) {
        super.onCreate(state);
        Log.i(TAG, "BRIDGE_STAGE_ACTIVITY_CREATED");
        Intent consent = VpnService.prepare(this);
        if (consent == null) bindProbe();
        else {
            awaitingConsent = true;
            Log.i(TAG, "BRIDGE_STAGE_CONSENT_REQUEST");
            startActivityForResult(consent, 7);
        }
    }
    protected void onResume() {
        super.onResume();
        if (awaitingConsent && VpnService.prepare(this) == null) {
            awaitingConsent = false;
            Log.i(TAG, "BRIDGE_STAGE_CONSENT_OBSERVED_ON_RESUME");
            bindProbe();
        }
    }
    private void bindProbe() {
        if (bound) return;
        Log.i(TAG, "BRIDGE_STAGE_BIND_REQUEST");
        bound = bindService(new Intent(this, ProbeService.class).setAction("nora.bridgeqa.CI"), connection, BIND_AUTO_CREATE);
        if (!bound) { Log.e(TAG, "BRIDGE_BIND_FAILURE"); finish(); }
    }
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 7) return;
        awaitingConsent = false;
        Log.i(TAG, "BRIDGE_STAGE_CONSENT_RESULT_" + result);
        if (result == RESULT_OK && VpnService.prepare(this) == null) bindProbe();
        else if (!bound) { Log.e(TAG, "BRIDGE_CONSENT_FAILURE"); finish(); }
    }
    protected void onDestroy() {
        if (bound) unbindService(connection);
        super.onDestroy();
    }
    public static final class ProbeService extends VpnService {
        private volatile long sessionToken;
        private int protectAttempts;
        private volatile ProductionTunFixture productionTun;
        public final class Local extends Binder { ProbeService owner() { return ProbeService.this; } }
        public IBinder onBind(Intent intent) {
            if ("nora.bridgeqa.CI".equals(intent.getAction())) return new Local();
            return super.onBind(intent);
        }
        public boolean protectForProbe(int fd, long token) {
            if (fd < 0 || token == 0 || sessionToken != token) return false;
            protectAttempts++;
            ProductionTunFixture fixture = productionTun;
            return fixture == null ? protect(fd) : fixture.protect(fd);
        }
        public int establishForLocal(String ip, int prefix) {
            if (sessionToken != 41 || !"198.18.96.2".equals(ip) || prefix != 24) return -1;
            ProductionTunFixture fixture = productionTun;
            if (fixture == null) return -1;
            try { return fixture.establish(ip, prefix); }
            catch (Exception ex) { return -1; }
        }
        public int bindLocalSocket(int fd) {
            if (sessionToken != 41 || fd < 0) return 0;
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm == null) return 0;
            boolean foundVpn = false, foundFixtureLink = false, foundFixtureRoute = false;
            Network previousReady = null;
            try {
                InetAddress client = InetAddress.getByName("198.18.96.2");
                InetAddress host = InetAddress.getByName("198.18.96.1");
                long deadline = SystemClock.elapsedRealtime() + 4000;
                do {
                    Network activeForUid = cm.getActiveNetwork();
                    Network matching = null;
                    for (Network network : cm.getAllNetworks()) {
                        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                        foundVpn = true;
                        LinkProperties link = cm.getLinkProperties(network);
                        if (link == null) continue;
                        if (!link.getLinkAddresses().stream().anyMatch(a ->
                                a.getAddress().equals(client) && a.getPrefixLength() == 24)) continue;
                        foundFixtureLink = true;
                        if (link.getRoutes().stream().anyMatch(r -> r.isDefaultRoute()) ||
                                !link.getDnsServers().isEmpty()) {
                            Log.e(TAG, "LOCAL_OPENVPN_UNSAFE_LINK");
                            return 0;
                        }
                        if (!link.getRoutes().stream().anyMatch(r ->
                                r.getDestination().getAddress().equals(host) &&
                                r.getDestination().getPrefixLength() == 32)) continue;
                        foundFixtureRoute = true;
                        // Seeing LinkProperties alone does not establish that netd selects this
                        // test VPN for the probe UID. Never bind to a different or suspended net.
                        if (!network.equals(activeForUid) ||
                                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED) ||
                                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)) continue;
                        matching = network;
                        if (!network.equals(previousReady)) continue;
                        Log.i(TAG, "LOCAL_OPENVPN_UID_POLICY_READY_" + android.os.Process.myUid()
                                + "_VPN_HANDLE_" + network.getNetworkHandle());
                        // Bind this probe socket only. Never change process default routing.
                        try (ParcelFileDescriptor duplicate = ParcelFileDescriptor.fromFd(fd)) {
                            network.bindSocket(duplicate.getFileDescriptor());
                        }
                        Log.i(TAG, "LOCAL_OPENVPN_VPN_SOCKET_BOUND_24_SUSPENDED_" +
                                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED));
                        return 1;
                    }
                    previousReady = matching;
                    SystemClock.sleep(100);
                } while (SystemClock.elapsedRealtime() < deadline);
            } catch (Exception ex) {
                int code = 0;
                for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                    if (cause instanceof android.system.ErrnoException) {
                        code = ((android.system.ErrnoException) cause).errno;
                        break;
                    }
                }
                int[] transientCodes = { android.system.OsConstants.ENONET,
                                         android.system.OsConstants.ENETUNREACH,
                                         android.system.OsConstants.EAGAIN };
                if (code == 0 && ex instanceof java.net.SocketException && ex.getMessage() != null) {
                    for (int candidate : transientCodes) {
                        if (ex.getMessage().endsWith(": " + android.system.Os.strerror(candidate))) {
                            code = candidate;
                            break;
                        }
                    }
                }
                Log.e(TAG, "LOCAL_OPENVPN_BIND_NETWORK_" + ex.getClass().getSimpleName() + "_ERRNO_" + code);
                for (int candidate : transientCodes) if (code == candidate) return -1;
                return 0;
            }
            Log.e(TAG, "LOCAL_OPENVPN_LINK_UNAVAILABLE_" + (foundFixtureRoute ? "UID_POLICY" : foundFixtureLink ? "ROUTE" : foundVpn ? "ADDRESS" : "VPN"));
            return 0;
        }
        private String fixture(String filename) throws java.io.IOException {
            try (java.io.InputStream input = getAssets().open(filename);
                 java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[2048];
                for (int n; (n = input.read(buf)) >= 0;) {
                    if (data.size() + n > 16000) throw new java.io.IOException();
                    data.write(buf, 0, n);
                }
                return data.toString("UTF-8");
            }
        }
        public boolean markLocalDataReady() {
            ProductionTunFixture fixture = productionTun;
            return fixture != null && fixture.onAuthenticatedData();
        }

        private boolean awaitFixtureRouteRemoval() throws java.io.IOException {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm == null) return false;
            InetAddress client = InetAddress.getByName("198.18.96.2");
            InetAddress host = InetAddress.getByName("198.18.96.1");
            long deadline = SystemClock.elapsedRealtime() + 5000;
            do {
                boolean stillPresent = false;
                for (Network network : cm.getAllNetworks()) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                    if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                    LinkProperties link = cm.getLinkProperties(network);
                    if (link == null) continue;
                    if (link.getLinkAddresses().stream().anyMatch(a -> a.getAddress().equals(client)) ||
                        link.getRoutes().stream().anyMatch(r -> r.getDestination().getAddress().equals(host))) {
                        stillPresent = true;
                        break;
                    }
                }
                if (!stillPresent) return true;
                SystemClock.sleep(100);
            } while (SystemClock.elapsedRealtime() < deadline);
            return false;
        }

        public boolean stopLocalSession() {
            ProductionTunFixture fixture = productionTun;
            if (fixture == null) return false;
            java.util.concurrent.FutureTask<Boolean> stop =
                new java.util.concurrent.FutureTask<>(fixture::requestStop);
            new Thread(stop, "nora-external-stop-fixture").start();
            try {
                boolean signalled = stop.get(3, java.util.concurrent.TimeUnit.SECONDS);
                if (signalled) Log.i(TAG, "LOCAL_OPENVPN_OUT_OF_BAND_STOP_PASS");
                return signalled;
            } catch (Exception ex) {
                stop.cancel(true);
                return false;
            }
        }
        void runLocal(boolean cancelWhileConnecting) {
            try {
                System.loadLibrary("nora-openvpn3-vpn-probe");
                sessionToken = 41;
                String ca = fixture("ca.crt"), cert = fixture("client.crt");
                String key = fixture("client.key"), nonce = fixture("nonce");
                ProductionTunFixture fixture = new ProductionTunFixture(this);
                productionTun = fixture;
                for (int attempt = 0; attempt < (cancelWhileConnecting ? 1 : 2); attempt++) {
                    String roundNonce = attempt == 0 ? nonce :
                        (nonce.startsWith("A") ? "B" : "A") + nonce.substring(1);
                    long runId = runs.incrementAndGet();
                    int result = fixture.run(() -> stopLocal(runId),
                        () -> verifyLocal(this, ca, cert, key, roundNonce, cancelWhileConnecting, runId));
                    if (result == 0 && !awaitFixtureRouteRemoval()) result = 36;
                    if (result == 0) {
                        Log.i(TAG, "LOCAL_OPENVPN_ANDROID_ROUTE_REMOVED_PASS");
                        Log.i(TAG, cancelWhileConnecting ? "LOCAL_OPENVPN_CANCEL_NO_ROUTE_PASS" : "LOCAL_OPENVPN_DATA_PASS");
                    }
                    else {
                        Log.e(TAG, "LOCAL_OPENVPN_FAIL_" + result);
                        return;
                    }
                }
                if (!cancelWhileConnecting) {
                    for (int attempt = 0; attempt < 2; attempt++) {
                        String challenge = (attempt == 0 ? "CA" : "DA") +
                            (nonce.charAt(2) == '0' ? "1" : "0") + nonce.substring(3);
                        int result = fixture.runEmbedded(ca, cert, key, () -> probePayload(this, challenge));
                        if (result == 0 && !awaitFixtureRouteRemoval()) result = 36;
                        if (result != 0) {
                            Log.e(TAG, "LOCAL_OPENVPN_FAIL_PRODUCT_" + result);
                            return;
                        }
                        Log.i(TAG, "LOCAL_OPENVPN_EMBEDDED_DATA_AND_TEARDOWN_PASS");
                    }
                    Log.i(TAG, "LOCAL_OPENVPN_IN_PROCESS_RECONNECT_PASS");
                }
            } catch (Exception | LinkageError unexpected) {
                Log.e(TAG, "LOCAL_OPENVPN_FAIL_" + unexpected.getClass().getSimpleName());
            } finally {
                sessionToken = 0;
                ProductionTunFixture fixture = productionTun;
                if (fixture != null) fixture.close();
                productionTun = null;
            }
        }
        void runProbe() {
            Log.i(TAG, "BRIDGE_STAGE_WORKER_ENTER");
            try {
                System.loadLibrary("nora-openvpn3-vpn-probe");
                Log.i(TAG, "BRIDGE_STAGE_JNI_LOADED");
                Builder b = new Builder().setSession("Nora isolated bridge test")
                    .addAddress("198.18.96.1", 32).addRoute("198.18.96.2", 32)
                    .addAllowedApplication(getPackageName());
                try (ParcelFileDescriptor tun = b.establish()) {
                    if (tun == null) throw new IllegalStateException("TUN unavailable");
                    sessionToken = 41;
                    Log.i(TAG, "BRIDGE_STAGE_TUN_ESTABLISHED");
                    int result = verifyBoundary(this, sessionToken, tun.detachFd());
                    Log.i(TAG, "BRIDGE_STAGE_NATIVE_RETURN_" + result);
                    if (result != 0 || protectAttempts != 1) Log.e(TAG, "BRIDGE_FAIL_" + result);
                    else Log.i(TAG, "BRIDGE_PROTECT_AND_FD_PASS");
                }
            } catch (Exception | LinkageError unexpected) {
                Log.e(TAG, "BRIDGE_EXCEPTION_" + unexpected.getClass().getSimpleName());
            } finally { sessionToken = 0; }
        }
    }
}
