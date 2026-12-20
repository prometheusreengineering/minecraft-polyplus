#!/usr/bin/env python3
"""Downloads what the OneClient launcher installs on each version it ships, for Verity to start the games with.

OneClient (Polyfrost's launcher, github.com/Polyfrost/OneLauncher) reads its stable bundle catalog,
https://data-v2.polyfrost.org/oneclient/bundles/stable/metadata.json, which lists .mrpack bundles for each
(Minecraft version, loader). A new instance takes every bundle whose manifest is `enabled` (the SkyBlock one is
opt-in), and from each every file that is `enabled`, whatever its `env` says; the bundles' overrides are merged into
the game folder. PolyPlus, OneConfig, PolyCompose, LibJF, Hotwire and the rest all come from there. Checked against
OneLauncher's bundles module and an installed 26.4.1 instance: its 127 jars are exactly those files.

    oneclient_mods.py <out> [--only <mc-version>,...]

writes, for each version, <out>/<mc>-<loader>/mods/ (the jars), <out>/<mc>-<loader>/game/ (everything else: resource
packs, shaders and the merged overrides, copied into the game folder) and <out>/oneclient.json, which
verity_profile.sh merges into verity.json:

    {"versions": [{"minecraft": "26.4.1", "loader": "fabric", "loaderVersion": "0.20.1", "dir": "26.4.1-fabric"}, ...]}

PolyPlus itself is left out: the profile adds the release the build checked, as the launcher would once it updates.
Every file is checked against the hash its bundle gives, and one already there with that hash is kept, so a restored
cache only downloads what changed. Standard library only.
"""
import concurrent.futures
import hashlib
import json
import os
import shutil
import sys
import urllib.request
import zipfile

BASE = "https://data-v2.polyfrost.org"
CATALOG = BASE + "/oneclient/bundles/stable/metadata.json"
AGENT = "prometheusreengineering/minecraft-polyplus (CI)"
POLYPLUS = "Iw9mZi4a"  # PolyPlus's Modrinth project id, in its files' download URLs
FABRIC_DEPENDENCIES = "config/fabric_loader_dependencies.json"
DEPENDENCY_KINDS = ("depends", "recommends", "suggests", "conflicts", "breaks")


def fetch(url):
    request = urllib.request.Request(url, headers={"User-Agent": AGENT})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                return response.read()
        except OSError as e:
            if attempt == 3:
                raise RuntimeError(f"{url}: {e}") from e


def digest(data, algorithm):
    return hashlib.new(algorithm, data).hexdigest()


def file_digest(path, algorithm):
    h = hashlib.new(algorithm)
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def download(urls, hashes, dest):
    """The file at dest, from the first URL that gives the bundle's hash; kept as it is when it already matches."""
    algorithm = "sha512" if "sha512" in hashes else "sha1"
    expected = hashes[algorithm]
    if os.path.isfile(dest) and file_digest(dest, algorithm) == expected:
        return False
    errors = []
    for url in urls:
        try:
            data = fetch(url)
        except RuntimeError as e:
            errors.append(str(e))
            continue
        if digest(data, algorithm) != expected:
            errors.append(f"{url}: {algorithm} mismatch")
            continue
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        with open(dest + ".part", "wb") as f:
            f.write(data)
        os.replace(dest + ".part", dest)
        return True
    raise RuntimeError(f"{os.path.basename(dest)}: " + "; ".join(errors))


def merge_missing(target, extra):
    """OneLauncher's merge: each bundle only adds what's not set yet."""
    for key, value in extra.items():
        if key in target and isinstance(target[key], dict) and isinstance(value, dict):
            merge_missing(target[key], value)
        elif key not in target:
            target[key] = value


def fabric_dependency_overrides(merged):
    """Only what Fabric Loader reads, as OneLauncher writes it."""
    out = {}
    for mod, container in (merged.get("overrides") or {}).items():
        if not isinstance(container, dict):
            continue
        kept = {}
        for key, deps in container.items():
            if key.lstrip("+-") not in DEPENDENCY_KINDS or not isinstance(deps, dict):
                continue
            kept[key] = {dep: r for dep, r in deps.items()
                         if isinstance(r, str) or (isinstance(r, list) and all(isinstance(x, str) for x in r))}
        out[mod] = kept
    return {"version": 1, "overrides": out}


def is_polyplus(entry):
    return any(f"/data/{POLYPLUS}/" in url for url in entry["downloads"])


def prepare(mc, loader, refs, out):
    """One version: its enabled bundles' enabled files, and their overrides merged."""
    key = f"{mc}-{loader}"
    root = os.path.join(out, key)
    bundles = []
    for ref in refs:
        data = fetch(BASE + ref["path"])
        if digest(data, "sha1") != ref["sha1"]:
            raise RuntimeError(f"{ref['path']}: sha1 mismatch")
        archive = zipfile.ZipFile(__import__("io").BytesIO(data))
        manifest = json.loads(archive.read("modrinth.index.json"))
        if manifest.get("enabled", True):
            bundles.append((ref["path"].rsplit("/", 1)[1], manifest, archive))
    if not bundles:
        raise RuntimeError(f"{key}: no bundle is enabled")
    # the bundles share files (OneConfig, Fabric API, ...): one of each path
    files = {}
    loader_version = None
    for name, manifest, _ in bundles:
        loader_version = loader_version or manifest.get("dependencies", {}).get("fabric-loader")
        for entry in manifest["files"]:
            if entry.get("enabled", True) and not is_polyplus(entry):
                files.setdefault(entry["path"], entry)
    if not loader_version:
        raise RuntimeError(f"{key}: the bundles name no fabric-loader version")

    wanted = set()
    jobs = []
    for path, entry in files.items():
        rel = os.path.normpath(path)
        if rel.startswith("..") or os.path.isabs(rel):
            raise RuntimeError(f"{key}: unsafe path {path}")
        dest = os.path.join(root, "mods" if rel.startswith("mods" + os.sep) else "game",
                            rel[len("mods" + os.sep):] if rel.startswith("mods" + os.sep) else rel)
        wanted.add(os.path.normpath(dest))
        jobs.append((entry["downloads"], entry["hashes"], dest))
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        fetched = sum(pool.map(lambda job: download(*job), jobs))

    # overrides, bundles in name order as OneLauncher sorts their parts: JSON merged, anything else the first one's
    merged = {}
    for name, _, archive in sorted(bundles, key=lambda b: b[0]):
        for member in archive.namelist():
            if not member.startswith("overrides/") or member.endswith("/"):
                continue
            rel = member[len("overrides/"):]
            data = archive.read(member)
            if rel.endswith(".json"):
                merge_missing(merged.setdefault(rel, {}), json.loads(data.decode("utf-8-sig")))
            else:
                merged.setdefault(rel, data)
    for rel, value in merged.items():
        if isinstance(value, dict):
            if rel == FABRIC_DEPENDENCIES:
                value = fabric_dependency_overrides(value)
            value = json.dumps(value, indent=2).encode()
        dest = os.path.normpath(os.path.join(root, "game", rel))
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        with open(dest, "wb") as f:
            f.write(value)
        wanted.add(dest)

    # a file a bundle no longer lists (from a restored cache) would be installed too
    for folder, _, names in os.walk(root):
        for n in names:
            if os.path.normpath(os.path.join(folder, n)) not in wanted:
                os.remove(os.path.join(folder, n))
    jars = sum(1 for p in files if p.startswith("mods/"))
    print(f"{key}: {len(bundles)} bundles, {jars} mods besides PolyPlus, {len(files) - jars} other files, "
          f"{fetched} downloaded, Fabric Loader {loader_version}")
    return {"minecraft": mc, "loader": loader, "loaderVersion": loader_version, "dir": key}


def main(argv):
    if not argv or argv[0].startswith("-"):
        sys.exit(__doc__)
    out = argv[0]
    only = None
    if len(argv) == 3 and argv[1] == "--only":
        only = set(argv[2].split(","))
    catalog = json.loads(fetch(CATALOG))
    versions = []
    for mc, loaders in sorted(catalog["versions"].items()):
        if only is not None and mc not in only:
            continue
        for loader, refs in sorted(loaders.items()):
            versions.append(prepare(mc, loader, refs, out))
    known = {v["dir"] for v in versions}
    if only is None:
        for name in os.listdir(out):
            if os.path.isdir(os.path.join(out, name)) and name not in known:
                shutil.rmtree(os.path.join(out, name))
    with open(os.path.join(out, "oneclient.json"), "w") as f:
        json.dump({"catalog": CATALOG, "versions": versions}, f, indent=2)


if __name__ == "__main__":
    main(sys.argv[1:])
