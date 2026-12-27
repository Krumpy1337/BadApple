<p align="center">
  <img src="assets/banner.png" alt="BadApple Banner" width="100%" />
</p>

# BadApple v2.6.0

[![Java 25](https://img.shields.io/badge/Java-25-orange.svg)](https://adoptium.net/)
[![Paper 26.4.1](https://img.shields.io/badge/Paper-26.4.1-blue.svg)](https://papermc.io/)
[![Velocity Network](https://img.shields.io/badge/Proxy-Velocity-00bcd4.svg)](https://papermc.io/software/velocity)
[![HTTP API v1](https://img.shields.io/badge/HTTP%20API-v1-4caf50.svg)](docs/API.md)

**BadApple** is an all-in-one, GUI-first **Paper / Purpur / Velocity** network management suite. It replaces EssentialsX, LuckPerms, Citizens, GriefPrevention, CoreProtect, WorldEdit, DecentHolograms, Multiverse, Jobs, AuctionHouse, Scoreboard/BossBar plugins, and WorldGuard spawn regions with a single zero-dependency jar covering:
- **Modrinth + GitHub Self-Updater & Login Update Prompt** (`/badapple update <check|stage|network|dismiss>` with clickable Adventure prompt on admin join)
- **Player Land Claims (`/claim`, `/trust`, `/unclaim`)** with Guild sharing, particle borders & Coin-unlockable chunk slots
- **Async Block & Chest Audit + Grief Rollback (`/inspect`, `/rollback`, `/restore`)** integrated into `/mod` hotbar
- **Native TPS-Safe WorldEdit (`//wand`, `//set`, `//replace`, `//cyl`, `//sphere`, `//copy`, `//paste`, `//rotate`, `//undo`, `//redo`)** & compressed `.bablueprint` arena auto-regeneration
- **3D Floating Holograms & Auto-Updating Top-10 Leaderboards (`/hologram`)** using Paper `TextDisplay`/`ItemDisplay`
- **Multi-World & Auto-Resetting Resource World Manager (`/worlds`)** with built-in Void World generator
- **SMP Economy Loop (`/jobs`, `/pwarp`, `/crates`)** + **Cross-Server `/play` Minigame Matchmaking**
- **`/setup` Nodeyard fleet deployer**, **`/studio` & `/mod` hotbars**, **`/worldsetup` & `/npc`**, **Postgres `LISTEN/NOTIFY`**, **HTTP API v1**, and **Discord Bridge**.

---

## Architecture

```mermaid
flowchart LR
    Players["Java & Bedrock Players (Geyser/ViaVersion)"] --> Velocity["Velocity Proxy (Lobby / SMP Routing)"]
    Velocity --> Lobby["Lobby Backend (Paper 26.4.1 + BadApple v2.1.0)"]
    Velocity --> SMP["SMP / Creative / Minigame Backends (Paper 26.4.1 + BadApple v2.1.0)"]
    Lobby <-->|"HikariCP Sync: Ranks, Economy, Social, Chat, Heartbeats"| Postgres[("PostgreSQL Database")]
    SMP <-->|"HikariCP Sync: Ranks, Economy, Social, Chat, Heartbeats"| Postgres
    Panel["Web Control Panel / Nodeyard"] <-->|"Bearer HTTP API v1 (:8787) + /setup Webhooks"| Lobby
    Panel <-->|"Bearer HTTP API v1 (:8787) + /setup Webhooks"| SMP
```

---

## Key Features

### Ranks, Permissions, Tracks & Ghost Owner
- **5 Progression Tracks (21 Default Ranks):** `users` (`Copper` → `Iron` → `Gold` → `Emerald` → `Diamond`), `creators` (`Twitch` → `YouTube` → `Partner`), `builders` (`JrBuilder` → `Builder` → `Architect`), `moderation` (`Trainee` → `Support` → `Mod` → `SeniorMod` → `Admin`), and `developers` (`JrDev` → `Developer` → `SeniorDev`), plus `Beta` (`badapple.maintenance.bypass`) and `Champion`.
- **Zero Surface Wildcards + Ghost `Server Owner`:** `"*"` is stripped from all visible groups; an invisible `Server Owner` ghost role (`/badapple owner <status|list|grant|revoke>`) grants `*` + `badapple.*` under the hood while displaying any assigned surface rank.
- **YAML, SQLite, or PostgreSQL (HikariCP):** Seamless per-server or multi-server cross-sync (`storage.type: yaml | sqlite | postgres`).
- **Zero Hard Dependencies:** Works completely standalone — **Vault** and **PlaceholderAPI** are optional soft-hooks registered automatically only if present.

### Server Fleet, `/setup` Wizard & Nodeyard Cloud Deployer
- **`/setup` Fleet Hub & First-Time Setup Wizard:** Automatically detects fresh installs and prompts admins/owners on join. View all deployed servers (from Nodeyard API, Velocity `GetServers`, or SQL heartbeats), click to connect, and configure Standalone vs. Velocity Multi-Server topology, Server Profile, and PostgreSQL sync with a live JDBC test.
- **Nodeyard Auto-Connected Deployer (`/setup deploy`):** When linked to Nodeyard (`nodeyard-link.yml` or `/setup link`), inspects live license quota (`Instances`, `vCPUs`, `RAM`, `Disk`) and deploys auto-connected Paper or Velocity servers directly from in-game.

### Visual Admin, NPC Studio & World Builder
- **`/admin` — Server Admin Portal:** Toggle Maintenance Mode, World PvP, Whitelist, Difficulty, Day/Night/Weather, Global Cosmetics, Join/Quit Announcements, Server Mode (`Lobby` / `SMP` / `Creative` / `Minigame`), Cross-Server Chat, Cross-Version Bridges, Staff 2FA, Vanilla OP Lock, and shortcuts to `/setup`, `/serverbio`, and `/tablist`.
- **`/worldsetup` (`/ws`, `/buildmode`) & `/npc` Studio:** Crash-safe inventory stashing & hotbar builder wands for placing, editing, and moving **Mannequin / Villager / Mob NPCs**, **Coin Shops**, and **`/quests` Story Quests**.
- **`/serverbio` & `/tablist` (`/tabname`):** MiniMessage 2-line server list MOTD & max-slot customizer plus dynamic tablist header/footer & custom player tab names.
- **`/chatmenu` (`/chat`, `/cm`) — Chat Management & Styling:**
  - Global chat lock/mute, chat clear, configurable slowmode (`0–300s`), anti-spam flood/duplicate guard, `@mentions` ping chime, and an interactive **Blocked Words Filter** GUI.
  - Live styling for server tags (`{server}`), separators, name colors, message colors, join/quit templates (`{player}`), safe player colors/gradients (`badapple.chat.color`), and 4 one-click style presets + live preview.
- **`/plugins` (`/pl`) — In-Game Modrinth Plugin Manager & Config Editor:** Search and browse Modrinth plugins directly from an inventory GUI, install or update jars, inspect plugin metadata, toggle booleans or edit `config.yml` values in chat, and safely remove jars.
- **`/admin` → Cross-Version & Bridges:** 1-click Modrinth installer/updater for **ViaVersion**, **ViaBackwards**, **ViaRewind**, and **Geyser-Spigot**.
- **`/dev` — Developer Console:** Inspect HikariCP/SQLite/PostgreSQL status & table row counts, JVM heap & GC metrics, loaded worlds, HTTP API status, and verbose debug logging (`verbose-log.txt`).

### Social Hub, Collectibles, Lobby Mode & Security
- **`/myprofile`, `/collectibles` & `/store`:** Player Hub (language, standing, quests, achievements, social links), Lobby hats/outfits/gadgets & custom following **Pets**, and progressive F2P Coin rank upgrades in `/store`.
- **Cross-Server Social Suite:** `/friend`, `/party` (`/pc`), and `/guild` (`/gc`) synced across SQLite/PostgreSQL.
- **Staff Security:** Optional **`/2fa`** PIN verification per login, default-off **Vanilla OP Security Lock**, and **`/testing <group|off>`** (`/su`) local-only group simulator.

### Network, Lobby Mode, & Player Experience
- **Velocity Integration & Live `/compass`:** Dynamic `server-selector` from `config.yml` enriched with live `badapple_servers` PostgreSQL heartbeats showing **Online/Offline**, player count, and **TPS**.
- **Lobby Mode:** Automatically sets Adventure mode, persistent double-jump + optional Speed II, player visibility toggles (`/prefs`), and hotbar items (**Cosmetics** slot 0, **Server Selector** slot 4, **Preferences** slot 8).
- **Cross-Server Chat, Staff Chat (`/sc`), Private Messages (`/msg`, `/r`), & Global Broadcasts (`/broadcast`):** Relayed asynchronously via PostgreSQL when enabled.
- **Economy & Cosmetics Shop:** `/bal`, `/pay`, `/baltop`, plus `/cosmetics` with particle trails, wings, and coin unlocks.
- **Moderation & Staff Tools:** Network-wide bans enforced at `AsyncPlayerPreLoginEvent`, `/punishmenu`, `/unban`, `/profile <player>` (or staff click on player names in chat), `/vanish`, `/fly` (persisted across joins), `/gamemode`, `/nickname`, `/tp`, `/tpa`, `/tpaccept`, `/tpdeny`, `/spawn`, `/setspawn`, `/ping`, and `/help` (categorized, clickable Adventure pages).
- **Async Chunk Pre-Generation (`/chunkmenu`):** Persistent spiral chunk pre-generator with TPS throttling (`min-tps`), pause/resume/cancel, and memory-retention toggle.

### Authenticated HTTP API v1
- Built-in lightweight HTTP server bound to `127.0.0.1:8787` by default (place behind an HTTPS reverse proxy).
- SHA-256 hashed Bearer tokens (`api-key.yml`), `/api` key management (`generate`, `rotate`, `revoke`, `url`), automated `api.provisioning-key` bootstrap, CORS allowlist, and full endpoints for server health/heartbeats, players, groups, tracks, economy, punishments, broadcasts, and runtime settings.
- Full specification: **[docs/API.md](docs/API.md)**

---

## Screenshots

| Lobby & Tablist (`BADAPPLE` + Coins) | `/admin` Server Portal |
| :---: | :---: |
| ![Lobby & Tablist](assets/screenshots/01-lobby-tablist.png) | ![Admin Portal](assets/screenshots/02-admin-portal.png) |
| **`/chatmenu` Chat Manager & Styling** | **`/plugins` Live Modrinth Browser** |
| ![Chat Manager](assets/screenshots/03-chat-manager.png) | ![Modrinth Browser](assets/screenshots/04-modrinth-plugins-gui.png) |
| **`/groupmenu` Rank & Permission Manager** | **`/compass` Live Velocity Server Selector** |
| ![Group Manager](assets/screenshots/05-group-manager.png) | ![Server Selector](assets/screenshots/06-server-selector.png) |
| **`/cosmetics` Shop & Particle Effects** | **Interactive `/help` & Styled Chat Preview** |
| ![Cosmetics](assets/screenshots/07-cosmetics-menu.png) | ![Help & Chat](assets/screenshots/08-chat-and-help.png) |

---

## Commands & Permissions

| Command | Aliases | Permission | Description |
| --- | --- | --- | --- |
| `/help [category\|page]` | `/badapplehelp` | *None* | Categorized, clickable command reference |
| `/ping [player]` | — | *None* | View your or all online players' ping |
| `/bal [player]` | `/balance`, `/coins` | *None* | Check coin balance |
| `/pay <player> <amount>` | — | *None* | Send coins to another player |
| `/baltop` | — | *None* | View top coin balances |
| `/spawn` | — | *None* | Teleport to server spawn |
| `/msg <player> <msg>` | `/tell`, `/w`, `/whisper` | *None* | Send a cross-server private message |
| `/r <msg>` | `/reply` | *None* | Reply to the last private message |
| `/tpa <player>` | — | *None* | Request to teleport to a staff member |
| `/myprofile [player]` | `/me`, `/myaccount` | *None* | Open Player Hub (Language, Standing, Quests, Social) |
| `/collectibles [tab]` | `/wardrobe`, `/pets`, `/gadgets` | *None* | Equip Lobby hats, outfits, gadgets & custom pets |
| `/quests` | `/quest`, `/q` | *None* | View active and available story quests |
| `/store` | `/ranks`, `/perks`, `/rankstore` | *None* | View Rank Store & progressive F2P Coin upgrades |
| `/friend <subcommand>` | `/friends`, `/f` | *None* | Manage cross-server Friends list |
| `/party <subcommand>` | `/p` (`/pc` chat) | *None* | Manage cross-server Party & leader warps |
| `/guild <subcommand>` | `/clan`, `/g` (`/gc` chat) | *None* | Manage cross-server Guild / Clan & bank |
| `/tabname [name\|clear]` | `/mytabname`, `/settabname` | *None* | Set or clear your custom tablist name |
| `/cosmetics` | — | `badapple.cosmetics` | Open Cosmetics GUI & coin shop |
| `/compass` | — | `badapple.tp` | Open live Velocity Server Selector |
| `/sc [message]` | `/staffchat` | `badapple.staffchat` | Toggle or send cross-server staff chat |
| `/2fa <subcommand>` | `/twofa`, `/staff2fa` | `badapple.2fa` | Manage staff 2FA PIN verification |
| `/profile <player>` | `/playerprofile`, `/inspect` | `badapple.punish` | Open staff player inspection GUI |
| `/punishmenu` | — | `badapple.punish` | Open moderation & punishment GUI |
| `/unban <player>` | — | `badapple.punish` | Unban a player across the network |
| `/tp [player]` | — | `badapple.tp` | Staff teleport GUI or direct teleport |
| `/tpaccept` / `/tpdeny` | — | `badapple.tp` | Accept or deny `/tpa` requests |
| `/vanish` | — | `badapple.vanish` | Toggle spectator-aware vanish |
| `/fly [player] [on\|off]` | — | `badapple.fly` (`badapple.fly.other`) | Toggle persistent flight |
| `/gamemode <mode> [player]` | — | `badapple.gamemode` (`badapple.gamemode.other`) | Change gamemode |
| `/nickname <nick\|clear> [player]` | `/nick` | `badapple.nickname` (`badapple.nickname.other`) | Set or clear display nickname |
| `/broadcast <message>` | — | `badapple.broadcast` | Send server-wide announcement |
| `/admin` | `/badappleadmin`, `/baadmin` | `badapple.admin` | Open Server Admin Portal GUI |
| `/setup [subcommand]` | — | `badapple.setup` | Server Fleet Hub, Setup Wizard & Nodeyard Deployer |
| `/worldsetup [on\|off]` | `/buildmode`, `/ws` | `badapple.worldsetup` | Toggle World Builder mode & hotbar tools |
| `/npc [subcommand]` | `/npcs`, `/badapplenpc` | `badapple.npc` | Open NPC, Shop & Quest Studio |
| `/serverbio [subcommand]` | `/motd`, `/motdmenu`, `/biomenu` | `badapple.admin` | Customize server list MOTD & max player slots |
| `/tablist [subcommand]` | `/tabmenu`, `/tabconfig` | `badapple.tablist` | Open Tablist Manager GUI & custom tab names |
| `/testing <group\|off>` | `/su` | `badapple.testing` | Simulate another group with local-only `(testing)` prefix |
| `/chatmenu [clear\|mute\|slow\|preview]` | `/chat`, `/chatconfig`, `/cm` | `badapple.chat` | Open Chat Management & Styling GUI |
| `/group <subcommand>` | — | `badapple.group` | CLI group & permission management |
| `/groupmenu` | — | `badapple.group` | Visual Group Manager GUI |
| `/plugins` | `/pluginmenu`, `/pl`, `/plmenu` | `badapple.admin` | Modrinth Plugins Manager & YAML Config GUI |
| `/setspawn` | — | `badapple.admin` | Set the server/lobby spawn location |
| `/chunkmenu` | — | `badapple.chunkpregeneration` | Open async Chunk Pre-Generation GUI |
| `/chunkpregeneration` | `/chunkpregen`, `/pregen` | `badapple.chunkpregeneration` | CLI chunk pregen status/pause/resume/cancel |
| `/api [status\|generate\|rotate\|revoke\|url]` | — | `badapple.api` | Manage HTTP API v1 bearer key & public URL |
| `/badapple <reload\|version\|admin\|owner>` | `/ba` | `badapple.admin` | Reload config/groups or manage Ghost `Server Owner` |
| `/dev` | `/devmenu`, `/badeveloper` | `badapple.dev` | Open Developer Console (SQL, JVM, API, Debug) |

Additional permission nodes:
- `badapple.chat.color`: Allows safe `&` colors, hex codes, `<gradient:...>`, and `<rainbow>` tags in chat (click/hover tags are stripped).
- `badapple.maintenance.bypass`: Allows joining while maintenance mode is enabled (granted to `Beta` and staff+).
- `badapple.bypass`: Bypasses chat mute, slowmode, anti-spam, word filter, and maintenance kick.
- `badapple.*`: Wildcard granting all BadApple permissions.

---

## Requirements & Quick Start

- **Server:** Paper or Purpur **26.4.1** (Mojang-mapped natively — zero `PluginRemapper` delay on startup).
- **Java:** **Java 25** (recommended JVM flags: `-XX:+UseCompactObjectHeaders` with Paper G1GC flags).
- **Optional:** Velocity proxy, PostgreSQL (for multi-server sync), Vault, PlaceholderAPI, ViaVersion/ViaBackwards, Geyser-Spigot.

1. Download `BadApple-2.1.0.jar` from [GitHub Releases](https://github.com/Krumpy1337/BadApple/releases) and place it in `plugins/`.
2. Start your server to generate `plugins/BadApple/config.yml`, `groups/`, and `tracks/`.
3. Join the server and run `/setup` to launch the guided **Instance Setup Wizard** (or link your Nodeyard panel for cloud deploys).
4. Run `/admin`, `/chatmenu`, `/serverbio`, `/tablist`, or `/npc` in game to customize your network.

---

## Documentation & Links

- **[HTTP API v1 Reference](docs/API.md)**
- **[Modrinth Publishing Guide](docs/MODRINTH.md)**
- **[Changelog](CHANGELOG.md)**
- **[GitHub Wiki](https://github.com/Krumpy1337/BadApple/wiki)** (`wiki/Home.md`, `wiki/Configuration.md`, `wiki/Command-Reference.md`, `wiki/Features.md`, `wiki/HTTP-API.md`)

Maintainer: [Krumpy1337](https://github.com/Krumpy1337)
