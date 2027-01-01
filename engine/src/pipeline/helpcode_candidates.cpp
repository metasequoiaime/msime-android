#include "pipeline/helpcode_candidates.h"

#include "arrangement/arrangement.h"
#include "arrangement/helpcode.h"

#include <algorithm>
#include <cstddef>

namespace msime {
namespace pipeline {

namespace {

void append(std::vector<Candidate> &out, std::vector<CandidateGroup> groups, const HelpcodeReading &reading,
            int raw_length, bool drops_tail) {
    const int typed = static_cast<int>(reading.pinyin.size());
    for (auto &candidate : arrangement::combine(std::move(groups))) {
        const int consumed = candidate.consumed_raw;
        if (candidate.source == Source::Raw || consumed <= 0) continue;
        if (consumed >= typed) {
            candidate.consumed_raw = raw_length;
        } else {
            candidate.consumed_raw = reading.ends[static_cast<size_t>(consumed) - 1];
            if (drops_tail) candidate.dropped_tail = raw_length - reading.ends.back();
        }
        out.push_back(std::move(candidate));
    }
}

LookupFilter filter_for(const HelpcodeTable &table, const HelpcodeReading &reading, const std::string &code) {
    LookupFilter filter;
    filter.exhaustive = !code.empty();
    const bool strict = code.size() > 1;
    if (!strict && !reading.constrained()) return filter;
    filter.accepts = [&table, &reading, &code, strict](const std::string &text, size_t first_syllable) {
        if (strict && !arrangement::helpcode_fits_word(table, code, text)) return false;
        return arrangement::helpcode_fits_syllables(table, reading.syllable_codes, text, first_syllable);
    };
    return filter;
}

bool shows_helpcodes(const Query &query) {
    const SessionOptions &options = query.options;
    if (!options.helpcode_enabled || !query.traits.helpcode) return false;
    if (!query.traits.shuangpin_codes) {
        return options.quanpin_helpcode && options.show_quanpin_helpcode;
    }
    return options.show_shuangpin_helpcode &&
           (options.shuangpin_helpcode || options.mid_helpcode || options.direct_helpcode);
}

bool pages_into_helpcodes(const Query &query) {
    const SessionOptions &options = query.options;
    const HelpcodeTable *table = helpcode_table(query);
    if (!options.helpcode_enabled || !table || !table->loaded()) return false;
    if (!query.traits.shuangpin_codes) return options.quanpin_helpcode;
    return options.shuangpin_helpcode || options.direct_helpcode;
}

HelpcodeSplit split_paged(const Query &query, const Scheme &scheme) {
    const std::string &typed = query.composition.literal();
    const size_t paged = static_cast<size_t>(query.composition.paged);
    if (!pages_into_helpcodes(query) || paged >= typed.size()) return {};
    const size_t at = typed.size() - paged;
    const std::string keys = query.composition.keys.substr(0, at);
    const std::string base_typed = typed.substr(0, at);
    const Query base{{keys, base_typed, kCaretAtEnd, query.composition.fixed},
                     query.options,
                     query.traits,
                     query.resources,
                     query.now};
    HelpcodeSplit split = scheme.helpcode(base);
    HelpcodeReading reading;
    if (split.active()) {
        reading = split.readings.front();
    } else {
        reading.pinyin = keys;
        for (size_t i = 0; i < at; ++i) reading.ends.push_back(static_cast<int>(i + 1));
    }
    const std::string code = split.code + query.composition.keys.substr(at);
    if (code.size() > 2 || !scheme.completes(reading.pinyin, query.options)) return {};
    if (query.options.direct_helpcode) reading.syllable_codes.clear();
    reading.marks.push_back({reading.pinyin.size(), typed.substr(at), true});
    split = {};
    split.code = code;
    split.takes_last_key = true;
    split.shown = typed;
    split.readings.push_back(std::move(reading));
    return split;
}

} // namespace

HelpcodeSplit split_helpcode(const Query &query, const Scheme &scheme) {
    if (!query.traits.helpcode) return {};
    return query.composition.paged > 0 ? split_paged(query, scheme) : scheme.helpcode(query);
}

HelpcodeCandidates find_with_helpcode(const Query &query, const Scheme &scheme, const HelpcodeSplit &split,
                                      Lookup &lookup) {
    HelpcodeCandidates out;
    const HelpcodeTable *table = helpcode_table(query);
    const int raw_length = static_cast<int>(query.composition.keys.size());
    for (size_t i = 0; i < split.readings.size(); ++i) {
        const HelpcodeReading &reading = split.readings[i];
        const LookupFilter filter = filter_for(*table, reading, split.code);
        const size_t before = out.matched.size();
        append(out.matched, lookup.find(query, scheme.read(query, reading.pinyin), &filter), reading, raw_length,
               !split.code.empty());
        for (size_t k = before; k < out.matched.size(); ++k) out.matched[k].helpcode_reading = i;
    }
    const std::string unfiltered;
    for (const auto &reading : split.literal) {
        const LookupFilter filter = filter_for(*table, reading, unfiltered);
        append(out.literal, lookup.find(query, scheme.read(query, reading.pinyin), &filter), split.readings.front(),
               raw_length, true);
    }
    return out;
}

void lead_with_reading_of(const std::vector<Candidate> &ranked, HelpcodeSplit &split) {
    if (ranked.empty()) return;
    const auto fixed =
        std::find_if(ranked.begin(), ranked.end(), [](const Candidate &c) { return c.fixed_position == 1; });
    const Candidate &leader = fixed == ranked.end() ? ranked.front() : *fixed;
    if (leader.helpcode_reading >= split.readings.size()) return;
    const auto chosen = split.readings.begin() + static_cast<std::ptrdiff_t>(leader.helpcode_reading);
    std::rotate(split.readings.begin(), chosen, chosen + 1);
}

void show_helpcodes(const Query &query, std::vector<Candidate> &candidates) {
    const HelpcodeTable *table = helpcode_table(query);
    if (!table || !table->loaded() || !shows_helpcodes(query)) return;
    arrangement::annotate_helpcode(candidates, *table, query.traits.shuangpin_codes);
}

} // namespace pipeline
} // namespace msime
