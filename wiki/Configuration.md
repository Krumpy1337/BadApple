# Configuration

## Folder Layout
```text
plugins/BadApple/
├── config.yml
├── api-key.yml
├── setup-state.yml    # First-time /setup wizard state
├── nodeyard-link.yml  # Nodeyard webhook URL, token & instanceId
├── badapple.db        # When storage.type = sqlite
├── pregeneration.yml
├── npcs.yml
├── shops.yml
├── quests.yml
├── verbose-log.txt    # When debug.verbose = true
├── groups/            # 21 default ranks across 5 tracks + Beta & Champion
├── tracks/            # users.yml, creators.yml, builders.yml, moderation.yml, developers.yml
├── players/
└── config/
```

## Storage Backends (`yaml` | `sqlite` | `postgres`)
```yaml
storage:
  type: "sqlite" # yaml | sqlite | postgres
  sqlite:
    file: "badapple.db"
  postgres:
    host: "127.0.0.1"
    port: 5432
    database: "badapple"
    username: "badapple"
    password: ""
    ssl: false
  sync-interval-seconds: 10
```
Use `postgres` across Velocity-linked backends to sync groups, tracks, coins, bans/punishments, runtime settings, cross-server chat, and live `/compass` heartbeats.

## Chat Management & Styling (`/chatmenu`)
```yaml
chat:
  cross-server: false
  muted: false
  slowmode-seconds: 0
  anti-spam: true
  mentions: true
  show-nicknames: true
  allow-player-colors: false
  server-tag-format: "&8[&b{server}&8] "
  separator: " &a>> "
  name-color: "&f"
  message-color: "&f"
  blocked-words: []
```

## Velocity & Dynamic Server Selector
```yaml
proxy:
  type: "velocity"

server:
  name: "lobby"
  mode: "lobby" # lobby | smp | creative | minigame

server-selector:
  title: "&8Server Selector"
  rows: 3
  show-cosmetics-shortcut: true
  cosmetics-slot: 13
  servers:
    smp:
      server: "smp"
      name: "&aSMP"
      material: "GRASS_BLOCK"
      slot: 11
      lore:
        - "&7Connect to the Survival SMP server"
        - "&eClick to join."
```
When `storage.type` is `sqlite` or `postgres`, `/compass` appends live `● Online (X/Y • TPS)` or `● Offline` badges from `badapple_servers`.

## Setup, Security & Branding Blocks
```yaml
setup:
  completed: false
  dismissed: false

security:
  staff-2fa-enabled: false
  allow-vanilla-op: false
  server-owners:
    - "9cx_"

server-bio:
  enabled: true
  center-lines: true
  max-players: 1000

tablist:
  enabled: true
  refresh-seconds: 5

store:
  allow-coin-upgrades: true
```
