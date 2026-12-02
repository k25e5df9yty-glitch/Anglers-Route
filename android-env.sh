#!/usr/bin/env bash
# shellcheck shell=bash
_android_toolchain_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)/.android-toolchain"
export JAVA_HOME="$_android_toolchain_dir/jdk-17.0.17+10"
export ANDROID_HOME="$_android_toolchain_dir/sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_HOME="$_android_toolchain_dir/gradle-8.9"
export GRADLE_USER_HOME="$_android_toolchain_dir/gradle-user-home"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/12.0/bin:$ANDROID_HOME/platform-tools:$GRADLE_HOME/bin:$PATH"
unset _android_toolchain_dir
