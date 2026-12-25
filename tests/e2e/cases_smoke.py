from cases import WUBI, case, expect

CASES = [
    case("smoke-pinyin", ("type", "nihao"), expect("", "ni hao"), ("key", "space"), expect("你好", "")),
    case("smoke-wubi-one-character", ("type", "a"), expect("", "a"), ("key", "space"), expect("工", ""),
         prefs=WUBI),
    case("smoke-english-word", ("key", "lang"), ("type", "hello"), expect("", "hello"), ("key", "space"),
         expect("hello", "")),
]
