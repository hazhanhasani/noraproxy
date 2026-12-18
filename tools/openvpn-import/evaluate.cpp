// stdin is the already restricted in-memory profile. No connect, DNS or logging.
#include "../../native-vpn/openvpn3-preflight/offline_profiles.hpp"
#include <iostream>
#include <iterator>

int main(int argc, char **argv) {
    if (argc != 2) return 2;
    try {
        Preflight client;
        api::Config cfg;
        cfg.content.assign(std::istreambuf_iterator<char>(std::cin), std::istreambuf_iterator<char>());
        if (cfg.content.empty() || cfg.content.size() > 65536) return 3;
        cfg.disableClientCert = std::string(argv[1]) == "login";
        cfg.googleDnsFallback = false;
        cfg.connTimeout = 32;
        const auto result = client.eval_config(cfg);
        return (result.error || !result.staticChallenge.empty()) ? 1 : 0;
    } catch (...) { return 4; }
}
