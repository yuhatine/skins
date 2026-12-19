# YuhaSkins

Lightweight, cross-platform Minecraft skin management plugin (Paper, Folia, Velocity).

> **Status: planning / pre-implementation.** Research and architecture are documented
> in [`plans/`](plans/). Production code and the full documentation set are built
> in later stages of the roadmap; see [`plans/implementation-roadmap.md`](plans/implementation-roadmap.md).

- Authors: OC, Yuhatine
- License: GPL-3.0
- Package: `cv.yuhatine.skins`
- Inspired by SkinsRestorer and BedrockSkinRestorer — an independent project, not
  affiliated with those projects.

Planned features: MineSkin URL skins, premium username skins, saved skin library,
Dialog API + Anvil input, PlaceholderAPI placeholders, i18n (en_US, id_ID),
SQLite/MySQL/PostgreSQL storage with cross-server sync, Velocity support,
Floodgate/Geyser-aware Bedrock skins, Folia support.

## Downloads

See [Releases](https://github.com/yuhatine/skins/releases) (no releases yet).

## Build

```bash
./gradlew build   # Java 21/25 toolchains are provisioned automatically
```
