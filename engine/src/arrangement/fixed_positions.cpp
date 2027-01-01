#include "arrangement/fixed_positions.h"

#include "msime/syllables.h"
#include "msime/utf8.h"

#include <algorithm>
#include <map>

namespace msime {
namespace arrangement {

namespace {

bool names(const learning::FixRecord &record, const Candidate &candidate, const std::string &input) {
    const std::string &key = candidate.key.empty() ? input : candidate.key;
    const std::string &text = candidate.word.empty() ? candidate.text : candidate.word;
    return record.key == key && record.text == text;
}

bool begins_a_syllable(const std::string &input) {
    return pinyin_prefix_set().count(input) != 0 && !is_complete_syllable(input);
}

Candidate missing_word(const learning::FixRecord &record, const std::string &input) {
    Candidate candidate;
    candidate.text = record.text;
    candidate.key = record.key;
    candidate.source = Source::User;
    candidate.consumed_raw = static_cast<int>(input.size());
    candidate.is_user = true;
    candidate.kind = record.context.kind;
    candidate.fixed_position = static_cast<int>(record.position);
    return candidate;
}

} // namespace

void mark_fixed(std::vector<Candidate> &list, const UserDictionary *user, const std::string &input,
                DictionaryKind own) {
    if (!user || input.empty()) return;
    std::map<DictionaryKind, std::vector<learning::FixRecord>> records;
    const auto records_of = [&](DictionaryKind kind) -> std::vector<learning::FixRecord> & {
        auto found = records.find(kind);
        if (found == records.end()) found = records.emplace(kind, user->fixed({kind, input})).first;
        return found->second;
    };
    for (auto &candidate : list) {
        for (const auto &record : records_of(dictionary_kind_of(candidate))) {
            if (names(record, candidate, input)) candidate.fixed_position = static_cast<int>(record.position);
        }
    }
    if (input.size() != 1) return;
    for (const auto &record : records_of(own)) {
        const bool listed = std::any_of(list.begin(), list.end(), [&](const Candidate &candidate) {
            return dictionary_kind_of(candidate) == own && names(record, candidate, input);
        });
        if (!listed) list.push_back(missing_word(record, input));
    }
}

void restore_fixed_words(std::vector<Candidate> &list, const UserDictionary *user, const std::string &input) {
    if (!user || input.size() < 2 || !begins_a_syllable(input)) return;
    for (const auto &record : user->fixed({DictionaryKind::Pinyin, input})) {
        if (!starts_with(record.key, input) || user->deleted(DictionaryKind::Pinyin, record.key, record.text)) continue;
        const bool listed = std::any_of(list.begin(), list.end(),
                                        [&](const Candidate &candidate) { return names(record, candidate, input); });
        if (!listed) list.push_back(missing_word(record, input));
    }
}

void place_fixed(std::vector<Candidate> &list) {
    const auto moved =
        std::stable_partition(list.begin(), list.end(), [](const Candidate &c) { return c.fixed_position <= 0; });
    std::vector<Candidate> fixed(moved, list.end());
    list.erase(moved, list.end());
    std::stable_sort(fixed.begin(), fixed.end(),
                     [](const Candidate &a, const Candidate &b) { return a.fixed_position < b.fixed_position; });
    const size_t literal = !list.empty() && list.front().source == Source::Raw ? 1 : 0;
    for (auto &candidate : fixed) {
        const size_t at = literal + static_cast<size_t>(candidate.fixed_position - 1);
        list.insert(list.begin() + static_cast<std::ptrdiff_t>(std::min(at, list.size())), std::move(candidate));
    }
}

} // namespace arrangement
} // namespace msime
