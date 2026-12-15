#!/usr/bin/env bash
# Build the launcher APK and install it on the TV as the default home screen.
set -euo pipefail
cd "$(dirname "$0")"
[ -n "${TV_HOST:-}" ] || TV_HOST=$(cat ../.tv_host 2>/dev/null || true)
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0, or put it in .tv_host}"
export TV_HOST
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || echo /opt/homebrew/opt/openjdk@17)}"
export ANDROID_HOME="${ANDROID_HOME:-$([ -d ~/Library/Android/sdk ] && echo ~/Library/Android/sdk || echo /opt/homebrew/share/android-commandlinetools)}"
export PATH="$JAVA_HOME/bin:$PATH"
[ -f local.properties ] || echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :app:assembleRelease -q --console=plain
# The app id from build.gradle, so renaming the app is one line there.
APP=$(sed -n "s/.*applicationId '\\(.*\\)'.*/\\1/p" app/build.gradle)
# Where the classes live, for naming the launcher's activities and services to Android.
NS=$(sed -n "s/.*namespace '\\(.*\\)'.*/\\1/p" app/build.gradle)
# Installing stops the app; if that app is the running screensaver, Android ends the dream and the TV goes
# to standby. So never install while it dreams (wake it with any key first).
if "${PY:-../tools/venv/bin/python}" -I ../tools/tv.py 'dumpsys power | grep mWakefulness=' 2>/dev/null | grep -q Dreaming; then
  echo "ERROR: the screensaver is running; installing now would switch the TV off. Press a key on the remote first." >&2
  exit 1
fi
PY=../tools/venv/bin/python
[ -x "$PY" ] || PY=../tools/venv/Scripts/python.exe
export MSYS_NO_PATHCONV=1
# Ask the TV which app owns Home instead of guessing.
# Only a launcher we recognise is accepted: the answer can also be Android's chooser ("android"),
# or another third-party launcher, neither of which should be disabled by accident.
# Pass STOCK_LAUNCHER=<package> to name it yourself, or STOCK_LAUNCHER=none to disable nothing.
KNOWN_STOCK_LAUNCHERS="com.google.android.tvlauncher com.google.android.apps.tv.launcherx com.google.android.leanbacklauncher"
if [ -z "${STOCK_LAUNCHER:-}" ]; then
  HOME_PKG=$("$PY" -I ../tools/tv.py 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME' \
    | tail -n 1 | tr -d '\r' | cut -d/ -f1) || {
    echo "ERROR: could not ask the TV which launcher owns Home. Check TV_HOST and the debugging prompt on the TV," >&2
    echo "or pass STOCK_LAUNCHER=<package> yourself." >&2; exit 1; }
  case " $KNOWN_STOCK_LAUNCHERS " in
    *" $HOME_PKG "*) STOCK_LAUNCHER=$HOME_PKG ;;
    *)
      if [ "$HOME_PKG" = "$APP" ]; then
        STOCK_LAUNCHER=none; echo "Home already belongs to this launcher; nothing will be disabled."
      elif [ "$HOME_PKG" = android ]; then
        # Android's chooser: two or more launchers tie and no default is set, which is where a TV lands
        # after tools/restore.sh followed by a re-applied list. Take the one known stock launcher among
        # the HOME claimants, if there is exactly one.
        CLAIMANTS=$("$PY" -I ../tools/tv.py 'cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME' \
          | tr -d '\r' | grep -o '[A-Za-z0-9_.]*/' | tr -d / | sort -u)
        FOUND=""; N=0
        for k in $KNOWN_STOCK_LAUNCHERS; do
          if printf '%s\n' "$CLAIMANTS" | grep -qx "$k"; then FOUND=$k; N=$((N + 1)); fi
        done
        if [ "$N" -eq 1 ]; then
          STOCK_LAUNCHER=$FOUND; echo "Home is Android's chooser; the stock launcher among the candidates is $STOCK_LAUNCHER."
        else
          echo "ERROR: Home is Android's launcher chooser and $N known stock launchers claim Home: pick a default on the TV first," >&2
          echo "or run again with STOCK_LAUNCHER=<package to disable> or STOCK_LAUNCHER=none." >&2; exit 1
        fi
      else
        echo "ERROR: Home currently resolves to '${HOME_PKG:-nothing}', which is not a stock launcher this script knows." >&2
        echo "  android                                  = Android's launcher chooser (two launchers tie); pick a default on the TV first" >&2
        echo "  anything else                            = another launcher is the default" >&2
        echo "Run again with STOCK_LAUNCHER=<package to disable> or STOCK_LAUNCHER=none." >&2; exit 1
      fi ;;
  esac
fi
echo "Stock launcher: $STOCK_LAUNCHER"
if [ "$STOCK_LAUNCHER" = none ]; then DISABLE_STOCK="echo stock launcher left alone"
else DISABLE_STOCK="pm disable-user --user 0 $STOCK_LAUNCHER"; fi
APK=app/build/outputs/apk/release/app-release.apk
"$PY" -I ../tools/b64push.py "$APK" /data/local/tmp/tvhome.apk
printf '%s\n' \
  "pm install -r /data/local/tmp/tvhome.apk" \
  "rm -f /data/local/tmp/tvhome.apk" \
  "pm grant $APP android.permission.ACCESS_FINE_LOCATION 2>/dev/null; echo location-granted" \
  "cmd notification allow_listener $APP/$NS.media.MediaListener; echo now-playing-allowed" \
  "appops set $APP SYSTEM_ALERT_WINDOW allow; echo overlay-allowed" \
  "appops set $APP WRITE_SETTINGS allow; echo write-settings-allowed" \
  "cmd package compile -m speed -f $APP" \
  "am start -W -n $APP/$NS.home.MainActivity | grep -E '^(Status|Error)'" \
  "$DISABLE_STOCK" \
  "cmd package set-home-activity --user 0 $APP/$NS.home.MainActivity" \
  "settings put secure screensaver_components $APP/$NS.clock.ClockDream" \
  | "$PY" -I ../tools/tv.py --batch
# Order matters: the new launcher is started before the stock one is disabled, and the home
# preference is set after. Android drops the preference whenever the set of HOME apps changes. So check where
# Home ended up, and put the stock launcher back if it is not ours.
HOME_NOW=$("$PY" -I ../tools/tv.py 'cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN' | tail -n 1 | tr -d '\r')
case "$HOME_NOW" in
  "$APP"/*) echo "Home now resolves to $HOME_NOW" ;;
  *)
    [ "$STOCK_LAUNCHER" = none ] || "$PY" -I ../tools/tv.py "pm enable --user 0 $STOCK_LAUNCHER" >/dev/null || true
    echo "ERROR: Home resolves to ${HOME_NOW:-nothing}, not to the new launcher; $STOCK_LAUNCHER was re-enabled." >&2
    exit 1 ;;
esac

# Ad-blocking DNS for the whole TV: Android's Private DNS (DNS-over-TLS) pointed at AdGuard, which
# also blocks trackers and telemetry domains. Survives reboots; tools/restore.sh switches it back.
#   PRIVATE_DNS=<hostname>  another DNS-over-TLS provider, e.g. dns.nextdns.io
#   PRIVATE_DNS=off         leave the TV's DNS setting alone
PRIVATE_DNS="${PRIVATE_DNS:-dns.adguard-dns.com}"
if [ "$PRIVATE_DNS" != off ]; then
  "$PY" -I ../tools/tv.py "settings put global private_dns_specifier $PRIVATE_DNS; settings put global private_dns_mode hostname; echo Private DNS: $PRIVATE_DNS"
fi

# Optional accessibility services. Off unless asked for, and Android switches them off again on
# every reinstall, so pass the flag each time you run this script.
#   INPUT_KEY_SERVICE=1   the remote's Input button (KEYCODE_TV) opens the input switcher from any
#                         app (InputKeyService)
enable_service() {   # keeps the other services, replaces an older entry of this one
  svc=$APP/$NS.remote.$1
  "$PY" -I ../tools/tv.py "new=$svc; for e in \$(settings get secure enabled_accessibility_services | tr ':' ' '); do case \"\$e\" in *$1|null) ;; *) new=\"\$new:\$e\" ;; esac; done; settings put secure enabled_accessibility_services \"\$new\"; settings put secure accessibility_enabled 1; echo $1 enabled"
}
if [ "${INPUT_KEY_SERVICE:-0}" = 1 ]; then enable_service InputKeyService; fi
echo "Installed. Press Home on the remote to see it."
# Home Assistant: address and token stay out of git and the APK. The launcher notices the pushed file and moves
# it into its private storage (see homeassistant.example.json).
if [ -f homeassistant.json ]; then
  chmod 600 homeassistant.json
  HA_DIR=/sdcard/Android/data/$APP/files
  "$PY" -I ../tools/tv.py "mkdir -p $HA_DIR" >/dev/null
  "$PY" -I ../tools/b64push.py homeassistant.json "$HA_DIR/homeassistant.json"
fi
