package nora.bridgeqa;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.VpnService;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.Log;

public final class BridgeProbe extends Activity {
    private static final String TAG = "NoraVPNBridge";
    private static native int verifyBoundary(ProbeService owner, long token, int ownedFd);
    private boolean bound;
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            ((ProbeService.Local) binder).owner().runProbe();
            finish();
        }
        public void onServiceDisconnected(ComponentName name) {}
    };
    public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent consent = VpnService.prepare(this);
        if (consent == null) bindProbe();
        else startActivityForResult(consent, 7);
    }
    private void bindProbe() {
        bound = bindService(new Intent(this, ProbeService.class).setAction("nora.bridgeqa.CI"), connection, BIND_AUTO_CREATE);
        if (!bound) { Log.e(TAG, "BRIDGE_BIND_FAILURE"); finish(); }
    }
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 7 && result == RESULT_OK) bindProbe();
        else { Log.e(TAG, "BRIDGE_CONSENT_FAILURE"); finish(); }
    }
    protected void onDestroy() {
        if (bound) unbindService(connection);
        super.onDestroy();
    }
    public static final class ProbeService extends VpnService {
        private long sessionToken;
        private int protectAttempts;
        public final class Local extends Binder { ProbeService owner() { return ProbeService.this; } }
        public IBinder onBind(Intent intent) {
            if ("nora.bridgeqa.CI".equals(intent.getAction())) return new Local();
            return super.onBind(intent);
        }
        public boolean protectForProbe(int fd, long token) {
            if (fd < 0 || token == 0 || sessionToken != token) return false;
            protectAttempts++;
            return protect(fd);
        }
        void runProbe() {
            try {
                System.loadLibrary("nora-openvpn3-vpn-probe");
                Builder b = new Builder().setSession("Nora isolated bridge test")
                    .addAddress("198.18.96.1", 32).addRoute("198.18.96.2", 32)
                    .addAllowedApplication(getPackageName());
                try (ParcelFileDescriptor tun = b.establish()) {
                    if (tun == null) throw new IllegalStateException("TUN unavailable");
                    sessionToken = 41;
                    int result = verifyBoundary(this, sessionToken, tun.detachFd());
                    if (result != 0 || protectAttempts != 1) Log.e(TAG, "BRIDGE_FAIL_" + result);
                    else Log.i(TAG, "BRIDGE_PROTECT_AND_FD_PASS");
                }
            } catch (Exception | LinkageError unexpected) {
                Log.e(TAG, "BRIDGE_EXCEPTION_" + unexpected.getClass().getSimpleName());
            } finally { sessionToken = 0; }
        }
    }
}
