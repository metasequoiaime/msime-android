#include "lookup/next_words.h"

#include "msime/resources/local_tables.h"
#include "msime/resources/packed_dictionary.h"
#include "msime/utf8.h"

#include <algorithm>
#include <limits>
#include <utility>

namespace msime {

namespace {

constexpr size_t kDictionaryWords = 200000;
constexpr size_t kVocabulary = 60000;
constexpr size_t kContextCharacters = 16;
constexpr size_t kLongestWord = 8;
constexpr double kAttractionShare = 0.2;

bool all_han(const std::string &text) {
    const std::u32string characters = utf8_to_utf32(text);
    return !characters.empty() &&
           std::all_of(characters.begin(), characters.end(), [](char32_t c) { return is_han(c); });
}

struct Reached {
    double score = -std::numeric_limits<double>::infinity();
    LanguageState state;
};

std::vector<Reached> readings_of(const LanguageModel &model, const std::string &before) {
    const std::u32string characters = utf8_to_utf32(before);
    std::vector<Reached> best(characters.size() + 1);
    std::vector<Reached> whole;
    best[0].score = 0.0;
    for (size_t start = 0; start < characters.size(); ++start) {
        const Reached from = best[start];
        const size_t longest = std::min(kLongestWord, characters.size() - start);
        for (size_t length = 1; length <= longest; ++length) {
            const std::string word = utf32_to_utf8(characters.substr(start, length));
            if (length > 1 && !model.knows(word)) continue;
            Reached to;
            to.score = from.score + model.advance(from.state, word, to.state);
            if (start + length == characters.size()) whole.push_back(to);
            if (to.score > best[start + length].score) best[start + length] = to;
        }
    }
    std::sort(whole.begin(), whole.end(), [](const Reached &a, const Reached &b) { return a.score > b.score; });
    return whole;
}

} // namespace

std::string trailing_han(const std::string &text) {
    const std::u32string characters = utf8_to_utf32(text);
    size_t start = characters.size();
    while (start > 0 && characters.size() - start < kContextCharacters && is_han(characters[start - 1])) --start;
    return utf32_to_utf8(characters.substr(start));
}

void NextWords::learn_vocabulary(const std::shared_ptr<const LanguageModel> &model) {
    if (model == model_.lock()) return;
    model_ = model;
    words_.clear();
    resources::PackedDictionary dictionary;
    if (dictionary.open(dictionary_path_, resources::Integrity::kAssumeVerified) != resources::OpenResult::kOk) return;
    for (auto &text : dictionary.heaviest_texts(kDictionaryWords)) {
        const auto id = model->id_of(text);
        if (!id || !all_han(text) || is_sensitive_word(text)) continue;
        const double alone = model->follow(LanguageState{}, *id).log10;
        words_.push_back({std::move(text), *id, alone});
    }
    std::sort(words_.begin(), words_.end(), [](const Word &a, const Word &b) { return a.alone > b.alone; });
    if (words_.size() > kVocabulary) words_.resize(kVocabulary);
}

std::vector<std::string> NextWords::after(const std::shared_ptr<const LanguageModel> &model, const std::string &before,
                                          size_t limit) {
    if (!model || !model->loaded()) return {};
    learn_vocabulary(model);
    const std::string context = trailing_han(before);
    if (context.empty()) return {};
    for (const auto &reading : readings_of(*model, context)) {
        auto texts = following(*model, reading.state, limit);
        if (!texts.empty()) return texts;
    }
    return {};
}

std::vector<std::string> NextWords::following(const LanguageModel &model, const LanguageState &state,
                                              size_t limit) const {
    std::vector<std::pair<double, const Word *>> follows;
    for (const auto &word : words_) {
        const LanguageStep step = model.follow(state, word.id);
        if (!step.seen_together) continue;
        follows.emplace_back(step.log10 + kAttractionShare * (step.log10 - word.alone), &word);
    }
    const auto end = follows.begin() + static_cast<std::ptrdiff_t>(std::min(limit, follows.size()));
    std::partial_sort(follows.begin(), end, follows.end(),
                      [](const auto &a, const auto &b) { return a.first > b.first; });
    std::vector<std::string> texts;
    for (auto at = follows.begin(); at != end; ++at) texts.push_back(at->second->text);
    return texts;
}

} // namespace msime
