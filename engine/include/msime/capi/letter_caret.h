#pragma once

#include "msime/capi.h"

#ifdef __cplusplus
extern "C" {
#endif

// Returns how many keys of msime_raw() stand before the caret, or -1 when the composition is not edited key by key:
// nothing is composed, Japanese, Zhuyin, a grid reading or a quick mode.
int msime_letter_caret(MsimeSession *session);

// Moves the caret by `delta` keys, stopping at either end. Returns 0 when it stays where it was.
int msime_letter_move_caret(MsimeSession *session, int delta);

#ifdef __cplusplus
}
#endif
