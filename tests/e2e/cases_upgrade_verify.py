from cases import case, expect

CASES = [
    case("upgrade-phrase-kept", ("type", "bvbq"), expect("", "bvbq"), ("key", "space"), expect("phrasehello", "")),
    case("upgrade-word-kept", ("type", "shijie"), ("key", "space"), expect("时节", "")),
]
