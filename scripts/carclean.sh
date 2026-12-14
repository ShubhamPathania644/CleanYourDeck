#!/usr/bin/env bash
# carclean.sh: set up and clean up an Android car head unit over ADB, the way Clean Your TV cleans up a TV.
#
#   ./carclean.sh install                # EVERYTHING: find the car screen on the hotspot, install,
#                                        # home screen, permissions, clean-up, speed-up. Options:
#                                        # --ip <car-ip>  --apk <file>  --yes  --no-clean  --quick
#
#   ./carclean.sh connect 192.168.1.50   # Wi-Fi ADB (or plug in USB and skip this)
#   ./carclean.sh analyse                # writes plan.txt. Nothing changes yet.
#   ./carclean.sh clean                  # disables what plan.txt lists and writes restore-<time>.sh
#   ./carclean.sh measure                # Maps cold-start time and free RAM (run before and after)
#   ./carclean.sh speedup                # compiles Maps + keyboard ahead of time, shortens animations
#   ./carclean.sh setup                  # CleanYourDeck as home screen + now-playing permission
#   ./carclean.sh restore restore-XXXX.sh
#
# Apps are DISABLED, never uninstalled: "pm enable <pkg>" brings any of them back.
set -euo pipefail

# Find adb and Java 17 even when they aren't on PATH (Homebrew installs).
if [ -z "${ADB:-}" ]; then
  if command -v adb >/dev/null 2>&1; then ADB=adb
  else for d in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" /opt/homebrew/share/android-commandlinetools /usr/local/share/android-commandlinetools "$HOME/Library/Android/sdk"; do
    [ -n "$d" ] && [ -x "$d/platform-tools/adb" ] && { ADB="$d/platform-tools/adb"; break; }; done
  fi
fi
ADB="${ADB:-adb}"
if [ -z "${JAVA_HOME:-}" ]; then
  for j in /opt/homebrew/opt/openjdk@17 /usr/local/opt/openjdk@17; do
    [ -d "$j/libexec/openjdk.jdk/Contents/Home" ] && { export JAVA_HOME="$j/libexec/openjdk.jdk/Contents/Home"; break; }; done
fi
PLAN="plan.txt"
ME="com.cleanyourdeck"

# Never touched: what keeps the head unit, Maps, YouTube, Bluetooth, radio, camera and USB working.
PROTECTED='^(android|com\.android\.(systemui|settings|phone|bluetooth|providers\..*|externalstorage|mtp|documentsui|packageinstaller|permissioncontroller|inputmethod\..*|shell|server\..*|networkstack.*|wifi.*|se|nfc|location.*|launcher.*|car.*|media.*|audio.*|vending)|com\.google\.android\.(gms|gsf|apps\.maps|youtube|tts|webview|ext\..*|packageinstaller|permissioncontroller|inputmethod\..*|gms\..*|modulemetadata|networkstack.*|documentsui|syncadapters\..*|partnersetup|setupwizard|configupdater|onetimeinitializer|backuptransport)|com\.cleanyourdeck|.*(bluetooth|\.bt(\.|$)|a2dp|avrcp|radio|tuner|\.fm|fmradio|dvr|canbus|\.can\.|mcu|carsetting|reverse|camera|backcar|steer|\.ime|inputmethod|keyboard|launcher|systemui|settings|usb|storage|update|ota).*)$'

# Disabled by default when found. Safe on a car screen: none of these are needed for driving.
BLOAT='
com.facebook.katana com.facebook.appmanager com.facebook.services com.facebook.system
com.netflix.mediaclient com.netflix.partner.activation
com.amazon.mShop.android.shopping com.amazon.kindle com.amazon.avod.thirdpartyclient
com.android.browser com.android.email com.android.calendar com.android.gallery3d com.android.music
com.android.soundrecorder com.android.deskclock com.android.calculator2 com.android.contacts.demo
com.android.dreams.basic com.android.dreams.phototable com.android.wallpaper.livepicker
com.android.printspooler com.android.bips com.android.egg com.android.quicksearchbox
com.android.htmlviewer com.android.bookmarkprovider
com.google.android.apps.docs com.google.android.apps.photos com.google.android.videos
com.google.android.apps.tachyon com.google.android.apps.magazines com.google.android.music
com.google.android.apps.wellbeing com.google.android.feedback com.google.android.apps.books
com.google.android.talk com.google.android.apps.subscriptions.red
com.google.android.apps.nbu.files com.google.android.keep
com.google.android.apps.youtube.kids com.google.android.play.games
com.google.android.printservice.recommendation com.google.android.gm com.google.android.calendar
com.google.android.apps.messaging com.google.android.apps.restore
com.microsoft.skydrive com.microsoft.office.officehubrow com.opera.browser com.UCMobile.intl
com.mxtech.videoplayer.ad com.estrongs.android.pop com.cleanmaster.mguard com.dsi.ant.server
com.spotify.music com.google.android.apps.youtube.music
'

die() { echo "error: $*" >&2; exit 1; }
need_device() {
  command -v "$ADB" >/dev/null || die "adb not found. On a Mac: brew install --cask android-platform-tools"
  [ "$("$ADB" get-state 2>/dev/null || true)" = "device" ] || die "no head unit connected. Turn on USB/Wi-Fi debugging in Developer options, then: $0 connect <ip>"
}
sh_() { "$ADB" shell "$@" | tr -d '\r'; }

cmd_connect() {
  [ $# -ge 1 ] || die "usage: $0 connect <head-unit-ip>[:port]"
  local target="$1"; [[ "$target" == *:* ]] || target="$target:5555"
  "$ADB" connect "$target"
  echo "If the head unit asks \"Allow USB debugging?\", tap Always allow, then run: $0 analyse"
}

cmd_analyse() {
  need_device
  echo "Head unit: $(sh_ getprop ro.product.manufacturer) $(sh_ getprop ro.product.model), Android $(sh_ getprop ro.build.version.release)"
  local enabled third
  enabled="$(sh_ pm list packages -e | sed 's/^package://' | sort)"
  third="$(sh_ pm list packages -3 -e | sed 's/^package://' | sort)"
  {
    echo "# CleanYourDeck plan. Delete or add '#' in front of a line to keep that app."
    echo "# Then run: $0 clean"
    echo
    echo "# Known bloat found on this head unit (disabled by default):"
    for p in $BLOAT; do
      if grep -qxF -- "$p" <<<"$enabled" && ! grep -Eq "$PROTECTED" <<<"$p"; then echo "$p"; fi
    done
    echo
    echo "# Other apps you installed or that came with the unit. Review them; remove '#' to disable."
    while read -r p; do
      [ -z "$p" ] && continue
      grep -Eq "$PROTECTED" <<<"$p" && continue
      grep -qwF -- "$p" <<<"$BLOAT" && continue
      echo "#$p"
    done <<<"$third"
  } > "$PLAN"
  local n; n=$(grep -cv '^\(#\|$\)' "$PLAN" || true)
  echo "Wrote $PLAN: $n apps will be disabled. Nothing changed yet."
  echo "Edit it if you like, then run: $0 clean"
}

cmd_clean() {
  need_device
  [ -f "$PLAN" ] || die "run '$0 analyse' first"
  local restore; restore="restore-$(date +%Y%m%d-%H%M%S).sh"
  { echo "#!/usr/bin/env bash"; echo "# Re-enables everything CleanYourDeck disabled. Run with a connected head unit."; } > "$restore"
  chmod +x "$restore"
  local ok=0 fail=0
  while read -r p; do
    p="${p%%#*}"; p="$(echo "$p" | tr -d '[:space:]')"
    [ -z "$p" ] && continue
    if grep -Eq "$PROTECTED" <<<"$p"; then echo "  skip  $p (protected)"; continue; fi
    if sh_ pm disable-user --user 0 "$p" | grep -q "disabled"; then
      echo "  off   $p"; echo "${ADB} shell pm enable $p" >> "$restore"; ok=$((ok+1))
    else
      echo "  fail  $p"; fail=$((fail+1))
    fi
  done < "$PLAN"
  echo "Disabled $ok apps ($fail could not be). Undo any time with: $0 restore $restore"
}

cmd_restore() {
  need_device
  [ $# -ge 1 ] && [ -f "$1" ] || die "usage: $0 restore restore-XXXX.sh"
  bash "$1"
  echo "Restored."
}

keyboard_pkg() { sh_ settings get secure default_input_method | cut -d/ -f1; }
maps_activity() { sh_ cmd package resolve-activity --brief com.google.android.apps.maps | tail -1; }

cmd_speedup() {
  need_device
  local kb; kb="$(keyboard_pkg)"
  # Head units lose power with the ignition, so Android's overnight "idle + charging" compile
  # job almost never runs on them. Apps then stay in slow interpreted/JIT mode forever.
  echo "Compiling Google Maps ahead of time (about a minute)..."
  sh_ cmd package compile -m speed -f com.google.android.apps.maps || echo "  (not supported on this Android version)"
  if [ -n "$kb" ] && [ "$kb" != "null" ]; then
    echo "Compiling the keyboard ($kb) ahead of time..."
    sh_ cmd package compile -m speed -f "$kb" || true
  fi
  sh_ cmd package compile -m speed -f "$ME" >/dev/null 2>&1 || true
  echo "Running the compile job Android skipped for every other app (can take 5-15 min, keep the unit on)..."
  sh_ cmd package bg-dexopt-job >/dev/null 2>&1 || echo "  (not supported on this Android version)"
  echo "Shortening animations to 0.5x..."
  sh_ settings put global window_animation_scale 0.5
  sh_ settings put global transition_animation_scale 0.5
  sh_ settings put global animator_duration_scale 0.5
  echo "Keeping Maps and the keyboard out of battery optimisation so they are not killed in the background..."
  sh_ cmd deviceidle whitelist +com.google.android.apps.maps >/dev/null 2>&1 || true
  [ -n "$kb" ] && sh_ cmd deviceidle whitelist +"$kb" >/dev/null 2>&1 || true
  echo "Done. Run '$0 measure' again to compare."
  echo "In Maps also: download your city (Profile > Offline maps), and turn off Satellite and 3D in Layers."
}

# Cold-start time of Maps (forced closed, then opened) plus RAM and keyboard info. Run before and after.
cmd_measure() {
  need_device
  local act total i sum=0 n=3
  act="$(maps_activity)"
  [[ "$act" == */* ]] || die "Google Maps is not installed"
  echo "Device RAM: $(sh_ cat /proc/meminfo | awk '/MemTotal/{printf "%.1f GB", $2/1048576}'), free now: $(sh_ cat /proc/meminfo | awk '/MemAvailable/{printf "%.0f MB", $2/1024}')"
  echo "Keyboard: $(keyboard_pkg)"
  echo "Maps compile state: $(sh_ dumpsys package dexopt 2>/dev/null | grep -A3 'com.google.android.apps.maps' | grep -o 'status=[a-z-]*' | head -1)"
  for i in $(seq 1 $n); do
    sh_ am force-stop com.google.android.apps.maps
    sleep 2
    total="$(sh_ am start -W -n "$act" | awk -F': ' '/TotalTime/{print $2}')"
    echo "  Maps cold start #$i: ${total:-?} ms"
    sum=$((sum + ${total:-0}))
    sleep 4
  done
  echo "Average Maps cold start: $((sum / n)) ms"
  sh_ input keyevent KEYCODE_HOME
}

cmd_setup() {
  need_device
  sh_ pm list packages | grep -q "package:$ME$" || die "install the app first: adb install app-release.apk"
  echo "Allowing the home screen to show what Bluetooth/Spotify/YouTube are playing..."
  sh_ cmd notification allow_listener "$ME/$ME.MediaListenerService" || echo "  Enable it by hand: Settings > Notification access > CleanYourDeck"
  sh_ pm grant "$ME" android.permission.READ_EXTERNAL_STORAGE 2>/dev/null || true
  sh_ pm grant "$ME" android.permission.READ_MEDIA_AUDIO 2>/dev/null || true
  sh_ pm grant "$ME" android.permission.BLUETOOTH_CONNECT 2>/dev/null || true
  echo "Making CleanYourDeck the home screen..."
  sh_ cmd package set-home-activity "$ME/.MainActivity" || echo "  Press the Home button and choose CleanYourDeck > Always"
  sh_ input keyevent KEYCODE_HOME
  echo "Done."
}

# ---------------------------------------------------------------------------
# install: everything in one go, from a laptop on the same hotspot as the car.
# ---------------------------------------------------------------------------

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APK_DEFAULT="$HERE/../app/build/outputs/apk/release/app-release.apk"

say()  { printf '\n\033[1m%s\033[0m\n' "$*"; }
ok()   { printf '  \033[32m✓\033[0m %s\n' "$*"; }
warn() { printf '  \033[33m!\033[0m %s\n' "$*"; }

# IPv4 addresses of this laptop (the hotspot network is one of them).
local_ips() {
  if command -v ipconfig >/dev/null 2>&1 && [ "$(uname)" = Darwin ]; then
    for i in $(ifconfig -l); do ipconfig getifaddr "$i" 2>/dev/null || true; done
  else
    hostname -I 2>/dev/null | tr ' ' '\n'
  fi | grep -E '^(10|172|192)\.' | sort -u
}

# Finds an Android device listening for ADB (port 5555) on the laptop's networks.
discover() {
  # 1) Android 11+ "Wireless debugging" announces itself over mDNS.
  local svc
  svc="$("$ADB" mdns services 2>/dev/null | awk '/_adb-tls-connect|_adb\._tcp/ {print $NF}' | head -1)" || true
  if [ -n "$svc" ]; then echo "$svc"; return; fi
  # 2) Classic network ADB on port 5555: scan each local /24 in parallel (~2 s).
  local ip prefix nc_opts="-z -w 1"
  [ "$(uname)" = Darwin ] && nc_opts="-z -G 1 -w 1"
  for ip in $(local_ips); do
    prefix="${ip%.*}"
    seq 1 254 | xargs -P 64 -I{} sh -c "nc $nc_opts $prefix.{} 5555 >/dev/null 2>&1 && echo $prefix.{}:5555" 2>/dev/null | head -1 || true
  done | head -1 || true
}

# Android 11+ "Wireless debugging" needs a one-time pairing code shown on the car screen.
pair_if_needed() {
  local pairing code
  pairing="$("$ADB" mdns services 2>/dev/null | awk '/_adb-tls-pairing/ {print $NF}' | head -1)" || true
  [ -n "$pairing" ] || return 1
  warn "The car screen uses Wireless debugging. On it, tap \"Pair device with pairing code\"."
  read -r -p "  Type the 6-digit code shown on the car screen: " code || return 1
  "$ADB" pair "$pairing" "$code" | sed 's/^/  /'
  sleep 2
}

connect_car() {
  local target="${1:-}"
  # Already connected (USB or earlier Wi-Fi)? Use that.
  local existing
  existing="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}' | head -1)"
  if [ -z "$target" ] && [ -n "$existing" ]; then export ANDROID_SERIAL="$existing"; ok "Using connected device $existing"; return; fi

  if [ -z "$target" ]; then
    echo "  Looking for the car screen on this network..."
    target="$(discover)" || true
    if [ -z "$target" ] && pair_if_needed; then target="$(discover)" || true; fi
    [ -n "$target" ] || die "No car screen found. Check that:
     - the laptop and the car screen are both on the phone's hotspot,
     - USB/ADB debugging is ON in the car screen's Developer options
       (on Android 11+: Developer options > Wireless debugging),
     - then run again, or give the IP yourself: $0 install --ip <car-screen-ip>"
  fi
  [[ "$target" == *:* ]] || target="$target:5555"
  "$ADB" connect "$target" >/dev/null 2>&1 || true
  export ANDROID_SERIAL="$target"

  # First time only: the car screen asks "Allow debugging from this computer?"
  local state i
  for i in $(seq 1 60); do
    state="$("$ADB" get-state 2>&1 || true)"
    case "$state" in
      *device*) ok "Connected to $target"; return ;;
      *unauthorized*) [ "$i" = 1 ] && warn "On the car screen: tick \"Always allow\" and tap Allow." ;;
      *) "$ADB" connect "$target" >/dev/null 2>&1 || true ;;
    esac
    sleep 1
  done
  die "The car screen did not allow the connection. Tap Allow on it and run again."
}

find_apk() {
  local apk="${1:-$APK_DEFAULT}"
  if [ ! -f "$apk" ] && [ -x "$HERE/../gradlew" ]; then
    echo "  Building the app (first time takes a few minutes)..." >&2
    (cd "$HERE/.." && ./gradlew -q assembleRelease) || die "Build failed. See the Gradle output above."
  fi
  [ -f "$apk" ] || die "App not built yet. Build it once (see README > Build), or pass --apk <file>."
  echo "$apk"
}

cmd_install() {
  local ip="" apk="" yes=0 clean=1 quick=0
  while [ $# -gt 0 ]; do
    case "$1" in
      --ip) ip="$2"; shift ;;
      --apk) apk="$2"; shift ;;
      -y|--yes) yes=1 ;;
      --no-clean) clean=0 ;;
      --quick) quick=1 ;;
      *) die "unknown option $1 (use --ip, --apk, --yes, --no-clean, --quick)" ;;
    esac
    shift
  done
  command -v "$ADB" >/dev/null || die "adb not found. On a Mac: brew install --cask android-platform-tools"

  say "1/6  Connecting to the car screen"
  connect_car "$ip"
  local model android ram_gb
  model="$(sh_ getprop ro.product.manufacturer) $(sh_ getprop ro.product.model)"
  android="$(sh_ getprop ro.build.version.release)"
  ram_gb="$(sh_ cat /proc/meminfo | awk '/MemTotal/{printf "%.1f", $2/1048576}')"
  ok "$model, Android $android, ${ram_gb} GB RAM"
  sh_ pm path com.google.android.apps.maps | grep -q package: \
    || warn "Google Maps is not installed: the Map tile needs it. Install it from the Play Store on the car screen."

  say "2/6  Installing CleanYourDeck"
  local file; file="$(find_apk "$apk" | tail -1)"
  # -r: replace an older copy   -g: grant every permission it asks for (location, music, Bluetooth...)
  "$ADB" install -r -g "$file" | tail -1
  ok "Installed"

  say "3/6  Making it the home screen"
  cmd_setup >/dev/null
  ok "Home screen, now-playing and permissions set"

  if [ "$clean" = 1 ]; then
    say "4/6  Removing clutter"
    cmd_analyse | sed 's/^/  /'
    local n; n=$(grep -cv '^\(#\|$\)' "$PLAN" || true)
    if [ "$n" -gt 0 ]; then
      grep -v '^\(#\|$\)' "$PLAN" | sed 's/^/    - /'
      local go=y
      if [ "$yes" = 0 ]; then read -r -p "  Disable these $n apps? They can be restored any time. [Y/n] " go || go=n; fi
      case "${go:-y}" in [Nn]*) warn "Skipped clean-up" ;; *) cmd_clean | tail -1 | sed 's/^/  /' ;; esac
    else
      ok "Nothing to remove"
    fi
  else
    say "4/6  Clean-up skipped (--no-clean)"
  fi

  say "5/6  Speeding things up"
  if [ "$quick" = 1 ]; then
    sh_ cmd package compile -m speed -f "$ME" >/dev/null 2>&1 || true
    ok "Quick mode: compiled CleanYourDeck only"
  else
    cmd_speedup | sed 's/^/  /'
  fi

  say "6/6  Starting CleanYourDeck"
  sh_ am start -n "$ME/.MainActivity" >/dev/null
  ok "Done. The car screen now shows CleanYourDeck."
  echo
  echo "  On the car screen, the first time you open Map: accept Google's navigation terms (Google requires this once)."
  echo "  To undo the clean-up later: $0 restore $(ls -t restore-*.sh 2>/dev/null | head -1)"
}

case "${1:-}" in
  install|connect|analyse|analyze|clean|restore|speedup|setup|measure)
    c="$1"; shift; [ "$c" = analyze ] && c=analyse; "cmd_$c" "$@" ;;
  *) sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//' ; exit 1 ;;
esac
