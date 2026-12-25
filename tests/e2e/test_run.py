import io
import os
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import driver  # noqa: E402
import run  # noqa: E402


class FakeSession:
    crash = ""
    broken_step = False
    unresponsive = ()
    typed = []
    resets = []

    def __init__(self, device, shot_dir, prefs):
        self.shot_dir, self.observed = shot_dir, []

    def reset(self, keep=False):
        self.resets.append(keep)

    def open(self, field):
        pass

    def shot(self, name):
        return self.shot_dir / name

    def tap_key(self, name):
        if self.broken_step:
            raise driver.Failure("key", "pressed", "keyboard gone")

    def crashes(self):
        return self.crash

    def full_log(self):
        return "whole log\n" + self.crash

    def anrs(self):
        return list(self.unresponsive)

    def type_keys(self, keys):
        self.typed.extend(keys)


class Evidence(unittest.TestCase):
    def run_one(self, crash="", broken=False, known=None):
        case = {"name": "one", "steps": [("key", "enter")], "known_fail": known}
        session = type("Session", (FakeSession,), {"crash": crash, "broken_step": broken})
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(driver, "Session", session):
            result = run.run_case(None, case, Path(directory))
            path = Path(directory, "one", "logcat-full.txt")
            return result, path.read_text(encoding="utf-8") if path.exists() else None

    def test_a_crash_that_breaks_a_step_is_named_in_the_result_and_the_log_is_kept(self):
        result, log = self.run_one(crash="FATAL EXCEPTION", broken=True)
        self.assertEqual("FAIL", result["status"])
        self.assertIn("FATAL EXCEPTION", result["crash"])
        self.assertIn("FATAL EXCEPTION", log)

    def test_a_crash_is_never_an_expected_failure(self):
        result, _ = self.run_one(crash="FATAL EXCEPTION", broken=True, known="not fixed yet")
        self.assertEqual("FAIL", result["status"])

    def test_a_crash_after_the_last_step_fails_the_case(self):
        result, _ = self.run_one(crash="FATAL EXCEPTION")
        self.assertEqual("FAIL", result["status"])

    def test_a_failure_without_a_crash_keeps_its_log_too(self):
        result, log = self.run_one(broken=True, known="not fixed yet")
        self.assertEqual("XFAIL", result["status"])
        self.assertIn("whole log", log)

    def test_a_pass_writes_no_log(self):
        result, log = self.run_one()
        self.assertEqual(("PASS", None), (result["status"], log))


class Unresponsive(unittest.TestCase):
    def run_one(self, *lines, known=None):
        case = {"name": "one", "steps": [("key", "enter")], "known_fail": known}
        session = type("Session", (FakeSession,), {"unresponsive": lines})
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(driver, "Session", session):
            return run.run_case(None, case, Path(directory))

    def test_our_app_not_responding_fails_the_case(self):
        line = "I am_anr  : [0,812,app.msime.android.dev,0,Input dispatching timed out]"
        result = self.run_one(line, known="not fixed yet")
        self.assertEqual("FAIL", result["status"])
        self.assertEqual([line], result["not_responding"])

    def test_another_app_not_responding_is_noted_only(self):
        line = "I am_anr  : [0,900,com.android.systemui,0,executing service]"
        result = self.run_one(line)
        self.assertEqual(("PASS", [line]), (result["status"], result["not_responding"]))


class Preparation(unittest.TestCase):
    def test_the_warm_up_opens_the_page_types_one_key_and_times_it(self):
        session = type("Session", (FakeSession,), {"typed": [], "resets": []})
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(driver, "Session", session):
            report = run.warm_up(None, Path(directory), keep=True)
        self.assertEqual((["n"], [True]), (session.typed, session.resets))
        self.assertTrue(report["ok"])
        self.assertIn("keyboard_ready_seconds", report)

    def test_a_failing_warm_up_is_reported_and_does_not_stop_the_run(self):
        session = type("Session", (FakeSession,), {"typed": [], "resets": [], "broken_step": True})
        session.type_keys = lambda self, keys: (_ for _ in ()).throw(driver.Failure("typing", "done", "no"))
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(driver, "Session", session):
            report = run.warm_up(None, Path(directory))
        self.assertFalse(report["ok"])

    def settle(self, loads):
        device = mock.Mock()
        device.shell.side_effect = lambda command, **_: (
            f"{loads.pop(0) if len(loads) > 1 else loads[0]} 1.0 1.0 1/1 1\n" if "loadavg" in command else "")
        clock = iter(range(0, 100000, 10))
        with mock.patch.object(driver.time, "monotonic", lambda: next(clock)), \
                mock.patch.object(driver.time, "sleep", lambda s: None):
            report = driver.settle(device, limit=300)
        return report, [c.args[0] for c in device.shell.call_args_list]

    def test_it_waits_for_the_load_to_drop_then_drains_the_broadcasts(self):
        report, commands = self.settle([9.0, 6.0, 1.5])
        self.assertTrue(report["settled"])
        self.assertEqual(3, sum("loadavg" in c for c in commands))
        self.assertIn("am wait-for-broadcast-idle", commands)
        self.assertIn("settings put global hide_error_dialogs 1", commands)

    def test_the_wait_is_bounded_and_says_so(self):
        report, _ = self.settle([9.0])
        self.assertEqual((False, 9.0), (report["settled"], report["load"]))

    def test_the_previous_keyboard_is_enabled_before_it_is_set_again(self):
        device = mock.Mock()
        run.restore_keyboard(device, "com.example.other/.Keyboard")
        command = device.shell.call_args.args[0]
        self.assertLess(command.index("ime enable com.example.other"), command.index("ime set com.example.other"))


class WaitingForTheKeyboard(unittest.TestCase):
    def test_another_keyboard_coming_up_fails_at_once_and_is_named(self):
        device = mock.Mock()
        device.shell.side_effect = lambda command, **_: (
            "com.example.other/.Keyboard\n" if "default_input_method" in command else "")
        session = driver.Session(device, None, {})
        session.state = lambda: {"imeVisible": False}
        session.dump = lambda: ET.Element("displays")
        clock = iter(range(0, 100000, 1))
        for waiting in (lambda: session.open("text"), session.wait_ready, lambda: session.bounds("keyboard_view")):
            with mock.patch.object(driver.time, "monotonic", lambda: next(clock)), \
                    mock.patch.object(driver.time, "sleep", lambda s: None), \
                    self.assertRaises(driver.Failure) as raised:
                waiting()
            self.assertIn("当前输入法是 com.example.other/.Keyboard", raised.exception.what)


class Logs(unittest.TestCase):
    def test_the_log_keeps_our_lines_and_the_whole_of_it_goes_beside(self):
        lines = ["I InputMethodManagerService: switched", "D Gms: noise", "I am_proc: app.msime.android.dev",
                 "E AndroidRuntime: FATAL EXCEPTION", "W SurfaceFlinger: noise", "I ImeTracker: onShown"]
        session = mock.Mock()
        session.full_log.return_value = "\n".join(lines) + "\n"
        with tempfile.TemporaryDirectory() as directory:
            run.keep_log(session, Path(directory))
            kept = Path(directory, "logcat.txt").read_text(encoding="utf-8").splitlines()
            whole = Path(directory, "logcat-full.txt").read_text(encoding="utf-8").splitlines()
        self.assertEqual([lines[0], lines[2], lines[3], lines[5]], kept)
        self.assertEqual(lines, whole)


class OwnedDevice(unittest.TestCase):
    def test_only_the_emulator_the_script_started_may_be_used(self):
        owned = {"E2E_OWNED_SERIAL": "emulator-5580"}
        driver.require_owned("emulator-5580", owned)
        for serial, environment in (("emulator-5554", owned), ("R58M123", owned), (None, {}),
                                    ("emulator-5580", {})):
            with self.subTest(serial=serial), self.assertRaises(SystemExit):
                driver.require_owned(serial, environment)

    def test_the_runner_touches_nothing_on_another_device(self):
        with mock.patch.dict(os.environ, {}, clear=True), mock.patch("subprocess.run") as ran, \
                mock.patch.object(sys, "argv", ["run.py", "-s", "emulator-5554", "--apk", "x.apk"]), \
                self.assertRaises(SystemExit):
            run.main()
        ran.assert_not_called()


class Screen(unittest.TestCase):
    def test_a_screen_that_cannot_be_read_does_not_count_as_a_view_being_gone(self):
        clock = iter(range(0, 100000, 10))
        session = driver.Session(None, None, {})
        session.dump = lambda: ET.Element("displays")
        with mock.patch.object(driver.time, "monotonic", lambda: next(clock)), \
                mock.patch.object(driver.time, "sleep", lambda s: None), self.assertRaises(driver.Failure):
            session.wait_view("panel_container", present=False)


class BelowTheFold(unittest.TestCase):
    def test_a_text_further_down_the_page_is_scrolled_to(self):
        session = driver.Session(mock.Mock(), None, {})
        pages = [["标题"], ["标题", "更多"], ["添加快捷短语"]]

        def dump():
            tree = ET.Element("displays")
            for text in pages[0]:
                ET.SubElement(tree, "node", package=driver.PACKAGE, text=text, bounds="[0,0][1000,2000]")
            return tree

        session.dump = dump
        session.device.shell.side_effect = lambda command, **_: pages.pop(0) if command.startswith("input swipe") else ""
        self.assertEqual("添加快捷短语", session.scroll_to("添加快捷短语").get("text"))

    def test_a_text_that_is_nowhere_is_a_failure(self):
        session = driver.Session(mock.Mock(), None, {})
        tree = ET.Element("displays")
        ET.SubElement(tree, "node", package=driver.PACKAGE, text="标题", bounds="[0,0][1000,2000]")
        session.dump = lambda: tree
        with self.assertRaises(driver.Failure):
            session.scroll_to("没有的")


class OpeningTheDictionary(unittest.TestCase):
    def test_nothing_is_scrolled_before_the_dictionary_page_is_up(self):
        session = driver.Session(mock.Mock(), None, {})
        done = []
        session.toolbar = lambda name: None
        session.tap_text = lambda text: None
        session.wait_text = lambda text: done.append(("wait", text))

        def scroll_to(text):
            done.append(("scroll", text))
            raise driver.Failure("stop", "", "")

        session.scroll_to = scroll_to
        with self.assertRaises(driver.Failure):
            session.add_phrase("bvbq", "phrase")
        self.assertEqual([("wait", "用户词库"), ("scroll", "添加快捷短语")], done)


class TestPageInFront(unittest.TestCase):
    def open_with(self, resumed):
        commands = []

        def shell(command, **_):
            commands.append(command)
            if command.startswith("dumpsys activity"):
                return resumed.pop(0) if resumed else ""
            return ""

        device = mock.Mock()
        device.shell.side_effect = shell
        session = driver.Session(device, None, {})
        session.state = lambda: {"imeVisible": True}
        session.wait_ready = lambda: None
        session.open("text")
        return commands

    def test_a_page_of_the_app_left_on_top_is_backed_out_of(self):
        commands = self.open_with(["topResumedActivity=x/.DictionaryActivity", "topResumedActivity=x/.e2e.E2eActivity"])
        starts = [c for c in commands if c.startswith("am start")]
        self.assertEqual(2, len(starts))
        self.assertIn("input keyevent KEYCODE_BACK", commands)

    def test_the_test_page_on_top_needs_nothing_more(self):
        commands = self.open_with(["topResumedActivity=x/.e2e.E2eActivity"])
        self.assertNotIn("input keyevent KEYCODE_BACK", commands)


class Shards(unittest.TestCase):
    def test_a_shard_with_no_case_is_an_error(self):
        with mock.patch.object(sys, "argv", ["run.py", "--shard", "900/900", "--list"]), \
                redirect_stdout(io.StringIO()), self.assertRaises(SystemExit) as raised:
            run.main()
        self.assertTrue(raised.exception.code)


if __name__ == "__main__":
    unittest.main()
