#!/bin/bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
package=app.msime.android.dev

evidence() {
  local adb=$1 out=$2 name=$3
  echo "----- $name: last lines of its output -----"
  tail -n 60 "$out/$name.log"
  echo "----- device -----"
  "$adb" shell "pm list packages | grep msime; settings get secure default_input_method; id -u; ls -ld /data/data/$package; dumpsys package $package | grep -E 'versionCode|pkgFlags'" 2>&1 || true
  echo "----- crash buffer -----"
  "$adb" logcat -b crash -d 2>&1 | tail -n 40 || true
  echo "----- errors naming the app -----"
  "$adb" logcat -b main,system -d 2>&1 | grep -E "AndroidRuntime|avc: .*msime| E .*msime|Failure \[INSTALL" | tail -n 40 || true
}

step() {
  local adb=$1 out=$2 name=$3 code=0
  shift 3
  echo "== $name"
  "$@" 2>&1 | tee "$out/$name.log" || code=$?
  if [ "$code" != 0 ]; then
    echo "FAIL  $name (exit $code)"
    evidence "$adb" "$out" "$name"
    return 1
  fi
  echo "PASS  $name"
}

data_is_readable() {
  local adb=$1 apk=$2 home=/data/data/$package
  "$adb" root
  "$adb" wait-for-device
  "$adb" install -r -t "$apk"
  "$adb" shell "cd $home && su \$(stat -c %u $home) sh -c 'id && mkdir -p files && echo readable > files/probe && cat files/probe && rm files/probe'" | tee /dev/stderr | grep -q readable
}

released_data_page_opens() {
  local adb=$1 xml
  "$adb" shell am start -W -n "$package/app.msime.android.ime.ReleasedDataActivity"
  sleep 3
  xml=$("$adb" shell "uiautomator dump /sdcard/page.xml >/dev/null && cat /sdcard/page.xml")
  echo "$xml" | head -c 4000
  echo
  [[ $xml == *导入旧版导出的文件* ]]
}

on_device() {
  local adb=$1 out=$2 status=0
  if [ -z "${E2E_OWNED_SERIAL:-}" ] || [ "${ANDROID_SERIAL:-}" != "$E2E_OWNED_SERIAL" ]; then
    echo "this stage only runs on the emulator that emulator.sh started" >&2
    return 2
  fi
  "$adb" uninstall "$package" >/dev/null 2>&1 || true
  step "$adb" "$out" data-access data_is_readable "$adb" "$out/old.apk" || return 1
  "$adb" uninstall "$package" >/dev/null 2>&1 || true
  if step "$adb" "$out" upgrade-seed python3 -u "$here/run.py" --adb "$adb" --apk "$out/old.apk" \
    --cases "$here/cases_upgrade_seed.py" --out "$out/seed"; then
    step "$adb" "$out" upgrade-install python3 -u "$here/upgrade.py" --adb "$adb" -s "$ANDROID_SERIAL" \
      --package "$package" --new "$out/new.apk" --out "$out/upgrade" || status=1
    step "$adb" "$out" upgrade-verify python3 -u "$here/run.py" --adb "$adb" --keep-data \
      --cases "$here/cases_upgrade_verify.py" --out "$out/verify" || status=1
  else
    status=1
  fi
  "$adb" uninstall "$package" >/dev/null 2>&1 || true
  step "$adb" "$out" smoke python3 -u "$here/run.py" --adb "$adb" --apk "$out/new.apk" \
    --cases "$here/cases_smoke.py" --out "$out/smoke" || status=1
  step "$adb" "$out" released-data-page released_data_page_opens "$adb" || status=1
  "$adb" logcat -b all -d >"$out/logcat.txt" 2>&1 || true
  return "$status"
}

if [ "${1:-}" = --on-device ]; then
  shift
  on_device "$@"
  exit
fi

export ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME to the Android SDK}}
export PYTHONDONTWRITEBYTECODE=1 E2E_ROOT_DATA=1
out=${1:-$root/build/trial-check}
mkdir -p "$out"
out=$(cd "$out" && pwd)
export MSIME_SIGNING_STORE="$out/throwaway.jks" MSIME_SIGNING_STORE_PASSWORD=throwaway
export MSIME_SIGNING_KEY_ALIAS=trial MSIME_SIGNING_KEY_PASSWORD=throwaway
rm -f "$MSIME_SIGNING_STORE"
keytool -genkeypair -keystore "$MSIME_SIGNING_STORE" -storepass throwaway -keypass throwaway -alias trial \
  -keyalg RSA -keysize 2048 -validity 30 -dname CN=trial-check >/dev/null
signer=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)apksigner
for round in old:1 new:2; do
  name=${round%:*}
  (cd "$root" && MSIME_VERSION_CODE=${round#*:} bash gradlew assembleTrial -Pmsime.trialAbi=x86_64 -Pmsime.trialProbe --console=plain)
  cp "$root/app/build/outputs/apk/trial/app-trial.apk" "$out/$name.apk"
  "$signer" verify --print-certs "$out/$name.apk" | grep "SHA-256 digest" | tee "$out/$name.cert"
done
cmp "$out/old.cert" "$out/new.cert"
echo "PASS  same-signer"
(cd "$root" && bash gradlew --stop) || true
export E2E_EMULATOR_LOG=${E2E_EMULATOR_LOG:-$out/emulator.log}
bash "$here/emulator.sh" bash "$here/trial.sh" --on-device "$ANDROID_HOME/platform-tools/adb" "$out" || {
  code=$?
  echo "----- emulator log -----"
  tail -n 40 "$E2E_EMULATOR_LOG" || true
  exit "$code"
}
