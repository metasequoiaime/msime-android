import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent

ADB = r"""#!/bin/bash
echo "adb $*" >>"$FAKE/log"
serial=""
[ "$1" = -s ] && { serial=$2; shift 2; }
case "$*" in
  devices)
    echo "List of devices attached"
    for file in "$FAKE/devices/"*; do [ -f "$file" ] && printf '%s\tdevice\n' "${file##*/}"; done ;;
  "emu avd name") [ -f "$FAKE/devices/$serial" ] || exit 1; head -n 1 "$FAKE/devices/$serial"; echo OK ;;
  "emu kill") [ -f "$FAKE/devices/$serial" ] || exit 1; kill "$(sed -n 2p "$FAKE/devices/$serial")" 2>/dev/null
    rm -f "$FAKE/devices/$serial" ;;
  *getprop*) [ -f "$FAKE/devices/$serial" ] && echo 1 ;;
esac
exit 0
"""

EMULATOR = r"""#!/bin/bash
if [ "$1" = -list-avds ]; then
  for directory in "$ANDROID_AVD_HOME"/*.avd; do
    [ -d "$directory" ] && { name=${directory##*/}; echo "${name%.avd}"; }
  done
  exit 0
fi
echo "emulator $*" >>"$FAKE/log"
avd=""; port=""
while [ $# -gt 0 ]; do
  case $1 in -avd) avd=$2; shift ;; -port) port=$2; shift ;; esac
  shift
done
[ ! -f "$FAKE/dies" ] || exit 1
printf '%s\n%s\n' "$avd" "$$" >"$FAKE/devices/emulator-$port"
exec sleep 60
"""

AVDMANAGER = r"""#!/bin/bash
echo "avdmanager $*" >>"$FAKE/log"
while [ $# -gt 0 ]; do [ "$1" = -n ] && mkdir -p "$ANDROID_AVD_HOME/$2.avd"; shift; done
"""


class EmulatorScript(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root, True)
        self.fake = self.root / "fake"
        self.avds = self.root / "avd"
        (self.fake / "devices").mkdir(parents=True)
        self.avds.mkdir()
        for relative, text in (("platform-tools/adb", ADB), ("emulator/emulator", EMULATOR),
                               ("cmdline-tools/latest/bin/avdmanager", AVDMANAGER)):
            path = self.root / "sdk" / relative
            path.parent.mkdir(parents=True)
            path.write_text(text, encoding="utf-8", newline="\n")
            path.chmod(0o755)

    def someone_elses(self, serial, name):
        (self.fake / "devices" / serial).write_text(f"{name}\n999999\n", encoding="utf-8", newline="\n")

    def run_script(self, **environment):
        env = dict(os.environ, ANDROID_HOME=(self.root / "sdk").as_posix(), FAKE=self.fake.as_posix(),
                   ANDROID_AVD_HOME=self.avds.as_posix(), E2E_EMULATOR_LOG=(self.root / "emulator.log").as_posix(),
                   E2E_BOOT_POLLS="5")
        for name in ("E2E_AVD", "E2E_PORT", "E2E_IMAGE", "E2E_OWNED_SERIAL", "ANDROID_SERIAL"):
            env.pop(name, None)
        env.update(environment)
        command = [shutil.which("bash"), (HERE / "emulator.sh").as_posix(), "bash", "-c",
                   'echo "owned=$E2E_OWNED_SERIAL serial=$ANDROID_SERIAL"']
        return subprocess.run(command, env=env, capture_output=True, encoding="utf-8", timeout=90)

    def log(self):
        path = self.fake / "log"
        return path.read_text(encoding="utf-8") if path.exists() else ""

    def assert_untouched(self, serial):
        self.assertTrue((self.fake / "devices" / serial).exists())
        touched = [line for line in self.log().splitlines()
                   if line.startswith(f"adb -s {serial} ") and not line.endswith("emu avd name")]
        self.assertEqual([], touched)

    def test_it_creates_its_own_avd_runs_the_command_and_stops_only_that_one(self):
        result = self.run_script(E2E_PORT="5640")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("owned=emulator-5640 serial=emulator-5640", result.stdout)
        self.assertIn("-n msime_e2e", self.log())
        self.assertIn("adb -s emulator-5640 emu kill", self.log())
        self.assertFalse((self.fake / "devices" / "emulator-5640").exists())
        self.assertEqual(0, self.run_script(E2E_PORT="5640").returncode)

    def test_it_boots_cold_with_the_memory_and_cores_asked_for_from_the_plain_image(self):
        result = self.run_script(E2E_PORT="5640", E2E_MEMORY="4096", E2E_CORES="4")
        self.assertEqual(0, result.returncode, result.stderr)
        started = next(line for line in self.log().splitlines() if line.startswith("emulator -avd"))
        for argument in ("-no-snapshot", "-no-audio", "-no-boot-anim", "-memory 4096", "-cores 4"):
            self.assertIn(argument, started)
        self.assertNotIn("snapshot save", self.log())
        self.assertIn("system-images;android-34;default;", self.log())

    def test_the_sdk_tools_are_told_where_the_avd_goes(self):
        home = self.root / "home"
        result = self.run_script(E2E_PORT="5640", ANDROID_AVD_HOME="", ANDROID_USER_HOME="", HOME=home.as_posix())
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue((home / ".android" / "avd" / "msime_e2e.avd" / "msime-e2e").is_file())

    def test_a_requested_port_that_has_a_device_is_refused(self):
        self.someone_elses("emulator-5640", "someone")
        result = self.run_script(E2E_PORT="5640")
        self.assertNotEqual(0, result.returncode)
        self.assertNotIn("owned=", result.stdout)
        self.assert_untouched("emulator-5640")

    def test_without_a_requested_port_an_occupied_one_is_skipped(self):
        self.someone_elses("emulator-5580", "someone")
        result = self.run_script()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertNotIn("owned=emulator-5580 ", result.stdout)
        self.assert_untouched("emulator-5580")

    def test_an_avd_of_the_same_name_that_it_did_not_create_is_refused(self):
        (self.avds / "msime_test.avd").mkdir()
        result = self.run_script(E2E_AVD="msime_test", E2E_PORT="5640")
        self.assertNotEqual(0, result.returncode)
        self.assertNotIn("emulator -avd", self.log())

    def test_its_avd_already_running_elsewhere_is_refused(self):
        self.assertEqual(0, self.run_script(E2E_PORT="5640").returncode)
        self.someone_elses("emulator-5650", "msime_e2e")
        result = self.run_script(E2E_PORT="5640")
        self.assertNotEqual(0, result.returncode)
        self.assert_untouched("emulator-5650")

    def test_its_emulator_dying_while_another_answers_on_the_port_runs_nothing(self):
        (self.fake / "dies").touch()
        emulator = self.root / "sdk" / "emulator" / "emulator"
        text = emulator.read_text(encoding="utf-8").replace(
            '[ ! -f "$FAKE/dies" ] || exit 1',
            'printf "other\\n999999\\n" >"$FAKE/devices/emulator-$port"; exit 1')
        emulator.write_text(text, encoding="utf-8", newline="\n")
        result = self.run_script(E2E_PORT="5640")
        self.assertNotEqual(0, result.returncode)
        self.assertNotIn("owned=", result.stdout)
        self.assert_untouched("emulator-5640")


class DeviceScripts(unittest.TestCase):
    def test_the_on_device_stage_of_the_smoke_script_needs_the_owned_emulator(self):
        env = dict(os.environ, ANDROID_SERIAL="emulator-5554")
        env.pop("E2E_OWNED_SERIAL", None)
        with tempfile.TemporaryDirectory() as directory:
            result = subprocess.run([shutil.which("bash"), (HERE / "smoke.sh").as_posix(), "--on-device",
                                     "false", "new.apk", "", Path(directory).as_posix()],
                                    env=env, capture_output=True, encoding="utf-8", timeout=60)
        self.assertEqual(2, result.returncode, result.stderr)

    def test_without_an_old_version_the_apk_is_installed_over_itself_and_checked(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name, text in (("python3", '#!/bin/bash\necho "$*" >>"$FAKE/log"\n'), ("adb", "#!/bin/bash\n")):
                (root / name).write_text(text, encoding="utf-8", newline="\n")
                (root / name).chmod(0o755)
            env = dict(os.environ, ANDROID_SERIAL="emulator-5580", E2E_OWNED_SERIAL="emulator-5580",
                       FAKE=root.as_posix(), PATH=str(root) + os.pathsep + os.environ["PATH"])
            result = subprocess.run([shutil.which("bash"), (HERE / "smoke.sh").as_posix(), "--on-device",
                                     (root / "adb").as_posix(), "new.apk", "", root.as_posix()],
                                    env=env, capture_output=True, encoding="utf-8", timeout=60)
            calls = [line for line in (root / "log").read_text(encoding="utf-8").splitlines() if " -c " not in f" {line}"]
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("cases_smoke.py", calls[0])
        self.assertIn("upgrade.py", calls[1])
        self.assertIn("--new new.apk", calls[1])
        self.assertIn("instrumented.py", calls[2])


if __name__ == "__main__":
    unittest.main()
