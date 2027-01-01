#include "helpcode_support.h"

namespace {

std::string split_of(MsimeSession *s, const std::string &keys) {
    type_keys(s, keys);
    const std::string split = msime_preedit_split(s);
    const std::string full = msime_preedit_full(s);
    return top(s) + " " + split + " " + full;
}

} // namespace

int main(int argc, char **argv) {
    Fixture fixture(argc, argv, "helpcode_direct_shown");
    MsimeSession *s = fixture.s;
    msime_set_scheme(s, 1);
    msime_set_shuangpin(s, 0);
    CHECK(msime_set_helpcode(s, (fixture.dict_dir + "/../helpcode/xiaohe.txt").c_str()) == 1);
    turn_on(s, {"helpcode.shuangpin_direct_helpcode"});

    CHECK(split_of(s, "ujiujmj") == "删除键 uj'iu'jmj shan'chu'jianj");
    CHECK(syllable(s, 1) == "chu");
    CHECK(split_of(s, "ujiujm") == "删除见 uj'iu'jm shan'chu'jian");
    CHECK(split_of(s, "ujiujmjuuru") == "删除键输入 uj'iu'jmj'uu'ru shan'chu'jianj'shu'ru");
    for (const char *word : {"ww jn hu", "so yiv", "ui jmm", "mw yzu", "bk bu ui", "vu yc ui", "ui yb ww"}) {
        std::string keys, shown;
        for (const char *ch = word; *ch; ++ch) {
            if (*ch != ' ') keys += *ch;
            shown += *ch == ' ' ? '\'' : *ch;
        }
        type_keys(s, keys);
        CHECK(msime_preedit_split(s) == shown);
    }
    CHECK(split_of(s, "ujiu") == "删除 uj'iu shan'chu");
    CHECK(split_of(s, "uiauib") == "事实 uia'uib shia'shib");
    CHECK(split_of(s, "nirhcnuijp") == "你好世界 nir'hcn'ui'jp nir'haon'shi'jie");

    type_keys(s, "jmbkd");
    CHECK(top(s) == "剪开");
    CHECK(std::string(msime_preedit_split(s)) == "jmb'kd");
    CHECK(msime_fix_candidate(s, "坚冰", 1) == 1);
    type_keys(s, "jmbkd");
    CHECK(top(s) == "坚冰");
    CHECK(std::string(msime_preedit_split(s)) == "jm'bkd");
    return report();
}
