# Sourced by build.sh --java27. All environment changes stay in the build process.
prepare_harbour_tools() {
    if [[ "$(uname -s)" != Linux || "$(uname -m)" != x86_64 ]]; then
        echo 'Automatic setup is for Linux x86-64. With a JDK and Android SDK installed, use bash build.sh.' >&2
        return 2
    fi
    local cmd api url digest jdk tools sdk manager
    for cmd in curl tar gzip unzip sha256sum awk; do
        command -v "$cmd" >/dev/null || { echo "Missing utility $cmd" >&2; return 2; }
    done
    jdk="$cache/temurin-27"
    if [[ ! -x "$jdk/bin/javac" ]]; then
        echo 'Downloading Eclipse Temurin JDK 27 for Harbour'
        api='https://api.adoptium.net/v3/binary/latest/27/ga/linux/x64/jdk/hotspot/normal/eclipse'
        url="$(curl --fail --silent --show-error --retry 2 --connect-timeout 30 \
            --proto '=https' --output /dev/null --write-out '%{redirect_url}' "$api")"
        case "$url" in
            https://github.com/adoptium/temurin27-binaries/releases/download/*/OpenJDK27U-jdk_x64_linux_hotspot_*.tar.gz) ;;
            *) echo 'Unexpected JDK download location. No JDK was installed.' >&2; return 1 ;;
        esac
        download_https "$url.sha256.txt" "$tmp/jdk.sha256"
        digest="$(awk 'NR==1 {print $1}' "$tmp/jdk.sha256")"
        download_https "$url" "$tmp/jdk.tar.gz"
        verify_download "$digest" "$tmp/jdk.tar.gz"
        mkdir "$tmp/jdk"
        tar -xzf "$tmp/jdk.tar.gz" --no-same-owner --strip-components=1 -C "$tmp/jdk"
        [[ -x "$tmp/jdk/bin/javac" ]] || { echo 'JDK extraction failed.' >&2; return 1; }
        mv -T "$tmp/jdk" "$jdk"
    fi
    export JAVA_HOME="$jdk"
    export PATH="$JAVA_HOME/bin:$PATH"
    "$JAVA_HOME/bin/javac" -version 2>&1 | grep -E '^javac 27([.]|$)' >/dev/null || {
        echo 'Expected the Java 27 compiler in the Harbour cache.' >&2
        return 1
    }

    # An existing complete SDK can be reused. Never modify a partial system SDK.
    if sdk_ready "$ANDROID_HOME"; then return 0; fi
    sdk="$cache/android-sdk"
    export ANDROID_HOME="$sdk"
    export ANDROID_SDK_ROOT="$sdk"
    if sdk_ready "$sdk"; then return 0; fi
    tools="$sdk/cmdline-tools/latest"
    manager="$tools/bin/sdkmanager"
    if [[ ! -x "$manager" ]]; then
        echo 'Downloading Google Android command-line tools'
        download_https 'https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip' "$tmp/tools.zip"
        verify_download '4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583' "$tmp/tools.zip"
        unzip -q "$tmp/tools.zip" -d "$tmp/tools"
        [[ -f "$tmp/tools/cmdline-tools/bin/sdkmanager" ]] || { echo 'Unexpected Android tools layout.' >&2; return 1; }
        mkdir -p "$sdk/cmdline-tools"
        mv -T "$tmp/tools/cmdline-tools" "$tools"
        chmod u+x "$manager"
    fi
    echo 'Review the Android SDK licence when prompted. The script does not accept it for you.'
    "$manager" --sdk_root="$sdk" --install "platforms;android-36" "build-tools;36.0.0" "platform-tools"
    sdk_ready "$sdk" || { echo 'Android SDK setup was incomplete. Check the licence prompt or package download errors.' >&2; return 1; }
}
