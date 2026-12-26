# Contributing

Want help contributing? Join the [Discord](https://discord.gg/BFDWmPfmXg)!

## Code Contributions

The patch has no loader entry points or mod metadata: the [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft) adds the jar to the game's class path, registers `prometheus.polyplus.mixins.json` and calls [`PrometheusPolyPlus`](src/main/java/ing/prometheusreengineer/minecraft/polyplus/PrometheusPolyPlus.java) (declared in `META-INF/services`). That runs before PolyPlus's classes load, so it must never touch them. Everything else happens in the mixins, when PolyPlus reads what the server sent or is about to send something.

Please use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) in your pull request titles.

PolyPlus's codebase can be found [here](https://github.com/Polyfrost/PolyPlus).

### Building and testing

You need JDK 21 or newer and Maven (`nix develop` provides both), plus curl and jq. The code itself targets Java 8. Prometheus
compiles against PolyPlus's Fabric 1.21.11 build at `lib/polyplus.mock.jar`, and checks its mixins against every build
of the release in `lib/builds/`. This downloads the latest release's builds into both:

```bash
.github/scripts/fetch_polyplus.sh lib
mvn -B package
```

`mvn package` builds `target/prometheus-*-polyplus.jar`, runs the unit tests, and writes a coverage report to
`target/site/jacoco`. Among the tests, `MixinTargetsTest` checks every mixin target against each build's bytecode.

On every pull request, CI also starts the patch in game, with the latest PolyPlus, on every Minecraft version OneClient
ships (Fabric, and Ornithe 1.8.9), on Linux and Windows ([Verity](https://github.com/prometheusreengineering/verity)). The games play
signed in to a recorded session of PolyPlus's real server
([minecraft-polyplus-data](https://github.com/prometheusreengineering/minecraft-polyplus-data)), so pull requests from
forks run it too. The Tests, Games and Coverage checks on the pull request show the results, and the Coverage check
marks the lines your change added that nothing ran.

### Running it in game

1. Install the [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft/releases/latest) in
   an instance that has PolyPlus (OneClient's, or any launcher's with PolyPlus in its `mods` folder).
2. Add this JVM argument to the instance, so the loader takes your build instead of downloading the released patch:
   ```
   -Dprometheus.patch.minecraft-polyplus.path=<this repo>/target/prometheus-<version>-polyplus.jar
   ```
   Add `-Dprometheus.debug=true` for debug lines too.
3. Start the game. The patch logs to `logs/polyplus.log` in the Prometheus folder (`%APPDATA%\.minecraft\prometheus` on
   Windows, `~/Library/Application Support/prometheus` on macOS, `~/.local/share/prometheus` on Linux), and keeps its
   files in `polyplus/` next to it.

Remove the argument afterwards, or the loader keeps loading that jar.

To run CI's in-game check on your machine instead, follow the local steps in [CLAUDE.md](CLAUDE.md#building--checking).

### Mixins

[CLAUDE.md](CLAUDE.md) has the details; the rules that matter most:

- List every mixin in `src/main/resources/prometheus.polyplus.mixins.json`.
- PolyPlus is Kotlin: target methods by the name in the bytecode (suspend and inline-class methods have a hash suffix,
  like `setEquipped-gIAlu-s`), and check it in every build with `javap -p`. Mixin only accepts such a name as a regex
  selector: `method = "/^setEquipped-gIAlu-s$/"`.
- A PolyPlus update must never crash the game. Wrap every handler body in
  `try { ... } catch (RuntimeException | LinkageError e) { Problems.report("what it does", e); }`. Mixins and
  injections that no longer fit are skipped, and CI fails on any of it.

### Releasing

Write the release notes in `.github/release-notes/v<version>.md` (in [the pattern every release follows](https://github.com/prometheusreengineering/.github/blob/main/RELEASE_NOTES.md)), bump the version in `pom.xml` (`<version>-polyplus`),
commit, then push a tag like `v1.1.0`. The release workflow builds and tests that version (the tag sets it) and creates
the GitHub release with the jar and those notes (GitHub's generated ones if the file is missing). The loader takes the
first `.jar` of the latest release, so a release has exactly that one jar.

### AI

The use of AI-generated code is allowed so long as
 - It is used alongside human-generated code (fully vibe-coded PRs are not allowed)
 - You are the one creating and discussing the PR. We do not want to talk to your agent.
 - You are able to explain the code your agent has written as if you wrote it.
