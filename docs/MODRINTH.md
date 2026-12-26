# Publishing BadApple on Modrinth

Use this checklist to publish **BadApple v2.1.0** on [Modrinth](https://modrinth.com) and enable automatic publishing for all future GitHub releases.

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

- **Visual `/admin` Portal & `/setup` Fleet Manager:** Toggle Maintenance, PvP, Whitelist, Difficulty, Day/Night/Weather, Global Cosmetics, Server Mode (`Lobby` / `SMP` / `Creative` / `Minigame`), Cross-Server Chat, Staff 2FA, Vanilla OP Lock, and 1-click Modrinth installers for **ViaVersion, ViaBackwards, ViaRewind, & Geyser**. Manage deployed servers, run the First-Time Setup Wizard, and deploy auto-connected servers via Nodeyard webhooks in `/setup`.
- **`/worldsetup` & `/npc` Studio:** Crash-safe hotbar builder mode (`/worldsetup`) for placing **Mannequin / Villager / Mob NPCs**, **Coin Shops**, and **`/quests` Story Quests**.
- **5-Track Ranks, Ghost `Server Owner` & Progressive `/store`:** `users`, `creators`, `builders`, `moderation`, and `developers` tracks plus `Beta` (maintenance bypass) and `Champion`; zero `"*"` on surface groups with an invisible `Server Owner` ghost role (`/badapple owner`); F2P Coin rank upgrades in `/store`.
- **Player Hub (`/myprofile`), Collectibles & Social Suite:** Multi-language Player Hub, Lobby hats/outfits/gadgets, custom following **Pets** (`/collectibles`), plus cross-server `/friend`, `/party` (`/pc`), and `/guild` (`/gc`).
- **Branding & Chat (`/chatmenu`, `/serverbio`, `/tablist`):** Global chat lock/mute, slowmode, anti-spam, blocked words filter, `@mentions`, 4 presets, Hypixel-style 2-line server MOTD & slot presets, and custom tablist headers/footers/names.
- **In-Game `/plugins` Modrinth Manager:** Search, browse, install, update, configure (`config.yml` editor), and remove plugins without leaving Minecraft.
- **Authenticated HTTP API v1:** Localhost REST API behind SHA-256 Bearer tokens for web control panels and Nodeyard webhook linking.
- **Zero Hard Dependencies:** Vault and PlaceholderAPI are optional soft-hooks.
```

---

## 3. Automated GitHub Release -> Modrinth Publishing

Modrinth auto-publishing is configured on [Krumpy1337/BadApple](https://github.com/Krumpy1337/BadApple) (`MODRINTH_PROJECT_ID`: `WBjuXEVa`, `MODRINTH_TOKEN` stored in GitHub Actions Secrets):

1. Every time a new **GitHub Release** is published, [`.github/workflows/publish.yml`](../.github/workflows/publish.yml) downloads the attached `.jar` asset (or builds `target/BadApple-*.jar` with Java 25 & Maven) and publishes it to [Modrinth](https://modrinth.com/plugin/badapple-krumpy1337) with the GitHub Release title, version tag, and changelog.
2. You can also trigger **Actions -> Build & Publish BadApple -> Run workflow** with an existing `release_tag` (e.g. `v2.0.0`) to re-sync a release to Modrinth on demand.
