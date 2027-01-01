#pragma once

#include "lookup/lookup.h"
#include "msime/types/candidate.h"
#include "msime/types/helpcode_split.h"
#include "schemes/scheme.h"

#include <vector>

namespace msime {
namespace pipeline {

struct HelpcodeCandidates {
    std::vector<Candidate> matched;
    std::vector<Candidate> literal;
};

HelpcodeCandidates find_with_helpcode(const Query &query, const Scheme &scheme, const HelpcodeSplit &split,
                                      Lookup &lookup);
HelpcodeSplit split_helpcode(const Query &query, const Scheme &scheme);
void lead_with_reading_of(const std::vector<Candidate> &ranked, HelpcodeSplit &split);
void show_helpcodes(const Query &query, std::vector<Candidate> &candidates);

} // namespace pipeline
} // namespace msime
