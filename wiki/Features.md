# Features

## 1. Visual Admin & Management GUIs
- **`/admin` Server Portal:** One-click toggles for Maintenance Mode, PvP, Whitelist, Difficulty, Day/Night/Weather, Global Cosmetics, Join/Quit Announcements, Server Mode (`Lobby`, `SMP`, `Creative`, `Minigame`), Cross-Server Chat, Cross-Version Bridges, and Config Reload.
- **`/chatmenu` Chat Manager & Styling:** Global chat lock/mute, chat clear, slowmode (`0–300s`), anti-spam flood/duplicate guard, interactive **Blocked Words Filter** sub-menu, `@mentions` chime toggle, custom server-tag/separator/name/message colors, join/quit templates, safe player color/gradient parsing (`badapple.chat.color`), and 4 one-click style presets with live preview.
- **`/plugins` Modrinth Manager:** Search and browse Modrinth plugins directly in game, install or update jars, edit `config.yml` values live, and safely remove jars.
- **`/admin` → Cross-Version & Bridges:** 1-click Modrinth installer/updater for **ViaVersion**, **ViaBackwards**, **ViaRewind**, and **Geyser-Spigot**.
- **`/setup` Fleet Manager, Setup Wizard & Nodeyard Cloud Deployer:** First-time install prompt, live server fleet overview with click-to-connect, guided Standalone/Velocity + PostgreSQL wizard, and 1-click Nodeyard auto-connected deployments with live license quota checks.
- **`/worldsetup` & `/npc` Studio:** Crash-safe inventory stashing & hotbar builder wands for placing **Mannequin / Villager / Mob NPCs**, **Coin Shops**, and **`/quests` Story Quests**.
- **`/serverbio` & `/tablist` (`/tabname`):** MiniMessage 2-line server list MOTD & max-slot customizer plus dynamic tablist header/footer & custom player tab names.
- **`/dev` Developer Console:** Inspect HikariCP/SQLite/PostgreSQL pool status and row counts, JVM heap usage, loaded worlds, verbose debug logging (`verbose-log.txt`), and HTTP API key/bind diagnostics.

## 2. Ranks, Permissions, Tracks & Ghost Owner
- **5 Progression Tracks (21 Default Ranks):** `users`, `creators`, `builders`, `moderation`, and `developers`, plus `Beta` (`badapple.maintenance.bypass`) and `Champion`.
- **Ghost `Server Owner` Role:** `"*"` is removed from all surface groups; `/badapple owner` manages an invisible `Server Owner` role that grants `*` + `badapple.*` under the hood while displaying any surface group.
- YAML, SQLite, or PostgreSQL (HikariCP) backend with automatic sync across Velocity-linked backends.
- Optional soft-hooks for **Vault** and **PlaceholderAPI** — never required.

## 3. Velocity Network & Lobby Mode
- **Live `/compass` Server Selector:** Configured dynamically under `server-selector` in `config.yml`, enriched with `badapple_servers` PostgreSQL heartbeats showing **Online/Offline**, player counts, and **TPS**.
- **Lobby Mode:** Automatically puts players in Adventure mode, gives the Lobby hotbar (**Cosmetics**, **Server Selector**, **Preferences**), enables persistent double-jump, and honors player visibility and Speed II preferences (`/prefs`).
- **Cross-Server Relay:** Global chat (`chat.cross-server`), `/sc` staff chat, `/msg`/`/r` private messages, `/broadcast`, and network-wide bans enforced at `AsyncPlayerPreLoginEvent`.

## 4. Social Suite, Collectibles, Economy & Security
- **Player Hub (`/myprofile`), Collectibles (`/collectibles`) & `/store`:** Multi-language hub, account standing, achievements, social links, Lobby hats/outfits/gadgets, custom following **Pets**, and progressive F2P Coin rank upgrades.
- **Cross-Server Social:** `/friend`, `/party` (`/pc`), and `/guild` (`/gc`) synced across SQLite/PostgreSQL.
- **Economy:** `/bal`, `/pay`, `/baltop`, plus coin rewards and `/cosmetics` shop unlocks (particle trails, wings).
- **Staff Security & Utilities:** Optional **`/2fa`** PIN verification, default-off **Vanilla OP Security Lock**, **`/testing`** local group simulator, `/profile <player>`, `/punishmenu`, `/unban`, `/vanish`, persistent `/fly`, `/gamemode`, `/nickname`, `/tp`, `/tpa`, `/spawn`, `/setspawn`, `/ping`, and categorized `/help`.
- **Async Chunk Pre-Generation (`/chunkmenu`):** Persistent spiral pre-generator with TPS throttling (`min-tps`), pause/resume/cancel, and memory-retention controls.
