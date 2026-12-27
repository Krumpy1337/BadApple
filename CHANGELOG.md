# Changelog

All notable changes to **BadApple** are documented in this file.

## [2.5.0] - 2026-12-27

### Added
- **`/studio` Server Builder Hotbar Mode (`StudioModeManager`):**
  - Stashes your real inventory safely to `studio-stash/<uuid>.yml`, switches to Creative + Flight, and equips a 9-slot Server Studio Hotbar: **Server Studio Hub** (all 12 studios), **NPC/Shop/Quest Studio** (Shift+Right to swap to `/worldsetup` wands), **Minigame Arena Studio**, **Region & Spawn Wand**, **Visual Kit Studio**, **HUD/Tablist/Chat**, **World & Spawn Controls**, **Fleet/MOTD/Admin Portal**, and **Exit**.
- **`/mod` Moderation Vanish Hotbar Mode & `/freeze` (`ModModeManager`, `VanishManager`):**
  - Stashes your real inventory safely to `mod-stash/<uuid>.yml`, enables hotbar-compatible **Mod Vanish** (Adventure + Flight + non-collidable, visible to fellow staff), protects moderators from damage/hunger/pickups/mob-targeting, and equips a 9-slot Moderation Hotbar: **Random Player Patrol**, **Inspect Profile**, **InvSee / EnderChest**, **Freeze / Unfreeze**, **Punish**, **Staff Tickets**, **Toggle Mod Vanish**, **Staff Chat / SocialSpy**, and **Exit**.
  - Added `/freeze <player>` with movement/command/interaction containment and automatic staff + Discord alerts if a frozen player logs out.

## [2.4.0] - 2026-12-27

### Added
- **Extended HTTP API v1 (for Nodeyard v0.5.0 Web Panel):**
  - Added `GET /v1/tickets` & `POST /v1/tickets/resolve` for live `/report` and `/helpop` ticket moderation.
  - Added `GET /v1/auctions` & `POST /v1/auctions/cancel` for `/ah` Auction House moderation.
  - Added `GET/POST /v1/hud` (Scoreboard & BossBar), `GET/POST /v1/motd` (`/serverbio` & max-players), `GET /v1/discord`, and `POST /v1/players/temprank` (online/offline timed ranks) + `tempGroup` fields in `/v1/players`.
- **Visual Kit Studio GUI (`/kit studio`):**
  - Drag-and-drop 36-slot Kit Editor with cursor-item icon picker, preset & custom chat cooldowns, 1-click inventory import, and Admin button inside `/kits`.
- **Discord Webhook Bridge (`DiscordBridge`, `/discord`):**
  - Async `HttpClient` webhook relay for `/report` & `/helpop` tickets, punishments, cross-server chat, and server start/stop lifecycle with mention/color-code sanitization (`@everyone`/`@here` neutralization).
- **Custom Minigames Builder (`/minigame`, `/play`):**
  - Full GUI Arena Builder + Player Arena Browser supporting **FFA**, **LMS** (Last Man Standing), **KOTH** (King of the Hill), **SPLEEF** (with automatic block restoration), and **PARKOUR**, with inventory/state snapshotting, `KitManager` kit integration, bounds wand, and automatic region-protection bypass during active matches.

## [2.3.0] - 2026-12-27

### Added
- **Full EssentialsX, EssentialsXSpawn & Chunky Replacement:**
  - **Automatic EssentialsX Migrator (`EssentialsMigrator`):** One-time auto-import on boot (plus `/badapple migrate-essentials [force]`) from `plugins/Essentials/` (`spawn.yml`, `warps/*.yml`, `userdata/*.yml` homes & balances) into BadApple's `config.yml` and SQL storage.
  - **Spawn Lifecycle (`SpawnCommand`):** Added `PlayerRespawnEvent` (respecting beds/anchors unless overridden), first-join spawn placement, `/back` tracking, and `/spawn <player>`.
  - **Player Utilities (`PlayerUtilityCommand`):** `/list` (`/who`, `/online`), `/rules`, `/afk` (auto-clear on block move/chat), `/ignore` (enforced in chat & PMs), `/tpr` (`/rtp`, `/wild`), portable stations (`/workbench`, `/anvil`, `/grindstone`, `/smithingtable`, `/stonecutter`, `/cartographytable`, `/loom`), `/enderchest`, `/hat`, `/ptime`, `/pweather`, `/feed`, `/heal`, `/near`, and `/dispose`.
  - **Cross-Server Kits (`KitManager`):** `/kit` 54-slot GUI, `/kits`, `/createkit <name> [cooldownSec]`, and `/delkit <name>` with Postgres `template:kit` `LISTEN/NOTIFY` sync and persistent per-player cooldowns.
  - **Staff & World Utilities (`StaffUtilityCommand`, `GamemodeCommand`, `TpCommand`):** `/gmc`, `/gms`, `/gma`, `/gmsp`, `/tphere`, `/invsee`, `/seen`, `/whois`, `/socialspy` (local + cross-server PMs), `/god`, `/speed`, `/day`, `/night`, `/sun`, and `/rain`.
- **Clean Native Permissions:** Removed all legacy `essentials.*` and `chunky.*` permission nodes from `GroupConfig` defaults and `PermissionManager`, and auto-strip any remaining `essentials.*` / `chunky.*` nodes on load/sync.

## [2.2.0] - 2026-12-27

### Added
- **Real-Time PostgreSQL `LISTEN/NOTIFY` & Batched Settings:** Replaced multi-query 10s polling with a dedicated `BadApple-PG-Notify` listener (`badapple_events`) and single-query `loadAllSettings()` for `<50ms` cross-server sync of chat, moderation, tickets, warps, groups, templates, and HUD/MOTD/tablist settings.
- **Cross-Server & Offline Moderation + `/report` / `/helpop` / `/tickets`:**
  - `/punishmenu` and `/profile` now support **Local Online**, **Network Online**, and **Offline** players with instant cross-server `KICK`/`BAN`/`MUTE`/`UNMUTE` enforcement and Velocity Jump-to-Server.
  - `/report <player> <reason>`, `/helpop <message>`, and `/tickets` 54-slot Staff Ticket Queue GUI (`badapple.tickets` for `Trainee+`).
  - Unified cross-server `/msg` & `/r` with `PendingInputRegistry` 2FA/prompt collision guard, plus offline `/v1/players/promote` & `/v1/players/demote` in HTTP API v1.
- **`/setup` Fleet Power Controls, Network `/compass` Sync & 1-Click Self-Updater:**
  - Right-click any server card in `/setup` to **Start, Shutdown, Reboot, Force Stop, Run Remote Console Command, Sync to Network `/compass`, or Decommission** via Nodeyard webhooks.
  - Network-wide `/compass` shortcut sync (`SharedTemplateRecord` `selector`) and 1-click **`BadAppleUpdater`** in `/plugins` (Modrinth + GitHub Releases, single-server or network-wide stage into `plugins/update/`).
- **Standalone SMP Suite (Zero EssentialsX / WorldGuard Required):**
  - Native SQL **`/home`, `/homes`, `/sethome`, `/delhome`** (rank-scaled limits), **`/warp`, `/warps`, `/setwarp`, `/delwarp`**, and **`/back`** with cross-server Velocity teleportation.
  - All-player **`/tpa`, `/tpahere`, `/tpaccept`, `/tpdeny`** (`badapple.tpa`) with clickable `[✔ Accept]` / `[✖ Deny]` prompts.
  - **`/regions` Spawn & Region Protection** + `GOLDEN_AXE` Region Selection Wand in `/worldsetup` (`build`, `pvp`, `mob-spawning`, `damage`, `hunger`, `explosions`, `interact`).
- **HUD Studio, Timed Ranks/Boosters & Economy Retention:**
  - **`/hud`** (`/scoreboard`, `/bossbar`) Scoreboard & BossBar Customizer with per-player toggle in Preferences and rank-team preservation.
  - **Timed Ranks, Permissions & Coin Boosters:** `/group settemp`, `/group addtempperm`, and `1.5x` / `2.0x` Coin Boosters in `/store`.
  - **`/daily`** 7-day login streak calendar, **`/playtime`** milestones, safe dual-confirm **`/trade <player>`**, and cross-server atomic SQL **`/ah`** Auction House.

## [2.1.0] - 2026-12-26

### Added
- **`/setup` Server Fleet Manager, Guided Instance Setup Wizard & Nodeyard Cloud Deployer:**
  - First-time install detection & clickable join banner for Server Owners, Admins, and OPs (`[Launch /setup Wizard]`, `[Open Fleet Hub]`, `[Dismiss]`), backed by `setup-state.yml`.
  - Live **Server Fleet Hub** displaying deployed servers (from Nodeyard webhook `/status` when linked, or SQL heartbeats + Velocity `GetServers` + `server-selector` when standalone) with click-to-connect via Velocity.
  - **Guided Instance Setup Wizard** (`/setup wizard`): configure Topology (`Standalone` vs `Velocity Multi-Server`), Server Profile (`Lobby`, `SMP`, `Minigame`, `Creative`), Server Name/Alias, Storage (`SQLite` vs `PostgreSQL` with live async JDBC connection test), Velocity Gateway setup (1-click *"Deploy Velocity Gateway + Attach"* or *"Attach to Existing Proxy"*), Vanilla OP lock, and Cross-Server Chat.
  - **Nodeyard Auto-Connected Server Deployer** (`/setup deploy`): displays live license quota (`Instances`, `vCPUs`, `RAM`, `Disk`), validates preset Resource Tiers (`1 GiB Proxy`, `2 GiB Small`, `4 GiB Medium`, `8 GiB Large`, `12 GiB Ultra`) against remaining quota, and dispatches auto-connected Paper/Velocity deployments via `nodeyard-link.yml`.
- **`/worldsetup` (`/ws`, `/buildmode`) & `/npc` Studio:**
  - Moved World Builder hotbar mode from `/setup` to `/worldsetup` with crash-safe inventory stashing (`setup-stash/`) and builder wands.
  - Full `/npc` Studio for **Paper Mannequin / Villager / Mob NPCs**, interactive **Coin Shops** (`shops.yml`), and **`/quests` Story Quests** (`quests.yml`).
- **5-Track Rank Hierarchy & Invisible Ghost `Server Owner` Role:**
  - 21 default surface groups across 5 tracks: `users` (`Copper` -> `Iron` -> `Gold` -> `Emerald` -> `Diamond`), `creators` (`Twitch` -> `YouTube` -> `Partner`), `builders` (`JrBuilder` -> `Builder` -> `Architect`), `moderation` (`Trainee` -> `Support` -> `Mod` -> `SeniorMod` -> `Admin`), and `developers` (`JrDev` -> `Developer` -> `SeniorDev`), plus `Beta` (`badapple.maintenance.bypass`) and `Champion`.
  - Stripped `"*"` wildcards from all surface groups; added an invisible **`Server Owner`** ghost role (`security.server-owners` + per-player `serverOwner` flag) managed via `/badapple owner <status|list|grant|revoke>` that grants `*` + `badapple.*` under the hood while displaying any assigned surface rank.
- **Progressive F2P Coin Store (`/store`):** Rank upgrade credit deduction (`basePrice - currentCredit`), progress bars, and `Beta` & `Creator` showcase cards.
- **Player Hub (`/myprofile`), Collectibles & Custom Pets (`/collectibles`), and Social Suite:**
  - Multi-language Player Hub (`LocaleManager`), account standing & punishment history, quest & achievement trees, social media links, Lobby appearance customizer (hats, outfits, gadgets), and custom following Lobby companions (`PetCompanionManager`).
  - Cross-server **`/friend`**, **`/party`** + `/pc`, and **`/guild`** + `/gc` systems backed by SQLite/PostgreSQL.
- **Branding Customizers (`/serverbio` & `/tablist` / `/tabname`):**
  - Hypixel-inspired 2-line MiniMessage server list MOTD customizer, centering toggle, and max-player slot presets.
  - Dynamic tablist header/footer manager, style presets, and `/tabname` custom player tablist names.
  - Universal GUI breadcrumb Back navigation (`MenuNavigation`).
- **Staff Security & Diagnostics:**
  - Optional **`/2fa`** Staff PIN verification (off by default; chat PIN unlock per session).
  - Default-off **Vanilla OP Security Lock** (`security.allow-vanilla-op: false`) managed in `/admin`.
  - **`/testing <group|off>`** (`/su`) local-only group simulator with `(testing)` prefix.
  - Verbose debug mode in `/dev` writing to `verbose-log.txt`.
- **HTTP API v1 Extensions:** Added `GET /v1/setup`, `POST /v1/nodeyard/link`, `POST /v1/nodeyard/unlink`, and `POST /v1/setup/apply`.

### Changed
- Dedicated `/setup` to the new Server Fleet Manager, Instance Setup Wizard & Nodeyard Cloud Deployer, and moved World Builder tools to `/worldsetup` (`badapple.worldsetup`).
- Updated `/sc` (`staffchat`) to use `badapple.staffchat` and allowed `Beta` + `Server Owner` to bypass maintenance mode.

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
