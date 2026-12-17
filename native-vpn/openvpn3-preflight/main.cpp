#include "offline_profiles.hpp"
#include <iostream>

int main() {
    const int result = evaluateSyntheticProfiles();
    if (result == 0) std::cout << "Pinned OpenVPN core linked and passed offline profile evaluation.\n";
    return result;
}
