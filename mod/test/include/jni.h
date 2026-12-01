/* Minimal stand-in so the host test can build without a JDK. */
#pragma once
typedef int jint;
typedef struct _JavaVM JavaVM;
#define JNI_VERSION_1_6 0x00010006
