#include "policy.hpp"
#include <cassert>
int main() {
    using namespace nora;
    assert(StrictlyNewer(L"0.2.2", L"0.2.3"));
    assert(StrictlyNewer(L"0.2.9", L"0.2.10"));
    assert(!StrictlyNewer(L"0.2.2", L"0.2.2"));
    assert(!StrictlyNewer(L"0.2.3", L"0.2.2"));
    assert(!StrictlyNewer(L"0.02.2", L"0.2.3"));
    assert(!StrictlyNewer(L"0.2.2", L"0.2.3-beta"));
    assert(OwnedPath(L"Desktop\\NoraProxy.exe"));
    assert(OwnedPath(L"TunnelRuntime\\notices\\Wintun.txt"));
    assert(!OwnedPath(L"Other\\NoraProxy.exe"));
    assert(!OwnedPath(L"TunnelRuntime\\..\\NoraProxy.exe"));
    assert(!OwnedPath(L"TunnelRuntime\\NoraProxy.exe:other"));
    assert(!OwnedPath(L"TunnelRuntime\\.\\NoraProxy.exe"));
    assert(!OwnedPath(L"TunnelRuntime\\unins000.dat"));
    assert(!OwnedPath(L"TunnelRuntime\\file."));
    assert(!OwnedPath(L"Desktop\\AUX.exe"));
    assert(!OwnedPath(L"\\\\server\\file"));
    assert(LegacyTerminalAce(0x0003001f, true, false));
    assert(LegacyTerminalAce(0xc0010000, true, true));
    assert(!LegacyTerminalAce(0x0003001f, false, false));
    assert(!LegacyTerminalAce(0xc0010000, true, false));
    assert(!LegacyTerminalAce(0x000f003f, true, false));
    assert(!LegacyTerminalAce(0x0003003f, true, false));

}
