#!/usr/bin/env bash
# Build jqssun/android-airplay-server (GPL-3, separate app) from source, with remote-control.patch
# (start/stop from the launcher's Wi-Fi card), and install it on the TV as an on-demand AirPlay receiver.
# Only this script and the patch live in this repo; the GPL code is cloned into a separate folder.
set -euo pipefail
cd "$(dirname "$0")"
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
AIRPLAY_TAG="${AIRPLAY_TAG:-v0.0.33}"
AIRPLAY_COMMIT="${AIRPLAY_COMMIT:-e347ee51ff3cb164d6e758496a428e3ab9b1df02}"   # that tag; a tag can be moved, a commit can't
AIRPLAY_ABI="${AIRPLAY_ABI:-armeabi-v7a}"   # check with: tv.py getprop ro.product.cpu.abilist
AIRPLAY_NAME="${AIRPLAY_NAME:-}"            # defaults to the TV's device_name
# The native build (OpenSSL) fails in a path with spaces, so the source goes to ~/.cache by default.
SRC="${AIRPLAY_SRC:-$HOME/.cache/android-airplay-server}"
PATCH="$(pwd)/remote-control.patch"
PKG=io.github.jqssun.airplay

export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || echo /opt/homebrew/opt/openjdk@17)}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
PY=../tools/venv/bin/python
[ -x "$PY" ] || PY=../tools/venv/Scripts/python.exe
tv() { "$PY" -I ../tools/tv.py "$@"; }

if [ ! -d "$SRC/.git" ]; then
  git clone --depth 1 --branch "$AIRPLAY_TAG" --recurse-submodules --shallow-submodules \
    https://github.com/jqssun/android-airplay-server.git "$SRC"
fi
(
  cd "$SRC"
  [ "$(git rev-parse HEAD)" = "$AIRPLAY_COMMIT" ] || { echo "ERROR: $SRC is not at $AIRPLAY_COMMIT" >&2; exit 1; }
  git checkout -q -- .
  git clean -qfd app/src
  git apply "$PATCH"
  # Build only the TV's ABI (27 MB -> ~9 MB) and sign the release build with the debug key.
  sed -i.bak "s/^val allAbis = listOf(.*)/val allAbis = listOf(\"$AIRPLAY_ABI\")/" app/build.gradle.kts
  sed -i.bak 's/signingConfigs.findByName("release")?.let { signingConfig = it }/signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")/' app/build.gradle.kts
  rm -f app/build.gradle.kts.bak
  [ -f local.properties ] || echo "sdk.dir=$ANDROID_HOME" > local.properties
  ./gradlew assembleRelease -q --console=plain
)

"$PY" -I ../tools/b64push.py "$SRC/app/build/outputs/apk/release/app-release.apk" /data/local/tmp/airplay.apk
[ -n "$AIRPLAY_NAME" ] || AIRPLAY_NAME="$(tv settings get global device_name | tr -d '\r\n')"
printf '%s\n' \
  "pm install -r /data/local/tmp/airplay.apk" \
  "rm -f /data/local/tmp/airplay.apk" \
  "am broadcast -a $PKG.SET_SETTING -n $PKG/.SettingsReceiver --es key server_name --es value '$AIRPLAY_NAME'" \
  "am broadcast -a $PKG.SET_SETTING -n $PKG/.SettingsReceiver --es key boot_auto_start --es value false" \
  "am broadcast -a $PKG.SET_SETTING -n $PKG/.SettingsReceiver --es key run_in_background --es value false" \
  "appops set $PKG SYSTEM_ALERT_WINDOW allow" \
  "dumpsys deviceidle whitelist +$PKG" \
  "cmd appops set $PKG RUN_IN_BACKGROUND allow" \
  "am start -n $PKG/.MainActivity" \
  "input keyevent KEYCODE_HOME" \
  | tv --batch
# Launching the activity once takes the app out of the "stopped" state, so BOOT_COMPLETED reaches it.
echo "Installed. Switch it on from the launcher's Wi-Fi card; the TV then shows up as \"$AIRPLAY_NAME\" in Screen Mirroring."
