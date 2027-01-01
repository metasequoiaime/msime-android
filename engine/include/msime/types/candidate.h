#pragma once

#include "msime/types/candidate_source.h"
#include "msime/types/dictionary_kind.h"

#include <cstddef>
#include <cstdint>
#include <string>
#include <type_traits>

namespace msime {

enum class HanEdge { First, Last };

struct Candidate {
    Candidate() {}

    std::string text;
    std::string key; // canonical pinyin key used for learning
    CandidateSource source;
    std::string annotation; // optional secondary display (e.g. pinyin)
    double score = 0;
    int consumed_raw = 0; // raw input units consumed when selected
    bool whole = true;    // covers the complete raw input
    int32_t weight = 0;
    bool is_user = false;
    DictionaryKind kind = DictionaryKind::Pinyin;
    bool marked = false;
    bool spaced = false;
    std::string word{};
    std::string spelling{};
    int fixed_position = 0;
    int dropped_tail = 0;
    size_t helpcode_reading = 0;
    bool added = false;
    bool beyond_typed = false;
    bool spelled_out = false;
    bool composed = false;
    bool respaced = false;
};

static_assert(!std::is_aggregate_v<Candidate>, "a Candidate is filled member by member, never by position");

} // namespace msime
