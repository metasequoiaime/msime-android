#include "language_support.h"
#include "lookup/next_words.h"

#include "msime/capi/dictionary.h"
#include "msime/capi/language_model.h"
#include "msime/capi/next_words.h"
#include "msime/capi/output.h"
#include "msime/resources/local_tables.h"
#include "msime/resources/packed_dictionary.h"

#include <algorithm>

namespace {

const char *const kDictionary = "next_words.dict";
const std::vector<std::string> kAfterVery{"甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸", "子", "丑", "寅"};

void hide_words(const std::string &directory, const std::string &listed) {
    std::filesystem::create_directories(directory);
    std::ofstream(directory + "/sensitive_words.txt", std::ios::binary) << listed << "\n";
    msime::load_local_tables(directory);
}

std::vector<std::string> after(MsimeSession *s, MsimeNextWords *words, const std::string &before) {
    std::vector<std::string> texts;
    MsimeNextWordsJob *job = msime_next_words_prepare(s, before.c_str());
    if (!job) return texts;
    msime_next_words_run(words, job);
    const int count = msime_next_words_finish(s, job);
    for (int i = 0; i < count; ++i) texts.emplace_back(msime_next_words_text(job, i));
    CHECK(std::string(msime_next_words_text(job, count)).empty());
    CHECK(std::string(msime_next_words_text(job, -1)).empty());
    msime_next_words_job_free(job);
    return texts;
}

using Texts = std::vector<std::string>;

} // namespace

int main(int argc, char **argv) {
    CHECK(argc > 1);
    hide_words("next_words_tables", "禁甲");
    std::vector<DictionaryEntry> entries{{"sheng'ri", "生日", 900}, {"kuai'le", "快乐", 800},
                                         {"li'wu", "礼物", 700},    {"dan'gao", "蛋糕", 600},
                                         {"de", "的", 9000},        {"tian'qi", "天气", 500},
                                         {"jin'tian", "今天", 500}, {"jin'tian'tian'qi", "今天天气", 10},
                                         {"jin'jia", "禁甲", 500},  {"hen", "很", 400}};
    for (const auto &word : kAfterVery) entries.push_back({"a", word, 10});
    write_dictionary(kDictionary, entries);
    ModelWords model{{{"生日", -3.0},
                      {"快乐", -3.0},
                      {"礼物", -3.0},
                      {"蛋糕", -3.5},
                      {"的", -1.0},
                      {"天气", -3.0},
                      {"今天", -2.0},
                      {"今天天气", -3.5},
                      {"很", -2.0},
                      {"未收", -2.0},
                      {"禁甲", -3.0}},
                     {{"生日 快乐", -0.5},
                      {"生日 礼物", -0.9},
                      {"生日 的", -1.5},
                      {"生日 未收", -0.1},
                      {"生日 禁甲", -0.1},
                      {"蛋糕 的", -0.5},
                      {"蛋糕 礼物", -0.6},
                      {"天气 很", -0.5},
                      {"天气 的", -2.0},
                      {"今天 天气", -2.5}},
                     {{"今天 天气 的", -0.3}}};
    for (const auto &word : kAfterVery) {
        model.unigrams.emplace_back(word, -3.0);
        model.bigrams.emplace_back("很 " + word, -1.5);
    }
    const std::string path = build_model("next_words", model);

    const std::string sixteen = "一二三四五六七八九十甲乙丙丁戊己";
    CHECK(msime::trailing_han("生日，快乐" + sixteen) == sixteen);

    std::filesystem::remove_all("next_words_user");
    MsimeSession *s = msime_create();
    CHECK(msime_init(s, kDictionary, "", "next_words_user") == 1);
    MsimeNextWords *words = msime_next_words_open(kDictionary);
    CHECK(words != nullptr);

    CHECK(msime_next_words_prepare(s, "生日") == nullptr);
    CHECK(msime_next_words_prepare(nullptr, "生日") == nullptr);
    CHECK(msime_next_words_prepare(s, nullptr) == nullptr);

    msime_set_language_model(s, msime_language_model_open(path.c_str()));
    CHECK(after(s, words, "生日") == (Texts{"快乐", "礼物", "的"}));
    CHECK(after(s, words, "祝你，生日") == (Texts{"快乐", "礼物", "的"}));
    CHECK(after(s, words, "蛋糕") == (Texts{"礼物", "的"}));
    CHECK(after(s, words, "很").size() == 12);
    CHECK(after(s, words, "快乐").empty());
    CHECK(after(s, words, "生日，").empty());
    CHECK(after(s, words, "生日abc").empty());
    CHECK(after(s, words, "").empty());
    CHECK(after(s, words, "龘").empty());
    CHECK(after(s, words, "今天天气") == (Texts{"的", "很"}));

    msime_use_converter(s, msime_load_converter((std::string(argv[1]) + "/../opencc").c_str()));
    CHECK(msime_set_option_by_key(s, "input.character_set", 1) == 1);
    CHECK(after(s, words, "生日") == (Texts{"快樂", "禮物", "的"}));
    CHECK(after(s, words, "今天天氣") == (Texts{"的", "很"}));
    CHECK(msime_set_option_by_key(s, "input.character_set", 0) == 1);

    CHECK(msime_dictionary_delete(s, 0, "kuai'le", "快乐") == 0);
    CHECK(after(s, words, "生日") == (Texts{"礼物", "的"}));

    msime_set_language_model(s, nullptr);
    CHECK(msime_next_words_prepare(s, "生日") == nullptr);
    msime_next_words_free(words);
    msime_destroy(s);

    msime::resources::PackedDictionary packed;
    CHECK(packed.heaviest_texts(3).empty());
    CHECK(packed.open(kDictionary) == msime::resources::OpenResult::kOk);
    Texts heaviest = packed.heaviest_texts(2);
    std::sort(heaviest.begin(), heaviest.end());
    CHECK(heaviest == (Texts{"生日", "的"}));
    CHECK(packed.heaviest_texts(100).size() == 10 + kAfterVery.size());
    CHECK(packed.heaviest_texts(0).empty());
    return report();
}
