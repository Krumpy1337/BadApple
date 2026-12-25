# BadApple Wiki

Welcome to the **BadApple v2.0.0** documentation. BadApple is an all-in-one Paper, Purpur, and Velocity network management suite built for **Java 25** and **Paper 26.4.1** with zero hard dependencies.

- **Repository:** [github.com/Krumpy1337/BadApple](https://github.com/Krumpy1337/BadApple)
- **Maintainer:** [Krumpy1337](https://github.com/Krumpy1337)

## Wiki Pages

- **[Features](Features)** — Full tour of GUIs, ranks, chat management, Lobby mode, economy, and bridges
- **[Command Reference](Command-Reference)** — Every command, alias, and permission node
- **[Configuration](Configuration)** — `config.yml`, YAML/SQLite/PostgreSQL storage, and Velocity setup
- **[HTTP API v1](HTTP-API)** — Authenticated REST API for external control panels

## Quick Start

1. Drop `BadApple-2.0.0.jar` into `plugins/` on a **Paper 26.4.1** (Java 25) server.
2. Start the server once to generate `plugins/BadApple/config.yml`, default ranks in `groups/`, and progression ladders in `tracks/`.
3. Run `/admin` in game to toggle server settings, switch Server Mode (`Lobby`, `SMP`, `Creative`, `Minigame`), or install ViaVersion/ViaBackwards/Geyser from Modrinth.
4. Run `/chatmenu` to configure chat lock, slowmode, blocked words, and MiniMessage chat styling.
5. Run `/groupmenu` to edit rank prefixes, weights, inheritance, and permissions visually.
6. For multi-server Velocity networks, set `storage.type: "postgres"` and `proxy.type: "velocity"` in `config.yml`.
