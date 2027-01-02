import glob
import os
import re
import unittest

from support import ROOT
from test_workflows import _PINNED, _USES

GRADLE_CACHE = "uses: ./.github/actions/gradle-cache"
IMAGE_CACHE = "uses: ./.github/actions/emulator-image"
WRITER = "ci-cache.yml"
BUILDS = re.compile(r"gradlew (?!--stop)|smoke\.sh|prove_red\.sh")


def read(*parts):
    with open(os.path.join(ROOT, ".github", *parts), encoding="utf-8") as handle:
        return handle.read()


def workflows():
    for path in sorted(glob.glob(os.path.join(ROOT, ".github", "workflows", "*.y*ml"))):
        yield os.path.basename(path), read("workflows", os.path.basename(path))


def jobs(text):
    body = text.split("\njobs:\n", 1)[1]
    parts = re.split(r"(?m)^  ([\w-]+):\n", body)
    return dict(zip(parts[1::2], parts[2::2]))


def steps(job):
    return re.split(r"(?m)^      - ", job)


class CiCacheTest(unittest.TestCase):
    def test_every_job_that_builds_reads_the_shared_dependency_cache_and_says_what_it_downloaded(self):
        found = []
        for name, text in workflows():
            for job, body in jobs(text).items():
                if name == WRITER or not BUILDS.search(body):
                    continue
                found.append(job)
                modes = [re.search(r"mode: (\w+)", step) for step in steps(body) if GRADLE_CACHE in step]
                self.assertEqual(["restore", "report"], [m.group(1) for m in modes if m], "%s %s" % (name, job))
        self.assertEqual({"checks", "android", "unit", "smoke", "emulator", "device", "package"}, set(found))

    def test_only_the_cache_workflow_writes_and_it_never_runs_for_a_pull_request(self):
        for name, text in workflows():
            self.assertNotIn("actions/cache", text, name)
            if name != WRITER:
                self.assertNotIn("mode: save", text, name)
        writer = read("workflows", WRITER)
        self.assertNotIn("pull_request", writer)
        self.assertIn("branches: [main]", writer)
        for cache in (GRADLE_CACHE, IMAGE_CACHE):
            saving = [step for step in steps(writer) if cache in step and "mode: save" in step]
            self.assertEqual(1, len(saving), cache)
            self.assertIn("cache-hit != 'true'", saving[0])

    def test_setup_gradle_keeps_no_cache_of_its_own(self):
        for name, text in workflows():
            for job, body in jobs(text).items():
                for step in steps(body):
                    if "gradle/actions/setup-gradle@" in step:
                        self.assertIn("cache-disabled: true", step, "%s %s" % (name, job))

    def test_what_is_saved_is_what_is_restored_and_the_actions_are_pinned(self):
        for name in ("gradle-cache", "emulator-image"):
            text = read("actions", name, "action.yml")
            for field in ("path", "key"):
                values = re.findall(r"(?m)^        %s: (\|(?:\n {10}.*)+|.*)$" % field, text)
                self.assertEqual(2, len(values), "%s %s" % (name, field))
                self.assertEqual(values[0], values[1], "%s %s" % (name, field))
            for used in _USES.finditer(text):
                self.assertRegex(used.group(2), _PINNED)


if __name__ == "__main__":
    unittest.main()
