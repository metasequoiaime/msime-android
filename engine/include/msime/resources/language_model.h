#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <optional>
#include <string>
#include <vector>

namespace msime {

struct LanguageState {
    alignas(8) std::array<unsigned char, 64> bytes{};
    bool operator==(const LanguageState &other) const;
};

struct LanguageStep {
    double log10 = 0.0;
    bool seen_together = false;
};

class LanguageModel {
  public:
    using WordId = uint32_t;

    LanguageModel();
    ~LanguageModel();
    LanguageModel(const LanguageModel &) = delete;
    LanguageModel &operator=(const LanguageModel &) = delete;

    bool load(const std::string &path);
    bool loaded() const;
    int order() const;

    LanguageState sentence_start() const;
    double advance(const LanguageState &state, const std::string &word, LanguageState &next) const;
    bool knows(const std::string &word) const;
    std::optional<WordId> id_of(const std::string &word) const;
    LanguageStep follow(const LanguageState &state, WordId word) const;
    double phrase_log10(const std::string &phrase) const;
    double continuation(const std::vector<std::string> &context_words, const std::string &next_word) const;
    void on_guard(void (*report)());
    void report_guard() const;

  private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
    void (*guard_report_)() = nullptr;
};

} // namespace msime
