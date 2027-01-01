#include "msime/lookup/lattice.h"

#include "lookup/correction.h"
#include "lookup/tolerance.h"
#include "lookup/touch_sentence.h"
#include "lookup/unfinished.h"
#include "msime/lookup/fuzzy.h"
#include "msime/lookup/rare_reading.h"
#include "msime/lookup/sentence.h"
#include "msime/syllables.h"
#include "msime/utf8.h"

#include <algorithm>
#include <cmath>
#include <limits>
#include <numeric>
#include <set>
#include <unordered_map>
#include <unordered_set>

namespace msime {

namespace {

constexpr size_t kShortWordSyllables = 3;
constexpr size_t kExhaustiveLimit = 512;
constexpr size_t kZeroInitialWords = 8;
constexpr double kUnfinishedSyllableBonus = 25.2;
constexpr size_t kCharactersBeginning = 24;

struct CandidateSink {
    std::vector<Candidate> &out;
    std::unordered_map<std::string, size_t> index;
    const DecodeOptions &options;

    bool accepts(const std::string &text, size_t first_syllable) const {
        return !options.accepts || options.accepts(text, first_syllable);
    }

    size_t widen(size_t limit) const { return options.exhaustive || options.accepts ? kExhaustiveLimit : limit; }

    void add(Candidate candidate) {
        if (!accepts(candidate.text, 0)) return;
        auto found = index.find(candidate.text);
        if (found != index.end()) {
            Candidate &existing = out[found->second];
            if (candidate.respaced && !existing.respaced && existing.whole) return;
            if (candidate.score > existing.score) existing = std::move(candidate);
            return;
        }
        index[candidate.text] = out.size();
        out.push_back(std::move(candidate));
    }

    void add_over_partial(Candidate candidate) {
        const auto found = index.find(candidate.text);
        if (found != index.end() && !out[found->second].whole && accepts(candidate.text, 0))
            out[found->second] = std::move(candidate);
        else
            add(std::move(candidate));
    }
};

struct Segmentation {
    Segments syllables;
    std::vector<int> offsets; // raw char offset after each syllable (inclusive)
};

double weight_score(double weight) {
    return std::log10(std::max(weight, 0.0) + 1.0);
}

std::string canonical_join(const Segments &segments) {
    Segments canon;
    canon.reserve(segments.size());
    for (const auto &segment : segments) canon.push_back(canonical_umlaut(segment));
    return join_key(canon);
}

std::vector<Segmentation> segment_input(const std::string &input) {
    std::vector<Segmentation> out;
    if (input.empty()) return out;
    if (input.find('\'') != std::string::npos) {
        // Manual boundaries: each chunk is cut independently.
        std::vector<std::string> chunks = split(input, '\'');
        std::vector<Segmentation> combined = {{}};
        int raw_offset = 0;
        for (size_t ci = 0; ci < chunks.size(); ++ci) {
            const auto &chunk = chunks[ci];
            if (chunk.empty()) {
                ++raw_offset;
                continue;
            }
            auto chunk_segs = enumerate_segmentations(chunk, 8);
            if (chunk_segs.empty()) return {};
            std::vector<Segmentation> next;
            for (const auto &prefix : combined) {
                for (const auto &suffix : chunk_segs) {
                    Segmentation merged = prefix;
                    int offset = raw_offset;
                    for (const auto &syl : suffix) {
                        offset += static_cast<int>(syl.size());
                        merged.syllables.push_back(syl);
                        merged.offsets.push_back(offset);
                    }
                    if (ci + 1 < chunks.size() && !merged.offsets.empty()) ++merged.offsets.back();
                    next.push_back(std::move(merged));
                    if (next.size() >= 16) break;
                }
                if (next.size() >= 16) break;
            }
            combined = std::move(next);
            raw_offset += static_cast<int>(chunk.size()) + 1;
        }
        return combined;
    }
    auto segmentations = enumerate_segmentations(input, 24);
    for (const auto &syllables : segmentations) {
        Segmentation seg;
        seg.syllables = syllables;
        int offset = 0;
        for (const auto &syl : syllables) {
            offset += static_cast<int>(syl.size());
            seg.offsets.push_back(offset);
        }
        out.push_back(std::move(seg));
    }
    return out;
}

std::vector<Tokenization> tokenize_for_jianpin(const std::string &input) {
    std::vector<Tokenization> results;
    Tokenization current;
    int visits = 0;
    auto dfs = [&](auto &&self, size_t pos, int raw_offset) -> void {
        if (results.size() >= 48 || ++visits > 20000) return;
        if (pos == input.size()) {
            bool has_initial = false;
            for (const auto &token : current.tokens) has_initial = has_initial || token.initial;
            if (has_initial && !current.tokens.empty()) results.push_back(current);
            return;
        }
        // Longest pieces first.
        for (size_t len = std::min<size_t>(6, input.size() - pos); len >= 1; --len) {
            std::string piece = input.substr(pos, len);
            if (len == 1 && is_ascii_letter(piece[0])) {
                // Single letter can be a complete syllable (a/e/o) or an initial.
                if (is_complete_syllable(piece)) {
                    current.tokens.push_back({piece, false});
                    current.offsets.push_back(raw_offset + 1);
                    self(self, pos + 1, raw_offset + 1);
                    current.tokens.pop_back();
                    current.offsets.pop_back();
                }
                if (piece[0] != 'i' && piece[0] != 'u' && piece[0] != 'v') {
                    current.tokens.push_back({piece, true});
                    current.offsets.push_back(raw_offset + 1);
                    self(self, pos + 1, raw_offset + 1);
                    current.tokens.pop_back();
                    current.offsets.pop_back();
                }
                continue;
            }
            if ((piece == "zh" || piece == "ch" || piece == "sh")) {
                // Could also be a complete syllable? no. Treat as initial token.
                current.tokens.push_back({piece, true});
                current.offsets.push_back(raw_offset + 2);
                self(self, pos + 2, raw_offset + 2);
                current.tokens.pop_back();
                current.offsets.pop_back();
                continue;
            }
            if (is_complete_syllable(piece)) {
                current.tokens.push_back({piece, false});
                current.offsets.push_back(raw_offset + static_cast<int>(piece.size()));
                self(self, pos + len, raw_offset + static_cast<int>(piece.size()));
                current.tokens.pop_back();
                current.offsets.pop_back();
            }
        }
    };
    dfs(dfs, 0, 0);
    // Prefer tokenizations with fewer tokens, keep deterministic order.
    std::sort(results.begin(), results.end(), [](const Tokenization &a, const Tokenization &b) {
        if (a.tokens.size() != b.tokens.size()) return a.tokens.size() < b.tokens.size();
        return false;
    });
    std::vector<Tokenization> unique;
    for (auto &t : results) {
        bool dup = false;
        for (const auto &u : unique) {
            if (u.tokens.size() != t.tokens.size()) continue;
            bool same = true;
            for (size_t i = 0; i < t.tokens.size(); ++i) {
                if (u.tokens[i].text != t.tokens[i].text || u.tokens[i].initial != t.tokens[i].initial) {
                    same = false;
                    break;
                }
            }
            if (same) {
                dup = true;
                break;
            }
        }
        if (!dup) unique.push_back(std::move(t));
        if (unique.size() >= 24) break;
    }
    return unique;
}

enum class KeyOf { Lookup, Word };

void add_dict_matches(CandidateSink &sink, const std::vector<const WordItem *> &items, const std::string &key,
                      Source source_name, double base_bonus, int consumed, bool whole, size_t limit,
                      KeyOf keyed = KeyOf::Lookup) {
    size_t count = 0;
    const std::string annotation = annotation_for_key(key);
    limit = sink.widen(limit);
    for (const auto *item : items) {
        if (count >= limit && !item->added) continue;
        if (!sink.accepts(item->value, 0)) continue;
        Candidate candidate;
        candidate.text = item->value;
        candidate.key = keyed == KeyOf::Word ? item->key : key;
        candidate.source = source_name;
        candidate.annotation = annotation;
        candidate.score = weight_score(item->score_weight()) + base_bonus;
        candidate.consumed_raw = consumed;
        candidate.whole = whole;
        candidate.weight = item->total_weight();
        candidate.added = item->added;
        candidate.spelled_out = item->added && whole && source_name == Source::Quanpin;
        sink.add(std::move(candidate));
        ++count;
    }
}

void add_prefix_candidates(CandidateSink &sink, const std::string &prefix_key, int consumed, bool whole,
                           const Dictionary &dict, Source source_name, double base_bonus, size_t limit) {
    auto dict_items = dict.lookup_raw_prefix(prefix_key, sink.widen(limit));
    add_dict_matches(sink, dict_items, prefix_key, source_name, base_bonus + (whole ? 2.0 : 0.0), consumed, whole,
                     limit, KeyOf::Word);
}

void add_characters_beginning(CandidateSink &sink, const std::string &typed, int consumed, const Dictionary &dict) {
    std::set<std::string> keys{typed};
    for (const auto &syllable : intact_syllables()) {
        if (starts_with(syllable, typed)) keys.insert(canonical_umlaut(syllable));
    }
    std::vector<const WordItem *> words;
    for (const auto &key : keys) {
        for (const auto *item : dict.lookup(key)) {
            if (utf8_char_count(item->value) == 1) words.push_back(item);
        }
    }
    for (const auto *item : dict.lookup_raw_prefix(typed, kCharactersBeginning)) {
        if (utf8_char_count(item->value) == 1) continue;
        const bool own = item->added && (consumed > 1 || item->key == typed);
        if (own || item->sentence.pinned()) words.push_back(item);
    }
    std::stable_sort(words.begin(), words.end(),
                     [](const WordItem *a, const WordItem *b) { return a->score_weight() > b->score_weight(); });
    std::set<std::string> listed;
    const auto repeated = [&](const WordItem *item) { return !listed.insert(item->value).second; };
    words.erase(std::remove_if(words.begin(), words.end(), repeated), words.end());
    add_dict_matches(sink, words, typed, Source::Prefix, kUnfinishedSyllableBonus, consumed, true, kCharactersBeginning,
                     KeyOf::Word);
}

void add_exact_and_fuzzy(CandidateSink &sink, const Segmentation &seg, int raw_length, const Dictionary &dict,
                         const DecodeOptions &options) {
    std::string key = canonical_join(seg.syllables);
    add_dict_matches(sink, dict.lookup(key), key, Source::Quanpin, 25.0, raw_length, true, 24);

    if (options.fuzzy_rules != 0) {
        auto variants = fuzzy_segment_variants(seg.syllables, options.fuzzy_rules, 16);
        for (const auto &variant : variants) {
            std::string variant_key = canonical_join(variant);
            if (variant_key == key) continue;
            add_dict_matches(sink, dict.lookup(variant_key), variant_key, Source::Fuzzy, 23.0, raw_length, true, 8);
        }
    }
}

void add_partial_word_candidates(CandidateSink &sink, const Segmentation &seg, const Dictionary &dict) {
    const size_t n = seg.syllables.size();
    for (size_t k = 1; k < n; ++k) {
        Segments prefix(seg.syllables.begin(), seg.syllables.begin() + k);
        std::string key = canonical_join(prefix);
        int consumed = seg.offsets[k - 1];
        add_dict_matches(sink, dict.lookup(key), key, Source::Quanpin, 1.2, consumed, false, 6);
    }
}

void settle_sentences(CandidateSink &sink, const SentenceSearch &sentences) {
    const auto listed = [&](const std::string &text) {
        const auto found = sink.index.find(text);
        return found != sink.index.end() && sink.out[found->second].whole;
    };
    for (auto &row : sentences.settle(listed)) sink.add(std::move(row));
}

constexpr size_t kAbbreviationReadings = 6;
constexpr size_t kJianpinWords = 16;
constexpr size_t kJianpinSeedPlaces = 4;

std::vector<const WordItem *> jianpin_words(const std::vector<const WordItem *> &items,
                                            const Tokenization &tokenization) {
    std::vector<const WordItem *> chosen;
    std::vector<const WordItem *> beyond;
    size_t seeds = 0;
    for (const auto *item : items) {
        const bool full = chosen.size() >= kJianpinWords;
        if (full && (!item->seeded || seeds + beyond.size() >= kJianpinSeedPlaces)) continue;
        if (!word_matches_tokens(item->key, tokenization)) continue;
        if (full) {
            beyond.push_back(item);
        } else {
            chosen.push_back(item);
            seeds += item->seeded ? 1 : 0;
        }
    }
    size_t displaced = beyond.size();
    for (size_t at = chosen.size(); displaced > 0 && at-- > 0;) {
        if (chosen[at]->seeded) continue;
        chosen.erase(chosen.begin() + static_cast<std::ptrdiff_t>(at));
        --displaced;
    }
    chosen.insert(chosen.end(), beyond.begin(), beyond.end());
    return chosen;
}

constexpr size_t kComposedCuts = 3;
constexpr size_t kLeadingWords = 6;

void compose_unfinished(CandidateSink &sink, const std::vector<LooseCut> &cuts, const Dictionary &dict,
                        const DecodeOptions &options, bool show_spelling) {
    if (!options.compose || options.accepts || options.exhaustive || cuts.empty() || !recognises_any(cuts.front())) {
        return;
    }
    const bool spelled = spells_syllables_and_initials(cuts.front());
    const bool covered = std::any_of(sink.out.begin(), sink.out.end(), [&](const Candidate &candidate) {
        return candidate.whole && !(spelled && candidate.source == Source::Correction);
    });
    std::vector<Candidate> leading;
    CandidateSink words{leading, {}, options};
    for (const auto &span : leading_spans(cuts.front(), dict, options.jianpin_enabled)) {
        add_dict_matches(words, span.items, span.key, span.source, 1.2, span.consumed, false, kLeadingWords,
                         KeyOf::Word);
    }
    for (auto &word : leading) {
        word.composed = true;
        if (!sink.index.count(word.text)) sink.add(std::move(word));
    }
    if (covered || !options.sentence_enabled) return;
    if (!options.jianpin_enabled && abbreviates_inside(cuts.front())) return;
    auto row = composed_sentence(cuts, dict, options);
    if (!row) return;
    if (auto phrase = leading_phrase(*row, cuts.front(), dict)) {
        if (!sink.index.count(phrase->text)) sink.add(std::move(*phrase));
    }
    if (!show_spelling) row->spelling.clear();
    sink.add_over_partial(std::move(*row));
}

std::vector<Abbreviation> abbreviations_of(const std::string &input, const Dictionary &dict) {
    std::vector<Abbreviation> out;
    for (auto &tokenization : tokenize_for_jianpin(input)) {
        if (out.size() >= kAbbreviationReadings) break;
        Abbreviation abbreviation;
        abbreviation.length = tokenization.tokens.size();
        abbreviation.abbreviated = static_cast<size_t>(std::count_if(
            tokenization.tokens.begin(), tokenization.tokens.end(), [](const Token &token) { return token.initial; }));
        abbreviation.words = [&dict, tokens = std::move(tokenization.tokens)](size_t first, size_t count) {
            const auto begin = tokens.begin() + static_cast<std::ptrdiff_t>(first);
            return words_for_tokens(dict, Tokenization{{begin, begin + static_cast<std::ptrdiff_t>(count)}, {}});
        };
        out.push_back(std::move(abbreviation));
    }
    return out;
}

} // namespace

std::optional<Candidate> decode_sentence(const std::vector<std::string> &syllables, const Dictionary &dict) {
    DecodeOptions options;
    options.sentence_bonus = 0.0;
    SentenceSearch search(dict, options);
    search.add(syllables, 0);
    auto found = search.settle([](const std::string &) { return false; });
    if (found.empty()) return std::nullopt;
    return std::move(found.front());
}

std::vector<Candidate> decode_quanpin(const std::string &input, const Dictionary &dict, const DecodeOptions &options) {
    std::vector<Candidate> out;
    if (input.empty()) return out;
    CandidateSink sink{out, {}, options};

    const int raw_length = static_cast<int>(input.size());
    auto segmentations = segment_input(input);

    if (!segmentations.empty()) {
        SentenceSearch own_sentences(dict, options);
        SentenceSearch &sentences = options.sentences ? *options.sentences : own_sentences;
        for (const auto &seg : segmentations) {
            add_exact_and_fuzzy(sink, seg, raw_length, dict, options);
            add_partial_word_candidates(sink, seg, dict);
            if (options.sentence_enabled) sentences.add(seg.syllables, raw_length);
        }
        if (!options.sentences) settle_sentences(sink, own_sentences);
    }

    // Mixed jianpin / full-pinyin tokenizations.
    if (options.jianpin_enabled) {
        auto tokenizations = tokenize_for_jianpin(input);
        for (const auto &tokenization : tokenizations) {
            std::string jp;
            for (const auto &token : tokenization.tokens) jp.push_back(token.text[0]);
            if (jp.empty()) continue;
            for (const auto *item : jianpin_words(dict.lookup_jp(jp), tokenization)) {
                Candidate row;
                row.text = item->value;
                row.key = item->key;
                row.source = Source::Jianpin;
                row.score = weight_score(item->score_weight()) + 21.0;
                row.consumed_raw = raw_length;
                row.weight = item->total_weight();
                sink.add(std::move(row));
            }
        }
    }

    // Partial input: complete head syllables + unfinished trailing syllable.
    if (options.allow_partial && segmentations.empty()) {
        std::string tail;
        Segments head = split_partial_input(input, &tail);
        if (!tail.empty()) {
            std::string head_key = canonical_join(head);
            std::string prefix = head_key + "'" + tail;
            if (head.empty()) {
                add_characters_beginning(sink, tail, raw_length, dict);
            } else {
                add_prefix_candidates(sink, prefix, raw_length, true, dict, Source::Prefix, 23.2, 24);
            }
            // Fuzzy variants of the completed head.
            if (options.fuzzy_rules != 0 && !head.empty()) {
                auto variants = fuzzy_segment_variants(head, options.fuzzy_rules, 8);
                for (const auto &variant : variants) {
                    std::string vkey = canonical_join(variant);
                    if (vkey == head_key) continue;
                    add_prefix_candidates(sink, vkey + "'" + tail, raw_length, true, dict, Source::Fuzzy, 21.5, 8);
                }
            }
            if (!head.empty()) {
                int head_raw = 0;
                for (const auto &syl : head) head_raw += static_cast<int>(syl.size());
                add_dict_matches(sink, dict.lookup(head_key), head_key, Source::Quanpin, 3.0, head_raw, false, 8);
            }
        }
    }

    for (auto &candidate : decode_corrections(input, dict, options)) sink.add(std::move(candidate));
    yield_rare_abbreviations(out, input, dict);
    mark_umlaut_spellings(out, input, options);
    if (options.model && options.correction.any()) {
        std::vector<Segments> typed;
        for (const auto &seg : segmentations) typed.push_back(seg.syllables);
        auto guess = typed.empty() ? tolerated_sentence(input, abbreviations_of(input, dict), out, dict, options)
                                   : likelier_correction(input, typed, out, dict, options);
        if (guess && !is_vulgar(guess->text)) {
            if (!typed.empty() && typed.front().size() > kShortWordSyllables) guess->respaced = false;
            sink.add_over_partial(std::move(*guess));
        }
    }
    if (segmentations.empty()) compose_unfinished(sink, loose_segmentations(input, kComposedCuts), dict, options, true);

    std::vector<Segments> complete;
    for (const auto &seg : segmentations) complete.push_back(seg.syllables);
    lift_completion(out, input, complete, dict, options);
    yield_to_spelled_reading(out, input, dict);
    lead_with_one_swap(out, input, dict, options);
    if (auto row = neighbouring_key_sentence(input, out, dict, options)) {
        lead_with_correction(out, std::move(*row), dict, false);
    }
    drop_vulgar_corrections(out);
    keep_respaced_behind_the_spelled_reading(out, input);

    // Raw fallback: the literal input can always be committed.
    if (out.empty()) {
        Candidate row;
        row.text = input;
        row.key = input;
        row.source = Source::Raw;
        row.consumed_raw = raw_length;
        sink.add(std::move(row));
    }

    return out;
}

namespace {

std::vector<Candidate> zero_initial_words(const std::vector<std::string> &syllables, int raw_length,
                                          const Dictionary &dict, const DecodeOptions &options) {
    std::vector<Candidate> out;
    CandidateSink sink{out, {}, options};
    for (const auto &syllable : syllables) {
        const std::string key = canonical_umlaut(syllable);
        add_dict_matches(sink, dict.lookup(key), key, Source::Quanpin, 0.0, raw_length, true, kZeroInitialWords);
    }
    out.erase(std::remove_if(out.begin(), out.end(), [](const Candidate &c) { return utf8_char_count(c.text) != 1; }),
              out.end());
    std::stable_sort(out.begin(), out.end(), [](const Candidate &a, const Candidate &b) { return a.score > b.score; });
    if (out.size() > kZeroInitialWords) out.resize(kZeroInitialWords);
    return out;
}

} // namespace

namespace {

std::vector<Candidate> spelled_words(const std::vector<SpelledKeys> &spelled, const Dictionary &dict,
                                     const DecodeOptions &options) {
    std::string spelling;
    std::unordered_map<int, int> keys_at;
    int keys = 0;
    for (const auto &piece : spelled) {
        spelling += piece.spelling;
        keys += piece.keys;
        keys_at[static_cast<int>(spelling.size())] = keys;
    }
    std::vector<Candidate> out;
    for (auto &word : decode_quanpin(spelling, dict, options)) {
        const auto ends = keys_at.find(word.consumed_raw);
        if (word.source == Source::Raw || ends == keys_at.end()) continue;
        word.consumed_raw = ends->second;
        word.spelling.clear();
        out.push_back(std::move(word));
    }
    return out;
}

} // namespace

std::vector<Candidate> decode_spelled(const std::vector<SpelledKeys> &spelled,
                                      const std::vector<std::string> &zero_initials, const Dictionary &dict,
                                      const DecodeOptions &options) {
    DecodeOptions uncorrected = options;
    uncorrected.correction = {};
    std::vector<Candidate> words = spelled_words(spelled, dict, uncorrected);
    const auto syllables_end =
        std::find_if(spelled.begin(), spelled.end(), [](const SpelledKeys &piece) { return piece.keys == 1; });
    if (words.empty() && syllables_end != spelled.begin() && syllables_end != spelled.end()) {
        words = spelled_words({spelled.begin(), syllables_end}, dict, uncorrected);
    }
    const int keys = std::accumulate(spelled.begin(), spelled.end(), 0,
                                     [](int sum, const SpelledKeys &piece) { return sum + piece.keys; });
    double top = 0.0;
    for (const auto &word : words) top = std::max(top, word.score);
    std::vector<Candidate> out = zero_initial_words(zero_initials, keys, dict, uncorrected);
    for (size_t i = 0; i < out.size(); ++i) out[i].score = top + static_cast<double>(out.size() - i);
    std::unordered_set<std::string> listed;
    for (const auto &candidate : out) listed.insert(candidate.text);
    for (auto &word : words) {
        if (!listed.count(word.text)) out.push_back(std::move(word));
    }
    return out;
}

std::vector<Candidate> decode_readings(const std::vector<std::vector<std::string>> &readings,
                                       const PartialTail &partial, int units_per_syllable, const Dictionary &dict,
                                       const DecodeOptions &options) {
    const std::string &partial_tail = partial.typed;
    const std::string &tail_spelling = partial.spelled.empty() ? partial.typed : partial.spelled;
    std::vector<Candidate> out;
    CandidateSink sink{out, {}, options};
    bool any_reading = false;
    SentenceSearch own_sentences(dict, options);
    SentenceSearch &sentences = options.sentences ? *options.sentences : own_sentences;

    for (const auto &reading : readings) {
        if (reading.empty()) continue;
        any_reading = true;
        Segmentation seg;
        seg.syllables = reading;
        int offset = 0;
        for (const auto &syl : reading) {
            offset += units_per_syllable > 0 ? units_per_syllable : static_cast<int>(syl.size());
            seg.offsets.push_back(offset);
        }
        const int raw_length = offset + static_cast<int>(partial_tail.size());
        if (partial_tail.empty()) {
            add_exact_and_fuzzy(sink, seg, raw_length, dict, options);
            add_partial_word_candidates(sink, seg, dict);
            if (options.sentence_enabled) sentences.add(seg.syllables, raw_length);
        } else {
            // Unfinished last syllable: lookup by raw key prefix.
            std::string head_key = canonical_join(reading);
            std::string prefix = head_key + "'" + tail_spelling;
            add_prefix_candidates(sink, prefix, raw_length, true, dict, Source::Prefix, 23.2, 24);
            if (!options.fuzzy_rules) {
                // nothing extra
            }
            add_dict_matches(sink, dict.lookup(head_key), head_key, Source::Quanpin, 3.0, offset, false, 8);
        }
    }

    if (!options.sentences) settle_sentences(sink, own_sentences);

    if (!partial_tail.empty()) {
        std::vector<LooseCut> cuts;
        for (const auto &reading : readings) {
            if (reading.empty() || cuts.size() >= kComposedCuts) continue;
            LooseCut cut;
            size_t end = 0;
            for (const auto &syllable : reading) {
                end += units_per_syllable > 0 ? static_cast<size_t>(units_per_syllable) : syllable.size();
                cut.push_back({syllable, LoosePiece::Kind::Syllable, end});
            }
            cut.push_back({tail_spelling, LoosePiece::Kind::Initial, end + partial_tail.size()});
            cuts.push_back(std::move(cut));
        }
        compose_unfinished(sink, cuts, dict, options, false);
    }

    if (!any_reading && !partial_tail.empty()) {
        add_characters_beginning(sink, partial_tail, static_cast<int>(partial_tail.size()), dict);
    }

    if (out.empty()) {
        std::string raw;
        for (const auto &reading : readings) {
            for (const auto &syl : reading) raw += syl;
        }
        raw += partial_tail;
        if (!raw.empty()) {
            Candidate row;
            row.text = raw;
            row.key = raw;
            row.source = Source::Raw;
            row.consumed_raw = static_cast<int>(raw.size());
            sink.add(std::move(row));
        }
    }

    return out;
}

} // namespace msime
