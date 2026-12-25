from cases import case, expect

CASES = [
    case("upgrade-seed",
         ("add_phrase", "bvbq", "phrasehello"), ("field", "text"),
         ("type", "shijie"), ("cand", 1), expect("时节", ""),
         ("field", "text"), ("type", "shijie"), ("key", "space"), expect("时节", ""),
         ("toggle_setting", "记录剪贴板历史"), ("field", "text")),
]
