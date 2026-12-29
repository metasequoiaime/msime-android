#!/bin/bash
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
out=${1:-$root/build/trial}
export MSIME_VERSION_CODE=${MSIME_VERSION_CODE:-$((($(date +%s) - 1767225600) / 60))}
(cd "$root" && bash gradlew assembleTrial --console=plain)
mkdir -p "$out"
suffix=""
[ -n "${MSIME_SIGNING_STORE:-}" ] || suffix=-unsigned
apk=$out/msime-trial-$MSIME_VERSION_CODE$suffix.apk
cp "$root/app/build/outputs/apk/trial/app-trial$suffix.apk" "$apk"
(cd "$out" && sha256sum "$(basename "$apk")" | tee "$(basename "$apk").sha256")
