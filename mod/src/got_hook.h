// Import-table (GOT) hooking for an already loaded shared library.
//
// Every call a library makes to a function in another library goes through a pointer in its
// global offset table. Replacing that pointer redirects the library's calls without touching
// any code, which keeps this independent of the Minecraft version (no byte signatures).
#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace dih {

struct GotPatch {
    void **slot;
    void *previous;
};

class GotHooker {
public:
    /** @param moduleBaseName file name of the library to patch, e.g. "libminecraftpe.so" */
    explicit GotHooker(std::string moduleBaseName);

    /** True when the module is loaded and its dynamic section could be read. */
    bool locate();

    /**
     * Points every import slot of @p symbol inside the module to @p replacement.
     * @param resolved address the symbol normally resolves to (used as a fallback search key)
     * @param previousOut receives the value the first slot held before patching (the function to
     *        call to continue the chain); untouched when nothing was patched
     * @return number of slots patched
     */
    int hook(const char *symbol, void *replacement, void *resolved, void **previousOut);

    /** True when @p symbol appears in the module's relocation tables (i.e. it is imported). */
    bool imports(const char *symbol) const;

    /** Restores every slot changed by this hooker. */
    void unhookAll();

    const std::string &modulePath() const { return path_; }

private:
    std::vector<void **> slotsByName(const char *symbol) const;
    std::vector<void **> slotsByValue(void *value) const;
    bool writeSlot(void **slot, void *value) const;
    bool inRelro(const void *addr) const;

    std::string base_;
    std::string path_;
    uintptr_t bias_ = 0;
    const void *phdr_ = nullptr;
    int phnum_ = 0;

    // dynamic section info
    const void *symtab_ = nullptr;
    const char *strtab_ = nullptr;
    struct RelTable {
        const void *data = nullptr;
        size_t bytes = 0;
        bool rela = true;
    };
    std::vector<RelTable> tables_;
    std::vector<GotPatch> patches_;
};

} // namespace dih
