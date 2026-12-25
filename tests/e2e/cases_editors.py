import time

from driver import Failure

def case(name, description, *steps, field="text", prefs=None):
    return {"name": name, "description": description, "steps": list(steps), "field": field, "prefs": prefs or {},
            "known_fail": None}


def expect(committed=None, preedit=None, text=None):
    wanted = {"committed": committed, "preedit": preedit, "text": text}
    return ("expect", {k: v for k, v in wanted.items() if v is not None})


def fail(label, expected, actual):
    raise Failure(label, expected, actual)


def still_shown(session):
    time.sleep(2)
    if not (session.state() or {}).get("imeVisible"):
        fail("keyboard", "still shown", "hidden")


def suggested(session):
    time.sleep(1)
    state = session.result()
    session.observed.append({"after the first letter": state})
    if not state["text"].endswith("xample.com"):
        fail("inline completion on the test page", "suggestion after the cursor", state)


CASES = [
    *[case(f"multiline-enter-{name}", "多行框回车换行、不执行动作", ("type", "nihao"), ("key", "space"), expect("你好", ""),
           ("shot", "keys"), ("key", "enter"), ("expect", {"text": "你好\n", "actions": ""}), ("call", still_shown),
           field=field)
      for name, field in (("no-action", "multiline"), ("unspecified-action", "bare_multiline"))],

    case("web-page-typing", "网页输入框里打字", ("type", "nihao"), ("key", "space"),
         expect(text="你好"), field="web_page"),
    case("inline-completion-keeps-composition", "带行内补全的地址栏（测试页模拟补全）", ("type", "n"),
         ("call", suggested), ("type", "i"), ("shot", "after"), ("expect", {"preedit": "ni"}), field="address"),
]
