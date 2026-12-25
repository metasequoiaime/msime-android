#!/bin/bash
set -eu
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
usage="usage: smoke.sh [--base <git ref> | --base-apk <apk>] [--apk <apk>] [--out <directory>]"
PYTHON=python3
. "$root/tools/find-python.sh"
package=app.msime.android.dev
apk=app/build/outputs/apk/debug/app-debug.apk

on_device() {
  local adb=$1 new=$2 old=$3 out=$4 status=0
  if [ -z "${E2E_OWNED_SERIAL:-}" ] || [ "${ANDROID_SERIAL:-}" != "$E2E_OWNED_SERIAL" ]; then
    echo "this stage only runs on the emulator that emulator.sh started" >&2
    return 2
  fi
  "$adb" uninstall "$package" >/dev/null 2>&1 || true
  if [ -n "$old" ]; then
    mkdir -p "$out/upgrade"
    cp "$new" "$out/upgrade/new.apk"
    if "$PYTHON" -u "$here/run.py" --adb "$adb" --apk "$old" --cases "$here/cases_upgrade_seed.py" --out "$out/seed"; then
      "$PYTHON" -u "$here/upgrade.py" --adb "$adb" -s "$ANDROID_SERIAL" --package "$package" \
        --new "$out/upgrade/new.apk" --out "$out/upgrade" || status=1
      "$PYTHON" -u "$here/run.py" --adb "$adb" --keep-data --cases "$here/cases_upgrade_verify.py" \
        --out "$out/verify" || status=1
    else
      echo "旧版里没造出数据，升级检查没有做" >&2
      status=1
    fi
    "$adb" uninstall "$package" >/dev/null 2>&1 || true
  fi
  "$PYTHON" -u "$here/run.py" --adb "$adb" --apk "$new" --cases "$here/cases_smoke.py" --out "$out/smoke" || status=1
  if [ -z "$old" ]; then
    "$PYTHON" -u "$here/upgrade.py" --adb "$adb" -s "$ANDROID_SERIAL" --package "$package" \
      --new "$new" --out "$out/reinstall" || status=1
  fi
  "$PYTHON" -u "$here/instrumented.py" --root "$root" --out "$out/instrumented" || status=1
  "$adb" logcat -b all -d >"$out/logcat-full.txt" 2>&1 || true
  grep -iE "msime|inputmethod|input_method|ImeTracker|AndroidRuntime|FATAL|am_crash|am_anr" \
    "$out/logcat-full.txt" >"$out/logcat.txt" || true
  return "$status"
}

if [ "${1:-}" = --on-device ]; then
  shift
  on_device "$@"
  exit
fi

base=""
built=""
new=""
old=""
out=$root/build/smoke
while [ $# -gt 0 ]; do
  case $1 in
    --base) base=$2; shift 2 ;;
    --base-apk) old=$2; shift 2 ;;
    --apk) new=$2; shift 2 ;;
    --out) out=$2; shift 2 ;;
    *) echo "$usage" >&2; exit 2 ;;
  esac
done
export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME to the Android SDK}}
export PYTHONDONTWRITEBYTECODE=1
mkdir -p "$out"
out=$(cd "$out" && pwd)

absolute() {
  [ -f "$1" ] || { echo "no APK at $1" >&2; exit 2; }
  echo "$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
}
if [ -n "$new" ]; then
  new=$(absolute "$new")
else
  (cd "$root" && bash gradlew assembleDebug --console=plain)
  built=1
  new=$root/$apk
fi
if [ -n "$old" ]; then
  old=$(absolute "$old")
elif [ -n "$base" ]; then
  git -C "$root" rev-parse --verify --quiet "$base^{commit}" >/dev/null || { echo "no commit $base to compare with" >&2; exit 2; }
  page=app/src/debug/kotlin/app/msime/android/e2e/E2eActivity.kt
  if git -C "$root" cat-file -e "$base:$page" 2>/dev/null; then
    tree=$(mktemp -d)
    trap 'rm -rf "$tree"' EXIT
    git -C "$root" archive "$base" | tar -x -C "$tree"
    [ ! -f "$root/local.properties" ] || cp "$root/local.properties" "$tree/"
    (cd "$tree" && bash gradlew assembleDebug --console=plain)
    old=$tree/$apk
  else
    echo "$base 里没有端到端测试页，跳过升级检查"
  fi
fi

if [ -d "$root/app/src/androidTest" ]; then
  (cd "$root" && bash gradlew assembleDebug assembleDebugAndroidTest --console=plain)
  built=1
fi
[ -z "$built" ] || (cd "$root" && bash gradlew --stop) || true
export E2E_EMULATOR_LOG=${E2E_EMULATOR_LOG:-$out/emulator.log}
bash "$here/emulator.sh" bash "$here/smoke.sh" --on-device "$ANDROID_HOME/platform-tools/adb" \
  "$new" "$old" "$out"
