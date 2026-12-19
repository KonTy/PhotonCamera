// SPDX-License-Identifier: GPL-3.0-only
#include <MediaCinemaRAW/ContainerWriter.h>

#include <cassert>
#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <stdexcept>
#include <unistd.h>

namespace {

int nextDescriptor(int borrowed) {
    const int next = ::dup(borrowed);
    assert(next >= 0);
    assert(::close(next) == 0);
    return next;
}

void assertClosed(int fd) {
    errno = 0;
    assert(::fcntl(fd, F_GETFD) == -1 && errno == EBADF);
}

void failedHeaderRetiresDuplicate() {
    char path[] = "/tmp/mcraw-fd-failure-XXXXXX";
    const int created = ::mkstemp(path);
    assert(created >= 0);
    const char bytes[] = "existing synthetic output";
    assert(::write(created, bytes, sizeof(bytes)) == static_cast<ssize_t>(sizeof(bytes)));
    assert(::close(created) == 0);
    const int borrowed = ::open(path, O_RDONLY);
    assert(borrowed >= 0);
    assert(::unlink(path) == 0);
    for (int attempt = 0; attempt < 64; ++attempt) {
        const int duplicate = nextDescriptor(borrowed);
        bool failed = false;
        try {
            mediacinemaraw::ContainerWriter writer(borrowed, "{}");
        } catch (const std::runtime_error& error) {
            failed = std::strstr(error.what(), "write failed") != nullptr;
        }
        assert(failed);
        assertClosed(duplicate);
        assert(::fcntl(borrowed, F_GETFD) >= 0);
    }
    char actual[sizeof(bytes)];
    assert(::read(borrowed, actual, sizeof(actual)) == static_cast<ssize_t>(sizeof(actual)));
    assert(std::memcmp(actual, bytes, sizeof(bytes)) == 0);
    assert(::close(borrowed) == 0);
}

void successfulWriterOwnsDuplicate() {
    char path[] = "/tmp/mcraw-fd-success-XXXXXX";
    const int borrowed = ::mkstemp(path);
    assert(borrowed >= 0);
    const int input = ::open(path, O_RDONLY);
    assert(input >= 0);
    assert(::unlink(path) == 0);
    const int duplicate = nextDescriptor(borrowed);
    {
        mediacinemaraw::ContainerWriter writer(borrowed, "{}");
        assert(::fcntl(duplicate, F_GETFD) >= 0);
        assert(::close(borrowed) == 0);
        const uint8_t payload[] = {1, 2, 3};
        writer.writeFrame(payload, sizeof(payload), 1, "{}");
        assert(writer.frameCount() == 1);
        writer.close();
        assertClosed(duplicate);
        writer.close();
    }
    assertClosed(duplicate);
    char header[8];
    assert(::read(input, header, sizeof(header)) == static_cast<ssize_t>(sizeof(header)));
    assert(std::memcmp(header, "MOTION ", 7) == 0 && header[7] == 3);
    assert(::close(input) == 0);
}

void invalidDescriptorFails() {
    bool failed = false;
    try {
        mediacinemaraw::ContainerWriter writer(-1, "{}");
    } catch (const std::runtime_error& error) {
        failed = std::strstr(error.what(), "cannot dup output fd") != nullptr;
    }
    assert(failed);
}

}

int main() {
    invalidDescriptorFails();
    failedHeaderRetiresDuplicate();
    successfulWriterOwnsDuplicate();
    std::puts("3 native fd-ownership cases passed (64 repeated failed starts)");
}
