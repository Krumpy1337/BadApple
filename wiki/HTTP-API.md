# HTTP API v1

BadApple embeds an authenticated HTTP API (`127.0.0.1:8787` by default) for external control panels and monitoring dashboards. Always place a TLS reverse proxy in front of it for remote access.

## Authentication
- Run `/api` (or `/api generate`) as an operator to generate a `ba_...` Bearer token. Only its SHA-256 hash is saved in `plugins/BadApple/api-key.yml`.
- Hosting panels can pre-seed `api.provisioning-key` in `config.yml` before first boot; BadApple hashes it and clears the config value on startup.
- Pass `Authorization: Bearer <token>` on all requests except `GET /v1/health`.

## Endpoints
- `GET /v1/health` *(unauthenticated)* — Plugin health check
- `GET /v1/server` — Local TPS/memory/mode, `maintenance`, `crossServerChat`, `chatMuted`, `chatSlowmodeSeconds`, `networkOnlinePlayers`, and live `servers` heartbeats
- `GET /v1/players` — Online players with rank, prefix, suffix, coins, vanish, mute, and ping
- `GET /v1/groups` & `GET /v1/tracks` — Group definitions and progression tracks
- `GET /v1/economy` — Top 15 coin balances (SQLite/PostgreSQL)
- `GET /v1/punishments` — Recent 50 punishments
- `GET /v1/pregeneration` — Async chunk pre-gen progress
- `GET /v1/setup` — `/setup` completion state, server mode, storage type, and Nodeyard link status (no token exposed)
- `POST /v1/groups/{create|delete|prefix|weight|parent|permissions}` — Group management
- `POST /v1/players/{group|promote|demote|coins|mute|kick|ban|unban}` — Player & moderation actions
- `POST /v1/server/broadcast` — Local or `global: true` cross-server broadcast
- `POST /v1/server/settings` — Update `maintenance`, `crossServerChat`, `chatMuted`, and `chatSlowmodeSeconds`
- `POST /v1/pregeneration` — `pause`, `resume`, or `cancel`
- `POST /v1/nodeyard/link` & `POST /v1/nodeyard/unlink` — Link/unlink Nodeyard webhook for `/setup`
- `POST /v1/setup/apply` — Apply `serverName`, `serverMode`, `proxyType`, and `markCompleted`

See [docs/API.md](https://github.com/Krumpy1337/BadApple/blob/master/docs/API.md) in the main repository for full JSON request/response examples.
