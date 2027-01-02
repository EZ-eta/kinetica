/*
 * Kinetica, a two-thumb gesture keyboard for Android.
 * Copyright (C) 2026 Elia Zanella and the Kinetica contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * The JNI bridge between SpeechNative (Kotlin) and tinyasr's C API (native/tinyasr/include). It
 * holds no state of its own but the last error of the calling thread: every handle lives on the
 * Kotlin side as a long, and each call only passes it through.
 */
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "tinyasr.h"
#include "tinylid.h"

#define ERR_LEN 512

static __thread char last_error[ERR_LEN];

/* UTF-8 bytes, not a jstring: NewStringUTF reads modified UTF-8, which a character outside the
 * Basic Multilingual Plane would break. Kotlin decodes these as UTF-8. */
static jbyteArray bytes_of(JNIEnv *env, const char *text) {
    if (text == NULL) return NULL;
    jsize n = (jsize) strlen(text);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *) text);
    return out;
}

static void set_error(const char *what) {
    snprintf(last_error, sizeof last_error, "%s", what ? what : "");
}

#define JFN(name) Java_com_kinetica_keyboard_speech_SpeechNative_##name

JNIEXPORT jint JNICALL JFN(version)(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return (jint) tinyasr_version();
}

JNIEXPORT jbyteArray JNICALL JFN(lastError)(JNIEnv *env, jclass cls) {
    (void) cls;
    return bytes_of(env, last_error);
}

/*
 * Pins the calling thread to the fastest cores (cpu_capacity within 90% of the largest), as
 * tinyasr.h advises for Android, and returns how many there are; 0 when the phone does not say,
 * and nothing is pinned then. tinyasr's own worker threads inherit the affinity.
 */
JNIEXPORT jint JNICALL JFN(pinBigCores)(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    static int cap[CPU_SETSIZE];
    int n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    }
    if (big > 0 && sched_setaffinity(0, sizeof set, &set) != 0) return 0;
    return big;
}

JNIEXPORT jlong JNICALL JFN(load)(JNIEnv *env, jclass cls, jstring asr, jstring vad) {
    (void) cls;
    if (asr == NULL || vad == NULL) { set_error("no model file"); return 0; }
    const char *asr_path = (*env)->GetStringUTFChars(env, asr, NULL);
    const char *vad_path = (*env)->GetStringUTFChars(env, vad, NULL);
    char err[ERR_LEN] = {0};
    tinyasr_models *m = NULL;
    if (asr_path != NULL && vad_path != NULL) m = tinyasr_load_file(asr_path, vad_path, err, sizeof err);
    if (asr_path != NULL) (*env)->ReleaseStringUTFChars(env, asr, asr_path);
    if (vad_path != NULL) (*env)->ReleaseStringUTFChars(env, vad, vad_path);
    set_error(m == NULL ? (err[0] ? err : "the model did not load") : "");
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL JFN(setThreads)(JNIEnv *env, jclass cls, jlong models, jint threads) {
    (void) env; (void) cls;
    tinyasr_set_threads((tinyasr_models *) (intptr_t) models, threads > 0 ? (uint32_t) threads : 1u);
}

/* The model's language codes, comma-separated, in its order. */
JNIEXPORT jbyteArray JNICALL JFN(languages)(JNIEnv *env, jclass cls, jlong models) {
    (void) cls;
    const tinyasr_models *m = (const tinyasr_models *) (intptr_t) models;
    char out[1024];
    size_t used = 0;
    out[0] = '\0';
    uint32_t count = tinyasr_lang_count(m);
    for (uint32_t i = 0; i < count; i++) {
        const char *code = tinyasr_lang(m, i);
        if (code == NULL) continue;
        int w = snprintf(out + used, sizeof out - used, "%s%s", used ? "," : "", code);
        if (w < 0 || (size_t) w >= sizeof out - used) break;
        used += (size_t) w;
    }
    return bytes_of(env, out);
}

JNIEXPORT jlong JNICALL JFN(sessionNew)(JNIEnv *env, jclass cls, jlong models, jstring lang) {
    (void) cls;
    if (lang == NULL) { set_error("no language"); return 0; }
    const char *code = (*env)->GetStringUTFChars(env, lang, NULL);
    if (code == NULL) { set_error("no language"); return 0; }
    char err[ERR_LEN] = {0};
    tinyasr_session *s = tinyasr_session_new((const tinyasr_models *) (intptr_t) models, code, NULL, 0, 0, err,
                                             sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, code);
    set_error(s == NULL ? (err[0] ? err : "the session did not start") : "");
    return (jlong) (intptr_t) s;
}

/*
 * Biases the session towards rare words in text, UTF-8 bytes (the user's own learned words);
 * tinyasr drops the words its model already knows as one piece and keeps the rarest few. Empty or
 * null clears it.
 */
JNIEXPORT void JNICALL JFN(setContext)(JNIEnv *env, jclass cls, jlong session, jbyteArray text) {
    (void) cls;
    tinyasr_session *s = (tinyasr_session *) (intptr_t) session;
    if (text == NULL) { tinyasr_session_set_context(s, NULL, NULL, NULL, 0.0f); return; }
    jsize n = (*env)->GetArrayLength(env, text);
    char *words = malloc((size_t) n + 1);
    if (words == NULL) return;
    (*env)->GetByteArrayRegion(env, text, 0, n, (jbyte *) words);
    words[n] = '\0';
    tinyasr_session_set_context(s, NULL, words, NULL, 0.0f);
    free(words);
}

/* Pushes the first n samples of pcm (16 kHz mono, [-1, 1]) and returns the events, a JSON array. */
JNIEXPORT jbyteArray JNICALL JFN(push)(JNIEnv *env, jclass cls, jlong session, jfloatArray pcm, jint n) {
    (void) cls;
    if (pcm == NULL || n <= 0) return NULL;
    jsize len = (*env)->GetArrayLength(env, pcm);
    if (n > len) n = len;
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (samples == NULL) return NULL;
    const char *events = tinyasr_session_push((tinyasr_session *) (intptr_t) session, samples, (size_t) n);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    return bytes_of(env, events);
}

JNIEXPORT jbyteArray JNICALL JFN(finish)(JNIEnv *env, jclass cls, jlong session) {
    (void) cls;
    const char *events = tinyasr_session_finish((tinyasr_session *) (intptr_t) session);
    return bytes_of(env, events);
}

JNIEXPORT void JNICALL JFN(sessionFree)(JNIEnv *env, jclass cls, jlong session) {
    (void) env; (void) cls;
    tinyasr_session_free((tinyasr_session *) (intptr_t) session);
}

JNIEXPORT void JNICALL JFN(free)(JNIEnv *env, jclass cls, jlong models) {
    (void) env; (void) cls;
    tinyasr_free((tinyasr_models *) (intptr_t) models);
}

/* A whole file read into memory, for tinylid, which loads from bytes; NULL on failure. */
static uint8_t *read_file(JNIEnv *env, jstring path, size_t *len) {
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p == NULL) return NULL;
    FILE *f = fopen(p, "rb");
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (f == NULL) return NULL;
    uint8_t *data = NULL;
    long size = -1;
    if (fseek(f, 0, SEEK_END) == 0) size = ftell(f);
    if (size > 0 && fseek(f, 0, SEEK_SET) == 0) {
        data = malloc((size_t) size);
        if (data != NULL && fread(data, 1, (size_t) size, f) != (size_t) size) {
            free(data);
            data = NULL;
        }
    }
    fclose(f);
    if (data != NULL) *len = (size_t) size;
    return data;
}

/* The language detector (tinylid.bin) with the speech detector, so it hears only speech; 0 on failure. */
JNIEXPORT jlong JNICALL JFN(lidLoad)(JNIEnv *env, jclass cls, jstring lid, jstring vad, jint threads) {
    (void) cls;
    if (lid == NULL || vad == NULL) { set_error("no language detector file"); return 0; }
    size_t lid_len = 0, vad_len = 0;
    uint8_t *lid_bytes = read_file(env, lid, &lid_len);
    uint8_t *vad_bytes = read_file(env, vad, &vad_len);
    TinylidModel *m = NULL;
    if (lid_bytes != NULL && vad_bytes != NULL) {
        m = tinylid_load(lid_bytes, lid_len);
        if (m != NULL && tinylid_set_vad(m, vad_bytes, vad_len) != 0) {
            tinylid_free(m);
            m = NULL;
        }
        if (m != NULL) tinylid_set_threads(m, threads > 0 ? (uint32_t) threads : 1u);
    }
    free(lid_bytes);
    free(vad_bytes);
    set_error(m == NULL ? "the language detector did not load" : "");
    return (jlong) (intptr_t) m;
}

/*
 * Which of the comma-separated candidates is spoken in the first n samples: "code p", or NULL when
 * no speech is heard yet.
 */
JNIEXPORT jbyteArray JNICALL JFN(lidDetect)(JNIEnv *env, jclass cls, jlong lid, jfloatArray pcm, jint n,
                                            jstring candidates) {
    (void) cls;
    if (pcm == NULL || candidates == NULL || n <= 0) return NULL;
    jsize len = (*env)->GetArrayLength(env, pcm);
    if (n > len) n = len;
    const char *codes = (*env)->GetStringUTFChars(env, candidates, NULL);
    if (codes == NULL) return NULL;
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    char lang[32] = {0};
    float p = 0.0f;
    int32_t found = 0;
    if (samples != NULL) {
        found = tinylid_detect((const TinylidModel *) (intptr_t) lid, samples, (size_t) n, codes, lang, sizeof lang, &p);
        (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    }
    (*env)->ReleaseStringUTFChars(env, candidates, codes);
    if (found != 1) return NULL;
    char out[64];
    snprintf(out, sizeof out, "%s %.3f", lang, (double) p);
    return bytes_of(env, out);
}

JNIEXPORT void JNICALL JFN(lidFree)(JNIEnv *env, jclass cls, jlong lid) {
    (void) env; (void) cls;
    tinylid_free((TinylidModel *) (intptr_t) lid);
}
