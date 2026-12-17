package nora.qa;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

public final class NoraOpenVpnOfflineProbe extends Activity {
    private static native int evaluateSyntheticProfiles();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            System.loadLibrary("nora-openvpn3-offline");
            int result = evaluateSyntheticProfiles();
            if (result == 0) Log.i("NoraOpenVPNProbe", "FIXED_PROFILES_PASS");
            else Log.e("NoraOpenVPNProbe", "FIXED_PROFILES_FAIL_" + result);
        } catch (LinkageError failure) {
            Log.e("NoraOpenVPNProbe", "JNI_LINK_FAILURE", failure);
        } finally {
            finish();
        }
    }
}
