# BadApple HTTP API v1

BadApple embeds a lightweight authenticated HTTP API (`com.sun.net.httpserver.HttpServer`) for external control panels, monitoring dashboards, and server provisioning automation.

## Security & Deployment

- **Bind to localhost:** Keep `api.bind-address: "127.0.0.1"` and `api.port: 8787` in `plugins/BadApple/config.yml`. Always place a TLS reverse proxy (Nginx, Caddy, Cloudflare Tunnel) in front of it for remote access.
- **Bearer Authentication:** All endpoints except `GET /v1/health` and `OPTIONS *` require:
  ```http
  Authorization: Bearer ba_<43-char-base64url-token>
  ```
- **SHA-256 Storage:** Only the SHA-256 hash of the active token is persisted in `plugins/BadApple/api-key.yml`. The raw key is shown once on `/api generate` or `/api rotate`.
- **Automated Provisioning:** Hosting panels can pre-seed `api.provisioning-key` in `config.yml` before first boot (only accepted if `api-key.yml` does not exist yet). BadApple hashes it on startup and clears `api.provisioning-key` from `config.yml`.
- **CORS:** Configure `api.allowed-origins` in `config.yml` (list of origins or `["*"]`).
- **Rate / Payload Limits:** Request bodies are capped at `16 KiB`. Main-thread Bukkit calls time out after `10s` with `503 server_busy`.

---

## Error Responses

| HTTP Status | JSON Body | Meaning |
| --- | --- | --- |
| `400` | `{"error":"<reason>"}` | Invalid JSON, missing/invalid field, `group_already_exists`, `group_not_found`, `player_not_found`, `player_not_online`, `invalid_settings` |
| `401` | `{"error":"unauthorized"}` | Missing or invalid Bearer token |
| `404` | `{"error":"not_found"}` | Unknown endpoint path |
| `405` | `{"error":"method_not_allowed"}` | Unsupported HTTP method (only `GET`, `POST`, `OPTIONS`) |
| `500` | `{"error":"<message>"}` | Unexpected server error |
| `503` | `{"error":"server_busy"}` | Server main thread did not respond within 10 seconds |

---

## `GET` Endpoints

### `GET /v1/health` *(Unauthenticated)*
```json
{
  "ok": true,
  "status": "ok",
  "plugin": "BadApple",
  "apiVersion": "v1"
}
```

### `GET /v1/server`
Returns local server metrics, runtime settings, and live PostgreSQL cluster heartbeats (`servers`).
```json
{
  "name": "Paper",
  "version": "1.26.4-90-...",
  "onlinePlayers": 4,
  "maxPlayers": 50,
  "tps": 20.0,
  "uptimeMillis": 842103,
  "proxyType": "velocity",
  "serverName": "Lobby",
  "serverMode": "lobby",
  "maintenance": false,
  "crossServerChat": true,
  "chatMuted": false,
  "chatSlowmodeSeconds": 0,
  "networkOnlinePlayers": 12,
  "servers": [
    { "name": "Lobby", "mode": "lobby", "onlinePlayers": 4, "maxPlayers": 50, "tps": 20.0, "online": true },
    { "name": "SMP", "mode": "smp", "onlinePlayers": 8, "maxPlayers": 20, "tps": 19.98, "online": true }
  ],
  "memory": { "usedBytes": 536870912, "maxBytes": 2147483648 }
}
```

### `GET /v1/players`
Returns online players with `name`, `uuid`, `world`, `group`, `prefix`, `suffix`, `coins`, `vanished`, `muted`, `ping`.

### `GET /v1/groups`
Returns all configured rank groups with `name`, `prefix`, `parent`, `weight`, `permissions`, `cosmetics`, `track`.

### `GET /v1/tracks`
Returns progression tracks (`users`, `creators`, `builders`, `moderation`, `developers`).

### `GET /v1/setup`
Returns the instance's `/setup` state and Nodeyard webhook link status (the bearer `token` is never exposed).
```json
{
  "setupCompleted": true,
  "setupDismissed": false,
  "serverName": "smp",
  "serverMode": "smp",
  "proxyType": "velocity",
  "storageType": "postgres",
  "nodeyardLinked": true,
  "nodeyardInstanceId": "inst-200",
  "nodeyardWebhookUrl": "https://nodeyard.krumpy.xyz/api/webhooks/badapple"
}
```

### `GET /v1/economy`
Returns the top 15 coin balances (`{"top":[{"uuid":"...","name":"...","coins":500}]}`). Requires SQLite or PostgreSQL storage.

### `GET /v1/punishments`
Returns the 50 most recent punishment records (`id`, `targetUuid`, `targetName`, `actorName`, `action`, `reason`, `expiresAt`, `createdAt`, `active`).

### `GET /v1/pregeneration`
Returns async chunk pre-generation state (`active`, `running`, `paused`, `world`, `centerX`, `centerZ`, `radius`, `progress`, `total`, `percent`, `keepLoaded`).

---

## `POST` Mutations

All successful `POST` calls return `{"success":true,"result":{...}}`.

| Endpoint | Request Body | Notes |
| --- | --- | --- |
| `POST /v1/groups/create` | `{"name":"VIP"}` | Creates a new rank group |
| `POST /v1/groups/delete` | `{"name":"VIP"}` | Deletes an existing group |
| `POST /v1/groups/prefix` | `{"name":"VIP","prefix":"&6[VIP] "}` | Updates prefix & refreshes tab |
| `POST /v1/groups/weight` | `{"name":"VIP","weight":25}` | Updates weight & refreshes tab |
| `POST /v1/groups/parent` | `{"name":"VIP","parent":"Copper"}` | Sets parent group (`""` to clear) |
| `POST /v1/groups/permissions` | `{"name":"VIP","action":"add\|remove","permission":"badapple.fly"}` | Adds or removes permission node |
| `POST /v1/players/group` | `{"player":"Steve","group":"Admin"}` | Works for online or cached offline players |
| `POST /v1/players/promote` | `{"player":"Steve","track":"users"}` | Promotes online player along track |
| `POST /v1/players/demote` | `{"player":"Steve","track":"users"}` | Demotes online player along track |
| `POST /v1/players/coins` | `{"player":"Steve","action":"set\|add","amount":250}` | Works offline when SQLite/Postgres enabled |
| `POST /v1/players/mute` | `{"player":"Steve","muted":true,"reason":"Spam","durationSeconds":300}` | `durationSeconds` optional (`0` = permanent) |
| `POST /v1/players/kick` | `{"player":"Steve","reason":"Restarting"}` | Requires online player |
| `POST /v1/players/ban` | `{"player":"Steve","reason":"Griefing","durationSeconds":0}` | Network ban + kicks if online |
| `POST /v1/players/unban` | `{"player":"Steve"}` | Pardons Bukkit ban + expires SQL ban |
| `POST /v1/server/broadcast` | `{"message":"Event starting!","global":true}` | `global: true` relays across Postgres servers |
| `POST /v1/server/settings` | `{"maintenance":false,"crossServerChat":true,"chatMuted":false,"chatSlowmodeSeconds":5}` | Any subset of the 4 fields; syncs to Postgres |
| `POST /v1/pregeneration` | `{"action":"pause\|resume\|cancel"}` | Controls active chunk pre-gen task |
| `POST /v1/nodeyard/link` | `{"webhookUrl":"https://...","token":"...","instanceId":"inst-200"}` | Links Nodeyard webhook to `/setup` (saves `nodeyard-link.yml`) |
| `POST /v1/nodeyard/unlink` | `{}` | Removes Nodeyard webhook link |
| `POST /v1/setup/apply` | `{"serverName":"smp","serverMode":"smp","proxyType":"velocity","markCompleted":true}` | Applies instance topology/profile and marks `/setup` complete |

---

## Nodeyard Webhook Integration (`/setup` Cloud Deployer)

When linked via `POST /v1/nodeyard/link`, `/setup link <url> <token>`, or `plugins/BadApple/nodeyard-link.yml` (hot-reloaded automatically), BadApple sends authenticated `Authorization: Bearer <token>` requests to:
- `GET <webhookUrl>/status` — Fetches license `quota` and owner's `servers` fleet list.
- `POST <webhookUrl>/deploy` — Dispatches auto-connected Paper/Velocity server deployments.
- `POST <webhookUrl>/attach-velocity` — Attaches the current server to an existing or newly deployed Velocity proxy.

### Example `curl`
```bash
curl -s -X POST http://127.0.0.1:8787/v1/server/settings \
  -H "Authorization: Bearer ba_your_token_here" \
  -H "Content-Type: application/json" \
  -d '{"chatMuted":false,"chatSlowmodeSeconds":3}'
```
