// Bridge between the Recorder app and whisper.cpp. Everything runs on the phone.
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <stdatomic.h>
#include <android/log.h>
#include "whisper.h"

#define TAG "RecorderWhisper"

static atomic_int cancelled = 0;

typedef struct {
    JNIEnv *env;
    jobject listener;
    jmethodID onProgress;
    jmethodID onSegment;
} callbacks;

static bool should_abort(void *user) {
    (void) user;
    return atomic_load(&cancelled) != 0;
}


/* Keeps only complete, valid UTF-8 characters: whisper can split one Devanagari letter across
   two segments, and NewStringUTF turns the broken bytes into junk characters. */
static jstring clean_utf8(JNIEnv *env, const char *in) {
    size_t n = strlen(in), o = 0;
    char *out = malloc(n + 1);
    if (!out) return (*env)->NewStringUTF(env, "");
    const unsigned char *s = (const unsigned char *) in;
    for (size_t i = 0; i < n;) {
        unsigned char c = s[i];
        size_t len = c < 0x80 ? 1 : (c >> 5) == 6 ? 2 : (c >> 4) == 14 ? 3 : 0;  /* no 4-byte: NewStringUTF needs modified UTF-8 */
        if (len == 0 || c == 0xC0 || c == 0xC1 || i + len > n) { i++; continue; }
        int ok = 1;
        for (size_t k = 1; k < len; k++) if ((s[i + k] & 0xC0) != 0x80) ok = 0;
        if (len == 3) {
            unsigned cp = ((c & 0x0F) << 12) | ((s[i + 1] & 0x3F) << 6) | (s[i + 2] & 0x3F);
            if (cp < 0x800 || (cp >= 0xD800 && cp <= 0xDFFF)) ok = 0;
        }
        if (!ok) { i++; continue; }
        memcpy(out + o, s + i, len);
        o += len;
        i += len;
    }
    out[o] = 0;
    jstring r = (*env)->NewStringUTF(env, out);
    free(out);
    return r;
}

static void on_progress(struct whisper_context *ctx, struct whisper_state *state, int progress, void *user) {
    (void) ctx;
    (void) state;
    callbacks *cb = (callbacks *) user;
    if (cb->listener) (*cb->env)->CallVoidMethod(cb->env, cb->listener, cb->onProgress, progress);
}

static void on_segment(struct whisper_context *ctx, struct whisper_state *state, int n_new, void *user) {
    (void) state;
    callbacks *cb = (callbacks *) user;
    if (!cb->listener) return;
    int n = whisper_full_n_segments(ctx);
    for (int i = n - n_new; i < n; i++) {
        jstring t = clean_utf8(cb->env, whisper_full_get_segment_text(ctx, i));
        (*cb->env)->CallVoidMethod(cb->env, cb->listener, cb->onSegment,
                                   (jlong) whisper_full_get_segment_t0(ctx, i) * 10,
                                   (jlong) whisper_full_get_segment_t1(ctx, i) * 10, t);
        (*cb->env)->DeleteLocalRef(cb->env, t);
    }
}

JNIEXPORT jlong JNICALL
Java_com_local_recorder_Whisper_load(JNIEnv *env, jclass cls, jstring path) {
    (void) cls;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    struct whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    struct whisper_context *ctx = whisper_init_from_file_with_params(p, cp);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return (jlong) ctx;
}

JNIEXPORT void JNICALL
Java_com_local_recorder_Whisper_free(JNIEnv *env, jclass cls, jlong ctx) {
    (void) env;
    (void) cls;
    if (ctx) whisper_free((struct whisper_context *) ctx);
}

JNIEXPORT void JNICALL
Java_com_local_recorder_Whisper_cancel(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    atomic_store(&cancelled, 1);
}

/**
 * Transcribes 16 kHz mono audio. language is a code such as "hi" or "en", or "auto" to detect it.
 * Returns the language used (its code), or null if it failed or was cancelled.
 */
JNIEXPORT jstring JNICALL
Java_com_local_recorder_Whisper_run(JNIEnv *env, jclass cls, jlong handle, jfloatArray audio, jstring language,
                                    jboolean translate, jint threads, jstring prompt, jobject listener) {
    (void) cls;
    struct whisper_context *ctx = (struct whisper_context *) handle;
    if (!ctx) return NULL;
    atomic_store(&cancelled, 0);

    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    const char *hint = prompt ? (*env)->GetStringUTFChars(env, prompt, NULL) : NULL;
    jfloat *pcm = (*env)->GetFloatArrayElements(env, audio, NULL);
    jsize n = (*env)->GetArrayLength(env, audio);

    callbacks cb;
    cb.env = env;
    cb.listener = listener;
    jclass lc = listener ? (*env)->GetObjectClass(env, listener) : NULL;
    cb.onProgress = lc ? (*env)->GetMethodID(env, lc, "onProgress", "(I)V") : NULL;
    cb.onSegment = lc ? (*env)->GetMethodID(env, lc, "onSegment", "(JJLjava/lang/String;)V") : NULL;

    struct whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads = threads;
    p.translate = translate;
    p.language = strcmp(lang, "auto") == 0 ? "auto" : lang;
    p.detect_language = false;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_special = false;
    p.print_timestamps = false;
    p.no_context = false;
    p.suppress_nst = true;
    p.initial_prompt = hint;
    p.progress_callback = on_progress;
    p.progress_callback_user_data = &cb;
    p.new_segment_callback = on_segment;
    p.new_segment_callback_user_data = &cb;
    p.abort_callback = should_abort;
    p.abort_callback_user_data = NULL;

    int r = whisper_full(ctx, p, pcm, n);
    jstring used = NULL;
    if (r == 0 && !atomic_load(&cancelled)) {
        int id = whisper_full_lang_id(ctx);
        const char *code = id >= 0 ? whisper_lang_str(id) : lang;
        used = (*env)->NewStringUTF(env, code ? code : "auto");
    } else {
        __android_log_print(ANDROID_LOG_WARN, TAG, "whisper_full returned %d (cancelled %d)", r, atomic_load(&cancelled));
    }

    (*env)->ReleaseFloatArrayElements(env, audio, pcm, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (hint) (*env)->ReleaseStringUTFChars(env, prompt, hint);
    return used;
}

JNIEXPORT jstring JNICALL
Java_com_local_recorder_Whisper_system(JNIEnv *env, jclass cls) {
    (void) cls;
    return (*env)->NewStringUTF(env, whisper_print_system_info());
}

/** Works out the spoken language from the first 30 seconds. Returns its code ("hi", "en"...) or null. */
JNIEXPORT jstring JNICALL
Java_com_local_recorder_Whisper_detect(JNIEnv *env, jclass cls, jlong handle, jfloatArray audio, jint threads) {
    struct whisper_context *ctx = (struct whisper_context *) handle;
    if (!ctx) return NULL;
    jsize n = (*env)->GetArrayLength(env, audio);
    jsize use = n > 16000 * 30 ? 16000 * 30 : n;
    jfloat *pcm = (*env)->GetFloatArrayElements(env, audio, NULL);
    int ok = whisper_pcm_to_mel(ctx, pcm, use, threads);
    (*env)->ReleaseFloatArrayElements(env, audio, pcm, JNI_ABORT);
    if (ok != 0) return NULL;
    int id = whisper_lang_auto_detect(ctx, 0, threads, NULL);
    if (id < 0) return NULL;
    return (*env)->NewStringUTF(env, whisper_lang_str(id));
}
