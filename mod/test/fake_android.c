/* Host stand-in for Android's libandroid.so asset API. The "AAssetManager" is a directory path. */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>

typedef struct AAssetManager AAssetManager;
typedef struct AAsset { unsigned char *data; off64_t size; off64_t pos; } AAsset;

AAsset *AAssetManager_open(AAssetManager *mgr, const char *name, int mode) {
    (void) mode;
    char path[4096];
    snprintf(path, sizeof path, "%s/%s", (const char *) mgr, name);
    FILE *f = fopen(path, "rb");
    if (!f) return NULL;
    AAsset *a = calloc(1, sizeof *a);
    fseek(f, 0, SEEK_END);
    a->size = ftell(f);
    fseek(f, 0, SEEK_SET);
    a->data = malloc(a->size ? a->size : 1);
    if (fread(a->data, 1, a->size, f) != (size_t) a->size) { fclose(f); return NULL; }
    fclose(f);
    return a;
}
int AAsset_read(AAsset *a, void *buf, size_t count) {
    off64_t left = a->size - a->pos;
    size_t n = count < (size_t) left ? count : (size_t) left;
    memcpy(buf, a->data + a->pos, n);
    a->pos += n;
    return (int) n;
}
off64_t AAsset_seek64(AAsset *a, off64_t off, int whence) {
    off64_t t = whence == SEEK_SET ? off : whence == SEEK_CUR ? a->pos + off : a->size + off;
    if (t < 0 || t > a->size) return -1;
    return a->pos = t;
}
off_t AAsset_seek(AAsset *a, off_t off, int whence) { return (off_t) AAsset_seek64(a, off, whence); }
void AAsset_close(AAsset *a) { free(a->data); free(a); }
const void *AAsset_getBuffer(AAsset *a) { return a->data; }
off_t AAsset_getLength(AAsset *a) { return (off_t) a->size; }
off64_t AAsset_getLength64(AAsset *a) { return a->size; }
off_t AAsset_getRemainingLength(AAsset *a) { return (off_t) (a->size - a->pos); }
off64_t AAsset_getRemainingLength64(AAsset *a) { return a->size - a->pos; }
int AAsset_openFileDescriptor(AAsset *a, off_t *s, off_t *l) { (void) a; (void) s; (void) l; return -1; }
int AAsset_openFileDescriptor64(AAsset *a, off64_t *s, off64_t *l) { (void) a; (void) s; (void) l; return -1; }
int AAsset_isAllocated(AAsset *a) { (void) a; return 1; }
