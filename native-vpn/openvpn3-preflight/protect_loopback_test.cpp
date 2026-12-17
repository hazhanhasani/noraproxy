// CI-only actual OpenVPN start/stop, using a local UDP peer and an intentionally denied socket.
#include "offline_profiles.hpp"
#include "tun_handoff.hpp"

#include <arpa/inet.h>
#include <atomic>
#include <chrono>
#include <fstream>
#include <iterator>
#include <poll.h>
#include <sys/socket.h>
#include <thread>

class DeniedProtection final : public Preflight {
public:
    std::atomic<bool> observed{false};
    bool socket_protect(int socket, std::string remote, bool ipv6) override {
        if (socket >= 0 && remote == "127.0.0.1" && !ipv6) {
            observed.store(true, std::memory_order_release);
        }
        // Never allow an unprotected socket. This fixture has no Android VpnService.
        return false;
    }
};

int main(int argc, char **argv) {
    if (argc != 2) return 1;
    const int fd = ::socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (fd < 0) return 2;
    nora::TunHandoff cleanup(fd);
    sockaddr_in peer{};
    peer.sin_family = AF_INET;
    peer.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (::bind(fd, reinterpret_cast<sockaddr *>(&peer), sizeof(peer)) != 0) return 3;
    socklen_t address_size = sizeof(peer);
    if (::getsockname(fd, reinterpret_cast<sockaddr *>(&peer), &address_size) != 0) return 4;

    std::ifstream cert_file(argv[1]);
    const std::string ca(std::istreambuf_iterator<char>{cert_file}, {});
    if (ca.find("BEGIN CERTIFICATE") == std::string::npos) return 5;
    api::Config profile;
    profile.connTimeout = 5;
    profile.content = "client\ndev tun\nproto udp\nremote 127.0.0.1 " +
        std::to_string(ntohs(peer.sin_port)) + "\nremote-cert-tls server\n<ca>\n" + ca + "\n</ca>\n";
    DeniedProtection client;
    if (client.eval_config(profile).error) return 6;

    std::atomic<bool> done{false};
    std::thread runner([&] {
        try { (void)client.connect(); } catch (...) {}
        done.store(true, std::memory_order_release);
    });

    using namespace std::chrono_literals;
    const auto deadline = std::chrono::steady_clock::now() + 8s;
    while (!done.load(std::memory_order_acquire) && !client.observed.load(std::memory_order_acquire)
           && std::chrono::steady_clock::now() < deadline) {
        std::this_thread::sleep_for(20ms);
    }
    if (!done.load(std::memory_order_acquire)) client.stop();
    runner.join();

    pollfd check{fd, POLLIN, 0};
    if (!client.observed.load(std::memory_order_acquire)) return 7;
    // Not even the first TLS control datagram may reach the local peer.
    if (::poll(&check, 1, 200) != 0) return 8;
    return 0;
}
