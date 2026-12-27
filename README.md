# minecraft-polyplus

A [Prometheus](https://github.com/prometheusreengineering/prometheus-minecraft) patch for PolyPlus, OneClient's
cosmetics mod, that unlocks every cosmetic and emote in your game.

[![Download Count](https://img.shields.io/github/downloads/prometheusreengineering/minecraft-polyplus/total?style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-polyplus/releases/)
[![Discord](https://img.shields.io/discord/1197794960985043034?style=for-the-badge&label=Discord&color=rgb(88%2C%20101%2C%20242)%20)](https://discord.gg/BFDWmPfmXg)
[![Unit tests](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fminecraft-polyplus%2Fbadges%2Funit-tests.json&style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-polyplus/actions/workflows/verity.yml)
[![Verity](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fminecraft-polyplus%2Fbadges%2Fgames.json&style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-polyplus/actions/workflows/verity.yml)
[![Coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fminecraft-polyplus%2Fbadges%2Fcoverage.json&style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-polyplus/actions/workflows/verity.yml)

## Compatibility

| Loader  | Versions              |
|:--------|-----------------------|
| Fabric  | 1.21.1, 1.21.11, 26.1+ |
| Ornithe | 1.8.9                 |

That's every version PolyPlus ships, in OneClient or any other launcher.

> [!IMPORTANT]
> This repo's releases aren't for you to download: they're for the
> [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft/releases/latest), which installs
> them for you.

## Features

- **Every cosmetic and emote unlocked**, so you can equip and play anything in PolyPlus's wardrobe.
- **What you equip is saved**: your outfit, particle color and cosmetic colors stay on this computer across restarts,
  since PolyPlus's servers only save cosmetics you own.
- **Nothing goes away**: a cosmetic PolyPlus stops offering stays in your game.
- **Safe across PolyPlus updates**: if an update changes something Prometheus hooks into, that part is skipped instead
  of crashing your game.
- **Checked on every OneClient version**: every version OneClient ships is started in game every day.

> [!NOTE]
> Everything is unlocked in your game only. PolyPlus's servers never hear about what you equip or the emotes you play,
> so other players don't see them.

## Files

Prometheus keeps its files in one folder, shared by every instance and launcher:

| OS      | Folder                                                       |
|:--------|--------------------------------------------------------------|
| Windows | `%APPDATA%\.minecraft\prometheus`, also with OneClient and others |
| macOS   | `~/Library/Application Support/prometheus`                   |
| Linux   | `~/.local/share/prometheus`, or under `$XDG_DATA_HOME`        |

To use another folder, set the `PROMETHEUS_FOLDER` environment variable. Inside it:

| File                     | What it holds                                                                |
|:-------------------------|------------------------------------------------------------------------------|
| `polyplus/equipped.json` | What you equipped: cosmetics per slot, your particle color and cosmetic colors. |
| `polyplus/cosmetics.json` | Every cosmetic PolyPlus has ever listed, downloaded at each start, so ones it takes out stay yours. |
| `logs/polyplus.log`      | What Prometheus did, and anything it had to skip. Attach it to bug reports.  |

## Disclaimer

This project is intended for educational purposes only. We are not responsible for any damage caused by this project.

Prometheus is not affiliated with or endorsed by Polyfrost, OneClient or their developers. PolyPlus and its cosmetics
belong to their owners. Using Prometheus may go against PolyPlus's terms of service: you use it at your own risk,
including to your Polyfrost account.

## License

AGPL-3.0-or-later © Prometheus Reengineering
