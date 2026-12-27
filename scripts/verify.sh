#!/usr/bin/env bash
set -euo pipefail

MODE="${1:---fast}"

case "$MODE" in
  --fast)
    echo "[verify] Tier 1: Kotlin unit + real SQLite + headless full-flow regression tests"
    ./gradlew testDebugUnitTest
    echo "[verify] Tier 1: Cloudflare Worker verifier + endpoint regression tests"
    npm --prefix workers test
    ;;
  --all)
    echo "[verify] Tier 1: Kotlin unit + real SQLite + headless full-flow regression tests"
    ./gradlew testDebugUnitTest :shared:compileKotlinIosSimulatorArm64 :app:assembleDebug
    echo "[verify] Tier 1: Cloudflare Worker typecheck + tests"
    npm --prefix workers run typecheck
    npm --prefix workers test
    ;;
  --e2e)
    DEVICE="${2:-}"
    FLOW="${3:-maestro/flows/01_onboarding_to_home.yaml}"
    exec ./maestro/run_emulator_only.sh "$DEVICE" "$FLOW"
    ;;
  *)
    echo "Usage: $0 [--fast | --all | --e2e <emulator-id|ios-sim-udid> [flow-path]]"
    exit 1
    ;;
esac
