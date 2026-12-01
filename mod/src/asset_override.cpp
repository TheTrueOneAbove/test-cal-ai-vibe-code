#include "asset_override.h"

#include "got_hook.h"

#include <dlfcn.h>
#include <fcntl.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <unistd.h>

#include <cerrno>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <fstream>
#include <atomic>
#include <memory>
#include <mutex>
#include <sstream>
#include <unordered_map>
#include <unordered_set>

#if defined(__ANDROID__)
#include <android/log.h>
#endif

// Opaque NDK types; we never dereference real ones.
struct AAssetManager;
struct AAsset;

namespace dih {
namespace {

constexpr int kModeBuffer = 3; // AASSET_MODE_BUFFER

using OpenFn = AAsset *(*)(AAssetManager *, const char *, int);
using ReadFn = int (*)(AAsset *, void *, size_t);
using SeekFn = off_t (*)(AAsset *, off_t, int);
using Seek64Fn = off64_t (*)(AAsset *, off64_t, int);
using CloseFn = void (*)(AAsset *);
using GetBufferFn = const void *(*)(AAsset *);
using GetLengthFn = off_t (*)(AAsset *);
using GetLength64Fn = off64_t (*)(AAsset *);
using OpenFdFn = int (*)(AAsset *, off_t *, off_t *);
using OpenFd64Fn = int (*)(AAsset *, off64_t *, off64_t *);
using IsAllocatedFn = int (*)(AAsset *);

// The real libandroid functions, used for our own reads of original assets.
struct Real {
    OpenFn open = nullptr;
    ReadFn read = nullptr;
    CloseFn close = nullptr;
    GetLength64Fn length64 = nullptr;
} real;

// What the game's import slots pointed to before us (may be another mod's hook): pass-through.
struct Prev {
    OpenFn open = nullptr;
    ReadFn read = nullptr;
    SeekFn seek = nullptr;
    Seek64Fn seek64 = nullptr;
    CloseFn close = nullptr;
    GetBufferFn getBuffer = nullptr;
    GetLengthFn getLength = nullptr;
    GetLength64Fn getLength64 = nullptr;
    GetLengthFn getRemaining = nullptr;
    GetLength64Fn getRemaining64 = nullptr;
    OpenFdFn openFd = nullptr;
    OpenFd64Fn openFd64 = nullptr;
    IsAllocatedFn isAllocated = nullptr;
} prev;

struct FakeAsset {
    std::shared_ptr<const std::vector<uint8_t>> data;
    off64_t pos = 0;
};

enum class Decision { Unknown, Use, Skip };

struct RuleState {
    OverrideRule rule;
    Decision decision = Decision::Unknown;
    std::shared_ptr<const std::vector<uint8_t>> cached;
    int served = 0;
};

std::mutex gMutex;
std::vector<RuleState> gRules;
std::unordered_set<AAsset *> gFakes;
std::vector<std::string> gStatus;
GotHooker *gHooker = nullptr;
std::atomic<bool> gActive{false};

void logLine(const std::string &line) {
#if defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_INFO, "DihClient", "%s", line.c_str());
#else
    fprintf(stderr, "[DihClient] %s\n", line.c_str());
#endif
}

std::string timestamp() {
    char buf[32];
    time_t t = time(nullptr);
    struct tm tmv {};
    localtime_r(&t, &tmv);
    strftime(buf, sizeof buf, "%H:%M:%S", &tmv);
    return buf;
}

bool isFake(AAsset *a) {
    std::lock_guard<std::mutex> lock(gMutex);
    return gFakes.count(a) != 0;
}

FakeAsset *asFake(AAsset *a) {
    std::lock_guard<std::mutex> lock(gMutex);
    return gFakes.count(a) ? reinterpret_cast<FakeAsset *>(a) : nullptr;
}

// "renderer/materials/RenderChunk.material.bin" matches rule name "RenderChunk.material.bin"
bool matches(const char *path, const std::string &name) {
    const std::string suffix = "materials/" + name;
    const size_t len = strlen(path);
    if (len < suffix.size()) return false;
    const char *tail = path + len - suffix.size();
    if (strcmp(tail, suffix.c_str()) != 0) return false;
    return tail == path || tail[-1] == '/';
}

std::shared_ptr<const std::vector<uint8_t>> readFile(const std::string &path) {
    std::ifstream in(path, std::ios::binary);
    if (!in) return nullptr;
    auto data = std::make_shared<std::vector<uint8_t>>((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    return data;
}

// Reads the game's own copy of the asset (through libandroid directly) to check the expectation.
bool originalMatches(AAssetManager *mgr, const char *path, const OverrideRule &rule, std::string *why) {
    if (!real.open || !real.read || !real.close) {
        *why = "cannot read the original asset";
        return false;
    }
    AAsset *a = real.open(mgr, path, kModeBuffer);
    if (!a) {
        *why = "original asset not found";
        return false;
    }
    std::vector<uint8_t> data;
    uint8_t buf[65536];
    int n;
    while ((n = real.read(a, buf, sizeof buf)) > 0) data.insert(data.end(), buf, buf + n);
    real.close(a);
    const uint64_t h = fnv1a64(data.data(), data.size());
    if (data.size() == rule.expectSize && h == rule.expectFnv) return true;
    char msg[200];
    snprintf(msg, sizeof msg,
             "the game's own file (%zu bytes) is not the one Dih Client built this for (%llu bytes); "
             "the game version changed, rebuild the mod in Dih Client",
             data.size(), static_cast<unsigned long long>(rule.expectSize));
    *why = msg;
    return false;
}

// ------------------------------------------------------------------------------------------------
// hooks

AAsset *hookOpen(AAssetManager *mgr, const char *filename, int mode) {
    if (filename && gActive) {
        RuleState *state = nullptr;
        {
            std::lock_guard<std::mutex> lock(gMutex);
            for (auto &r : gRules) {
                if (matches(filename, r.rule.name)) {
                    state = &r;
                    break;
                }
            }
        }
        if (state) {
            std::shared_ptr<const std::vector<uint8_t>> data;
            std::string note;
            {
                std::unique_lock<std::mutex> lock(gMutex);
                if (state->decision == Decision::Unknown) {
                    std::string why;
                    bool ok = true;
                    if (state->rule.hasExpectation) {
                        lock.unlock();
                        ok = originalMatches(mgr, filename, state->rule, &why);
                        lock.lock();
                    }
                    if (ok) {
                        state->cached = readFile(state->rule.file);
                        if (!state->cached) {
                            ok = false;
                            why = "replacement file missing: " + state->rule.file;
                        }
                    }
                    state->decision = ok ? Decision::Use : Decision::Skip;
                    if (!ok) note = "SKIPPED " + state->rule.name + " (" + state->rule.label + "): " + why;
                }
                if (state->decision == Decision::Use) {
                    data = state->cached;
                    if (state->served++ == 0) {
                        note = "SERVED " + state->rule.name + " (" + state->rule.label + ", " +
                               std::to_string(data->size()) + " bytes) for " + filename;
                    }
                }
            }
            if (!note.empty()) addStatus(note);
            if (data) {
                auto *fake = new FakeAsset{data, 0};
                auto *handle = reinterpret_cast<AAsset *>(fake);
                std::lock_guard<std::mutex> lock(gMutex);
                gFakes.insert(handle);
                return handle;
            }
        }
    }
    return prev.open(mgr, filename, mode);
}

int hookRead(AAsset *a, void *buf, size_t count) {
    if (FakeAsset *f = asFake(a)) {
        const off64_t size = static_cast<off64_t>(f->data->size());
        if (f->pos >= size) return 0;
        const size_t n = std::min<size_t>(count, static_cast<size_t>(size - f->pos));
        memcpy(buf, f->data->data() + f->pos, n);
        f->pos += static_cast<off64_t>(n);
        return static_cast<int>(n);
    }
    return prev.read(a, buf, count);
}

off64_t fakeSeek(FakeAsset *f, off64_t offset, int whence) {
    const off64_t size = static_cast<off64_t>(f->data->size());
    off64_t target;
    switch (whence) {
        case SEEK_SET: target = offset; break;
        case SEEK_CUR: target = f->pos + offset; break;
        case SEEK_END: target = size + offset; break;
        default: return -1;
    }
    if (target < 0 || target > size) return -1;
    f->pos = target;
    return target;
}

off_t hookSeek(AAsset *a, off_t offset, int whence) {
    if (FakeAsset *f = asFake(a)) return static_cast<off_t>(fakeSeek(f, offset, whence));
    return prev.seek(a, offset, whence);
}

off64_t hookSeek64(AAsset *a, off64_t offset, int whence) {
    if (FakeAsset *f = asFake(a)) return fakeSeek(f, offset, whence);
    return prev.seek64(a, offset, whence);
}

void hookClose(AAsset *a) {
    {
        std::lock_guard<std::mutex> lock(gMutex);
        auto it = gFakes.find(a);
        if (it != gFakes.end()) {
            gFakes.erase(it);
            delete reinterpret_cast<FakeAsset *>(a);
            return;
        }
    }
    prev.close(a);
}

const void *hookGetBuffer(AAsset *a) {
    if (FakeAsset *f = asFake(a)) return f->data->data();
    return prev.getBuffer(a);
}

off_t hookGetLength(AAsset *a) {
    if (FakeAsset *f = asFake(a)) return static_cast<off_t>(f->data->size());
    return prev.getLength(a);
}

off64_t hookGetLength64(AAsset *a) {
    if (FakeAsset *f = asFake(a)) return static_cast<off64_t>(f->data->size());
    return prev.getLength64(a);
}

off_t hookGetRemaining(AAsset *a) {
    if (FakeAsset *f = asFake(a)) return static_cast<off_t>(static_cast<off64_t>(f->data->size()) - f->pos);
    return prev.getRemaining(a);
}

off64_t hookGetRemaining64(AAsset *a) {
    if (FakeAsset *f = asFake(a)) return static_cast<off64_t>(f->data->size()) - f->pos;
    return prev.getRemaining64(a);
}

int fakeFd(FakeAsset *f) {
#if defined(SYS_memfd_create)
    int fd = static_cast<int>(syscall(SYS_memfd_create, "dih-asset", 0));
    if (fd < 0) return -1;
    const uint8_t *p = f->data->data();
    size_t left = f->data->size();
    while (left > 0) {
        ssize_t w = write(fd, p, left);
        if (w <= 0) {
            close(fd);
            return -1;
        }
        p += w;
        left -= static_cast<size_t>(w);
    }
    lseek(fd, 0, SEEK_SET);
    return fd;
#else
    (void) f;
    return -1;
#endif
}

int hookOpenFd(AAsset *a, off_t *start, off_t *length) {
    if (FakeAsset *f = asFake(a)) {
        int fd = fakeFd(f);
        if (fd >= 0) {
            *start = 0;
            *length = static_cast<off_t>(f->data->size());
        }
        return fd;
    }
    return prev.openFd(a, start, length);
}

int hookOpenFd64(AAsset *a, off64_t *start, off64_t *length) {
    if (FakeAsset *f = asFake(a)) {
        int fd = fakeFd(f);
        if (fd >= 0) {
            *start = 0;
            *length = static_cast<off64_t>(f->data->size());
        }
        return fd;
    }
    return prev.openFd64(a, start, length);
}

int hookIsAllocated(AAsset *a) {
    if (isFake(a)) return 1;
    return prev.isAllocated(a);
}

std::string trim(const std::string &s) {
    size_t b = s.find_first_not_of(" \t\r\n");
    if (b == std::string::npos) return "";
    size_t e = s.find_last_not_of(" \t\r\n");
    return s.substr(b, e - b + 1);
}

} // namespace

uint64_t fnv1a64(const void *data, size_t size) {
    uint64_t h = 0xcbf29ce484222325ULL;
    const auto *p = static_cast<const uint8_t *>(data);
    for (size_t i = 0; i < size; i++) {
        h ^= p[i];
        h *= 0x100000001b3ULL;
    }
    return h;
}

std::vector<OverrideRule> parseConfig(const std::string &text, const std::string &modRoot,
                                      std::vector<std::string> *errors) {
    std::vector<OverrideRule> rules;
    std::istringstream in(text);
    std::string line;
    int lineNo = 0;
    while (std::getline(in, line)) {
        lineNo++;
        line = trim(line);
        if (line.empty() || line[0] == '#') continue;
        std::istringstream words(line);
        std::string keyword;
        words >> keyword;
        if (keyword == "version") continue;
        if (keyword != "override") {
            if (errors) errors->push_back("line " + std::to_string(lineNo) + ": unknown keyword " + keyword);
            continue;
        }
        OverrideRule rule;
        words >> rule.name;
        std::string token;
        bool haveSize = false, haveFnv = false;
        while (words >> token) {
            const size_t eq = token.find('=');
            if (eq == std::string::npos) continue;
            const std::string key = token.substr(0, eq), value = token.substr(eq + 1);
            if (key == "file") rule.file = value;
            else if (key == "label") rule.label = value;
            else if (key == "expect_size") {
                rule.expectSize = strtoull(value.c_str(), nullptr, 10);
                haveSize = true;
            } else if (key == "expect_fnv") {
                rule.expectFnv = strtoull(value.c_str(), nullptr, 16);
                haveFnv = true;
            }
        }
        rule.hasExpectation = haveSize && haveFnv;
        if (rule.name.empty() || rule.name.find('/') != std::string::npos || rule.file.empty()) {
            if (errors) errors->push_back("line " + std::to_string(lineNo) + ": invalid override");
            continue;
        }
        if (rule.file[0] != '/') rule.file = modRoot + "/" + rule.file;
        for (char &c : rule.label) if (c == '_') c = ' ';
        if (rule.label.empty()) rule.label = "shader";
        rules.push_back(rule);
    }
    return rules;
}

void addStatus(const std::string &line) {
    const std::string stamped = timestamp() + "  " + line;
    logLine(line);
    std::lock_guard<std::mutex> lock(gMutex);
    gStatus.push_back(stamped);
}

std::vector<std::string> statusLines() {
    std::lock_guard<std::mutex> lock(gMutex);
    return gStatus;
}

bool installAssetOverrides(const char *gameLib, const char *androidLib, std::vector<OverrideRule> rules,
                           std::string *error) {
    if (gHooker) {
        *error = "already installed";
        return false;
    }
    void *android = dlopen(androidLib, RTLD_NOW);
    if (!android) {
        *error = std::string("cannot open ") + androidLib;
        return false;
    }
    real.open = reinterpret_cast<OpenFn>(dlsym(android, "AAssetManager_open"));
    real.read = reinterpret_cast<ReadFn>(dlsym(android, "AAsset_read"));
    real.close = reinterpret_cast<CloseFn>(dlsym(android, "AAsset_close"));
    real.length64 = reinterpret_cast<GetLength64Fn>(dlsym(android, "AAsset_getLength64"));

    auto *hooker = new GotHooker(gameLib);
    if (!hooker->locate()) {
        delete hooker;
        *error = std::string(gameLib) + " is not loaded";
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(gMutex);
        gRules.clear();
        for (auto &r : rules) {
            RuleState state;
            state.rule = r;
            gRules.push_back(state);
        }
    }

    struct Spec {
        const char *name;
        void *hook;
        void **prevSlot;
    } specs[] = {
        {"AAssetManager_open", reinterpret_cast<void *>(hookOpen), reinterpret_cast<void **>(&prev.open)},
        {"AAsset_read", reinterpret_cast<void *>(hookRead), reinterpret_cast<void **>(&prev.read)},
        {"AAsset_seek", reinterpret_cast<void *>(hookSeek), reinterpret_cast<void **>(&prev.seek)},
        {"AAsset_seek64", reinterpret_cast<void *>(hookSeek64), reinterpret_cast<void **>(&prev.seek64)},
        {"AAsset_close", reinterpret_cast<void *>(hookClose), reinterpret_cast<void **>(&prev.close)},
        {"AAsset_getBuffer", reinterpret_cast<void *>(hookGetBuffer), reinterpret_cast<void **>(&prev.getBuffer)},
        {"AAsset_getLength", reinterpret_cast<void *>(hookGetLength), reinterpret_cast<void **>(&prev.getLength)},
        {"AAsset_getLength64", reinterpret_cast<void *>(hookGetLength64), reinterpret_cast<void **>(&prev.getLength64)},
        {"AAsset_getRemainingLength", reinterpret_cast<void *>(hookGetRemaining), reinterpret_cast<void **>(&prev.getRemaining)},
        {"AAsset_getRemainingLength64", reinterpret_cast<void *>(hookGetRemaining64), reinterpret_cast<void **>(&prev.getRemaining64)},
        {"AAsset_openFileDescriptor", reinterpret_cast<void *>(hookOpenFd), reinterpret_cast<void **>(&prev.openFd)},
        {"AAsset_openFileDescriptor64", reinterpret_cast<void *>(hookOpenFd64), reinterpret_cast<void **>(&prev.openFd64)},
        {"AAsset_isAllocated", reinterpret_cast<void *>(hookIsAllocated), reinterpret_cast<void **>(&prev.isAllocated)},
    };

    // Default pass-through targets: the real functions (used if the game never imports one).
    for (auto &s : specs) *s.prevSlot = dlsym(android, s.name);

    // Every AAsset function the game imports must be hooked before fake assets can be handed
    // out, otherwise the game could pass one of our handles to the real libandroid.
    std::string missing;
    int openSlots = 0;
    for (auto &s : specs) {
        void *resolved = dlsym(android, s.name);
        void *previous = nullptr;
        const int n = hooker->hook(s.name, s.hook, resolved, &previous);
        if (n > 0 && previous) *s.prevSlot = previous;
        if (strcmp(s.name, "AAssetManager_open") == 0) openSlots = n;
        else if (n == 0 && hooker->imports(s.name)) missing += std::string(" ") + s.name;
        if (n > 0) addStatus(std::string("hooked ") + s.name + " (" + std::to_string(n) + " slot" + (n > 1 ? "s" : "") + ")");
    }
    if (openSlots == 0 || !missing.empty()) {
        hooker->unhookAll();
        delete hooker;
        *error = openSlots == 0 ? std::string(gameLib) + " does not import AAssetManager_open"
                                : "could not hook:" + missing;
        return false;
    }
    gHooker = hooker;
    gActive = true;
    addStatus("asset hooks active in " + hooker->modulePath() + ", " + std::to_string(rules.size()) + " override(s)");
    return true;
}

void setAssetOverridesActive(bool active) {
    if (!gHooker) return;
    gActive = active;
    addStatus(active ? "overrides enabled" : "overrides disabled (game keeps files it already loaded)");
}

void removeAssetOverrides() {
    gActive = false;
    if (!gHooker) return;
    bool outstanding;
    {
        std::lock_guard<std::mutex> lock(gMutex);
        outstanding = !gFakes.empty();
    }
    if (outstanding) {
        // our handles are still open inside the game: keep the pass-through hooks
        addStatus("overrides stopped; hooks kept until the game closes served files");
        return;
    }
    gHooker->unhookAll();
    delete gHooker;
    gHooker = nullptr;
    addStatus("asset hooks removed");
}

} // namespace dih
