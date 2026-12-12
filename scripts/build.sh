#!/bin/sh
# Builds out/lumen.apk. No Gradle: just the Android SDK's own tools, so it builds in seconds.
# Needs Java 17 and the Android SDK (platform 34, build-tools 34):
#   macOS:  brew install openjdk@17 && brew install --cask android-commandlinetools
#           sdkmanager "platforms;android-34" "build-tools;34.0.0"
# Build approach borrowed from TV Detox (https://github.com/Ansub/tv-detox), MIT.
set -e
script_dir=$(CDPATH= cd "$(dirname "$0")" && pwd)
cd "$script_dir/.."

[ -n "$JAVA_HOME" ] || for j in /opt/homebrew/opt/openjdk@17 /usr/local/opt/openjdk@17 /usr/lib/jvm/java-17-openjdk-amd64; do [ -d "$j" ] && JAVA_HOME=$j && break; done
[ -n "$JAVA_HOME" ] && export PATH="$JAVA_HOME/bin:$PATH"
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$SDK" ]; then
  for d in /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    if [ -f "$d/platforms/android-34/android.jar" ] && [ -d "$d/build-tools/34.0.0" ]; then
      SDK=$d
      break
    fi
  done
fi
BT=$SDK/build-tools/34.0.0; JAR=$SDK/platforms/android-34/android.jar
[ -f "$JAR" ] && [ -d "$BT" ] || { echo "Android SDK not found. Set ANDROID_HOME, and install platforms;android-34 and build-tools;34.0.0." >&2; exit 1; }

# Always use the same key for local builds and Fire TV updates.
KS=${KEYSTORE:-$(git config --local --get lumen.keystore 2>/dev/null || true)}
if [ -z "$KS" ]; then
  legacy_key=$(git config --local --get fireframe.keystore 2>/dev/null || true)
  if [ -n "$legacy_key" ] && [ -f "$legacy_key" ]; then KS=$legacy_key
  else KS=key.jks; fi
fi
[ -f "$KS" ] || [ "$KS" = key.jks ] || { echo "Configured signing key was not found: $KS" >&2; exit 1; }
# The passphrase for any key other than the throwaway local one has to be given, not guessed: a
# release build signed with a wrong pass must fail loudly. key.jks is this clone's own dev key.
if [ -n "${KEYSTORE_PASS:-}" ]; then
  PASS=$KEYSTORE_PASS
elif [ "$(basename "$KS")" = key.jks ]; then
  PASS=fireframe
else
  echo "Export KEYSTORE_PASS: it is the passphrase for $KS." >&2
  exit 1
fi

rm -rf out
mkdir -p out/classes out/dex out/assets/wallpapers

# Package the registered wallpaper JPEGs. Users can drop input files in the same folder.
for asset in app/assets/*; do
  [ "$asset" = app/assets/wallpapers ] || cp -R "$asset" out/assets/
done
wallpaper_list=app/assets/wallpapers/list.tsv
tab=$(printf '\t')
while IFS="$tab" read -r key label || [ -n "$key" ]; do
  case "$key" in
    ''|custom|*[!a-z0-9-]*) echo "Invalid wallpaper key: $key" >&2; exit 1 ;;
  esac
  [ -n "$label" ] || { echo "Wallpaper has no label: $key" >&2; exit 1; }
  cp "app/assets/wallpapers/$key.jpg" out/assets/wallpapers/
done < "$wallpaper_list"
cp "$wallpaper_list" out/assets/wallpapers/

"$BT/aapt2" compile --dir app/res -o out/res.zip
"$BT/aapt2" link -o out/base.apk -I "$JAR" --manifest app/AndroidManifest.xml -A out/assets \
  --min-sdk-version 22 --target-sdk-version 34 out/res.zip
# shellcheck disable=SC2046 # one argument per source file, on purpose
javac -nowarn -Xlint:-options -encoding UTF-8 -source 1.8 -target 1.8 -bootclasspath "$JAR:$BT/core-lambda-stubs.jar" \
  -d out/classes $(find app/src -name "*.java")
# shellcheck disable=SC2046
"$BT/d8" --min-api 22 --release --lib "$JAR" --output out/dex $(find out/classes -name '*.class')
cp out/base.apk out/unsigned.apk; (cd out/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 out/unsigned.apk out/aligned.apk

# A signing key is made on first build. Keep key.jks: updates must be signed with the same key.
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass "$PASS" -keypass "$PASS" -alias lumen \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Lumen" >/dev/null 2>&1
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$PASS" --out out/lumen.apk out/aligned.apk
"$BT/apksigner" verify out/lumen.apk
echo "Built out/lumen.apk ($(du -k out/lumen.apk | cut -f1) KB)"
