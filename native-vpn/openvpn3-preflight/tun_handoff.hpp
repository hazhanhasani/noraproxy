// Standalone proof of POSIX descriptor ownership; not linked into the APK.
#pragma once
#include <unistd.h>

namespace nora {
class TunHandoff {
    int fd_ = -1;
public:
    explicit TunHandoff(int owned) noexcept : fd_(owned) {}
    TunHandoff(const TunHandoff &) = delete;
    TunHandoff &operator=(const TunHandoff &) = delete;
    ~TunHandoff() { if (fd_ >= 0) ::close(fd_); }
    // One ownership transfer. Caller must close after successful transfer.
    int take() noexcept {
        int result = fd_;
        fd_ = -1;
        return result;
    }
};
}
