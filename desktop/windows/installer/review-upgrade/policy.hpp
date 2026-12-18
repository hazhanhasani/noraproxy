#pragma once
#include <array>
#include <optional>
#include <string>
#include <string_view>

namespace nora {
using Version = std::array<unsigned, 3>;
inline std::optional<Version> ParseVersion(std::wstring_view text) {
    Version version{};
    for (unsigned i = 0; i != version.size(); ++i) {
        const auto end = text.find(L'.');
        if ((i != 2) != (end != std::wstring_view::npos)) return {};
        const auto part = text.substr(0, end);
        if (part.empty() || part.size() > 5 || (part.size() > 1 && part.front() == L'0')) return {};
        for (const auto digit : part) {
            if (digit < L'0' || digit > L'9') return {};
            version[i] = version[i] * 10 + static_cast<unsigned>(digit - L'0');
        }
        if (version[i] > 65535) return {};
        if (i != 2) text.remove_prefix(end + 1);
    }
    return version;
}
inline bool StrictlyNewer(std::wstring_view oldVersion, std::wstring_view nextVersion) {
    const auto old = ParseVersion(oldVersion), next = ParseVersion(nextVersion);
    return old && next && *next > *old;
}
inline bool LegacyTerminalAce(unsigned mask, bool inherited, bool inheritOnly) {
    // Measured default Windows HKLM Uninstall registration grants, not an authorization whitelist.
    return inherited && (inheritOnly ? mask == 0xc0010000U : mask == 0x0003001fU);
}
inline std::wstring Lower(std::wstring_view s) {
    std::wstring v(s);
    for (auto& ch : v) if (ch >= L'A' && ch <= L'Z') ch += L'a' - L'A';
    return v;
}
inline bool OwnedPath(std::wstring_view path) {
    const auto lower = Lower(path);
    if ((!lower.starts_with(L"desktop\\") && !lower.starts_with(L"tunnelruntime\\"))
        || lower == L"tunnelruntime\\unins000.dat" || lower == L"tunnelruntime\\unins000.exe") return false;
    while (true) {
        const auto end = path.find(L'\\');
        const auto part = path.substr(0, end);
        if (part.empty() || part.size() > 100 || part.front() == L'.' || part.back() == L'.'
            || part.front() == L' ' || part.back() == L' ') return false;
        for (const auto ch : part)
            if (!((ch >= L'a' && ch <= L'z') || (ch >= L'A' && ch <= L'Z') ||
                  (ch >= L'0' && ch <= L'9') || ch == L'.' || ch == L'-' || ch == L'_' || ch == L' '))
                return false;
        const auto base = Lower(part.substr(0, part.find(L'.')));
        if (base == L"con" || base == L"prn" || base == L"aux" || base == L"nul" ||
            (base.size() == 4 && (base.starts_with(L"com") || base.starts_with(L"lpt")) &&
             base.back() >= L'0' && base.back() <= L'9')) return false;
        if (end == std::wstring_view::npos) return true;
        path.remove_prefix(end + 1);
    }
}
}
