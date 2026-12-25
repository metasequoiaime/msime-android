import argparse
import os
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import driver  # noqa: E402

SOURCES = "app/src/androidTest"
RESULTS = "app/build/outputs/androidTest-results/connected"


def report(lines):
    text = "\n".join(lines)
    print(text, flush=True)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(text + "\n")


def outcomes(results):
    found = []
    for path in sorted(results.rglob("TEST-*.xml")):
        for case in ET.parse(path).getroot().iter("testcase"):
            name = f"{case.get('classname')}#{case.get('name')}"
            if case.find("skipped") is not None:
                found.append(("跳过", name))
            elif case.find("failure") is not None or case.find("error") is not None:
                found.append(("失败", name))
            else:
                found.append(("通过", name))
    return found


def main(argv=None):
    parser = argparse.ArgumentParser(description="在模拟器上跑 androidTest 用例并汇总")
    parser.add_argument("--root", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args(argv)
    root = Path(args.root).resolve()
    if not (root / SOURCES).is_dir():
        report([f"设备上的单元用例：仓里没有 {SOURCES}，跳过"])
        return 0
    driver.require_owned(os.environ.get("ANDROID_SERIAL"), os.environ)
    results = root / RESULTS
    shutil.rmtree(results, ignore_errors=True)
    built = subprocess.run(["bash", "gradlew", "--no-daemon", "connectedDebugAndroidTest", "--console=plain"],
                           cwd=root).returncode
    cases = outcomes(results)
    ran = sum(outcome != "跳过" for outcome, _ in cases)
    failed = sum(outcome == "失败" for outcome, _ in cases)
    if results.is_dir():
        shutil.copytree(results, Path(args.out).resolve(), dirs_exist_ok=True)
    lines = [f"设备上的单元用例：跑了 {ran} 条，失败 {failed} 条"] + [f"- {outcome} {name}" for outcome, name in cases]
    if not ran:
        lines.append("一条用例都没跑到，算没过")
    if built:
        lines.append(f"connectedDebugAndroidTest 退出码 {built}")
    report(lines)
    return 1 if built or failed or not ran else 0


if __name__ == "__main__":
    sys.exit(main())
