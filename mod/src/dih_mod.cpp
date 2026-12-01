// Dih Client: native mod entry points for LeviLauncher for Android.
//
// LeviLauncher loads libminecraftpe.so first, then System.load()s each enabled mod and calls its
// exported PLMod_Load with the mod's info (C ABI below). At that point the game has not read any
// of its renderer materials yet, so hooking its asset reads here makes every
// renderer/materials/*.material.bin listed in dih.cfg come from this mod's folder: shader packs
// and Snapdragon GSR.

#include "asset_override.h"

#include <jni.h>

#include <cstddef>
#include <cstdint>
#include <fstream>
#include <sstream>
#include <string>

#ifndef DIH_GAME_LIB
#define DIH_GAME_LIB "libminecraftpe.so"
#endif
#ifndef DIH_ANDROID_LIB
#define DIH_ANDROID_LIB "libandroid.so"
#endif
#ifndef DIH_VERSION
#define DIH_VERSION "dev"
#endif

extern "C" {
// Layout of the info struct LeviLauncher passes to native mods (versioned by `size`).
struct PLModInfo {
    uint32_t size;
    const char *mod_id;
    const char *display_name;
    const char *author;
    const char *version;
    const char *entry_path;
    const char *entry_file_name;
    const char *library_path;
    const char *icon_path;
    const char *manifest_path;
    const char *mod_root_path;
};
}

namespace {

std::string gModRoot;

bool hasField(const PLModInfo *info, size_t offset) {
    return info && info->size >= offset + sizeof(const char *);
}

std::string modRootFrom(const PLModInfo *info) {
    if (hasField(info, offsetof(PLModInfo, mod_root_path)) && info->mod_root_path && *info->mod_root_path) {
        return info->mod_root_path;
    }
    if (hasField(info, offsetof(PLModInfo, manifest_path)) && info->manifest_path && *info->manifest_path) {
        std::string m = info->manifest_path;
        size_t slash = m.find_last_of('/');
        if (slash != std::string::npos) return m.substr(0, slash);
    }
    return "";
}

void writeStatusFile() {
    if (gModRoot.empty()) return;
    std::ofstream out(gModRoot + "/dih_status.txt", std::ios::trunc);
    if (!out) return;
    out << "Dih Client " << DIH_VERSION << " status\n";
    for (const auto &line : dih::statusLines()) out << line << "\n";
}

} // namespace

extern "C" {

__attribute__((visibility("default"))) jint JNI_OnLoad(JavaVM *, void *) {
    dih::addStatus(std::string("Dih Client ") + DIH_VERSION + " library loaded");
    return JNI_VERSION_1_6;
}

__attribute__((visibility("default"))) bool PLMod_Load(JavaVM *, const PLModInfo *info) {
    gModRoot = modRootFrom(info);
    if (gModRoot.empty()) {
        dih::addStatus("ERROR: LeviLauncher did not provide the mod folder");
        return false;
    }

    std::ifstream cfgFile(gModRoot + "/dih.cfg");
    if (!cfgFile) {
        dih::addStatus("ERROR: dih.cfg missing in " + gModRoot);
        writeStatusFile();
        return false;
    }
    std::stringstream text;
    text << cfgFile.rdbuf();

    std::vector<std::string> errors;
    auto rules = dih::parseConfig(text.str(), gModRoot, &errors);
    for (const auto &e : errors) dih::addStatus("config: " + e);
    for (const auto &r : rules) dih::addStatus("rule " + r.name + " <- " + r.label);

    std::string error;
    const bool ok = dih::installAssetOverrides(DIH_GAME_LIB, DIH_ANDROID_LIB, rules, &error);
    if (!ok) dih::addStatus("ERROR: " + error);
    writeStatusFile();
    return ok;
}

__attribute__((visibility("default"))) bool PLMod_Enable() {
    dih::setAssetOverridesActive(true);
    writeStatusFile();
    return true;
}

__attribute__((visibility("default"))) bool PLMod_Disable() {
    dih::setAssetOverridesActive(false);
    writeStatusFile();
    return true;
}

__attribute__((visibility("default"))) bool PLMod_Unload() {
    dih::removeAssetOverrides();
    writeStatusFile();
    return true;
}

/** For tests and the in-game status: rewrites dih_status.txt with everything logged so far. */
__attribute__((visibility("default"))) void DihClient_FlushStatus() { writeStatusFile(); }

} // extern "C"
