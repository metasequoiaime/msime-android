#include "msime/capi/letter_caret.h"
#include "support.h"

using namespace msime_jni;

extern "C" {

JNIEXPORT jint JNICALL Java_app_msime_android_engine_LetterCaretNative_caret(JNIEnv *, jclass, jlong handle) {
    return msime_letter_caret(session_of(handle));
}

JNIEXPORT jboolean JNICALL Java_app_msime_android_engine_LetterCaretNative_move(JNIEnv *, jclass, jlong handle,
                                                                                jint delta) {
    return msime_letter_move_caret(session_of(handle), delta) != 0;
}

} // extern "C"
