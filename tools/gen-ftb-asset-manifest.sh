#!/bin/sh
# Lists every file under assets/<domain>/ of a CurseForge file, for the manifests Reflib Quests hands to Asset Mover.
# Asset Mover moves explicit paths only (no wildcards), so the list must be regenerated when the pinned file ids change.
# usage: tools/gen-ftb-asset-manifest.sh <slug-projectid> <fileId> <domain> <out.txt>
#   e.g. tools/gen-ftb-asset-manifest.sh ftb-quests-forge-289412 9456215 ftbquests reflibquests/src/main/resources/ftb-asset-manifests/ftbquests.txt
set -eu
slug="$1"; file="$2"; domain="$3"; out="$4"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
curl -fsSL -o "$tmp/m.jar" "https://curse.cleanroommc.com/curse/maven/$slug/$file/$slug-$file.jar"
unzip -Z1 "$tmp/m.jar" | grep "^assets/$domain/" | grep -v '/$' | LC_ALL=C sort > "$out"
echo "$(wc -l < "$out") paths -> $out"
