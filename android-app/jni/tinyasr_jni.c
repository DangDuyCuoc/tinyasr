#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include "tinyasr.h"

#define LOG_TAG "TinyASR-JNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static __thread char g_last_err[512] = {0};

static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE];
    int n = 0, max_cap = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max_cap) max_cap = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max_cap > 0 && cap[i] * 10 >= max_cap * 9) {
            CPU_SET(i, &set);
            big++;
        }
    }
    if (big > 0) {
        sched_setaffinity(0, sizeof(set), &set);
    }
    return big;
}

JNIEXPORT jint JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeVersion(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)tinyasr_version();
}

JNIEXPORT jstring JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeLastError(JNIEnv *env, jclass clazz) {
    (void)clazz;
    return (*env)->NewStringUTF(env, g_last_err);
}

JNIEXPORT jlong JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeLoadModel(
        JNIEnv *env, jclass clazz,
        jstring jAsrPath, jstring jVadPath, jstring jParaPath) {
    (void)clazz;
    g_last_err[0] = '\0';

    if (!jAsrPath || !jVadPath) {
        snprintf(g_last_err, sizeof(g_last_err), "ASR or VAD path is null");
        return 0;
    }

    const char *asr_path = (*env)->GetStringUTFChars(env, jAsrPath, NULL);
    const char *vad_path = (*env)->GetStringUTFChars(env, jVadPath, NULL);

    int big = pin_to_big_cores();
    LOGI("Loading model: %s (big cores=%d)", asr_path, big);

    tinyasr_models *m = tinyasr_load_file(asr_path, vad_path, g_last_err, sizeof(g_last_err));

    (*env)->ReleaseStringUTFChars(env, jAsrPath, asr_path);
    (*env)->ReleaseStringUTFChars(env, jVadPath, vad_path);

    if (!m) {
        LOGE("tinyasr_load_file failed: %s", g_last_err);
        return 0;
    }

    uint32_t threads = (big > 0 && big <= 4) ? (uint32_t)big : 2;
    tinyasr_set_threads(m, threads);

    if (jParaPath != NULL) {
        const char *para_path = (*env)->GetStringUTFChars(env, jParaPath, NULL);
        if (para_path && para_path[0] != '\0') {
            char para_err[256] = {0};
            if (!tinyasr_set_para_file(m, para_path, para_err, sizeof(para_err))) {
                LOGE("tinyasr_set_para_file warning: %s", para_err);
            } else {
                LOGI("Loaded paragraph model: %s", para_path);
            }
        }
        (*env)->ReleaseStringUTFChars(env, jParaPath, para_path);
    }

    return (jlong)(uintptr_t)m;
}

JNIEXPORT void JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeFreeModel(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    if (handle != 0) {
        tinyasr_free((tinyasr_models *)(uintptr_t)handle);
    }
}

JNIEXPORT jlong JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeSessionNew(
        JNIEnv *env, jclass clazz,
        jlong modelHandle, jstring jLang, jint beam, jboolean lowCpu) {
    (void)clazz;
    g_last_err[0] = '\0';
    if (modelHandle == 0 || !jLang) {
        snprintf(g_last_err, sizeof(g_last_err), "Invalid model or language");
        return 0;
    }
    pin_to_big_cores();
    const char *lang = (*env)->GetStringUTFChars(env, jLang, NULL);
    tinyasr_session *s = tinyasr_session_new(
            (const tinyasr_models *)(uintptr_t)modelHandle,
            lang,
            NULL,
            (uint32_t)beam,
            lowCpu ? 1 : 0,
            g_last_err,
            sizeof(g_last_err));
    (*env)->ReleaseStringUTFChars(env, jLang, lang);
    if (!s) {
        LOGE("tinyasr_session_new failed: %s", g_last_err);
        return 0;
    }
    return (jlong)(uintptr_t)s;
}

JNIEXPORT jstring JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeSessionPush(
        JNIEnv *env, jclass clazz,
        jlong sessionHandle, jfloatArray jPcm, jint length) {
    (void)clazz;
    if (sessionHandle == 0 || !jPcm || length <= 0) return NULL;
    jfloat *pcm = (*env)->GetFloatArrayElements(env, jPcm, NULL);
    if (!pcm) return NULL;
    const char *json = tinyasr_session_push((tinyasr_session *)(uintptr_t)sessionHandle, pcm, (size_t)length);
    (*env)->ReleaseFloatArrayElements(env, jPcm, pcm, JNI_ABORT);
    if (!json) return NULL;
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeSessionFinish(
        JNIEnv *env, jclass clazz, jlong sessionHandle) {
    (void)clazz;
    if (sessionHandle == 0) return NULL;
    const char *json = tinyasr_session_finish((tinyasr_session *)(uintptr_t)sessionHandle);
    if (!json) return NULL;
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT void JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeSessionFree(
        JNIEnv *env, jclass clazz, jlong sessionHandle) {
    (void)env;
    (void)clazz;
    if (sessionHandle != 0) {
        tinyasr_session_free((tinyasr_session *)(uintptr_t)sessionHandle);
    }
}

JNIEXPORT jlong JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeFileNew(
        JNIEnv *env, jclass clazz, jlong modelHandle, jstring jLang, jint beam) {
    (void)clazz;
    g_last_err[0] = '\0';
    if (modelHandle == 0 || !jLang) return 0;
    pin_to_big_cores();
    const char *lang = (*env)->GetStringUTFChars(env, jLang, NULL);
    tinyasr_file *f = tinyasr_file_new(
            (const tinyasr_models *)(uintptr_t)modelHandle,
            lang,
            (uint32_t)beam,
            g_last_err,
            sizeof(g_last_err));
    (*env)->ReleaseStringUTFChars(env, jLang, lang);
    if (!f) {
        LOGE("tinyasr_file_new failed: %s", g_last_err);
        return 0;
    }
    return (jlong)(uintptr_t)f;
}

JNIEXPORT void JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeFilePush(
        JNIEnv *env, jclass clazz, jlong fileHandle, jfloatArray jPcm, jint length) {
    (void)clazz;
    if (fileHandle == 0 || !jPcm || length <= 0) return;
    jfloat *pcm = (*env)->GetFloatArrayElements(env, jPcm, NULL);
    if (!pcm) return;
    tinyasr_file_push((tinyasr_file *)(uintptr_t)fileHandle, pcm, (size_t)length);
    (*env)->ReleaseFloatArrayElements(env, jPcm, pcm, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeFileFinish(
        JNIEnv *env, jclass clazz, jlong fileHandle) {
    (void)env;
    (void)clazz;
    if (fileHandle != 0) {
        tinyasr_file_finish((tinyasr_file *)(uintptr_t)fileHandle);
    }
}

JNIEXPORT jstring JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeFileNext(
        JNIEnv *env, jclass clazz, jlong fileHandle) {
    (void)clazz;
    if (fileHandle == 0) return NULL;
    const char *json = tinyasr_file_next((tinyasr_file *)(uintptr_t)fileHandle);
    if (!json) return NULL;
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT void JNICALL
Java_com_tinyasr_app_TinyAsrNative_nativeFileFree(
        JNIEnv *env, jclass clazz, jlong fileHandle) {
    (void)env;
    (void)clazz;
    if (fileHandle != 0) {
        tinyasr_file_free((tinyasr_file *)(uintptr_t)fileHandle);
    }
}
