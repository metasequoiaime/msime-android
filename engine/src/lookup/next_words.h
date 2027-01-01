#pragma once

#include "msime/resources/language_model.h"

#include <cstddef>
#include <memory>
#include <string>
#include <vector>

namespace msime {

std::string trailing_han(const std::string &text);

class NextWords {
  public:
    explicit NextWords(std::string dictionary_path) : dictionary_path_(std::move(dictionary_path)) {}

    std::vector<std::string> after(const std::shared_ptr<const LanguageModel> &model, const std::string &before,
                                   size_t limit);
    size_t vocabulary() const { return words_.size(); }

  private:
    struct Word {
        std::string text;
        LanguageModel::WordId id;
        double alone;
    };

    std::string dictionary_path_;
    std::weak_ptr<const LanguageModel> model_;
    std::vector<Word> words_;

    std::vector<std::string> following(const LanguageModel &model, const LanguageState &state, size_t limit) const;
    void learn_vocabulary(const std::shared_ptr<const LanguageModel> &model);
};

} // namespace msime
