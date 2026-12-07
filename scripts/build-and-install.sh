#!/bin/sh
# Build and update Lumen on a TV that already opens Lumen from Home.
set -eu
script_dir=$(CDPATH= cd "$(dirname "$0")" && pwd)
cd "$script_dir/.."

fail() { printf '%s\n' "$*" >&2; exit 1; }
usage() { printf '%s\n' 'Usage: ./scripts/build-and-install.sh [device:port]'; }

case "${1:-}" in
  -h|--help) usage; exit 0 ;;
esac
[ "$#" -le 1 ] || { usage >&2; exit 1; }

. "$script_dir/adb-common.sh"
setup_adb "${1:-}"
"$script_dir/build.sh"
apk=out/lumen.apk
install_lumen "$apk"
printf 'Installed and verified: %s\n' "$apk"
