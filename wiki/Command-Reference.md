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

## Staff Commands
| Command | Aliases | Permission | Description |
| --- | --- | --- | --- |
| `/sc [message]` | `/staffchat` | `badapple.staffchat` | Toggle or send cross-server staff chat |
| `/2fa <subcommand>` | `/twofa`, `/staff2fa` | `badapple.2fa` | Manage staff 2FA PIN verification |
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
| `/setup [subcommand]` | — | `badapple.setup` | Server Fleet Hub, Setup Wizard & Nodeyard Deployer |
| `/worldsetup [on\|off]` | `/buildmode`, `/ws` | `badapple.worldsetup` | Toggle World Builder mode & hotbar tools |
| `/npc [subcommand]` | `/npcs`, `/badapplenpc` | `badapple.npc` | Open NPC, Shop & Quest Studio |
| `/serverbio [subcommand]` | `/motd`, `/motdmenu`, `/biomenu` | `badapple.admin` | Customize server list MOTD & max player slots |
| `/tablist [subcommand]` | `/tabmenu`, `/tabconfig` | `badapple.tablist` | Open Tablist Manager GUI & custom tab names |
| `/testing <group\|off>` | `/su` | `badapple.testing` | Simulate another group with local-only `(testing)` prefix |
| `/chatmenu [clear\|mute\|slow\|preview]` | `/chat`, `/chatconfig`, `/cm` | `badapple.chat` | Open Chat Management & Styling GUI |
| `/group <subcommand>` | — | `badapple.group` | Manage groups, permissions, and players |
| `/groupmenu` | — | `badapple.group` | Open visual Group Manager GUI |
| `/plugins` | `/pluginmenu`, `/pl`, `/plmenu` | `badapple.admin` | Modrinth Plugins Manager & YAML Config GUI |
| `/setspawn` | — | `badapple.admin` | Set server/lobby spawn location |
| `/chunkmenu` | — | `badapple.chunkpregeneration` | Open async Chunk Pre-Generation GUI |
| `/chunkpregeneration` | `/chunkpregen`, `/pregen` | `badapple.chunkpregeneration` | Control chunk pregen (`status\|pause\|resume\|cancel`) |
| `/api [status\|generate\|rotate\|revoke\|url]` | — | `badapple.api` | Manage HTTP API v1 bearer key & public URL |
| `/badapple <reload\|version\|admin\|owner>` | `/ba` | `badapple.admin` | Reload config/groups or manage Ghost `Server Owner` |
| `/dev` | `/devmenu`, `/badeveloper` | `badapple.dev` | Open Developer Console (SQL, JVM, API, Debug) |

## Extra Permissions
- `badapple.chat.color` — Allow safe `&` colors, hex codes, `<gradient>`, and `<rainbow>` tags in chat.
- `badapple.maintenance.bypass` — Allow joining while maintenance mode is enabled (`Beta` & staff+).
- `badapple.bypass` — Bypass chat mute, slowmode, anti-spam, word filter, and maintenance mode.
- `badapple.*` — Grants all BadApple permissions.
