package com.krumpy1337.badapple.Local.Storage;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.lang.reflect.Type;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Pooled, async-capable SQLite / PostgreSQL persistence backend for BadApple.
 */
public final class SqlStorage {
    private static final Gson GSON = new Gson();
    private static final Type LIST_TYPE = new TypeToken<List<String>>() {}.getType();

    private final Logger logger;
    private final String type;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private HikariDataSource dataSource;
    private ExecutorService writeExecutor;
    private volatile boolean available = false;
    private volatile long lastChatPrune = 0L;

    public record StoredGroup(String name, String prefix, String inherits, int weight,
                              List<String> permissions, List<String> cosmetics) {}

    public record StoredPlayer(UUID uuid, String name, String group, String customSuffix,
                               int coins, List<String> customPermissions,
                               String enabledCosmetic, boolean muted, long muteExpiresAt,
                               boolean flyEnabled, String preferencesJson) {}

    public record PunishmentRecord(long id, String targetUuid, String targetName, String actorName,
                                   String action, String reason, long expiresAt, long createdAt,
                                   boolean active) {}

    public record ChatRecord(long id, String serverName, String channel, String targetName,
                             String senderUuid, String senderName, String groupName,
                             String prefix, String suffix, String message, long createdAt) {}

    public record BalanceEntry(UUID uuid, String name, int coins) {}

    public record ServerStatusRecord(String serverName, String serverMode, int onlinePlayers,
                                     int maxPlayers, double tps, long updatedAt) {}

    public record QuestProgressRecord(String uuid, String questId, String status,
                                      int progress, int completedCount, long completedAt, long updatedAt) {}

    public record SharedTemplateRecord(String kind, String templateId, String payloadYaml, long updatedAt) {}

    public record PresenceRecord(UUID uuid, String name, String serverName, boolean online, long updatedAt) {}

    public record FriendRecord(UUID friendUuid, String friendName, String status, UUID requesterUuid, long createdAt) {}

    public record GuildRecord(String id, String name, String tag, String leaderUuid, String motd,
                              int coins, String tagColor, long createdAt) {}

    public record GuildMemberRecord(UUID uuid, String playerName, String guildId, String role,
                                    boolean showTag, long joinedAt) {}

    public record GuildInviteRecord(UUID targetUuid, String guildId, String inviterName, long expiresAt) {}

    public record PartyRecord(UUID leaderUuid, String leaderName, String serverName, long createdAt) {}

    public record PartyMemberRecord(UUID memberUuid, String memberName, UUID leaderUuid, long joinedAt) {}

    public record PartyInviteRecord(UUID targetUuid, UUID leaderUuid, String leaderName, long expiresAt) {}

    public record PoolStats(String type, int active, int idle, int total, int waiting) {}

    public SqlStorage(com.krumpy1337.badapple.BadApple plugin) {
        this(plugin.getLogger(), plugin.getDataFolder(),
                plugin.getConfig().getString("storage.type", "sqlite"),
                plugin.getConfig().getString("storage.sqlite.file", "badapple.db"),
                plugin.getConfig().getString("storage.postgres.host", "127.0.0.1"),
                plugin.getConfig().getInt("storage.postgres.port", 5432),
                plugin.getConfig().getString("storage.postgres.database", "badapple"),
                plugin.getConfig().getString("storage.postgres.username", "badapple"),
                plugin.getConfig().getString("storage.postgres.password", ""),
                plugin.getConfig().getBoolean("storage.postgres.ssl", false));
    }

    public SqlStorage(Logger logger, File dataFolder, String rawType, String sqliteFile,
                      String pgHost, int pgPort, String pgDatabase, String pgUser, String pgPassword, boolean pgSsl) {
        this.logger = logger != null ? logger : Logger.getLogger("BadApple");
        this.type = rawType == null ? "yaml" : rawType.trim().toLowerCase(Locale.ROOT);
        if ("sqlite".equals(this.type)) {
            if (!dataFolder.exists()) dataFolder.mkdirs();
            File dbFile = new File(dataFolder, sqliteFile == null || sqliteFile.isBlank() ? "badapple.db" : sqliteFile);
            this.jdbcUrl = "jdbc:sqlite:" + dbFile.getAbsolutePath();
            this.username = null;
            this.password = null;
        } else if ("postgres".equals(this.type)) {
            this.jdbcUrl = "jdbc:postgresql://" + pgHost + ":" + pgPort + "/" + pgDatabase
                    + "?sslmode=" + (pgSsl ? "require" : "disable") + "&connectTimeout=5";
            this.username = pgUser;
            this.password = pgPassword;
        } else {
            this.jdbcUrl = null;
            this.username = null;
            this.password = null;
        }
    }

    public boolean isEnabled() { return available; }
    public boolean isPostgres() { return available && "postgres".equals(type); }
    public String getType() { return available ? type : "yaml"; }

    public boolean init() {
        if (jdbcUrl == null) return false;
        try {
            HikariConfig hc = new HikariConfig();
            hc.setJdbcUrl(jdbcUrl);
            hc.setPoolName("BadApple-SQL");
            if ("sqlite".equals(type)) {
                Class.forName("org.sqlite.JDBC");
                hc.setDriverClassName("org.sqlite.JDBC");
                hc.setMaximumPoolSize(2);
                hc.setConnectionInitSql("PRAGMA journal_mode=WAL; PRAGMA synchronous=NORMAL;");
            } else {
                Class.forName("org.postgresql.Driver");
                hc.setDriverClassName("org.postgresql.Driver");
                hc.setUsername(username);
                hc.setPassword(password);
                hc.setMaximumPoolSize(5);
            }
            hc.setConnectionTimeout(5000);
            dataSource = new HikariDataSource(hc);

            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_groups (
                        name VARCHAR(64) PRIMARY KEY,
                        prefix VARCHAR(255) NOT NULL DEFAULT '',
                        inherits VARCHAR(64) NOT NULL DEFAULT '',
                        weight INT NOT NULL DEFAULT 100,
                        permissions TEXT NOT NULL DEFAULT '[]',
                        cosmetics TEXT NOT NULL DEFAULT '[]'
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_tracks (
                        name VARCHAR(64) PRIMARY KEY,
                        groups_json TEXT NOT NULL DEFAULT '[]'
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_players (
                        uuid VARCHAR(36) PRIMARY KEY,
                        name VARCHAR(32) NOT NULL DEFAULT '',
                        group_name VARCHAR(64) NOT NULL DEFAULT 'Copper',
                        custom_suffix VARCHAR(128) NOT NULL DEFAULT '',
                        coins INT NOT NULL DEFAULT 0,
                        custom_permissions TEXT NOT NULL DEFAULT '[]',
                        enabled_cosmetic VARCHAR(128) NOT NULL DEFAULT '',
                        muted BOOLEAN NOT NULL DEFAULT FALSE,
                        mute_expires_at BIGINT NOT NULL DEFAULT 0,
                        fly_enabled BOOLEAN NOT NULL DEFAULT FALSE,
                        preferences TEXT NOT NULL DEFAULT '{}',
                        updated_at BIGINT NOT NULL DEFAULT 0
                    )""");
                if ("postgres".equals(type)) {
                    st.executeUpdate("ALTER TABLE badapple_players ADD COLUMN IF NOT EXISTS fly_enabled BOOLEAN NOT NULL DEFAULT FALSE");
                    st.executeUpdate("ALTER TABLE badapple_players ADD COLUMN IF NOT EXISTS mute_expires_at BIGINT NOT NULL DEFAULT 0");
                    st.executeUpdate("ALTER TABLE badapple_players ADD COLUMN IF NOT EXISTS preferences TEXT NOT NULL DEFAULT '{}'");
                } else {
                    ensureSqliteColumn(conn, "badapple_players", "fly_enabled", "BOOLEAN NOT NULL DEFAULT FALSE");
                    ensureSqliteColumn(conn, "badapple_players", "mute_expires_at", "BIGINT NOT NULL DEFAULT 0");
                    ensureSqliteColumn(conn, "badapple_players", "preferences", "TEXT NOT NULL DEFAULT '{}'");
                }
                if ("postgres".equals(type)) {
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_punishments (
                            id BIGSERIAL PRIMARY KEY,
                            target_uuid VARCHAR(36) NOT NULL,
                            target_name VARCHAR(32) NOT NULL,
                            actor_name VARCHAR(32) NOT NULL,
                            action VARCHAR(16) NOT NULL,
                            reason VARCHAR(255) NOT NULL DEFAULT '',
                            expires_at BIGINT NOT NULL DEFAULT 0,
                            created_at BIGINT NOT NULL,
                            active BOOLEAN NOT NULL DEFAULT TRUE
                        )""");
                } else {
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_punishments (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            target_uuid VARCHAR(36) NOT NULL,
                            target_name VARCHAR(32) NOT NULL,
                            actor_name VARCHAR(32) NOT NULL,
                            action VARCHAR(16) NOT NULL,
                            reason VARCHAR(255) NOT NULL DEFAULT '',
                            expires_at BIGINT NOT NULL DEFAULT 0,
                            created_at BIGINT NOT NULL,
                            active BOOLEAN NOT NULL DEFAULT TRUE
                        )""");
                }
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_settings (
                        setting_key VARCHAR(64) PRIMARY KEY,
                        setting_value VARCHAR(255) NOT NULL DEFAULT '',
                        updated_at BIGINT NOT NULL DEFAULT 0
                    )""");
                if ("postgres".equals(type)) {
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_chat (
                            id BIGSERIAL PRIMARY KEY,
                            server_name VARCHAR(64) NOT NULL,
                            channel VARCHAR(32) NOT NULL DEFAULT 'global',
                            target_name VARCHAR(32) NOT NULL DEFAULT '',
                            sender_uuid VARCHAR(36) NOT NULL,
                            sender_name VARCHAR(32) NOT NULL,
                            group_name VARCHAR(64) NOT NULL DEFAULT '',
                            prefix VARCHAR(255) NOT NULL DEFAULT '',
                            suffix VARCHAR(128) NOT NULL DEFAULT '',
                            message TEXT NOT NULL,
                            created_at BIGINT NOT NULL
                        )""");
                    st.executeUpdate("ALTER TABLE badapple_chat ADD COLUMN IF NOT EXISTS channel VARCHAR(32) NOT NULL DEFAULT 'global'");
                    st.executeUpdate("ALTER TABLE badapple_chat ADD COLUMN IF NOT EXISTS target_name VARCHAR(32) NOT NULL DEFAULT ''");
                } else {
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_chat (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            server_name VARCHAR(64) NOT NULL,
                            channel VARCHAR(32) NOT NULL DEFAULT 'global',
                            target_name VARCHAR(32) NOT NULL DEFAULT '',
                            sender_uuid VARCHAR(36) NOT NULL,
                            sender_name VARCHAR(32) NOT NULL,
                            group_name VARCHAR(64) NOT NULL DEFAULT '',
                            prefix VARCHAR(255) NOT NULL DEFAULT '',
                            suffix VARCHAR(128) NOT NULL DEFAULT '',
                            message TEXT NOT NULL,
                            created_at BIGINT NOT NULL
                        )""");
                    ensureSqliteColumn(conn, "badapple_chat", "channel", "VARCHAR(32) NOT NULL DEFAULT 'global'");
                    ensureSqliteColumn(conn, "badapple_chat", "target_name", "VARCHAR(32) NOT NULL DEFAULT ''");
                }
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_badapple_chat_created ON badapple_chat(created_at)");
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_badapple_punishments_lookup ON badapple_punishments(target_uuid, action, active)");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_servers (
                        server_name VARCHAR(64) PRIMARY KEY,
                        server_mode VARCHAR(32) NOT NULL DEFAULT '',
                        online_players INT NOT NULL DEFAULT 0,
                        max_players INT NOT NULL DEFAULT 0,
                        tps DOUBLE PRECISION NOT NULL DEFAULT 20.0,
                        updated_at BIGINT NOT NULL DEFAULT 0
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_quest_progress (
                        uuid VARCHAR(36) NOT NULL,
                        quest_id VARCHAR(64) NOT NULL,
                        status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
                        progress INT NOT NULL DEFAULT 0,
                        completed_count INT NOT NULL DEFAULT 0,
                        completed_at BIGINT NOT NULL DEFAULT 0,
                        updated_at BIGINT NOT NULL DEFAULT 0,
                        PRIMARY KEY (uuid, quest_id)
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_templates (
                        kind VARCHAR(24) NOT NULL,
                        template_id VARCHAR(64) NOT NULL,
                        payload_yaml TEXT NOT NULL DEFAULT '',
                        updated_at BIGINT NOT NULL DEFAULT 0,
                        PRIMARY KEY (kind, template_id)
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_presence (
                        uuid VARCHAR(36) PRIMARY KEY,
                        name VARCHAR(32) NOT NULL DEFAULT '',
                        server_name VARCHAR(64) NOT NULL DEFAULT '',
                        online INT NOT NULL DEFAULT 1,
                        updated_at BIGINT NOT NULL DEFAULT 0
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_friends (
                        user_a VARCHAR(36) NOT NULL,
                        user_b VARCHAR(36) NOT NULL,
                        name_a VARCHAR(32) NOT NULL DEFAULT '',
                        name_b VARCHAR(32) NOT NULL DEFAULT '',
                        status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
                        requester_uuid VARCHAR(36) NOT NULL,
                        created_at BIGINT NOT NULL DEFAULT 0,
                        PRIMARY KEY (user_a, user_b)
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_guilds (
                        id VARCHAR(32) PRIMARY KEY,
                        name VARCHAR(32) NOT NULL,
                        tag VARCHAR(8) NOT NULL,
                        leader_uuid VARCHAR(36) NOT NULL,
                        motd VARCHAR(160) NOT NULL DEFAULT '',
                        coins INT NOT NULL DEFAULT 0,
                        tag_color VARCHAR(16) NOT NULL DEFAULT '&6',
                        created_at BIGINT NOT NULL DEFAULT 0
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_guild_members (
                        uuid VARCHAR(36) PRIMARY KEY,
                        player_name VARCHAR(32) NOT NULL,
                        guild_id VARCHAR(32) NOT NULL,
                        role VARCHAR(16) NOT NULL DEFAULT 'MEMBER',
                        show_tag INT NOT NULL DEFAULT 1,
                        joined_at BIGINT NOT NULL DEFAULT 0
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_guild_invites (
                        target_uuid VARCHAR(36) NOT NULL,
                        guild_id VARCHAR(32) NOT NULL,
                        inviter_name VARCHAR(32) NOT NULL DEFAULT '',
                        expires_at BIGINT NOT NULL DEFAULT 0,
                        PRIMARY KEY (target_uuid, guild_id)
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_parties (
                        leader_uuid VARCHAR(36) PRIMARY KEY,
                        leader_name VARCHAR(32) NOT NULL,
                        server_name VARCHAR(64) NOT NULL DEFAULT '',
                        created_at BIGINT NOT NULL DEFAULT 0
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_party_members (
                        member_uuid VARCHAR(36) PRIMARY KEY,
                        member_name VARCHAR(32) NOT NULL,
                        leader_uuid VARCHAR(36) NOT NULL,
                        joined_at BIGINT NOT NULL DEFAULT 0
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_party_invites (
                        target_uuid VARCHAR(36) NOT NULL,
                        leader_uuid VARCHAR(36) NOT NULL,
                        leader_name VARCHAR(32) NOT NULL DEFAULT '',
                        expires_at BIGINT NOT NULL DEFAULT 0,
                        PRIMARY KEY (target_uuid, leader_uuid)
                    )""");
            }

            writeExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "BadApple-SQL-Writer");
                t.setDaemon(true);
                return t;
            });
            available = true;
            logger.info("Storage backend: " + type + " connected (HikariCP).");
            return true;
        } catch (Exception e) {
            logger.log(Level.WARNING, "Could not initialize " + type + " storage; falling back to YAML.", e);
            close();
            return false;
        }
    }

    private void ensureSqliteColumn(Connection conn, String table, String column, String definition) {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) return;
            }
            st.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        } catch (SQLException ignored) { }
    }

    public void close() {
        available = false;
        if (writeExecutor != null) {
            writeExecutor.shutdown();
            try {
                writeExecutor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            writeExecutor = null;
        }
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }

    private void writeAsync(Runnable task) {
        if (!available) return;
        ExecutorService exec = writeExecutor;
        if (exec != null && !exec.isShutdown()) {
            exec.submit(task);
        } else {
            task.run();
        }
    }

    public Map<String, StoredGroup> loadAllGroups() {
        Map<String, StoredGroup> result = new LinkedHashMap<>();
        if (!available) return result;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT name, prefix, inherits, weight, permissions, cosmetics FROM badapple_groups");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String name = rs.getString("name");
                result.put(name.toLowerCase(Locale.ROOT), new StoredGroup(
                        name, rs.getString("prefix"), rs.getString("inherits"), rs.getInt("weight"),
                        fromJsonList(rs.getString("permissions")), fromJsonList(rs.getString("cosmetics"))));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load groups from " + type, e);
        }
        return result;
    }

    public void saveGroup(StoredGroup group) {
        if (!available || group == null) return;
        writeAsync(() -> {
            String sql = """
                INSERT INTO badapple_groups (name, prefix, inherits, weight, permissions, cosmetics)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (name) DO UPDATE SET
                    prefix = EXCLUDED.prefix, inherits = EXCLUDED.inherits, weight = EXCLUDED.weight,
                    permissions = EXCLUDED.permissions, cosmetics = EXCLUDED.cosmetics""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, group.name());
                ps.setString(2, group.prefix());
                ps.setString(3, group.inherits());
                ps.setInt(4, group.weight());
                ps.setString(5, GSON.toJson(group.permissions()));
                ps.setString(6, GSON.toJson(group.cosmetics()));
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to save group " + group.name() + " to " + type, e);
            }
        });
    }

    public void deleteGroup(String name) {
        if (!available || name == null) return;
        writeAsync(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_groups WHERE name = ?")) {
                ps.setString(1, name);
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to delete group " + name + " from " + type, e);
            }
        });
    }

    public Map<String, List<String>> loadAllTracks() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (!available) return result;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT name, groups_json FROM badapple_tracks");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.put(rs.getString("name"), fromJsonList(rs.getString("groups_json")));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load tracks from " + type, e);
        }
        return result;
    }

    public void saveTrack(String name, List<String> groups) {
        if (!available || name == null) return;
        List<String> copy = new ArrayList<>(groups);
        writeAsync(() -> {
            String sql = """
                INSERT INTO badapple_tracks (name, groups_json)
                VALUES (?, ?)
                ON CONFLICT (name) DO UPDATE SET groups_json = EXCLUDED.groups_json""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, name);
                ps.setString(2, GSON.toJson(copy));
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to save track " + name + " to " + type, e);
            }
        });
    }

    public void deleteTrack(String name) {
        if (!available || name == null || name.isBlank()) return;
        writeAsync(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_tracks WHERE LOWER(name) = LOWER(?)")) {
                ps.setString(1, name.trim());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to delete track " + name + " from " + type, e);
            }
        });
    }

    public StoredPlayer loadPlayer(UUID uuid) {
        if (!available || uuid == null) return null;
        String sql = "SELECT name, group_name, custom_suffix, coins, custom_permissions, enabled_cosmetic, muted, mute_expires_at, fly_enabled, preferences FROM badapple_players WHERE uuid = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String prefs = rs.getString("preferences");
                return new StoredPlayer(
                        uuid, rs.getString("name"), rs.getString("group_name"), rs.getString("custom_suffix"),
                        rs.getInt("coins"), fromJsonList(rs.getString("custom_permissions")),
                        rs.getString("enabled_cosmetic"), rs.getBoolean("muted"),
                        rs.getLong("mute_expires_at"), rs.getBoolean("fly_enabled"),
                        prefs == null || prefs.isBlank() ? "{}" : prefs);
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load player " + uuid + " from " + type, e);
            return null;
        }
    }

    public void savePlayer(StoredPlayer player) {
        if (!available || player == null) return;
        writeAsync(() -> writePlayerBlocking(player));
    }

    public void savePlayerSync(StoredPlayer player) {
        if (!available || player == null) return;
        writePlayerBlocking(player);
    }

    private void writePlayerBlocking(StoredPlayer player) {
        String sql = """
            INSERT INTO badapple_players (uuid, name, group_name, custom_suffix, coins, custom_permissions, enabled_cosmetic, muted, mute_expires_at, fly_enabled, preferences, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (uuid) DO UPDATE SET
                name = EXCLUDED.name, group_name = EXCLUDED.group_name, custom_suffix = EXCLUDED.custom_suffix,
                coins = EXCLUDED.coins, custom_permissions = EXCLUDED.custom_permissions,
                enabled_cosmetic = EXCLUDED.enabled_cosmetic, muted = EXCLUDED.muted,
                mute_expires_at = EXCLUDED.mute_expires_at, fly_enabled = EXCLUDED.fly_enabled,
                preferences = EXCLUDED.preferences, updated_at = EXCLUDED.updated_at""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, player.uuid().toString());
            ps.setString(2, player.name() == null ? "" : player.name());
            ps.setString(3, player.group() == null || player.group().isBlank() ? "Copper" : player.group());
            ps.setString(4, player.customSuffix() == null ? "" : player.customSuffix());
            ps.setInt(5, Math.max(0, player.coins()));
            ps.setString(6, GSON.toJson(player.customPermissions()));
            ps.setString(7, player.enabledCosmetic() == null ? "" : player.enabledCosmetic());
            ps.setBoolean(8, player.muted());
            ps.setLong(9, player.muteExpiresAt());
            ps.setBoolean(10, player.flyEnabled());
            ps.setString(11, player.preferencesJson() == null || player.preferencesJson().isBlank() ? "{}" : player.preferencesJson());
            ps.setLong(12, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to save player " + player.uuid() + " to " + type, e);
        }
    }

    public void recordPunishment(UUID targetUuid, String targetName, String actorName,
                                 String action, String reason, long expiresAt) {
        if (!available || targetUuid == null) return;
        writeAsync(() -> {
            String sql = """
                INSERT INTO badapple_punishments (target_uuid, target_name, actor_name, action, reason, expires_at, created_at, active)
                VALUES (?, ?, ?, ?, ?, ?, ?, TRUE)""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, targetUuid.toString());
                ps.setString(2, targetName == null ? "" : targetName);
                ps.setString(3, actorName == null ? "CONSOLE" : actorName);
                ps.setString(4, action == null ? "UNKNOWN" : action.toUpperCase(Locale.ROOT));
                ps.setString(5, reason == null ? "" : reason);
                ps.setLong(6, expiresAt);
                ps.setLong(7, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to record punishment for " + targetName, e);
            }
        });
    }

    public void expirePunishments(UUID targetUuid, String action) {
        if (!available || targetUuid == null) return;
        writeAsync(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement("UPDATE badapple_punishments SET active = FALSE WHERE target_uuid = ? AND action = ? AND active = TRUE")) {
                ps.setString(1, targetUuid.toString());
                ps.setString(2, action.toUpperCase(Locale.ROOT));
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to expire punishments for " + targetUuid, e);
            }
        });
    }

    public List<PunishmentRecord> getRecentPunishments(int limit) {
        List<PunishmentRecord> list = new ArrayList<>();
        if (!available) return list;
        String sql = "SELECT id, target_uuid, target_name, actor_name, action, reason, expires_at, created_at, active FROM badapple_punishments ORDER BY created_at DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, Math.min(limit, 100)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(readPunishment(rs));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load punishments", e);
        }
        return list;
    }

    public List<PunishmentRecord> getPlayerPunishments(UUID targetUuid, int limit) {
        List<PunishmentRecord> list = new ArrayList<>();
        if (!available || targetUuid == null) return list;
        String sql = "SELECT id, target_uuid, target_name, actor_name, action, reason, expires_at, created_at, active FROM badapple_punishments WHERE target_uuid = ? ORDER BY created_at DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetUuid.toString());
            ps.setInt(2, Math.max(1, Math.min(limit, 50)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(readPunishment(rs));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load punishments for " + targetUuid, e);
        }
        return list;
    }

    private PunishmentRecord readPunishment(ResultSet rs) throws SQLException {
        return new PunishmentRecord(
                rs.getLong("id"), rs.getString("target_uuid"), rs.getString("target_name"),
                rs.getString("actor_name"), rs.getString("action"), rs.getString("reason"),
                rs.getLong("expires_at"), rs.getLong("created_at"), rs.getBoolean("active"));
    }

    public PoolStats getPoolStats() {
        if (!available || dataSource == null) return new PoolStats("yaml", 0, 0, 0, 0);
        try {
            var mx = dataSource.getHikariPoolMXBean();
            if (mx != null) {
                return new PoolStats(type, mx.getActiveConnections(), mx.getIdleConnections(),
                        mx.getTotalConnections(), mx.getThreadsAwaitingConnection());
            }
        } catch (Exception ignored) { }
        return new PoolStats(type, 0, 0, 0, 0);
    }

    public Map<String, Long> getTableCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        if (!available || dataSource == null) return counts;
        String[] tables = {"badapple_groups", "badapple_tracks", "badapple_players", "badapple_punishments"};
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            for (String table : tables) {
                try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
                    if (rs.next()) counts.put(table, rs.getLong(1));
                } catch (SQLException ignored) { }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to query table counts", e);
        }
        return counts;
    }

    public void optimizeDatabaseAsync(Runnable onSuccess, java.util.function.Consumer<String> onError) {
        if (!available || dataSource == null) {
            if (onError != null) onError.accept("SQL storage is not enabled.");
            return;
        }
        writeAsync(() -> {
            String cmd = "postgres".equals(type) ? "ANALYZE" : "VACUUM";
            try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
                st.execute(cmd);
                if (onSuccess != null) onSuccess.run();
            } catch (SQLException e) {
                if (onError != null) onError.accept(e.getMessage());
            }
        });
    }

    public String getSetting(String key) {
        if (!available || key == null || key.isBlank()) return null;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT setting_value FROM badapple_settings WHERE setting_key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString("setting_value") : null;
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to read setting " + key, e);
            return null;
        }
    }

    public void setSetting(String key, String value) {
        if (!available || key == null || key.isBlank()) return;
        String val = value == null ? "" : value;
        writeAsync(() -> {
            String sql = """
                INSERT INTO badapple_settings (setting_key, setting_value, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT (setting_key) DO UPDATE SET
                    setting_value = EXCLUDED.setting_value, updated_at = EXCLUDED.updated_at""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, key);
                ps.setString(2, val);
                ps.setLong(3, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to save setting " + key, e);
            }
        });
    }

    public long getLatestChatId() {
        if (!available) return 0L;
        try (Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(id), 0) FROM badapple_chat")) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to read latest chat id", e);
            return 0L;
        }
    }

    public void publishChat(String serverName, String senderUuid, String senderName,
                            String groupName, String prefix, String suffix, String message) {
        publishChat(serverName, "global", "", senderUuid, senderName, groupName, prefix, suffix, message);
    }

    public void publishChat(String serverName, String channel, String targetName,
                            String senderUuid, String senderName,
                            String groupName, String prefix, String suffix, String message) {
        if (!available || message == null) return;
        writeAsync(() -> {
            long now = System.currentTimeMillis();
            String sql = """
                INSERT INTO badapple_chat (server_name, channel, target_name, sender_uuid, sender_name, group_name, prefix, suffix, message, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, serverName == null ? "" : serverName);
                ps.setString(2, channel == null || channel.isBlank() ? "global" : channel);
                ps.setString(3, targetName == null ? "" : targetName);
                ps.setString(4, senderUuid == null ? "" : senderUuid);
                ps.setString(5, senderName == null ? "" : senderName);
                ps.setString(6, groupName == null ? "" : groupName);
                ps.setString(7, prefix == null ? "" : prefix);
                ps.setString(8, suffix == null ? "" : suffix);
                ps.setString(9, message);
                ps.setLong(10, now);
                ps.executeUpdate();

                if (now - lastChatPrune > 60_000L) {
                    lastChatPrune = now;
                    try (PreparedStatement prune = conn.prepareStatement("DELETE FROM badapple_chat WHERE created_at < ?")) {
                        prune.setLong(1, now - 300_000L);
                        prune.executeUpdate();
                    }
                }
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to publish cross-server chat", e);
            }
        });
    }

    public List<ChatRecord> fetchChatSince(long afterId, String excludeServerName, int limit) {
        List<ChatRecord> list = new ArrayList<>();
        if (!available) return list;
        String sql = """
            SELECT id, server_name, channel, target_name, sender_uuid, sender_name, group_name, prefix, suffix, message, created_at
            FROM badapple_chat
            WHERE id > ? AND server_name <> ?
            ORDER BY id ASC
            LIMIT ?""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, afterId);
            ps.setString(2, excludeServerName == null ? "" : excludeServerName);
            ps.setInt(3, Math.max(1, Math.min(limit, 100)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new ChatRecord(
                            rs.getLong("id"), rs.getString("server_name"), rs.getString("channel"),
                            rs.getString("target_name"), rs.getString("sender_uuid"),
                            rs.getString("sender_name"), rs.getString("group_name"), rs.getString("prefix"),
                            rs.getString("suffix"), rs.getString("message"), rs.getLong("created_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to fetch cross-server chat", e);
        }
        return list;
    }

    public PunishmentRecord getActiveBan(UUID targetUuid) {
        if (!available || targetUuid == null) return null;
        String sql = """
            SELECT id, target_uuid, target_name, actor_name, action, reason, expires_at, created_at, active
            FROM badapple_punishments
            WHERE target_uuid = ? AND action = 'BAN' AND active = TRUE
            ORDER BY created_at DESC
            LIMIT 1""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                PunishmentRecord rec = readPunishment(rs);
                if (rec.expiresAt() > 0L && System.currentTimeMillis() > rec.expiresAt()) {
                    expirePunishments(targetUuid, "BAN");
                    return null;
                }
                return rec;
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to check active ban for " + targetUuid, e);
            return null;
        }
    }

    public int expireBanByName(String targetName) {
        if (!available || targetName == null || targetName.isBlank()) return 0;
        String sql = "UPDATE badapple_punishments SET active = FALSE WHERE LOWER(target_name) = LOWER(?) AND action = 'BAN' AND active = TRUE";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetName.trim());
            return ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to expire ban for " + targetName, e);
            return 0;
        }
    }

    public List<BalanceEntry> getTopBalances(int limit) {
        List<BalanceEntry> list = new ArrayList<>();
        if (!available) return list;
        String sql = "SELECT uuid, name, coins FROM badapple_players ORDER BY coins DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, Math.min(limit, 50)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        list.add(new BalanceEntry(UUID.fromString(rs.getString("uuid")), rs.getString("name"), rs.getInt("coins")));
                    } catch (IllegalArgumentException ignored) { }
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to query top balances", e);
        }
        return list;
    }

    public StoredPlayer findPlayerByName(String name) {
        if (!available || name == null || name.isBlank()) return null;
        String sql = "SELECT uuid, name, group_name, custom_suffix, coins, custom_permissions, enabled_cosmetic, muted, mute_expires_at, fly_enabled, preferences FROM badapple_players WHERE LOWER(name) = LOWER(?) LIMIT 1";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String prefs = rs.getString("preferences");
                return new StoredPlayer(
                        UUID.fromString(rs.getString("uuid")), rs.getString("name"), rs.getString("group_name"),
                        rs.getString("custom_suffix"), rs.getInt("coins"), fromJsonList(rs.getString("custom_permissions")),
                        rs.getString("enabled_cosmetic"), rs.getBoolean("muted"),
                        rs.getLong("mute_expires_at"), rs.getBoolean("fly_enabled"),
                        prefs == null || prefs.isBlank() ? "{}" : prefs);
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to find player by name " + name, e);
            return null;
        }
    }

    public void upsertServerHeartbeat(String serverName, String serverMode, int onlinePlayers, int maxPlayers, double tps) {
        if (!available || serverName == null || serverName.isBlank()) return;
        writeAsync(() -> {
            String sql = """
                INSERT INTO badapple_servers (server_name, server_mode, online_players, max_players, tps, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (server_name) DO UPDATE SET
                    server_mode = EXCLUDED.server_mode, online_players = EXCLUDED.online_players,
                    max_players = EXCLUDED.max_players, tps = EXCLUDED.tps, updated_at = EXCLUDED.updated_at""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, serverName.trim());
                ps.setString(2, serverMode == null ? "" : serverMode.trim());
                ps.setInt(3, Math.max(0, onlinePlayers));
                ps.setInt(4, Math.max(0, maxPlayers));
                ps.setDouble(5, tps);
                ps.setLong(6, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to update server heartbeat", e);
            }
        });
    }

    public List<ServerStatusRecord> loadAllServerStatuses() {
        List<ServerStatusRecord> list = new ArrayList<>();
        if (!available) return list;
        String sql = "SELECT server_name, server_mode, online_players, max_players, tps, updated_at FROM badapple_servers ORDER BY server_name ASC";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new ServerStatusRecord(
                        rs.getString("server_name"), rs.getString("server_mode"),
                        rs.getInt("online_players"), rs.getInt("max_players"),
                        rs.getDouble("tps"), rs.getLong("updated_at")));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load server statuses", e);
        }
        return list;
    }

    public List<StoredPlayer> searchPlayers(String query, int limit) {
        List<StoredPlayer> list = new ArrayList<>();
        if (!available) return list;
        String q = (query == null ? "" : query.trim());
        String sql = "SELECT uuid, name, group_name, custom_suffix, coins, custom_permissions, enabled_cosmetic, muted, mute_expires_at, fly_enabled, preferences FROM badapple_players WHERE LOWER(name) LIKE LOWER(?) ORDER BY updated_at DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + q + "%");
            ps.setInt(2, Math.max(1, Math.min(limit, 50)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String prefs = rs.getString("preferences");
                    list.add(new StoredPlayer(
                            UUID.fromString(rs.getString("uuid")), rs.getString("name"), rs.getString("group_name"),
                            rs.getString("custom_suffix"), rs.getInt("coins"), fromJsonList(rs.getString("custom_permissions")),
                            rs.getString("enabled_cosmetic"), rs.getBoolean("muted"),
                            rs.getLong("mute_expires_at"), rs.getBoolean("fly_enabled"),
                            prefs == null || prefs.isBlank() ? "{}" : prefs));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to search players", e);
        }
        return list;
    }

    public List<QuestProgressRecord> loadPlayerQuests(UUID uuid) {
        List<QuestProgressRecord> list = new ArrayList<>();
        if (!available || uuid == null) return list;
        String sql = "SELECT uuid, quest_id, status, progress, completed_count, completed_at, updated_at FROM badapple_quest_progress WHERE uuid = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new QuestProgressRecord(
                            rs.getString("uuid"), rs.getString("quest_id"), rs.getString("status"),
                            rs.getInt("progress"), rs.getInt("completed_count"),
                            rs.getLong("completed_at"), rs.getLong("updated_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load player quests for " + uuid, e);
        }
        return list;
    }

    public void saveQuestProgress(QuestProgressRecord record) {
        if (!available || record == null || writeExecutor == null) return;
        writeExecutor.execute(() -> {
            String sql = """
                INSERT INTO badapple_quest_progress (uuid, quest_id, status, progress, completed_count, completed_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (uuid, quest_id) DO UPDATE SET
                    status = EXCLUDED.status,
                    progress = EXCLUDED.progress,
                    completed_count = EXCLUDED.completed_count,
                    completed_at = EXCLUDED.completed_at,
                    updated_at = EXCLUDED.updated_at""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, record.uuid());
                ps.setString(2, record.questId());
                ps.setString(3, record.status());
                ps.setInt(4, Math.max(0, record.progress()));
                ps.setInt(5, Math.max(0, record.completedCount()));
                ps.setLong(6, record.completedAt());
                ps.setLong(7, record.updatedAt() > 0 ? record.updatedAt() : System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to save quest progress", e);
            }
        });
    }

    public void saveSharedTemplate(String kind, String templateId, String payloadYaml) {
        if (!available || kind == null || templateId == null || writeExecutor == null) return;
        writeExecutor.execute(() -> {
            String sql = """
                INSERT INTO badapple_templates (kind, template_id, payload_yaml, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (kind, template_id) DO UPDATE SET
                    payload_yaml = EXCLUDED.payload_yaml,
                    updated_at = EXCLUDED.updated_at""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, kind.trim().toLowerCase(Locale.ROOT));
                ps.setString(2, templateId.trim().toLowerCase(Locale.ROOT));
                ps.setString(3, payloadYaml == null ? "" : payloadYaml);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to save shared template", e);
            }
        });
    }

    public Map<String, String> loadSharedTemplates(String kind) {
        Map<String, String> map = new LinkedHashMap<>();
        if (!available || kind == null) return map;
        String sql = "SELECT template_id, payload_yaml FROM badapple_templates WHERE kind = ? ORDER BY template_id ASC";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, kind.trim().toLowerCase(Locale.ROOT));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getString("template_id"), rs.getString("payload_yaml"));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load shared templates for " + kind, e);
        }
        return map;
    }

    // --- Presence & Player Lookup ---

    public void upsertPresence(UUID uuid, String name, String serverName, boolean online) {
        if (!available || uuid == null || writeExecutor == null) return;
        writeExecutor.execute(() -> {
            String sql = """
                INSERT INTO badapple_presence (uuid, name, server_name, online, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (uuid) DO UPDATE SET
                    name = EXCLUDED.name,
                    server_name = EXCLUDED.server_name,
                    online = EXCLUDED.online,
                    updated_at = EXCLUDED.updated_at""";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, name == null ? "" : name);
                ps.setString(3, serverName == null ? "" : serverName);
                ps.setInt(4, online ? 1 : 0);
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to update presence", e);
            }
        });
    }

    public PresenceRecord getPresence(UUID uuid) {
        if (!available || uuid == null) return null;
        String sql = "SELECT uuid, name, server_name, online, updated_at FROM badapple_presence WHERE uuid = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new PresenceRecord(
                            UUID.fromString(rs.getString("uuid")),
                            rs.getString("name"),
                            rs.getString("server_name"),
                            rs.getInt("online") == 1,
                            rs.getLong("updated_at"));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to get presence", e);
        }
        return null;
    }

    public Map.Entry<UUID, String> findPlayerUuidByName(String name) {
        if (!available || name == null || name.isBlank()) return null;
        String trimmed = name.trim();
        for (String table : List.of("badapple_presence", "badapple_players")) {
            String sql = "SELECT uuid, name FROM " + table + " WHERE LOWER(name) = LOWER(?) LIMIT 1";
            try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, trimmed);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Map.entry(UUID.fromString(rs.getString("uuid")), rs.getString("name"));
                    }
                }
            } catch (SQLException ignored) { }
        }
        return null;
    }

    // --- Friends ---

    private static String[] orderedPair(UUID u1, String n1, UUID u2, String n2) {
        String s1 = u1.toString();
        String s2 = u2.toString();
        if (s1.compareTo(s2) <= 0) {
            return new String[]{s1, s2, n1 == null ? "" : n1, n2 == null ? "" : n2};
        }
        return new String[]{s2, s1, n2 == null ? "" : n2, n1 == null ? "" : n1};
    }

    public boolean upsertFriendRequest(UUID from, String fromName, UUID to, String toName) {
        if (!available || from == null || to == null || from.equals(to)) return false;
        String[] pair = orderedPair(from, fromName, to, toName);
        String sql = """
            INSERT INTO badapple_friends (user_a, user_b, name_a, name_b, status, requester_uuid, created_at)
            VALUES (?, ?, ?, ?, 'PENDING', ?, ?)
            ON CONFLICT (user_a, user_b) DO UPDATE SET
                name_a = EXCLUDED.name_a,
                name_b = EXCLUDED.name_b""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, pair[0]);
            ps.setString(2, pair[1]);
            ps.setString(3, pair[2]);
            ps.setString(4, pair[3]);
            ps.setString(5, from.toString());
            ps.setLong(6, System.currentTimeMillis());
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to upsert friend request", e);
            return false;
        }
    }

    public boolean acceptFriendRequest(UUID actor, UUID other) {
        if (!available || actor == null || other == null) return false;
        String[] pair = orderedPair(actor, "", other, "");
        String sql = "UPDATE badapple_friends SET status = 'ACCEPTED', created_at = ? WHERE user_a = ? AND user_b = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, pair[0]);
            ps.setString(3, pair[1]);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to accept friend request", e);
            return false;
        }
    }

    public boolean removeFriend(UUID a, UUID b) {
        if (!available || a == null || b == null) return false;
        String[] pair = orderedPair(a, "", b, "");
        String sql = "DELETE FROM badapple_friends WHERE user_a = ? AND user_b = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, pair[0]);
            ps.setString(2, pair[1]);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to remove friend", e);
            return false;
        }
    }

    public List<FriendRecord> getFriendsFor(UUID player) {
        List<FriendRecord> list = new ArrayList<>();
        if (!available || player == null) return list;
        String me = player.toString();
        String sql = "SELECT user_a, user_b, name_a, name_b, status, requester_uuid, created_at FROM badapple_friends WHERE user_a = ? OR user_b = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, me);
            ps.setString(2, me);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String ua = rs.getString("user_a");
                    String ub = rs.getString("user_b");
                    boolean isA = me.equals(ua);
                    UUID friendUuid = UUID.fromString(isA ? ub : ua);
                    String friendName = isA ? rs.getString("name_b") : rs.getString("name_a");
                    list.add(new FriendRecord(
                            friendUuid,
                            friendName,
                            rs.getString("status"),
                            UUID.fromString(rs.getString("requester_uuid")),
                            rs.getLong("created_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to get friends", e);
        }
        return list;
    }

    // --- Guilds / Clans ---

    public boolean createGuild(String id, String name, String tag, UUID leaderUuid, String leaderName) {
        if (!available || id == null || name == null || tag == null || leaderUuid == null) return false;
        long now = System.currentTimeMillis();
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO badapple_guilds (id, name, tag, leader_uuid, motd, coins, tag_color, created_at) VALUES (?, ?, ?, ?, ?, 0, '&6', ?)")) {
                ps.setString(1, id);
                ps.setString(2, name);
                ps.setString(3, tag);
                ps.setString(4, leaderUuid.toString());
                ps.setString(5, "Welcome to " + name + "!");
                ps.setLong(6, now);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO badapple_guild_members (uuid, player_name, guild_id, role, show_tag, joined_at) VALUES (?, ?, ?, 'LEADER', 1, ?)")) {
                ps.setString(1, leaderUuid.toString());
                ps.setString(2, leaderName == null ? "" : leaderName);
                ps.setString(3, id);
                ps.setLong(4, now);
                ps.executeUpdate();
            }
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to create guild", e);
            return false;
        }
    }

    public boolean deleteGuild(String guildId) {
        if (!available || guildId == null) return false;
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_guild_invites WHERE guild_id = ?")) {
                ps.setString(1, guildId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_guild_members WHERE guild_id = ?")) {
                ps.setString(1, guildId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_guilds WHERE id = ?")) {
                ps.setString(1, guildId);
                return ps.executeUpdate() > 0;
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to delete guild", e);
            return false;
        }
    }

    public GuildRecord getGuildById(String id) {
        if (!available || id == null || id.isBlank()) return null;
        String sql = "SELECT id, name, tag, leader_uuid, motd, coins, tag_color, created_at FROM badapple_guilds WHERE id = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return readGuild(rs);
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load guild", e);
        }
        return null;
    }

    public GuildRecord findGuildByNameOrTag(String query) {
        if (!available || query == null || query.isBlank()) return null;
        String q = query.trim();
        String sql = "SELECT id, name, tag, leader_uuid, motd, coins, tag_color, created_at FROM badapple_guilds WHERE LOWER(name) = LOWER(?) OR LOWER(tag) = LOWER(?) LIMIT 1";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, q);
            ps.setString(2, q);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return readGuild(rs);
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to find guild", e);
        }
        return null;
    }

    public List<GuildRecord> listTopGuilds(int limit) {
        List<GuildRecord> list = new ArrayList<>();
        if (!available) return list;
        String sql = "SELECT id, name, tag, leader_uuid, motd, coins, tag_color, created_at FROM badapple_guilds ORDER BY coins DESC, created_at ASC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, Math.min(limit, 30)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(readGuild(rs));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to list guilds", e);
        }
        return list;
    }

    private GuildRecord readGuild(ResultSet rs) throws SQLException {
        return new GuildRecord(
                rs.getString("id"), rs.getString("name"), rs.getString("tag"),
                rs.getString("leader_uuid"), rs.getString("motd"),
                rs.getInt("coins"), rs.getString("tag_color"), rs.getLong("created_at"));
    }

    public GuildMemberRecord getGuildForPlayer(UUID uuid) {
        if (!available || uuid == null) return null;
        String sql = "SELECT uuid, player_name, guild_id, role, show_tag, joined_at FROM badapple_guild_members WHERE uuid = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new GuildMemberRecord(
                            UUID.fromString(rs.getString("uuid")), rs.getString("player_name"),
                            rs.getString("guild_id"), rs.getString("role"),
                            rs.getInt("show_tag") == 1, rs.getLong("joined_at"));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load guild member", e);
        }
        return null;
    }

    public List<GuildMemberRecord> getGuildMembers(String guildId) {
        List<GuildMemberRecord> list = new ArrayList<>();
        if (!available || guildId == null) return list;
        String sql = "SELECT uuid, player_name, guild_id, role, show_tag, joined_at FROM badapple_guild_members WHERE guild_id = ? ORDER BY joined_at ASC";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, guildId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new GuildMemberRecord(
                            UUID.fromString(rs.getString("uuid")), rs.getString("player_name"),
                            rs.getString("guild_id"), rs.getString("role"),
                            rs.getInt("show_tag") == 1, rs.getLong("joined_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load guild members", e);
        }
        return list;
    }

    public boolean upsertGuildMember(UUID uuid, String playerName, String guildId, String role, boolean showTag) {
        if (!available || uuid == null || guildId == null) return false;
        String sql = """
            INSERT INTO badapple_guild_members (uuid, player_name, guild_id, role, show_tag, joined_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (uuid) DO UPDATE SET
                player_name = EXCLUDED.player_name,
                guild_id = EXCLUDED.guild_id,
                role = EXCLUDED.role,
                show_tag = EXCLUDED.show_tag""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, playerName == null ? "" : playerName);
            ps.setString(3, guildId);
            ps.setString(4, role == null ? "MEMBER" : role);
            ps.setInt(5, showTag ? 1 : 0);
            ps.setLong(6, System.currentTimeMillis());
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to upsert guild member", e);
            return false;
        }
    }

    public boolean removeGuildMember(UUID uuid) {
        if (!available || uuid == null) return false;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_guild_members WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to remove guild member", e);
            return false;
        }
    }

    public void updateGuildField(String guildId, String motd, Integer coins, String tagColor, String leaderUuid) {
        if (!available || guildId == null) return;
        try (Connection conn = dataSource.getConnection()) {
            if (motd != null) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE badapple_guilds SET motd = ? WHERE id = ?")) {
                    ps.setString(1, motd);
                    ps.setString(2, guildId);
                    ps.executeUpdate();
                }
            }
            if (coins != null) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE badapple_guilds SET coins = ? WHERE id = ?")) {
                    ps.setInt(1, Math.max(0, coins));
                    ps.setString(2, guildId);
                    ps.executeUpdate();
                }
            }
            if (tagColor != null) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE badapple_guilds SET tag_color = ? WHERE id = ?")) {
                    ps.setString(1, tagColor);
                    ps.setString(2, guildId);
                    ps.executeUpdate();
                }
            }
            if (leaderUuid != null) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE badapple_guilds SET leader_uuid = ? WHERE id = ?")) {
                    ps.setString(1, leaderUuid);
                    ps.setString(2, guildId);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to update guild", e);
        }
    }

    public void upsertGuildInvite(UUID targetUuid, String guildId, String inviterName, long ttlMs) {
        if (!available || targetUuid == null || guildId == null) return;
        String sql = """
            INSERT INTO badapple_guild_invites (target_uuid, guild_id, inviter_name, expires_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (target_uuid, guild_id) DO UPDATE SET
                inviter_name = EXCLUDED.inviter_name,
                expires_at = EXCLUDED.expires_at""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetUuid.toString());
            ps.setString(2, guildId);
            ps.setString(3, inviterName == null ? "" : inviterName);
            ps.setLong(4, System.currentTimeMillis() + ttlMs);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to upsert guild invite", e);
        }
    }

    public List<GuildInviteRecord> getGuildInvites(UUID targetUuid) {
        List<GuildInviteRecord> list = new ArrayList<>();
        if (!available || targetUuid == null) return list;
        long now = System.currentTimeMillis();
        String sql = "SELECT target_uuid, guild_id, inviter_name, expires_at FROM badapple_guild_invites WHERE target_uuid = ? AND expires_at > ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetUuid.toString());
            ps.setLong(2, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new GuildInviteRecord(
                            UUID.fromString(rs.getString("target_uuid")),
                            rs.getString("guild_id"),
                            rs.getString("inviter_name"),
                            rs.getLong("expires_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load guild invites", e);
        }
        return list;
    }

    public void deleteGuildInvite(UUID targetUuid, String guildId) {
        if (!available || targetUuid == null || guildId == null) return;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_guild_invites WHERE target_uuid = ? AND guild_id = ?")) {
            ps.setString(1, targetUuid.toString());
            ps.setString(2, guildId);
            ps.executeUpdate();
        } catch (SQLException ignored) { }
    }

    // --- Parties ---

    public boolean createParty(UUID leaderUuid, String leaderName, String serverName) {
        if (!available || leaderUuid == null) return false;
        long now = System.currentTimeMillis();
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO badapple_parties (leader_uuid, leader_name, server_name, created_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (leader_uuid) DO UPDATE SET
                    leader_name = EXCLUDED.leader_name,
                    server_name = EXCLUDED.server_name""")) {
                ps.setString(1, leaderUuid.toString());
                ps.setString(2, leaderName == null ? "" : leaderName);
                ps.setString(3, serverName == null ? "" : serverName);
                ps.setLong(4, now);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO badapple_party_members (member_uuid, member_name, leader_uuid, joined_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (member_uuid) DO UPDATE SET
                    member_name = EXCLUDED.member_name,
                    leader_uuid = EXCLUDED.leader_uuid""")) {
                ps.setString(1, leaderUuid.toString());
                ps.setString(2, leaderName == null ? "" : leaderName);
                ps.setString(3, leaderUuid.toString());
                ps.setLong(4, now);
                ps.executeUpdate();
            }
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to create party", e);
            return false;
        }
    }

    public void disbandParty(UUID leaderUuid) {
        if (!available || leaderUuid == null) return;
        String lid = leaderUuid.toString();
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_party_invites WHERE leader_uuid = ?")) {
                ps.setString(1, lid);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_party_members WHERE leader_uuid = ?")) {
                ps.setString(1, lid);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_parties WHERE leader_uuid = ?")) {
                ps.setString(1, lid);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to disband party", e);
        }
    }

    public PartyRecord getPartyForMember(UUID memberUuid) {
        if (!available || memberUuid == null) return null;
        String sql = """
            SELECT p.leader_uuid, p.leader_name, p.server_name, p.created_at
            FROM badapple_party_members m
            JOIN badapple_parties p ON p.leader_uuid = m.leader_uuid
            WHERE m.member_uuid = ?""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, memberUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new PartyRecord(
                            UUID.fromString(rs.getString("leader_uuid")),
                            rs.getString("leader_name"),
                            rs.getString("server_name"),
                            rs.getLong("created_at"));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load party", e);
        }
        return null;
    }

    public List<PartyMemberRecord> getPartyMembers(UUID leaderUuid) {
        List<PartyMemberRecord> list = new ArrayList<>();
        if (!available || leaderUuid == null) return list;
        String sql = "SELECT member_uuid, member_name, leader_uuid, joined_at FROM badapple_party_members WHERE leader_uuid = ? ORDER BY joined_at ASC";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, leaderUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new PartyMemberRecord(
                            UUID.fromString(rs.getString("member_uuid")),
                            rs.getString("member_name"),
                            UUID.fromString(rs.getString("leader_uuid")),
                            rs.getLong("joined_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load party members", e);
        }
        return list;
    }

    public boolean addPartyMember(UUID memberUuid, String memberName, UUID leaderUuid) {
        if (!available || memberUuid == null || leaderUuid == null) return false;
        String sql = """
            INSERT INTO badapple_party_members (member_uuid, member_name, leader_uuid, joined_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (member_uuid) DO UPDATE SET
                member_name = EXCLUDED.member_name,
                leader_uuid = EXCLUDED.leader_uuid,
                joined_at = EXCLUDED.joined_at""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, memberUuid.toString());
            ps.setString(2, memberName == null ? "" : memberName);
            ps.setString(3, leaderUuid.toString());
            ps.setLong(4, System.currentTimeMillis());
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to add party member", e);
            return false;
        }
    }

    public boolean removePartyMember(UUID memberUuid) {
        if (!available || memberUuid == null) return false;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_party_members WHERE member_uuid = ?")) {
            ps.setString(1, memberUuid.toString());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to remove party member", e);
            return false;
        }
    }

    public boolean promotePartyLeader(UUID oldLeaderUuid, UUID newLeaderUuid, String newLeaderName) {
        if (!available || oldLeaderUuid == null || newLeaderUuid == null) return false;
        String oldId = oldLeaderUuid.toString();
        String newId = newLeaderUuid.toString();
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("UPDATE badapple_parties SET leader_uuid = ?, leader_name = ? WHERE leader_uuid = ?")) {
                ps.setString(1, newId);
                ps.setString(2, newLeaderName == null ? "" : newLeaderName);
                ps.setString(3, oldId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("UPDATE badapple_party_members SET leader_uuid = ? WHERE leader_uuid = ?")) {
                ps.setString(1, newId);
                ps.setString(2, oldId);
                ps.executeUpdate();
            }
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to promote party leader", e);
            return false;
        }
    }

    public void updatePartyServer(UUID leaderUuid, String serverName) {
        if (!available || leaderUuid == null || serverName == null) return;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE badapple_parties SET server_name = ? WHERE leader_uuid = ?")) {
            ps.setString(1, serverName);
            ps.setString(2, leaderUuid.toString());
            ps.executeUpdate();
        } catch (SQLException ignored) { }
    }

    public void upsertPartyInvite(UUID targetUuid, UUID leaderUuid, String leaderName, long ttlMs) {
        if (!available || targetUuid == null || leaderUuid == null) return;
        String sql = """
            INSERT INTO badapple_party_invites (target_uuid, leader_uuid, leader_name, expires_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (target_uuid, leader_uuid) DO UPDATE SET
                leader_name = EXCLUDED.leader_name,
                expires_at = EXCLUDED.expires_at""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetUuid.toString());
            ps.setString(2, leaderUuid.toString());
            ps.setString(3, leaderName == null ? "" : leaderName);
            ps.setLong(4, System.currentTimeMillis() + ttlMs);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to upsert party invite", e);
        }
    }

    public List<PartyInviteRecord> getPartyInvites(UUID targetUuid) {
        List<PartyInviteRecord> list = new ArrayList<>();
        if (!available || targetUuid == null) return list;
        long now = System.currentTimeMillis();
        String sql = "SELECT target_uuid, leader_uuid, leader_name, expires_at FROM badapple_party_invites WHERE target_uuid = ? AND expires_at > ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetUuid.toString());
            ps.setLong(2, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new PartyInviteRecord(
                            UUID.fromString(rs.getString("target_uuid")),
                            UUID.fromString(rs.getString("leader_uuid")),
                            rs.getString("leader_name"),
                            rs.getLong("expires_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load party invites", e);
        }
        return list;
    }

    public void deletePartyInvite(UUID targetUuid, UUID leaderUuid) {
        if (!available || targetUuid == null || leaderUuid == null) return;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_party_invites WHERE target_uuid = ? AND leader_uuid = ?")) {
            ps.setString(1, targetUuid.toString());
            ps.setString(2, leaderUuid.toString());
            ps.executeUpdate();
        } catch (SQLException ignored) { }
    }

    private List<String> fromJsonList(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            List<String> list = GSON.fromJson(json, LIST_TYPE);
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}
