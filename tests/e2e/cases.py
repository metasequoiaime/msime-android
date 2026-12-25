
def expect(committed=None, preedit=None, **more):
    wanted = dict(more)
    if committed is not None:
        wanted["committed"] = committed
    if preedit is not None:
        wanted["preedit"] = preedit
    return ("expect", wanted)


def case(name, *steps, field="text", prefs=None, known_fail=None):
    return {"name": name, "steps": list(steps), "field": field, "prefs": prefs or {}, "known_fail": known_fail}


def words(name, first, second, prefs=None):
    steps = []
    done = ""
    for keys, preedit, word in (first, second):
        steps += [("type", keys), expect(done, preedit), ("shot", f"candidates-{len(done)}"), ("key", "space")]
        done += word
        steps.append(expect(done, ""))
    return case(name, *steps, prefs=prefs)


SHUANGPIN = {"chinese_scheme": 1}
WUBI = {"chinese_scheme": 2}
ZHUYIN = {"chinese_scheme": 3}
NINE = {"keyboard_type": 1}



POPUP_MENU = ("弹出菜单是输入法窗口上一个可获得焦点的 PopupWindow；Android 14 在它拿到焦点时收起键盘，"
              "菜单项点不到（KeyPopup.showMenuAt）")
RESTART_DUPLICATES = ("onStartInput 在引擎仍在组字时渲染，回到编辑框会把预编辑再插入一次"
                      "（MsimeInputService.onStartInput）")
BACKSPACE_LEAVES_LETTER = ("删掉最后一个组字字母时它被上屏：updateView 没有先清掉组字文字就调用了 "
                           "finishComposingText（MsimeInputService.updateView）")
ALT_POPUP = ("长按备选键盘以 MATCH_PARENT 加进 wrap_content 的根视图，按住时输入视图长到全屏，滑动够不到"
             "（KeyPopup.showAltKeyboard）")


def chinese_field(field):
    return case(f"field-{field.replace('_', '-')}-chinese",
                ("type", "nihao"), ("shot", "composing"), expect("", "ni hao"),
                ("key", "space"), expect("你好", ""),
                field=field)


def password_english(field):
    return case(f"field-{field.replace('_', '-')}-english",
                ("type", "nihao"), ("shot", "typed"), expect(text="nihao"),
                field=field)


def password_direct(field):
    return case(f"field-{field.replace('_', '-')}-direct",
                ("type", "nihao"), ("shot", "typed"), expect("nihao", ""),
                ("key", "space"), expect("nihao ", ""),
                field=field)


PASSWORDS = ("password", "visible_password", "web_password")

CASES = [
    case("smoke-quanpin-space", ("type", "nihao"), expect("", "ni hao"), ("shot", "composing"),
         ("key", "space"), expect("你好", "")),
    case("smoke-quanpin-tap-first", ("type", "nihao"), expect("", "ni hao"), ("cand", 0), expect("你好", "")),
    case("candidate-first-left-edge", ("type", "nihao"), expect("", "ni hao"), ("cand_edge",), expect("你好", ""),
         known_fail="第一页上隐藏的上一页箭头占掉首个候选左侧 24dp（CandidateView.onTouchEvent）"),
    case("smoke-backspace-to-empty", ("type", "nih"), expect("", "nih"),
         ("key", "delete"), ("key", "delete"), ("key", "delete"), expect("", "", text=""),
         ("wait_view", "toolbar"), ("shot", "idle"),
         ("key", "space"), expect(" ", ""), known_fail=BACKSPACE_LEAVES_LETTER),
    case("smoke-partial-select", ("type", "nihaoshijie"), expect("", "ni hao shi jie"), ("shot", "sentence"),
         ("cand", 5), expect("你好", "shi jie"), ("shot", "rest"),
         ("key", "space"), expect("你好世界", "")),
    words("scheme-quanpin", ("nihao", "ni hao", "你好"), ("zhongguo", "zhong guo", "中国")),
    words("scheme-shuangpin", ("nihc", "nihc", "你好"), ("vsgo", "vsgo", "中国"), prefs=SHUANGPIN),
    words("scheme-wubi", ("wqvb", "wqvb", "你好"), ("khlg", "khlg", "中国"), prefs=WUBI),
    words("scheme-zhuyin", ("ㄋㄧˇㄏㄠˇ", "ㄋㄧˇㄏㄠˇ", "你好"), ("ㄓㄨㄥ ㄍㄨㄛˊ", "ㄓㄨㄥㄍㄨㄛˊ", "中國"),
          prefs=ZHUYIN),
    words("scheme-nine-key", ("64426", "64426", "你好"), ("94664486", "94664486", "中国"), prefs=NINE),
    case("smoke-panels",
         ("toolbar", "emoji"), ("wait_text", "ABC"), ("shot", "emoji"), ("picker", 0), expect("😀", ""), ("tap_text", "ABC"),
         ("wait_gone", "panel_container"),
         ("key", "symbols"), ("wait_text", "ABC"), ("shot", "symbols"), ("tap_text", "ABC"),
         ("wait_gone", "panel_container"),
         ("toolbar", "clipboard"), ("wait_view", "panel_container"), ("shot", "clipboard"),
         ("shell", "input keyevent KEYCODE_BACK"), ("wait_gone", "panel_container"),
         ("toolbar", "menu"), ("wait_text", "用户词库与短语"), ("shot", "menu"),
         ("shell", "input keyevent KEYCODE_BACK"), ("wait_gone", "panel_container"),
         expect("😀", "")),
    case("smoke-password-hides-learned",
         ("type", "shi"), expect("", "shi"), ("cand", 2), expect("十", ""),
         ("type", "shi"), expect("十", "shi"), ("key", "space"), expect("十十", ""),
         ("field", "password"), ("shot", "password-idle"),
         ("type", "shi"), ("shot", "password-typed"), expect(text="shi")),
    case("smoke-switch-app-no-duplicate",
         ("type", "nihao"), expect("", "ni hao"),
         ("shell", "am start -W -a android.settings.SETTINGS"), ("shot", "other-app"),
         ("shell", "input keyevent KEYCODE_BACK"), ("wait_view", "toolbar"), ("shot", "back"),
         expect("ni hao", ""), known_fail=RESTART_DUPLICATES),
    case("smoke-switch-app-then-type",
         ("type", "nihao"), ("key", "space"), expect("你好", ""),
         ("shell", "am start -W -a android.settings.SETTINGS"),
         ("shell", "input keyevent KEYCODE_BACK"), ("wait_view", "toolbar"),
         ("type", "nihao"), expect("你好", "ni hao"), ("key", "space"), expect("你好你好", "")),
    case("smoke-landscape", ("rotate", True), ("shot", "idle"), ("type", "nihao"), expect("", "ni hao"),
         ("shot", "composing"), ("key", "space"), expect("你好", "")),
    case("smoke-dark", ("night",), ("field", "text"), ("shot", "idle"), ("type", "nihao"), expect("", "ni hao"),
         ("shot", "composing"), ("key", "space"), expect("你好", "")),

    case("longpress-letter-default", ("hold_key", "a"), expect("A", "")),
    case("longpress-letter-slide", ("alternate", "a", 11, 1), expect("â", ""), known_fail=ALT_POPUP),
    case("longpress-comma-menu", ("hold_key", ","), ("wait_text", "快捷短语"), ("shot", "menu"),
         ("tap_text", "符号"), ("wait_view", "panel_container"), expect("", ""), known_fail=POPUP_MENU),
    case("longpress-period-menu", ("hold_key", "."), ("wait_text", "剪贴板"), ("shot", "menu"), known_fail=POPUP_MENU),
    case("longpress-space-menu", ("hold_key", "space"), ("wait_text", "切换为英文"), ("shot", "menu"),
         ("tap_text", "切换为英文"), ("type", "hi"), expect("", "hi"), known_fail=POPUP_MENU),
    case("longpress-delete-repeats", ("type", "nihao"), expect("", "ni hao"),
         ("hold_key", "delete", 3), expect("", "", text="")),
    case("swipe-letter-symbol", ("swipe_key", "q", "down"), expect("1", "")),

    case("candidates-next-page", ("type", "shi"), expect("", "shi"), ("cand_button", "next"), ("shot", "page-2"),
         ("cand", 0), expect("市", "")),
    case("candidates-prev-page", ("type", "shi"), expect("", "shi"), ("cand_button", "next"),
         ("cand_button", "prev"), ("cand", 0), expect("是", "")),
    case("candidates-expanded", ("type", "shi"), expect("", "shi"), ("cand_button", "expand"),
         ("wait_view", "expanded_container"), ("shot", "page-1"), ("expanded", 7), expect("式", "")),
    case("candidates-expanded-pages", ("type", "shi"), expect("", "shi"), ("cand_button", "expand"),
         ("wait_view", "expanded_container"), ("expanded", "next"), ("shot", "page-2"), ("expanded", 0),
         expect("识", "")),
    case("candidates-expanded-delete-close", ("type", "shi"), expect("", "shi"), ("cand_button", "expand"),
         ("wait_view", "expanded_container"), ("expanded", "delete"), expect("", "sh"), ("expanded", "close"),
         ("wait_gone", "expanded_container"), expect("", "sh")),

    case("learned-survives-kill",
         ("type", "shi"), expect("", "shi"), ("cand", 2), expect("十", ""),
         ("type", "shi"), expect("十", "shi"), ("key", "space"), expect("十十", ""),
         ("kill_ime",), ("field", "text"), ("type", "shi"), expect("", "shi"), ("key", "space"), expect("十", "")),
    case("pin-survives-kill",
         ("type", "shi"), expect("", "shi"), ("cand_long", 2), ("shot", "menu"), ("tap_text", "置顶该候选"),
         ("key", "space"), expect("十", ""),
         ("kill_ime",), ("field", "text"), ("type", "shi"), expect("", "shi"), ("key", "space"), expect("十", ""),
         known_fail=POPUP_MENU),
    case("delete-survives-kill",
         ("type", "shi"), expect("", "shi"), ("cand", 2), expect("十", ""),
         ("type", "shi"), expect("十", "shi"), ("cand_long", 0), ("shot", "menu"), ("tap_text", "从用户词库删除"),
         ("key", "space"), expect("十是", ""),
         ("kill_ime",), ("field", "text"), ("type", "shi"), expect("", "shi"), ("key", "space"), expect("是", ""),
         known_fail=POPUP_MENU),

    case("traditional-toggle", ("toolbar", "trad"), ("type", "zhongguo"), expect("", "zhong guo"),
         ("shot", "composing"), ("key", "space"), expect("中國", ""),
         ("toolbar", "trad"), ("type", "zhongguo"), ("key", "space"), expect("中國中国", "")),
    case("english-mode", ("key", "lang"), ("type", "hello"), expect("", "hello"), ("shot", "composing"),
         ("key", "space"), expect("hello", ""), ("key", "space"), expect("hello ", ""),
         ("key", "lang"), ("type", "nihao"), expect("hello ", "ni hao")),
    case("english-shift", ("key", "lang"), ("key", "shift"), ("type", "ok"), expect("", "Ok"),
         ("key", "space"), expect("Ok", "")),
    case("punctuation-chinese", ("key", ","), expect("，", ""), ("key", "."), expect("，。", ""),
         ("shot", "typed")),
    case("punctuation-space-turns-ascii", ("key", ","), expect("，", ""), ("key", "space"), expect(", ", "")),
    case("punctuation-english-setting", ("key", ","), ("key", "."), expect(",.", ""),
         prefs={"opt_chinese_punctuation": False}),
    case("enter-search-action", ("shot", "idle"), ("type", "nihao"), expect("", "ni hao"), ("key", "enter"),
         expect("你好", "", actions="3"), field="search"),
    case("enter-multiline-newline", ("type", "nihao"), expect("", "ni hao"), ("key", "enter"),
         expect("你好\n", ""), field="multiline"),
    case("no-learning-field",
         ("type", "shi"), expect("", "shi"), ("cand", 2), expect("十", ""),
         ("field", "text"), ("type", "shi"), expect("", "shi"), ("shot", "candidates"), ("key", "space"),
         expect("是", ""), field="nolearn"),
    case("logcat-has-no-input", ("type", "nihao"), expect("", "ni hao"), ("key", "space"), expect("你好", ""),
         ("call", lambda s: s.check_log(["nihao", "ni hao", "你好"]))),

    chinese_field("short_message"),
    chinese_field("email_subject"),
    chinese_field("web_multiline"),
    chinese_field("uri"),
    chinese_field("person_name"),
    *[password_english(field) for field in PASSWORDS],
    case("field-number-password-digits", ("swipe_key", "q", "down"), ("swipe_key", "w", "down"), expect("12", ""),
         field="number_password"),
    *[password_direct(field) for field in PASSWORDS],
    case("field-number-password-rejects-letters",
         ("shell", "true"), ("type", "nihao"), ("shot", "typed"), expect(text=""), field="number_password"),

    chinese_field("email"),
    chinese_field("long_message"),
    chinese_field("web_edit"),
    case("punctuation-then-word-then-space", ("key", ","), ("type", "nihao"), ("key", "space"), ("key", "space"),
         expect("，你好 ", "")),
    case("punctuation-cursor-moved-then-space", ("key", ","), expect("，", ""),
         ("shell", "input keyevent KEYCODE_DPAD_LEFT"), expect(cursor=0), ("key", "space"), expect(" ，", "")),
    case("punctuation-after-composing-then-space", ("type", "nihao"), ("key", ","), expect("你好，", ""),
         ("key", "space"), expect("你好, ", "")),
    case("clipboard-full-history-keeps-newest",
         ("copy", *[f"clip{i:02d}" for i in range(1, 53)]), ("clipboard", {"first": "clip52"}),
         prefs={"clipboard_limit": 50}),
    case("clipboard-skips-sensitive-clip", ("copy_sensitive", "topsecret"), ("copy", "plainclip"),
         ("clipboard", {"present": ["plainclip"], "absent": ["topsecret"]})),
    case("clipboard-off-applies-at-once", ("copy", "beforeoff"), ("toggle_setting", "记录剪贴板历史"),
         ("field", "text"), ("copy", "afteroff"), ("clipboard", {"present": ["beforeoff"], "absent": ["afteroff"]})),
    case("clipboard-on-applies-at-once", ("toggle_setting", "记录剪贴板历史"), ("field", "text"),
         ("copy", "afteron"), ("clipboard", {"present": ["afteron"]}), prefs={"clipboard_enabled": False}),
    *[case(f"private-{field.replace('_', '-')}-records-nothing",
           ("copy", "hiddenclip"), ("toolbar", "emoji"), ("wait_text", "ABC"), ("picker", 0), ("tap_text", "ABC"),
           ("wait_gone", "panel_container"), ("type", keys), ("key", "space"), expect(typed, ""),
           ("field", "text"), ("clipboard", {"absent": ["hiddenclip"]}),
           ("pref", "stats_chars", lambda v: v in (None, "0"), "stays zero"),
           ("pref", "stats_keys", lambda v: v in (None, "0"), "stays zero"),
           ("pref", "emoji", lambda v: not v, "stays empty", "msime_recent"),
           ("type", "nihao"), ("key", "space"),
           ("pref", "stats_chars", lambda v: v not in (None, "0"), "counts again after leaving"),
           field=field)
      for field, keys, typed in (("password", "ab", "😀ab "), ("nolearn", "nihao", "😀你好"))],
    *[case(f"password-direct-with-{name}-settings", ("layout", "qwerty"),
           ("type", "ab"), ("swipe_key", "q", "down"), ("key", ","), ("key", "space"),
           expect("ab1, ", ""), ("shot", "typed"), field="password", prefs=prefs)
      for name, prefs in (("nine-key", NINE), ("zhuyin", ZHUYIN))],
    case("password-language-switch-stays-local",
         ("key", "lang"), ("type", "nihao"), expect("", "ni hao"),
         ("field", "text"), ("type", "nihao"), expect("", "nihao"),
         ("field", "password"), ("type", "ab"), expect("ab", ""),
         field="password", prefs={"english_mode": True}),
    case("vibrate-with-duration",
         ("call", lambda s: s.note_vibrations()), ("type", "nihao"), expect("", "ni hao"),
         ("call", lambda s: s.expect_vibration(50)), prefs={"haptic_mode": 1, "vibrate_ms": 50}),
    case("swipe-while-composing-types-letter", ("type", "ni"), expect("", "ni"), ("swipe_key", "a", "down"),
         expect("", "ni a")),
    case("swipe-when-idle-types-symbol", ("swipe_key", "a", "down"), expect("@", "")),
    case("insert-while-composing-comma", ("type", "nihao"), expect("", "ni hao"), ("key", ","),
         expect("你好，", "")),
    case("insert-while-composing-long-press", ("type", "nihao"), expect("", "ni hao"), ("hold_key", "a"),
         expect("你好A", "")),
    case("insert-while-composing-nine-key-digit", ("type", "64426"), expect("", "64426"),
         ("swipe_key", "2", "up"), expect("你好2", ""), prefs=NINE),
    case("insert-while-composing-emoji", ("type", "nihao"), expect("", "ni hao"), ("hold_key", "enter"),
         ("wait_text", "ABC"), ("picker", 0), expect("你好😀", "")),
    case("quick-phrase-applies-at-once", ("add_phrase", "bvbq", "phrasehello"), ("field", "text"),
         ("type", "bvbq"), expect("", "bvbq"), ("shot", "candidates"), ("key", "space"),
         expect("phrasehello", "")),

    case("screens-settings", ("toolbar", "settings"), ("call", lambda s: s.walk_screens("settings"))),
    case("screens-dictionary", ("toolbar", "menu"), ("tap_text", "用户词库与短语"),
         ("call", lambda s: s.walk_screens("dictionary"))),
    case("screens-home",
         ("shell", "am start -W -n app.msime.android.dev/app.msime.android.home.HomeActivity"),
         ("call", lambda s: s.walk_screens("home"))),
]
