#!/bin/sh
# Lumen: a clean home screen for Amazon Fire TV, installed over Wi-Fi with adb.
#
#   ./scripts/lumen.sh install   <tv-ip>             build, install, take over the Home button, open it
#   ./scripts/lumen.sh debloat   <tv-ip> [--dry-run] turn off Amazon ads, tracking and junk ("safe" in debloat.txt)
#   ./scripts/lumen.sh debloat   <tv-ip> --also alexa,primevideo   also these groups from debloat.txt (or --all)
#   ./scripts/lumen.sh wallpaper <tv-ip> photo.jpg   use your own photo
#   ./scripts/lumen.sh undo      <tv-ip> [--uninstall] turn everything back on (and remove Lumen)
#   ./scripts/lumen.sh memory    <tv-ip>             free memory right now
#
# Nothing is ever deleted from the TV. Apps are disabled, and undo turns them back on.
set -e
script_dir=$(CDPATH= cd "$(dirname "$0")" && pwd)
cd "$script_dir/.."

CMD=$1; IP=$2
[ -n "$CMD" ] && [ -n "$IP" ] || { sed -n '3,9p' "$script_dir/lumen.sh" | sed 's/^# \{0,1\}//'; exit 1; }
case "$IP" in *:*|emulator-*) ;; *) IP=$IP:5555 ;; esac

PKG=com.lumen.home
SVC=$PKG/$PKG.HomeService
LOG=disabled.txt # what debloat turned off, so undo can turn it back on (also kept on the TV)
TVLOG=/data/local/tmp/lumen-disabled.txt
OLD_TVLOG=/data/local/tmp/fireframe-disabled.txt

ADB=$(command -v adb || true)
for a in /opt/homebrew/share/android-commandlinetools/platform-tools/adb "$HOME/Library/Android/sdk/platform-tools/adb"; do
  [ -n "$ADB" ] || { [ -x "$a" ] && ADB=$a; }
done
[ -n "$ADB" ] || { echo "adb not found. macOS: brew install --cask android-platform-tools" >&2; exit 1; }
tv() { "$ADB" -s "$IP" shell "$@" </dev/null | tr -d '\r'; } # </dev/null: adb would eat read loops

connect() {
  "$ADB" connect "$IP" >/dev/null 2>&1 || true
  state=$("$ADB" -s "$IP" get-state 2>/dev/null || true)
  if [ "$state" != device ]; then
    echo "Look at the TV: choose \"Always allow from this computer\" and press OK."
    i=0
    while [ "$state" != device ] && [ $i -lt 45 ]; do
      sleep 2; i=$((i + 1))
      "$ADB" connect "$IP" >/dev/null 2>&1 || true
      state=$("$ADB" -s "$IP" get-state 2>/dev/null || true)
    done
  fi
  [ "$state" = device ] || { echo "Couldn't connect to $IP. Is ADB debugging on? (Settings > My Fire TV > Developer Options)" >&2; exit 1; }
  os=$(tv getprop ro.build.version.name)
  case "$os" in "Fire OS"*) ;; *) os="Android $(tv getprop ro.build.version.release)" ;; esac
  echo "Connected to $(tv getprop ro.product.model), $os"
}

memory() {
  tv cat /proc/meminfo | awk '/MemTotal/{t=$2} /MemAvailable/{a=$2} END{printf "Free memory: %d MB of %d MB\n", a/1024, t/1024}'
}

# Turn on Lumen's Home button service without disturbing other enabled accessibility services:
# append it if it's missing, leave the list alone if it's already there. Safe to run again.
home_on() {
  cur=$(tv settings get secure enabled_accessibility_services)
  if echo "$cur" | tr ':' '\n' | grep -q -x -e "$SVC" -e "$PKG/.HomeService"; then
    :
  elif [ -z "$cur" ] || [ "$cur" = null ]; then
    tv settings put secure enabled_accessibility_services "$SVC"
  else
    tv settings put secure enabled_accessibility_services "$cur:$SVC"
  fi
  tv settings put secure accessibility_enabled 1
}

home_off() {
  cur=$(tv settings get secure enabled_accessibility_services)
  rest=$(echo "$cur" | tr ':' '\n' | grep -v -x "$SVC" | grep -v -x null | paste -sd: - || true)
  if [ -n "$rest" ]; then tv settings put secure enabled_accessibility_services "$rest"
  else tv settings delete secure enabled_accessibility_services >/dev/null; fi
}

case "$CMD" in
install)
  connect
  [ -f out/lumen.apk ] || ./scripts/build.sh
  "$ADB" -s "$IP" install -r out/lumen.apk
  if tv pm list packages com.fireframe.home | grep -q '^package:com.fireframe.home'; then
    tv pm disable-user --user 0 com.fireframe.home >/dev/null
  fi
  home_on
  if [ "$(tv getprop ro.build.version.sdk)" -ge 26 ]; then
    # Lets Lumen turn its Home button service back on by itself if it gets switched off.
    tv pm grant $PKG android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 ||
      echo "Note: couldn't grant WRITE_SECURE_SETTINGS, so Lumen won't re-enable its Home button service by itself."
    tv appops set $PKG REQUEST_INSTALL_PACKAGES allow # so "Update" in Lumen's settings can install updates
  else
    # Fire OS 6 never starts HomeService, so Lumen watches for Home itself: see HomeWatcher.
    tv pm grant $PKG android.permission.READ_LOGS
    tv appops set $PKG SYSTEM_ALERT_WINDOW allow
    tv am force-stop $PKG # READ_LOGS takes effect on the next start
  fi
  tv am start -n $PKG/.MainActivity >/dev/null 2>&1
  echo "Lumen is on the TV. Press Home on the remote to check it comes back."
  ;;

debloat)
  connect
  groups=" safe "; dry=""
  shift 2
  while [ $# -gt 0 ]; do
    case "$1" in
      --dry-run) dry=1 ;;
      --all) groups=" $(grep -v '^[[:space:]]*#' debloat.txt | awk 'NF{print $1}' | sort -u | tr '\n' ' ') " ;;
      --also) groups="$groups$(echo "$2" | tr ',' ' ') "; shift ;;
    esac
    shift
  done
  memory
  grep -v '^[[:space:]]*#' debloat.txt | while read -r group pkg note; do
    [ -n "$pkg" ] || continue
    case "$groups" in *" $group "*) ;; *) continue ;; esac
    tv pm list packages -e "$pkg" | grep -q -x "package:$pkg" || continue # missing or already off
    note=$(echo "$note" | sed 's/^# *//')
    if [ -n "$dry" ]; then echo "would turn off  $pkg  ($note)"; continue; fi
    tv "echo $pkg >> $TVLOG" # saved on the TV first, so undo works from any computer
    if tv pm disable-user --user 0 "$pkg" 2>&1 | grep -q "new state: disabled"; then
      echo "$pkg" >> "$LOG"; echo "turned off  $pkg  ($note)"
    else
      echo "Fire OS refused  $pkg"
    fi
  done
  if [ -z "$dry" ]; then
    # Snappier: animations at half length.
    for k in window_animation_scale transition_animation_scale animator_duration_scale; do tv settings put global $k 0.5; done
    echo "Animations set to 0.5x."
    sleep 15 # Android saves package changes a few seconds later; restarting before then can undo them
    memory
    echo "Restart the TV (Settings > My Fire TV > Restart) to free the memory those apps held."
  fi
  ;;

wallpaper)
  [ -f "$3" ] || { echo "usage: ./scripts/lumen.sh wallpaper <tv-ip> photo.jpg" >&2; exit 1; }
  connect
  tmp=$(mktemp -d)/wallpaper.jpg
  # Fire TV draws at 1920x1080: scale big photos down so they load fast and use little memory.
  if command -v magick >/dev/null; then magick "$3" -resize '1920x1080^' -quality 85 "$tmp"
  elif command -v sips >/dev/null; then cp "$3" "$tmp"; sips -Z 1920 "$tmp" >/dev/null
  else cp "$3" "$tmp"; fi
  # Since Android 11 adb can't write into the app's folder, so the app copies the photo in from here.
  TVTMP=/data/local/tmp/lumen-wallpaper.jpg
  "$ADB" -s "$IP" push "$tmp" $TVTMP >/dev/null
  tv chmod 644 $TVTMP
  tv am start -W -n $PKG/.MainActivity --es from $TVTMP --es wallpaper custom >/dev/null 2>&1
  sleep 1 # -W doesn't wait when the app is already in front
  tv rm -f $TVTMP
  echo "Wallpaper set. The picture button on Lumen switches between it and the built-in ones."
  ;;

undo)
  connect
  list=$( { [ -f "$LOG" ] && cat "$LOG"; tv cat $TVLOG 2>/dev/null; tv cat $OLD_TVLOG 2>/dev/null; } | sort -u)
  if [ -n "$list" ]; then
    for pkg in $list; do tv pm enable "$pkg" >/dev/null && echo "turned on  $pkg"; done
    rm -f "$LOG"; tv rm -f $TVLOG $OLD_TVLOG
  else
    echo "No record of what was turned off, so turning on everything in debloat.txt."
    grep -v '^[[:space:]]*#' debloat.txt | while read -r tier pkg note; do
      [ -n "$pkg" ] && tv pm enable "$pkg" >/dev/null 2>&1 && echo "turned on  $pkg" || true
    done
  fi
  for k in window_animation_scale transition_animation_scale animator_duration_scale; do tv settings put global $k 1; done
  home_off
  # Otherwise Lumen would turn its Home button service back on the next time it opens.
  tv pm revoke $PKG android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
  # install also allowed these two appops (updates, and the overlay on Fire OS 6). Clear them, so
  # nothing of Lumen's stays allowed on the TV after undo.
  tv appops set $PKG REQUEST_INSTALL_PACKAGES default >/dev/null 2>&1 || true
  tv appops set $PKG SYSTEM_ALERT_WINDOW default >/dev/null 2>&1 || true
  if [ "$(tv getprop ro.build.version.sdk)" -lt 26 ]; then
    tv pm revoke $PKG android.permission.READ_LOGS >/dev/null 2>&1
    tv am force-stop $PKG >/dev/null 2>&1
  fi
  echo "Home button goes to Amazon's home screen again."
  if [ "$3" = --uninstall ]; then "$ADB" -s "$IP" uninstall $PKG >/dev/null && echo "Lumen removed."; fi
  ;;

memory) connect; memory ;;

*) sed -n '3,9p' "$script_dir/lumen.sh" | sed 's/^# \{0,1\}//'; exit 1 ;;
esac
