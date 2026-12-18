#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <aclapi.h>
#include <sddl.h>
#include <bcrypt.h>
#include <shlobj.h>
#include <algorithm>
#include <cstdint>
#include <utility>
#include <filesystem>
#include <map>
#include <memory>
#include <set>
#include <stdexcept>
#include <vector>
#include "policy.hpp"

// Generated only from a reviewed, exact previous installer payload in a private staging directory.
#include "review-ownership.generated.hpp"

namespace {
namespace fs = std::filesystem;
constexpr std::wstring_view uninstallKey =
    L"SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}_is1";
constexpr std::wstring_view uninstallName = L"TunnelRuntime\\unins000.exe";
constexpr std::wstring_view uninstallData = L"TunnelRuntime\\unins000.dat";
constexpr DWORD fsWrite = FILE_WRITE_DATA | FILE_APPEND_DATA | FILE_WRITE_ATTRIBUTES | FILE_WRITE_EA |
    FILE_DELETE_CHILD | DELETE | WRITE_DAC | WRITE_OWNER | GENERIC_WRITE | GENERIC_ALL | MAXIMUM_ALLOWED;
int stage = 10;
constexpr DWORD regWrite = KEY_SET_VALUE | KEY_CREATE_SUB_KEY | KEY_CREATE_LINK |
    DELETE | WRITE_DAC | WRITE_OWNER | GENERIC_WRITE | GENERIC_ALL | MAXIMUM_ALLOWED;

void Require(bool condition) {
    if (!condition) throw std::runtime_error("Previous review installation not authenticated");
}

struct CloseHandleScope {
    HANDLE value;
    explicit CloseHandleScope(HANDLE handle) : value(handle) {}
    CloseHandleScope(const CloseHandleScope&) = delete;
    CloseHandleScope& operator=(const CloseHandleScope&) = delete;
    ~CloseHandleScope() { if (value != INVALID_HANDLE_VALUE) CloseHandle(value); }
};
struct CloseKeyScope {
    HKEY value{};
    ~CloseKeyScope() { if (value) RegCloseKey(value); }
};
struct CloseAlgorithm {
    BCRYPT_ALG_HANDLE value{};
    ~CloseAlgorithm() { if (value) BCryptCloseAlgorithmProvider(value, 0); }
};
struct CloseHash {
    BCRYPT_HASH_HANDLE value{};
    ~CloseHash() { if (value) BCryptDestroyHash(value); }
};
struct FreeLocal {
    void operator()(void* ptr) const { if (ptr) LocalFree(ptr); }
};
struct FreeCom {
    void operator()(void* ptr) const { if (ptr) CoTaskMemFree(ptr); }
};

bool Trusted(PSID sid) {
    if (!sid || !IsValidSid(sid)) return false;
    if (IsWellKnownSid(sid, WinLocalSystemSid) || IsWellKnownSid(sid, WinBuiltinAdministratorsSid)) return true;
    LPWSTR text{};
    if (!ConvertSidToStringSidW(sid, &text)) return false;
    std::unique_ptr<void, FreeLocal> owner(text);
    return std::wstring_view(text) == L"S-1-5-80-956008885-3418522649-1831038044-1853292631-2271478464";
}

void CheckDacl(PACL acl, DWORD write, int layoutStage, int grantStage) {
    if (layoutStage) stage = layoutStage;
    Require(acl && IsValidAcl(acl));
    for (DWORD i = 0; i != acl->AceCount; ++i) {
        if (layoutStage) stage = layoutStage;
        void* rawAce{};
        Require(GetAce(acl, i, &rawAce) != FALSE);
        const auto ace = static_cast<ACE_HEADER*>(rawAce);
        if ((ace->AceFlags & INHERIT_ONLY_ACE) || ace->AceType == ACCESS_DENIED_ACE_TYPE) continue;
        // Unexpected conditional/object grants fail closed instead of being silently ignored.
        Require(ace->AceType == ACCESS_ALLOWED_ACE_TYPE);
        const auto allowed = static_cast<ACCESS_ALLOWED_ACE*>(rawAce);
        if (grantStage) stage = grantStage;
        Require((allowed->Mask & write) == 0 || Trusted(const_cast<DWORD*>(&allowed->SidStart)));
    }
}

void ProtectedHandle(HANDLE handle, SE_OBJECT_TYPE type, DWORD write) {
    PSID own{};
    PACL acl{};
    PSECURITY_DESCRIPTOR raw{};
    const auto status = GetSecurityInfo(handle, type, OWNER_SECURITY_INFORMATION | DACL_SECURITY_INFORMATION,
        &own, nullptr, &acl, nullptr, &raw);
    std::unique_ptr<void, FreeLocal> descriptor(raw);
    Require(status == ERROR_SUCCESS && Trusted(own));
    CheckDacl(acl, write, 0, 0);
}

void ProtectedRegistryKey(HKEY key) {
    // RegGetKeySecurity is the registry-native accessor; it never reopens a registry name.
    stage = 127;
    constexpr auto sections = OWNER_SECURITY_INFORMATION | DACL_SECURITY_INFORMATION;
    DWORD size{};
    Require(RegGetKeySecurity(key, sections, nullptr, &size) == ERROR_INSUFFICIENT_BUFFER
        && size > 0 && size <= 65536);
    std::vector<BYTE> buffer(size);
    auto descriptor = static_cast<PSECURITY_DESCRIPTOR>(buffer.data());
    Require(RegGetKeySecurity(key, sections, descriptor, &size) == ERROR_SUCCESS);
    PSID owner{};
    BOOL defaulted{}, present{};
    PACL dacl{};
    stage = 128;
    Require(GetSecurityDescriptorOwner(descriptor, &owner, &defaulted) && Trusted(owner));
    Require(GetSecurityDescriptorDacl(descriptor, &present, &dacl, &defaulted) && present);
    CheckDacl(dacl, regWrite, 129, 130);
}

std::wstring HashFile(HANDLE handle) {
    CloseAlgorithm algorithm;
    Require(BCryptOpenAlgorithmProvider(&algorithm.value, BCRYPT_SHA256_ALGORITHM, nullptr, 0) >= 0);
    DWORD length{}, bytes{};
    Require(BCryptGetProperty(algorithm.value, BCRYPT_OBJECT_LENGTH, reinterpret_cast<PUCHAR>(&length),
                             sizeof(length), &bytes, 0) >= 0);
    Require(bytes == sizeof(length) && length > 0 && length < 65536);
    std::vector<UCHAR> hashState(length), buffer(64 * 1024);
    CloseHash hash;
    Require(BCryptCreateHash(algorithm.value, &hash.value, hashState.data(), length, nullptr, 0, 0) >= 0);
    std::uint64_t total = 0;
    do {
        Require(ReadFile(handle, buffer.data(), static_cast<DWORD>(buffer.size()), &bytes, nullptr) != FALSE);
        total += bytes;
        Require(total <= 512ULL * 1024 * 1024);
        Require(BCryptHashData(hash.value, buffer.data(), bytes, 0) >= 0);
    } while (bytes);
    UCHAR digest[32]{};
    Require(total && BCryptFinishHash(hash.value, digest, sizeof(digest), 0) >= 0);
    constexpr wchar_t hex[] = L"0123456789abcdef";
    std::wstring text;
    for (const auto b : digest) { text += hex[b >> 4]; text += hex[b & 15]; }
    return text;
}

CloseHandleScope OpenProtected(const fs::path& path, bool directory, bool readContent = false) {
    CloseHandleScope owned{CreateFileW(path.c_str(),
        READ_CONTROL | FILE_READ_ATTRIBUTES | (readContent ? GENERIC_READ : 0),
        FILE_SHARE_READ, nullptr, OPEN_EXISTING,
        FILE_FLAG_OPEN_REPARSE_POINT | (directory ? FILE_FLAG_BACKUP_SEMANTICS : 0), nullptr)};
    Require(owned.value != INVALID_HANDLE_VALUE);
    BY_HANDLE_FILE_INFORMATION info{};
    Require(GetFileInformationByHandle(owned.value, &info) != FALSE);
    Require((info.dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT) == 0 &&
        static_cast<bool>(info.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) == directory);
    // Never let an installed hardlink redirect an authorized write to another name.
    Require(directory || info.nNumberOfLinks == 1);
    ProtectedHandle(owned.value, SE_FILE_OBJECT, fsWrite);
    return CloseHandleScope{std::exchange(owned.value, INVALID_HANDLE_VALUE)};
}

std::wstring ReadRegistryString(HKEY key, const wchar_t* name) {
    wchar_t result[1024]{};
    DWORD type{}, bytes = sizeof(result);
    Require(RegQueryValueExW(key, name, nullptr, &type, reinterpret_cast<BYTE*>(result), &bytes) == ERROR_SUCCESS
        && type == REG_SZ && bytes >= sizeof(wchar_t) && bytes <= sizeof(result)
        && bytes % sizeof(wchar_t) == 0 && result[bytes / sizeof(wchar_t) - 1] == L'\0');
    std::wstring value(result, bytes / sizeof(wchar_t) - 1);
    Require(value.find(L'\0') == std::wstring::npos);
    return value;
}

void CheckUninstallRegistration(const fs::path& root) {
    CloseKeyScope reg;
    stage = 120;
    Require(RegOpenKeyExW(HKEY_LOCAL_MACHINE, uninstallKey.data(), REG_OPTION_OPEN_LINK,
        KEY_QUERY_VALUE | READ_CONTROL | KEY_WOW64_64KEY, &reg.value) == ERROR_SUCCESS);
    stage = 121;
    ProtectedRegistryKey(reg.value);
    const auto runtime = (root / L"TunnelRuntime").wstring();
    const auto uninstaller = L"\"" + (root / uninstallName).wstring() + L"\"";
    stage = 122;
    const auto installLocation = nora::Lower(ReadRegistryString(reg.value, L"InstallLocation"));
    Require(installLocation == nora::Lower(runtime) || installLocation == nora::Lower(runtime + L"\\"));
    stage = 123;
    Require(nora::Lower(ReadRegistryString(reg.value, L"UninstallString")) == nora::Lower(uninstaller));
    stage = 124;
    Require(ReadRegistryString(reg.value, L"Publisher") == L"NoraProxy");
    stage = 125;
    Require(ReadRegistryString(reg.value, L"DisplayVersion") == nora::kPreviousReviewVersion);
    stage = 126;
    Require(ReadRegistryString(reg.value, L"DisplayName").starts_with(L"NoraProxy with Xray (Review)"));
}

void Walk(const fs::path& current, const fs::path& relative,
          const std::set<std::wstring>& directories, std::map<std::wstring, std::wstring>& expected) {
    const auto parent = OpenProtected(current, true);
    for (const auto& item : fs::directory_iterator(current)) {
        const auto name = relative / item.path().filename();
        const auto key = nora::Lower(name.wstring());
        if (directories.contains(key)) {
            Walk(item.path(), name, directories, expected);
        } else {
            const auto planned = expected.find(key);
            Require(planned != expected.end());
            const bool needsHash = !planned->second.empty();
            const auto file = OpenProtected(item.path(), false, needsHash);
            if (needsHash) Require(HashFile(file.value) == planned->second);
            expected.erase(planned);
        }
    }
}

void Verify(const wchar_t* requestedRoot, const wchar_t* priorVersion, const wchar_t* candidateVersion) {
    Require(std::wstring_view(priorVersion) == nora::kPreviousReviewVersion);
    Require(nora::StrictlyNewer(nora::kPreviousReviewVersion, candidateVersion)
        && std::wstring_view(candidateVersion) == nora::kNextReviewVersion);
    SYSTEM_INFO machine{};
    GetNativeSystemInfo(&machine);
    Require(machine.wProcessorArchitecture == PROCESSOR_ARCHITECTURE_AMD64);
    PWSTR systemProgramFiles{};
    Require(SUCCEEDED(SHGetKnownFolderPath(FOLDERID_ProgramFilesX64, KF_FLAG_DEFAULT_PATH, nullptr,
        &systemProgramFiles)) && systemProgramFiles);
    const std::unique_ptr<void, FreeCom> knownDirectory(systemProgramFiles);
    const fs::path programFiles(systemProgramFiles);
    const fs::path root = programFiles / L"NoraProxy";
    Require(nora::Lower(requestedRoot) == nora::Lower(root.wstring()));
    stage = 11;
    const auto protectedProgramFiles = OpenProtected(programFiles, true);

    stage = 12;
    CheckUninstallRegistration(root);
    stage = 13;
    std::set<std::wstring> directories{L"desktop", L"tunnelruntime"};
    std::map<std::wstring, std::wstring> expected{{nora::Lower(uninstallName), L""}, {nora::Lower(uninstallData), L""}};
    for (const auto& [relative, digest] : nora::kPreviousReviewFiles) {
        Require(nora::OwnedPath(relative));
        const auto key = nora::Lower(relative);
        const auto hash = std::wstring_view(digest);
        Require(hash.size() == 64 && hash.find_first_not_of(L"0123456789abcdef") == std::wstring_view::npos);
        Require(expected.emplace(key, hash).second);
        for (auto parent = fs::path(key).parent_path(); !parent.empty(); parent = parent.parent_path())
            directories.insert(parent.wstring());
    }
    Require(expected.contains(L"desktop\\noraproxy.exe")
        && expected.contains(L"tunnelruntime\\noraproxy.tunnelbroker.exe")
        && expected.contains(L"tunnelruntime\\nora-xray-helper.exe")
        && expected.contains(L"tunnelruntime\\wintun.dll"));
    stage = 14;
    Walk(root, {}, directories, expected);
    Require(expected.empty());
}
}

int wmain(int argc, wchar_t** argv) {
    if (argc != 4) return 2;
    try {
        Verify(argv[1], argv[2], argv[3]);
        return 0;
    } catch (...) {
        // Never send installed paths, payload contents, or profile data to the installer log.
        return stage;
    }
}
