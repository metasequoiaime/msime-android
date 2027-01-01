#include "msime/resources/language_model.h"

#if !defined(MSIME_WITHOUT_KENLM) && __has_include("lm/model.hh")

#include "lm/model.hh"
#include "lm/virtual_interface.hh"

#include "msime/utf8.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <exception>

namespace msime {

namespace {

constexpr double kUnknownWords = 60000000.0;

static_assert(sizeof(lm::ngram::State) <= sizeof(LanguageState::bytes), "LanguageState is too small");

} // namespace

bool LanguageState::operator==(const LanguageState &other) const {
    lm::ngram::State left;
    lm::ngram::State right;
    std::memcpy(&left, bytes.data(), sizeof(left));
    std::memcpy(&right, other.bytes.data(), sizeof(right));
    return left == right;
}

struct LanguageModel::Impl {
    std::unique_ptr<lm::base::Model> model;
};

LanguageModel::LanguageModel() : impl_(std::make_unique<Impl>()) {}

LanguageModel::~LanguageModel() = default;

bool LanguageModel::load(const std::string &path) {
    impl_->model.reset();
    try {
        lm::ngram::ModelType type;
        if (!lm::ngram::RecognizeBinary(path.c_str(), type)) return false;
        lm::ngram::Config config;
        config.load_method = util::POPULATE_OR_READ;
        config.show_progress = false;
        config.messages = nullptr;
        std::unique_ptr<lm::base::Model> model(lm::ngram::LoadVirtual(path.c_str(), config, type));
        if (model->StateSize() > sizeof(LanguageState::bytes)) return false;
        impl_->model = std::move(model);
    } catch (const std::exception &) {
        return false;
    }
    return true;
}

bool LanguageModel::loaded() const {
    return impl_->model != nullptr;
}

int LanguageModel::order() const {
    return impl_->model ? impl_->model->Order() : 0;
}

void LanguageModel::on_guard(void (*report)()) {
    guard_report_ = report;
}

void LanguageModel::report_guard() const {
    if (guard_report_) guard_report_();
}

LanguageState LanguageModel::sentence_start() const {
    LanguageState state;
    if (impl_->model) impl_->model->BeginSentenceWrite(state.bytes.data());
    return state;
}

double LanguageModel::advance(const LanguageState &state, const std::string &word, LanguageState &next) const {
    if (!impl_->model) return 0.0;
    const lm::WordIndex index = impl_->model->BaseVocabulary().Index(word);
    next = LanguageState{};
    double score = impl_->model->BaseScore(state.bytes.data(), index, next.bytes.data());
    if (index == impl_->model->BaseVocabulary().NotFound()) score -= std::log10(kUnknownWords);
    return score;
}

bool LanguageModel::knows(const std::string &word) const {
    if (!impl_->model) return false;
    const auto &vocabulary = impl_->model->BaseVocabulary();
    return vocabulary.Index(word) != vocabulary.NotFound();
}

std::optional<LanguageModel::WordId> LanguageModel::id_of(const std::string &word) const {
    if (!impl_->model) return std::nullopt;
    const auto &vocabulary = impl_->model->BaseVocabulary();
    const lm::WordIndex index = vocabulary.Index(word);
    if (index == vocabulary.NotFound()) return std::nullopt;
    return index;
}

LanguageStep LanguageModel::follow(const LanguageState &state, WordId word) const {
    if (!impl_->model) return {};
    LanguageState next;
    const auto step = impl_->model->BaseFullScore(state.bytes.data(), word, next.bytes.data());
    return {step.prob, step.ngram_length > 1};
}

double LanguageModel::continuation(const std::vector<std::string> &context_words, const std::string &next_word) const {
    LanguageState state = sentence_start();
    LanguageState next;
    for (const auto &word : context_words) {
        advance(state, word, next);
        state = next;
    }
    return advance(state, next_word, next);
}

double LanguageModel::phrase_log10(const std::string &phrase) const {
    LanguageState state = sentence_start();
    LanguageState next;
    double score = 0.0;
    std::string rest = phrase;
    while (!rest.empty()) {
        size_t length = utf8_char_count(rest);
        std::string longest = rest;
        while (length > 1 && !knows(longest)) longest = utf8_take_first(rest, --length);
        score += advance(state, longest, next);
        state = next;
        rest = utf8_drop_first(rest, std::max<size_t>(length, 1));
    }
    return score;
}

} // namespace msime

#else

namespace msime {

bool LanguageState::operator==(const LanguageState &other) const {
    return bytes == other.bytes;
}

struct LanguageModel::Impl {};

LanguageModel::LanguageModel() = default;

LanguageModel::~LanguageModel() = default;

bool LanguageModel::load(const std::string &) {
    return false;
}

bool LanguageModel::loaded() const {
    return false;
}

int LanguageModel::order() const {
    return 0;
}

void LanguageModel::on_guard(void (*report)()) {
    guard_report_ = report;
}

void LanguageModel::report_guard() const {
    if (guard_report_) guard_report_();
}

LanguageState LanguageModel::sentence_start() const {
    return {};
}

double LanguageModel::advance(const LanguageState &, const std::string &, LanguageState &) const {
    return 0.0;
}

bool LanguageModel::knows(const std::string &) const {
    return false;
}

std::optional<LanguageModel::WordId> LanguageModel::id_of(const std::string &) const {
    return std::nullopt;
}

LanguageStep LanguageModel::follow(const LanguageState &, WordId) const {
    return {};
}

double LanguageModel::continuation(const std::vector<std::string> &, const std::string &) const {
    return 0.0;
}

double LanguageModel::phrase_log10(const std::string &) const {
    return 0.0;
}

} // namespace msime

#endif
