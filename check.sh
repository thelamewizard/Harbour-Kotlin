#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if find app/src -name '*.java' -print -quit | grep -q .; then
    echo "Unexpected Java source in Harbour." >&2
    exit 1
fi
if grep -REn --include='*.kt' 'ACTION_VIEW|ACTION_SEND|addJavascriptInterface|evaluateJavascript|getCookie\(|setCookie\(|startActivity\(|BatteryManager|WakeLock|getRequestHeaders\(|\.requestHeaders|\.getData\(|android\.util\.Log' app/src/main; then
    echo "Unexpected external launch, page access or data logging." >&2
    exit 1
fi
echo "Kotlin source guard passed"
if [[ "${1:-}" == --static ]]; then exit 0; fi
cache="${XDG_CACHE_HOME:-$HOME/.cache}/harbour-client"
if [[ -x "$cache/temurin-27/bin/java" ]]; then export JAVA_HOME="$cache/temurin-27"; fi
if [[ -d "$cache/android-sdk/platforms/android-36" ]]; then
    export ANDROID_HOME="$cache/android-sdk"
    export ANDROID_SDK_ROOT="$ANDROID_HOME"
fi
gradle="$cache/gradle-9.9.4/bin/gradle"
[[ -x "$gradle" ]] || { echo "First run bash build.sh --java27 to prepare the build tools." >&2; exit 2; }
case "${1:-}" in
    --screens) "$gradle" --no-daemon -PscreenChecks :app:testDebugUnitTest ;;
    "") "$gradle" --no-daemon --offline :app:testDebugUnitTest --rerun-tasks ;;
    *) echo 'Usage: bash check.sh [--screens]' >&2; exit 2 ;;
esac
