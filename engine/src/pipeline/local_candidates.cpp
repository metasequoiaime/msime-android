#include "pipeline/local_candidates.h"

#include "arrangement/arrangement.h"
#include "arrangement/code_table.h"
#include "arrangement/fixed_positions.h"
#include "arrangement/helpcode.h"
#include "learning/mix_memory.h"
#include "msime/date_formats.h"
#include "msime/lookup/autocorrect.h"
#include "msime/lookup/latin_path.h"
#include "msime/lookup/wubi.h"
#include "msime/syllables.h"
#include "msime/types/scheme_traits.h"
#include "msime/utf8.h"
#include "pipeline/english.h"
#include "pipeline/grid_candidates.h"
#include "pipeline/helpcode_candidates.h"
#include "pipeline/japanese.h"
#include "providers/latin.h"
#include "providers/providers.h"

#include <iterator>
#include <limits>
#include <optional>

#include <algorithm>

namespace msime {
namespace pipeline {

namespace {

void add_code_hints(std::vector<Candidate> &candidates, const Dictionary &wubi) {
    for (auto &candidate : candidates) {
        if (candidate.source == Source::Sentence) continue;
        std::string code = wubi_full_code(candidate.text, wubi);
        if (!code.empty()) candidate.annotation = std::move(code);
    }
}

std::vector<Candidate> find_code_table(const Query &query, const Reading &reading, Lookup &lookup) {
    std::vector<Candidate> pinyin;
    if (reading.with_pinyin) {
        Reading spelled;
        spelled.kind = Reading::Kind::Pinyin;
        spelled.input = reading.input;
        pinyin = arrangement::combine(lookup.find(query, spelled));
        arrangement::rank(pinyin);
        lookup.complete(query, spelled, arrangement::leader(pinyin), pinyin);
        arrangement::place_completions(pinyin);
        arrangement::apply_learned(pinyin, query.resources.user);
        arrangement::rank(pinyin);
        if (query.options.wubi_code_hint && query.resources.wubi) add_code_hints(pinyin, *query.resources.wubi);
    }
    const DictionaryKind own = query.resources.wubi ? wubi_kind(*query.resources.wubi) : DictionaryKind::Wubi86;
    return arrangement::join_code_and_pinyin(arrangement::combine(lookup.find(query, reading)), std::move(pinyin),
                                             reading.pinyin_first, own, query);
}

std::string english_grid_reading(const Query &query, const std::vector<Candidate> &words) {
    if (query.options.mode != InputMode::English || words.empty() || words.front().source == Source::Raw) return {};
    return words.front().text.substr(0, query.composition.keys.size());
}

std::string spelled_preedit(const std::vector<Candidate> &candidates, std::string preedit) {
    for (const auto &candidate : candidates) {
        if (candidate.source == Source::Raw) continue;
        return candidate.spelling.empty() ? preedit : candidate.spelling;
    }
    return preedit;
}

std::optional<std::string> neighbouring_key_reading(const std::vector<Candidate> &candidates, const std::string &keys) {
    if (candidates.empty() || !candidates.front().whole) return std::nullopt;
    const Segments syllables = split_key(candidates.front().key);
    std::string letters;
    for (const auto &syllable : syllables) letters += syllable;
    const bool swapped = letters != keys &&
                         std::equal(letters.begin(), letters.end(), keys.begin(), keys.end(),
                                    [](char read, char typed) { return read == typed || adjacent_keys(read, typed); });
    if (!swapped) return std::nullopt;
    return join_key(syllables, ' ');
}

std::string read_as_first(const std::vector<Candidate> &candidates, const std::string &keys, std::string preedit) {
    if (candidates.empty()) return preedit;
    const Candidate &first = candidates.front();
    const bool typed_as_english = std::any_of(candidates.begin(), candidates.end(), [&](const Candidate &c) {
        return c.source == Source::English && to_lower_ascii(c.text) == keys;
    });
    if (typed_as_english && !is_complete_pinyin_input(keys)) return keys;
    const Segments syllables = split_key(first.key);
    if (!first.whole || syllables.size() < 2) return preedit;
    std::string letters;
    for (const auto &syllable : syllables) letters += syllable;
    return letters == keys ? join_key(syllables, ' ') : preedit;
}

std::string keeping_typed_marks(const std::string &shown, const std::string &keys) {
    std::string out;
    size_t at = 0;
    bool spaced = false;
    for (const char ch : shown) {
        if (ch == ' ' || ch == '\'') {
            spaced = true;
            continue;
        }
        bool marked = false;
        for (; at < keys.size() && keys[at] == '\''; ++at) marked = true;
        if (at >= keys.size() || keys[at] != ch) return shown;
        ++at;
        if (!out.empty() && (marked || spaced)) out.push_back(marked ? '\'' : ' ');
        spaced = false;
        out.push_back(ch);
    }
    for (; at < keys.size() && keys[at] == '\''; ++at) {
        if (!out.empty() && out.back() != '\'') out.push_back('\'');
    }
    return at == keys.size() ? out : shown;
}

bool is_lowercase_letters(const std::string &text) {
    return std::all_of(text.begin(), text.end(), [](char ch) { return ch >= 'a' && ch <= 'z'; });
}

bool is_bare_letter(const Query &query) {
    const std::string &typed = query.composition.literal();
    return query.traits.full_pinyin && (typed == "i" || typed == "u" || typed == "v");
}

bool typed_behind_a_guide(const HelpcodeSplit &helpcode) {
    const auto &marks = helpcode.readings.front().marks;
    return std::any_of(marks.begin(), marks.end(), [](const HelpcodeMark &mark) { return !mark.separated; });
}

const std::string &letter_word_keys(const Query &query, const std::string &pinyin, const HelpcodeSplit &helpcode) {
    if (!helpcode.active()) return query.composition.keys;
    const bool direct =
        query.traits.shuangpin_codes && (query.options.direct_helpcode || !typed_behind_a_guide(helpcode));
    return direct ? query.composition.keys : pinyin;
}

void add_latin_sentence(const Query &query, Lookup &lookup, const TypedCodes &codes_of,
                        const std::vector<LatinWord> &mine, arrangement::MixedSources &sources) {
    std::vector<LatinWord> words = latin_words();
    words.insert(words.end(), mine.begin(), mine.end());
    const auto path = latin_path(query.composition.keys, words, codes_of);
    if (!path) return;
    auto sentence = lookup.latin_sentence(query, *path);
    if (!sentence) return;
    const bool offered = std::any_of(sources.latin.begin(), sources.latin.end(),
                                     [&](const Candidate &c) { return c.text == sentence->text; });
    if (offered) return;
    const auto after = std::find_if(sources.ordinary.begin(), sources.ordinary.end(), [&](const Candidate &c) {
        return !c.whole || c.consumed_raw != sentence->consumed_raw ||
               c.source.traits().certainty == Certainty::Guessed;
    });
    sources.ordinary.insert(after, std::move(*sentence));
}

struct Blending {
    const Query &query;
    const std::string &pinyin;
    const HelpcodeSplit &helpcode;
    const std::vector<LatinWord> &mine;
    const TypedCodes &codes_of;
    providers::Spelling spelling;
    int consumed;
};

std::vector<Candidate> blended(Blend blend, const Blending &typed, const arrangement::MixedSources &sources) {
    const Query &query = typed.query;
    const bool mixing = !query.composition.segmented && query.options.mixed_candidates;
    const auto offered = [&](const auto &provider) {
        std::vector<Candidate> out;
        if (!mixing) return out;
        out = arrangement::to_candidates(provider(query, typed.spelling), source_of(blend), typed.consumed);
        for (auto &candidate : out) {
            if (candidate.key.empty()) candidate.key = query.composition.keys;
        }
        return out;
    };
    switch (blend) {
    case Blend::None: return {};
    case Blend::Literal:
        if (query.composition.segmented) return {};
        if (is_bare_letter(query)) return {arrangement::raw_candidate(query.composition)};
        return arrangement::to_candidates(providers::literal(query), source_of(blend), typed.consumed);
    case Blend::Latin: {
        const std::string &letters = letter_word_keys(query, typed.pinyin, typed.helpcode);
        const std::vector<LatinWord> seeded =
            query.resources.user ? providers::seeded_latin_words(*query.resources.user, letters, typed.codes_of)
                                 : std::vector<LatinWord>{};
        return arrangement::to_candidates(providers::latin(latin_words(), letters, typed.codes_of, typed.mine, seeded),
                                          source_of(blend), typed.consumed);
    }
    case Blend::Phrase: return offered(providers::quick_phrase);
    case Blend::Date: return offered(providers::date_time);
    case Blend::DateMenu:
        if (!mixing || !query.options.date_time_menu || sources.dates.empty()) return {};
        return {arrangement::date_menu_entry(sources.dates.front())};
    case Blend::English: {
        std::vector<Candidate> words = offered(providers::english);
        if (mixing) {
            arrangement::apply_learned(words, query.resources.user);
            arrangement::mark_fixed(words, query.resources.user, query.composition.keys, DictionaryKind::English);
        }
        return words;
    }
    case Blend::Emoji: return offered(providers::emoji);
    case Blend::Kaomoji: return offered(providers::kaomoji);
    case Blend::Symbol: return offered(providers::symbol);
    }
    return {};
}

void add_pack_phrases(const Query &query, int consumed, arrangement::MixedSources &sources) {
    for (auto &placed : providers::pack_phrase(query, arrangement::kListLimit)) {
        std::vector<Candidate> row =
            arrangement::to_candidates({std::move(placed.offer)}, Source::QuickPhrase, consumed);
        for (auto &candidate : row) {
            candidate.key = query.composition.keys;
            sources.numbered.emplace_back(std::move(candidate), placed.position);
        }
    }
}

MixedInput gather_mixed(const Query &query, const Scheme &scheme, Lookup &lookup, const std::string &pinyin,
                        const HelpcodeSplit &helpcode, bool initials, std::vector<Candidate> words) {
    const std::string &keys = query.composition.keys;
    const int consumed = static_cast<int>(keys.size());
    MixedInput mixed;
    mixed.fallback = arrangement::raw_candidate(query.composition);
    arrangement::MixedContext &context = mixed.context;
    context.input = to_lower_ascii(keys);
    context.readable = helpcode.active() || scheme.readable(pinyin, query.options);
    context.complete_pinyin = scheme.completes(pinyin, query.options);
    context.english_first_page_count = query.options.cn_en_mixed_input_first_page_count;
    context.shortest_completion = static_cast<size_t>(query.options.cn_en_mixed_input_min_chars);
    context.date_leads = is_english_date_keyword(context.input);
    if (query.resources.user && query.options.frequency_mode != FrequencyMode::Disabled) {
        context.learned_english_position = learning::english_position_of(*query.resources.user, context.input);
        if (query.options.quick_phrase_frequency)
            context.phrase_step = learning::phrase_step_of(*query.resources.user, context.input);
    }

    words.erase(std::remove_if(words.begin(), words.end(), [](const Candidate &c) { return c.source == Source::Raw; }),
                words.end());
    arrangement::MixedSources &sources = mixed.sources;
    sources.ordinary = std::move(words);
    arrangement::mark_fixed(sources.ordinary, query.resources.user, keys, DictionaryKind::Pinyin);
    if (query.traits.full_pinyin && !helpcode.active()) {
        arrangement::restore_fixed_words(sources.ordinary, query.resources.user, keys);
    }
    const auto codes_of = [&](const std::string &syllable) { return scheme.codes_of(syllable, query.options); };
    const std::vector<LatinWord> mine =
        query.resources.user ? providers::user_latin_words(*query.resources.user) : std::vector<LatinWord>{};
    providers::Spelling spelling;
    if (is_lowercase_letters(keys)) {
        spelling.letters = keys;
        spelling.full = scheme.full_spelling(keys, query.options);
    }
    const Blending typed{query, pinyin, helpcode, mine, codes_of, std::move(spelling), consumed};
    for (const Blend blend : kBlends) arrangement::put(sources, blend, blended(blend, typed, sources));
    const auto hinted = std::stable_partition(sources.phrases.begin(), sources.phrases.end(),
                                              [&](const Candidate &c) { return c.key == keys; });
    sources.phrase_hints.assign(std::make_move_iterator(hinted), std::make_move_iterator(sources.phrases.end()));
    sources.phrases.erase(hinted, sources.phrases.end());
    if (!query.composition.segmented && query.options.mixed_candidates) add_pack_phrases(query, consumed, sources);
    if (!helpcode.active()) add_latin_sentence(query, lookup, codes_of, mine, sources);
    const bool composed =
        std::any_of(sources.ordinary.begin(), sources.ordinary.end(), [](const Candidate &c) { return c.composed; });
    if (initials || composed || sources.ordinary.empty())
        sources.trailing_literal = arrangement::raw_candidate(query.composition);
    return mixed;
}

} // namespace

LocalCandidates find_local(const Query &query, const ModeSet &modes, const Scheme &scheme, Lookup &lookup, T9Index &t9,
                           const HelpcodeSplit &previous) {
    const ModeContext context{query.options, query.traits, query.resources.phrases};
    if (auto taken = find_japanese(query, modes, lookup, t9)) {
        taken->mode = modes.active(context, query.composition);
        return std::move(*taken);
    }
    LocalCandidates local;
    if (modes.query(query, local.candidates)) {
        local.taken_by_mode = true;
        arrangement::apply_learned(local.candidates, query.resources.user);
        local.mode = modes.active(context, query.composition);
        if (const auto typed = modes.spells_english(query)) {
            finish_temporary_english(*typed, local.candidates);
        } else if (query.options.mode == InputMode::English && !query.traits.grid_keys) {
            finish_english(query, lookup, local.candidates);
        }
        if (query.traits.grid_keys) local.reading_line = english_grid_reading(query, local.candidates);
        local.helpcode = previous;
        return local;
    }
    if (scheme.exclusive(query.options)) {
        Conversion conversion = lookup.convert(query, scheme.read(query, {}));
        local.candidates = std::move(conversion.candidates);
        local.segments = std::move(conversion.segments);
        return local;
    }

    local.helpcode = split_helpcode(query, scheme);
    local.syllable_table = query.resources.helpcode.shuangpin;
    const bool coded = local.helpcode.active();
    const bool mixes = query.traits.mixes_local && query.options.mode == InputMode::Chinese;
    local.pinyin = coded ? local.helpcode.readings.front().pinyin : query.composition.keys;
    const std::string &pinyin = local.pinyin;
    HelpcodeCandidates helpcoded;
    Reading reading;
    std::vector<Candidate> found;
    if (coded) {
        helpcoded = find_with_helpcode(query, scheme, local.helpcode, lookup);
        found = std::move(helpcoded.matched);
    } else {
        reading = scheme.read(query, pinyin);
        if (reading.kind == Reading::Kind::Grid) {
            find_grid(query, scheme, reading, lookup, t9, local);
            return local;
        }
        if (reading.kind == Reading::Kind::Code) {
            local.candidates = find_code_table(query, reading, lookup);
            return local;
        }
        found = arrangement::combine(lookup.find(query, reading));
        local.sentences = lookup.sentence_choices(query, reading);
    }
    const size_t limit = coded ? std::numeric_limits<size_t>::max() : arrangement::kListLimit;
    if (scheme.ranks_lookup()) arrangement::rank_candidates(found, limit);
    arrangement::apply_learned(found, query.resources.user);
    if (!coded) lookup.complete(query, reading, arrangement::leader(found), found);
    arrangement::place_completions(found);
    arrangement::rank_candidates(found, limit);
    if (!coded) arrangement::list_longer_words_first(found);
    if (coded) {
        arrangement::apply_learned(helpcoded.literal, query.resources.user);
        arrangement::order_by_helpcode(found, local.helpcode, *helpcode_table(query), std::move(helpcoded.literal));
        if (found.size() > arrangement::kListLimit) found.resize(arrangement::kListLimit);
        if (mixes) {
            arrangement::mark_fixed(found, query.resources.user, query.composition.keys, DictionaryKind::Pinyin);
        }
        lead_with_reading_of(found, local.helpcode);
        local.pinyin = local.helpcode.readings.front().pinyin;
    }
    if (!coded) {
        if (auto mended = lookup.mended_pairs(query, scheme.slip_codes(query.options), found, reading.spelled)) {
            found.erase(
                std::remove_if(found.begin(), found.end(), [&](const Candidate &c) { return c.text == mended->text; }),
                found.end());
            found.insert(found.begin(), std::move(*mended));
        }
    }
    show_helpcodes(query, found);

    if (mixes) {
        local.mixed =
            gather_mixed(query, scheme, lookup, pinyin, local.helpcode, !reading.spelled.empty(), std::move(found));
        return local;
    }
    std::vector<Candidate> literal = arrangement::to_candidates(providers::literal(query), Source::Raw,
                                                                static_cast<int>(query.composition.keys.size()));
    local.candidates = std::move(literal);
    local.candidates.insert(local.candidates.end(), found.begin(), found.end());
    if (local.candidates.empty()) local.candidates.push_back(arrangement::raw_candidate(query.composition));
    return local;
}

namespace {

void keep_typed_first(std::vector<Candidate> &shown, const LocalCandidates &local, const Composition &composition) {
    if (!arrangement::leads_with_word(shown)) return;
    const std::vector<Candidate> own = local.mixed ? arranged(*local.mixed, local.mixed->sources) : local.candidates;
    if (arrangement::leads_with_word(own)) return;
    Candidate typed = own.empty() ? arrangement::raw_candidate(composition.view()) : own.front();
    shown.erase(std::remove_if(shown.begin(), shown.end(), [&](const Candidate &c) { return c.text == typed.text; }),
                shown.end());
    shown.insert(shown.begin(), std::move(typed));
}

} // namespace

std::vector<Candidate> present(const LocalCandidates &local, const arrangement::ExternalList &externals,
                               const Composition &composition, const Scheme &scheme, const SessionOptions &options) {
    if (composition.empty() || scheme.exclusive(options)) return local.candidates;
    const int consumed = static_cast<int>(composition.raw().size());
    std::vector<Candidate> shown = local.candidates;
    if (local.mixed) {
        arrangement::MixedSources sources = local.mixed->sources;
        externals.add_to(sources, composition.version(), consumed);
        shown = arranged(*local.mixed, std::move(sources));
    } else {
        externals.insert_into(shown, composition.version(), consumed);
    }
    arrangement::drop_unfit_externals(shown, local.helpcode, local.syllable_table);
    arrangement::raise_added(shown);
    externals.promote_in(shown, composition.version());
    if (externals.holds_rows(composition.version())) keep_typed_first(shown, local, composition);
    return shown;
}

std::vector<Candidate> arranged(const MixedInput &mixed, arrangement::MixedSources sources) {
    std::vector<Candidate> shown = arrangement::arrange(std::move(sources), mixed.context);
    const bool unfinished_leads = !shown.empty() && shown.front().beyond_typed;
    if (unfinished_leads) {
        shown.erase(std::remove_if(shown.begin(), shown.end(),
                                   [&](const Candidate &c) { return c.text == mixed.fallback.text; }),
                    shown.end());
    }
    if (shown.empty() || unfinished_leads) shown.insert(shown.begin(), mixed.fallback);
    return shown;
}

CompositionReading read_composition(const LocalCandidates &local, const Scheme &scheme, const SessionOptions &options,
                                    uint64_t version) {
    if (local.taken_by_mode) return {{}, false, true, version, local.kana, {}, local.mode};
    return {scheme.syllables(local.pinyin, options),
            local.helpcode.has_code(),
            false,
            version,
            {},
            local.grid_slot,
            '\0',
            local.sentences};
}

std::string preedit(const LocalCandidates &local, const std::vector<Candidate> &shown, const ModeSet &modes,
                    const SchemeSet &schemes, const SessionOptions &options, const CompositionView &composition,
                    PreeditForm form) {
    if (!local.reading_line.empty()) return local.reading_line;
    const ModeContext context{options, traits_of(options.scheme), nullptr};
    if (auto taken = modes.preedit(context, composition)) return *taken;
    std::string typed = schemes.preedit(options, composition, local.helpcode, form);
    if (traits_of(options.scheme).full_pinyin && options.mode == InputMode::Chinese && !local.helpcode.active()) {
        if (auto swapped = neighbouring_key_reading(shown, composition.keys)) return joined(local.segments) + *swapped;
        const std::string read = read_as_first(shown, composition.keys, std::move(typed));
        return joined(local.segments) + keeping_typed_marks(spelled_preedit(shown, read), composition.keys);
    }
    return joined(local.segments) + spelled_preedit(shown, typed);
}

std::string in_typed_case(std::string line, const LocalCandidates &local, const SessionOptions &options,
                          const CompositionView &composition) {
    const auto is_capital = [](char ch) { return ch >= 'A' && ch <= 'Z'; };
    const std::string &typed = composition.literal();
    const bool own_line = local.taken_by_mode || !local.reading_line.empty() || traits_of(options.scheme).spells_zhuyin;
    if (options.mode != InputMode::Chinese || own_line || composition.origin == CompositionOrigin::Grid ||
        std::none_of(typed.begin(), typed.end(), is_capital))
        return line;
    if (local.helpcode.active() && !is_capital(typed.front())) return line;
    return joined(local.segments) + typed;
}

std::string reading_key(const CompositionReading &reading, const std::string &raw) {
    if (reading.taken_by_mode) return raw;
    std::string key;
    for (const auto &syllable : reading.syllables) {
        if (!syllable.complete) return {};
        if (!key.empty()) key += '\'';
        key += canonical_umlaut(syllable.text);
    }
    return key;
}

} // namespace pipeline
} // namespace msime
