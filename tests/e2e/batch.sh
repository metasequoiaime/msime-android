#!/bin/bash
set -u
here=$(cd "$(dirname "$0")" && pwd)
PYTHON=python3
. "$here/../../tools/find-python.sh"
export PYTHON
if [ $# -lt 2 ]; then
  echo "usage: batch.sh <apk> <result directory> [run.py arguments]" >&2
  exit 2
fi
apk=$1
mkdir -p "$2" || exit 2
out=$(cd "$2" && pwd)
shift 2
[ -f "$apk" ] || { echo "no APK at $apk" >&2; exit 2; }
apk=$(cd "$(dirname "$apk")" && pwd)/$(basename "$apk")
export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME to the Android SDK}}
export E2E_EMULATOR_LOG=${E2E_EMULATOR_LOG:-$out/emulator.log}
export PYTHONDONTWRITEBYTECODE=1
package=app.msime.android.dev

on_device='adb=$1; package=$2; here=$3; apk=$4; out=$5; shift 5
"$adb" uninstall "$package" >/dev/null 2>&1
exec "$PYTHON" -u "$here/run.py" --adb "$adb" --apk "$apk" --out "$out" "$@"'
command=(bash -c "$on_device" batch "$ANDROID_HOME/platform-tools/adb" "$package" "$here" "$apk" "$out" "$@")

rm -f "$out/status"
bash "$here/emulator.sh" "${command[@]}" 2>&1 | tee "$out/log.txt"
status=${PIPESTATUS[0]}

echo "$status" > "$out/status"
tar -czf "$out.tar.gz" -C "$(dirname "$out")" "$(basename "$out")"
echo "results: $out.tar.gz (exit $status)"
exit "$status"
