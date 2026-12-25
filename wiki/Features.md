# Features

## 1. Visual Admin & Management GUIs
- **`/admin` Server Portal:** One-click toggles for Maintenance Mode, PvP, Whitelist, Difficulty, Day/Night/Weather, Global Cosmetics, Join/Quit Announcements, Server Mode (`Lobby`, `SMP`, `Creative`, `Minigame`), Cross-Server Chat, Cross-Version Bridges, and Config Reload.
- **`/chatmenu` Chat Manager & Styling:** Global chat lock/mute, chat clear, slowmode (`0–300s`), anti-spam flood/duplicate guard, interactive **Blocked Words Filter** sub-menu, `@mentions` chime toggle, custom server-tag/separator/name/message colors, join/quit templates, safe player color/gradient parsing (`badapple.chat.color`), and 4 one-click style presets with live preview.
- **`/plugins` Modrinth Manager:** Search and browse Modrinth plugins directly in game, install or update jars, edit `config.yml` values live, and safely remove jars.
- **`/admin` → Cross-Version & Bridges:** 1-click Modrinth installer/updater for **ViaVersion**, **ViaBackwards**, **ViaRewind**, and **Geyser-Spigot**.
- **`/dev` Developer Console:** Inspect HikariCP/SQLite/PostgreSQL pool status and row counts, JVM heap usage, loaded worlds, and HTTP API key/bind diagnostics.

## 2. Ranks, Permissions, & Tracks
- YAML, SQLite, or PostgreSQL (HikariCP) backend with automatic sync across Velocity-linked backends.
- Weight-sorted tab list, recursive inheritance, per-player suffixes, and `/group` / `/groupmenu` management.
- Optional soft-hooks for **Vault** and **PlaceholderAPI** — never required.

## 3. Velocity Network & Lobby Mode
- **Live `/compass` Server Selector:** Configured dynamically under `server-selector` in `config.yml`, enriched with `badapple_servers` PostgreSQL heartbeats showing **Online/Offline**, player counts, and **TPS**.
- **Lobby Mode:** Automatically puts players in Adventure mode, gives the Lobby hotbar (**Cosmetics**, **Server Selector**, **Preferences**), enables persistent double-jump, and honors player visibility and Speed II preferences (`/prefs`).
- **Cross-Server Relay:** Global chat (`chat.cross-server`), `/sc` staff chat, `/msg`/`/r` private messages, `/broadcast`, and network-wide bans enforced at `AsyncPlayerPreLoginEvent`.

## 4. Economy, Cosmetics, & Pre-Generation
- **Economy:** `/bal`, `/pay`, `/baltop`, plus coin rewards and `/cosmetics` shop unlocks (particle trails, wings).
- **Staff Utilities:** `/profile <player>` (or staff click on player names in chat), `/punishmenu`, `/unban`, `/vanish`, persistent `/fly`, `/gamemode`, `/nickname`, `/tp`, `/tpa`, `/tpaccept`, `/tpdeny`, `/spawn`, `/setspawn`, `/ping`, and categorized `/help`.
- **Async Chunk Pre-Generation (`/chunkmenu`):** Persistent spiral pre-generator with TPS throttling (`min-tps`), pause/resume/cancel, and memory-retention controls.
