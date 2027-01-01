#pragma once

#include "msime/learning/user_dictionary.h"
#include "msime/types/candidate.h"

#include <string>
#include <vector>

namespace msime {
namespace arrangement {

void mark_fixed(std::vector<Candidate> &list, const UserDictionary *user, const std::string &input, DictionaryKind own);

// Puts back words fixed under an unfinished full-pinyin syllable that its own candidates leave out.
void restore_fixed_words(std::vector<Candidate> &list, const UserDictionary *user, const std::string &input);

void place_fixed(std::vector<Candidate> &list);

} // namespace arrangement
} // namespace msime
