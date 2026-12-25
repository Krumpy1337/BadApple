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
