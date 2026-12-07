#include <android/log.h>
#include <sys/mman.h>
#include <unistd.h>

#include <cerrno>
#include <cstdint>
#include <cstring>
#include <limits>

// Dobby 1.2's CodePatch only makes the first page writable.
extern "C" int __wrap_CodePatch(void *address, std::uint8_t *buffer, std::uint32_t size) {
    if (size == 0) return 0;

    const long page_size = sysconf(_SC_PAGESIZE);
    const auto start = reinterpret_cast<std::uintptr_t>(address);
    if (!address || !buffer || page_size <= 0 ||
        size > std::numeric_limits<std::uintptr_t>::max() - start) {
        return -1;
    }

    const auto page_start = start - start % static_cast<std::uintptr_t>(page_size);
    auto *pages = reinterpret_cast<void *>(page_start);
    // mprotect covers every page touched by this range, including a partial last page.
    const auto length = (start - page_start) + size;
    constexpr int kExecutable = PROT_READ | PROT_EXEC;
    if (mprotect(pages, length, kExecutable | PROT_WRITE) != 0) {
        const int error = errno;
        // mprotect may already have changed earlier pages before failing on a later one.
        mprotect(pages, length, kExecutable);
        __android_log_print(ANDROID_LOG_ERROR, "Riba", "Dobby could not make code writable (errno %d)", error);
        return -1;
    }

    std::memcpy(address, buffer, size);
    auto *code = static_cast<char *>(address);
    __builtin___clear_cache(code, code + size);

    if (mprotect(pages, length, kExecutable) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, "Riba", "Dobby could not restore code protection (errno %d)", errno);
        return -1;
    }
    return 0;
}
