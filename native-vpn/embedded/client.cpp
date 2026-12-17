// The Java worker owns the client and makes all calls except asynchronous stop.
#include <jni.h>
#include <mutex>
#include <string>
#include "client/ovpncli.hpp"
// DNS headers expect the host logging hook. Never log profile data.
#define OPENVPN_LOG_NTNL(...) ((void)0)
#include "openvpn/client/dns.hpp"

namespace api = openvpn::ClientAPI;
namespace {
class Client final : public api::OpenVPNClient {
    JNIEnv* env;
    jobject owner;
    jmethodID option, establish, protect, notify;
    bool failed = false;
    bool accepted = false;
    bool valid() {
        if (env->ExceptionCheck()) { env->ExceptionClear(); failed = true; }
        return !failed;
    }
    bool add(int type, const std::string& value, int bits = 0) {
        if (failed || value.size() > 255 || value.find_first_not_of(
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789.:_-") != std::string::npos)
            return !(failed = true);
        auto s = env->NewStringUTF(value.c_str());
        if (!s) { valid(); return false; }
        auto ok = env->CallBooleanMethod(owner, option, type, s, bits);
        env->DeleteLocalRef(s);
        if (!valid() || !ok) failed = true;
        return !failed;
    }
public:
    Client(JNIEnv* e, jobject o): env(e), owner(o) {
        auto cls = env->GetObjectClass(owner);
        option = env->GetMethodID(cls, "option", "(ILjava/lang/String;I)Z");
        establish = env->GetMethodID(cls, "establish", "()I");
        protect = env->GetMethodID(cls, "protect", "(I)Z");
        notify = env->GetMethodID(cls, "status", "(I)V");
    }
    bool ready() { return valid() && option && establish && protect && notify; }
    bool socket_protect(int fd, std::string, bool) override {
        auto ok = env->CallBooleanMethod(owner, protect, fd);
        return valid() && ok;
    }
    bool tun_builder_new() override { return !accepted && add(0, ""); }
    bool tun_builder_set_remote_address(const std::string&, bool) override { return true; }
    bool tun_builder_set_session_name(const std::string&) override { return true; }
    bool tun_builder_set_route_metric_default(int) override { return true; }
    bool tun_builder_set_mtu(int mtu) override { return add(1, "", mtu); }
    bool tun_builder_add_address(const std::string& ip,int bits,const std::string&,bool,bool) override { return add(2,ip,bits); }
    bool tun_builder_add_route(const std::string& ip,int bits,int,bool) override { return add(3,ip,bits); }
    bool tun_builder_exclude_route(const std::string& ip,int bits,int,bool) override { return add(4,ip,bits); }
    bool tun_builder_reroute_gw(bool v4,bool v6,unsigned int) override {
        return (!v4 || add(3,"0.0.0.0")) && (!v6 || add(3,"::"));
    }
    bool tun_builder_add_dns_server(const std::string& ip,bool) override { return add(5,ip); }
    bool tun_builder_add_search_domain(const std::string& domain) override { return add(6,domain); }
    bool tun_builder_add_dns_options(const openvpn::DnsOptions& dns) override {
        for (auto& d : dns.search_domains) if (!add(6,d.to_string())) return false;
        for (auto& pair : dns.servers) {
            auto& s = pair.second;
            if (!s.domains.empty() || !s.sni.empty() || s.transport != openvpn::DnsServer::Transport::Unset ||
                s.dnssec != openvpn::DnsServer::Security::Unset) { failed = true; return false; }
            for (auto& addr : s.addresses) {
                if (addr.port && addr.port != 53) { failed = true; return false; }
                if (!add(5,addr.address.to_string())) return false;
            }
        }
        return true;
    }
    bool tun_builder_persist() override { return false; }
    int tun_builder_establish() override {
        if (failed || accepted) return -1;
        int fd = env->CallIntMethod(owner, establish);
        if (!valid() || fd < 0) return -1;
        accepted = true;
        return fd;
    }
    void event(const api::Event& ev) override {
        int state = 0;
        if (ev.name == "CONNECTED" && accepted) state = 1;
        else if (ev.name == "AUTH_FAILED") state = 2;
        else if (ev.name == "CERT_VERIFY_FAIL" || ev.name == "TLS_ERROR") state = 3;
        else if (ev.name == "RECONNECTING" || ev.name == "DISCONNECTED") state = 4;
        if (state) { env->CallVoidMethod(owner, notify, state); valid(); }
    }
    void log(const api::LogInfo&) override {}
    bool pause_on_connection_timeout() override { return false; }
    void acc_event(const api::AppCustomControlMessageEvent&) override {}
    void external_pki_cert_request(api::ExternalPKICertRequest& r) override { r.error = true; }
    void external_pki_sign_request(api::ExternalPKISignRequest& r) override { r.error = true; }
};
std::mutex lock;
Client* running = nullptr;
jlong current = 0;
std::string bytes(JNIEnv* e, jbyteArray a) {
    int size = e->GetArrayLength(a);
    if (size < 0 || size > 65536) throw std::length_error("profile");
    std::string result(size, 0);
    if (size) e->GetByteArrayRegion(a,0,size,reinterpret_cast<jbyte*>(result.data()));
    return result;
}
}
extern "C" JNIEXPORT jint JNICALL Java_com_v2ray_ang_ui_main_OpenEngine_runCore(
    JNIEnv* e,jobject owner,jlong id,jbyteArray data,jbyteArray user,jbyteArray pass) {
    try {
        Client client(e,owner);
        if (!client.ready()) return 1;
        api::Config profile;
        profile.content = bytes(e,data);
        profile.connTimeout = 25;
        profile.disableClientCert = profile.content.find("<cert>") == std::string::npos;
        auto config = client.eval_config(profile);
        if (config.error) return 1;
        if (e->GetArrayLength(user)) {
            api::ProvideCreds creds;
            creds.username = bytes(e,user);
            creds.password = bytes(e,pass);
            if (client.provide_creds(creds).error) return 2;
        } else if (!config.autologin) return 2;
        {
            std::lock_guard<std::mutex> guard(lock);
            if (running) return 1;
            running = &client; current = id;
        }
        int result = 1;
        try { result = client.connect().error ? 1 : 0; } catch (...) {}
        std::lock_guard<std::mutex> guard(lock);
        running = nullptr; current = 0;
        return result;
    } catch (...) { return 1; }
}
extern "C" JNIEXPORT void JNICALL Java_com_v2ray_ang_ui_main_OpenEngine_stopCore(
    JNIEnv*,jobject,jlong id) {
    std::lock_guard<std::mutex> guard(lock);
    if (running && current == id) { try { running->stop(); } catch (...) {} }
}
