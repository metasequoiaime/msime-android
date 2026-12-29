import os
import subprocess
import sys
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import driver  # noqa: E402


def sent_command(environment):
    done = subprocess.CompletedProcess([], 0, b"", b"")
    with mock.patch.dict(driver.os.environ, environment, clear=True), \
            mock.patch.object(driver.subprocess, "run", return_value=done) as ran:
        driver.Device("adb", "emulator-5554").run_as("cat 'files/a b'")
    return ran.call_args.args[0][-1]


class PrivateDataAccess(unittest.TestCase):
    def test_a_debuggable_build_is_read_with_run_as(self):
        self.assertEqual(f"run-as {driver.PACKAGE} sh -c 'cat '\\''files/a b'\\'''", sent_command({}))

    def test_a_build_that_is_not_debuggable_is_read_as_its_own_user(self):
        home = f"/data/data/{driver.PACKAGE}"

        self.assertEqual(f"cd {home} && su $(stat -c %u {home}) sh -c 'cat '\\''files/a b'\\'''",
                         sent_command({"E2E_ROOT_DATA": "1"}))


if __name__ == "__main__":
    unittest.main()
