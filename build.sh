#!/usr/bin/env bash
# Linux or macOS. --java27 (Linux x86-64 only) opts into a private JDK and Android SDK for this build.
set -euo pipefail
cd "$(dirname "$0")"
if (( $# > 1 )) || [[ -n "${1:-}" && "$1" != --java27 ]]; then
    echo 'Usage: bash build.sh [--java27]' >&2
    exit 2
fi
mode="${1:-}"
version=9.9.4
sha=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b
cache="${XDG_CACHE_HOME:-$HOME/.cache}/harbour-client"
mkdir -p "$cache"
tmp="$(mktemp -d "$cache/download.XXXXXXXX")"
trap 'rm -rf -- "$tmp"' EXIT

download_https() {
    curl --fail --show-error --location --retry 2 --connect-timeout 30 \
        --proto '=https' --proto-redir '=https' "$1" -o "$2"
}

verify_download() {
    [[ "$1" =~ ^[[:xdigit:]]{64}$ ]] || { echo 'Invalid SHA-256 value.' >&2; return 1; }
    if command -v sha256sum >/dev/null; then
        printf '%s  %s\n' "$1" "$2" | sha256sum --check -
    else
        printf '%s  %s\n' "$1" "$2" | shasum -a 256 --check -
    fi
}

sdk_ready() {
    [[ -s "$1/platforms/android-36/android.jar" && -x "$1/build-tools/36.0.0/aapt2" ]]
}

default_sdk="$HOME/Android/Sdk"
[[ "$(uname -s)" == Darwin ]] && default_sdk="$HOME/Library/Android/sdk"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$default_sdk}}"
if [[ "$mode" == --java27 ]]; then
    # shellcheck source=setup-java27.sh
    source ./setup-java27.sh
    prepare_harbour_tools
fi

if [[ -n "${JAVA_HOME:-}" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi
if ! command -v javac >/dev/null || ! command -v java >/dev/null; then
    echo 'A full JDK 17+ is required. On Linux x86-64 you can run bash build.sh --java27.' >&2
    exit 2
fi
if [[ -z "${JAVA_HOME:-}" ]]; then
    if [[ -x /usr/libexec/java_home ]]; then
        JAVA_HOME="$(/usr/libexec/java_home)"
    else
        JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
    fi
    export JAVA_HOME
    export PATH="$JAVA_HOME/bin:$PATH"
fi
[[ -x "$JAVA_HOME/bin/javac" && -x "$JAVA_HOME/bin/java" ]] || {
    echo 'JAVA_HOME must point at a full JDK.' >&2
    exit 2
}
java -version
javac -version
bash check.sh --static
if ! sdk_ready "$ANDROID_HOME"; then
    echo 'Android SDK Platform 36 and Build Tools 36.0.0 required. Set ANDROID_HOME or use bash build.sh --java27.' >&2
    exit 2
fi
export ANDROID_SDK_ROOT="$ANDROID_HOME"

if [[ ! -x "$cache/gradle-$version/bin/gradle" ]]; then
    echo "Downloading Gradle $version"
    download_https "https://services.gradle.org/distributions/gradle-$version-bin.zip" "$tmp/gradle.zip"
    verify_download "$sha" "$tmp/gradle.zip"
    unzip -q "$tmp/gradle.zip" -d "$tmp"
    mv "$tmp/gradle-$version" "$cache/gradle-$version"
fi
"$cache/gradle-$version/bin/gradle" --no-daemon "-Dorg.gradle.java.home=$JAVA_HOME" :app:testDebugUnitTest :app:assembleDebug
apk="$PWD/app/build/outputs/apk/debug/app-debug.apk"
[[ -s "$apk" ]] || { echo 'Gradle did not produce the expected debug APK.' >&2; exit 1; }
unzip -tq "$apk"
if [[ -x "$ANDROID_HOME/build-tools/36.0.0/apksigner" ]]; then
    "$ANDROID_HOME/build-tools/36.0.0/apksigner" verify "$apk"
fi
printf '\nHarbour APK\n%s\n' "$apk"
echo 'For a signed, minified release: add keystore.properties (see README) and run gradle :app:assembleRelease.'
