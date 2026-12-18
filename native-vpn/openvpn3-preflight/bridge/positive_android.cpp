// CI-only controlled Android OpenVPN data plane.
#include "../offline_profiles.hpp"
#include <jni.h>
#include <atomic>
#include <mutex>
#include <cerrno>
#include <android/log.h>
#include <thread>
#include <chrono>
#include <arpa/inet.h>
#include <sys/socket.h>
#include <unistd.h>
#include <string>

class PositiveClient final : public Preflight {
public:
    JNIEnv *env = nullptr;
    jobject owner;
    jmethodID protect, establish;
    std::string address;
    int prefix = 0;
    std::atomic<bool> online{false}, protectedOk{false};
    PositiveClient(jobject o, jmethodID p, jmethodID e): owner(o), protect(p), establish(e) {}
    bool socket_protect(int fd, std::string remote, bool ipv6) override {
        if (fd < 0 || ipv6 || remote != "127.0.0.1") return false;
        const bool ok = env->CallBooleanMethod(owner, protect, fd, static_cast<jlong>(41)) == JNI_TRUE;
        protectedOk.store(ok && !env->ExceptionCheck());
        return protectedOk.load();
    }
    bool tun_builder_new() override { address.clear(); return true; }
    bool tun_builder_set_remote_address(const std::string &ip, bool ipv6) override { return !ipv6 && ip == "127.0.0.1"; }
    bool tun_builder_add_address(const std::string &ip, int bits, const std::string &, bool ipv6, bool net30) override {
        if (ipv6 || net30 || bits != 24 || ip != "198.18.96.2") return false;
        address = ip; prefix = bits; return true;
    }
    bool tun_builder_set_mtu(int mtu) override { return mtu >= 1280 && mtu <= 1500; }
    bool tun_builder_set_session_name(const std::string &) override { return true; }
    bool tun_builder_add_route(const std::string &ip, int bits, int, bool ipv6) override {
        return !ipv6 && ip == "198.18.96.1" && bits == 32;
    }
    bool tun_builder_reroute_gw(bool ipv4, bool ipv6, unsigned int) override { return !ipv4 && !ipv6; }
    bool tun_builder_persist() override { return false; }
    int tun_builder_establish() override {
        if (address.empty() || !protectedOk.load()) return -1;
        jstring ip = env->NewStringUTF(address.c_str());
        if (!ip) return -1;
        int fd = env->CallIntMethod(owner, establish, ip, prefix);
        env->DeleteLocalRef(ip);
        return env->ExceptionCheck() ? -1 : fd;
    }
    void event(const api::Event &ev) override { if (ev.name == "CONNECTED") online.store(true); }
};
static std::string copyText(JNIEnv *env, jstring input) {
    if (!input || env->GetStringUTFLength(input) > 16000) return {};
    auto raw = env->GetStringUTFChars(input, nullptr);
    if (!raw) return {};
    std::string out(raw);
    env->ReleaseStringUTFChars(input, raw);
    return out;
}
static int udpFailure(int fd, const char *phase, int result) {
    const int cause = errno;
    if (fd >= 0) ::close(fd);
    __android_log_print(ANDROID_LOG_ERROR, "NoraVPNBridge", "LOCAL_OPENVPN_UDP_%s_ERRNO_%d", phase, cause);
    return result;
}
static int nonceExchange(JNIEnv *env, jobject owner, jmethodID bindNetwork, const std::string &nonce) {
    int fd = -1;
    for (int attempt = 0; attempt < 3; ++attempt) {
        fd = ::socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, IPPROTO_UDP);
        if (fd < 0) return udpFailure(fd, "SOCKET", 21);
        const jint bound = env->CallIntMethod(owner, bindNetwork, fd);
        if (bound == 1 && !env->ExceptionCheck()) break;
        ::close(fd);
        fd = -1;
        if (bound != -1 || env->ExceptionCheck()) return 27;
        if (attempt < 2) std::this_thread::sleep_for(std::chrono::milliseconds(250 * (attempt + 1)));
    }
    if (fd < 0) return 27;
    timeval wait{5,0};
    sockaddr_in peer{};
    peer.sin_family = AF_INET;
    peer.sin_port = htons(21543);
    sockaddr_in local{};
    local.sin_family = AF_INET;
    if (::inet_pton(AF_INET, "198.18.96.2", &local.sin_addr) != 1 ||
        ::inet_pton(AF_INET, "198.18.96.1", &peer.sin_addr) != 1) {
        ::close(fd);
        return 28;
    }
    if (::bind(fd, reinterpret_cast<sockaddr *>(&local), sizeof(local)) != 0)
        return udpFailure(fd, "SOURCE_BIND", 22);
    if (::setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &wait, sizeof(wait)) != 0)
        return udpFailure(fd, "TIMEOUT_CONFIG", 23);
    if (::connect(fd, reinterpret_cast<sockaddr *>(&peer), sizeof(peer)) != 0)
        return udpFailure(fd, "CONNECT", 29);
    sockaddr_in selected{};
    socklen_t selectedSize = sizeof(selected);
    if (::getsockname(fd, reinterpret_cast<sockaddr *>(&selected), &selectedSize) != 0)
        return udpFailure(fd, "SOURCE_INSPECT", 32);
    if (selectedSize != sizeof(selected) || selected.sin_family != AF_INET ||
        selected.sin_addr.s_addr != local.sin_addr.s_addr || selected.sin_port == 0) {
        ::close(fd);
        return 33;
    }
    __android_log_print(ANDROID_LOG_INFO, "NoraVPNBridge", "LOCAL_OPENVPN_UDP_SOCKET_SOURCE_2_PORT_%u",
                        static_cast<unsigned>(ntohs(selected.sin_port)));
    const auto sent = ::send(fd, nonce.data(), nonce.size(), 0);
    if (sent < 0) return udpFailure(fd, "SEND", 30);
    if (sent != static_cast<ssize_t>(nonce.size())) { ::close(fd); return 31; }
    char bytes[96]{};
    auto len = ::recv(fd, bytes, sizeof(bytes), 0);
    if (len <= 0) return udpFailure(fd, "RECEIVE", 24);
    ::close(fd);
    return std::string(bytes, static_cast<size_t>(len)) == "reply:" + nonce ? 0 : 25;
}
namespace {
std::mutex stopMutex;
PositiveClient *activeClient = nullptr;
jlong activeRun = 0;
bool stopSent = false;

bool registerRun(jlong run, PositiveClient &client) {
    std::lock_guard<std::mutex> lock(stopMutex);
    if (run <= 0 || activeClient) return false;
    activeRun = run;
    activeClient = &client;
    stopSent = false;
    return true;
}

bool retireRun(jlong run) {
    std::lock_guard<std::mutex> lock(stopMutex);
    if (run != activeRun) return false;
    activeClient = nullptr;
    activeRun = 0;
    return stopSent;
}
}

extern "C" JNIEXPORT jboolean JNICALL Java_nora_bridgeqa_BridgeProbe_stopLocal(
    JNIEnv *, jclass, jlong run) {
    std::lock_guard<std::mutex> lock(stopMutex);
    if (!activeClient || run != activeRun || stopSent) return JNI_FALSE;
    try {
        activeClient->stop();
        stopSent = true;
        return JNI_TRUE;
    } catch (...) { return JNI_FALSE; }
}

extern "C" JNIEXPORT jint JNICALL Java_nora_bridgeqa_BridgeProbe_verifyLocal(
    JNIEnv *env, jclass, jobject owner, jstring ca, jstring cert, jstring key, jstring token, jboolean cancelWhileConnecting, jlong runId) {
    auto root = copyText(env, ca), crt = copyText(env, cert), pk = copyText(env, key), nonce = copyText(env, token);
    if (root.empty() || crt.empty() || pk.empty() || nonce.size() != 32 || env->ExceptionCheck()) return 11;
    auto type = env->GetObjectClass(owner);
    auto protect = env->GetMethodID(type, "protectForProbe", "(IJ)Z");
    auto establish = env->GetMethodID(type, "establishForLocal", "(Ljava/lang/String;I)I");
    auto bindNetwork = env->GetMethodID(type, "bindLocalSocket", "(I)I");
    auto stopSession = env->GetMethodID(type, "stopLocalSession", "()Z");
    auto markReady = env->GetMethodID(type, "markLocalDataReady", "()Z");
    if (!protect || !establish || !bindNetwork || !stopSession || !markReady || env->ExceptionCheck()) return 12;
    auto global = env->NewGlobalRef(owner);
    JavaVM *vm = nullptr;
    if (!global || env->GetJavaVM(&vm) != JNI_OK) return 13;
    PositiveClient client(global, protect, establish);
    api::Config profile;
    profile.connTimeout = 12;
    profile.content = "client\ndev tun\nproto tcp-client\nremote 127.0.0.1 21194\nremote-cert-tls server\n"
      "verify-x509-name nora-server name\ndata-ciphers AES-256-GCM\ncipher AES-256-GCM\nroute-nopull\n"
      "<ca>\n" + root + "\n</ca>\n<cert>\n" + crt + "\n</cert>\n<key>\n" + pk + "\n</key>\n";
    if (client.eval_config(profile).error) { env->DeleteGlobalRef(global); return 14; }
    if (!registerRun(runId, client)) { env->DeleteGlobalRef(global); return 38; }
    std::atomic<bool> done{false}, error{false};
    std::thread runner;
    try {
        runner = std::thread([&] {
            JNIEnv *threadEnv = nullptr;
            if (vm->AttachCurrentThread(&threadEnv, nullptr) != JNI_OK) { error=true; done=true; return; }
            client.env = threadEnv;
            try { error = client.connect().error; } catch (...) { error = true; }
            if (threadEnv->ExceptionCheck()) { threadEnv->ExceptionClear(); error = true; }
            vm->DetachCurrentThread();
            done = true;
        });
    } catch (...) {
        retireRun(runId);
        env->DeleteGlobalRef(global);
        return 39;
    }
    using namespace std::chrono_literals;
    auto stoppedByApp = [&] {
        const bool sent = retireRun(runId);
        const auto limit = std::chrono::steady_clock::now() + 3s;
        while (sent && !done && std::chrono::steady_clock::now() < limit)
            std::this_thread::sleep_for(10ms);
        const bool clean = sent && done;
        if (!done) client.stop(); // Emergency cleanup cannot satisfy the assertion.
        runner.join();
        return clean;
    };
    if (cancelWhileConnecting == JNI_TRUE) {
        const auto limit = std::chrono::steady_clock::now() + 5s;
        while (!done && !client.protectedOk && std::chrono::steady_clock::now() < limit)
            std::this_thread::sleep_for(20ms);
        // The separate loopback fixture holds TLS open; give it time to observe the initial bytes.
        if (!done && client.protectedOk) std::this_thread::sleep_for(500ms);
        const bool stillConnecting = !done && client.protectedOk && !client.online;
        const bool stopAccepted = env->CallBooleanMethod(owner, stopSession) == JNI_TRUE && !env->ExceptionCheck();
        const bool nativeStopped = stoppedByApp();
        env->DeleteGlobalRef(global);
        if (!nativeStopped || !stillConnecting || !stopAccepted || client.online || !client.address.empty() || error) return 37;
        __android_log_print(ANDROID_LOG_INFO, "NoraVPNBridge", "LOCAL_OPENVPN_CANCEL_CONNECTING_JOIN_PASS");
        return 0;
    }
    const auto deadline = std::chrono::steady_clock::now() + 16s;
    while (!done && !client.online && std::chrono::steady_clock::now() < deadline) std::this_thread::sleep_for(40ms);
    const bool ready = !done && client.online && client.protectedOk;
    const int payload = ready ? nonceExchange(env, owner, bindNetwork, nonce) : 15;
    const bool verifiedData = payload == 0 &&
        env->CallBooleanMethod(owner, markReady) == JNI_TRUE && !env->ExceptionCheck();
    if (verifiedData)
        __android_log_print(ANDROID_LOG_INFO, "NoraVPNBridge", "LOCAL_OPENVPN_APP_DATA_READY_PASS");
    const bool liveAtStop = !done;
    const bool stopAccepted = env->CallBooleanMethod(owner, stopSession) == JNI_TRUE && !env->ExceptionCheck();
    const bool nativeStopped = stoppedByApp();
    env->DeleteGlobalRef(global);
    if (payload != 0) return payload;
    if (!verifiedData) return 35;
    if (!nativeStopped || !liveAtStop || !stopAccepted) return 34;
    if (error) return 26;
    __android_log_print(ANDROID_LOG_INFO, "NoraVPNBridge", "LOCAL_OPENVPN_APP_SESSION_STOP_JOIN_PASS");
    return 0;
}

extern "C" JNIEXPORT jint JNICALL Java_nora_bridgeqa_BridgeProbe_probePayload(
    JNIEnv *env, jclass, jobject owner, jstring token) {
    auto nonce = copyText(env, token);
    if (nonce.size() != 32 || env->ExceptionCheck()) return 11;
    auto type = env->GetObjectClass(owner);
    auto bind = env->GetMethodID(type, "bindLocalSocket", "(I)I");
    if (!bind || env->ExceptionCheck()) return 12;
    return nonceExchange(env, owner, bind, nonce);
}
