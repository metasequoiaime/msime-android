#include "schemes/helpcode_parse.h"

#include "msime/syllables.h"
#include "msime/utf8.h"

#include <algorithm>

namespace msime {

namespace {

constexpr size_t kReadingLimit = 8;
constexpr size_t kCodeLength = 2;
constexpr int kBareCodes = 2;
constexpr int kLoneInitial = 3;

bool is_upper(char ch) {
    return ch >= 'A' && ch <= 'Z';
}

struct Unit {
    size_t length = 0;
    size_t letters = 0;
    size_t code = 0;
};

class Segmenter {
  public:
    Segmenter(const ShuangpinTyping &typing, const HelpcodeRules &rules, std::string keys, bool strict_case)
        : typing_(typing), rules_(rules), keys_(std::move(keys)), typed_(typing.composition.literal()),
          strict_case_(strict_case) {}

    std::vector<HelpcodeReading> run(int tier) const {
        std::vector<std::vector<Unit>> units(keys_.size() + 1);
        std::vector<bool> reaches(keys_.size() + 1, false);
        reaches[keys_.size()] = true;
        for (size_t i = keys_.size(); i-- > 0;) {
            for (const Unit &unit : units_at(i, tier)) {
                if (!reaches[i + unit.length]) continue;
                units[i].push_back(unit);
                reaches[i] = true;
            }
        }
        std::vector<HelpcodeReading> found;
        if (!keys_.empty() && reaches[0]) {
            HelpcodeReading reading;
            walk(units, 0, reading, found);
        }
        return found;
    }

  private:
    bool lowercase(size_t begin, size_t end) const {
        return !strict_case_ || std::none_of(typed_.begin() + begin, typed_.begin() + end, is_upper);
    }

    bool letters(size_t begin, size_t end) const {
        return end <= keys_.size() && std::all_of(keys_.begin() + begin, keys_.begin() + end, is_ascii_letter);
    }

    bool has_code(const std::vector<std::string> &syllables, const std::string &prefix) const {
        for (const auto &syllable : syllables) {
            for (const auto *item : typing_.dictionary->lookup(canonical_umlaut(syllable))) {
                if (utf8_char_count(item->value) != 1) continue;
                for (const std::string &code : typing_.table.codes_of(item->value)) {
                    if (starts_with(code, prefix)) return true;
                }
            }
        }
        return false;
    }

    bool ends_codes(size_t slash) const {
        if (!rules_.slash || slash < 4 || !letters(slash - 2, slash) || !lowercase(slash - 4, slash)) return false;
        const auto syllables = shuangpin_decode_pair(typing_.profile, std::string_view(keys_).substr(slash - 4, 2));
        return has_code(syllables, keys_.substr(slash - 2, kCodeLength));
    }

    std::vector<Unit> units_at(size_t i, int tier) const {
        std::vector<Unit> out;
        const char first = keys_[i];
        if (first == '\'') {
            if (i > 0 && keys_[i - 1] != '\'') out.push_back({1, 0, 0});
            return out;
        }
        if (first == '/' || first == ';' || first == '`') {
            if (i > 0 && !(first == '/' && ends_codes(i))) out.push_back({1, 0, 0});
            return out;
        }
        if (tier >= kLoneInitial && i + 1 == keys_.size() && is_ascii_letter(first) && lowercase(i, i + 1)) {
            out.push_back({1, 1, 0});
        }
        if (i + 2 > keys_.size()) return out;
        const auto syllables = shuangpin_decode_pair(typing_.profile, std::string_view(keys_).substr(i, 2));
        if (syllables.empty() || !lowercase(i, i + 2)) return out;
        if (letters(i + 2, i + 4) && has_code(syllables, keys_.substr(i + 2, kCodeLength))) {
            const bool closed = i + 4 < keys_.size();
            if (closed && rules_.slash && keys_[i + 4] == '/' && lowercase(i + 2, i + 4)) out.push_back({5, 2, 2});
            if (rules_.uppercase_end && is_upper(typed_[i + 3]) && lowercase(i + 2, i + 3)) out.push_back({4, 2, 2});
            if (tier >= kBareCodes && lowercase(i + 2, i + 4)) out.push_back({4, 2, 2});
        }
        if (letters(i + 2, i + 3) && lowercase(i + 2, i + 3) && has_code(syllables, keys_.substr(i + 2, 1))) {
            out.push_back({3, 2, 1});
        }
        out.push_back({2, 2, 0});
        return out;
    }

    void walk(const std::vector<std::vector<Unit>> &units, size_t i, const HelpcodeReading &reading,
              std::vector<HelpcodeReading> &found) const {
        if (i == keys_.size()) {
            found.push_back(reading);
            return;
        }
        for (const Unit &unit : units[i]) {
            if (found.size() >= kReadingLimit) return;
            HelpcodeReading next = reading;
            const int end = static_cast<int>(i + unit.length);
            for (size_t k = 0; k < unit.letters; ++k) {
                next.pinyin.push_back(keys_[i + k]);
                next.ends.push_back(static_cast<int>(i + k + 1));
            }
            if (unit.letters == 2) next.syllable_codes.push_back(keys_.substr(i + 2, unit.code));
            if (!next.ends.empty()) next.ends.back() = end;
            if (unit.length > unit.letters) {
                const size_t skipped = i + unit.letters;
                next.marks.push_back({next.pinyin.size(), typed_.substr(skipped, i + unit.length - skipped), false});
            }
            walk(units, i + unit.length, next, found);
        }
    }

    const ShuangpinTyping &typing_;
    const HelpcodeRules &rules_;
    std::string keys_;
    const std::string &typed_;
    bool strict_case_;
};

std::vector<HelpcodeReading> segment(const ShuangpinTyping &typing, const HelpcodeRules &rules, const std::string &keys,
                                     int last_tier) {
    for (const bool strict : {rules.uppercase_end, false}) {
        const Segmenter segmenter(typing, rules, keys, strict);
        for (int tier = 1; tier <= last_tier; ++tier) {
            auto found = segmenter.run(tier);
            if (!found.empty()) return found;
        }
    }
    return {};
}

bool closes_codes(const HelpcodeReading &reading) {
    if (reading.marks.empty()) return false;
    const HelpcodeMark &last = reading.marks.back();
    return last.at == reading.pinyin.size() && last.text.size() > 1 && last.text.back() == '/';
}

size_t end_trigger_at(const ShuangpinTyping &typing, const HelpcodeRules &rules) {
    const std::string &keys = typing.composition.keys;
    const bool semicolon_final = std::any_of(typing.profile.finals.begin(), typing.profile.finals.end(),
                                             [](const auto &entry) { return entry.second == ";"; });
    for (size_t i = 1; i < keys.size(); ++i) {
        if (!rules.end.symbol(keys[i])) continue;
        if (keys[i] == ';' && semicolon_final && is_ascii_letter(keys[i - 1])) continue;
        return i;
    }
    return std::string::npos;
}

HelpcodeSplit split_end_trigger(const ShuangpinTyping &typing, const HelpcodeRules &rules, size_t at) {
    const std::string &keys = typing.composition.keys;
    const std::string &typed = typing.composition.literal();
    const std::string code = keys.substr(at + 1);
    if (code.size() > kCodeLength || !std::all_of(code.begin(), code.end(), is_ascii_letter)) return {};
    auto found = segment(typing, rules, keys.substr(0, at), kBareCodes);
    if (found.empty()) return {};

    HelpcodeReading reading = std::move(found.front());
    reading.syllable_codes.assign(reading.syllable_codes.size(), std::string());
    reading.marks = {{reading.pinyin.size(), typed.substr(at), false}};
    HelpcodeSplit split;
    split.code = code;
    split.takes_last_key = true;
    for (size_t i = 0; i < reading.pinyin.size(); ++i) {
        const int start = i == 0 ? 0 : reading.ends[i - 1];
        split.shown.push_back(typed[static_cast<size_t>(start)]);
    }
    split.shown += typed.substr(at);
    split.readings.push_back(std::move(reading));
    return split;
}

} // namespace

HelpcodeSplit split_direct_helpcode(const ShuangpinTyping &typing, const HelpcodeRules &rules) {
    if (!typing.dictionary) return {};
    const std::string &keys = typing.composition.keys;
    const size_t trigger = end_trigger_at(typing, rules);
    if (trigger != std::string::npos) return split_end_trigger(typing, rules, trigger);

    HelpcodeSplit split;
    split.readings = segment(typing, rules, keys, kLoneInitial);
    const bool cut_last = !split.readings.empty() && keys.back() == '\'';
    const bool marked = std::any_of(split.readings.begin(), split.readings.end(),
                                    [](const HelpcodeReading &reading) { return !reading.marks.empty(); });
    if (!marked) return {};
    split.shown = typing.composition.literal();
    split.takes_last_key =
        cut_last || (keys.back() == '/' && std::any_of(split.readings.begin(), split.readings.end(), closes_codes));
    return split;
}

} // namespace msime
