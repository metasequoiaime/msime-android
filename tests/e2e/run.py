#!/usr/bin/env python3
import argparse
import fnmatch
import importlib.util
import json
import os
import re
import shutil
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import driver  # noqa: E402

ACTIONS = {
    "type": lambda s, keys: s.type_keys(["space" if c == " " else c for c in keys]),
    "key": lambda s, name: s.tap_key(name),
    "field": lambda s, name: s.open(name),
    "expect": lambda s, wanted: s.expect(wanted),
    "shot": lambda s, name: s.shot(name),
    "cand": lambda s, index: s.candidate(index),
    "cand_edge": lambda s: s.candidate_edge(),
    "cand_long": lambda s, index: s.candidate(index, long_press=True),
    "cand_button": lambda s, name: s.candidate_button(name),
    "expanded": lambda s, target: s.expanded(target),
    "expanded_long": lambda s, target: s.expanded(target, long_press=True),
    "hold_key": lambda s, name, seconds=driver.LONG_PRESS_SECONDS: s.hold(
        driver.keyboard.center(s.key_rect(name)), seconds=seconds),
    "alternate": lambda s, key, count, index: s.alternate(key, count, index),
    "swipe_key": lambda s, name, direction: s.swipe_key(name, direction),
    "toolbar": lambda s, name: s.toolbar(name),
    "tap_text": lambda s, text: s.tap_text(text),
    "wait_text": lambda s, text: s.wait_text(text),
    "wait_view": lambda s, name: s.wait_view(name),
    "wait_gone": lambda s, name: s.wait_view(name, present=False),
    "picker": lambda s, index: s.picker(index),
    "shell": lambda s, command: s.device.shell(command),
    "kill_ime": lambda s: s.kill_ime(),
    "rotate": lambda s, landscape: s.rotate(landscape),
    "night": lambda s: s.night(),
    "call": lambda s, function: function(s),
    "layout": lambda s, name: s.use_layout(name),
    "copy": lambda s, *texts: s.copy(list(texts)),
    "copy_sensitive": lambda s, text: s.copy([text], sensitive=True),
    "clipboard": lambda s, wanted: s.expect_clipboard(**wanted),
    "pref": lambda s, *args: s.expect_pref(*args),
    "toggle_setting": lambda s, title: s.toggle_setting(title),
    "add_phrase": lambda s, code, text: s.add_phrase(code, text),
}


def load_cases(path):
    spec = importlib.util.spec_from_file_location("e2e_cases", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    names = [case["name"] for case in module.CASES]
    if len(names) != len(set(names)):
        sys.exit("duplicate case names")
    return module.CASES


def default_adb():
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if home:
        candidate = shutil.which("adb", path=os.path.join(home, "platform-tools"))
        if candidate:
            return candidate
    return shutil.which("adb") or "adb"


def failure_shot(session):
    try:
        return str(session.shot("failure"))
    except Exception as error:
        return f"no screenshot: {error!r}"


def read_crashes(session, result):
    try:
        return session.crashes()
    except Exception as error:
        if result["status"] == "PASS":
            result.update(status="ERROR", step="driver", expected="a readable crash buffer", actual=repr(error))
        return ""


RELEVANT_LOG = re.compile(r"msime|inputmethod|input_method|ImeTracker|AndroidRuntime|FATAL|am_crash|am_anr", re.I)


def keep_log(session, shot_dir):
    try:
        log = session.full_log()
        (shot_dir / "logcat-full.txt").write_text(log, encoding="utf-8")
        relevant = [line for line in log.splitlines() if RELEVANT_LOG.search(line)]
        (shot_dir / "logcat.txt").write_text("".join(line + "\n" for line in relevant), encoding="utf-8")
    except Exception as error:
        print(f"      no log: {error!r}", flush=True)


def read_anrs(session):
    try:
        return session.anrs()
    except Exception as error:
        print(f"      could not read the events log: {error!r}", flush=True)
        return []


def warm_up(device, out, keep=False):
    shot_dir = out / "warmup"
    shot_dir.mkdir(parents=True, exist_ok=True)
    session = driver.Session(device, shot_dir, {})
    started = time.monotonic()
    report = {"ok": True}
    try:
        session.reset(keep)
        session.open("text")
        report["keyboard_ready_seconds"] = round(time.monotonic() - started, 1)
        session.type_keys(["n"])
    except Exception as error:
        report.update(ok=False, error=repr(error))
        keep_log(session, shot_dir)
    report["not_responding"] = read_anrs(session)
    return report


def restore_keyboard(device, previous):
    device.shell(f"ime enable {previous}; ime set {previous}", check=False)


def run_case(device, case, out, keep=False):
    shot_dir = out / case["name"]
    shutil.rmtree(shot_dir, ignore_errors=True)
    shot_dir.mkdir(parents=True)
    session = driver.Session(device, shot_dir, case.get("prefs", {}))
    result = {"name": case["name"], "status": "PASS"}
    started = time.monotonic()
    try:
        session.reset(keep)
        session.open(case.get("field", "text"))
        for number, step in enumerate(case["steps"], 1):
            try:
                ACTIONS[step[0]](session, *step[1:])
            except driver.Failure as failure:
                failure.what = f"step {number} {step[0]}: {failure.what}"
                raise
        session.shot("end")
    except driver.Failure as failure:
        result.update(status="FAIL", step=failure.what, expected=failure.expected, actual=failure.actual,
                      screenshot=failure_shot(session))
    except Exception as error:
        result.update(status="ERROR", step="driver", expected="no error", actual=repr(error))
        result["screenshot"] = failure_shot(session)
    crash = read_crashes(session, result)
    if crash:
        if result["status"] == "PASS":
            result.update(step="crash buffer", expected="empty", actual=crash[-2000:])
        result.update(status="FAIL", crash=crash[-2000:])
    unresponsive = read_anrs(session)
    ours = any(driver.PACKAGE in line for line in unresponsive)
    if unresponsive:
        result["not_responding"] = unresponsive
    if ours:
        if result["status"] == "PASS":
            result.update(step="application not responding", expected="no am_anr", actual=unresponsive[-1])
        result["status"] = "FAIL"
    known = case.get("known_fail")
    if known and not crash and not ours:
        result["known_fail"] = known
        if result["status"] == "FAIL" and result["step"].startswith("step "):
            result["status"] = "XFAIL"
        elif result["status"] == "PASS":
            result["status"] = "XPASS"
    elif known:
        result["known_fail"] = known
    if result["status"] != "PASS":
        keep_log(session, shot_dir)
    result["observed"] = session.observed
    result["seconds"] = round(time.monotonic() - started, 1)
    return result


def report(result):
    print(f"{result['status']:5} {result['name']} ({result['seconds']}s)", flush=True)
    if result["status"] in ("FAIL", "ERROR", "XFAIL"):
        for key in ("step", "expected", "actual", "screenshot", "crash"):
            if key in result:
                value = result[key]
                if isinstance(value, dict):
                    value = json.dumps(value, ensure_ascii=False)
                print(f"      {key}: {value}", flush=True)
    if result["status"] == "XPASS":
        print(f"      marked as known failure but passes, remove the mark: {result['known_fail']}", flush=True)


def main():
    parser = argparse.ArgumentParser(description="在模拟器上跑输入法的端到端用例")
    parser.add_argument("-k", "--case", action="append", help="case name or glob, repeatable")
    parser.add_argument("-s", "--serial", default=os.environ.get("ANDROID_SERIAL"))
    parser.add_argument("--apk", help="debug APK to install before running")
    parser.add_argument("--out", default="build/e2e", help="directory for results and screenshots")
    parser.add_argument("--adb", default=default_adb())
    parser.add_argument("--cases", default=str(HERE / "cases.py"))
    parser.add_argument("--shard", help="I/N: run the I-th of N slices, to keep each run short")
    parser.add_argument("--keep-data", action="store_true", help="do not clear the app data before each case")
    parser.add_argument("--list", action="store_true")
    args = parser.parse_args()

    cases = load_cases(args.cases)
    if args.case:
        cases = [c for c in cases if any(fnmatch.fnmatchcase(c["name"], p) for p in args.case)]
        if not cases:
            sys.exit("no case matches")
    results_name = "results.json"
    if args.shard:
        index, total = map(int, args.shard.split("/"))
        if not 1 <= index <= total:
            sys.exit("--shard wants I/N with 1 <= I <= N")
        cases = cases[index - 1::total]
        results_name = f"results-{index}of{total}.json"
        if not cases:
            sys.exit("this shard has no case")
    if args.list:
        for case in cases:
            print(case["name"] + ("  [known failure]" if case.get("known_fail") else ""))
        return 0

    driver.require_owned(args.serial, os.environ)
    out = Path(args.out).resolve()
    out.mkdir(parents=True, exist_ok=True)
    device = driver.Device(args.adb, args.serial)
    driver.use_chinese(device)
    if args.apk:
        device.adb("install", "-r", "-t", args.apk, timeout=600)
    previous_ime = device.shell("settings get secure default_input_method").strip()
    device.shell("svc power stayon true; settings put global window_animation_scale 0; "
                 "settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")

    preparation = {"settle": driver.settle(device)}
    preparation["warm_up"] = warm_up(device, out, args.keep_data)
    print(f"preparation: {json.dumps(preparation, ensure_ascii=False)}", flush=True)
    (out / "warmup.json").write_text(json.dumps(preparation, ensure_ascii=False, indent=1), encoding="utf-8")

    results = []
    try:
        for case in cases:
            result = run_case(device, case, out, args.keep_data)
            report(result)
            results.append(result)
            (out / results_name).write_text(json.dumps(results, ensure_ascii=False, indent=1), encoding="utf-8")
    finally:
        device.shell("cmd uimode night no; settings put system user_rotation 0", check=False)
        if previous_ime and not previous_ime.startswith(driver.PACKAGE):
            restore_keyboard(device, previous_ime)

    counts = {}
    for result in results:
        counts[result["status"]] = counts.get(result["status"], 0) + 1
    print(", ".join(f"{status} {count}" for status, count in sorted(counts.items())), "->", out)
    return 1 if any(r["status"] in ("FAIL", "ERROR", "XPASS") for r in results) else 0


if __name__ == "__main__":
    sys.exit(main())
