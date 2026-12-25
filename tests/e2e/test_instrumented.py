import io
import os
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import instrumented  # noqa: E402

PASSED = '<testcase name="roundTrip" classname="app.KeyTest" />'
FAILED = '<testcase name="wraps" classname="app.KeyTest"><failure>boom</failure></testcase>'
ERRORED = '<testcase name="opens" classname="app.KeyTest"><error>boom</error></testcase>'
SKIPPED = '<testcase name="later" classname="app.KeyTest"><skipped /></testcase>'


class Instrumented(unittest.TestCase):
    def run_stage(self, *cases, sources=True, exit_code=0, stale=None):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            if sources:
                (root / "app" / "src" / "androidTest").mkdir(parents=True)
            results = root / "app" / "build" / "outputs" / "androidTest-results" / "connected" / "debug"
            if stale:
                results.mkdir(parents=True)
                (results / "TEST-old.xml").write_text(f"<testsuite>{stale}</testsuite>", encoding="utf-8")
            commands = []

            def gradle(command, **options):
                commands.append((command, options.get("cwd")))
                if cases:
                    results.mkdir(parents=True, exist_ok=True)
                    (results / "TEST-device.xml").write_text(f"<testsuite>{''.join(cases)}</testsuite>",
                                                             encoding="utf-8")
                return mock.Mock(returncode=exit_code)

            summary = root / "summary.md"
            environment = {"E2E_OWNED_SERIAL": "emulator-5580", "ANDROID_SERIAL": "emulator-5580",
                           "GITHUB_STEP_SUMMARY": str(summary)}
            with mock.patch.object(instrumented.subprocess, "run", gradle), \
                    mock.patch.dict(os.environ, environment), redirect_stdout(io.StringIO()) as out:
                code = instrumented.main(["--root", directory, "--out", str(root / "out")])
            written = summary.read_text(encoding="utf-8") if summary.exists() else ""
            kept = sorted(p.name for p in (root / "out").rglob("*.xml"))
            return code, out.getvalue(), written, commands, kept

    def test_without_the_source_set_it_says_it_skips_and_builds_nothing(self):
        code, out, summary, commands, _ = self.run_stage(sources=False)
        self.assertEqual((0, []), (code, commands))
        self.assertIn("跳过", out)
        self.assertIn("跳过", summary)

    def test_the_cases_run_without_a_resident_build_process_and_are_counted(self):
        code, _, summary, commands, kept = self.run_stage(PASSED, PASSED.replace("roundTrip", "again"), SKIPPED)
        self.assertEqual(0, code)
        self.assertEqual(["bash", "gradlew", "--no-daemon", "connectedDebugAndroidTest"], commands[0][0][:4])
        self.assertIn("2 条", summary)
        self.assertEqual(["TEST-device.xml"], kept)

    def test_failures_and_errors_are_named(self):
        code, _, summary, _, _ = self.run_stage(PASSED, FAILED, ERRORED, exit_code=1)
        self.assertEqual(1, code)
        self.assertIn("app.KeyTest#wraps", summary)
        self.assertIn("app.KeyTest#opens", summary)

    def test_every_case_is_named_with_how_it_ended(self):
        _, out, summary, _, _ = self.run_stage(PASSED, FAILED, SKIPPED, exit_code=1)
        for line in ("- 通过 app.KeyTest#roundTrip", "- 失败 app.KeyTest#wraps", "- 跳过 app.KeyTest#later"):
            self.assertIn(line, summary)
            self.assertIn(line, out)

    def test_no_case_at_all_does_not_pass(self):
        for cases in ((), (SKIPPED,)):
            with self.subTest(cases=cases):
                code, _, summary, _, _ = self.run_stage(*cases)
                self.assertEqual(1, code)
                self.assertIn("0 条", summary)

    def test_results_left_from_an_earlier_run_are_not_counted(self):
        self.assertEqual(1, self.run_stage(stale=PASSED)[0])

    def test_a_build_that_fails_does_not_pass_even_with_green_results(self):
        self.assertEqual(1, self.run_stage(PASSED, exit_code=1)[0])

    def test_it_refuses_a_device_the_script_did_not_start(self):
        with tempfile.TemporaryDirectory() as directory:
            Path(directory, "app", "src", "androidTest").mkdir(parents=True)
            with mock.patch.dict(os.environ, {"ANDROID_SERIAL": "R58M"}, clear=True), \
                    mock.patch.object(instrumented.subprocess, "run") as ran, self.assertRaises(SystemExit):
                instrumented.main(["--root", directory, "--out", directory])
            ran.assert_not_called()


if __name__ == "__main__":
    unittest.main()
