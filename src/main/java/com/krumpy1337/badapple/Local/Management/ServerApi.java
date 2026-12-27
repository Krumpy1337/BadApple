package com.krumpy1337.badapple.Local.Management;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.Claims.ClaimManager;
import com.krumpy1337.badapple.Local.Commands.BroadcastCommand;
import com.krumpy1337.badapple.Local.Commands.HudStudioCommand;
import com.krumpy1337.badapple.Local.Commands.ReportTicketManager;
import com.krumpy1337.badapple.Local.Commands.ServerBioCommand;
import com.krumpy1337.badapple.Local.Minigames.MinigameManager;
import com.krumpy1337.badapple.Local.Moderation.BlockAuditManager;
import com.krumpy1337.badapple.Local.Social.AuctionHouseManager;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.PermissionManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkPreGenerationManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.Studio.HologramManager;
import com.krumpy1337.badapple.Local.Worlds.WorldManager;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

/** Authenticated, plugin-scoped HTTP API (v1). Place behind a TLS reverse proxy for remote access. */
public final class ServerApi {
    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final BadApple plugin;
    private final GroupManager groups;
    private final ChunkPreGenerationManager pregen;
    private final SqlStorage sqlStorage;
    private final File keyFile;
    private final SecureRandom random = new SecureRandom();
    private volatile NodeyardWebhookClient nodeyardClient;
    private volatile ReportTicketManager ticketManager;
    private volatile AuctionHouseManager auctionManager;
    private volatile HudStudioCommand hudStudio;
    private volatile ServerBioCommand serverBio;
    private volatile DiscordBridge discordBridge;
    private volatile BadAppleUpdater badAppleUpdater;
    private volatile ClaimManager claimManager;
    private volatile BlockAuditManager blockAuditManager;
    private volatile WorldManager worldManager;
    private volatile HologramManager hologramManager;
    private volatile MinigameManager minigameManager;
    private HttpServer server;
    private ExecutorService executor;
    private volatile byte[] keyHash;
    private volatile long keyFileLastModified = 0L;

    public ServerApi(BadApple plugin) {
        this(plugin, new GroupManager(), null, null);
    }

    public ServerApi(BadApple plugin, GroupManager groups, ChunkPreGenerationManager pregen) {
        this(plugin, groups, pregen, null);
    }

    public ServerApi(BadApple plugin, GroupManager groups, ChunkPreGenerationManager pregen, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.groups = groups != null ? groups : new GroupManager();
        this.pregen = pregen;
        this.sqlStorage = sqlStorage;
        this.keyFile = new File(plugin.getDataFolder(), "api-key.yml");
        loadKey();
    }

    public void setNodeyardClient(NodeyardWebhookClient nodeyardClient) {
        this.nodeyardClient = nodeyardClient;
    }

    public void setExtendedManagers(ReportTicketManager ticketManager, AuctionHouseManager auctionManager,
                                    HudStudioCommand hudStudio, ServerBioCommand serverBio, DiscordBridge discordBridge) {
        this.ticketManager = ticketManager;
        this.auctionManager = auctionManager;
        this.hudStudio = hudStudio;
        this.serverBio = serverBio;
        this.discordBridge = discordBridge;
    }

    public void setV26Managers(BadAppleUpdater updater, ClaimManager claimManager, BlockAuditManager blockAuditManager,
                               WorldManager worldManager, HologramManager hologramManager, MinigameManager minigameManager) {
        this.badAppleUpdater = updater;
        this.claimManager = claimManager;
        this.blockAuditManager = blockAuditManager;
        this.worldManager = worldManager;
        this.hologramManager = hologramManager;
        this.minigameManager = minigameManager;
    }

    public boolean isEnabled() {
        return server != null;
    }

    public String generateKey() {
        byte[] secret = new byte[32];
        random.nextBytes(secret);
        String apiKey = "ba_" + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        byte[] replacementHash = hash(apiKey);
        saveKey(replacementHash);
        keyHash = replacementHash;
        return apiKey;
    }

    public void installProvisionedKey(String key) {
        if (keyHash != null || key == null || !key.matches("ba_[A-Za-z0-9_-]{43}")) return;
        byte[] provisionedHash = hash(key);
        saveKey(provisionedHash);
        keyHash = provisionedHash;
    }

    public boolean revokeKey() {
        if (keyHash == null) return false;
        try {
            Files.deleteIfExists(keyFile.toPath());
        } catch (IOException exception) {
            throw new IllegalStateException("Could not remove the stored API key.", exception);
        }
        keyHash = null;
        keyFileLastModified = 0L;
        return true;
    }

    public boolean hasKey() {
        reloadKeyFileIfChanged();
        return keyHash != null;
    }

    public String getAddress() {
        return plugin.getConfig().getString("api.bind-address", "127.0.0.1") + ":"
                + plugin.getConfig().getInt("api.port", 8787);
    }

    public String getPublicUrl() {
        String publicUrl = plugin.getConfig().getString("api.public-url", "");
        if (publicUrl == null) return "";
        return publicUrl.trim().replaceAll("/+$", "");
    }

    public void start() {
        if (!plugin.getConfig().getBoolean("api.enabled", true) || server != null) return;
        String bindAddress = plugin.getConfig().getString("api.bind-address", "127.0.0.1");
        int port = plugin.getConfig().getInt("api.port", 8787);
        if (port < 1 || port > 65535) throw new IllegalArgumentException("api.port must be between 1 and 65535.");

        try {
            server = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);
            server.createContext("/v1/", this::handleRequest);
            executor = Executors.newFixedThreadPool(4, runnable -> {
                Thread thread = new Thread(runnable, "BadApple-API");
                thread.setDaemon(true);
                return thread;
            });
            server.setExecutor(executor);
            server.start();
            plugin.getLogger().info("Server API v1 listening on " + getAddress());
        } catch (IOException exception) {
            plugin.getLogger().log(Level.SEVERE,
                    "Could not start the BadApple API on " + getAddress()
                            + ". Check that the address and port are available; the plugin will continue without the API.",
                    exception);
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        try {
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            applyCorsHeaders(exchange);

            String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
            String path = normalizePath(exchange.getRequestURI().getPath());

            if ("OPTIONS".equals(method)) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            if ("GET".equals(method) && "/v1/health".equals(path)) {
                sendJson(exchange, 200, mapOf(
                        "ok", true,
                        "status", "ok",
                        "plugin", "BadApple",
                        "apiVersion", "v1"
                ));
                return;
            }

            if (!authenticate(exchange)) {
                sendJson(exchange, 401, mapOf("error", "unauthorized"));
                return;
            }

            if ("GET".equals(method)) {
                switch (path) {
                    case "/v1/server" -> sendJson(exchange, 200, runSync(this::serverInfo));
                    case "/v1/players" -> sendJson(exchange, 200, runSync(this::playerInfo));
                    case "/v1/groups" -> sendJson(exchange, 200, runSync(this::groupInfo));
                    case "/v1/tracks" -> sendJson(exchange, 200, runSync(this::trackInfo));
                    case "/v1/pregeneration" -> sendJson(exchange, 200, runSync(this::pregenInfo));
                    case "/v1/punishments" -> sendJson(exchange, 200, runSync(this::punishmentInfo));
                    case "/v1/economy" -> sendJson(exchange, 200, economyInfo());
                    case "/v1/setup" -> sendJson(exchange, 200, runSync(this::setupInfo));
                    case "/v1/tickets" -> sendJson(exchange, 200, ticketsInfo());
                    case "/v1/auctions" -> sendJson(exchange, 200, auctionsInfo());
                    case "/v1/hud" -> sendJson(exchange, 200, runSync(this::hudInfo));
                    case "/v1/motd" -> sendJson(exchange, 200, runSync(this::motdInfo));
                    case "/v1/discord" -> sendJson(exchange, 200, runSync(this::discordInfo));
                    case "/v1/updater" -> sendJson(exchange, 200, updaterInfo());
                    case "/v1/claims" -> sendJson(exchange, 200, runSync(() -> claimManager != null ? claimManager.getSummary() : mapOf("totalClaims", 0)));
                    case "/v1/audit" -> sendJson(exchange, 200, auditQueryInfo(exchange.getRequestURI().getRawQuery()));
                    case "/v1/worlds" -> sendJson(exchange, 200, runSync(() -> mapOf("worlds", worldManager != null ? worldManager.getSummary() : List.of())));
                    case "/v1/holograms" -> sendJson(exchange, 200, runSync(() -> mapOf("holograms", hologramManager != null ? hologramManager.getSummary() : List.of())));
                    case "/v1/minigames" -> sendJson(exchange, 200, runSync(() -> mapOf("arenas", minigameManager != null ? minigameManager.getSummary() : List.of())));
                    default -> sendJson(exchange, 404, mapOf("error", "not_found"));
                }
            } else if ("POST".equals(method)) {
                JsonObject input = parseJsonObject(readBody(exchange));
                Object result = runSync(() -> mutate(path, input));
                sendJson(exchange, 200, mapOf("success", true, "result", result));
            } else {
                sendJson(exchange, 405, mapOf("error", "method_not_allowed"));
            }
        } catch (IllegalArgumentException exception) {
            sendJson(exchange, 400, mapOf("error", exception.getMessage()));
        } catch (IllegalStateException exception) {
            if ("server_busy".equals(exception.getMessage())) {
                sendJson(exchange, 503, mapOf("error", "server_busy"));
            } else {
                sendJson(exchange, 500, mapOf("error", exception.getMessage()));
            }
        } catch (Exception exception) {
            plugin.getLogger().log(Level.WARNING, "BadApple API request failed.", exception);
            if (exchange.getResponseCode() == -1) {
                sendJson(exchange, 500, mapOf("error", "request_failed"));
            }
        } finally {
            exchange.close();
        }
    }

    private void applyCorsHeaders(HttpExchange exchange) {
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        if (origin == null || origin.isBlank()) return;
        List<String> allowed = plugin.getConfig().getStringList("api.allowed-origins");
        if (allowed.contains("*") || allowed.contains(origin)) {
            exchange.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
            exchange.getResponseHeaders().set("Vary", "Origin");
            exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Authorization, Content-Type");
            exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        }
    }

    private String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) return "/";
        return rawPath.length() > 1 && rawPath.endsWith("/") ? rawPath.substring(0, rawPath.length() - 1) : rawPath;
    }

    private boolean authenticate(HttpExchange exchange) {
        reloadKeyFileIfChanged();
        if (keyHash == null) return false;
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null || !header.startsWith("Bearer ")) return false;
        byte[] providedHash = hash(header.substring(7).trim());
        return MessageDigest.isEqual(keyHash, providedHash);
    }

    private Map<String, Object> serverInfo() {
        double[] tps = Bukkit.getTPS();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("name", plugin.getServer().getName());
        info.put("version", Bukkit.getVersion());
        info.put("onlinePlayers", Bukkit.getOnlinePlayers().size());
        info.put("maxPlayers", Bukkit.getMaxPlayers());
        info.put("tps", tps.length > 0 ? Math.round(tps[0] * 100.0) / 100.0 : 20.0);
        info.put("uptimeMillis", System.currentTimeMillis() - plugin.getServerStartedAt());
        info.put("proxyType", plugin.isVelocityProxy() ? "velocity" : "none");
        info.put("serverName", plugin.getConfig().getString("server.name", ""));
        info.put("serverMode", plugin.getConfig().getString("server.mode", "smp"));
        info.put("maintenance", plugin.getConfig().getBoolean("maintenance.enabled", false));
        info.put("crossServerChat", plugin.getConfig().getBoolean("chat.cross-server", false));
        info.put("chatMuted", plugin.getConfig().getBoolean("chat.muted", false));
        info.put("chatSlowmodeSeconds", plugin.getConfig().getInt("chat.slowmode-seconds", 0));
        info.put("networkOnlinePlayers", BadApple.getNetworkOnlinePlayers());
        long now = System.currentTimeMillis();
        List<Map<String, Object>> servers = new ArrayList<>();
        for (var st : BadApple.getAllServerStatuses()) {
            servers.add(mapOf(
                    "name", st.serverName(),
                    "mode", st.serverMode(),
                    "onlinePlayers", st.onlinePlayers(),
                    "maxPlayers", st.maxPlayers(),
                    "tps", st.tps(),
                    "online", (now - st.updatedAt()) <= 20_000L));
        }
        info.put("servers", servers);
        info.put("memory", mapOf(
                "usedBytes", Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory(),
                "maxBytes", Runtime.getRuntime().maxMemory()));
        return info;
    }

    private List<Map<String, Object>> playerInfo() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", player.getName());
            row.put("uuid", player.getUniqueId().toString());
            row.put("world", player.getWorld().getName());
            row.put("group", groups.getGroup(player));
            row.put("prefix", GroupConfig.getGroupPrefix(groups.getGroup(player)));
            row.put("suffix", groups.getUserSuffix(player));
            row.put("coins", groups.getCoins(player));
            row.put("vanished", VanishManager.isVanished(player));
            row.put("muted", groups.isMuted(player) || player.hasMetadata("muted"));
            row.put("ping", player.getPing());
            row.put("tempGroup", groups.getTempGroup(player));
            row.put("tempGroupExpiresAt", groups.getTempGroupExpiresAt(player));
            result.add(row);
        }
        return result;
    }

    private List<Map<String, Object>> groupInfo() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String name : groups.getGroups()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", name);
            row.put("prefix", GroupConfig.getGroupPrefix(name));
            row.put("parent", groups.getParentGroup(name));
            row.put("weight", groups.getGroupWeight(name));
            row.put("permissions", GroupConfig.getPermissions(name));
            row.put("cosmetics", GroupConfig.getCosmetics(name));
            row.put("track", groups.getTrackForGroup(name));
            result.add(row);
        }
        return result;
    }

    private List<Map<String, Object>> trackInfo() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String name : groups.getTracks()) {
            result.add(mapOf("name", name, "groups", groups.getTrackGroups(name)));
        }
        return result;
    }

    private Map<String, Object> pregenInfo() {
        if (pregen == null || !pregen.hasTask()) {
            return mapOf("active", false, "running", false, "paused", false);
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("active", true);
        info.put("running", pregen.isRunning());
        info.put("paused", pregen.isPaused());
        info.put("world", pregen.getWorldName());
        info.put("centerX", pregen.getCenterX());
        info.put("centerZ", pregen.getCenterZ());
        info.put("radius", pregen.getRadius());
        info.put("progress", pregen.getProgress());
        info.put("total", pregen.getTotal());
        info.put("percent", Math.round(pregen.getPercentComplete() * 100.0) / 100.0);
        info.put("keepLoaded", pregen.isKeepLoaded());
        return info;
    }

    private List<Map<String, Object>> punishmentInfo() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (var p : groups.getRecentPunishments(50)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", p.id());
            row.put("targetUuid", p.targetUuid());
            row.put("targetName", p.targetName());
            row.put("actorName", p.actorName());
            row.put("action", p.action());
            row.put("reason", p.reason());
            row.put("expiresAt", p.expiresAt());
            row.put("createdAt", p.createdAt());
            row.put("active", p.active());
            result.add(row);
        }
        return result;
    }

    private Map<String, Object> economyInfo() {
        List<Map<String, Object>> top = new ArrayList<>();
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            for (var entry : sqlStorage.getTopBalances(15)) {
                top.add(mapOf(
                        "uuid", entry.uuid().toString(),
                        "name", entry.name(),
                        "coins", entry.coins()));
            }
        }
        return mapOf("top", top);
    }

    private Map<String, Object> setupInfo() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("setupCompleted", nodeyardClient != null
                ? nodeyardClient.isSetupCompleted()
                : plugin.getConfig().getBoolean("setup.completed", false));
        info.put("setupDismissed", nodeyardClient != null
                ? nodeyardClient.isSetupDismissed()
                : plugin.getConfig().getBoolean("setup.dismissed", false));
        info.put("serverName", plugin.getConfig().getString("server.name", ""));
        info.put("serverMode", plugin.getConfig().getString("server.mode", "smp"));
        info.put("proxyType", plugin.isVelocityProxy() ? "velocity" : plugin.getConfig().getString("proxy.type", ""));
        info.put("storageType", sqlStorage != null ? sqlStorage.getType() : plugin.getConfig().getString("storage.type", "sqlite"));
        info.put("nodeyardLinked", nodeyardClient != null && nodeyardClient.isLinked());
        info.put("nodeyardInstanceId", nodeyardClient != null ? nodeyardClient.getInstanceId() : "");
        info.put("nodeyardWebhookUrl", nodeyardClient != null ? nodeyardClient.getWebhookUrl() : "");
        return info;
    }

    private Map<String, Object> ticketsInfo() {
        List<Map<String, Object>> list = new ArrayList<>();
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            for (var t : sqlStorage.loadTickets(true, 100)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", t.id());
                row.put("kind", t.kind());
                row.put("reporterUuid", t.reporterUuid());
                row.put("reporterName", t.reporterName());
                row.put("targetName", t.targetName());
                row.put("serverName", t.serverName());
                row.put("reason", t.reason());
                row.put("status", t.status());
                row.put("claimedBy", t.claimedBy());
                row.put("resolution", t.resolution());
                row.put("createdAt", t.createdAt());
                row.put("updatedAt", t.updatedAt());
                list.add(row);
            }
        }
        return mapOf("tickets", list);
    }

    private Map<String, Object> auctionsInfo() {
        List<Map<String, Object>> list = new ArrayList<>();
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            for (var a : sqlStorage.loadActiveAuctions(100)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", a.id());
                row.put("sellerUuid", a.sellerUuid().toString());
                row.put("sellerName", a.sellerName());
                row.put("itemName", a.itemName());
                row.put("price", a.price());
                row.put("status", a.status());
                row.put("expiresAt", a.expiresAt());
                row.put("createdAt", a.createdAt());
                list.add(row);
            }
        }
        return mapOf("auctions", list);
    }

    private Map<String, Object> hudInfo() {
        return mapOf(
                "scoreboard", mapOf(
                        "enabled", plugin.getConfig().getBoolean("hud.scoreboard.enabled", true),
                        "title", plugin.getConfig().getString("hud.scoreboard.title", ""),
                        "lines", plugin.getConfig().getStringList("hud.scoreboard.lines")),
                "bossbar", mapOf(
                        "enabled", plugin.getConfig().getBoolean("hud.bossbar.enabled", true),
                        "text", plugin.getConfig().getString("hud.bossbar.text", ""),
                        "color", plugin.getConfig().getString("hud.bossbar.color", "RED")));
    }

    private Map<String, Object> motdInfo() {
        return mapOf(
                "enabled", plugin.getConfig().getBoolean("server-bio.enabled", true),
                "centerLines", plugin.getConfig().getBoolean("server-bio.center-lines", true),
                "line1", plugin.getConfig().getString("server-bio.line1", ""),
                "line2", plugin.getConfig().getString("server-bio.line2", ""),
                "maxPlayers", plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers()));
    }

    private Map<String, Object> discordInfo() {
        return mapOf(
                "enabled", plugin.getConfig().getBoolean("discord.enabled", false),
                "relayTickets", plugin.getConfig().getBoolean("discord.relay-tickets", true),
                "relayModeration", plugin.getConfig().getBoolean("discord.relay-moderation", true),
                "relayChat", plugin.getConfig().getBoolean("discord.relay-chat", false),
                "relayLifecycle", plugin.getConfig().getBoolean("discord.relay-lifecycle", true));
    }

    private Map<String, Object> updaterInfo() {
        String current = plugin.getPluginMeta().getVersion();
        if (badAppleUpdater == null) {
            return mapOf("currentVersion", current, "latestVersion", current, "updateAvailable", false, "staged", false);
        }
        BadAppleUpdater.UpdateInfo info = badAppleUpdater.getCachedInfo();
        if (info == null) {
            info = badAppleUpdater.checkForUpdatesAsync(false).join();
        }
        return mapOf(
                "currentVersion", info.currentVersion(),
                "latestVersion", info.latestVersion(),
                "updateAvailable", info.updateAvailable(),
                "source", info.source(),
                "downloadUrl", info.downloadUrl(),
                "staged", badAppleUpdater.isVersionStaged(info.latestVersion()),
                "error", info.error());
    }

    private Map<String, Object> auditQueryInfo(String rawQuery) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            return mapOf("enabled", false, "rows", List.of());
        }
        if (blockAuditManager != null) {
            blockAuditManager.flushOnce();
        }
        int limit = 50;
        String actor = null;
        if (rawQuery != null && !rawQuery.isBlank()) {
            for (String pair : rawQuery.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length != 2) continue;
                if ("limit".equalsIgnoreCase(kv[0])) {
                    try { limit = Math.max(1, Math.min(200, Integer.parseInt(kv[1]))); } catch (NumberFormatException ignored) { }
                } else if ("player".equalsIgnoreCase(kv[0])) {
                    actor = java.net.URLDecoder.decode(kv[1], StandardCharsets.UTF_8);
                }
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SqlStorage.BlockAuditRecord r : sqlStorage.queryRecentBlockAudit(actor, limit)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.id());
            m.put("world", r.worldName());
            m.put("x", r.x());
            m.put("y", r.y());
            m.put("z", r.z());
            m.put("actor", r.actorName());
            m.put("action", r.action());
            m.put("oldType", r.oldType());
            m.put("newType", r.newType());
            m.put("detail", r.detail());
            m.put("rolledBack", r.rolledBack());
            m.put("createdAt", r.createdAt());
            rows.add(m);
        }
        return mapOf("enabled", true, "rows", rows);
    }

    private Object mutate(String path, JsonObject input) {
        return switch (path) {
            case "/v1/updater/stage" -> {
                if (badAppleUpdater == null) throw new IllegalStateException("updater_unavailable");
                String result = badAppleUpdater.stageUpdateAsync((org.bukkit.command.CommandSender) null).join();
                yield mapOf("message", result);
            }
            case "/v1/groups/create" -> {
                String name = requiredString(input, "name");
                if (groups.groupExists(name)) throw new IllegalArgumentException("group_already_exists");
                groups.createGroup(name);
                audit("created group " + name);
                yield mapOf("group", name);
            }
            case "/v1/groups/delete" -> {
                String name = requiredExistingGroup(input, "name");
                groups.deleteGroup(name);
                groups.refreshOnlineMembers();
                audit("deleted group " + name);
                yield mapOf("group", name);
            }
            case "/v1/groups/prefix" -> {
                String name = requiredExistingGroup(input, "name");
                String prefix = requiredString(input, "prefix");
                groups.setGroupPrefix(name, prefix);
                groups.TabManager();
                audit("updated prefix for group " + name);
                yield mapOf("group", name, "prefix", prefix);
            }
            case "/v1/groups/weight" -> {
                String name = requiredExistingGroup(input, "name");
                int weight = requiredInt(input, "weight");
                groups.setGroupWeight(name, weight);
                groups.TabManager();
                audit("updated weight for group " + name + " to " + weight);
                yield mapOf("group", name, "weight", Math.max(1, weight));
            }
            case "/v1/groups/parent" -> {
                String name = requiredExistingGroup(input, "name");
                String parent = optionalString(input, "parent");
                if (!parent.isEmpty() && !groups.groupExists(parent)) {
                    throw new IllegalArgumentException("parent_group_not_found");
                }
                groups.setParentGroup(name, parent);
                groups.refreshOnlineMembers();
                audit("updated parent for group " + name + " to " + (parent.isEmpty() ? "none" : parent));
                yield mapOf("group", name, "parent", parent);
            }
            case "/v1/groups/permissions" -> {
                String name = requiredExistingGroup(input, "name");
                String action = requiredString(input, "action").toLowerCase(Locale.ROOT);
                String permission = requiredString(input, "permission");
                switch (action) {
                    case "add" -> groups.addPermission(name, permission);
                    case "remove" -> groups.removePermission(name, permission);
                    default -> throw new IllegalArgumentException("invalid_action");
                }
                groups.refreshOnlineMembers();
                audit(action + " permission " + permission + " on group " + name);
                yield mapOf("group", name, "action", action, "permission", permission);
            }
            case "/v1/players/group" -> {
                String playerName = requiredString(input, "player");
                String groupName = requiredExistingGroup(input, "group");
                String resolvedGroup = GroupConfig.resolveGroupName(groupName);
                Player online = Bukkit.getPlayerExact(playerName);
                if (online != null) {
                    groups.setGroup(online, resolvedGroup);
                    PermissionManager.applyGroupPermissions(online);
                    groups.TabManager();
                } else {
                    OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(playerName);
                    if (offline == null) throw new IllegalArgumentException("player_not_found");
                    groups.setGroupByUuid(offline.getUniqueId(), resolvedGroup, offline.getName());
                }
                audit("assigned group " + resolvedGroup + " to " + playerName);
                yield mapOf("player", playerName, "group", resolvedGroup);
            }
            case "/v1/players/promote", "/v1/players/demote" -> {
                String playerName = requiredString(input, "player");
                String track = requiredString(input, "track");
                Player player = Bukkit.getPlayerExact(playerName);
                String resultGroup;
                if (player != null) {
                    if ("/v1/players/promote".equals(path)) groups.promotePlayer(player, track);
                    else groups.demotePlayer(player, track);
                    resultGroup = groups.getGroup(player);
                } else {
                    UUID targetUuid = null;
                    String resolvedName = playerName;
                    if (sqlStorage != null && sqlStorage.isEnabled()) {
                        var stored = sqlStorage.findPlayerByName(playerName);
                        if (stored != null) {
                            targetUuid = stored.uuid();
                            resolvedName = stored.name();
                        }
                    }
                    if (targetUuid == null) {
                        OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(playerName);
                        if (offline == null) throw new IllegalArgumentException("player_not_found");
                        targetUuid = offline.getUniqueId();
                        if (offline.getName() != null) resolvedName = offline.getName();
                    }
                    resultGroup = "/v1/players/promote".equals(path)
                            ? groups.promotePlayerByUuid(targetUuid, resolvedName, track)
                            : groups.demotePlayerByUuid(targetUuid, resolvedName, track);
                }
                audit((path.endsWith("promote") ? "promoted " : "demoted ") + playerName + " on " + track);
                yield mapOf("player", playerName, "track", track, "group", resultGroup);
            }
            case "/v1/players/mute" -> {
                String playerName = requiredString(input, "player");
                boolean muted = requiredBoolean(input, "muted");
                String reason = optionalString(input, "reason");
                long durationSeconds = optionalLong(input, "durationSeconds", 0L);
                long durationMs = durationSeconds > 0 ? durationSeconds * 1000L : 0L;
                long expiresAt = (muted && durationMs > 0) ? System.currentTimeMillis() + durationMs : 0L;
                Player online = Bukkit.getPlayerExact(playerName);
                if (online != null) {
                    if (muted) groups.mutePlayer(online, "API", reason.isEmpty() ? "Muted via API" : reason, durationMs);
                    else groups.unmutePlayer(online, "API");
                    online.sendMessage(muted
                            ? "§cYou have been muted by an administrator."
                            : "§aYou have been unmuted.");
                } else {
                    OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(playerName);
                    if (offline == null) throw new IllegalArgumentException("player_not_found");
                    groups.setMutedByUuid(offline.getUniqueId(), muted, expiresAt, offline.getName());
                    groups.recordPunishment(offline.getUniqueId(), offline.getName(), "API",
                            muted ? "MUTE" : "UNMUTE", reason, expiresAt);
                }
                audit((muted ? "muted " : "unmuted ") + playerName);
                yield mapOf("player", playerName, "muted", muted, "expiresAt", expiresAt);
            }
            case "/v1/players/kick" -> {
                String playerName = requiredString(input, "player");
                String reason = optionalString(input, "reason");
                String finalReason = reason.isEmpty() ? "Kicked by an administrator." : reason;
                Player online = Bukkit.getPlayerExact(playerName);
                if (online != null) {
                    online.kick(net.kyori.adventure.text.Component.text(finalReason, net.kyori.adventure.text.format.NamedTextColor.RED));
                } else if (sqlStorage != null && sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "moderation", playerName,
                            "API", "API", "", "", "", "KICK|" + finalReason);
                } else {
                    throw new IllegalArgumentException("player_not_online");
                }
                audit("kicked " + playerName);
                yield mapOf("player", playerName);
            }
            case "/v1/players/coins" -> {
                String playerName = requiredString(input, "player");
                String action = requiredString(input, "action").toLowerCase(Locale.ROOT);
                int amount = requiredInt(input, "amount");
                Player online = Bukkit.getPlayerExact(playerName);
                int updatedCoins;
                if (online != null) {
                    switch (action) {
                        case "set" -> groups.setCoins(online, amount);
                        case "add" -> groups.addCoins(online, amount);
                        default -> throw new IllegalArgumentException("invalid_action");
                    }
                    groups.TabManager();
                    updatedCoins = groups.getCoins(online);
                } else if (sqlStorage != null && sqlStorage.isEnabled()) {
                    var stored = sqlStorage.findPlayerByName(playerName);
                    if (stored == null) throw new IllegalArgumentException("player_not_found");
                    updatedCoins = switch (action) {
                        case "set" -> Math.max(0, amount);
                        case "add" -> Math.max(0, stored.coins() + amount);
                        default -> throw new IllegalArgumentException("invalid_action");
                    };
                    groups.setCoinsByUuid(stored.uuid(), updatedCoins, stored.name());
                } else {
                    throw new IllegalArgumentException("player_not_online");
                }
                audit(action + " coins (" + amount + ") for " + playerName);
                yield mapOf("player", playerName, "coins", updatedCoins);
            }
            case "/v1/players/ban" -> {
                String playerName = requiredString(input, "player");
                String reason = optionalString(input, "reason");
                long durationSeconds = optionalLong(input, "durationSeconds", 0L);
                long expiresAt = durationSeconds > 0L ? System.currentTimeMillis() + (durationSeconds * 1000L) : 0L;
                Date expiresDate = expiresAt > 0L ? new Date(expiresAt) : null;
                String finalReason = reason.isEmpty() ? "Banned via API" : reason;

                Player online = Bukkit.getPlayerExact(playerName);
                UUID uuid;
                String resolvedName = playerName;
                if (online != null) {
                    uuid = online.getUniqueId();
                    resolvedName = online.getName();
                } else if (sqlStorage != null && sqlStorage.isEnabled() && sqlStorage.findPlayerByName(playerName) != null) {
                    var stored = sqlStorage.findPlayerByName(playerName);
                    uuid = stored.uuid();
                    resolvedName = stored.name();
                } else {
                    OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(playerName);
                    if (offline != null) {
                        uuid = offline.getUniqueId();
                        if (offline.getName() != null) resolvedName = offline.getName();
                    } else {
                        uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + playerName).getBytes(StandardCharsets.UTF_8));
                    }
                }

                Bukkit.getBanList(io.papermc.paper.ban.BanListType.PROFILE).addBan(
                        Bukkit.createProfile(uuid, resolvedName), finalReason, expiresDate, "API");
                groups.recordPunishment(uuid, resolvedName, "API", "BAN", finalReason, expiresAt);
                if (online != null) {
                    online.kick(net.kyori.adventure.text.Component.text("Banned: " + finalReason,
                            net.kyori.adventure.text.format.NamedTextColor.RED));
                } else if (sqlStorage != null && sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "moderation", resolvedName,
                            "API", "API", "", "", "", "BAN|" + finalReason);
                }
                audit("banned " + resolvedName);
                yield mapOf("player", resolvedName, "expiresAt", expiresAt);
            }
            case "/v1/players/unban" -> {
                String playerName = requiredString(input, "player");
                var banList = Bukkit.getBanList(io.papermc.paper.ban.BanListType.PROFILE);
                var profile = Bukkit.createProfile(playerName);
                if (banList.isBanned(profile)) {
                    banList.pardon(profile);
                }
                if (sqlStorage != null && sqlStorage.isEnabled()) {
                    sqlStorage.expireBanByName(playerName);
                }
                audit("unbanned " + playerName);
                yield mapOf("player", playerName);
            }
            case "/v1/server/broadcast" -> {
                String message = requiredString(input, "message");
                boolean global = optionalBoolean(input, "global", false);
                BroadcastCommand.displayBroadcastLocal(message);
                if (global && sqlStorage != null && sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "broadcast", "",
                            "API", "API", "", "", "", message);
                }
                audit((global ? "global " : "") + "broadcast: " + message);
                yield mapOf("broadcast", true, "global", global);
            }
            case "/v1/server/settings" -> {
                if (!input.has("maintenance") && !input.has("crossServerChat")
                        && !input.has("chatMuted") && !input.has("chatSlowmodeSeconds")) {
                    throw new IllegalArgumentException("invalid_settings");
                }
                if (input.has("maintenance") && !input.get("maintenance").isJsonNull()) {
                    boolean maint = requiredBoolean(input, "maintenance");
                    plugin.getConfig().set("maintenance.enabled", maint);
                    if (sqlStorage != null && sqlStorage.isPostgres()) {
                        sqlStorage.setSetting("maintenance_enabled", String.valueOf(maint));
                    }
                }
                if (input.has("crossServerChat") && !input.get("crossServerChat").isJsonNull()) {
                    boolean cross = requiredBoolean(input, "crossServerChat");
                    plugin.getConfig().set("chat.cross-server", cross);
                    if (sqlStorage != null && sqlStorage.isPostgres()) {
                        sqlStorage.setSetting("cross_server_chat", String.valueOf(cross));
                    }
                }
                if (input.has("chatMuted") && !input.get("chatMuted").isJsonNull()) {
                    boolean muted = requiredBoolean(input, "chatMuted");
                    plugin.getConfig().set("chat.muted", muted);
                    if (sqlStorage != null && sqlStorage.isPostgres()) {
                        sqlStorage.setSetting("chat_muted", String.valueOf(muted));
                    }
                }
                if (input.has("chatSlowmodeSeconds") && !input.get("chatSlowmodeSeconds").isJsonNull()) {
                    int slow = requiredInt(input, "chatSlowmodeSeconds");
                    if (slow < 0 || slow > 300) {
                        throw new IllegalArgumentException("invalid_chatSlowmodeSeconds");
                    }
                    plugin.getConfig().set("chat.slowmode-seconds", slow);
                    if (sqlStorage != null && sqlStorage.isPostgres()) {
                        sqlStorage.setSetting("chat_slowmode_seconds", String.valueOf(slow));
                    }
                }
                plugin.saveConfig();
                boolean curMaint = plugin.getConfig().getBoolean("maintenance.enabled", false);
                boolean curCross = plugin.getConfig().getBoolean("chat.cross-server", false);
                boolean curMuted = plugin.getConfig().getBoolean("chat.muted", false);
                int curSlow = plugin.getConfig().getInt("chat.slowmode-seconds", 0);
                audit("updated server settings (maintenance=" + curMaint + ", crossServerChat=" + curCross
                        + ", chatMuted=" + curMuted + ", chatSlowmodeSeconds=" + curSlow + ")");
                yield mapOf("maintenance", curMaint, "crossServerChat", curCross,
                        "chatMuted", curMuted, "chatSlowmodeSeconds", curSlow);
            }
            case "/v1/pregeneration" -> {
                if (pregen == null) throw new IllegalStateException("pregeneration_unavailable");
                String action = requiredString(input, "action").toLowerCase(Locale.ROOT);
                switch (action) {
                    case "pause" -> pregen.pause();
                    case "resume" -> pregen.resume();
                    case "cancel" -> pregen.cancel();
                    default -> throw new IllegalArgumentException("invalid_action");
                }
                audit("pregeneration " + action);
                yield pregenInfo();
            }
            case "/v1/nodeyard/link" -> {
                if (nodeyardClient == null) throw new IllegalStateException("nodeyard_unavailable");
                String webhookUrl = optionalString(input, "webhookUrl");
                if (webhookUrl.isEmpty()) throw new IllegalArgumentException("invalid_webhookUrl");
                JsonElement tokEl = input.get("token");
                if (tokEl == null || !tokEl.isJsonPrimitive() || !tokEl.getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException("invalid_token");
                }
                String tok = tokEl.getAsString().trim();
                if (tok.isEmpty() || tok.length() > 512) throw new IllegalArgumentException("invalid_token");
                String instId = optionalString(input, "instanceId");
                nodeyardClient.saveLink(webhookUrl, tok, instId);
                nodeyardClient.fetchStatusAsync();
                audit("linked Nodeyard webhook (" + nodeyardClient.getWebhookUrl() + ")");
                yield mapOf("linked", true, "webhookUrl", nodeyardClient.getWebhookUrl(), "instanceId", nodeyardClient.getInstanceId());
            }
            case "/v1/nodeyard/unlink" -> {
                if (nodeyardClient == null) throw new IllegalStateException("nodeyard_unavailable");
                nodeyardClient.clearLink();
                audit("unlinked Nodeyard webhook");
                yield mapOf("linked", false);
            }
            case "/v1/setup/apply" -> {
                String serverName = optionalString(input, "serverName");
                String serverMode = optionalString(input, "serverMode").toLowerCase(Locale.ROOT);
                String proxyType = optionalString(input, "proxyType").toLowerCase(Locale.ROOT);
                boolean markCompleted = optionalBoolean(input, "markCompleted", false);
                if (!serverName.isEmpty()) {
                    plugin.getConfig().set("server.name", serverName);
                }
                if (!serverMode.isEmpty()) {
                    if (!List.of("lobby", "smp", "creative", "minigame").contains(serverMode)) {
                        throw new IllegalArgumentException("invalid_serverMode");
                    }
                    plugin.getConfig().set("server.mode", serverMode);
                }
                if (input.has("proxyType") && !input.get("proxyType").isJsonNull()) {
                    if ("velocity".equals(proxyType)) {
                        plugin.getConfig().set("proxy.type", "velocity");
                        plugin.enableVelocityIntegration();
                    } else if ("none".equals(proxyType) || proxyType.isEmpty()) {
                        plugin.getConfig().set("proxy.type", "");
                    } else {
                        throw new IllegalArgumentException("invalid_proxyType");
                    }
                }
                plugin.saveConfig();
                if (markCompleted && nodeyardClient != null) {
                    nodeyardClient.markCompleted("Nodeyard");
                }
                audit("applied setup configuration via API");
                yield setupInfo();
            }
            case "/v1/tickets/resolve" -> {
                if (sqlStorage == null || !sqlStorage.isEnabled()) throw new IllegalStateException("sql_unavailable");
                long id = optionalLong(input, "id", 0L);
                if (id <= 0L) throw new IllegalArgumentException("invalid_id");
                var t = sqlStorage.getTicket(id);
                if (t == null) throw new IllegalArgumentException("ticket_not_found");
                String note = optionalString(input, "note");
                if (note.isEmpty()) note = "Resolved via Nodeyard";
                sqlStorage.updateTicket(id, "RESOLVED", t.claimedBy().isEmpty() ? "Nodeyard" : t.claimedBy(), note);
                if (sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "ticket", t.reporterName(),
                            "API", "Nodeyard", "", "", "",
                            "RESOLVE|" + id + "|" + t.reporterName() + "|Nodeyard|" + note);
                }
                Player localRep = Bukkit.getPlayerExact(t.reporterName());
                if (localRep != null) {
                    localRep.sendMessage("§b[Tickets] §aTicket #" + id + " was resolved: §f" + note);
                }
                if (discordBridge != null) discordBridge.sendTicketResolved(id, "Nodeyard", t.reporterName(), note);
                audit("resolved ticket #" + id);
                yield mapOf("id", id, "status", "RESOLVED", "resolution", note);
            }
            case "/v1/auctions/cancel" -> {
                if (sqlStorage == null || !sqlStorage.isEnabled()) throw new IllegalStateException("sql_unavailable");
                long id = optionalLong(input, "id", 0L);
                if (id <= 0L) throw new IllegalArgumentException("invalid_id");
                var rec = sqlStorage.getAuction(id);
                if (rec == null || !"ACTIVE".equals(rec.status())) throw new IllegalArgumentException("auction_not_found");
                sqlStorage.cancelAuctionListing(id, rec.sellerUuid());
                Player seller = Bukkit.getPlayer(rec.sellerUuid());
                if (seller != null) {
                    seller.sendMessage("§6[AuctionHouse] §eYour listing #" + id + " (§f" + rec.itemName()
                            + "§e) was cancelled by an admin. Claim it in §f/ah §e-> Collection Bin.");
                }
                audit("cancelled auction #" + id);
                yield mapOf("id", id, "cancelled", true);
            }
            case "/v1/hud" -> {
                if (input.has("scoreboardEnabled") && !input.get("scoreboardEnabled").isJsonNull()) {
                    boolean v = requiredBoolean(input, "scoreboardEnabled");
                    plugin.getConfig().set("hud.scoreboard.enabled", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_sb_enabled", String.valueOf(v));
                }
                if (input.has("scoreboardTitle") && !input.get("scoreboardTitle").isJsonNull()) {
                    String v = optionalString(input, "scoreboardTitle");
                    plugin.getConfig().set("hud.scoreboard.title", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_sb_title", v);
                }
                if (input.has("scoreboardLines") && input.get("scoreboardLines").isJsonArray()) {
                    List<String> lines = new ArrayList<>();
                    for (JsonElement el : input.getAsJsonArray("scoreboardLines")) {
                        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                            lines.add(el.getAsString());
                        }
                    }
                    plugin.getConfig().set("hud.scoreboard.lines", lines);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_sb_lines", String.join("\n", lines));
                }
                if (input.has("bossbarEnabled") && !input.get("bossbarEnabled").isJsonNull()) {
                    boolean v = requiredBoolean(input, "bossbarEnabled");
                    plugin.getConfig().set("hud.bossbar.enabled", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_bb_enabled", String.valueOf(v));
                }
                if (input.has("bossbarText") && !input.get("bossbarText").isJsonNull()) {
                    String v = optionalString(input, "bossbarText");
                    plugin.getConfig().set("hud.bossbar.text", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_bb_text", v);
                }
                if (input.has("bossbarColor") && !input.get("bossbarColor").isJsonNull()) {
                    String v = requiredString(input, "bossbarColor").toUpperCase(Locale.ROOT);
                    if (!List.of("PINK", "BLUE", "RED", "GREEN", "YELLOW", "PURPLE", "WHITE").contains(v)) {
                        throw new IllegalArgumentException("invalid_bossbarColor");
                    }
                    plugin.getConfig().set("hud.bossbar.color", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_bb_color", v);
                }
                plugin.saveConfig();
                audit("updated HUD settings via API");
                yield hudInfo();
            }
            case "/v1/motd" -> {
                if (input.has("enabled") && !input.get("enabled").isJsonNull()) {
                    boolean v = requiredBoolean(input, "enabled");
                    plugin.getConfig().set("server-bio.enabled", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("bio_enabled", String.valueOf(v));
                }
                if (input.has("centerLines") && !input.get("centerLines").isJsonNull()) {
                    boolean v = requiredBoolean(input, "centerLines");
                    plugin.getConfig().set("server-bio.center-lines", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("bio_center_lines", String.valueOf(v));
                }
                if (input.has("line1") && !input.get("line1").isJsonNull()) {
                    String v = optionalString(input, "line1");
                    plugin.getConfig().set("server-bio.line1", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("bio_line1", v);
                }
                if (input.has("line2") && !input.get("line2").isJsonNull()) {
                    String v = optionalString(input, "line2");
                    plugin.getConfig().set("server-bio.line2", v);
                    if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("bio_line2", v);
                }
                if (input.has("maxPlayers") && !input.get("maxPlayers").isJsonNull()) {
                    int maxP = requiredInt(input, "maxPlayers");
                    if (maxP < 1 || maxP > 999_999) throw new IllegalArgumentException("invalid_maxPlayers");
                    if (serverBio != null) serverBio.setMaxPlayers(maxP);
                    else plugin.getConfig().set("server-bio.max-players", maxP);
                }
                plugin.saveConfig();
                audit("updated MOTD / server-bio via API");
                yield motdInfo();
            }
            case "/v1/players/temprank" -> {
                String playerName = requiredString(input, "player");
                String groupName = optionalString(input, "group");
                long durationSeconds = optionalLong(input, "durationSeconds", 0L);

                UUID targetUuid = null;
                String resolvedName = playerName;
                Player online = Bukkit.getPlayerExact(playerName);
                if (online != null) {
                    targetUuid = online.getUniqueId();
                    resolvedName = online.getName();
                } else if (sqlStorage != null && sqlStorage.isEnabled()) {
                    var stored = sqlStorage.findPlayerByName(playerName);
                    if (stored != null) {
                        targetUuid = stored.uuid();
                        resolvedName = stored.name();
                    }
                }
                if (targetUuid == null) {
                    OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(playerName);
                    if (offline == null) throw new IllegalArgumentException("player_not_found");
                    targetUuid = offline.getUniqueId();
                    if (offline.getName() != null) resolvedName = offline.getName();
                }

                if (durationSeconds <= 0L || groupName.isEmpty()) {
                    groups.clearTempGroup(targetUuid, resolvedName);
                    audit("cleared timed rank for " + resolvedName);
                    yield mapOf("player", resolvedName, "tempGroup", "", "expiresAt", 0L);
                }
                if (!groups.groupExists(groupName)) throw new IllegalArgumentException("group_not_found");
                String resolvedGroup = GroupConfig.resolveGroupName(groupName);
                groups.setTempGroup(targetUuid, resolvedName, resolvedGroup, durationSeconds * 1000L);
                audit("assigned timed rank " + resolvedGroup + " to " + resolvedName + " for " + durationSeconds + "s");
                yield mapOf("player", resolvedName, "tempGroup", resolvedGroup,
                        "expiresAt", System.currentTimeMillis() + durationSeconds * 1000L);
            }
            default -> throw new IllegalArgumentException("not_found");
        };
    }

    private String requiredExistingGroup(JsonObject input, String key) {
        String name = requiredString(input, key);
        if (!groups.groupExists(name)) throw new IllegalArgumentException("group_not_found");
        return name;
    }

    private String requiredString(JsonObject input, String key) {
        JsonElement el = input.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("invalid_" + key);
        }
        String text = el.getAsString().trim();
        if (text.isEmpty() || text.length() > 128) {
            throw new IllegalArgumentException("invalid_" + key);
        }
        return text;
    }

    private String optionalString(JsonObject input, String key) {
        JsonElement el = input.get(key);
        if (el == null || el.isJsonNull()) return "";
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("invalid_" + key);
        }
        String text = el.getAsString().trim();
        if (text.length() > 256) throw new IllegalArgumentException("invalid_" + key);
        return text;
    }

    private int requiredInt(JsonObject input, String key) {
        JsonElement el = input.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("invalid_" + key);
        }
        try {
            return el.getAsInt();
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid_" + key);
        }
    }

    private boolean requiredBoolean(JsonObject input, String key) {
        JsonElement el = input.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("invalid_" + key);
        }
        return el.getAsBoolean();
    }

    private long optionalLong(JsonObject input, String key, long fallback) {
        JsonElement el = input.get(key);
        if (el == null || el.isJsonNull()) return fallback;
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("invalid_" + key);
        }
        return el.getAsLong();
    }

    private boolean optionalBoolean(JsonObject input, String key, boolean fallback) {
        JsonElement el = input.get(key);
        if (el == null || el.isJsonNull()) return fallback;
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("invalid_" + key);
        }
        return el.getAsBoolean();
    }

    private void audit(String action) {
        plugin.getLogger().info("API key performed action: " + action);
    }

    private String readBody(HttpExchange exchange) throws IOException {
        try (var input = exchange.getRequestBody(); var output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) throw new IllegalArgumentException("request_too_large");
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8);
        }
    }

    private JsonObject parseJsonObject(String json) {
        if (json == null || json.isBlank()) throw new IllegalArgumentException("invalid_json");
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) throw new IllegalArgumentException("invalid_json");
            return parsed.getAsJsonObject();
        } catch (JsonSyntaxException e) {
            throw new IllegalArgumentException("invalid_json");
        }
    }

    private void sendJson(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] response = GSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
        exchange.getResponseBody().close();
    }

    private <T> T runSync(Callable<T> callable) throws Exception {
        Future<T> future = Bukkit.getScheduler().callSyncMethod(plugin, callable);
        try {
            return future.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof Exception ex) throw ex;
            if (cause instanceof Error err) throw err;
            throw exception;
        } catch (TimeoutException exception) {
            future.cancel(false);
            throw new IllegalStateException("server_busy");
        }
    }

    private synchronized void reloadKeyFileIfChanged() {
        if (!keyFile.isFile()) return;
        long mtime = keyFile.lastModified();
        if (mtime == keyFileLastModified) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(keyFile);
        String saved = yaml.getString("sha256");
        if (saved != null) {
            try {
                byte[] parsed = HexFormat.of().parseHex(saved.trim());
                if (parsed.length == 32) {
                    keyHash = parsed;
                    keyFileLastModified = mtime;
                }
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private void loadKey() {
        if (keyFile.isFile()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(keyFile);
            String saved = yaml.getString("sha256");
            if (saved != null) {
                try {
                    keyHash = HexFormat.of().parseHex(saved.trim());
                    if (keyHash.length != 32) {
                        plugin.getLogger().warning("Stored API key hash has an invalid length; ignoring it.");
                        keyHash = null;
                    } else {
                        keyFileLastModified = keyFile.lastModified();
                    }
                } catch (IllegalArgumentException exception) {
                    plugin.getLogger().warning("Stored API key hash is invalid; ignoring it.");
                }
            }
        }
        String provisioned = plugin.getConfig().getString("api.provisioning-key", "");
        if (provisioned != null && !provisioned.isBlank()) {
            if (keyHash == null) {
                if (!provisioned.trim().matches("ba_[A-Za-z0-9_-]{43}")) {
                    throw new IllegalStateException("api.provisioning-key must be a generated BadApple API key.");
                }
                installProvisionedKey(provisioned.trim());
            }
            plugin.getConfig().set("api.provisioning-key", "");
            plugin.saveConfig();
        }
    }

    private void saveKey(byte[] hash) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("sha256", HexFormat.of().formatHex(hash));
        File temporaryFile = new File(keyFile.getParentFile(), keyFile.getName() + ".tmp");
        try {
            if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
                throw new IOException("Could not create plugin data folder.");
            }
            yaml.save(temporaryFile);
            try {
                Files.move(temporaryFile.toPath(), keyFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryFile.toPath(), keyFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            keyFileLastModified = keyFile.exists() ? keyFile.lastModified() : 0L;
        } catch (IOException exception) {
            try {
                Files.deleteIfExists(temporaryFile.toPath());
            } catch (IOException cleanupException) {
                exception.addSuppressed(cleanupException);
            }
            throw new IllegalStateException("Could not save API key hash.", exception);
        }
    }

    private byte[] hash(String key) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) result.put(String.valueOf(pairs[i]), pairs[i + 1]);
        return result;
    }
}
