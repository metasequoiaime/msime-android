import glob
import os
import re
import unittest

from support import ROOT

_BLOCK_SCALAR = re.compile(r":\s*[|>][-+0-9]*\s*$")
_USES = re.compile(r"""(["']?)\buses\1\s*:\s*["']?([^\s"',}\]]+)""")
_PERMISSIONS = re.compile(r"""^(\s*(?:-\s*)?)(["']?)permissions\2\s*:\s*(.*)$""")
_PINNED = re.compile(r"^[^@]+@[0-9a-f]{40}$|^docker://[^@]+@sha256:[0-9a-f]{64}$")
_READ_ONLY = ("read", "none")


def meaningful_lines(text):
    scalar_indent = None
    for line in text.splitlines():
        indent = len(line) - len(line.lstrip())
        if scalar_indent is not None:
            if not line.strip() or indent > scalar_indent:
                continue
            scalar_indent = None
        line = re.sub(r"(^|\s)#.*$", "", line).rstrip()
        if not line:
            continue
        if _BLOCK_SCALAR.search(line):
            scalar_indent = indent
        yield indent, line


def writable(value):
    if value in ("read-all", "{}"):
        return False
    if value.startswith("{"):
        return any(entry.split(":")[-1].strip() not in _READ_ONLY for entry in value.strip("{} ").split(","))
    return True


def problems(text):
    found = []
    lines = list(meaningful_lines(text))
    if not any(indent == 0 and _PERMISSIONS.match(line) for indent, line in lines):
        found.append("没有在顶层声明 permissions")
    block = None
    for indent, line in lines:
        if block is not None and indent > block:
            if line.split(":")[-1].strip().strip("\"'") not in _READ_ONLY:
                found.append("权限不是只读：" + line.strip())
            continue
        block = None
        declared = _PERMISSIONS.match(line)
        if declared:
            value = declared.group(3).strip()
            if not value:
                block = len(declared.group(1))
            elif writable(value):
                found.append("权限不是只读：" + line.strip())
        for used in _USES.finditer(line):
            target = used.group(2)
            if not target.startswith("./") and not _PINNED.match(target):
                found.append("action 没有固定到提交号：" + target)
    return found


SHA = "11bd71901bbe5b1630ceea73d27597364c9af683"
GOOD = """name: ok
on: push
permissions:
  contents: read
jobs:
  a:
    runs-on: ubuntu-24.04
    steps:
      - uses: actions/checkout@%s # v4.2.2
      - uses: ./.github/actions/local
      - run: |
          echo "uses: someone/thing@main"
          echo "permissions: write-all"
""" % SHA


class WorkflowTest(unittest.TestCase):
    def assertRejected(self, text, needle):
        self.assertIn(needle, "\n".join(problems(text)))

    def test_every_workflow_of_this_repository_is_read_only_and_pinned(self):
        paths = glob.glob(os.path.join(ROOT, ".github", "workflows", "*.y*ml"))
        self.assertTrue(paths)
        for path in paths:
            with open(path, encoding="utf-8") as handle:
                self.assertEqual([], problems(handle.read()), os.path.basename(path))

    def test_a_read_only_pinned_workflow_passes_and_script_text_is_not_read(self):
        self.assertEqual([], problems(GOOD))

    def test_missing_top_level_permissions_is_rejected(self):
        self.assertRejected(GOOD.replace("permissions:\n  contents: read\n", ""), "顶层")

    def test_write_permissions_are_rejected_wherever_they_are_declared(self):
        for bad in (GOOD.replace("contents: read", "contents: write"),
                    GOOD.replace("permissions:\n  contents: read\n", "permissions: write-all\n"),
                    GOOD.replace("permissions:\n  contents: read\n", "permissions: {contents: write}\n"),
                    GOOD.replace("    steps:\n", "    permissions:\n      pull-requests: write\n    steps:\n"),
                    GOOD.replace("    steps:\n", '    "permissions": write-all\n    steps:\n')):
            self.assertRejected(bad, "只读")

    def test_actions_named_by_tag_or_branch_are_rejected(self):
        for target in ("actions/checkout@v4", "someone/thing@main", "actions/checkout@11bd719", "docker://alpine:3"):
            self.assertRejected(GOOD.replace("actions/checkout@" + SHA, target), target)
        self.assertRejected(GOOD.replace("      - uses: ./.github/actions/local", "      - {uses: a/b@v1}"), "a/b@v1")


class SigningKeyTest(unittest.TestCase):
    def test_only_the_manual_package_workflow_reads_the_signing_key_through_its_environment(self):
        for path in glob.glob(os.path.join(ROOT, ".github", "workflows", "*.y*ml")):
            with open(path, encoding="utf-8") as handle:
                text = handle.read()
            if os.path.basename(path) != "beta-package.yml":
                self.assertNotIn("secrets.BETA_", text, path)
                continue
            self.assertIn("\non:\n  workflow_dispatch:\n\npermissions:", text)
            self.assertIn("\n    environment: release\n", text)
            self.assertEqual(1, text.count("secrets.BETA_KEYSTORE_BASE64"))


def steps_of_job(text, job):
    body = re.split(r"^  (?=[a-z])", text.split("\n  %s:\n" % job, 1)[1], maxsplit=1, flags=re.M)[0]
    return re.split(r"^      - ", body, flags=re.M)[1:]


class RedProofWaitsForTheCheapChecksTest(unittest.TestCase):
    def setUp(self):
        with open(os.path.join(ROOT, ".github", "workflows", "ci.yml"), encoding="utf-8") as handle:
            self.steps = steps_of_job(handle.read(), "checks")

    def index(self, needle):
        found = [i for i, step in enumerate(self.steps) if needle in step]
        self.assertEqual(1, len(found), needle)
        return found[0]

    def condition(self, index):
        return re.search(r"^\s*if: (.*)$", self.steps[index], re.M).group(1)

    def test_every_cheap_check_still_runs_after_an_earlier_one_failed(self):
        for needle in ("structure and content", "gate script tests", "format_check.py", "changed_coverage.py",
                       "check_pr.py"):
            self.assertIn("!cancelled()", self.condition(self.index(needle)), needle)

    def test_the_red_proof_is_the_last_check_and_only_runs_when_all_before_it_passed(self):
        proof = self.index("run: bash tools/prove_red.sh")
        self.assertIn("success()", self.condition(proof))
        self.assertNotIn("cancelled()", self.condition(proof))
        self.assertLess(self.index("check_pr.py"), proof)

    def test_a_red_proof_that_was_not_run_says_so(self):
        notice = self.index("::error::")
        self.assertIn("failure()", self.condition(notice))
        self.assertLess(notice, self.index("run: bash tools/prove_red.sh"))
        self.assertIn("没有跑", self.steps[notice])


if __name__ == "__main__":
    unittest.main()
