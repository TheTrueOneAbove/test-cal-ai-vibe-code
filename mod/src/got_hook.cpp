#include "got_hook.h"

#include <cstring>
#include <elf.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>

#include <algorithm>

namespace dih {
namespace {

#if defined(__aarch64__)
constexpr unsigned kJumpSlot = R_AARCH64_JUMP_SLOT;
constexpr unsigned kGlobDat = R_AARCH64_GLOB_DAT;
constexpr unsigned kAbs = R_AARCH64_ABS64;
#elif defined(__x86_64__)
constexpr unsigned kJumpSlot = R_X86_64_JUMP_SLOT;
constexpr unsigned kGlobDat = R_X86_64_GLOB_DAT;
constexpr unsigned kAbs = R_X86_64_64;
#elif defined(__arm__)
constexpr unsigned kJumpSlot = R_ARM_JUMP_SLOT;
constexpr unsigned kGlobDat = R_ARM_GLOB_DAT;
constexpr unsigned kAbs = R_ARM_ABS32;
#elif defined(__i386__)
constexpr unsigned kJumpSlot = R_386_JMP_SLOT;
constexpr unsigned kGlobDat = R_386_GLOB_DAT;
constexpr unsigned kAbs = R_386_32;
#else
#error "unsupported architecture"
#endif

#if defined(__LP64__)
#define DIH_R_SYM ELF64_R_SYM
#define DIH_R_TYPE ELF64_R_TYPE
#else
#define DIH_R_SYM ELF32_R_SYM
#define DIH_R_TYPE ELF32_R_TYPE
#endif

struct FindCtx {
    const std::string *base;
    std::string path;
    uintptr_t bias = 0;
    const ElfW(Phdr) *phdr = nullptr;
    int phnum = 0;
    bool found = false;
};

int findCallback(struct dl_phdr_info *info, size_t, void *data) {
    auto *ctx = static_cast<FindCtx *>(data);
    if (!info->dlpi_name || !*info->dlpi_name) return 0;
    const char *name = info->dlpi_name;
    const char *slash = strrchr(name, '/');
    const char *file = slash ? slash + 1 : name;
    if (*ctx->base == file) {
        ctx->path = name;
        ctx->bias = info->dlpi_addr;
        ctx->phdr = info->dlpi_phdr;
        ctx->phnum = info->dlpi_phnum;
        ctx->found = true;
        return 1;
    }
    return 0;
}

size_t pageSize() {
    static const size_t size = static_cast<size_t>(sysconf(_SC_PAGESIZE));
    return size;
}

} // namespace

GotHooker::GotHooker(std::string moduleBaseName) : base_(std::move(moduleBaseName)) {}

bool GotHooker::locate() {
    FindCtx ctx;
    ctx.base = &base_;
    dl_iterate_phdr(findCallback, &ctx);
    if (!ctx.found) return false;
    path_ = ctx.path;
    bias_ = ctx.bias;
    phdr_ = ctx.phdr;
    phnum_ = ctx.phnum;

    const auto *phdr = static_cast<const ElfW(Phdr) *>(phdr_);
    const ElfW(Dyn) *dyn = nullptr;
    for (int i = 0; i < phnum_; i++) {
        if (phdr[i].p_type == PT_DYNAMIC) dyn = reinterpret_cast<const ElfW(Dyn) *>(bias_ + phdr[i].p_vaddr);
    }
    if (!dyn) return false;

    // bionic keeps d_ptr as link-time addresses, glibc relocates them in place
    auto ptr = [this](ElfW(Addr) v) -> uintptr_t { return v < bias_ ? bias_ + v : v; };

    RelTable jmprel, rela, rel;
    bool pltIsRela = true;
    for (const ElfW(Dyn) *d = dyn; d->d_tag != DT_NULL; d++) {
        switch (d->d_tag) {
            case DT_SYMTAB: symtab_ = reinterpret_cast<const void *>(ptr(d->d_un.d_ptr)); break;
            case DT_STRTAB: strtab_ = reinterpret_cast<const char *>(ptr(d->d_un.d_ptr)); break;
            case DT_JMPREL: jmprel.data = reinterpret_cast<const void *>(ptr(d->d_un.d_ptr)); break;
            case DT_PLTRELSZ: jmprel.bytes = d->d_un.d_val; break;
            case DT_PLTREL: pltIsRela = d->d_un.d_val == DT_RELA; break;
            case DT_RELA: rela.data = reinterpret_cast<const void *>(ptr(d->d_un.d_ptr)); break;
            case DT_RELASZ: rela.bytes = d->d_un.d_val; break;
            case DT_REL: rel.data = reinterpret_cast<const void *>(ptr(d->d_un.d_ptr)); break;
            case DT_RELSZ: rel.bytes = d->d_un.d_val; break;
            default: break;
        }
    }
    jmprel.rela = pltIsRela;
    rel.rela = false;
    tables_.clear();
    for (const RelTable &t : {jmprel, rela, rel}) {
        if (t.data && t.bytes) tables_.push_back(t);
    }
    return symtab_ && strtab_;
}

std::vector<void **> GotHooker::slotsByName(const char *symbol) const {
    std::vector<void **> out;
    const auto *syms = static_cast<const ElfW(Sym) *>(symtab_);
    for (const RelTable &t : tables_) {
        const size_t entry = t.rela ? sizeof(ElfW(Rela)) : sizeof(ElfW(Rel));
        const size_t count = t.bytes / entry;
        const auto *base = static_cast<const uint8_t *>(t.data);
        for (size_t i = 0; i < count; i++) {
            const auto *r = reinterpret_cast<const ElfW(Rel) *>(base + i * entry); // r_offset/r_info prefix is shared
            const unsigned type = DIH_R_TYPE(r->r_info);
            if (type != kJumpSlot && type != kGlobDat && type != kAbs) continue;
            const size_t symIndex = DIH_R_SYM(r->r_info);
            if (symIndex == 0) continue;
            if (strcmp(strtab_ + syms[symIndex].st_name, symbol) != 0) continue;
            auto **slot = reinterpret_cast<void **>(bias_ + r->r_offset);
            if (std::find(out.begin(), out.end(), slot) == out.end()) out.push_back(slot);
        }
    }
    return out;
}

std::vector<void **> GotHooker::slotsByValue(void *value) const {
    // Fallback for relocations we cannot read by name (e.g. Android packed relocations):
    // after loading, the GOT (inside the RELRO segment) holds the resolved address itself.
    std::vector<void **> out;
    if (!value) return out;
    const auto *phdr = static_cast<const ElfW(Phdr) *>(phdr_);
    for (int i = 0; i < phnum_; i++) {
        if (phdr[i].p_type != PT_GNU_RELRO) continue;
        auto start = (bias_ + phdr[i].p_vaddr + sizeof(void *) - 1) & ~(sizeof(void *) - 1);
        auto end = bias_ + phdr[i].p_vaddr + phdr[i].p_memsz;
        for (auto p = start; p + sizeof(void *) <= end; p += sizeof(void *)) {
            if (*reinterpret_cast<void **>(p) == value) out.push_back(reinterpret_cast<void **>(p));
        }
    }
    return out;
}

bool GotHooker::imports(const char *symbol) const { return !slotsByName(symbol).empty(); }

bool GotHooker::inRelro(const void *addr) const {
    const auto a = reinterpret_cast<uintptr_t>(addr);
    const auto *phdr = static_cast<const ElfW(Phdr) *>(phdr_);
    for (int i = 0; i < phnum_; i++) {
        if (phdr[i].p_type != PT_GNU_RELRO) continue;
        const uintptr_t s = bias_ + phdr[i].p_vaddr;
        if (a >= s && a < s + phdr[i].p_memsz) return true;
    }
    return false;
}

bool GotHooker::writeSlot(void **slot, void *value) const {
    const uintptr_t page = reinterpret_cast<uintptr_t>(slot) & ~(pageSize() - 1);
    if (mprotect(reinterpret_cast<void *>(page), pageSize(), PROT_READ | PROT_WRITE) != 0) return false;
    __atomic_store_n(slot, value, __ATOMIC_SEQ_CST);
    if (inRelro(slot)) mprotect(reinterpret_cast<void *>(page), pageSize(), PROT_READ);
    return true;
}

int GotHooker::hook(const char *symbol, void *replacement, void *resolved, void **previousOut) {
    std::vector<void **> slots = slotsByName(symbol);
    if (slots.empty()) slots = slotsByValue(resolved);
    int patched = 0;
    for (void **slot : slots) {
        void *prev = __atomic_load_n(slot, __ATOMIC_SEQ_CST);
        if (prev == replacement) continue;
        if (!writeSlot(slot, replacement)) continue;
        if (patched == 0 && previousOut) *previousOut = prev;
        patches_.push_back({slot, prev});
        patched++;
    }
    return patched;
}

void GotHooker::unhookAll() {
    for (auto it = patches_.rbegin(); it != patches_.rend(); ++it) writeSlot(it->slot, it->previous);
    patches_.clear();
}

} // namespace dih
