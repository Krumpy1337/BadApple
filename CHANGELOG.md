# Changelog

All notable changes to **BadApple** are documented in this file.

## [2.0.0] - 2026-12-26

### Added
- **`/chatmenu` (`/chat`, `/chatconfig`, `/cm`):** Full 54-slot GUI & subcommands (`clear`, `mute`, `slow <seconds|off>`, `preview`) for global chat lock, chat clear, slowmode (`0–300s`), anti-spam flood/duplicate protection, interactive **Blocked Words Filter** sub-menu, `@mentions` chime toggle, join/quit templates, safe player color/gradient parsing (`badapple.chat.color`), custom server-tag/separator/name/message colors, and 4 one-click style presets.
- **`/admin` Server Portal GUI:** Runtime controls for Maintenance Mode, PvP, Whitelist, Difficulty, Day/Night/Weather, Global Cosmetics, Join/Quit Announcements, Server Mode (`Lobby`, `SMP`, `Creative`, `Minigame`), Cross-Server Chat, Cross-Version & Bedrock Bridges, and `/chatmenu` shortcut.
- **`/plugins` (`/pluginmenu`, `/pl`) GUI:** In-game Modrinth plugin search/browse/install/update, live `config.yml` editor, and safe jar removal.
- **Cross-Version & Bedrock Bridge Manager:** 1-click Modrinth installer/updater for ViaVersion, ViaBackwards, ViaRewind, and Geyser-Spigot inside `/admin`.
- **`/dev` Developer Console:** Inspect HikariCP/SQLite/PostgreSQL pool & table row counts, JVM heap metrics, loaded worlds, and HTTP API key/bind status.
- **SQLite & PostgreSQL (HikariCP) Storage + Cross-Server Sync:** Network-wide sync for groups, tracks, player ranks, coins, punishments/bans, settings, cross-server chat/staff-chat/PMs/broadcasts, and `badapple_servers` live heartbeats.
- **Economy & Cosmetics Shop:** `/bal`, `/pay`, `/baltop`, and coin-purchasable cosmetics in `/cosmetics`.
- **Lobby Mode & Player Preferences (`/prefs`):** Adventure mode, persistent double-jump, Speed II toggle, player visibility toggle, and automatic Lobby hotbar.
- **Staff Profile GUI (`/profile`):** Click any player's name in chat (staff view) or run `/profile <player>` for quick moderation, teleport, gamemode, fly, and coin actions.
- **Expanded HTTP API v1:** Added `/v1/economy`, `/v1/players/coins` (offline SQL support), `/v1/players/ban`, `/v1/players/unban`, `/v1/server/broadcast`, `/v1/server/settings` (maintenance, cross-server chat, chat mute, chat slowmode), `/v1/punishments`, `/v1/pregeneration`, and live `servers` heartbeats in `/v1/server`.
- **Optional Vault & PlaceholderAPI Soft-Hooks:** Zero hard dependencies required.

### Changed
- **Java 25 & Paper `26.4.1` Native Mojang Mapping:** Added `paperweight-mappings-namespace: mojang` in `MANIFEST.MF` to eliminate Paper's `PluginRemapper` boot delay.
- **Live `/compass` Server Selector:** Dynamically loaded from `config.yml` with live `Online/Offline`, player counts, and TPS badges from `badapple_servers`.
- **Categorized `/help` Menu:** Replaced legacy help text with clickable Adventure category filters (`All`, `General`, `Staff`, `Admin`) and pagination.
- **Shaded Packaging:** Relocated `com.zaxxer.hikari` cleanly and stripped duplicate signature files from shaded dependencies.
- **Persistent Flight:** Survival/Adventure flight state now persists across disconnects and rejoins.

### Fixed
- **ServerApi `runSync` Exception Unwrapping:** Properly unwraps `ExecutionException` causes so `400` domain errors (`player_not_online`, `group_already_exists`, etc.) return accurately instead of generic `500 request_failed`.
- **Chat Hover Cleanup:** Consolidated duplicate rank/role lines into a single `Group: <rank>` hover line.
- **Bedrock Startup Check:** Replaced deprecated `PlayerLoginEvent` listener in `BedrockLoginListener` with clean startup detection.

## [Snapshot2] - 2026-08-30
- Minor updates, paginated permission UI, permission scan caching, and `TabManager` optimizations.

## [1.0-SNAPSHOT] - 2026-08-27
- Initial release with YAML ranks, tracks, cosmetics, vanish, teleportation, punish menu, chunk pre-generation, and initial HTTP API.
