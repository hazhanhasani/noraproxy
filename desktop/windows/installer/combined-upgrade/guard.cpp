#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <tlhelp32.h>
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
static_assert(nora::kCorroboratedPublicCombined, "Use only the pinned independent hosted capture");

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
    if (!condition) throw std::runtime_error("Previous public combined installation not authenticated");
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

struct RegistryAcl {
    // An empty replacement means that no migration is needed. The old descriptor is not written back.
    std::vector<BYTE> replacement;
    bool protectedInheritance{};
};

RegistryAcl InspectRegistryAcl(HKEY key) {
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
    SECURITY_DESCRIPTOR_CONTROL control{};
    DWORD revision{};
    stage = 128;
    Require(GetSecurityDescriptorOwner(descriptor, &owner, &defaulted) && Trusted(owner));
    Require(GetSecurityDescriptorDacl(descriptor, &present, &dacl, &defaulted) && present && dacl && IsValidAcl(dacl));
    Require(GetSecurityDescriptorControl(descriptor, &control, &revision) != FALSE);

    RegistryAcl acl;
    acl.protectedInheritance = (control & SE_DACL_PROTECTED) != 0;
    std::vector<std::vector<BYTE>> retained;
    bool legacy = false;
    for (DWORD i = 0; i != dacl->AceCount; ++i) {
        stage = 129;
        void* rawAce{};
        Require(GetAce(dacl, i, &rawAce) != FALSE);
        const auto ace = static_cast<ACE_HEADER*>(rawAce);
        Require(ace->AceType == ACCESS_ALLOWED_ACE_TYPE || ace->AceType == ACCESS_DENIED_ACE_TYPE);
        const bool inheritOnly = (ace->AceFlags & INHERIT_ONLY_ACE) != 0;
        if (ace->AceType == ACCESS_ALLOWED_ACE_TYPE) {
            const auto allowed = static_cast<ACCESS_ALLOWED_ACE*>(rawAce);
            const auto sid = const_cast<DWORD*>(&allowed->SidStart);
            Require(IsValidSid(sid) != FALSE);
            // Never authorize from this known inherited mutable grant. Only an eligible exact
            // previous payload can reach the separate repair action below.
            if (IsWellKnownSid(sid, WinTerminalServerSid) &&
                nora::LegacyTerminalAce(allowed->Mask, (ace->AceFlags & INHERITED_ACE) != 0, inheritOnly)) {
                if (!inheritOnly) legacy = true;
                continue;
            }
            stage = 130;
            Require(inheritOnly || (allowed->Mask & regWrite) == 0 || Trusted(sid));
        }
        auto bytes = static_cast<BYTE*>(rawAce);
        retained.emplace_back(bytes, bytes + ace->AceSize);
    }
    if (legacy) {
        stage = 131;
        Require(!acl.protectedInheritance && !retained.empty());
        acl.replacement.resize(dacl->AclSize);
        const auto protectedDacl = reinterpret_cast<PACL>(acl.replacement.data());
        Require(InitializeAcl(protectedDacl, static_cast<DWORD>(acl.replacement.size()), ACL_REVISION) != FALSE);
        for (auto& bytes : retained) {
            auto* header = reinterpret_cast<ACE_HEADER*>(bytes.data());
            header->AceFlags = static_cast<BYTE>(header->AceFlags & ~INHERITED_ACE);
            Require(AddAce(protectedDacl, ACL_REVISION, MAXDWORD, bytes.data(),
                static_cast<DWORD>(bytes.size())) != FALSE);
        }
    }
    return acl;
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
    Require(BCryptFinishHash(hash.value, digest, sizeof(digest), 0) >= 0);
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

void OpenAndVerifyRegistration(CloseKeyScope& reg, const fs::path& root, bool forRepair) {
    stage = 120;
    Require(RegOpenKeyExW(HKEY_LOCAL_MACHINE, uninstallKey.data(), REG_OPTION_OPEN_LINK,
        KEY_QUERY_VALUE | READ_CONTROL | KEY_WOW64_64KEY | (forRepair ? WRITE_DAC : 0), &reg.value) == ERROR_SUCCESS);
    stage = 121;
    // Do not open a redirected key, recurse its subkeys, or read values as trusted paths.
    DWORD subKeys{};
    Require(RegQueryValueExW(reg.value, L"SymbolicLinkValue", nullptr, nullptr, nullptr, nullptr) == ERROR_FILE_NOT_FOUND
        && RegQueryInfoKeyW(reg.value, nullptr, nullptr, nullptr, &subKeys, nullptr, nullptr,
            nullptr, nullptr, nullptr, nullptr, nullptr) == ERROR_SUCCESS && subKeys == 0);
    const auto runtime = (root / L"TunnelRuntime").wstring();
    const auto uninstaller = L"\"" + (root / uninstallName).wstring() + L"\"";
    stage = 122;
    const auto installLocation = nora::Lower(ReadRegistryString(reg.value, L"InstallLocation"));
    Require(installLocation == nora::Lower(runtime) || installLocation == nora::Lower(runtime + L"\\"));
    stage = 123;
    Require(nora::Lower(ReadRegistryString(reg.value, L"UninstallString")) == nora::Lower(uninstaller));
    stage = 124;
    Require(ReadRegistryString(reg.value, L"Publisher") == nora::kPreviousCombinedPublisher);
    stage = 125;
    Require(ReadRegistryString(reg.value, L"DisplayVersion") == nora::kPreviousReviewVersion);
    stage = 126;
    Require(ReadRegistryString(reg.value, L"DisplayName") == nora::kPreviousCombinedDisplayName);
}

void CheckOrProtectOwnedRegistration(const fs::path& root, bool prepare) {
    CloseKeyScope key;
    OpenAndVerifyRegistration(key, root, false);
    const auto known = InspectRegistryAcl(key.value);
    if (!prepare || known.replacement.empty()) return;

    CloseKeyScope writeKey;
    OpenAndVerifyRegistration(writeKey, root, true);
    auto state = InspectRegistryAcl(writeKey.value);
    if (!state.replacement.empty()) {
        stage = 132;
        SECURITY_DESCRIPTOR protection{};
        Require(InitializeSecurityDescriptor(&protection, SECURITY_DESCRIPTOR_REVISION) != FALSE);
        Require(SetSecurityDescriptorDacl(&protection, TRUE,
            reinterpret_cast<PACL>(state.replacement.data()), FALSE) != FALSE);
        Require(SetSecurityDescriptorControl(&protection, SE_DACL_PROTECTED, SE_DACL_PROTECTED) != FALSE);
        Require(RegSetKeySecurity(writeKey.value, DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION,
            &protection) == ERROR_SUCCESS);
    }

    CloseKeyScope reopened;
    OpenAndVerifyRegistration(reopened, root, false);
    const auto protectedState = InspectRegistryAcl(reopened.value);
    stage = 133;
    Require(protectedState.replacement.empty() && protectedState.protectedInheritance);
}

void Walk(const fs::path& current, const fs::path& relative,
          std::set<std::wstring>& directories, std::map<std::wstring, std::wstring>& expected) {
    const auto parent = OpenProtected(current, true);
    for (const auto& item : fs::directory_iterator(current)) {
        const auto name = relative / item.path().filename();
        const auto key = nora::Lower(name.wstring());
        if (directories.erase(key) == 1) {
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

void RefuseRunningProduct() {
    stage = 15;
    const CloseHandleScope snapshot(CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0));
    Require(snapshot.value != INVALID_HANDLE_VALUE);
    PROCESSENTRY32W entry{};
    entry.dwSize = sizeof(entry);
    Require(Process32FirstW(snapshot.value, &entry) != FALSE);
    do {
        const auto name = nora::Lower(entry.szExeFile);
        Require(name != L"noraproxy.exe" && name != L"noraproxy.tunnelbroker.exe"
            && name != L"nora-xray-helper.exe");
    } while (Process32NextW(snapshot.value, &entry));
    Require(GetLastError() == ERROR_NO_MORE_FILES);
}
void Verify(const wchar_t* requestedRoot, const wchar_t* priorVersion, const wchar_t* candidateVersion, bool prepare) {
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
    CheckOrProtectOwnedRegistration(root, false);
    stage = 13;
    std::set<std::wstring> directories;
    for (const auto* relative : nora::kPreviousCombinedDirectories) {
        const auto key = nora::Lower(relative);
        Require(key == L"desktop" || key == L"tunnelruntime" || nora::OwnedPath(key));
        Require(directories.emplace(key).second);
    }
    Require(directories.contains(L"desktop") && directories.contains(L"tunnelruntime"));
    std::map<std::wstring, std::wstring> expected{{nora::Lower(uninstallName), L""}, {nora::Lower(uninstallData), L""}};
    for (const auto& [relative, digest] : nora::kPreviousReviewFiles) {
        Require(nora::OwnedPath(relative));
        const auto key = nora::Lower(relative);
        const auto hash = std::wstring_view(digest);
        Require(hash.size() == 64 && hash.find_first_not_of(L"0123456789abcdef") == std::wstring_view::npos);
        Require(expected.emplace(key, hash).second);
        for (auto parent = fs::path(key).parent_path(); !parent.empty(); parent = parent.parent_path())
            Require(directories.contains(parent.wstring()));
    }
    Require(expected.contains(L"desktop\\noraproxy.exe")
        && expected.contains(L"tunnelruntime\\noraproxy.tunnelbroker.exe")
        && expected.contains(L"tunnelruntime\\nora-xray-helper.exe")
        && expected.contains(L"tunnelruntime\\wintun.dll"));
    RefuseRunningProduct();
    stage = 14;
    Walk(root, {}, directories, expected);
    Require(expected.empty() && directories.empty());
    RefuseRunningProduct();
    // A preflight interruption leaves the already verified prior software and data untouched
    // and may leave only its exact corroborating registration hardened.
    if (prepare) CheckOrProtectOwnedRegistration(root, true);
}
}

int wmain(int argc, wchar_t** argv) {
    if (argc != 5) return 2;
    const std::wstring_view mode(argv[4]);
    if (mode != L"verify" && mode != L"prepare") return 2;
    try {
        Verify(argv[1], argv[2], argv[3], mode == L"prepare");
        return 0;
    } catch (...) {
        // Never send installed paths, payload contents, or profile data to the installer log.
        return stage;
    }
}
