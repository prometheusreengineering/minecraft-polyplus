#!/usr/bin/env bash
# Downloads the latest PolyPlus release from Modrinth into $1 (lib/ in CI): each Minecraft version's build into
# $1/builds, for MixinTargetsTest, and the 1.21.11 one again as $1/polyplus.mock.jar, which the build compiles against.
# Every file is checked against Modrinth's sha512. In a GitHub Actions step, writes version=<release, like 2.8.0> and
# builds=<JSON list of its Modrinth versions, for verity_profile.sh> to the step's outputs and a line to its summary.
#
# A release is one Modrinth version per build, numbered <release>+<Minecraft>-<loader> (2.8.0+1.21.11-fabric). Up to
# 2.7.12 every build had the release's own number (v2.7.12). So the release is the number without a leading v and
# without what follows the +.
set -euo pipefail
# jq ends its lines with \r\n on Windows.
jq() { command jq "$@" | tr -d '\r'; }

dir="$1"
mock="1.21.11"
api="https://api.modrinth.com/v2/project/polyplus/version"
agent="prometheusreengineering/minecraft-polyplus (CI)"

versions="$(curl -fsSL --retry 3 -A "$agent" "$api")"
releases="$(jq -c '[.[] | select(.version_type == "release") | .release = (.version_number | ltrimstr("v") | split("+")[0])]
  | sort_by(.date_published)' <<<"$versions")"
version="$(jq -r 'last | .release' <<<"$releases")"
[ -n "$version" ] && [ "$version" != null ] || { echo "::error::No PolyPlus release on Modrinth."; exit 1; }

mkdir -p "$dir/builds"
rm -f "$dir"/builds/*.jar
# Modrinth sometimes lists a build twice: one file per name.
files="$(jq -c --arg v "$version" '[.[] | select(.release == $v) | .files[] | select(.primary)] | unique_by(.filename) | .[]
  | {url, filename, sha512: .hashes.sha512}' <<<"$releases")"
# Newest first, so a build listed twice resolves to its latest upload.
builds="$(jq -c --arg v "$version" '[.[] | select(.release == $v) | {id, minecraft: .game_versions, loaders}] | reverse' <<<"$releases")"
count=0
while IFS= read -r file; do
  [ -n "$file" ] || continue
  name="$(jq -r .filename <<<"$file")"
  curl -fsSL --retry 3 -A "$agent" "$(jq -r .url <<<"$file")" -o "$dir/builds/$name"
  echo "$(jq -r .sha512 <<<"$file")  $dir/builds/$name" | sha512sum -c - > /dev/null
  count=$((count + 1))
done <<<"$files"

mock_jar="$(ls "$dir"/builds/*"+$mock.jar" 2>/dev/null | head -1 || true)"
[ -n "$mock_jar" ] || { echo "::error::PolyPlus $version has no $mock build."; exit 1; }
cp "$mock_jar" "$dir/polyplus.mock.jar"

echo "PolyPlus $version: $count builds, compiled against $(basename "$mock_jar")"
if [ -n "${GITHUB_OUTPUT:-}" ]; then { echo "version=$version"; echo "builds=$builds"; } >> "$GITHUB_OUTPUT"; fi
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then echo "PolyPlus $version ($count builds)" >> "$GITHUB_STEP_SUMMARY"; fi
