#pragma once

#include "msime/resources/english_phrases.h"
#include "msime/resources/pack_commands.h"
#include "msime/resources/pack_phrases.h"
#include "msime/resources/packed_dictionary.h"

#include "msime/types/sentence_weight.h"

#include <cstddef>
#include <cstdint>
#include <deque>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>

namespace msime {

class LanguageModel;

struct WordItem {
    std::string key;   // canonical pinyin key, syllables joined by '\''
    std::string jp;    // jianpin initials, e.g. "nh"
    std::string value; // UTF-8 candidate text
    int32_t weight = 0;
    int32_t learned = 0; // runtime frequency adjustment (never serialized)
    int32_t total_weight() const { return weight + learned; }
    int64_t effective = -1; // millionths of a weight unit, set only by the learned view
    double score_weight() const { return effective < 0 ? total_weight() : static_cast<double>(effective) / 1e6; }
    SentenceWeight sentence = {};
    double sentence_weight() const {
        switch (sentence.basis()) {
        case SentenceWeight::Basis::DictionaryWeight: return total_weight();
        case SentenceWeight::Basis::BeforePin: return static_cast<double>(sentence.weight_before_pin()) / 1e6;
        case SentenceWeight::Basis::OwnWeight: break;
        }
        return score_weight();
    }
    bool added = false;
    bool seeded = false;
};

class Dictionary {
  public:
    virtual ~Dictionary() = default;

    static constexpr size_t kRememberedWords = 10000;

    bool load(const std::string &path);
    const std::string &name() const { return name_; }
    virtual bool loaded() const { return packed_.is_open(); }
    virtual uint64_t revision() const { return revision_; }
    virtual uint64_t contents() const { return contents_; }
    void use_language_model(std::shared_ptr<const LanguageModel> model) { language_model_ = std::move(model); }
    const LanguageModel *language_model() const { return language_model_.get(); }
    std::shared_ptr<const LanguageModel> shared_language_model() const { return language_model_; }
    void use_phrases(std::shared_ptr<const EnglishPhrases> phrases) { phrases_ = std::move(phrases); }
    const EnglishPhrases *phrases() const { return phrases_.get(); }
    void use_pack_commands(std::shared_ptr<const PackCommands> commands) { pack_commands_ = std::move(commands); }
    const PackCommands *pack_commands() const { return pack_commands_.get(); }
    void use_pack_phrases(std::shared_ptr<const PackPhrases> phrases) { pack_phrases_ = std::move(phrases); }
    const PackPhrases *pack_phrases() const { return pack_phrases_.get(); }
    size_t size() const { return packed_.size(); }
    size_t remembered() const;
    void trim() const;
    size_t kept_under_initials() const { return initial_items_.size(); }
    size_t kept_syllable_weights() const { return syllable_weights_.size(); }

    virtual bool withdrawn(const std::string &, const std::string &) const { return false; }
    // Exact canonical key lookup ("ni'hao"), ordered by descending weight.
    virtual const std::vector<const WordItem *> &lookup(const std::string &key) const;
    // Jianpin lookup ("nh"), ordered by descending weight.
    virtual const std::vector<const WordItem *> &lookup_jp(const std::string &jp) const;
    virtual const std::vector<const WordItem *> &heaviest_jp(const std::string &jp) const;
    // All words whose key starts with `key` plus a syllable boundary, i.e.
    // longer words beginning with the given complete key. Ordered by weight.
    virtual std::vector<const WordItem *> lookup_prefix(const std::string &key, size_t limit = 24) const;
    // Words whose key starts with an arbitrary string prefix (partial syllable).
    virtual std::vector<const WordItem *> lookup_raw_prefix(const std::string &prefix, size_t limit = 24) const;
    virtual bool has_prefix(const std::string &prefix) const { return !prefix.empty() && packed_.has_prefix(prefix); }
    std::vector<const WordItem *> lookup_letters(const std::string &prefix, size_t limit) const;
    std::vector<WordItem> lookup_text(const std::string &text) const;
    std::vector<WordItem> words_with_prefix(const std::string &prefix) const;
    // Keys whose key is a single syllable equal to `syllable`.
    int32_t weight_at_rank(size_t rank) const { return static_cast<int32_t>(packed_.weight_at_rank(rank)); }

    // Sum of weights for a single-character syllable, used by nine-key priors.
    virtual int64_t syllable_weight(const std::string &syllable) const;

  private:
    using Cache = std::unordered_map<std::string, std::vector<const WordItem *>>;

    static std::vector<const WordItem *> keep(std::vector<resources::PackedEntry> entries, std::deque<WordItem> &items);

    std::string name_;
    std::shared_ptr<const LanguageModel> language_model_;
    std::shared_ptr<const EnglishPhrases> phrases_;
    std::shared_ptr<const PackPhrases> pack_phrases_;
    std::shared_ptr<const PackCommands> pack_commands_;
    mutable uint64_t revision_ = 0;
    uint64_t contents_ = 0;
    resources::PackedDictionary packed_;
    mutable std::deque<WordItem> items_;
    mutable std::deque<WordItem> initial_items_;
    mutable Cache by_key_;
    mutable Cache by_jp_;
    mutable Cache by_jp_heaviest_;
    mutable Cache by_prefix_;
    mutable Cache by_letters_;
    mutable Cache by_initial_;
    mutable std::unordered_map<std::string, int64_t> syllable_weights_;
};

} // namespace msime
