// CI-only actual Android VpnService boundary. No socket connect/send or DNS.
#include "../offline_profiles.hpp"
#include "../tun_handoff.hpp"
#include <jni.h>
#include <cerrno>
#include <fcntl.h>
#include <sys/socket.h>

class ServiceClient final : public Preflight {
    JNIEnv *env_;
    jobject service_;
    jmethodID method_;
    jlong token_;
public:
    ServiceClient(JNIEnv *env, jobject service, jmethodID method, jlong token)
        : env_(env), service_(service), method_(method), token_(token) {}
    bool socket_protect(int socket, std::string, bool ipv6) override {
        if (socket < 0 || ipv6 || env_->ExceptionCheck()) return false;
        const auto result = env_->CallBooleanMethod(service_, method_, static_cast<jint>(socket), token_);
        return !env_->ExceptionCheck() && result == JNI_TRUE;
    }
};

extern "C" JNIEXPORT jint JNICALL
Java_nora_bridgeqa_BridgeProbe_verifyBoundary(JNIEnv *env, jclass, jobject service, jlong token, jint detachedFd) {
    try {
        {
            nora::TunHandoff tun(detachedFd);
            if (detachedFd < 0 || ::fcntl(detachedFd, F_GETFD) < 0) return 1;
            const int udp = ::socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
            nora::TunHandoff socketGuard(udp);
            if (udp < 0) return 2;
            jclass type = env->GetObjectClass(service);
            if (!type || env->ExceptionCheck()) return 3;
            jmethodID method = env->GetMethodID(type, "protectForProbe", "(IJ)Z");
            env->DeleteLocalRef(type);
            if (!method || env->ExceptionCheck()) return 4;
            ServiceClient wrong(env, service, method, 0);
            ServiceClient current(env, service, method, token);
            // Virtual OpenVPN client callbacks; no attempt to connect to a server.
            const auto probe = [udp](api::OpenVPNClient &client) {
                return client.socket_protect(udp, "127.0.0.1", false);
            };
            if (probe(wrong) || !probe(current)) return 5;
            if (evaluateSyntheticProfiles() != 0) return 6;
        }
        if (::fcntl(detachedFd, F_GETFD) != -1 || errno != EBADF) return 7;
        return 0;
    } catch (...) { return -1; }
}
