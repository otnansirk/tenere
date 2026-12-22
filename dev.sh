#!/usr/bin/env bash
# Jalankan Gradle dengan toolchain lokal proyek. Contoh: ./dev.sh assembleDebug
# Hapus folder .toolchain untuk membersihkan SDK dan semua cache.
set -e
cd "$(dirname "$0")"
T="$PWD/.toolchain"
if [ -z "$DOBOOS_JAVA_HOME" ]; then
  J=$(ls -d "$HOME"/.vscode/extensions/redhat.java-*/jre/*/bin/javac 2>/dev/null | sort -V | tail -1)
  [ -n "$J" ] || { echo "JDK tidak ditemukan. Set DOBOOS_JAVA_HOME ke folder JDK 17/21." >&2; exit 1; }
  DOBOOS_JAVA_HOME=${J%/bin/javac}
fi
export JAVA_HOME="$DOBOOS_JAVA_HOME" ANDROID_HOME="$T/sdk" GRADLE_USER_HOME="$T/gradle-home" ANDROID_USER_HOME="$T/android-home"
unset ANDROID_SDK_ROOT
if [ "$1" = adb ]; then shift; exec "$T/sdk/platform-tools/adb" "$@"; fi
exec ./gradlew "$@"
