#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
DEV="${1:?用法：./install.sh <车机IP:端口>}"
P=com.sgmwstarlight.starrange
unit() { adb -s "$DEV" "$@"; }
# 559940320 is the live ABS speed. 559939745 stays 0 on this car even while driving.
check_parked() {
  local snapshot
  snapshot=$(unit shell 'lshal debug android.hardware.automotive.vehicle@2.0::IVehicle/default | grep -E "prop = (557842502|557842531|559940320),"')
  for pair in '557842502 10' '557842531 0' '559940320 0.000000'; do
    echo "$snapshot" | grep "prop = ${pair% *}, .status = AVAILABLE," | tail -1 | grep -Fq "[1]{${pair#* }}" || {
      echo "未确认有效 P 挡和零车速，暂停安装。" >&2
      return 1
    }
  done
}
(cd dist && shasum -a 256 -c SHA256SUMS)
adb connect "$DEV"
[[ "$(unit shell getprop ro.build.version.customer)" == 510C* ]] || {
  echo "未确认 510C 系列车机，未安装。" >&2
  exit 1
}
check_parked
unit install -r dist/StarRange.apk
check_parked
sleep 2
if ! unit shell dumpsys activity service "$P/.RangeService" | grep -Fq "SERVICE $P/.RangeService "; then
  unit shell am start -n "$P/.MainActivity" --ez start true
  sleep 2
fi
unit shell dumpsys activity service "$P/.RangeService"
