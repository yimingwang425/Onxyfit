#!/bin/bash
# bash try-it.sh <android api level> <apk>: on a GitHub runner, starts an emulator, installs the app and opens it.
# Fails when it crashes or its first page does not come up; says what it saw in the run's annotations.
API=$1; APK=$2
SDK=${ANDROID_HOME:-/usr/local/lib/android/sdk}; export PATH="$SDK/cmdline-tools/latest/bin:$SDK/platform-tools:$SDK/emulator:$PATH"
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
IMAGE="system-images;android-$API;google_apis;x86_64"
sudo chmod 666 /dev/kvm
yes | sdkmanager --install "$IMAGE" emulator platform-tools > /dev/null
echo no | avdmanager create avd -n phone -k "$IMAGE" -d pixel_5 > /dev/null
emulator -avd phone -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > emulator.log 2>&1 &
EMULATOR=$!
for i in $(seq 1 120); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  kill -0 $EMULATOR 2>/dev/null || break
  sleep 3
done
[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || { echo "::error title=the emulator did not start::$(tail -12 emulator.log | tr '\n' ' ')"; exit 1; }
AAPT=$(ls -d "$SDK"/build-tools/*/aapt | tail -1)
echo "::notice title=package::$("$AAPT" dump badging "$APK" | grep -E "^package|dkVersion|uses-permission" | tr '\n' ' ')"
echo "::notice title=webview::$(adb shell dumpsys webviewupdate | grep 'Current WebView package' | tr -d '\r')"
adb install "$APK" || exit 1
adb logcat -c
adb shell am start -W -n app.onyxfit/.MainActivity
for i in $(seq 1 20); do
  sleep 5
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  SEEN=$(adb shell cat /sdcard/ui.xml 2>/dev/null | grep -oE '(text|content-desc)="[^"]+"' | cut -d'"' -f2 | tr '\n' '|')
  case "$SEEN" in *OnyxFit*"|"*"|"*) break;; esac
done
adb exec-out screencap -p > "screen-$API.png"
echo "::notice title=screen::$SEEN"
CRASH=$(adb logcat -d | grep -E "Process: app.onyxfit|Capacitor/Console.*Error" -A4 | head -12 | tr '\n' ' ')
[ -n "$CRASH" ] && { echo "::error title=crash::$CRASH"; exit 1; }
# Android 11 as Google made it has a browser engine from 2020: there the page that says so is the right one
WANT='Get started'; [ "$API" = 30 ] && WANT='needs an update'
case "$SEEN" in *"$WANT"*) ;; *) echo "::error::the first page did not come up"; exit 1;; esac
