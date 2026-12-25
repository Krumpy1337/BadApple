package com.krumpy1337.badapple.Local.Management;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.krumpy1337.badapple.BadApple;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Inspects and installs/updates cross-version protocol bridges (ViaVersion, ViaBackwards, ViaRewind, Geyser) from Modrinth.
 */
public final class ProtocolPluginManager {
    public record BridgeSpec(String pluginName, String modrinthSlug, String description) {}

    public static final List<BridgeSpec> BRIDGES = List.of(
            new BridgeSpec("ViaVersion", "viaversion", "Allow newer Minecraft clients to join"),
            new BridgeSpec("ViaBackwards", "viabackwards", "Allow older Minecraft clients to join"),
            new BridgeSpec("ViaRewind", "viarewind", "Support legacy 1.7/1.8 clients"),
            new BridgeSpec("Geyser-Spigot", "geyser", "Allow Bedrock Edition clients to join")
    );

    private final BadApple plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Set<String> downloading = ConcurrentHashMap.newKeySet();

    public ProtocolPluginManager(BadApple plugin) {
        this.plugin = plugin;
    }

    public String getInstalledVersion(String pluginName) {
        Plugin p = Bukkit.getPluginManager().getPlugin(pluginName);
        return p != null ? p.getPluginMeta().getVersion() : null;
    }

    public boolean isPendingJarPresent(String pluginName) {
        File pluginsDir = plugin.getDataFolder().getParentFile();
        if (pluginsDir == null || !pluginsDir.isDirectory()) return false;
        File[] matches = pluginsDir.listFiles((dir, name) ->
                name.toLowerCase().startsWith(pluginName.toLowerCase()) && name.toLowerCase().endsWith(".jar"));
        return matches != null && matches.length > 0;
    }

    public boolean isDownloading(String pluginName) {
        return downloading.contains(pluginName);
    }

    public void installOrUpdateAsync(Player actor, BridgeSpec spec, Runnable onComplete) {
        if (!downloading.add(spec.pluginName())) {
            actor.sendMessage("§e" + spec.pluginName() + " is already downloading...");
            return;
        }
        actor.sendMessage("§7Fetching latest §f" + spec.pluginName() + " §7from Modrinth...");

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String url = "https://api.modrinth.com/v2/project/" + spec.modrinthSlug()
                        + "/version?loaders=%5B%22paper%22,%22spigot%22,%22bukkit%22%5D";
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .header("User-Agent", "BadApple/1.0 (https://github.com/Krumpy1337/BadApple)")
                        .timeout(Duration.ofSeconds(15))
                        .GET()
                        .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() != 200) {
                    throw new IllegalStateException("Modrinth returned HTTP " + res.statusCode());
                }
                JsonArray versions = JsonParser.parseString(res.body()).getAsJsonArray();
                if (versions.isEmpty()) {
                    throw new IllegalStateException("No compatible Paper/Spigot builds found on Modrinth.");
                }
                JsonObject latest = versions.get(0).getAsJsonObject();
                String versionNumber = latest.get("version_number").getAsString();
                JsonArray files = latest.getAsJsonArray("files");
                if (files == null || files.isEmpty()) {
                    throw new IllegalStateException("No downloadable JAR attached to release " + versionNumber);
                }
                JsonObject primaryFile = files.get(0).getAsJsonObject();
                for (JsonElement el : files) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("primary") && obj.get("primary").getAsBoolean()) {
                        primaryFile = obj;
                        break;
                    }
                }
                String downloadUrl = primaryFile.get("url").getAsString();

                File pluginsDir = plugin.getDataFolder().getParentFile();
                if (pluginsDir == null || !pluginsDir.exists()) {
                    throw new IllegalStateException("Plugins directory not found.");
                }

                // Remove older JARs matching this bridge name before placing the updated JAR
                File[] existing = pluginsDir.listFiles((dir, name) ->
                        name.toLowerCase().startsWith(spec.pluginName().toLowerCase()) && name.toLowerCase().endsWith(".jar"));
                File target = new File(pluginsDir, spec.pluginName() + ".jar");
                File tmp = new File(pluginsDir, spec.pluginName() + ".jar.tmp");

                HttpRequest dlReq = HttpRequest.newBuilder(URI.create(downloadUrl))
                        .header("User-Agent", "BadApple/1.0 (https://github.com/Krumpy1337/BadApple)")
                        .timeout(Duration.ofSeconds(45))
                        .GET()
                        .build();
                HttpResponse<InputStream> dlRes = http.send(dlReq, HttpResponse.BodyHandlers.ofInputStream());
                if (dlRes.statusCode() != 200) {
                    throw new IllegalStateException("Download failed with HTTP " + dlRes.statusCode());
                }
                try (InputStream in = dlRes.body()) {
                    Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                if (existing != null) {
                    for (File old : existing) {
                        if (!old.equals(target)) old.delete();
                    }
                }
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);

                Bukkit.getScheduler().runTask(plugin, () -> {
                    actor.sendMessage("§aDownloaded §f" + spec.pluginName() + " v" + versionNumber
                            + " §ainto plugins/. §eRestart the server to activate.");
                    if (onComplete != null) onComplete.run();
                });
            } catch (Exception e) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    actor.sendMessage("§cFailed to download " + spec.pluginName() + ": " + e.getMessage());
                    if (onComplete != null) onComplete.run();
                });
            } finally {
                downloading.remove(spec.pluginName());
            }
        });
    }
}
