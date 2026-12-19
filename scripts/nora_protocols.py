"""Stage the protocol adapters into the same pinned runtime used by production."""
from pathlib import Path
import shutil


def stage_protocols(root: Path, src: Path, gradle: Path, replace):
    if __package__:
        from .stage_awg import stage
    else:
        from stage_awg import stage
    stage(src)
    package = src / "java/com/v2ray/ang"
    target = package / "ui/main"
    for source in sorted((root / "native-vpn/protocols").glob("*.kt")):
        shutil.copyfile(source, target / source.name)
    shutil.copytree(root / "native-vpn/licenses", src / "assets/licenses", dirs_exist_ok=True)
    with (gradle.parent / "proguard-rules.pro").open("a", encoding="utf-8") as rules:
        rules.write("\n-keep class org.amnezia.awg.GoBackend { *; }\n")
        rules.write("\n-keep class com.v2ray.ang.ui.main.OpenCore { *; }\n")
    with gradle.open("a", encoding="utf-8") as stream:
        stream.write("""
dependencies {
    compileOnly("com.google.code.findbugs:jsr305:3.0.2")
    implementation("com.wireguard.android:tunnel:1.0.20260102")
    implementation("com.github.mwiede:jsch:2.28.9")
}
""")

    manifest = src / "AndroidManifest.xml"
    replace(manifest, "    </application>", """        <service android:name="org.amnezia.awg.backend.GoBackend$VpnService"
            android:permission="android.permission.BIND_VPN_SERVICE" android:exported="false">
            <intent-filter><action android:name="android.net.VpnService" /></intent-filter>
        </service>
        <service android:name=".ui.main.NoraTunnelService"
            android:permission="android.permission.BIND_VPN_SERVICE"
            android:exported="false" android:foregroundServiceType="specialUse">
            <intent-filter><action android:name="android.net.VpnService" /></intent-filter>
            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="vpn"/>
        </service>
    </application>""")
    marker = '            android:name=".ui.UrlSchemeActivity"\n            android:exported="true">'
    replace(manifest, marker, marker + """
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:scheme="content" />
                <data android:mimeType="application/x-wireguard-profile" />
                <data android:mimeType="text/plain" />
                <data android:mimeType="application/octet-stream" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.SEND" />
                <category android:name="android.intent.category.DEFAULT" />
                <data android:mimeType="application/x-wireguard-profile" />
                <data android:mimeType="application/octet-stream" />
            </intent-filter>""")

    # A service started from an Android shortcut can bypass the Compose power button.
    # Take the same OS resource in every daemon mode. Leave Xray routing and config unchanged.
    for name in ("CoreVpnService", "CoreProxyOnlyService", "CoreRootService"):
        service = package / f"service/{name}.kt"
        marker = "    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {\n"
        replace(service, marker, "    private val noraLease = com.v2ray.ang.ui.main.TunnelLease()\n\n" + marker + """
        if (!noraLease.acquire(this)) {
            NotificationManager.ensureForeground()
            stopSelf()
            return START_NOT_STICKY
        }
""")
        content = service.read_text(encoding="utf-8")
        start = content.index("    override fun onDestroy() {")
        end = content.index("\n    }", start)
        body = content[start:end]
        replace(service, body, body + "\n        noraLease.release()")
    bridge = package / "service/TProxyService.kt"
    replace(bridge, "    companion object {\n", """    companion object {
        internal fun beginNoraBridge(path: String, fd: Int) = TProxyStartService(path, fd)
        internal fun noraBridgeRunning() = TProxyIsRunning()
        internal fun endNoraBridge() = TProxyStopService()
""")
    # Do not log HEV's ephemeral local credentials in either path.
    replace(bridge, '        LogUtil.d(AppConfig.TAG, "HevSocks5Tunnel Config content:\\n$configContent")\n', "")

    scheme = package / "vm/UrlSchemeViewModel.kt"
    replace(scheme, "            val uri = source.data\n", """            if (com.v2ray.ang.ui.main.SharedTunnel.accept(app, source)) {
                _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(false))
                return@launch
            }
            val uri = source.data
""")
    activity = package / "ui/mobile/main/MainActivity.kt"
    replace(activity, "import android.content.Intent\n", """import android.content.Intent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
""")
    replace(activity, """            try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    NoraImportCoordinator.accept(this, mainViewModel, reader.readText())
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to read content from URI", e)
            }""", """            lifecycleScope.launch {
                val text = com.v2ray.ang.ui.main.SharedTunnel.read(this@MainActivity, uri)
                if (text == null) toastError("فایل معتبر نیست یا بیش از حد بزرگ است")
                else NoraImportCoordinator.accept(this@MainActivity, mainViewModel, text)
            }""")
