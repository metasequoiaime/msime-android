import io
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import driver  # noqa: E402
import upgrade  # noqa: E402

SYSTEM_IME = "com.android.inputmethod.latin/.LatinIME"
SETTINGS = b"<map><string name='theme'>dark</string></map>"


class FreshlyInstalled(unittest.TestCase):
    def test_the_keyboard_is_enabled_only_once_the_system_lists_it(self):
        device = Recorder(listed_after=3)
        with mock.patch.object(driver.time, "sleep", lambda s: None):
            driver.Session(device, None, {}).reset()
        commands = device.commands
        enable = next(i for i, c in enumerate(commands) if c.startswith("ime enable"))
        self.assertEqual(4, commands[:enable].count("ime list -a -s"))


class TheKeyboardUnderTestIsTheOnlyOne(unittest.TestCase):
    def reset_commands(self, device):
        with mock.patch.object(driver.time, "sleep", lambda s: None):
            driver.Session(device, None, {}).reset()
        return device.commands

    def test_other_keyboards_are_disabled_and_the_broadcasts_drained_before_ours_is_set(self):
        commands = self.reset_commands(Recorder())
        stop = commands.index(f"am force-stop {driver.PACKAGE}")
        drained = commands.index("am wait-for-broadcast-idle")
        disabled = commands.index("ime disable com.example.other/.Keyboard")
        chosen = next(i for i, c in enumerate(commands) if "ime set" in c)
        self.assertTrue(stop < drained < chosen and disabled < chosen, commands)
        self.assertNotIn(f"ime disable {driver.IME}", commands)
        self.assertIn("settings get secure default_input_method", commands[chosen:])

    def test_a_keyboard_that_did_not_become_the_default_fails_at_once_and_is_named(self):
        device = Recorder()
        device.current = "com.example.other/.Keyboard"
        with self.assertRaises(driver.Failure) as raised:
            self.reset_commands(device)
        self.assertIn("当前输入法是 com.example.other/.Keyboard", raised.exception.what)


class UpgradedDevice:
    def __init__(self, can_set=True, drops_on_install=False, drops_late=False):
        self.ime, self.can_set, self.drops = SYSTEM_IME, can_set, drops_on_install
        self.late, self.pending, self.enabled = drops_late, False, set()
        self.enabled_at_install = None

    def __call__(self, command):
        words = " ".join(command[command.index("-s") + 2:])
        if words == "shell ime list -a -s":
            return f"{SYSTEM_IME}\n{driver.IME}\n".encode()
        if words.startswith("shell ime enable"):
            self.enabled.add(words.split()[-1])
        if words == "shell am wait-for-broadcast-idle" and self.pending:
            self.ime, self.pending = SYSTEM_IME, False
        if words.startswith("install"):
            self.enabled_at_install = set(self.enabled)
            self.pending = self.late
        if words.startswith("shell am force-stop") and self.ime == driver.IME:
            self.ime = SYSTEM_IME
        if words.startswith("shell ime set") and self.can_set:
            self.ime = words.split()[-1]
        if words.startswith("install") and self.drops:
            self.ime = SYSTEM_IME
        if words.startswith("shell settings get secure default_input_method"):
            return (self.ime + "\n").encode()
        if "find ." in words:
            return b"./shared_prefs/s.xml\n"
        if words.startswith("shell cat"):
            return SETTINGS
        return b""


class UpgradeKeepsTheDefaultKeyboard(unittest.TestCase):
    def check(self, device):
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(upgrade, "run", device), \
                mock.patch.object(upgrade.time, "sleep", lambda s: None), \
                mock.patch.dict(os.environ, {"E2E_OWNED_SERIAL": "emulator-5580"}), \
                redirect_stdout(io.StringIO()) as out:
            code = upgrade.main(["--package", driver.PACKAGE, "--out", directory, "--new", "new.apk",
                                 "-s", "emulator-5580"])
        return code, out.getvalue()

    def test_it_passes_when_the_new_version_is_still_the_default(self):
        self.assertEqual(0, self.check(UpgradedDevice())[0])

    def test_it_fails_when_the_default_is_lost_on_install(self):
        code, out = self.check(UpgradedDevice(drops_on_install=True))
        self.assertEqual(1, code)
        self.assertIn("默认输入法", out)

    def test_it_fails_when_the_default_is_only_lost_once_the_broadcasts_arrive(self):
        self.assertEqual(1, self.check(UpgradedDevice(drops_late=True))[0])

    def test_another_keyboard_is_there_to_be_switched_to_during_the_install(self):
        device = UpgradedDevice()
        self.check(device)
        self.assertIn(SYSTEM_IME, device.enabled_at_install)

    def test_it_fails_when_the_keyboard_was_never_the_default(self):
        code, out = self.check(UpgradedDevice(can_set=False))
        self.assertEqual(1, code)
        self.assertIn("默认输入法", out)


class EveryWayOfLosingData(unittest.TestCase):
    def test_each_is_listed(self):
        before = {"files": ["./files/user.db"], "prefs": {"s.xml": {"theme": "dark", "n": "1"}},
                  "databases": {"./d.db": {"words": ["ni|你", "hao|好"]}}}
        self.assertEqual([], upgrade.lost(before, before))
        after = {"files": [], "prefs": {"s.xml": {"theme": "light"}}, "databases": {"./d.db": {"words": ["ni|你"]}}}
        self.assertEqual(["./files/user.db", "hao|好", "n", "theme"],
                         sorted(i["item"] for i in upgrade.lost(before, after)))


class Recorder:
    def __init__(self, listed_after=0):
        self.commands = []
        self.listed_after = listed_after

    def shell(self, command, **_):
        self.commands.append(command)
        if command == "ime list -a -s":
            self.listed_after -= 1
            others = "com.example.other/.Keyboard\n"
            return others if self.listed_after >= 0 else others + driver.IME + "\n"
        if command.startswith("settings get secure default_input_method"):
            return getattr(self, "current", driver.IME) + "\n"
        return ""

    def run_as(self, command, **_):
        self.commands.append(command)
        return ""

    def adb(self, *args, **_):
        self.commands.append(" ".join(args))
        return b""


class KeepDataTest(unittest.TestCase):
    def reset(self, **options):
        device = Recorder()
        driver.Session(device, None, {"chinese_scheme": 2}).reset(**options)
        return " ; ".join(device.commands)

    def test_a_reset_clears_the_app_data_and_writes_the_settings(self):
        commands = self.reset()
        self.assertIn("rm -rf shared_prefs", commands)
        self.assertIn("msime_settings.xml", commands)

    def test_keeping_data_leaves_what_the_previous_version_stored(self):
        commands = self.reset(keep=True)
        self.assertNotIn("rm -rf", commands)
        self.assertNotIn("msime_settings.xml", commands)
        self.assertIn("ime set", commands)


if __name__ == "__main__":
    unittest.main()
