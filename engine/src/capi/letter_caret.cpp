#include "msime/capi/letter_caret.h"

#include "capi/handle.h"
#include "msime/capi/zhuyin.h"
#include "query/japanese_input.h"

namespace {

bool edited_by_letter(MsimeSession *session) {
    if (!session || msime_zhuyin_active(session)) return false;
    const msime::Session &owner = session->session;
    const msime::CompositionView view = owner.composition().view();
    return !view.keys.empty() && view.listing.empty() && view.origin != msime::CompositionOrigin::Grid &&
           !msime::japanese_prefix(owner.options(), view) && owner.reading().mode == '\0';
}

} // namespace

extern "C" {

int msime_letter_caret(MsimeSession *session) {
    if (!edited_by_letter(session)) return -1;
    return static_cast<int>(session->session.composition().grid_caret());
}

int msime_letter_move_caret(MsimeSession *session, int delta) {
    if (!edited_by_letter(session)) return 0;
    return session->session.edit([delta](msime::Composition &held) { return held.move_caret(delta, {}); }) ? 1 : 0;
}

} // extern "C"
