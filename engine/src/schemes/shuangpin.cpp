#include "msime/shuangpin/tables.h"
#include "msime/syllables.h"
#include "msime/utf8.h"
#include "schemes/helpcode_parse.h"
#include "schemes/scheme.h"

#include <algorithm>

namespace msime {

namespace {

constexpr int kKeysPerSyllable = 2;
constexpr std::string_view kPairKeys = "abcdefghijklmnopqrstuvwxyz;";

using CodeTable = std::unordered_map<std::string, std::vector<std::string>>;

CodeTable code_table(const ShuangpinProfile &profile) {
    CodeTable table;
    for (const char first : kPairKeys) {
        for (const char second : kPairKeys) {
            const std::string pair{first, second};
            for (const auto &syllable : shuangpin_decode_pair(profile, pair)) table[syllable].push_back(pair);
        }
    }
    return table;
}

std::shared_ptr<const CodeBook> code_book(const ShuangpinProfile &profile) {
    auto book = std::make_shared<CodeBook>();
    book->keys = kPairKeys;
    book->width = kKeysPerSyllable;
    for (const char first : kPairKeys) {
        for (const char second : kPairKeys) {
            const std::string pair{first, second};
            std::vector<std::string> syllables = shuangpin_decode_pair(profile, pair);
            if (!syllables.empty()) book->syllables.emplace(pair, std::move(syllables));
        }
    }
    return book;
}

std::vector<std::string> key_pairs(const std::string &keys) {
    std::vector<std::string> out;
    for (size_t i = 0; i < keys.size(); i += kKeysPerSyllable) out.push_back(keys.substr(i, kKeysPerSyllable));
    return out;
}

HelpcodeReading reading_of(const CompositionView &composition, const HelpcodeSplit &split) {
    if (split.active()) return split.readings.front();
    HelpcodeReading reading;
    reading.pinyin = composition.keys;
    return reading;
}

std::string by_syllable(const HelpcodeReading &reading, const std::vector<std::string> &syllables) {
    std::string shown;
    auto mark = reading.marks.begin();
    for (size_t i = 0; i < syllables.size(); ++i) {
        if (i > 0) shown += '\'';
        shown += syllables[i];
        const size_t end = std::min(reading.pinyin.size(), (i + 1) * kKeysPerSyllable);
        for (; mark != reading.marks.end() && mark->at <= end; ++mark) {
            if (mark->text == "'" && i + 1 < syllables.size()) continue;
            if (mark->separated) shown += '\'';
            shown += mark->text;
        }
    }
    return shown;
}

std::vector<std::string> spell(const ShuangpinProfile &profile, const std::string &pinyin) {
    std::vector<std::string> out;
    for (size_t i = 0; i + 1 < pinyin.size(); i += kKeysPerSyllable) {
        const std::string pair = pinyin.substr(i, kKeysPerSyllable);
        const std::vector<std::string> decoded = shuangpin_decode_pair(profile, to_lower_ascii(pair));
        out.push_back(decoded.empty() ? pair : decoded.front());
    }
    if (pinyin.size() % 2 == 0) return out;
    const std::string last = to_lower_ascii(pinyin.substr(pinyin.size() - 1));
    std::string initial = last;
    for (const auto &[name, key] : profile.initials) {
        if (key == last && name.size() > 1) initial = name;
    }
    out.push_back(initial);
    return out;
}

std::vector<SpelledKeys> spell_by_initials(const ShuangpinProfile &profile, const std::string &typed) {
    const std::string keys = to_lower_ascii(typed);
    std::vector<SpelledKeys> out;
    size_t i = 0;
    for (; i + 1 < keys.size(); i += kKeysPerSyllable) {
        const std::vector<std::string> syllables = shuangpin_decode_pair(profile, keys.substr(i, kKeysPerSyllable));
        if (syllables.empty()) break;
        out.push_back({syllables.front(), kKeysPerSyllable});
    }
    for (; i < keys.size(); ++i) {
        std::string initial = shuangpin_initial_of(profile, keys[i]);
        if (initial.empty() && (keys[i] == 'a' || keys[i] == 'o' || keys[i] == 'e')) initial = keys.substr(i, 1);
        if (initial.empty()) return {};
        out.push_back({std::move(initial), 1});
    }
    return out;
}

bool has_semicolon_final(const ShuangpinProfile &profile) {
    return std::any_of(profile.finals.begin(), profile.finals.end(),
                       [](const auto &entry) { return entry.second == ";"; });
}

const ShuangpinProfile &profile_for(const ShuangpinSources &sources, const SessionOptions &options) {
    if (options.shuangpin_custom.empty()) return shuangpin_profile(options.shuangpin);
    const ShuangpinProfile *custom = sources.layouts ? sources.layouts->find(options.shuangpin_custom) : nullptr;
    return custom ? *custom : shuangpin_profile(ShuangpinScheme::Xiaohe);
}

class ShuangpinSchemeInput : public Scheme {
  public:
    explicit ShuangpinSchemeInput(const ShuangpinSources &sources) : sources_(sources) {}

    KeyAction letter(const CompositionView &composition, const SessionOptions &options, char ch) const override {
        if (is_ascii_letter(ch) || completes_syllable(composition, options, ch)) return KeyAction::Accept;
        return helpcode_takes(composition, options, ch) ? KeyAction::Accept : KeyAction::Reject;
    }

    std::string preedit(const CompositionView &composition, const HelpcodeSplit &split) const override {
        return split.active() ? split.shown : composition.keys;
    }

    std::string split_preedit(const CompositionView &composition, const HelpcodeSplit &split) const override {
        const HelpcodeReading reading = reading_of(composition, split);
        return by_syllable(reading, key_pairs(reading.pinyin));
    }

    std::string full_preedit(const CompositionView &composition, const HelpcodeSplit &split,
                             const SessionOptions &options) const override {
        const HelpcodeReading reading = reading_of(composition, split);
        const std::vector<std::string> syllables = spell(profile_of(options), reading.pinyin);
        return syllables.empty() ? preedit(composition, split) : by_syllable(reading, syllables);
    }

    bool completes(const std::string &pinyin, const SessionOptions &options) const override {
        return shuangpin_complete(profile_of(options), pinyin);
    }

    bool readable(const std::string &pinyin, const SessionOptions &options) const override {
        const ShuangpinProfile &profile = profile_of(options);
        const ShuangpinDecode decoded = shuangpin_decode(profile, pinyin);
        if (decoded.readings.empty()) return !spell_by_initials(profile, pinyin).empty();
        if (decoded.partial_key.empty()) return true;
        if (is_pinyin_prefix(decoded.partial_key)) return true;
        for (const auto &[name, key] : profile.initials) {
            if (key == decoded.partial_key) return true;
        }
        return false;
    }

    std::shared_ptr<const CodeBook> slip_codes(const SessionOptions &options) const override {
        const ShuangpinProfile &profile = profile_of(options);
        if (book_ && profile.initials == book_of_.initials && profile.finals == book_of_.finals &&
            profile.zero_initials == book_of_.zero_initials && profile.former_ve_key == book_of_.former_ve_key) {
            return book_;
        }
        book_of_ = profile;
        book_ = code_book(profile);
        return book_;
    }

    std::vector<std::string> codes_of(const std::string &syllable, const SessionOptions &options) const override {
        const std::pair<ShuangpinScheme, std::string> wanted{options.shuangpin, options.shuangpin_custom};
        if (table_of_ != wanted || table_.empty()) {
            table_ = code_table(profile_of(options));
            table_of_ = wanted;
        }
        const auto found = table_.find(canonical_umlaut(syllable));
        if (found != table_.end()) return found->second;
        const auto typed = table_.find(syllable);
        return typed == table_.end() ? std::vector<std::string>() : typed->second;
    }

    std::string full_spelling(const std::string &pinyin, const SessionOptions &options) const override {
        const ShuangpinDecode decoded = shuangpin_decode(profile_of(options), pinyin);
        if (!decoded.complete || decoded.readings.empty()) return {};
        std::string out;
        for (const auto &syllable : decoded.readings.front()) out += syllable;
        return out;
    }

    std::vector<Syllable> syllables(const std::string &pinyin, const SessionOptions &options) const override {
        std::vector<Syllable> out;
        for (auto &syllable : spell(profile_of(options), pinyin)) out.push_back({std::move(syllable), true});
        if (!out.empty() && pinyin.size() % 2 == 1) out.back().complete = false;
        return out;
    }

    HelpcodeSplit helpcode(const Query &query) const override {
        const HelpcodeTable *table = helpcode_table(query);
        if (!query.options.helpcode_enabled || !table) return {};
        return split_shuangpin_helpcode(
            {profile_of(query.options), query.options, *table, query.resources.dictionary, query.composition});
    }

    Reading read(const Query &query, const std::string &pinyin) const override {
        const ShuangpinProfile &profile = profile_of(query.options);
        ShuangpinDecode decoded = shuangpin_decode(profile, pinyin);
        Reading reading;
        reading.keys_per_syllable = kKeysPerSyllable;
        if (pinyin.size() == 1) {
            const char key = to_lower_ascii(pinyin).front();
            std::string initial = shuangpin_initial_of(profile, key);
            if (!initial.empty()) {
                reading.spelled.push_back({std::move(initial), 1});
                reading.zero_initials = shuangpin_zero_initials_on(profile, key);
            }
        } else if (decoded.readings.empty()) {
            reading.spelled = spell_by_initials(profile, pinyin);
        } else if (!decoded.partial_key.empty()) {
            reading.partial_spelling = shuangpin_initial_of(profile, decoded.partial_key.front());
        }
        if (decoded.readings.empty() && decoded.partial_key.empty() && reading.spelled.empty()) return reading;
        reading.kind = Reading::Kind::Syllables;
        reading.syllables = std::move(decoded.readings);
        reading.partial = std::move(decoded.partial_key);
        return reading;
    }

  private:
    const ShuangpinProfile &profile_of(const SessionOptions &options) const { return profile_for(sources_, options); }

    bool completes_syllable(const CompositionView &composition, const SessionOptions &options, char ch) const {
        if (ch != ';' || !has_semicolon_final(profile_of(options))) return false;
        const HelpcodeSplit split = split_with(composition, options, ch);
        const size_t before = keys_before_caret(composition);
        if (!split.active()) return before % 2 == 1;
        const size_t length = before + 1;
        return std::any_of(split.readings.begin(), split.readings.end(), [length](const HelpcodeReading &reading) {
            return !reading.pinyin.empty() && reading.pinyin.size() % 2 == 0 && reading.pinyin.back() == ';' &&
                   static_cast<size_t>(reading.ends.back()) == length;
        });
    }

    static size_t keys_before_caret(const CompositionView &composition) {
        return composition.caret == kCaretAtEnd ? composition.keys.size() : static_cast<size_t>(composition.caret);
    }

    HelpcodeSplit split_with(const CompositionView &composition, const SessionOptions &options, char ch) const {
        if (!options.helpcode_enabled || !sources_.helpcode) return {};
        const size_t before = keys_before_caret(composition);
        const std::string keys = composition.keys.substr(0, before) + ch;
        const std::string typed = composition.literal().substr(0, before) + ch;
        const CompositionView next{keys, typed, kCaretAtEnd, composition.fixed};
        return split_shuangpin_helpcode({profile_of(options), options, *sources_.helpcode, sources_.dictionary, next});
    }

    bool helpcode_takes(const CompositionView &composition, const SessionOptions &options, char ch) const {
        if (ch != ';' && ch != '`' && ch != '/' && ch != '\'') return false;
        return split_with(composition, options, ch).takes_last_key;
    }

    ShuangpinSources sources_;
    mutable CodeTable table_;
    mutable std::pair<ShuangpinScheme, std::string> table_of_{ShuangpinScheme::Xiaohe, {}};
    mutable ShuangpinProfile book_of_;
    mutable std::shared_ptr<const CodeBook> book_;
};

} // namespace

bool shuangpin_takes_semicolon(const ShuangpinSources &sources, const SessionOptions &options) {
    return has_semicolon_final(profile_for(sources, options));
}

std::unique_ptr<Scheme> make_shuangpin_scheme(const ShuangpinSources &sources) {
    return std::make_unique<ShuangpinSchemeInput>(sources);
}

} // namespace msime
