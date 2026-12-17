// CI-only real OpenVPN 3 client. All network interfaces are inside a private netns.
#include "offline_profiles.hpp"
#include "tun_handoff.hpp"
#include <arpa/inet.h>
#include <atomic>
#include <chrono>
#include <cstring>
#include <fstream>
#include <iostream>
#include <iterator>
#include <sys/socket.h>
#include <thread>

class LocalClient final : public Preflight {
public:
    std::atomic<bool> connected{false}, protected_path_seen{false};
    bool socket_protect(int socket, std::string remote, bool ipv6) override {
        const bool local = socket >= 0 && !ipv6 && remote == "192.0.2.1";
        if (local) protected_path_seen.store(true);
        // No VpnService on Linux. Only permit the dedicated peer inside the private netns.
        return local;
    }
    void event(const api::Event &event) override {
        if (event.name == "CONNECTED") connected.store(true);
    }
};
static bool exchange(const std::string &token) {
    const int fd = ::socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    nora::TunHandoff cleanup(fd);
    if (fd < 0) return false;
    timeval wait{5,0};
    if (::setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &wait, sizeof(wait)) != 0) return false;
    sockaddr_in peer{};
    peer.sin_family = AF_INET;
    peer.sin_port = htons(21543);
    if (::inet_pton(AF_INET, "198.18.96.1", &peer.sin_addr) != 1) return false;
    if (::connect(fd, reinterpret_cast<sockaddr *>(&peer), sizeof(peer)) != 0) return false;
    if (::send(fd, token.data(), token.size(), 0) != static_cast<ssize_t>(token.size())) return false;
    char data[96]{};
    const auto count = ::recv(fd, data, sizeof(data), 0);
    return count > 0 && std::string(data, static_cast<size_t>(count)) == "reply:" + token;
}

int main(int argc, char **argv) {
    if (argc != 3) return 1;
    const auto read = [](const char *path) {
        std::ifstream input(path);
        return std::string(std::istreambuf_iterator<char>{input}, {});
    };
    const std::string dir = argv[1], nonce = argv[2];
    api::Config profile;
    profile.connTimeout = 12;
    profile.content = "client\ndev tun\nproto udp\nremote 192.0.2.1 1194\nremote-cert-tls server\n"
        "data-ciphers AES-256-GCM\ncipher AES-256-GCM\nroute-nopull\n<ca>\n" + read((dir+"/ca.crt").c_str())
        + "\n</ca>\n<cert>\n" + read((dir+"/client.crt").c_str())
        + "\n</cert>\n<key>\n" + read((dir+"/client.key").c_str()) + "\n</key>\n";
    LocalClient client;
    if (client.eval_config(profile).error) return 2;
    std::atomic<bool> done{false};
    std::thread runner([&] {
        try {
            auto result = client.connect();
            if (result.error) {
                std::string msg = result.status + " " + result.message;
                if (msg.find("cert") != std::string::npos || msg.find("PKI") != std::string::npos)
                    std::cerr << "Core stopped: TLS identity setup\n";
                else if (msg.find("tun") != std::string::npos || msg.find("TUN") != std::string::npos)
                    std::cerr << "Core stopped: TUN setup\n";
                else std::cerr << "Core stopped: other setup error\n";
            }
        } catch (...) { std::cerr << "Core stopped: exception\n"; }
        done.store(true);
    });
    using namespace std::chrono_literals;
    const auto deadline = std::chrono::steady_clock::now() + 15s;
    while (!done.load() && !client.connected.load() && std::chrono::steady_clock::now() < deadline)
        std::this_thread::sleep_for(40ms);
    const bool ready = client.connected.load() && client.protected_path_seen.load() && !done.load();
    const bool payload = ready && exchange(nonce);
    if (!done.load()) client.stop();
    runner.join();
    if (!ready) return 3;
    if (!payload) return 4;
    std::cout << "Pinned OpenVPN 3 negotiated mutual TLS and exchanged authenticated fixture data via Linux TUN\n";
    return 0;
}
