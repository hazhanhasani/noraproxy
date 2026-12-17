// CI-only host proof. No JNI entry point, TLS server, socket creation, or tunnel operation.
#include "client/ovpncli.hpp"

#include <iostream>

namespace api = openvpn::ClientAPI;

class Preflight final : public api::OpenVPNClient {
public:
    void event(const api::Event &) override {}
    void log(const api::LogInfo &) override {}
};

int main() {
    Preflight core;
    api::Config profile;
    // The address is reserved for documentation. eval_config never connects.
    profile.content = "client\ndev tun\nproto udp\nremote 192.0.2.21 1194\nremote-cert-tls server\n";
    auto accepted = core.eval_config(profile);
    if (accepted.error) return 1;

    profile.content = "client\ndev tap\nproto udp\nremote 192.0.2.21 1194\n";
    auto rejected = core.eval_config(profile);
    if (!rejected.error) return 2;

    std::cout << "Pinned OpenVPN core linked and passed offline profile evaluation.\n";
}
