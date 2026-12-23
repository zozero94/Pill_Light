#!/usr/bin/env bash
set -euo pipefail

# Physical-device safety guard:
# Maestro flows use `clearState: true`, so refuse to run against physical Android devices (e.g. SM-S931N).
TARGET_DEVICE="${1:-}"
FLOW_PATH="${2:-maestro/flows/01_onboarding_to_home.yaml}"

if [[ -z "$TARGET_DEVICE" ]]; then
  echo "Usage: $0 <emulator-XXXX | iOS-Simulator-UDID> [flow-path]"
  exit 1
fi

if [[ "$TARGET_DEVICE" =~ ^emulator-[0-9]+$ ]]; then
  if ! adb devices 2>/dev/null | grep -Eq "^${TARGET_DEVICE}[[:space:]]+device$"; then
    echo "BLOCKED: Android emulator '$TARGET_DEVICE' is not online in 'adb devices'."
    exit 2
  fi
  echo "Running Maestro on Android Emulator: $TARGET_DEVICE"
  maestro --device "$TARGET_DEVICE" test -e APP_ID=zero.friends.pilllight "$FLOW_PATH"
  exit 0
fi

if [[ "$TARGET_DEVICE" =~ ^[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}$ ]]; then
  if xcrun simctl list devices booted 2>/dev/null | grep -Fq "($TARGET_DEVICE) (Booted)"; then
    echo "Running Maestro on booted iOS Simulator: $TARGET_DEVICE"
    maestro --device "$TARGET_DEVICE" test -e APP_ID=zero.friends.pilllight.iosApp "$FLOW_PATH"
    exit 0
  fi
fi

echo "BLOCKED: '$TARGET_DEVICE' is neither an online Android emulator-* nor a booted iOS Simulator UUID."
echo "Refusing to run destructive Maestro flows against a physical device."
exit 2
