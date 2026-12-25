# Command Reference

## General Commands
| Command | Aliases | Permission | Description |
| --- | --- | --- | --- |
| `/help [category\|page]` | `/badapplehelp` | *None* | Categorized, clickable command reference |
| `/ping [player]` | — | *None* | Show your or all online players' ping |
| `/bal [player]` | `/balance`, `/coins` | *None* | Check coin balance |
| `/pay <player> <amount>` | — | *None* | Send coins to another player |
| `/baltop` | — | *None* | View top coin balances |
| `/spawn` | — | *None* | Teleport to server spawn |
| `/msg <player> <msg>` | `/tell`, `/w`, `/whisper` | *None* | Send a cross-server private message |
| `/r <msg>` | `/reply` | *None* | Reply to your last private message |
| `/tpa <player>` | — | *None* | Request teleport to a staff member |
| `/cosmetics` | — | `badapple.cosmetics` | Open Cosmetics GUI & coin shop |
| `/compass` | — | `badapple.tp` | Open live Velocity Server Selector |

## Staff Commands
| Command | Aliases | Permission | Description |
| --- | --- | --- | --- |
| `/sc [message]` | `/staffchat` | `badapple.punish` | Toggle or send cross-server staff chat |
| `/profile <player>` | `/playerprofile`, `/inspect` | `badapple.punish` | Open player staff profile GUI |
| `/punishmenu` | — | `badapple.punish` | Open moderation & punishment GUI |
| `/unban <player>` | — | `badapple.punish` | Unban a player across the network |
| `/tp [player]` | — | `badapple.tp` | Open staff teleport GUI or teleport to player |
| `/tpaccept` / `/tpdeny` | — | `badapple.tp` | Accept or deny `/tpa` requests |
| `/vanish` | — | `badapple.vanish` | Toggle spectator-aware vanish |
| `/fly [player] [on\|off]` | — | `badapple.fly` (`badapple.fly.other`) | Toggle persistent flight |
| `/gamemode <mode> [player]` | — | `badapple.gamemode` (`badapple.gamemode.other`) | Change gamemode |
| `/nickname <nick\|clear> [player]` | `/nick` | `badapple.nickname` (`badapple.nickname.other`) | Set or clear display nickname |
| `/broadcast <message>` | — | `badapple.broadcast` | Send server-wide announcement |

## Admin & Developer Commands
| Command | Aliases | Permission | Description |
| --- | --- | --- | --- |
| `/admin` | `/badappleadmin`, `/baadmin` | `badapple.admin` | Open Server Admin Portal GUI |
| `/chatmenu [clear\|mute\|slow\|preview]` | `/chat`, `/chatconfig`, `/cm` | `badapple.chat` | Open Chat Management & Styling GUI |
| `/group <subcommand>` | — | `badapple.group` | Manage groups, permissions, and players |
| `/groupmenu` | — | `badapple.group` | Open visual Group Manager GUI |
| `/plugins` | `/pluginmenu`, `/pl`, `/plmenu` | `badapple.admin` | Modrinth Plugins Manager & Config GUI |
| `/setspawn` | — | `badapple.admin` | Set server/lobby spawn location |
| `/chunkmenu` | — | `badapple.chunkpregeneration` | Open async Chunk Pre-Generation GUI |
| `/chunkpregeneration` | `/chunkpregen`, `/pregen` | `badapple.chunkpregeneration` | Control chunk pregen (`status\|pause\|resume\|cancel`) |
| `/api [status\|generate\|rotate\|revoke\|url]` | — | `badapple.api` | Manage HTTP API v1 bearer key & public URL |
| `/badapple <reload\|version\|admin>` | `/ba` | `badapple.admin` | Reload config, groups, and tracks |
| `/dev` | `/devmenu`, `/badeveloper` | `badapple.dev` | Open Developer Console (SQL, JVM, API) |

## Extra Permissions
- `badapple.chat.color` — Allow safe `&` colors, hex codes, `<gradient>`, and `<rainbow>` tags in chat.
- `badapple.bypass` — Bypass chat mute, slowmode, anti-spam, word filter, and maintenance mode.
- `badapple.*` — Grants all BadApple permissions.
