# Changelog

All notable changes to YuhaSkins are documented in this file.
Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Versioning: semantic, with the patch component never reaching 10
(`1.0.9 → 1.1.0`).

## [Unreleased]

## [1.0.0] - 2026-12-19

### Added
- Skin changes from MineSkin image URLs and premium Mojang usernames.
- Saved skin library with pagination, per-page heads, delete confirmation and
  per-player ownership.
- Chest GUI (`/yuhaskin`, `/skin`) fully configurable in `gui.yml`.
- Paper Dialog API input (1.21.7+) with a safe Anvil GUI fallback (1.21.0–1.21.6).
- Storage backends: SQLite (default), MySQL, PostgreSQL with HikariCP, prepared
  statements, schema migrations and revision-based cross-server synchronisation.
- PacketEvents-bundled client-side skin refresh verification and corrective
  refresh (auto/api/packets/none modes).
- Optional PlaceholderAPI expansion (`%yuhaskins_*%`), Floodgate/Geyser-aware
  Bedrock handling (consume existing properties, optional Global API lookup).
- Public API (`YuhaSkinsApi` via Bukkit ServicesManager) and localized messages
  (en_US, id_ID) with MiniMessage, legacy `&`/`§` and hex colors.
- GitHub Actions CI, compatibility matrix and release automation.
