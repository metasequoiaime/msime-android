#include "helpcode_support.h"

namespace {

std::string shown(MsimeSession *s, const std::string &keys) {
    type_keys(s, keys);
    return msime_preedit_split(s);
}

} // namespace

int main(int argc, char **argv) {
    Fixture fixture(argc, argv, "helpcode_direct_cut");
    MsimeSession *s = fixture.s;
    msime_set_scheme(s, 1);
    msime_set_shuangpin(s, 0);
    CHECK(msime_set_helpcode(s, (fixture.dict_dir + "/../helpcode/xiaohe.txt").c_str()) == 1);

    type_keys(s, "ui");
    CHECK(msime_input_letter(s, '\'') == 0);
    CHECK(std::string(msime_raw(s)) == "ui");

    turn_on(s, {"helpcode.shuangpin_direct_helpcode"});
    msime_clear(s);
    CHECK(msime_input_letter(s, '\'') == 0);
    CHECK(msime_composing(s) == 0);

    CHECK(shown(s, "jmbkd") == "jmb'kd");
    CHECK(top(s) == "剪开");
    CHECK(shown(s, "jm'bkd") == "jm'bkd");
    CHECK(top(s) == "坚冰");
    CHECK(!has_candidate(s, "剪开"));
    CHECK(shown(s, "jmb'kd") == "jmb'kd");
    CHECK(top(s) == "剪开");

    CHECK(shown(s, "ui'") == "ui'");
    CHECK(msime_candidate_count(s) > 0);
    CHECK(msime_input_letter(s, '\'') == 0);
    CHECK(std::string(msime_raw(s)) == "ui'");
    msime_backspace(s);
    CHECK(std::string(msime_raw(s)) == "ui");

    type_keys(s, "uj'iu'jmj");
    CHECK(top(s) == "删除键");
    CHECK(std::string(msime_preedit_full(s)) == "shan'chu'jianj");
    const int first = position_of(s, "删除");
    CHECK(first >= 0);
    CHECK(std::string(msime_select(s, first)).empty());
    CHECK(std::string(msime_raw(s)) == "jmj");

    type_keys(s, "u");
    CHECK(msime_input_letter(s, '\'') == 0);
    for (const char *keys : {"ui'u", "ui'qq", "ui'qqq", "uia'qqu"}) {
        type_keys(s, keys);
        CHECK(std::string(msime_raw(s)) == keys);
        CHECK(msime_candidate_count(s) > 0);
    }
    return report();
}
