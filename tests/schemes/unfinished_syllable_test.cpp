#include "capi/handle.h"
#include "msime/capi/dictionary.h"
#include "msime/utf8.h"
#include "support.h"

#include <algorithm>
#include <string>
#include <vector>

namespace {

std::vector<std::string> words_for(MsimeSession *s, const std::string &keys) {
    msime_clear(s);
    for (const char key : keys) msime_input_letter(s, key);
    std::vector<std::string> out;
    for (int i = 0; i < msime_candidate_count(s); ++i) {
        const std::string source = msime_candidate_source(s, i);
        if (source == "prefix" || source == "quanpin" || source == "user") out.emplace_back(msime_candidate_text(s, i));
    }
    return out;
}

bool only_characters(const std::vector<std::string> &words) {
    for (const auto &word : words) {
        if (msime::utf8_char_count(word) != 1) return false;
    }
    return !words.empty();
}

} // namespace

int main(int argc, char **argv) {
    Fixture fixture(argc, argv, "unfinished_syllable");
    MsimeSession *s = fixture.s;
    const std::vector<std::string> first{"你", "年", "呢", "能", "嗯", "那"};

    for (const int scheme : {0, 1}) {
        msime_set_scheme(s, scheme);
        msime_set_shuangpin(s, 0);
        for (const char *letter : {"a", "b", "c", "d", "e", "f", "g", "h", "j", "k", "l", "m",
                                   "n", "o", "p", "q", "r", "s", "t", "w", "x", "y", "z"}) {
            CHECK(only_characters(words_for(s, letter)));
        }
        const auto words = words_for(s, "n");
        CHECK(words.size() == 24);
        CHECK(std::vector<std::string>(words.begin(), words.begin() + 6) == first);
    }
    for (const char *key : {"u", "i", "v"}) CHECK(only_characters(words_for(s, key)));

    msime_set_scheme(s, 0);
    for (const char *keys : {"sh", "zh", "zho", "zhon", "lv"}) CHECK(only_characters(words_for(s, keys)));
    CHECK(words_for(s, "nih").front() == "你好");

    CHECK(msime_user_add_word(s, "chong'dian'bao", "充电宝") == 1);
    CHECK(only_characters(words_for(s, "c")));
    const auto own = words_for(s, "chon");
    CHECK(std::find(own.begin(), own.end(), "充电宝") != own.end());

    const auto lists = [&](const std::string &keys, const std::string &word) {
        const auto words = words_for(s, keys);
        return std::find(words.begin(), words.end(), word) != words.end();
    };
    CHECK(msime_user_add_word(s, "n", "嗯哼") == 1);
    CHECK(lists("n", "嗯哼"));

    CHECK(!lists("sh", "世间"));
    words_for(s, "shi'jian");
    CHECK(msime_pin_candidate(s, "世间") == 1);
    CHECK(lists("sh", "世间"));
    CHECK(lists("s", "世间"));

    CHECK(!lists("sh", "时间"));
    using msime::learning::FixRecord;
    s->data->words().commit({FixRecord{{msime::DictionaryKind::Pinyin, "sh"}, "shi'jian", "时间", 1}});
    CHECK(words_for(s, "sh").front() == "时间");
    CHECK(msime_fixed_position(s, 0) == 1);

    const auto fix = [&](const std::string &input, const std::string &key, const std::string &word) {
        s->data->words().commit({FixRecord{{msime::DictionaryKind::Pinyin, input}, key, word, 1}});
    };
    fix("zho", "zhong'guo", "中国");
    CHECK(words_for(s, "zho").front() == "中国");
    fix("sho", "shou'xian", "首先");
    fix("nia", "nian'qing", "年轻");
    CHECK(words_for(s, "nia").front() == "年轻");

    CHECK(msime_set_helpcode(s, (fixture.dict_dir + "/../helpcode/xiaohe.txt").c_str()) == 1);
    CHECK(msime_set_option_by_key(s, "helpcode.quanpin_helpcode", 1) == 1);
    words_for(s, "niA");
    CHECK(msime_candidate_count(s) > 0);
    CHECK(!has_candidate(s, "年轻"));
    for (const int direct : {0, 1}) {
        msime_set_scheme(s, 1);
        msime_set_shuangpin(s, 0);
        CHECK(msime_set_option_by_key(s, "helpcode.shuangpin_direct_helpcode", direct) == 1);
        CHECK(!lists("sh", "时间"));
        CHECK(!lists("zho", "中国"));
        CHECK(!lists("sho", "首先"));
    }
    msime_set_scheme(s, 0);
    fix("sh", "sang'shi", "丧事");
    CHECK(!lists("sh", "丧事"));
    CHECK(msime_dictionary_delete(s, 0, "zhong'guo", "中国") == 0);
    fix("zho", "zhong'guo", "中国");
    CHECK(!lists("zho", "中国"));
    return report();
}
