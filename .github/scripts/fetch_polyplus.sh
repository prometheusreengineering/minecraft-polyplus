#!/usr/bin/env bash
# Downloads the latest PolyPlus release from Modrinth into $1 (lib/ in CI): each Minecraft version's build into
# $1/builds, for MixinTargetsTest, and the 1.21.11 one again as $1/polyplus.mock.jar, which the build compiles against.
# Every file is checked against Modrinth's sha512. In a GitHub Actions step, writes version=<version number> to the
# step's outputs and a line to its summary.
set -euo pipefail
# jq ends its lines with \r\n on Windows.
jq() { command jq "$@" | tr -d '\r'; }

dir="$1"
mock="1.21.11"
api="https://api.modrinth.com/v2/project/polyplus/version"
agent="prometheusreengineering/minecraft-polyplus (CI)"

versions="$(curl -fsSL --retry 3 -A "$agent" "$api")"
version="$(jq -r '[.[] | select(.version_type == "release")] | sort_by(.date_published) | last | .version_number' <<<"$versions")"
[ -n "$version" ] && [ "$version" != null ] || { echo "::error::No PolyPlus release on Modrinth."; exit 1; }

mkdir -p "$dir/builds"
rm -f "$dir"/builds/*.jar
# Modrinth sometimes lists a build twice: one file per name.
files="$(jq -c --arg v "$version" '[.[] | select(.version_number == $v) | .files[] | select(.primary)] | unique_by(.filename) | .[]
  | {url, filename, sha512: .hashes.sha512}' <<<"$versions")"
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
if [ -n "${GITHUB_OUTPUT:-}" ]; then echo "version=$version" >> "$GITHUB_OUTPUT"; fi
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then echo "PolyPlus $version ($count builds)" >> "$GITHUB_STEP_SUMMARY"; fi
