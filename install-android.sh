#!/usr/bin/env bash
set -euo pipefail

if [[ "$(uname -s):$(uname -m)" != Linux:x86_64 ]]; then
    echo 'This installer requires Linux x86_64.' >&2
    exit 1
fi
for tool in curl unzip tar sha256sum; do
    command -v "$tool" >/dev/null || { echo "Missing prerequisite: $tool" >&2; exit 1; }
done

project_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
source "$project_dir/android-env.sh"
toolchain_dir="$(dirname -- "$JAVA_HOME")"
mkdir -p "$toolchain_dir"
staging="$(mktemp -d "$toolchain_dir/.install.XXXXXXXX")"
trap 'rm -rf -- "$staging"' EXIT

install_archive() {
    local url="$1" filename="$2" digest="$3" directory="$4" destination="$5"
    local archive="$staging/$filename"
    if [[ -f "$destination/.archive-sha256" ]] && [[ "$(<"$destination/.archive-sha256")" == "$digest" ]]; then
        return
    fi
    if [[ -e "$destination" ]]; then
        echo "Existing installation differs: $destination" >&2
        return 1
    fi

    if [[ -n "${ANDROID_DOWNLOAD_CACHE:-}" && -f "$ANDROID_DOWNLOAD_CACHE/$filename" ]]; then
        archive="$ANDROID_DOWNLOAD_CACHE/$filename"
    else
        curl --fail --silent --show-error --location --retry 2 "$url" -o "$archive"
    fi
    printf '%s  %s\n' "$digest" "$archive" | sha256sum --check --status

    local extracted
    extracted="$(mktemp -d "$staging/extract.XXXXXXXX")"
    case "$filename" in
        *.zip) unzip -q "$archive" -d "$extracted" ;;
        *.tar.gz) tar -xzf "$archive" -C "$extracted" ;;
    esac
    printf '%s\n' "$digest" > "$extracted/$directory/.archive-sha256"
    mkdir -p "$(dirname -- "$destination")"
    mv -T -- "$extracted/$directory" "$destination"
}

sdk_url=https://dl.google.com/android/repository
install_archive 'https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.17%2B10/OpenJDK17U-jdk_x64_linux_hotspot_17.0.17_10.tar.gz' \
    temurin.tar.gz 992f96e7995075ac7636bb1a8de52b0c61d71ed3137fafc979ab96b4ab78dd75 jdk-17.0.17+10 "$JAVA_HOME"
install_archive "$sdk_url/commandlinetools-linux-11076708_latest.zip" \
    commandlinetools-linux-11076708_latest.zip 2d2d50857e4eb553af5a6dc3ad507a17adf43d115264b1afc116f95c92e5e258 cmdline-tools "$ANDROID_HOME/cmdline-tools/12.0"
install_archive "$sdk_url/platform-tools_r35.0.2-linux.zip" \
    platform-tools_r35.0.2-linux.zip acfdcccb123a8718c46c46c059b2f621140194e5ec1ac9d81715be3d6ab6cd0a platform-tools "$ANDROID_HOME/platform-tools"
install_archive "$sdk_url/platform-35_r02.zip" \
    platform-35_r02.zip 0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0 android-35 "$ANDROID_HOME/platforms/android-35"
install_archive "$sdk_url/build-tools_r34-linux.zip" \
    build-tools_r34-linux.zip e858c4b60069d0431051b225d384413b1643e1289b00a4825aed347f25bd510f android-14 "$ANDROID_HOME/build-tools/34.0.0"
install_archive https://downloads.gradle.org/distributions/gradle-8.9-bin.zip \
    gradle.zip d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab gradle-8.9 "$GRADLE_HOME"

printf 'Load the environment with: source %q\n' "$project_dir/android-env.sh"
