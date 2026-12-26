package com.krumpy1337.badapple.Local.Management;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Checks Modrinth / GitHub Releases for newer BadApple versions and stages updates into Paper's plugins/update folder.
 */
public final class BadAppleUpdater {
    private static final String MODRINTH_URL = "https://api.modrinth.com/v2/project/badapple/version?loaders=%5B%22paper%22%5D";
    private static final String GITHUB_URL = "https://api.github.com/repos/Krumpy1337/BadApple/releases/latest";
    private static final String USER_AGENT = "BadApple-Updater/2.2 (https://github.com/Krumpy1337/BadApple)";

    public record UpdateInfo(String currentVersion, String latestVersion, boolean updateAvailable,
                             String downloadUrl, String source, String error) {}

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private volatile UpdateInfo cachedInfo;
    private volatile long lastCheckAt = 0L;

    public BadAppleUpdater(BadApple plugin, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
    }

    public UpdateInfo getCachedInfo() {
        return cachedInfo;
    }

    public CompletableFuture<UpdateInfo> checkForUpdatesAsync(boolean force) {
        String current = plugin.getPluginMeta().getVersion();
        if (!force && cachedInfo != null && (System.currentTimeMillis() - lastCheckAt) < 300_000L) {
            return CompletableFuture.completedFuture(cachedInfo);
        }
        return CompletableFuture.supplyAsync(() -> {
            UpdateInfo info = checkModrinth(current);
            if (info == null || info.downloadUrl().isBlank()) {
                UpdateInfo gh = checkGitHub(current);
                if (gh != null && (!gh.downloadUrl().isBlank() || info == null)) {
                    info = gh;
                }
            }
            if (info == null) {
                info = new UpdateInfo(current, current, false, "", "none", "Could not reach Modrinth or GitHub.");
            }
            cachedInfo = info;
            lastCheckAt = System.currentTimeMillis();
            return info;
        });
    }

    private UpdateInfo checkModrinth(String current) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(MODRINTH_URL))
                    .header("User-Agent", USER_AGENT)
                    .timeout(Duration.ofSeconds(12))
                    .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) return null;
            JsonArray arr = JsonParser.parseString(res.body()).getAsJsonArray();
            if (arr.isEmpty()) return null;
            JsonObject ver = arr.get(0).getAsJsonObject();
            String latest = ver.has("version_number") ? ver.get("version_number").getAsString() : "";
            String url = "";
            if (ver.has("files") && ver.get("files").isJsonArray()) {
                for (JsonElement el : ver.getAsJsonArray("files")) {
                    JsonObject f = el.getAsJsonObject();
                    String fname = f.has("filename") ? f.get("filename").getAsString() : "";
                    if (fname.endsWith(".jar")) {
                        url = f.get("url").getAsString();
                        break;
                    }
                }
            }
            boolean newer = !latest.isBlank() && compareVersions(latest, current) > 0;
            return new UpdateInfo(current, latest.isBlank() ? current : latest, newer, url, "Modrinth", "");
        } catch (Exception e) {
            return null;
        }
    }

    private UpdateInfo checkGitHub(String current) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(GITHUB_URL))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/vnd.github+json")
                    .timeout(Duration.ofSeconds(12))
                    .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                return new UpdateInfo(current, current, false, "", "GitHub", "HTTP " + res.statusCode());
            }
            JsonObject root = JsonParser.parseString(res.body()).getAsJsonObject();
            String tag = root.has("tag_name") ? root.get("tag_name").getAsString() : "";
            String latest = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
            String url = "";
            if (root.has("assets") && root.get("assets").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("assets")) {
                    JsonObject asset = el.getAsJsonObject();
                    String name = asset.has("name") ? asset.get("name").getAsString() : "";
                    if (name.endsWith(".jar") && name.toLowerCase().contains("badapple")) {
                        url = asset.get("browser_download_url").getAsString();
                        break;
                    }
                }
            }
            boolean newer = !latest.isBlank() && compareVersions(latest, current) > 0;
            return new UpdateInfo(current, latest.isBlank() ? current : latest, newer, url, "GitHub", "");
        } catch (Exception e) {
            return new UpdateInfo(current, current, false, "", "GitHub", e.getMessage());
        }
    }

    public CompletableFuture<String> stageUpdateAsync(Player initiator) {
        return checkForUpdatesAsync(true).thenApplyAsync(info -> {
            if (info.downloadUrl().isBlank()) {
                String msg = "§cNo BadApple update JAR found (" + (info.error().isBlank() ? "up to date" : info.error()) + ").";
                notifyPlayer(initiator, msg);
                return msg;
            }
            if (!info.updateAvailable()) {
                String msg = "§aBadApple is already on the latest version (§fv" + info.currentVersion() + "§a).";
                notifyPlayer(initiator, msg);
                return msg;
            }
            try {
                File updateDir = Bukkit.getUpdateFolderFile();
                if (!updateDir.exists()) updateDir.mkdirs();
                String jarName = resolveRunningJarName();
                Path target = updateDir.toPath().resolve(jarName);

                HttpRequest req = HttpRequest.newBuilder(URI.create(info.downloadUrl()))
                        .header("User-Agent", USER_AGENT)
                        .timeout(Duration.ofSeconds(45))
                        .GET().build();
                HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (res.statusCode() != 200) {
                    throw new IllegalStateException("Download HTTP " + res.statusCode());
                }
                Path tmp = Files.createTempFile(updateDir.toPath(), "badapple-dl-", ".jar");
                try (InputStream in = res.body()) {
                    Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);

                String ok = "§a✔ Staged BadApple §fv" + info.latestVersion() + " §afrom " + info.source()
                        + " into §eplugins/update/" + jarName + "§a. Restart server to apply!";
                notifyPlayer(initiator, ok);
                VerboseLogger.log("UPDATE", ok);
                return ok;
            } catch (Exception e) {
                String err = "§c✖ Failed to stage BadApple update: §f" + e.getMessage();
                notifyPlayer(initiator, err);
                return err;
            }
        });
    }

    public void stageUpdateAcrossNetwork(Player initiator) {
        stageUpdateAsync(initiator);
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            String server = ChatListener.resolveServerLabel(plugin);
            sqlStorage.publishChat(server, "system", "",
                    initiator != null ? initiator.getUniqueId().toString() : "SYSTEM",
                    initiator != null ? initiator.getName() : "SYSTEM",
                    "", "", "", "UPDATE_BADAPPLE");
            if (initiator != null) {
                initiator.sendMessage("§b[Updater] §7Broadcasted update stage request to all connected Postgres servers.");
            }
        }
    }

    private String resolveRunningJarName() {
        try {
            File codeSource = new File(BadApple.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (codeSource.isFile() && codeSource.getName().endsWith(".jar")) {
                return codeSource.getName();
            }
        } catch (Exception ignored) { }
        return "BadApple.jar";
    }

    private void notifyPlayer(Player player, String msg) {
        if (player == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) player.sendMessage(msg);
        });
    }

    public static int compareVersions(String a, String b) {
        if (a == null) a = "0";
        if (b == null) b = "0";
        String[] pa = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] pb = b.replaceAll("[^0-9.]", "").split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length && !pa[i].isEmpty() ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length && !pb[i].isEmpty() ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }
}
