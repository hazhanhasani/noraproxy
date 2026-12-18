// Android OpenVPN 3 client. Only the worker entering runNative calls Java.
// No user-supplied path, log message, address or credential crosses a process boundary.
#include <jni.h>
#include <atomic>
#include <mutex>
#include <string>
#include <client/ovpncli.hpp>
#include <openvpn/log/lognull.hpp>
#include <openvpn/client/dns.hpp>

namespace {
namespace api = openvpn::ClientAPI;
enum State : jint { Waiting = 0, Linked = 1, Receiving = 2, Lost = -1,
                    Auth = -2, Tls = -3, Invalid = -4, Permission = -5, Timeout = -6,
                    Profile = -7, TunDns = -8, TunRoute = -9, TunEstablish = -10 };

bool copyBytes(JNIEnv *env, jbyteArray input, std::string &out) {
    if (!input) return false;
    const auto len = env->GetArrayLength(input);
    if (len < 0 || len > 65536) return false;
    out.resize(len);
    if (len) env->GetByteArrayRegion(input, 0, len, reinterpret_cast<jbyte *>(out.data()));
    return !env->ExceptionCheck() && out.find('\0') == std::string::npos;
}

class Client final : public api::OpenVPNClient {
    JNIEnv *env;
    jobject owner;
    jmethodID protect, option, establish;
    bool ownsTun = false;
    std::atomic<int> tunDiagnostic{Waiting};
    static State category(int kind) {
        if (kind >= 1 && kind <= 3) return TunRoute;
        if (kind == 4 || kind == 5 || kind == 7) return TunDns;
        return TunEstablish;
    }
    bool allowed() {
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            state = Invalid;
            return false;
        }
        return !cancelled && state >= Waiting;
    }
    bool add(int kind, const std::string &value = {}, int bits = 0) {
        if (!allowed()) return false;
        if (value.size() > 254 || value.find_first_not_of(
            "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ-.:") != std::string::npos) {
            tunDiagnostic = category(kind);
            return false;
        }
        jstring text = env->NewStringUTF(value.c_str());
        if (!text) return false;
        auto ok = env->CallBooleanMethod(owner, option, kind, text, bits);
        env->DeleteLocalRef(text);
        if (!allowed()) return false;
        if (ok != JNI_TRUE) tunDiagnostic = category(kind);
        return ok == JNI_TRUE;
    }
public:
    std::atomic<int> state{Waiting};
    std::atomic<bool> cancelled{false};

    Client(JNIEnv *e, jobject obj, jclass type) : env(e), owner(obj) {
        protect = env->GetMethodID(type, "protectSocket", "(I)Z");
        option = protect ? env->GetMethodID(type, "addOption", "(ILjava/lang/String;I)Z") : nullptr;
        establish = option ? env->GetMethodID(type, "establishTun", "()I") : nullptr;
    }
    bool valid() const { return establish != nullptr; }
    int terminalError() const {
        const int diagnostic = tunDiagnostic.load();
        return diagnostic < Waiting ? diagnostic : Invalid;
    }
    void log(const api::LogInfo &) override {}
    void acc_event(const api::AppCustomControlMessageEvent &) override {}
    void external_pki_cert_request(api::ExternalPKICertRequest &r) override { r.error = true; }
    void external_pki_sign_request(api::ExternalPKISignRequest &r) override { r.error = true; }
    bool pause_on_connection_timeout() override { return false; }
    void event(const api::Event &e) override {
        if (cancelled || state < Waiting) return;
        if (e.name == "AUTH_FAILED" || e.name == "DYNAMIC_CHALLENGE") state = Auth;
        else if (e.name == "CERT_VERIFY_FAIL" || e.name == "TLS_ERROR" ||
                 e.name == "TLS_ALERT" || e.name == "TLS_VERSION_MIN") state = Tls;
        else if (e.name == "CONNECTION_TIMEOUT") state = Timeout;
        else if (e.name == "CONNECTED" && ownsTun) state = Linked;
        else if (e.name == "RECONNECTING" && ownsTun) state = Lost;
        else if (e.fatal || e.name == "DISCONNECTED") {
            const int diagnostic = tunDiagnostic.load();
            state = diagnostic < Waiting ? diagnostic : Lost;
        }
    }
    // A stop between eval_config and connect_setup can precede the core's
    // thread-safe stop window. Observe it again after setup and on each tick.
    void connect_run() override {
        if (cancelled) stop();
        api::OpenVPNClient::connect_run();
    }
    void clock_tick() override {
        if (cancelled || state < Waiting) stop();
    }
    bool socket_protect(int fd, std::string, bool) override {
        if (fd < 0 || !allowed()) return false;
        auto ok = env->CallBooleanMethod(owner, protect, fd);
        if (!allowed() || ok != JNI_TRUE) { state = Permission; return false; }
        return true;
    }
    bool tun_builder_new() override {
        if (ownsTun) return false;
        tunDiagnostic = Waiting;
        return add(0);
    }
    bool tun_builder_set_layer(int layer) override {
        if (layer == 3) return true;
        tunDiagnostic = TunRoute;
        return false;
    }
    bool tun_builder_set_remote_address(const std::string &, bool) override { return true; }
    bool tun_builder_set_session_name(const std::string &) override { return true; }
    bool tun_builder_add_address(const std::string &ip, int bits, const std::string &, bool, bool) override {
        return add(1, ip, bits);
    }
    bool tun_builder_add_route(const std::string &ip, int bits, int, bool) override { return add(2, ip, bits); }
    bool tun_builder_exclude_route(const std::string &ip, int bits, int, bool) override { return add(3, ip, bits); }
    bool tun_builder_reroute_gw(bool ipv4, bool ipv6, unsigned int) override {
        return (!ipv4 || add(2, "0.0.0.0", 0)) && (!ipv6 || add(2, "::", 0));
    }
    bool tun_builder_add_dns_server(const std::string &ip, bool) override { return add(4, ip); }
    bool tun_builder_add_search_domain(const std::string &domain) override { return add(5, domain); }
    bool tun_builder_set_adapter_domain_suffix(const std::string &domain) override { return add(5, domain); }
    bool tun_builder_set_mtu(int mtu) override { return add(6, "", mtu); }
    bool tun_builder_add_dns_options(const openvpn::DnsOptions &dns) override {
        using Server = openvpn::DnsServer;
        if (!add(7)) return false;
        for (const auto &entry : dns.servers) {
            const auto &s = entry.second;
            if (!s.domains.empty() || !s.sni.empty() || s.dnssec == Server::Security::Yes ||
                (s.transport != Server::Transport::Unset && s.transport != Server::Transport::Plain)) {
                tunDiagnostic = TunDns;
                return false;
            }
            for (const auto &ip : s.addresses) {
                if (ip.port && ip.port != 53) { tunDiagnostic = TunDns; return false; }
                if (!add(4, ip.address.to_string())) return false;
            }
        }
        for (const auto &d : dns.search_domains) if (!add(5, d.domain)) return false;
        return true;
    }
    bool tun_builder_persist() override { return false; }
    int tun_builder_establish() override {
        if (ownsTun || !allowed()) return -1;
        const int fd = env->CallIntMethod(owner, establish);
        if (env->ExceptionCheck() || fd < 0) {
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                state = TunEstablish;
            } else if (fd == TunDns || fd == TunRoute || fd == TunEstablish) {
                state = fd;
            } else {
                state = TunEstablish;
            }
            return -1;
        }
        tunDiagnostic = Waiting;
        ownsTun = true;
        return fd; // The OpenVPN core now owns this descriptor, including on cancellation.
    }
};

// The service already excludes other VPNs. Also serialize access to the
// native lifetime, and ignore late status or stop calls for previous runs.
std::mutex gate;
Client *active = nullptr;
jlong current = 0;
struct Registration {
    ~Registration() {
        std::lock_guard<std::mutex> lock(gate);
        active = nullptr;
        current = 0;
    }
};
}

extern "C" JNIEXPORT jint JNICALL Java_com_v2ray_ang_ui_main_OpenCore_runNative(
    JNIEnv *env, jobject owner, jlong id, jbyteArray profile, jbyteArray user,
    jbyteArray password, jboolean certificate, jbyteArray keyPassword) {
    try {
        jclass type = env->GetObjectClass(owner);
        if (!type || id <= 0) return Invalid;
        Client client(env, owner, type);
        if (!client.valid()) return Invalid;
        api::Config cfg;
        api::ProvideCreds creds;
        if (!copyBytes(env, profile, cfg.content) || cfg.content.empty() ||
            !copyBytes(env, user, creds.username) || !copyBytes(env, password, creds.password) ||
            !copyBytes(env, keyPassword, cfg.privateKeyPassword)) return Invalid;
        cfg.connTimeout = 32;
        cfg.clockTickMS = 500;
        cfg.disableClientCert = certificate != JNI_TRUE;
        cfg.retryOnAuthFailed = false;
        cfg.googleDnsFallback = false;
        cfg.tunPersist = false;
        cfg.enableRouteEmulation = false;
        const auto eval = client.eval_config(cfg);
        if (eval.error || (eval.privateKeyPasswordRequired && cfg.privateKeyPassword.empty()) || !eval.staticChallenge.empty()) return Profile;
        if (!creds.username.empty() || !eval.autologin) {
            if (creds.username.empty() || creds.password.empty() || client.provide_creds(creds).error) return Auth;
        }
        {
            std::lock_guard<std::mutex> lock(gate);
            if (active) return Invalid;
            active = &client;
            current = id;
        }
        Registration registration;
        const auto result = client.connect();
        if (client.cancelled) return 0;
        const int finalState = client.state;
        return finalState < 0 ? finalState : (result.error ? client.terminalError() : Lost);
    } catch (...) { return Invalid; }
}

extern "C" JNIEXPORT jint JNICALL Java_com_v2ray_ang_ui_main_OpenCore_statusNative(
    JNIEnv *, jobject, jlong id) {
    try {
        std::lock_guard<std::mutex> lock(gate);
        if (!active || id != current) return Waiting;
        const int state = active->state;
        if (state == Linked && active->tun_stats().bytesIn > 0) return Receiving;
        return state;
    } catch (...) { return Invalid; }
}

extern "C" JNIEXPORT void JNICALL Java_com_v2ray_ang_ui_main_OpenCore_stopNative(
    JNIEnv *, jobject, jlong id) {
    try {
        std::lock_guard<std::mutex> lock(gate);
        if (active && id == current && !active->cancelled.exchange(true)) active->stop();
    } catch (...) { /* The core tick will observe cancellation. */ }
}
