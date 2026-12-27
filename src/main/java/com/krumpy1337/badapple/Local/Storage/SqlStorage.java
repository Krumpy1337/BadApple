package com.krumpy1337.badapple.Local.Storage;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.lang.reflect.Type;
import java.sql.Connection;
import java.sql.DriverManager;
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
import java.util.function.BiConsumer;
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
    private volatile BiConsumer<String, String> notifyListener;
    private volatile boolean notifyRunning = false;
    private Thread notifyThread;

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

    public record KnownPlayerRecord(UUID uuid, String name, String group, boolean muted, long muteExpiresAt,
                                    int coins, boolean online, String serverName, long updatedAt) {}

    public record TicketRecord(long id, String kind, String reporterUuid, String reporterName,
                               String targetName, String serverName, String reason, String status,
                               String claimedBy, String resolution, long createdAt, long updatedAt) {}

    public record HomeRecord(UUID uuid, String homeName, String serverName, String worldName,
                             double x, double y, double z, float yaw, float pitch, String icon, long updatedAt) {}

    public record WarpRecord(String warpName, String serverName, String worldName,
                             double x, double y, double z, float yaw, float pitch,
                             String icon, String permission, String description, String createdBy, long updatedAt) {}

    public record AuctionRecord(long id, UUID sellerUuid, String sellerName, String itemYaml, String itemName,
                                int price, String status, String buyerUuid, String buyerName,
                                boolean sellerClaimed, boolean itemClaimed, long expiresAt, long createdAt) {}

    public record BlockAuditRecord(long id, String worldName, int x, int y, int z,
                                   String actorUuid, String actorName, String action,
                                   String oldType, String oldData, String newType, String newData,
                                   String detail, boolean rolledBack, long createdAt) {}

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
                        setting_value TEXT NOT NULL DEFAULT '',
                        updated_at BIGINT NOT NULL DEFAULT 0
                    )""");
                if ("postgres".equals(type)) {
                    try {
                        st.executeUpdate("ALTER TABLE badapple_settings ALTER COLUMN setting_value TYPE TEXT");
                    } catch (SQLException ignored) { }
                }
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
                if ("postgres".equals(type)) {
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_tickets (
                            id BIGSERIAL PRIMARY KEY,
                            kind VARCHAR(16) NOT NULL DEFAULT 'REPORT',
                            reporter_uuid VARCHAR(36) NOT NULL,
                            reporter_name VARCHAR(32) NOT NULL,
                            target_name VARCHAR(32) NOT NULL DEFAULT '',
                            server_name VARCHAR(64) NOT NULL DEFAULT '',
                            reason TEXT NOT NULL DEFAULT '',
                            status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
                            claimed_by VARCHAR(32) NOT NULL DEFAULT '',
                            resolution TEXT NOT NULL DEFAULT '',
                            created_at BIGINT NOT NULL DEFAULT 0,
                            updated_at BIGINT NOT NULL DEFAULT 0
                        )""");
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_auctions (
                            id BIGSERIAL PRIMARY KEY,
                            seller_uuid VARCHAR(36) NOT NULL,
                            seller_name VARCHAR(32) NOT NULL,
                            item_yaml TEXT NOT NULL,
                            item_name VARCHAR(128) NOT NULL DEFAULT '',
                            price INT NOT NULL,
                            status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
                            buyer_uuid VARCHAR(36) NOT NULL DEFAULT '',
                            buyer_name VARCHAR(32) NOT NULL DEFAULT '',
                            seller_claimed BOOLEAN NOT NULL DEFAULT FALSE,
                            item_claimed BOOLEAN NOT NULL DEFAULT FALSE,
                            expires_at BIGINT NOT NULL DEFAULT 0,
                            created_at BIGINT NOT NULL DEFAULT 0
                        )""");
                } else {
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_tickets (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            kind VARCHAR(16) NOT NULL DEFAULT 'REPORT',
                            reporter_uuid VARCHAR(36) NOT NULL,
                            reporter_name VARCHAR(32) NOT NULL,
                            target_name VARCHAR(32) NOT NULL DEFAULT '',
                            server_name VARCHAR(64) NOT NULL DEFAULT '',
                            reason TEXT NOT NULL DEFAULT '',
                            status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
                            claimed_by VARCHAR(32) NOT NULL DEFAULT '',
                            resolution TEXT NOT NULL DEFAULT '',
                            created_at BIGINT NOT NULL DEFAULT 0,
                            updated_at BIGINT NOT NULL DEFAULT 0
                        )""");
                    st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS badapple_auctions (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            seller_uuid VARCHAR(36) NOT NULL,
                            seller_name VARCHAR(32) NOT NULL,
                            item_yaml TEXT NOT NULL,
                            item_name VARCHAR(128) NOT NULL DEFAULT '',
                            price INT NOT NULL,
                            status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
                            buyer_uuid VARCHAR(36) NOT NULL DEFAULT '',
                            buyer_name VARCHAR(32) NOT NULL DEFAULT '',
                            seller_claimed BOOLEAN NOT NULL DEFAULT FALSE,
                            item_claimed BOOLEAN NOT NULL DEFAULT FALSE,
                            expires_at BIGINT NOT NULL DEFAULT 0,
                            created_at BIGINT NOT NULL DEFAULT 0
                        )""");
                }
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_homes (
                        uuid VARCHAR(36) NOT NULL,
                        home_name VARCHAR(48) NOT NULL,
                        server_name VARCHAR(64) NOT NULL DEFAULT '',
                        world_name VARCHAR(64) NOT NULL,
                        x DOUBLE PRECISION NOT NULL,
                        y DOUBLE PRECISION NOT NULL,
                        z DOUBLE PRECISION NOT NULL,
                        yaw REAL NOT NULL DEFAULT 0,
                        pitch REAL NOT NULL DEFAULT 0,
                        icon VARCHAR(48) NOT NULL DEFAULT 'RED_BED',
                        updated_at BIGINT NOT NULL DEFAULT 0,
                        PRIMARY KEY (uuid, home_name)
                    )""");
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS badapple_warps (
                        warp_name VARCHAR(48) PRIMARY KEY,
                        server_name VARCHAR(64) NOT NULL DEFAULT '',
                        world_name VARCHAR(64) NOT NULL,
                        x DOUBLE PRECISION NOT NULL,
                        y DOUBLE PRECISION NOT NULL,
                        z DOUBLE PRECISION NOT NULL,
                        yaw REAL NOT NULL DEFAULT 0,
                        pitch REAL NOT NULL DEFAULT 0,
                        icon VARCHAR(48) NOT NULL DEFAULT 'ENDER_PEARL',
                        permission VARCHAR(128) NOT NULL DEFAULT '',
                        description VARCHAR(255) NOT NULL DEFAULT '',
                        created_by VARCHAR(64) NOT NULL DEFAULT '',
                        updated_at BIGINT NOT NULL DEFAULT 0
                    )""");
                if ("postgres".equals(type)) {
                    try {
                        st.executeUpdate("ALTER TABLE badapple_warps ALTER COLUMN created_by TYPE VARCHAR(64)");
                    } catch (SQLException ignored) { }
                }
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_badapple_tickets_status ON badapple_tickets(status, created_at)");
                st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_badapple_auctions_status ON badapple_auctions(status, expires_at)");
            }

            writeExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "BadApple-SQL-Writer");
                t.setDaemon(true);
                return t;
            });
            available = true;
            if ("postgres".equals(type)) {
                startNotifyListener();
            }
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
        stopNotifyListener();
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
                publishNotify(conn, "groups", group.name());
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
                publishNotify(conn, "groups", name);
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
                publishNotify(conn, "groups", name);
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
                publishNotify(conn, "groups", name);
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
            publishNotify(conn, "player", player.uuid().toString());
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
                publishNotify(conn, "moderation", targetName == null ? "" : targetName);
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
                publishNotify(conn, "moderation", targetUuid.toString());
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

    public Map<String, String> loadAllSettings() {
        Map<String, String> result = new LinkedHashMap<>();
        if (!available) return result;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT setting_key, setting_value FROM badapple_settings");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.put(rs.getString("setting_key"), rs.getString("setting_value"));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load all settings", e);
        }
        return result;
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
                publishNotify(conn, "settings", key);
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
                publishNotify(conn, "chat", channel == null || channel.isBlank() ? "global" : channel);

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
        return getActiveBan(targetUuid, "");
    }

    public PunishmentRecord getActiveBan(UUID targetUuid, String targetName) {
        if (!available || (targetUuid == null && (targetName == null || targetName.isBlank()))) return null;
        String sql = """
            SELECT id, target_uuid, target_name, actor_name, action, reason, expires_at, created_at, active
            FROM badapple_punishments
            WHERE (target_uuid = ? OR LOWER(target_name) = LOWER(?)) AND action = 'BAN' AND active = TRUE
            ORDER BY created_at DESC
            LIMIT 1""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetUuid != null ? targetUuid.toString() : "");
            ps.setString(2, targetName != null ? targetName.trim() : "");
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                PunishmentRecord rec = readPunishment(rs);
                if (rec.expiresAt() > 0L && System.currentTimeMillis() > rec.expiresAt()) {
                    try {
                        expirePunishments(UUID.fromString(rec.targetUuid()), "BAN");
                    } catch (IllegalArgumentException ignored) { }
                    return null;
                }
                return rec;
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to check active ban for " + targetName, e);
            return null;
        }
    }

    public int expireBanByName(String targetName) {
        if (!available || targetName == null || targetName.isBlank()) return 0;
        String sql = "UPDATE badapple_punishments SET active = FALSE WHERE LOWER(target_name) = LOWER(?) AND action = 'BAN' AND active = TRUE";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, targetName.trim());
            int count = ps.executeUpdate();
            if (count > 0) publishNotify(conn, "moderation", targetName.trim());
            return count;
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
                String cleanKind = kind.trim().toLowerCase(Locale.ROOT);
                ps.setString(1, cleanKind);
                ps.setString(2, templateId.trim().toLowerCase(Locale.ROOT));
                ps.setString(3, payloadYaml == null ? "" : payloadYaml);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
                publishNotify(conn, "template", cleanKind);
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to save shared template", e);
            }
        });
    }

    public void deleteSharedTemplate(String kind, String templateId) {
        if (!available || kind == null || templateId == null || writeExecutor == null) return;
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_templates WHERE kind = ? AND template_id = ?")) {
                String cleanKind = kind.trim().toLowerCase(Locale.ROOT);
                ps.setString(1, cleanKind);
                ps.setString(2, templateId.trim().toLowerCase(Locale.ROOT));
                ps.executeUpdate();
                publishNotify(conn, "template", cleanKind);
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Failed to delete shared template", e);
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

    // --- PostgreSQL LISTEN / NOTIFY Real-Time Event Bus ---

    public void setNotifyListener(BiConsumer<String, String> listener) {
        this.notifyListener = listener;
    }

    private void publishNotify(Connection conn, String eventType, String payload) {
        if (!"postgres".equals(type) || conn == null || eventType == null) return;
        String msg = eventType + ":" + (payload == null ? "" : payload);
        if (msg.length() > 7500) msg = msg.substring(0, 7500);
        try (PreparedStatement ps = conn.prepareStatement("SELECT pg_notify('badapple_events', ?)")) {
            ps.setString(1, msg);
            ps.execute();
        } catch (SQLException ignored) { }
    }

    private void startNotifyListener() {
        if (notifyRunning || jdbcUrl == null || !"postgres".equals(type)) return;
        notifyRunning = true;
        notifyThread = new Thread(() -> {
            long backoffMs = 1000L;
            while (notifyRunning && available) {
                try (Connection conn = DriverManager.getConnection(jdbcUrl, username, password);
                     Statement st = conn.createStatement()) {
                    st.execute("LISTEN badapple_events");
                    backoffMs = 1000L;
                    org.postgresql.PGConnection pgConn = conn.unwrap(org.postgresql.PGConnection.class);
                    while (notifyRunning && available && !conn.isClosed()) {
                        org.postgresql.PGNotification[] notes = pgConn.getNotifications(1000);
                        if (notes != null) {
                            BiConsumer<String, String> listener = notifyListener;
                            for (org.postgresql.PGNotification n : notes) {
                                if (listener == null || n.getParameter() == null) continue;
                                String raw = n.getParameter();
                                int idx = raw.indexOf(':');
                                String eventType = idx >= 0 ? raw.substring(0, idx) : raw;
                                String payload = idx >= 0 ? raw.substring(idx + 1) : "";
                                try {
                                    listener.accept(eventType, payload);
                                } catch (Throwable ignored) { }
                            }
                        }
                    }
                } catch (Throwable e) {
                    if (!notifyRunning || !available) break;
                    try {
                        Thread.sleep(backoffMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    backoffMs = Math.min(15_000L, backoffMs * 2L);
                }
            }
        }, "BadApple-PG-Notify");
        notifyThread.setDaemon(true);
        notifyThread.start();
    }

    private void stopNotifyListener() {
        notifyRunning = false;
        if (notifyThread != null) {
            notifyThread.interrupt();
            notifyThread = null;
        }
    }

    // --- Known / Cross-Server Player Lookup ---

    public List<KnownPlayerRecord> listKnownPlayers(String searchQuery, int limit) {
        List<KnownPlayerRecord> list = new ArrayList<>();
        if (!available) return list;
        String q = searchQuery == null ? "" : searchQuery.trim();
        String sql = """
            SELECT p.uuid, p.name, p.group_name, p.muted, p.mute_expires_at, p.coins, p.updated_at,
                   COALESCE(pr.online, 0) AS is_online, COALESCE(pr.server_name, '') AS server_name,
                   COALESCE(pr.updated_at, 0) AS presence_at
            FROM badapple_players p
            LEFT JOIN badapple_presence pr ON pr.uuid = p.uuid
            WHERE LOWER(p.name) LIKE LOWER(?)
            ORDER BY COALESCE(pr.online, 0) DESC, p.updated_at DESC
            LIMIT ?""";
        long now = System.currentTimeMillis();
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + q + "%");
            ps.setInt(2, Math.max(1, Math.min(limit, 200)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    try {
                        boolean online = rs.getInt("is_online") == 1 && (now - rs.getLong("presence_at")) <= 90_000L;
                        list.add(new KnownPlayerRecord(
                                UUID.fromString(rs.getString("uuid")),
                                rs.getString("name"),
                                rs.getString("group_name"),
                                rs.getBoolean("muted"),
                                rs.getLong("mute_expires_at"),
                                rs.getInt("coins"),
                                online,
                                rs.getString("server_name"),
                                rs.getLong("updated_at")));
                    } catch (IllegalArgumentException ignored) { }
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to list known players", e);
        }
        return list;
    }

    // --- Support Tickets & Player Reports ---

    public long createTicket(String kind, UUID reporterUuid, String reporterName,
                             String targetName, String serverName, String reason) {
        if (!available || reporterUuid == null) return -1L;
        long now = System.currentTimeMillis();
        String sql = """
            INSERT INTO badapple_tickets (kind, reporter_uuid, reporter_name, target_name, server_name, reason, status, claimed_by, resolution, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, 'OPEN', '', '', ?, ?)""";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, kind == null ? "REPORT" : kind.toUpperCase(Locale.ROOT));
            ps.setString(2, reporterUuid.toString());
            ps.setString(3, reporterName == null ? "" : reporterName);
            ps.setString(4, targetName == null ? "" : targetName);
            ps.setString(5, serverName == null ? "" : serverName);
            ps.setString(6, reason == null ? "" : reason);
            ps.setLong(7, now);
            ps.setLong(8, now);
            ps.executeUpdate();
            publishNotify(conn, "ticket", "created");
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 1L;
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to create ticket", e);
            return -1L;
        }
    }

    public List<TicketRecord> loadTickets(boolean includeResolved, int limit) {
        List<TicketRecord> list = new ArrayList<>();
        if (!available) return list;
        String sql = includeResolved
                ? "SELECT id, kind, reporter_uuid, reporter_name, target_name, server_name, reason, status, claimed_by, resolution, created_at, updated_at FROM badapple_tickets ORDER BY created_at DESC LIMIT ?"
                : "SELECT id, kind, reporter_uuid, reporter_name, target_name, server_name, reason, status, claimed_by, resolution, created_at, updated_at FROM badapple_tickets WHERE status <> 'RESOLVED' ORDER BY created_at DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, Math.min(limit, 100)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new TicketRecord(
                            rs.getLong("id"), rs.getString("kind"), rs.getString("reporter_uuid"),
                            rs.getString("reporter_name"), rs.getString("target_name"), rs.getString("server_name"),
                            rs.getString("reason"), rs.getString("status"), rs.getString("claimed_by"),
                            rs.getString("resolution"), rs.getLong("created_at"), rs.getLong("updated_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load tickets", e);
        }
        return list;
    }

    public TicketRecord getTicket(long id) {
        if (!available || id <= 0L) return null;
        String sql = "SELECT id, kind, reporter_uuid, reporter_name, target_name, server_name, reason, status, claimed_by, resolution, created_at, updated_at FROM badapple_tickets WHERE id = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new TicketRecord(
                            rs.getLong("id"), rs.getString("kind"), rs.getString("reporter_uuid"),
                            rs.getString("reporter_name"), rs.getString("target_name"), rs.getString("server_name"),
                            rs.getString("reason"), rs.getString("status"), rs.getString("claimed_by"),
                            rs.getString("resolution"), rs.getLong("created_at"), rs.getLong("updated_at"));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to get ticket " + id, e);
        }
        return null;
    }

    public boolean updateTicket(long id, String status, String claimedBy, String resolution) {
        if (!available || id <= 0L) return false;
        String sql = "UPDATE badapple_tickets SET status = ?, claimed_by = ?, resolution = ?, updated_at = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status == null ? "OPEN" : status.toUpperCase(Locale.ROOT));
            ps.setString(2, claimedBy == null ? "" : claimedBy);
            ps.setString(3, resolution == null ? "" : resolution);
            ps.setLong(4, System.currentTimeMillis());
            ps.setLong(5, id);
            boolean ok = ps.executeUpdate() > 0;
            if (ok) publishNotify(conn, "ticket", String.valueOf(id));
            return ok;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to update ticket " + id, e);
            return false;
        }
    }

    // --- Homes & Warps ---

    public List<HomeRecord> loadHomes(UUID uuid) {
        List<HomeRecord> list = new ArrayList<>();
        if (!available || uuid == null) return list;
        String sql = "SELECT uuid, home_name, server_name, world_name, x, y, z, yaw, pitch, icon, updated_at FROM badapple_homes WHERE uuid = ? ORDER BY home_name ASC";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new HomeRecord(
                            UUID.fromString(rs.getString("uuid")), rs.getString("home_name"),
                            rs.getString("server_name"), rs.getString("world_name"),
                            rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("z"),
                            rs.getFloat("yaw"), rs.getFloat("pitch"), rs.getString("icon"),
                            rs.getLong("updated_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load homes for " + uuid, e);
        }
        return list;
    }

    public boolean saveHome(HomeRecord home) {
        if (!available || home == null || home.uuid() == null) return false;
        String sql = """
            INSERT INTO badapple_homes (uuid, home_name, server_name, world_name, x, y, z, yaw, pitch, icon, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (uuid, home_name) DO UPDATE SET
                server_name = EXCLUDED.server_name, world_name = EXCLUDED.world_name,
                x = EXCLUDED.x, y = EXCLUDED.y, z = EXCLUDED.z, yaw = EXCLUDED.yaw, pitch = EXCLUDED.pitch,
                icon = EXCLUDED.icon, updated_at = EXCLUDED.updated_at""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, home.uuid().toString());
            ps.setString(2, home.homeName().toLowerCase(Locale.ROOT));
            ps.setString(3, home.serverName());
            ps.setString(4, home.worldName());
            ps.setDouble(5, home.x());
            ps.setDouble(6, home.y());
            ps.setDouble(7, home.z());
            ps.setFloat(8, home.yaw());
            ps.setFloat(9, home.pitch());
            ps.setString(10, home.icon() == null || home.icon().isBlank() ? "RED_BED" : home.icon());
            ps.setLong(11, System.currentTimeMillis());
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to save home", e);
            return false;
        }
    }

    public boolean deleteHome(UUID uuid, String homeName) {
        if (!available || uuid == null || homeName == null) return false;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_homes WHERE uuid = ? AND LOWER(home_name) = LOWER(?)")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, homeName.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to delete home", e);
            return false;
        }
    }

    public List<WarpRecord> loadWarps() {
        List<WarpRecord> list = new ArrayList<>();
        if (!available) return list;
        String sql = "SELECT warp_name, server_name, world_name, x, y, z, yaw, pitch, icon, permission, description, created_by, updated_at FROM badapple_warps ORDER BY warp_name ASC";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new WarpRecord(
                        rs.getString("warp_name"), rs.getString("server_name"), rs.getString("world_name"),
                        rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("z"),
                        rs.getFloat("yaw"), rs.getFloat("pitch"), rs.getString("icon"),
                        rs.getString("permission"), rs.getString("description"),
                        rs.getString("created_by"), rs.getLong("updated_at")));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load warps", e);
        }
        return list;
    }

    public boolean saveWarp(WarpRecord warp) {
        if (!available || warp == null || warp.warpName() == null) return false;
        String sql = """
            INSERT INTO badapple_warps (warp_name, server_name, world_name, x, y, z, yaw, pitch, icon, permission, description, created_by, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (warp_name) DO UPDATE SET
                server_name = EXCLUDED.server_name, world_name = EXCLUDED.world_name,
                x = EXCLUDED.x, y = EXCLUDED.y, z = EXCLUDED.z, yaw = EXCLUDED.yaw, pitch = EXCLUDED.pitch,
                icon = EXCLUDED.icon, permission = EXCLUDED.permission, description = EXCLUDED.description,
                created_by = EXCLUDED.created_by, updated_at = EXCLUDED.updated_at""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, warp.warpName().toLowerCase(Locale.ROOT));
            ps.setString(2, warp.serverName());
            ps.setString(3, warp.worldName());
            ps.setDouble(4, warp.x());
            ps.setDouble(5, warp.y());
            ps.setDouble(6, warp.z());
            ps.setFloat(7, warp.yaw());
            ps.setFloat(8, warp.pitch());
            ps.setString(9, warp.icon() == null || warp.icon().isBlank() ? "ENDER_PEARL" : warp.icon());
            ps.setString(10, warp.permission() == null ? "" : warp.permission());
            ps.setString(11, warp.description() == null ? "" : warp.description());
            String createdBy = warp.createdBy() == null ? "" : (warp.createdBy().length() > 64 ? warp.createdBy().substring(0, 64) : warp.createdBy());
            ps.setString(12, createdBy);
            ps.setLong(13, System.currentTimeMillis());
            ps.executeUpdate();
            publishNotify(conn, "warps", warp.warpName());
            return true;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to save warp", e);
            return false;
        }
    }

    public boolean deleteWarp(String warpName) {
        if (!available || warpName == null) return false;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM badapple_warps WHERE LOWER(warp_name) = LOWER(?)")) {
            ps.setString(1, warpName.trim());
            boolean ok = ps.executeUpdate() > 0;
            if (ok) publishNotify(conn, "warps", warpName.trim());
            return ok;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to delete warp", e);
            return false;
        }
    }

    // --- Cross-Server Auction House (/ah) ---

    public long createAuctionListing(UUID sellerUuid, String sellerName, String itemYaml,
                                     String itemName, int price, long expiresAt) {
        if (!available || sellerUuid == null || itemYaml == null || price <= 0) return -1L;
        long now = System.currentTimeMillis();
        String sql = """
            INSERT INTO badapple_auctions (seller_uuid, seller_name, item_yaml, item_name, price, status, buyer_uuid, buyer_name, seller_claimed, item_claimed, expires_at, created_at)
            VALUES (?, ?, ?, ?, ?, 'ACTIVE', '', '', FALSE, FALSE, ?, ?)""";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, sellerUuid.toString());
            ps.setString(2, sellerName == null ? "" : sellerName);
            ps.setString(3, itemYaml);
            ps.setString(4, itemName == null ? "" : itemName);
            ps.setInt(5, price);
            ps.setLong(6, expiresAt);
            ps.setLong(7, now);
            ps.executeUpdate();
            publishNotify(conn, "auction", "new");
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 1L;
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to create auction listing", e);
            return -1L;
        }
    }

    public List<AuctionRecord> loadActiveAuctions(int limit) {
        List<AuctionRecord> list = new ArrayList<>();
        if (!available) return list;
        long now = System.currentTimeMillis();
        String sql = "SELECT id, seller_uuid, seller_name, item_yaml, item_name, price, status, buyer_uuid, buyer_name, seller_claimed, item_claimed, expires_at, created_at FROM badapple_auctions WHERE status = 'ACTIVE' AND expires_at > ? ORDER BY created_at DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, now);
            ps.setInt(2, Math.max(1, Math.min(limit, 150)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(readAuction(rs));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load active auctions", e);
        }
        return list;
    }

    public List<AuctionRecord> loadPlayerAuctions(UUID playerUuid) {
        List<AuctionRecord> list = new ArrayList<>();
        if (!available || playerUuid == null) return list;
        String uid = playerUuid.toString();
        String sql = """
            SELECT id, seller_uuid, seller_name, item_yaml, item_name, price, status, buyer_uuid, buyer_name, seller_claimed, item_claimed, expires_at, created_at
            FROM badapple_auctions
            WHERE (seller_uuid = ? AND (status = 'ACTIVE' OR seller_claimed = FALSE))
               OR (buyer_uuid = ? AND status = 'SOLD' AND item_claimed = FALSE)
            ORDER BY created_at DESC LIMIT 100""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uid);
            ps.setString(2, uid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(readAuction(rs));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load player auctions", e);
        }
        return list;
    }

    public AuctionRecord getAuction(long id) {
        if (!available || id <= 0L) return null;
        String sql = "SELECT id, seller_uuid, seller_name, item_yaml, item_name, price, status, buyer_uuid, buyer_name, seller_claimed, item_claimed, expires_at, created_at FROM badapple_auctions WHERE id = ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readAuction(rs) : null;
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to get auction " + id, e);
            return null;
        }
    }

    public boolean buyAuctionListing(long id, UUID buyerUuid, String buyerName, long now) {
        if (!available || id <= 0L || buyerUuid == null) return false;
        String sql = """
            UPDATE badapple_auctions
            SET status = 'SOLD', buyer_uuid = ?, buyer_name = ?
            WHERE id = ? AND status = 'ACTIVE' AND expires_at > ? AND seller_uuid <> ?""";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, buyerUuid.toString());
            ps.setString(2, buyerName == null ? "" : buyerName);
            ps.setLong(3, id);
            ps.setLong(4, now);
            ps.setString(5, buyerUuid.toString());
            boolean ok = ps.executeUpdate() == 1;
            if (ok) publishNotify(conn, "auction", "sold:" + id);
            return ok;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to buy auction listing " + id, e);
            return false;
        }
    }

    public boolean cancelAuctionListing(long id, UUID sellerUuid) {
        if (!available || id <= 0L || sellerUuid == null) return false;
        String sql = "UPDATE badapple_auctions SET status = 'CANCELLED' WHERE id = ? AND seller_uuid = ? AND status = 'ACTIVE'";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.setString(2, sellerUuid.toString());
            boolean ok = ps.executeUpdate() == 1;
            if (ok) publishNotify(conn, "auction", "cancelled:" + id);
            return ok;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to cancel auction listing " + id, e);
            return false;
        }
    }

    public boolean markAuctionSellerClaimed(long id, UUID sellerUuid) {
        if (!available || id <= 0L || sellerUuid == null) return false;
        String sql = "UPDATE badapple_auctions SET seller_claimed = TRUE WHERE id = ? AND seller_uuid = ? AND seller_claimed = FALSE";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.setString(2, sellerUuid.toString());
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to mark auction seller claimed " + id, e);
            return false;
        }
    }

    public boolean markAuctionItemClaimed(long id, UUID buyerUuid) {
        if (!available || id <= 0L || buyerUuid == null) return false;
        String sql = "UPDATE badapple_auctions SET item_claimed = TRUE WHERE id = ? AND buyer_uuid = ? AND status = 'SOLD' AND item_claimed = FALSE";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.setString(2, buyerUuid.toString());
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to mark auction item claimed " + id, e);
            return false;
        }
    }

    private AuctionRecord readAuction(ResultSet rs) throws SQLException {
        return new AuctionRecord(
                rs.getLong("id"),
                UUID.fromString(rs.getString("seller_uuid")),
                rs.getString("seller_name"),
                rs.getString("item_yaml"),
                rs.getString("item_name"),
                rs.getInt("price"),
                rs.getString("status"),
                rs.getString("buyer_uuid"),
                rs.getString("buyer_name"),
                rs.getBoolean("seller_claimed"),
                rs.getBoolean("item_claimed"),
                rs.getLong("expires_at"),
                rs.getLong("created_at"));
    }

    public void initBlockAuditTable() {
        if (!available) return;
        String idCol = "postgres".equals(type) ? "BIGSERIAL PRIMARY KEY" : "INTEGER PRIMARY KEY AUTOINCREMENT";
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS badapple_block_audit ("
                    + "id " + idCol + ", "
                    + "world_name VARCHAR(64) NOT NULL, "
                    + "x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, "
                    + "actor_uuid VARCHAR(40), actor_name VARCHAR(40) NOT NULL, "
                    + "action VARCHAR(24) NOT NULL, "
                    + "old_type VARCHAR(64), old_data TEXT, "
                    + "new_type VARCHAR(64), new_data TEXT, "
                    + "detail VARCHAR(180), "
                    + "rolled_back INT NOT NULL DEFAULT 0, "
                    + "created_at BIGINT NOT NULL)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_ba_audit_xyz ON badapple_block_audit (world_name, x, y, z, created_at)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_ba_audit_actor ON badapple_block_audit (actor_name, created_at)");
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to initialize badapple_block_audit table", e);
        }
    }

    public void insertBlockAuditBatch(List<BlockAuditRecord> rows) {
        if (!available || rows == null || rows.isEmpty()) return;
        String sql = "INSERT INTO badapple_block_audit "
                + "(world_name, x, y, z, actor_uuid, actor_name, action, old_type, old_data, new_type, new_data, detail, rolled_back, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection()) {
            boolean prevAuto = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (BlockAuditRecord r : rows) {
                    ps.setString(1, r.worldName());
                    ps.setInt(2, r.x());
                    ps.setInt(3, r.y());
                    ps.setInt(4, r.z());
                    ps.setString(5, r.actorUuid());
                    ps.setString(6, r.actorName());
                    ps.setString(7, r.action());
                    ps.setString(8, r.oldType());
                    ps.setString(9, r.oldData());
                    ps.setString(10, r.newType());
                    ps.setString(11, r.newData());
                    ps.setString(12, r.detail());
                    ps.setInt(13, r.rolledBack() ? 1 : 0);
                    ps.setLong(14, r.createdAt());
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                try { conn.rollback(); } catch (SQLException ignored) { }
                throw e;
            } finally {
                conn.setAutoCommit(prevAuto);
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to insert block audit batch", e);
        }
    }

    public List<BlockAuditRecord> queryBlockAuditAt(String worldName, int x, int y, int z, int limit) {
        List<BlockAuditRecord> out = new ArrayList<>();
        if (!available || worldName == null) return out;
        String sql = "SELECT id, world_name, x, y, z, actor_uuid, actor_name, action, old_type, old_data, new_type, new_data, detail, rolled_back, created_at "
                + "FROM badapple_block_audit WHERE world_name = ? AND x = ? AND y = ? AND z = ? ORDER BY created_at DESC, id DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, worldName);
            ps.setInt(2, x);
            ps.setInt(3, y);
            ps.setInt(4, z);
            ps.setInt(5, Math.max(1, Math.min(50, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(readBlockAudit(rs));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to query block audit at " + x + "," + y + "," + z, e);
        }
        return out;
    }

    public List<BlockAuditRecord> queryRecentBlockAudit(String actorFilter, int limit) {
        List<BlockAuditRecord> out = new ArrayList<>();
        if (!available) return out;
        boolean filterActor = actorFilter != null && !actorFilter.isBlank() && !"*".equals(actorFilter.trim());
        String sql = "SELECT id, world_name, x, y, z, actor_uuid, actor_name, action, old_type, old_data, new_type, new_data, detail, rolled_back, created_at "
                + "FROM badapple_block_audit "
                + (filterActor ? "WHERE LOWER(actor_name) = LOWER(?) " : "")
                + "ORDER BY created_at DESC, id DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            if (filterActor) ps.setString(idx++, actorFilter.trim());
            ps.setInt(idx, Math.max(1, Math.min(200, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(readBlockAudit(rs));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to query recent block audit", e);
        }
        return out;
    }

    public List<BlockAuditRecord> queryAuditForRollback(String worldName, int cx, int cy, int cz, int radius,
                                                        String actorFilter, long sinceMs, boolean restoreMode) {
        List<BlockAuditRecord> out = new ArrayList<>();
        if (!available || worldName == null) return out;
        boolean filterActor = actorFilter != null && !actorFilter.isBlank() && !"*".equals(actorFilter.trim());
        String sql = "SELECT id, world_name, x, y, z, actor_uuid, actor_name, action, old_type, old_data, new_type, new_data, detail, rolled_back, created_at "
                + "FROM badapple_block_audit WHERE world_name = ? "
                + "AND x BETWEEN ? AND ? AND y BETWEEN ? AND ? AND z BETWEEN ? AND ? "
                + "AND created_at >= ? AND rolled_back = ? "
                + "AND action IN ('BREAK', 'PLACE', 'BUCKET', 'EXPLODE') "
                + (filterActor ? "AND LOWER(actor_name) = LOWER(?) " : "")
                + (restoreMode ? "ORDER BY created_at ASC, id ASC LIMIT 25000" : "ORDER BY created_at DESC, id DESC LIMIT 25000");
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            ps.setString(idx++, worldName);
            ps.setInt(idx++, cx - radius);
            ps.setInt(idx++, cx + radius);
            ps.setInt(idx++, cy - radius);
            ps.setInt(idx++, cy + radius);
            ps.setInt(idx++, cz - radius);
            ps.setInt(idx++, cz + radius);
            ps.setLong(idx++, sinceMs);
            ps.setInt(idx++, restoreMode ? 1 : 0);
            if (filterActor) ps.setString(idx, actorFilter.trim());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(readBlockAudit(rs));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to query block audit for rollback", e);
        }
        return out;
    }

    public void markAuditRolledBack(List<Long> ids, boolean rolledBack) {
        if (!available || ids == null || ids.isEmpty()) return;
        String sql = "UPDATE badapple_block_audit SET rolled_back = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection()) {
            boolean prevAuto = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                int flag = rolledBack ? 1 : 0;
                for (Long id : ids) {
                    ps.setInt(1, flag);
                    ps.setLong(2, id);
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                try { conn.rollback(); } catch (SQLException ignored) { }
                throw e;
            } finally {
                conn.setAutoCommit(prevAuto);
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to update rolled_back flags", e);
        }
    }

    private BlockAuditRecord readBlockAudit(ResultSet rs) throws SQLException {
        return new BlockAuditRecord(
                rs.getLong("id"),
                rs.getString("world_name"),
                rs.getInt("x"),
                rs.getInt("y"),
                rs.getInt("z"),
                rs.getString("actor_uuid"),
                rs.getString("actor_name"),
                rs.getString("action"),
                rs.getString("old_type"),
                rs.getString("old_data"),
                rs.getString("new_type"),
                rs.getString("new_data"),
                rs.getString("detail"),
                rs.getInt("rolled_back") == 1,
                rs.getLong("created_at"));
    }

    public List<GuildRecord> getTopGuilds(int limit) {
        List<GuildRecord> out = new ArrayList<>();
        if (!available) return out;
        String sql = "SELECT id, name, tag, leader_uuid, motd, coins, tag_color, created_at FROM badapple_guilds ORDER BY coins DESC LIMIT ?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, Math.min(50, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new GuildRecord(
                            rs.getString("id"), rs.getString("name"), rs.getString("tag"),
                            rs.getString("leader_uuid"), rs.getString("motd"),
                            rs.getInt("coins"), rs.getString("tag_color"), rs.getLong("created_at")));
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Failed to load top guilds", e);
        }
        return out;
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
