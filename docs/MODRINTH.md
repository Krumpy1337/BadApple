# Publishing BadApple on Modrinth

Use this checklist to publish **BadApple v2.0.0** on [Modrinth](https://modrinth.com) and enable automatic publishing for all future GitHub releases.

---

## 1. Copy-Paste Modrinth Project Fields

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

## 2. Initial Modrinth Upload (3 Steps)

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
