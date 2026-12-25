# Publishing BadApple on Modrinth

Use this checklist to publish **BadApple v2.0.0** on [Modrinth](https://modrinth.com) and enable automatic publishing for all future GitHub releases.

---

## 1. Icon & Gallery Images

All Modrinth media assets are ready in `assets/`:

- **Project Icon** (`384x384`, `247,649` bytes — under Modrinth's 256 KiB limit):
  `C:\Users\cjcot\IdeaProjects\BadApple\assets\icon.png`
- **Hero Banner** (featured in description):
  `C:\Users\cjcot\IdeaProjects\BadApple\assets\banner.png`
- **Gallery Screenshots** (`C:\Users\cjcot\IdeaProjects\BadApple\assets\screenshots\`):
  1. `01-lobby-tablist.png` — **Lobby HUD & Custom Tablist** (*"Weight-sorted tablist showing rank prefix, group, coins, ping, and Lobby hotbar items."*)
  2. `02-admin-portal.png` — **`/admin` Server Portal** (*"Manage maintenance, PvP, whitelist, difficulty, server mode, cross-server chat, and 1-click Modrinth bridges."*)
  3. `03-chat-manager.png` — **`/chatmenu` Chat Manager & Styling** (*"Global chat lock, slowmode, anti-spam, blocked words filter, safe MiniMessage player colors, and presets."*)
  4. `04-modrinth-plugins-gui.png` — **`/plugins` Live Modrinth Browser** (*"Search, browse, install, update, and configure plugins directly inside Minecraft."*)
  5. `05-group-manager.png` — **`/groupmenu` Rank & Permission Manager** (*"Create ranks, edit prefixes/weights/inheritance, and toggle plugin permissions visually."*)
  6. `06-server-selector.png` — **`/compass` Live Velocity Server Selector** (*"Dynamic server switcher enriched with live PostgreSQL heartbeats, player counts, and TPS."*)
  7. `07-cosmetics-menu.png` — **`/cosmetics` Shop & Effects** (*"Unlock and equip particle trails and wings with server coins."*)
  8. `08-chat-and-help.png` — **Interactive `/help` & Styled Chat** (*"Categorized, clickable Adventure command reference and cross-server chat formatting."*)

---

## 2. Copy-Paste Modrinth Project Fields

- **Name:** `BadApple`
- **Summary** *(128 chars max)*:
  `All-in-one Paper/Velocity suite: GUI admin & chat portals, SQL rank sync, Modrinth plugin manager, cosmetics, economy & HTTP API.`
- **Categories:** `Administration`, `Chat`, `Economy`, `Management`, `Utility`
- **Loaders:** `Paper`, `Purpur`, `Spigot`
- **Game Versions:** `26.4.1` *(also supports older clients via ViaVersion/ViaBackwards)*
- **Optional Dependencies:** `Vault`, `PlaceholderAPI`, `ViaVersion`, `ViaBackwards`, `Geyser`
- **Source URL:** `https://github.com/Krumpy1337/BadApple`
- **Wiki URL:** `https://github.com/Krumpy1337/BadApple/wiki`
- **Issues URL:** `https://github.com/Krumpy1337/BadApple/issues`

### Modrinth Description Body

```markdown
![BadApple Banner](https://raw.githubusercontent.com/Krumpy1337/BadApple/master/assets/banner.png)

# BadApple — All-in-One Paper & Velocity Network Suite

**BadApple** replaces half a dozen separate plugins with one zero-dependency, GUI-first suite built natively for **Java 25** and **Paper 26.4.1** (Mojang-mapped for zero startup remap delay).

## Highlights

- **Visual `/admin` Portal:** Toggle Maintenance, PvP, Whitelist, Difficulty, Day/Night/Weather, Global Cosmetics, Server Mode (`Lobby` / `SMP` / `Creative` / `Minigame`), Cross-Server Chat, and 1-click Modrinth installers for **ViaVersion, ViaBackwards, ViaRewind, & Geyser**.
- **Interactive `/chatmenu`:** Global chat lock/mute, chat clear, slowmode (`0–300s`), anti-spam flood/duplicate guard, **Blocked Words Filter GUI**, `@mentions` chimes, safe player colors/gradients (`badapple.chat.color`), custom formats, and 4 one-click style presets.
- **In-Game `/plugins` Modrinth Manager:** Search, browse, install, update, configure (`config.yml` editor), and remove plugins without leaving Minecraft.
- **Ranks, Tracks & Cross-Server PostgreSQL Sync:** YAML, SQLite, or PostgreSQL (HikariCP) sync for ranks, permissions, economy, bans, chat, staff chat, PMs, broadcasts, and live `/compass` server heartbeats.
- **Lobby Mode & Player Tools:** Adventure mode, double-jump, Speed II, player visibility preferences, `/cosmetics` coin shop, `/bal`/`/pay`/`/baltop`, `/profile`, `/punishmenu`, `/chunkmenu` async pre-generator, `/dev` SQL/JVM console, and `/help`.
- **Authenticated HTTP API v1:** Localhost REST API behind SHA-256 Bearer tokens for web control panels.
- **Zero Hard Dependencies:** Vault and PlaceholderAPI are optional soft-hooks.
```

---

## 3. Initial Modrinth Upload (3 Steps)

1. **Create the Modrinth Project:**
   - Go to [modrinth.com/dashboard/projects](https://modrinth.com/dashboard/projects) → **Create a project**.
   - Choose a license on Modrinth (e.g., `MIT`, `GPL-3.0`, or `All Rights Reserved`).
   - Upload `BadApple-2.0.0.jar` from your [GitHub Release v2.0.0](https://github.com/Krumpy1337/BadApple/releases/tag/v2.0.0) and submit it for Modrinth's initial moderation review.
2. **Create a Modrinth Personal Access Token:**
   - In Modrinth **Account Settings → Personal Access Tokens**, generate a token (`mrp_...`) with `CREATE_VERSION` scope.
3. **Add GitHub Repository Secrets:**
   - In `github.com/Krumpy1337/BadApple` → **Settings → Secrets and variables → Actions**, add:
     - `MODRINTH_TOKEN`: your `mrp_...` token
     - `MODRINTH_PROJECT_ID`: your Modrinth project ID (from the project's sidebar)
   - From then on, every new GitHub Release (`Release → Publish`) will automatically build with Java 25 and publish the jar to Modrinth via [`.github/workflows/publish.yml`](../.github/workflows/publish.yml).
