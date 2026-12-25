#!/bin/bash
set -u
avd=${E2E_AVD:-msime_e2e}
memory=${E2E_MEMORY:-1536}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME to the Android SDK}}
adb="$sdk/platform-tools/adb"
emulator="$sdk/emulator/emulator"
avd_home=${ANDROID_AVD_HOME:-${ANDROID_USER_HOME:-$HOME/.android}/avd}
export ANDROID_AVD_HOME="$avd_home"
mkdir -p "$avd_home"
marker="$avd_home/$avd.avd/msime-e2e"
lock="$avd_home/$avd.avd/msime-e2e.lock"
log=${E2E_EMULATOR_LOG:-/tmp/e2e-emulator.log}
case $(uname -m) in arm64 | aarch64) abi=arm64-v8a ;; *) abi=x86_64 ;; esac

refuse() {
  echo "$1" >&2
  exit 2
}

if "$emulator" -list-avds </dev/null | tr -d '\r' | grep -qx "$avd"; then
  [ -f "$marker" ] || refuse "AVD $avd was not created by this script and its data would be wiped; choose another E2E_AVD"
else
  avdmanager="$sdk/cmdline-tools/latest/bin/avdmanager"
  [ -f "$avdmanager.bat" ] && avdmanager="$avdmanager.bat"
  echo no | "$avdmanager" create avd -n "$avd" -k "${E2E_IMAGE:-system-images;android-34;default;$abi}" \
    -d "${E2E_DEVICE:-pixel_6}" || exit 2
  [ -d "$avd_home/$avd.avd" ] || refuse "avdmanager did not create $avd_home/$avd.avd"
  : >"$marker"
fi

take_lock() { (set -C && echo $$ >"$lock") 2>/dev/null; }
if ! take_lock; then
  holder=$(cat "$lock")
  kill -0 "$holder" 2>/dev/null && refuse "another run (pid $holder) is using AVD $avd; set E2E_AVD to use another"
  rm -f "$lock"
  take_lock || refuse "cannot lock AVD $avd"
fi
trap 'rm -f "$lock"' EXIT

"$adb" start-server >/dev/null 2>&1
emulators() { "$adb" devices </dev/null | tr -d '\r' | awk '$1 ~ /^emulator-/ {print $1}'; }
avd_of() { "$adb" -s "$1" emu avd name </dev/null 2>/dev/null | head -n 1 | tr -d '\r'; }
listening() { (: </dev/tcp/127.0.0.1/"$1") 2>/dev/null; }
taken() { emulators | grep -qx "emulator-$1" || listening "$1" || listening $(($1 + 1)); }

for other in $(emulators); do
  [ "$(avd_of "$other")" != "$avd" ] || refuse "AVD $avd is already running on $other; this script only uses one it starts"
done
if [ -n "${E2E_PORT:-}" ]; then
  port=$E2E_PORT
  ! taken "$port" || refuse "port $port already has a device"
else
  port=""
  for candidate in $(seq 5580 2 5680); do
    taken "$candidate" || {
      port=$candidate
      break
    }
  done
  [ -n "$port" ] || refuse "no free emulator port from 5580 to 5680"
fi
serial="emulator-$port"

"$emulator" -avd "$avd" -port "$port" -memory "$memory" \
  -cores "${E2E_CORES:-4}" -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect \
  -accel "${E2E_ACCEL:-auto}" </dev/null >"$log" 2>&1 &
pid=$!

ours() { kill -0 "$pid" 2>/dev/null && [ "$(avd_of "$serial")" = "$avd" ]; }
stop() {
  if ours; then
    "$adb" -s "$serial" emu kill </dev/null >/dev/null 2>&1
    for _ in $(seq 60); do
      kill -0 "$pid" 2>/dev/null || break
      sleep 1
    done
  fi
  if kill -0 "$pid" 2>/dev/null; then
    kill "$pid" 2>/dev/null
    sleep 1
    kill -9 "$pid" 2>/dev/null
  fi
  rm -f "$lock"
}
trap stop EXIT
trap 'exit 130' INT TERM

ready() { ours && [ "$("$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null </dev/null | tr -d '\r')" = 1 ]; }
for _ in $(seq "${E2E_BOOT_POLLS:-150}"); do
  ready && break
  kill -0 "$pid" 2>/dev/null || break
  sleep 2
done
ready || {
  echo "emulator $avd did not come up on $serial, see $log" >&2
  exit 1
}
E2E_OWNED_SERIAL="$serial" ANDROID_SERIAL="$serial" "$@"
