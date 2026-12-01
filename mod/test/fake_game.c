/* Host stand-in for libminecraftpe.so: reads assets through the AAsset API like the game does. */
#define _GNU_SOURCE
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>

typedef struct AAssetManager AAssetManager;
typedef struct AAsset AAsset;
AAsset *AAssetManager_open(AAssetManager *, const char *, int);
int AAsset_read(AAsset *, void *, size_t);
off64_t AAsset_seek64(AAsset *, off64_t, int);
void AAsset_close(AAsset *);
const void *AAsset_getBuffer(AAsset *);
off_t AAsset_getLength(AAsset *);
off64_t AAsset_getLength64(AAsset *);
off64_t AAsset_getRemainingLength64(AAsset *);
int AAsset_openFileDescriptor64(AAsset *, off64_t *, off64_t *);

/* stream read: getLength + read loop */
int game_read_stream(AAssetManager *m, const char *name, char *out, int max) {
    AAsset *a = AAssetManager_open(m, name, 2);
    if (!a) return -1;
    int len = (int) AAsset_getLength(a), got = 0, n;
    if (len >= max) len = max - 1;
    while (got < len && (n = AAsset_read(a, out + got, (size_t) (len - got))) > 0) got += n;
    out[got] = 0;
    AAsset_close(a);
    return got;
}
/* buffer read: getLength64 + getBuffer */
int game_read_buffer(AAssetManager *m, const char *name, char *out, int max) {
    AAsset *a = AAssetManager_open(m, name, 3);
    if (!a) return -1;
    int len = (int) AAsset_getLength64(a);
    if (len >= max) len = max - 1;
    memcpy(out, AAsset_getBuffer(a), (size_t) len);
    out[len] = 0;
    AAsset_close(a);
    return len;
}
/* seek + remaining */
int game_read_from(AAssetManager *m, const char *name, int offset, char *out, int max) {
    AAsset *a = AAssetManager_open(m, name, 1);
    if (!a) return -1;
    if (AAsset_seek64(a, offset, SEEK_SET) != offset) { AAsset_close(a); return -2; }
    int len = (int) AAsset_getRemainingLength64(a);
    if (len >= max) len = max - 1;
    int got = AAsset_read(a, out, (size_t) len);
    out[got > 0 ? got : 0] = 0;
    AAsset_close(a);
    return got;
}
/* file descriptor */
int game_read_fd(AAssetManager *m, const char *name, char *out, int max) {
    AAsset *a = AAssetManager_open(m, name, 3);
    if (!a) return -1;
    off64_t start = 0, length = 0;
    int fd = AAsset_openFileDescriptor64(a, &start, &length);
    AAsset_close(a);
    if (fd < 0) return -3;
    int len = (int) length < max - 1 ? (int) length : max - 1;
    int got = (int) pread(fd, out, (size_t) len, start);
    close(fd);
    out[got > 0 ? got : 0] = 0;
    return got;
}
