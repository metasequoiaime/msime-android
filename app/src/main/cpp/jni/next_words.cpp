#include "msime/capi/next_words.h"
#include "jni/support.h"

using namespace msime_jni;

namespace {

MsimeNextWords *words_of(jlong handle) {
    return reinterpret_cast<MsimeNextWords *>(handle);
}

MsimeNextWordsJob *job_of(jlong handle) {
    return reinterpret_cast<MsimeNextWordsJob *>(handle);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_app_msime_android_engine_NextWordsNative_nativeOpen(JNIEnv *env, jclass,
                                                                                 jstring dictionary) {
    const std::string path = jstring_to_utf8(env, dictionary);
    return reinterpret_cast<jlong>(msime_next_words_open(path.c_str()));
}

JNIEXPORT void JNICALL Java_app_msime_android_engine_NextWordsNative_nativeFree(JNIEnv *, jclass, jlong words) {
    msime_next_words_free(words_of(words));
}

JNIEXPORT jlong JNICALL Java_app_msime_android_engine_NextWordsNative_nativePrepare(JNIEnv *env, jclass, jlong session,
                                                                                    jstring before) {
    const std::string text = jstring_to_utf8(env, before);
    return reinterpret_cast<jlong>(msime_next_words_prepare(session_of(session), text.c_str()));
}

JNIEXPORT void JNICALL Java_app_msime_android_engine_NextWordsNative_nativeRun(JNIEnv *, jclass, jlong words,
                                                                               jlong job) {
    msime_next_words_run(words_of(words), job_of(job));
}

JNIEXPORT jobjectArray JNICALL Java_app_msime_android_engine_NextWordsNative_nativeFinish(JNIEnv *env, jclass,
                                                                                          jlong session, jlong job) {
    std::vector<std::string> texts;
    const int count = msime_next_words_finish(session_of(session), job_of(job));
    for (int i = 0; i < count; ++i) texts.emplace_back(msime_next_words_text(job_of(job), i));
    return string_array(env, texts);
}

JNIEXPORT void JNICALL Java_app_msime_android_engine_NextWordsNative_nativeJobFree(JNIEnv *, jclass, jlong job) {
    msime_next_words_job_free(job_of(job));
}

} // extern "C"
