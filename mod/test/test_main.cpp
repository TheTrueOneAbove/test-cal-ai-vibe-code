// End-to-end host test: a fake libminecraftpe.so reads "renderer/materials/*.material.bin" through
// a fake libandroid.so; the real Dih Client mod is loaded the way LeviLauncher loads it and must
// redirect those reads to the files in its mod folder.
//
// usage: dih_mod_test <workdir> <game lib dir>
#include <dlfcn.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <functional>
#include <sstream>
#include <string>

struct PLModInfo {
    uint32_t size;
    const char *mod_id, *display_name, *author, *version, *entry_path, *entry_file_name, *library_path,
        *icon_path, *manifest_path, *mod_root_path;
};

using LoadFn = bool (*)(void *, const PLModInfo *);
using LifeFn = bool (*)();
using StreamFn = int (*)(const char *, const char *, char *, int);
using FromFn = int (*)(const char *, const char *, int, char *, int);

static std::string gWork, gGameDir, gModLib;
static int gFailures = 0;

#define CHECK(cond, msg)                                                       \
    do {                                                                       \
        if (!(cond)) {                                                         \
            fprintf(stderr, "  FAIL %s:%d %s\n", __FILE__, __LINE__, msg);     \
            gFailures++;                                                       \
        }                                                                      \
    } while (0)

static void writeFile(const std::string &path, const std::string &data) {
    std::string dir = path.substr(0, path.find_last_of('/'));
    std::string cmd = "mkdir -p '" + dir + "'";
    if (system(cmd.c_str()) != 0) abort();
    std::ofstream(path, std::ios::binary) << data;
}

static std::string readText(const std::string &path) {
    std::ifstream in(path);
    std::stringstream s;
    s << in.rdbuf();
    return s.str();
}

static uint64_t fnv(const std::string &s) {
    uint64_t h = 0xcbf29ce484222325ULL;
    for (unsigned char c : s) {
        h ^= c;
        h *= 0x100000001b3ULL;
    }
    return h;
}

static const std::string kVanillaUpscaling = "VANILLA-UPSCALING-BYTES";
static const std::string kGsr = "GSR-PATCHED-UPSCALING";
static const std::string kNewb = "NEWB-RENDERCHUNK-MATERIAL";

struct Env {
    void *game = nullptr, *mod = nullptr;
    StreamFn stream = nullptr, buffer = nullptr, fd = nullptr;
    FromFn from = nullptr;
    LoadFn load = nullptr;
    LifeFn enable = nullptr, disable = nullptr, unload = nullptr;
    std::string assets, modRoot;
};

static Env setup(const std::string &name, const std::string &cfg, bool loadGame = true) {
    Env e;
    std::string root = gWork + "/" + name;
    e.assets = root + "/apk_assets";
    e.modRoot = root + "/mods/dih-client";
    writeFile(e.assets + "/renderer/materials/Upscaling.material.bin", kVanillaUpscaling);
    writeFile(e.assets + "/renderer/materials/RenderChunk.material.bin", "VANILLA-RENDERCHUNK");
    writeFile(e.assets + "/renderer/materials/Sky.material.bin", "VANILLA-SKY");
    writeFile(e.assets + "/textures/blocks/stone.png", "STONE-PNG");
    writeFile(e.modRoot + "/materials/Upscaling.material.bin", kGsr);
    writeFile(e.modRoot + "/materials/RenderChunk.material.bin", kNewb);
    if (!cfg.empty()) writeFile(e.modRoot + "/dih.cfg", cfg);

    if (loadGame) {
        e.game = dlopen((gGameDir + "/libminecraftpe.so").c_str(), RTLD_NOW | RTLD_GLOBAL);
        if (!e.game) {
            fprintf(stderr, "dlopen game: %s\n", dlerror());
            exit(2);
        }
        e.stream = (StreamFn) dlsym(e.game, "game_read_stream");
        e.buffer = (StreamFn) dlsym(e.game, "game_read_buffer");
        e.fd = (StreamFn) dlsym(e.game, "game_read_fd");
        e.from = (FromFn) dlsym(e.game, "game_read_from");
    }
    e.mod = dlopen(gModLib.c_str(), RTLD_NOW);
    if (!e.mod) {
        fprintf(stderr, "dlopen mod: %s\n", dlerror());
        exit(2);
    }
    e.load = (LoadFn) dlsym(e.mod, "PLMod_Load");
    e.enable = (LifeFn) dlsym(e.mod, "PLMod_Enable");
    e.disable = (LifeFn) dlsym(e.mod, "PLMod_Disable");
    e.unload = (LifeFn) dlsym(e.mod, "PLMod_Unload");
    return e;
}

static bool modLoad(Env &e) {
    PLModInfo info{};
    info.size = sizeof info;
    info.mod_id = "dih-client";
    std::string manifest = e.modRoot + "/manifest.json";
    info.manifest_path = manifest.c_str();
    info.mod_root_path = e.modRoot.c_str();
    return e.load(nullptr, &info);
}

static std::string readVia(StreamFn fn, Env &e, const char *path) {
    char buf[256];
    int n = fn(e.assets.c_str(), path, buf, sizeof buf);
    return n < 0 ? "<error " + std::to_string(n) + ">" : std::string(buf);
}

static std::string gsrRule(uint64_t size, uint64_t hash) {
    char line[256];
    snprintf(line, sizeof line,
             "override Upscaling.material.bin file=materials/Upscaling.material.bin label=Snapdragon_GSR "
             "expect_size=%llu expect_fnv=%016llx\n",
             (unsigned long long) size, (unsigned long long) hash);
    return line;
}

static const char *kRC = "override RenderChunk.material.bin file=materials/RenderChunk.material.bin label=Newb\n";

static void scenarioServe() {
    Env e = setup("serve", "# test\nversion 1\n" + gsrRule(kVanillaUpscaling.size(), fnv(kVanillaUpscaling)) + kRC);
    CHECK(modLoad(e), "PLMod_Load should succeed");
    CHECK(e.enable(), "PLMod_Enable");

    CHECK(readVia(e.stream, e, "renderer/materials/Upscaling.material.bin") == kGsr, "GSR served (stream)");
    CHECK(readVia(e.stream, e, "renderer/materials/RenderChunk.material.bin") == kNewb, "shader served (stream)");
    CHECK(readVia(e.buffer, e, "renderer/materials/RenderChunk.material.bin") == kNewb, "shader served (buffer)");
    CHECK(readVia(e.fd, e, "renderer/materials/RenderChunk.material.bin") == kNewb, "shader served (fd)");
    char buf[64];
    e.from(e.assets.c_str(), "renderer/materials/Upscaling.material.bin", 4, buf, sizeof buf);
    CHECK(std::string(buf) == kGsr.substr(4), "seek + remaining length");
    CHECK(readVia(e.stream, e, "renderer/materials/Sky.material.bin") == "VANILLA-SKY", "untouched material passes through");
    CHECK(readVia(e.buffer, e, "textures/blocks/stone.png") == "STONE-PNG", "other assets pass through");
    CHECK(readVia(e.stream, e, "renderer/materials/Missing.material.bin") == "<error -1>", "missing asset still missing");

    CHECK(e.disable(), "PLMod_Disable");
    CHECK(readVia(e.stream, e, "renderer/materials/Upscaling.material.bin") == kVanillaUpscaling, "disabled -> vanilla");
    CHECK(e.enable(), "PLMod_Enable again");
    CHECK(readVia(e.stream, e, "renderer/materials/Upscaling.material.bin") == kGsr, "re-enabled -> GSR");
    CHECK(e.unload(), "PLMod_Unload");
    CHECK(readVia(e.stream, e, "renderer/materials/Upscaling.material.bin") == kVanillaUpscaling, "unloaded -> vanilla");

    std::string status = readText(e.modRoot + "/dih_status.txt");
    CHECK(status.find("hooked AAssetManager_open") != std::string::npos, "status lists hooks");
    CHECK(status.find("SERVED Upscaling.material.bin (Snapdragon GSR") != std::string::npos, "status lists GSR served");
    CHECK(status.find("SERVED RenderChunk.material.bin (Newb") != std::string::npos, "status lists shader served");
    CHECK(status.find("asset hooks removed") != std::string::npos, "status lists unhook");
    fprintf(stderr, "---- dih_status.txt ----\n%s------------------------\n", status.c_str());
}

static void scenarioMismatch() {
    Env e = setup("mismatch", gsrRule(kVanillaUpscaling.size(), fnv("SOME-OTHER-GAME-VERSION")) + kRC);
    CHECK(modLoad(e), "PLMod_Load should succeed");
    CHECK(readVia(e.stream, e, "renderer/materials/Upscaling.material.bin") == kVanillaUpscaling,
          "GSR skipped when the game's original differs");
    CHECK(readVia(e.stream, e, "renderer/materials/RenderChunk.material.bin") == kNewb, "shader still served");
    using FlushFn = void (*)();
    ((FlushFn) dlsym(e.mod, "DihClient_FlushStatus"))();
    std::string status = readText(e.modRoot + "/dih_status.txt");
    CHECK(status.find("SKIPPED Upscaling.material.bin") != std::string::npos, "status explains the skip");
}

static void scenarioNoGame() {
    Env e = setup("nogame", kRC, /*loadGame=*/false);
    CHECK(!modLoad(e), "PLMod_Load must fail when the game library is not loaded");
    CHECK(readText(e.modRoot + "/dih_status.txt").find("is not loaded") != std::string::npos, "status says why");
}

static void scenarioNoConfig() {
    Env e = setup("nocfg", "");
    CHECK(!modLoad(e), "PLMod_Load must fail without dih.cfg");
}

// Kotlin-built mod (DihModBuilder) installed under $DIH_E2E_DIR by run_e2e.sh
static void scenarioBuiltByApp() {
    const std::string dir = getenv("DIH_E2E_DIR");
    Env e;
    e.assets = dir + "/assets";
    e.modRoot = dir + "/mods/dih-client";
    e.game = dlopen((gGameDir + "/libminecraftpe.so").c_str(), RTLD_NOW | RTLD_GLOBAL);
    e.stream = (StreamFn) dlsym(e.game, "game_read_stream");
    e.mod = dlopen((e.modRoot + "/libdihclient.so").c_str(), RTLD_NOW);
    if (!e.game || !e.mod) {
        fprintf(stderr, "dlopen: %s\n", dlerror());
        exit(2);
    }
    e.load = (LoadFn) dlsym(e.mod, "PLMod_Load");
    CHECK(modLoad(e), "PLMod_Load of the app-built mod");
    auto readAll = [&](const char *path) {
        using Fn = int (*)(const char *, const char *, char *, int);
        static char big[1 << 20];
        int n = ((Fn) dlsym(e.game, "game_read_buffer"))(e.assets.c_str(), path, big, sizeof big);
        return n < 0 ? std::string() : std::string(big, (size_t) n);
    };
    auto fileBytes = [](const std::string &p) {
        std::ifstream in(p, std::ios::binary);
        return std::string((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    };
    CHECK(readAll("renderer/materials/Upscaling.material.bin") == fileBytes(dir + "/expect-upscaling.bin"),
          "GSR material from the app-built mod is served");
    CHECK(readAll("renderer/materials/RenderChunk.material.bin") == fileBytes(dir + "/expect-renderchunk.bin"),
          "shader pack material from the app-built mod is served");
    using FlushFn = void (*)();
    ((FlushFn) dlsym(e.mod, "DihClient_FlushStatus"))();
    fprintf(stderr, "%s", readText(e.modRoot + "/dih_status.txt").c_str());
}

static int runIsolated(const char *name, const std::function<void()> &fn) {
    fprintf(stderr, "== %s\n", name);
    pid_t pid = fork();
    if (pid == 0) {
        fn();
        _exit(gFailures == 0 ? 0 : 1);
    }
    int status = 0;
    waitpid(pid, &status, 0);
    const bool ok = WIFEXITED(status) && WEXITSTATUS(status) == 0;
    fprintf(stderr, "   %s\n", ok ? "ok" : "FAILED");
    return ok ? 0 : 1;
}

int main(int argc, char **argv) {
    if (argc < 4) {
        fprintf(stderr, "usage: %s <workdir> <game lib dir> <mod lib>\n", argv[0]);
        return 2;
    }
    gWork = argv[1];
    gGameDir = argv[2];
    gModLib = argv[3];
    int failed = 0;
    // same reference vector as the Kotlin side (DihModBuilderTest): both must agree on the hash
    if (fnv("hello") != 0xa430d84680aabd0bULL) {
        fprintf(stderr, "FAIL fnv1a64 reference vector\n");
        failed++;
    }
    if (getenv("DIH_E2E_DIR")) {
        failed += runIsolated("mod built by the Kotlin DihModBuilder", scenarioBuiltByApp);
        fprintf(stderr, failed ? "%d scenario(s) FAILED\n" : "all scenarios passed\n", failed);
        return failed ? 1 : 0;
    }
    failed += runIsolated("serve materials (all read paths, disable/enable/unload)", scenarioServe);
    failed += runIsolated("GSR skipped on game version mismatch", scenarioMismatch);
    failed += runIsolated("game library not loaded", scenarioNoGame);
    failed += runIsolated("missing dih.cfg", scenarioNoConfig);
    fprintf(stderr, failed ? "%d scenario(s) FAILED\n" : "all scenarios passed\n", failed);
    return failed ? 1 : 0;
}
