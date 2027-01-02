#include "grid_fixture.h"
#include "helpcode_support.h"

#include "msime/capi/letter_caret.h"
#include "msime/capi/modes.h"

using grid_fixture::type;

namespace {

bool offers(MsimeSession *session, const std::string &text) {
    for (int i = 0; i < msime_candidate_count(session); ++i) {
        if (msime_candidate_text(session, i) == text) return true;
    }
    return false;
}

void a_wrong_key_in_the_middle_is_replaced() {
    grid_fixture::Session owned("letter_caret", grid_fixture::words_a());
    MsimeSession *session = owned.s;
    msime_set_scheme(session, 0);
    CHECK(msime_letter_caret(session) == -1);
    CHECK(!msime_letter_move_caret(session, -1));
    type(session, "nuhao");
    CHECK(msime_letter_caret(session) == 5);
    CHECK(!msime_letter_move_caret(session, 1));
    CHECK(msime_letter_move_caret(session, -3));
    CHECK(msime_letter_caret(session) == 2);
    CHECK_TEXT(msime_raw(session), "nuhao");
    CHECK(msime_backspace(session));
    CHECK_TEXT(msime_raw(session), "nhao");
    CHECK(msime_letter_caret(session) == 1);
    type(session, "i");
    CHECK_TEXT(msime_raw(session), "nihao");
    CHECK(msime_letter_caret(session) == 2);
    CHECK(offers(session, "你好"));
}

void the_caret_stops_at_both_ends() {
    grid_fixture::Session owned("letter_caret_ends", grid_fixture::words_a());
    MsimeSession *session = owned.s;
    msime_set_scheme(session, 0);
    type(session, "hao");
    CHECK(msime_letter_move_caret(session, -9));
    CHECK(msime_letter_caret(session) == 0);
    CHECK(!msime_letter_move_caret(session, -1));
    msime_backspace(session);
    CHECK_TEXT(msime_raw(session), "hao");
    type(session, "ni");
    CHECK_TEXT(msime_raw(session), "nihao");
    CHECK(msime_letter_caret(session) == 2);
    CHECK(msime_letter_move_caret(session, 9));
    CHECK(msime_letter_caret(session) == 5);
}

void capitals_and_cuts_stay_where_they_were_typed() {
    grid_fixture::Session owned("letter_caret_case", grid_fixture::words_a());
    MsimeSession *session = owned.s;
    msime_set_scheme(session, 0);
    type(session, "nihao");
    CHECK(msime_letter_move_caret(session, -3));
    type(session, "'");
    CHECK_TEXT(msime_raw(session), "ni'hao");
    CHECK(msime_letter_caret(session) == 3);
    CHECK(offers(session, "你好"));
}

void a_semicolon_final_is_judged_by_the_keys_before_the_caret() {
    grid_fixture::Session owned("letter_caret_semicolon",
                                {{{"jing", "静", 100}, {"ni", "你", 100}, {"jing'ni", "静你", 1000}}, {}});
    MsimeSession *session = owned.s;
    msime_set_scheme(session, 1);
    msime_set_shuangpin(session, static_cast<int>(msime::ShuangpinScheme::Microsoft));
    type(session, "jnih");
    CHECK(msime_letter_move_caret(session, -3));
    CHECK(msime_input_letter(session, ';') == 1);
    CHECK_TEXT(msime_raw(session), "j;nih");
    CHECK(msime_letter_caret(session) == 2);
}

void grid_readings_keep_their_own_caret() {
    grid_fixture::Session owned("letter_caret_grid", grid_fixture::words_a());
    MsimeSession *session = owned.s;
    type(session, "64426");
    CHECK(msime_letter_caret(session) == -1);
    CHECK(!msime_letter_move_caret(session, -1));
}

void quick_modes_have_no_letter_caret() {
    grid_fixture::Session owned("letter_caret_modes", grid_fixture::words_a());
    MsimeSession *session = owned.s;
    msime_set_scheme(session, 0);
    type(session, "U4e");
    CHECK(msime_active_mode(session) != 0);
    CHECK(msime_letter_caret(session) == -1);
    CHECK(!msime_letter_move_caret(session, -1));
}

} // namespace

int main() {
    a_wrong_key_in_the_middle_is_replaced();
    the_caret_stops_at_both_ends();
    capitals_and_cuts_stay_where_they_were_typed();
    a_semicolon_final_is_judged_by_the_keys_before_the_caret();
    grid_readings_keep_their_own_caret();
    quick_modes_have_no_letter_caret();
    return report();
}
