package com.krumpy1337.badapple.Local.Management;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Manages Nodeyard webhook linking (nodeyard-link.yml), first-time setup state (setup-state.yml),
 * license quota calculations, and async HTTP calls to Nodeyard's BadApple webhook endpoints.
 */
public final class NodeyardWebhookClient {
    private static final Gson GSON = new GsonBuilder().create();
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    public enum ServerProfile {
        LOBBY("lobby", "Lobby / Hub", "paper", Material.BEACON, ResourceTier.SMALL_2G,
                "Adventure hub with compass, collectibles & double-jump"),
        SMP("smp", "Survival SMP", "paper", Material.GRASS_BLOCK, ResourceTier.MEDIUM_4G,
                "Full survival world with economy, guilds & quests"),
        MINIGAME("minigame", "Minigame Arena", "paper", Material.DIAMOND_SWORD, ResourceTier.SMALL_2G,
                "Fast match instance with Adventure mode & PvP"),
        CREATIVE("creative", "Creative Plots", "paper", Material.BRICKS, ResourceTier.MEDIUM_4G,
                "Creative building realm with flight & WorldEdit perms"),
        VELOCITY("velocity", "Velocity Gateway", "velocity", Material.RECOVERY_COMPASS, ResourceTier.PROXY_1G,
                "Proxy gateway linking multiple backend servers");

        private final String id;
        private final String displayName;
        private final String defaultSoftware;
        private final Material icon;
        private final ResourceTier defaultTier;
        private final String description;

        ServerProfile(String id, String displayName, String defaultSoftware, Material icon,
                      ResourceTier defaultTier, String description) {
            this.id = id;
            this.displayName = displayName;
            this.defaultSoftware = defaultSoftware;
            this.icon = icon;
            this.defaultTier = defaultTier;
            this.description = description;
        }

        public String id() { return id; }
        public String displayName() { return displayName; }
        public String defaultSoftware() { return defaultSoftware; }
        public Material icon() { return icon; }
        public ResourceTier defaultTier() { return defaultTier; }
        public String description() { return description; }

        public static ServerProfile fromString(String raw, ServerProfile fallback) {
            if (raw == null || raw.isBlank()) return fallback;
            String norm = raw.trim().toLowerCase(Locale.ROOT);
            for (ServerProfile p : values()) {
                if (p.id.equals(norm) || p.name().equalsIgnoreCase(norm)) return p;
            }
            return fallback;
        }
    }

    public enum ResourceTier {
        PROXY_1G("proxy-1g", "1 GiB Proxy", 1, 1024, 12),
        SMALL_2G("small-2g", "Small 2 GiB", 1, 2048, 16),
        MEDIUM_4G("medium-4g", "Medium 4 GiB", 2, 4096, 32),
        LARGE_8G("large-8g", "Large 8 GiB", 4, 8192, 64),
        XL_12G("xl-12g", "Ultra 12 GiB", 6, 12288, 80);

        private final String id;
        private final String label;
        private final int vcpus;
        private final int ramMb;
        private final int diskGb;

        ResourceTier(String id, String label, int vcpus, int ramMb, int diskGb) {
            this.id = id;
            this.label = label;
            this.vcpus = vcpus;
            this.ramMb = ramMb;
            this.diskGb = diskGb;
        }

        public String id() { return id; }
        public String label() { return label; }
        public int vcpus() { return vcpus; }
        public int ramMb() { return ramMb; }
        public int diskGb() { return diskGb; }
    }

    public record QuotaSummary(
            String planId,
            String planName,
            int usedInstances,
            int maxInstances,
            int usedVcpus,
            int maxVcpus,
            int usedRamMb,
            int maxRamMb,
            int usedDiskGb,
            int maxDiskGb
    ) {
        public int remainingInstances() { return maxInstances <= 0 ? 0 : Math.max(0, maxInstances - usedInstances); }
        public int remainingVcpus() { return maxVcpus <= 0 ? 0 : Math.max(0, maxVcpus - usedVcpus); }
        public int remainingRamMb() { return maxRamMb <= 0 ? 0 : Math.max(0, maxRamMb - usedRamMb); }
        public int remainingDiskGb() { return maxDiskGb <= 0 ? 0 : Math.max(0, maxDiskGb - usedDiskGb); }

        public boolean canFit(int addInstances, int addVcpus, int addRamMb, int addDiskGb) {
            return addInstances <= remainingInstances()
                    && addVcpus <= remainingVcpus()
                    && addRamMb <= remainingRamMb()
                    && addDiskGb <= remainingDiskGb();
        }

        public boolean canFit(ResourceTier tier) {
            return tier != null && canFit(1, tier.vcpus(), tier.ramMb(), tier.diskGb());
        }

        public boolean canFitMultiple(List<ResourceTier> tiers) {
            if (tiers == null || tiers.isEmpty()) return true;
            int inst = 0;
            int vcpus = 0;
            int ram = 0;
            int disk = 0;
            for (ResourceTier t : tiers) {
                if (t == null) continue;
                inst++;
                vcpus += t.vcpus();
                ram += t.ramMb();
                disk += t.diskGb();
            }
            return canFit(inst, vcpus, ram, disk);
        }

        public List<String> getShortfallReasons(int addInstances, int addVcpus, int addRamMb, int addDiskGb) {
            List<String> reasons = new ArrayList<>();
            if (addInstances > remainingInstances()) {
                reasons.add("Instances: needs " + addInstances + ", " + remainingInstances()
                        + " remaining (" + usedInstances + "/" + maxInstances + ")");
            }
            if (addVcpus > remainingVcpus()) {
                reasons.add("vCPUs: needs " + addVcpus + ", " + remainingVcpus()
                        + " remaining (" + usedVcpus + "/" + maxVcpus + ")");
            }
            if (addRamMb > remainingRamMb()) {
                reasons.add("RAM: needs " + addRamMb + " MiB, " + remainingRamMb()
                        + " MiB remaining (" + usedRamMb + "/" + maxRamMb + " MiB)");
            }
            if (addDiskGb > remainingDiskGb()) {
                reasons.add("Disk: needs " + addDiskGb + " GiB, " + remainingDiskGb()
                        + " GiB remaining (" + usedDiskGb + "/" + maxDiskGb + " GiB)");
            }
            return reasons;
        }

        public List<String> getShortfallReasons(ResourceTier tier) {
            if (tier == null) return List.of("No resource tier selected");
            return getShortfallReasons(1, tier.vcpus(), tier.ramMb(), tier.diskGb());
        }
    }

    public record RemoteServerEntry(
            String instanceId,
            String name,
            String software,
            String version,
            String profile,
            String status,
            String bootstrapStatus,
            int vcpus,
            int ramMb,
            int diskGb,
            int onlinePlayers,
            int maxPlayers,
            String address,
            String linkedProxyId,
            String linkedProxyName,
            String velocityAlias
    ) {
        public boolean isRunning() {
            return "running".equalsIgnoreCase(status);
        }

        public boolean isVelocity() {
            return "velocity".equalsIgnoreCase(software);
        }
    }

    public record FleetSnapshot(
            boolean linked,
            boolean reachable,
            String error,
            String currentInstanceId,
            String currentProxyId,
            QuotaSummary quota,
            List<RemoteServerEntry> servers,
            long fetchedAt
    ) {
        public static FleetSnapshot unlinked() {
            return new FleetSnapshot(false, false, "", "", "", null, Collections.emptyList(), 0L);
        }
    }

    public record DeployRequest(
            String name,
            String profile,
            String software,
            String version,
            int vcpus,
            int ramMb,
            int diskGb,
            boolean autoConnectVelocity,
            String targetProxyInstanceId,
            String velocityAlias,
            boolean deployNewVelocityProxy,
            String newProxyName,
            boolean syncClusterPlugins
    ) {
        public DeployRequest(
                String name,
                String profile,
                String software,
                String version,
                int vcpus,
                int ramMb,
                int diskGb,
                boolean autoConnectVelocity,
                String targetProxyInstanceId,
                String velocityAlias,
                boolean deployNewVelocityProxy,
                String newProxyName
        ) {
            this(name, profile, software, version, vcpus, ramMb, diskGb, autoConnectVelocity,
                    targetProxyInstanceId, velocityAlias, deployNewVelocityProxy, newProxyName, true);
        }
    }

    public record RemotePluginEntry(
            String file,
            boolean enabled,
            long size,
            boolean managed,
            String projectId,
            String slug,
            String title,
            String version
    ) {}

    public record RemotePluginListResponse(
            boolean ok,
            String error,
            String serverName,
            String software,
            String version,
            List<RemotePluginEntry> plugins
    ) {}

    public record RemoteModrinthProject(
            String id,
            String slug,
            String title,
            String description,
            String author,
            long downloads
    ) {}

    public record RemotePluginSearchResponse(
            boolean ok,
            String error,
            int total,
            boolean relaxedVersion,
            List<RemoteModrinthProject> projects
    ) {}

    public record RemotePluginActionResponse(
            boolean ok,
            String message,
            List<String> files,
            boolean restarted
    ) {}

    public record DeployResponse(
            boolean ok,
            String message,
            String instanceId,
            String proxyInstanceId,
            String velocityAlias,
            String status
    ) {}

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final File dataFolder;
    private final File linkFile;
    private final File setupStateFile;
    private final HttpClient httpClient;

    private volatile String webhookUrl = "";
    private volatile String token = "";
    private volatile String instanceId = "";
    private volatile long linkFileLastModified = -1L;

    private volatile boolean setupCompleted = false;
    private volatile boolean setupDismissed = false;
    private volatile long setupCompletedAt = 0L;
    private volatile String setupCompletedBy = "";
    private volatile FleetSnapshot cachedSnapshot = FleetSnapshot.unlinked();

    public NodeyardWebhookClient(BadApple plugin, SqlStorage sqlStorage) {
        this(plugin, sqlStorage, plugin.getDataFolder());
    }

    public NodeyardWebhookClient(BadApple plugin, SqlStorage sqlStorage, File dataFolder) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.dataFolder = dataFolder;
        if (!this.dataFolder.exists()) this.dataFolder.mkdirs();
        this.linkFile = new File(this.dataFolder, "nodeyard-link.yml");
        this.setupStateFile = new File(this.dataFolder, "setup-state.yml");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        loadLink();
        loadSetupState();
    }

    public static boolean isValidWebhookUrl(String rawUrl) {
        if (rawUrl == null) return false;
        String trimmed = rawUrl.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty() || trimmed.length() > 256) return false;
        return trimmed.startsWith("https://")
                || trimmed.startsWith("http://127.0.0.1")
                || trimmed.startsWith("http://localhost")
                || trimmed.startsWith("http://10.");
    }

    public static String normalizeWebhookUrl(String rawUrl) {
        if (rawUrl == null) return "";
        return rawUrl.trim().replaceAll("/+$", "");
    }

    private synchronized void reloadLinkIfChanged() {
        if (!linkFile.isFile()) {
            if (linkFileLastModified != 0L) {
                webhookUrl = "";
                token = "";
                instanceId = "";
                linkFileLastModified = 0L;
                cachedSnapshot = FleetSnapshot.unlinked();
            }
            return;
        }
        long mtime = linkFile.lastModified();
        if (mtime != linkFileLastModified) {
            loadLink();
        }
    }

    private synchronized void loadLink() {
        if (!linkFile.isFile()) {
            webhookUrl = "";
            token = "";
            instanceId = "";
            linkFileLastModified = 0L;
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(linkFile);
        String loadedUrl = normalizeWebhookUrl(yaml.getString("webhookUrl", ""));
        String loadedToken = yaml.getString("token", "");
        String loadedId = yaml.getString("instanceId", "");
        this.webhookUrl = isValidWebhookUrl(loadedUrl) ? loadedUrl : "";
        this.token = loadedToken == null ? "" : loadedToken.trim();
        this.instanceId = loadedId == null ? "" : loadedId.trim();
        this.linkFileLastModified = linkFile.lastModified();
    }

    public synchronized void saveLink(String rawWebhookUrl, String rawToken, String rawInstanceId) {
        String normalized = normalizeWebhookUrl(rawWebhookUrl);
        if (!isValidWebhookUrl(normalized)) {
            throw new IllegalArgumentException("Webhook URL must start with https:// (or http://127.0.0.1 / http://localhost / http://10.*).");
        }
        String cleanToken = rawToken == null ? "" : rawToken.trim();
        if (cleanToken.isEmpty() || cleanToken.length() > 512) {
            throw new IllegalArgumentException("Webhook token is missing or invalid.");
        }
        String cleanId = rawInstanceId == null ? "" : rawInstanceId.trim();
        if (!dataFolder.exists()) dataFolder.mkdirs();

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("webhookUrl", normalized);
        yaml.set("token", cleanToken);
        yaml.set("instanceId", cleanId);
        yaml.set("linkedAt", System.currentTimeMillis());
        try {
            yaml.save(linkFile);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to save nodeyard-link.yml", e);
        }
        this.webhookUrl = normalized;
        this.token = cleanToken;
        this.instanceId = cleanId;
        this.linkFileLastModified = linkFile.lastModified();
        this.cachedSnapshot = new FleetSnapshot(true, false, "", cleanId, "", null, Collections.emptyList(), 0L);
    }

    public synchronized void clearLink() {
        if (linkFile.exists()) linkFile.delete();
        this.webhookUrl = "";
        this.token = "";
        this.instanceId = "";
        this.linkFileLastModified = 0L;
        this.cachedSnapshot = FleetSnapshot.unlinked();
    }

    public boolean isLinked() {
        reloadLinkIfChanged();
        return !webhookUrl.isEmpty() && !token.isEmpty();
    }

    public String getWebhookUrl() {
        reloadLinkIfChanged();
        return webhookUrl;
    }

    public String getInstanceId() {
        reloadLinkIfChanged();
        return instanceId;
    }

    public FleetSnapshot getCachedSnapshot() {
        if (!isLinked()) return FleetSnapshot.unlinked();
        return cachedSnapshot;
    }

    private synchronized void loadSetupState() {
        boolean cfgCompleted = plugin != null && plugin.getConfig().getBoolean("setup.completed", false);
        boolean cfgDismissed = plugin != null && plugin.getConfig().getBoolean("setup.dismissed", false);
        if (!setupStateFile.isFile()) {
            this.setupCompleted = cfgCompleted;
            this.setupDismissed = cfgDismissed;
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(setupStateFile);
        this.setupCompleted = yaml.getBoolean("completed", cfgCompleted);
        this.setupDismissed = yaml.getBoolean("dismissed", cfgDismissed);
        this.setupCompletedAt = yaml.getLong("completedAt", 0L);
        this.setupCompletedBy = yaml.getString("completedBy", "");
    }

    private synchronized void saveSetupState() {
        if (!dataFolder.exists()) dataFolder.mkdirs();
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("completed", setupCompleted);
        yaml.set("dismissed", setupDismissed);
        yaml.set("completedAt", setupCompletedAt);
        yaml.set("completedBy", setupCompletedBy);
        try {
            yaml.save(setupStateFile);
        } catch (IOException ignored) { }
        if (plugin != null) {
            plugin.getConfig().set("setup.completed", setupCompleted);
            plugin.getConfig().set("setup.dismissed", setupDismissed);
            plugin.saveConfig();
        }
    }

    public boolean isSetupCompleted() {
        return setupCompleted;
    }

    public boolean isSetupDismissed() {
        return setupDismissed;
    }

    public boolean isFirstTimeSetupNeeded() {
        return !setupCompleted && !setupDismissed;
    }

    public synchronized void markCompleted(String actor) {
        this.setupCompleted = true;
        this.setupDismissed = false;
        this.setupCompletedAt = System.currentTimeMillis();
        this.setupCompletedBy = actor == null ? "" : actor;
        saveSetupState();
    }

    public synchronized void markDismissed(boolean dismissed) {
        this.setupDismissed = dismissed;
        saveSetupState();
    }

    public CompletableFuture<FleetSnapshot> fetchStatusAsync() {
        if (!isLinked()) {
            cachedSnapshot = FleetSnapshot.unlinked();
            return CompletableFuture.completedFuture(cachedSnapshot);
        }
        String url = getWebhookUrl() + "/status";
        String bearer = this.token;
        String fallbackId = this.instanceId;
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + bearer)
                .GET()
                .build();
        return httpClient.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> {
                    if (res.statusCode() < 200 || res.statusCode() >= 300) {
                        String msg = extractErrorMessage(res.body(), "Nodeyard returned HTTP " + res.statusCode());
                        FleetSnapshot errSnap = new FleetSnapshot(true, false, msg, fallbackId, "",
                                cachedSnapshot.quota(), cachedSnapshot.servers(), System.currentTimeMillis());
                        cachedSnapshot = errSnap;
                        return errSnap;
                    }
                    FleetSnapshot parsed = parseFleetSnapshot(res.body(), fallbackId);
                    cachedSnapshot = parsed;
                    return parsed;
                })
                .exceptionally(ex -> {
                    String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                    FleetSnapshot errSnap = new FleetSnapshot(true, false,
                            msg == null || msg.isBlank() ? "Could not reach Nodeyard webhook" : msg,
                            fallbackId, "", cachedSnapshot.quota(), cachedSnapshot.servers(), System.currentTimeMillis());
                    cachedSnapshot = errSnap;
                    return errSnap;
                });
    }

    public CompletableFuture<DeployResponse> deployServerAsync(DeployRequest request) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(new DeployResponse(false, "Nodeyard webhook is not linked.", "", "", "", "unlinked"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", request.name());
        body.put("profile", request.profile());
        body.put("software", request.software());
        body.put("version", request.version());
        body.put("vcpus", request.vcpus());
        body.put("ramMb", request.ramMb());
        body.put("diskGb", request.diskGb());
        body.put("autoConnectVelocity", request.autoConnectVelocity());
        body.put("targetProxyInstanceId", request.targetProxyInstanceId() == null ? "" : request.targetProxyInstanceId());
        body.put("velocityAlias", request.velocityAlias() == null ? "" : request.velocityAlias());
        body.put("deployNewVelocityProxy", request.deployNewVelocityProxy());
        body.put("newProxyName", request.newProxyName() == null ? "" : request.newProxyName());
        body.put("syncClusterPlugins", request.syncClusterPlugins());
        return postWebhookAsync("/deploy", GSON.toJson(body));
    }

    public CompletableFuture<DeployResponse> attachVelocityAsync(boolean deployNewProxy, String proxyInstanceId,
                                                                 String newProxyName, String alias) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(new DeployResponse(false, "Nodeyard webhook is not linked.", "", "", "", "unlinked"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", getInstanceId());
        body.put("deployNewProxy", deployNewProxy);
        body.put("proxyInstanceId", proxyInstanceId == null ? "" : proxyInstanceId);
        body.put("proxyName", newProxyName == null ? "" : newProxyName);
        body.put("alias", alias == null ? "" : alias);
        return postWebhookAsync("/attach-velocity", GSON.toJson(body));
    }

    public CompletableFuture<DeployResponse> powerServerAsync(String instanceId, String action) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(new DeployResponse(false, "Nodeyard webhook is not linked.", "", "", "", "unlinked"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        body.put("action", action == null ? "" : action);
        return postWebhookAsync("/power", GSON.toJson(body));
    }

    public CompletableFuture<DeployResponse> sendCommandAsync(String instanceId, String command) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(new DeployResponse(false, "Nodeyard webhook is not linked.", "", "", "", "unlinked"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        body.put("command", command == null ? "" : command);
        return postWebhookAsync("/command", GSON.toJson(body))
                .thenApply(res -> new DeployResponse(res.ok(), res.status().isEmpty() ? res.message() : res.message(),
                        res.instanceId(), res.proxyInstanceId(), res.velocityAlias(), res.status()));
    }

    public CompletableFuture<String> sendCommandRawAsync(String instanceId, String command) {
        if (!isLinked()) return CompletableFuture.completedFuture("Nodeyard webhook is not linked.");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        body.put("command", command == null ? "" : command);
        String url = getWebhookUrl() + "/command";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + this.token)
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8))
                .build();
        return httpClient.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> {
                    try {
                        JsonObject obj = JsonParser.parseString(res.body()).getAsJsonObject();
                        if (res.statusCode() >= 200 && res.statusCode() < 300 && (!obj.has("ok") || obj.get("ok").getAsBoolean())) {
                            String out = getStr(obj, "output", "");
                            return out.isBlank() ? "(Command executed with empty output)" : out;
                        }
                        return "ERR: " + getStr(obj, "error", "HTTP " + res.statusCode());
                    } catch (Exception e) {
                        return "ERR: HTTP " + res.statusCode();
                    }
                })
                .exceptionally(ex -> "ERR: " + ex.getMessage());
    }

    public CompletableFuture<DeployResponse> deleteServerAsync(String instanceId) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(new DeployResponse(false, "Nodeyard webhook is not linked.", "", "", "", "unlinked"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        return postWebhookAsync("/delete", GSON.toJson(body));
    }

    public CompletableFuture<RemotePluginListResponse> listRemotePluginsAsync(String instanceId) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(
                    new RemotePluginListResponse(false, "Nodeyard webhook is not linked.", "", "", "", Collections.emptyList()));
        }
        String enc = URLEncoder.encode(instanceId == null ? "" : instanceId, StandardCharsets.UTF_8);
        return getWebhookRawAsync("/plugins?instanceId=" + enc)
                .thenApply(res -> parseRemotePluginList(res.statusCode(), res.body()))
                .exceptionally(ex -> new RemotePluginListResponse(false, errorMsg(ex), "", "", "", Collections.emptyList()));
    }

    public CompletableFuture<RemotePluginSearchResponse> searchRemotePluginsAsync(String instanceId, String query, int offset) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(
                    new RemotePluginSearchResponse(false, "Nodeyard webhook is not linked.", 0, false, Collections.emptyList()));
        }
        String encId = URLEncoder.encode(instanceId == null ? "" : instanceId, StandardCharsets.UTF_8);
        String encQ = URLEncoder.encode(query == null ? "" : query, StandardCharsets.UTF_8);
        return getWebhookRawAsync("/plugins/search?instanceId=" + encId + "&query=" + encQ + "&offset=" + Math.max(0, offset))
                .thenApply(res -> parseRemotePluginSearch(res.statusCode(), res.body()))
                .exceptionally(ex -> new RemotePluginSearchResponse(false, errorMsg(ex), 0, false, Collections.emptyList()));
    }

    public CompletableFuture<RemotePluginActionResponse> installRemotePluginAsync(String instanceId, String projectId, boolean restart) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        body.put("projectId", projectId == null ? "" : projectId);
        body.put("restart", restart);
        return postPluginActionAsync("/plugins/install", body);
    }

    public CompletableFuture<RemotePluginActionResponse> toggleRemotePluginAsync(String instanceId, String file, boolean enabled) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        body.put("file", file == null ? "" : file);
        body.put("enabled", enabled);
        return postPluginActionAsync("/plugins/toggle", body);
    }

    public CompletableFuture<RemotePluginActionResponse> deleteRemotePluginAsync(String instanceId, String file) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        body.put("file", file == null ? "" : file);
        return postPluginActionAsync("/plugins/delete", body);
    }

    public CompletableFuture<RemotePluginActionResponse> syncRemotePluginsAsync(String instanceId, String sourceInstanceId, boolean restart) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        if (sourceInstanceId != null && !sourceInstanceId.isBlank()) body.put("sourceInstanceId", sourceInstanceId);
        body.put("restart", restart);
        return postPluginActionAsync("/plugins/sync", body);
    }

    public CompletableFuture<RemotePluginActionResponse> restartRemoteServiceAsync(String instanceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("instanceId", instanceId == null ? "" : instanceId);
        return postPluginActionAsync("/plugins/restart-service", body);
    }

    private CompletableFuture<HttpResponse<String>> getWebhookRawAsync(String subPath) {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(getWebhookUrl() + subPath))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + this.token)
                .GET()
                .build();
        return httpClient.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private CompletableFuture<RemotePluginActionResponse> postPluginActionAsync(String subPath, Map<String, Object> body) {
        if (!isLinked()) {
            return CompletableFuture.completedFuture(
                    new RemotePluginActionResponse(false, "Nodeyard webhook is not linked.", Collections.emptyList(), false));
        }
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(getWebhookUrl() + subPath))
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + this.token)
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8))
                .build();
        return httpClient.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> parseRemotePluginAction(res.statusCode(), res.body()))
                .exceptionally(ex -> new RemotePluginActionResponse(false, errorMsg(ex), Collections.emptyList(), false));
    }

    private static String errorMsg(Throwable ex) {
        String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
        return msg == null || msg.isBlank() ? "Webhook request failed." : msg;
    }

    private CompletableFuture<DeployResponse> postWebhookAsync(String subPath, String jsonBody) {
        String url = getWebhookUrl() + subPath;
        String bearer = this.token;
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + bearer)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(res -> parseDeployResponse(res.statusCode(), res.body()))
                .exceptionally(ex -> {
                    String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                    return new DeployResponse(false, msg == null || msg.isBlank() ? "Webhook request failed." : msg, "", "", "", "error");
                });
    }

    public static FleetSnapshot parseFleetSnapshot(String json, String fallbackInstanceId) {
        if (json == null || json.isBlank()) {
            return new FleetSnapshot(true, false, "Empty response from Nodeyard", fallbackInstanceId, "",
                    null, Collections.emptyList(), System.currentTimeMillis());
        }
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            String currentId = getStr(root, "instanceId", fallbackInstanceId);
            String currentProxyId = getStr(root, "currentProxyId", "");

            QuotaSummary quota = null;
            if (root.has("quota") && root.get("quota").isJsonObject()) {
                JsonObject q = root.getAsJsonObject("quota");
                quota = new QuotaSummary(
                        getStr(q, "planId", "unknown"),
                        getStr(q, "planName", "License Plan"),
                        getInt(q, "usedInstances", 0),
                        getInt(q, "maxInstances", 0),
                        getInt(q, "usedVcpus", 0),
                        getInt(q, "maxVcpus", 0),
                        getInt(q, "usedRamMb", 0),
                        getInt(q, "maxRamMb", 0),
                        getInt(q, "usedDiskGb", 0),
                        getInt(q, "maxDiskGb", 0)
                );
            }

            List<RemoteServerEntry> servers = new ArrayList<>();
            if (root.has("servers") && root.get("servers").isJsonArray()) {
                JsonArray arr = root.getAsJsonArray("servers");
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject s = el.getAsJsonObject();
                    servers.add(new RemoteServerEntry(
                            getStr(s, "instanceId", ""),
                            getStr(s, "name", "server"),
                            getStr(s, "software", "paper"),
                            getStr(s, "version", ""),
                            getStr(s, "profile", getStr(s, "software", "smp")),
                            getStr(s, "status", "unknown"),
                            getStr(s, "bootstrapStatus", "ready"),
                            getInt(s, "vcpus", 1),
                            getInt(s, "ramMb", 2048),
                            getInt(s, "diskGb", 16),
                            getInt(s, "onlinePlayers", 0),
                            getInt(s, "maxPlayers", 0),
                            getStr(s, "address", ""),
                            getStr(s, "linkedProxyId", ""),
                            getStr(s, "linkedProxyName", ""),
                            getStr(s, "velocityAlias", "")
                    ));
                }
            }

            return new FleetSnapshot(true, true, "", currentId, currentProxyId, quota,
                    Collections.unmodifiableList(servers), System.currentTimeMillis());
        } catch (Exception e) {
            return new FleetSnapshot(true, false, "Invalid JSON from Nodeyard: " + e.getMessage(),
                    fallbackInstanceId, "", null, Collections.emptyList(), System.currentTimeMillis());
        }
    }

    public static DeployResponse parseDeployResponse(int httpStatus, String json) {
        boolean httpOk = httpStatus >= 200 && httpStatus < 300;
        if (json == null || json.isBlank()) {
            return new DeployResponse(httpOk, httpOk ? "Deployment accepted." : "Nodeyard returned HTTP " + httpStatus,
                    "", "", "", httpOk ? "provisioning" : "error");
        }
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            boolean ok = httpOk && (!obj.has("ok") || obj.get("ok").getAsBoolean());
            String msg = getStr(obj, "message", "");
            if (msg.isEmpty()) msg = getStr(obj, "error", ok ? "Deployment started." : "HTTP " + httpStatus);
            return new DeployResponse(
                    ok,
                    msg,
                    getStr(obj, "instanceId", ""),
                    getStr(obj, "proxyInstanceId", ""),
                    getStr(obj, "velocityAlias", ""),
                    getStr(obj, "status", ok ? "provisioning" : "error")
            );
        } catch (Exception e) {
            return new DeployResponse(httpOk, httpOk ? "Deployment accepted." : "HTTP " + httpStatus,
                    "", "", "", httpOk ? "provisioning" : "error");
        }
    }

    public static RemotePluginListResponse parseRemotePluginList(int httpStatus, String json) {
        boolean httpOk = httpStatus >= 200 && httpStatus < 300;
        if (json == null || json.isBlank()) {
            return new RemotePluginListResponse(httpOk, httpOk ? "" : "HTTP " + httpStatus, "", "", "", Collections.emptyList());
        }
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            boolean ok = httpOk && (!obj.has("ok") || obj.get("ok").getAsBoolean());
            String error = ok ? "" : getStr(obj, "error", "HTTP " + httpStatus);
            List<RemotePluginEntry> plugins = new ArrayList<>();
            if (obj.has("plugins") && obj.get("plugins").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("plugins")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject p = el.getAsJsonObject();
                    JsonObject proj = p.has("project") && p.get("project").isJsonObject()
                            ? p.getAsJsonObject("project") : null;
                    plugins.add(new RemotePluginEntry(
                            getStr(p, "file", ""),
                            getBool(p, "enabled", true),
                            getLong(p, "size", 0L),
                            getBool(p, "managed", false),
                            proj != null ? getStr(proj, "id", "") : "",
                            proj != null ? getStr(proj, "slug", "") : "",
                            proj != null ? getStr(proj, "title", "") : "",
                            proj != null ? getStr(proj, "version", "") : ""
                    ));
                }
            }
            return new RemotePluginListResponse(
                    ok, error,
                    getStr(obj, "serverName", ""),
                    getStr(obj, "software", ""),
                    getStr(obj, "version", ""),
                    Collections.unmodifiableList(plugins)
            );
        } catch (Exception e) {
            return new RemotePluginListResponse(false, "Invalid JSON: " + e.getMessage(), "", "", "", Collections.emptyList());
        }
    }

    public static RemotePluginSearchResponse parseRemotePluginSearch(int httpStatus, String json) {
        boolean httpOk = httpStatus >= 200 && httpStatus < 300;
        if (json == null || json.isBlank()) {
            return new RemotePluginSearchResponse(httpOk, httpOk ? "" : "HTTP " + httpStatus, 0, false, Collections.emptyList());
        }
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            boolean ok = httpOk && (!obj.has("ok") || obj.get("ok").getAsBoolean());
            String error = ok ? "" : getStr(obj, "error", "HTTP " + httpStatus);
            List<RemoteModrinthProject> projects = new ArrayList<>();
            if (obj.has("projects") && obj.get("projects").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("projects")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject p = el.getAsJsonObject();
                    projects.add(new RemoteModrinthProject(
                            getStr(p, "id", ""),
                            getStr(p, "slug", ""),
                            getStr(p, "title", ""),
                            getStr(p, "description", ""),
                            getStr(p, "author", ""),
                            getLong(p, "downloads", 0L)
                    ));
                }
            }
            return new RemotePluginSearchResponse(
                    ok, error,
                    getInt(obj, "total", projects.size()),
                    getBool(obj, "relaxedVersion", false),
                    Collections.unmodifiableList(projects)
            );
        } catch (Exception e) {
            return new RemotePluginSearchResponse(false, "Invalid JSON: " + e.getMessage(), 0, false, Collections.emptyList());
        }
    }

    public static RemotePluginActionResponse parseRemotePluginAction(int httpStatus, String json) {
        boolean httpOk = httpStatus >= 200 && httpStatus < 300;
        if (json == null || json.isBlank()) {
            return new RemotePluginActionResponse(httpOk, httpOk ? "Done." : "HTTP " + httpStatus, Collections.emptyList(), false);
        }
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            boolean ok = httpOk && (!obj.has("ok") || obj.get("ok").getAsBoolean());
            String msg = getStr(obj, "message", "");
            if (msg.isEmpty()) msg = getStr(obj, "error", ok ? "Done." : "HTTP " + httpStatus);
            List<String> files = new ArrayList<>();
            if (obj.has("files") && obj.get("files").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("files")) {
                    if (el.isJsonPrimitive()) files.add(el.getAsString());
                }
            }
            return new RemotePluginActionResponse(
                    ok, msg, Collections.unmodifiableList(files), getBool(obj, "restarted", false));
        } catch (Exception e) {
            return new RemotePluginActionResponse(false, "Invalid JSON: " + e.getMessage(), Collections.emptyList(), false);
        }
    }

    private static String extractErrorMessage(String body, String fallback) {
        if (body == null || body.isBlank()) return fallback;
        try {
            JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
            String err = getStr(obj, "error", "");
            if (!err.isEmpty()) return err;
            String msg = getStr(obj, "message", "");
            if (!msg.isEmpty()) return msg;
        } catch (Exception ignored) { }
        return fallback;
    }

    private static String getStr(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        try {
            return obj.get(key).getAsString();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        try {
            return obj.get(key).getAsInt();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static long getLong(JsonObject obj, String key, long fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        try {
            return obj.get(key).getAsLong();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static boolean getBool(JsonObject obj, String key, boolean fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) return fallback;
        try {
            return obj.get(key).getAsBoolean();
        } catch (Exception e) {
            return fallback;
        }
    }
}
