# Configuration

## Folder Layout
```text
plugins/BadApple/
├── config.yml
├── api-key.yml
├── badapple.db        # When storage.type = sqlite
├── pregeneration.yml
├── groups/            # Copper.yml, Iron.yml, Gold.yml, Emerald.yml, Diamond.yml, Mod.yml, Admin.yml, Developer.yml
├── tracks/            # users.yml, staff.yml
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
