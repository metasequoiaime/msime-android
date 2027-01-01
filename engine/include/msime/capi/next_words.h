#pragma once

#include "msime/capi.h"

#ifdef __cplusplus
extern "C" {
#endif

typedef struct MsimeNextWords MsimeNextWords;
typedef struct MsimeNextWordsJob MsimeNextWordsJob;

MsimeNextWords *msime_next_words_open(const char *dictionary_path);
void msime_next_words_free(MsimeNextWords *words);

// Returns NULL without a language model.
MsimeNextWordsJob *msime_next_words_prepare(MsimeSession *session, const char *before);
void msime_next_words_job_free(MsimeNextWordsJob *job);
// Touches no session and may run on any one thread. The first run for a model reads the dictionary.
void msime_next_words_run(MsimeNextWords *words, MsimeNextWordsJob *job);
// Leaves out deleted words, writes the rest the way the session shows words and returns how many there are.
int msime_next_words_finish(MsimeSession *session, MsimeNextWordsJob *job);
const char *msime_next_words_text(const MsimeNextWordsJob *job, int index);

#ifdef __cplusplus
}
#endif
