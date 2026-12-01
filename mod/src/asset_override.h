// Serves replacement files for assets the game reads from its APK (renderer/materials/*.material.bin).
#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace dih {

struct OverrideRule {
    std::string name;        // asset file name, e.g. "Upscaling.material.bin"
    std::string file;        // replacement file, absolute path
    std::string label;       // shown in the status log, e.g. "GSR" or a shader pack name
    bool hasExpectation = false;
    uint64_t expectSize = 0; // the game's original must match these, otherwise the rule is skipped
    uint64_t expectFnv = 0;
};

uint64_t fnv1a64(const void *data, size_t size);

/** Parses dih.cfg. Relative file paths are resolved against @p modRoot. */
std::vector<OverrideRule> parseConfig(const std::string &text, const std::string &modRoot,
                                      std::vector<std::string> *errors);

/**
 * Hooks the game's asset functions. @p androidLib is the library that defines the AAsset API
 * ("libandroid.so" on devices). Returns false and fills @p error when hooking is impossible.
 */
bool installAssetOverrides(const char *gameLib, const char *androidLib, std::vector<OverrideRule> rules,
                           std::string *error);
/** Stops/starts serving replacements (hooks stay installed). */
void setAssetOverridesActive(bool active);
/** Stops serving and unhooks once no served file is still open. */
void removeAssetOverrides();

/** Thread-safe status lines collected since load (hook results, served files, skips). */
std::vector<std::string> statusLines();
void addStatus(const std::string &line);

} // namespace dih
