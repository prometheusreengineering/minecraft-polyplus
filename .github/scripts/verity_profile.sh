#!/usr/bin/env bash
# Writes the Verity profile a CI job runs: verity.json with PolyPlus pinned to $1, and the Prometheus loader pointed at
# this checkout's jars. Run from the repository root, with target/ (the patch) and loader/ (stage 0, the core and
# patches.json, from the build job) already downloaded.
#
# The game only gets stage 0 (verity.json's mods); the core and the patch come from the paths below, as
# -Dprometheus.core.path and -Dprometheus.patch.minecraft-polyplus.path, and the core reads patches.json from the
# prometheus folder's cache, offline, so a run never asks GitHub for anything. Until prometheus-minecraft's
# patches.json lists this patch (only after its first release, since installed cores read it live), the cached copy
# gets .github/verity/patch.json added, the entry it will have.
#
# Each game gets its own prometheus folder: ./prometheus is copied to .prometheus in its game directory (the profile's
# files), and -Dprometheus.folder names it relative to the game's working directory. Verity runs several games at once
# on a runner, and with one shared folder a game's saves overwrite another's between its save and check.
#
# With jacoco/jacocoagent.jar present (the verity job downloads it), every game also runs with the JaCoCo agent,
# measuring the patch's classes into coverage/game.exec; verity/Coverage writes it before Verity stops the game. The
# game's class loaders change the patch's bytecode, so the agent keeps the classes as each game ran them in
# coverage/classes: the data only matches those (game_coverage.py, from prometheusreengineering/.github).
set -euo pipefail

polyplus="$1"
# a path Java on Windows reads too (D:/a/..., not /d/a/...)
root="$(cygpath -m "$PWD" 2>/dev/null || pwd)"
patch="$(ls target/prometheus-*-polyplus.jar)"
# not ./prometheus, a relative folder the patches move their files out of
folder=".prometheus"

# PolyPlus, OneConfig and polycompose need fabric-language-kotlin, which has no Ornithe file on Modrinth, so Verity
# finds none for the 1.8.9 target. Its Fabric jar runs on any version (OneClient installs it there too): verity.json
# adds it to Ornithe targets from deps/.
mkdir -p deps
flk="$(curl -fsSL --retry 3 -A "prometheusreengineering/minecraft-polyplus (CI)" \
  'https://api.modrinth.com/v2/project/fabric-language-kotlin/version?loaders=%5B%22fabric%22%5D' \
  | jq -c '[.[] | select(.version_type == "release")] | first | .files[] | select(.primary) | {url, sha512: .hashes.sha512}')"
curl -fsSL --retry 3 "$(jq -r .url <<<"$flk")" -o deps/fabric-language-kotlin.jar
echo "$(jq -r .sha512 <<<"$flk")  deps/fabric-language-kotlin.jar" | sha512sum -c - > /dev/null

# 1.8.9's authlib has Mojang's session server built in, with no property to move it, so PolyPlus's join would go to
# Mojang and it would never sign in to the fake. .github/join-agent rewrites that URL to minecraft.api.session.host as
# authlib loads; verity.json adds it to Ornithe targets. The runner's own JDK builds it.
rm -rf deps/join-agent && mkdir -p deps/join-agent
javac --release 8 -Xlint:-options -d deps/join-agent .github/join-agent/JoinAgent.java
printf 'Premain-Class: JoinAgent\n' > deps/join-agent.mf
jar cfm deps/join-agent.jar deps/join-agent.mf -C deps/join-agent .

mkdir -p prometheus/cache
jq --slurpfile entry .github/verity/patch.json \
  'if any(.[]; .repositoryName == $entry[0].repositoryName) then . else . + $entry end' \
  loader/patches.json > prometheus/cache/patches.json

agent=""
if [ -f jacoco/jacocoagent.jar ]; then
  mkdir -p coverage
  # inclnolocationclasses: the game's class loaders define the patch's classes without a code source
  agent="-javaagent:$root/jacoco/jacocoagent.jar=destfile=$root/coverage/game.exec,append=true,classdumpdir=$root/coverage/classes,inclnolocationclasses=true,includes=ing.prometheusreengineer.minecraft.polyplus.*,excludes=ing.prometheusreengineer.minecraft.polyplus.shadow.*"
fi

jq --arg v "$polyplus" \
   --arg folder "$folder" \
   --arg prepared "$root/prometheus" \
   --arg core "$root/loader/prometheus-core.jar" \
   --arg patch "$root/$patch" \
   --arg agent "$agent" \
   '(.mods[] | select(.modrinth == "polyplus")).version = $v
    | .jvm.args += [
        "-Dprometheus.folder=" + $folder,
        "-Dprometheus.offline=true",
        "-Dprometheus.core.path=" + $core,
        "-Dprometheus.patch.minecraft-polyplus.path=" + $patch
      ] + (if $agent == "" then [] else [$agent] end)
    | .files = [{from: $prepared, to: $folder}] + (.files // [])' verity.json > profile.json
mv profile.json verity.json
