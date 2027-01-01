#include "msime/capi/next_words.h"

#include "capi/handle.h"
#include "lookup/next_words.h"
#include "msime/output.h"
#include "msime/resources/language_model.h"

#include <algorithm>
#include <memory>
#include <string>
#include <vector>

using namespace msime;

struct MsimeNextWords {
    NextWords words;
};

struct MsimeNextWordsJob {
    std::shared_ptr<const LanguageModel> model;
    std::string before;
    std::vector<std::string> found;
};

namespace {

constexpr size_t kListed = 12;

bool deleted_by_user(const MsimeSession &handle, const std::string &text) {
    const auto readings = handle.pinyin.lookup_text(text);
    return !readings.empty() && std::all_of(readings.begin(), readings.end(), [&](const WordItem &word) {
        return handle.data->words().deleted(DictionaryKind::Pinyin, word.key, text);
    });
}

} // namespace

extern "C" {

MsimeNextWords *msime_next_words_open(const char *dictionary_path) {
    return dictionary_path ? new MsimeNextWords{NextWords(dictionary_path)} : nullptr;
}

void msime_next_words_free(MsimeNextWords *words) {
    delete words;
}

MsimeNextWordsJob *msime_next_words_prepare(MsimeSession *handle, const char *before) {
    if (!handle || !before) return nullptr;
    Session &session = handle->session;
    auto model = handle->pinyin.shared_language_model();
    if (!model) return nullptr;
    const std::string context = trailing_han(before);
    const auto &shown = session.state<ShownText>();
    return new MsimeNextWordsJob{std::move(model), shown.simplified_word(context, session.options()), {}};
}

void msime_next_words_job_free(MsimeNextWordsJob *job) {
    delete job;
}

void msime_next_words_run(MsimeNextWords *words, MsimeNextWordsJob *job) {
    if (words && job) job->found = words->words.after(job->model, job->before, kListed);
}

int msime_next_words_finish(MsimeSession *handle, MsimeNextWordsJob *job) {
    if (!handle || !job) return 0;
    Session &session = handle->session;
    const auto &shown = session.state<ShownText>();
    std::vector<std::string> kept;
    for (const auto &text : job->found) {
        if (!deleted_by_user(*handle, text)) kept.push_back(shown.converted(text, session.options()));
    }
    job->found = std::move(kept);
    return static_cast<int>(job->found.size());
}

const char *msime_next_words_text(const MsimeNextWordsJob *job, int index) {
    if (!job || index < 0 || static_cast<size_t>(index) >= job->found.size()) return "";
    return job->found[static_cast<size_t>(index)].c_str();
}

} // extern "C"
