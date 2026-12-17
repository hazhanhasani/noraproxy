#include "tun_handoff.hpp"
#include <cerrno>
#include <fcntl.h>

int main() {
    int pipes[2];
    if (::pipe(pipes) != 0) return 1;
    {
        nora::TunHandoff cancelled(pipes[0]);
    }
    if (::fcntl(pipes[0], F_GETFD) != -1 || errno != EBADF) return 2;
    ::close(pipes[1]);

    if (::pipe(pipes) != 0) return 3;
    int fd;
    {
        nora::TunHandoff started(pipes[0]);
        fd = started.take();
        if (fd != pipes[0] || started.take() != -1) return 4;
    }
    char byte = 0;
    if (::write(pipes[1], "N", 1) != 1 || ::read(fd, &byte, 1) != 1 || byte != 'N') return 5;
    ::close(fd);
    ::close(pipes[1]);
    return 0;
}
