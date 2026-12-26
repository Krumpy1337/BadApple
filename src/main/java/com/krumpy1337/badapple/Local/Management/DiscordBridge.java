package com.krumpy1337.badapple.Local.Management;

import com.google.gson.JsonObject;
import com.krumpy1337.badapple.BadApple;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Lightweight async Discord webhook bridge for tickets, punishments, cross-server chat, and server lifecycle.
 */
public final class DiscordBridge {
    private static final Pattern COLOR_CODES = Pattern.compile("(?i)[§&][0-9A-FK-ORX]");
    private static volatile DiscordBridge instance;

    private final BadApple plugin;
    private final HttpClient http;
    private final ExecutorService executor;

    public DiscordBridge(BadApple plugin) {
        this.plugin = plugin;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "BadApple-Discord");
            t.setDaemon(true);
            return t;
        });
        instance = this;
    }

    public static DiscordBridge getInstance() {
        return instance;
    }

    public boolean isEnabled() {
        return plugin != null && plugin.getConfig().getBoolean("discord.enabled", false);
    }

    public boolean isRelayEnabled(String channel) {
        return plugin != null && plugin.getConfig().getBoolean("discord.relay-" + channel, false);
    }

    public static String sanitizeDiscordText(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String stripped = COLOR_CODES.matcher(raw).replaceAll("");
        return stripped
                .replace("@everyone", "@\u200beveryone")
                .replace("@here", "@\u200bhere")
                .replace("<@", "<\u200b@")
                .trim();
    }

    public String resolveWebhookUrl(String channel) {
        if (plugin == null) return "";
        String specific = plugin.getConfig().getString("discord.webhooks." + channel, "");
        if (isValidWebhookUrl(specific)) return specific.trim();
        String fallback = plugin.getConfig().getString("discord.webhooks.default", "");
        return isValidWebhookUrl(fallback) ? fallback.trim() : "";
    }

    public static boolean isValidWebhookUrl(String url) {
        if (url == null) return false;
        String t = url.trim();
        return t.startsWith("https://discord.com/api/webhooks/")
                || t.startsWith("https://discordapp.com/api/webhooks/");
    }

    public void sendTicketCreated(String kind, long id, String reporter, String target, String server, String reason) {
        if (!isEnabled() || !isRelayEnabled("tickets")) return;
        String url = resolveWebhookUrl("tickets");
        if (url.isEmpty()) return;
        String title = ("REPORT".equalsIgnoreCase(kind) ? "Player Report #" : "HelpOp Ticket #") + id;
        StringBuilder desc = new StringBuilder();
        desc.append("**Reporter:** ").append(sanitizeDiscordText(reporter)).append('\n');
        if (target != null && !target.isBlank()) {
            desc.append("**Target:** ").append(sanitizeDiscordText(target)).append('\n');
        }
        if (server != null && !server.isBlank()) {
            desc.append("**Server:** ").append(sanitizeDiscordText(server)).append('\n');
        }
        desc.append("**Reason:** ").append(sanitizeDiscordText(reason));
        postEmbed(url, title, desc.toString(), 0xE67E22);
    }

    public void sendTicketResolved(long id, String staff, String reporter, String note) {
        if (!isEnabled() || !isRelayEnabled("tickets")) return;
        String url = resolveWebhookUrl("tickets");
        if (url.isEmpty()) return;
        String desc = "**Resolved By:** " + sanitizeDiscordText(staff)
                + "\n**Reporter:** " + sanitizeDiscordText(reporter)
                + "\n**Note:** " + sanitizeDiscordText(note == null || note.isBlank() ? "Resolved" : note);
        postEmbed(url, "Ticket #" + id + " Resolved", desc, 0x2ECC71);
    }

    public void sendPunishment(String action, String target, String actor, String reason, long expiresAt) {
        if (!isEnabled() || !isRelayEnabled("moderation")) return;
        String url = resolveWebhookUrl("moderation");
        if (url.isEmpty()) return;
        String cleanAction = sanitizeDiscordText(action).toUpperCase(Locale.ROOT);
        int color = switch (cleanAction) {
            case "BAN", "IPBAN" -> 0xE74C3C;
            case "MUTE", "KICK", "WARN" -> 0xF39C12;
            default -> 0x2ECC71;
        };
        StringBuilder desc = new StringBuilder();
        desc.append("**Player:** ").append(sanitizeDiscordText(target)).append('\n');
        desc.append("**Staff:** ").append(sanitizeDiscordText(actor)).append('\n');
        desc.append("**Reason:** ").append(sanitizeDiscordText(reason == null || reason.isBlank() ? "None" : reason));
        if (expiresAt > 0L) {
            desc.append("\n**Expires:** <t:").append(expiresAt / 1000L).append(":R>");
        }
        postEmbed(url, "Moderation: " + cleanAction, desc.toString(), color);
    }

    public void sendChat(String server, String group, String player, String message) {
        if (!isEnabled() || !isRelayEnabled("chat")) return;
        String url = resolveWebhookUrl("chat");
        if (url.isEmpty()) return;
        String prefix = (server == null || server.isBlank()) ? "" : "[" + sanitizeDiscordText(server) + "] ";
        String grp = (group == null || group.isBlank()) ? "" : "[" + sanitizeDiscordText(group) + "] ";
        String line = prefix + grp + "**" + sanitizeDiscordText(player) + "**: " + sanitizeDiscordText(message);
        JsonObject payload = new JsonObject();
        payload.addProperty("content", line.length() > 1900 ? line.substring(0, 1900) : line);
        postJsonAsync(url, payload.toString());
    }

    public void sendLifecycle(boolean starting, String serverLabel, String serverMode) {
        if (!isEnabled() || !isRelayEnabled("lifecycle")) return;
        String url = resolveWebhookUrl("lifecycle");
        if (url.isEmpty()) return;
        String title = starting ? "Server Online" : "Server Stopping";
        String desc = "**Server:** " + sanitizeDiscordText(serverLabel)
                + "\n**Mode:** " + sanitizeDiscordText(serverMode);
        CompletableFuture<Boolean> fut = postEmbed(url, title, desc, starting ? 0x2ECC71 : 0x95A5A6);
        if (!starting) {
            try {
                fut.get(2, TimeUnit.SECONDS);
            } catch (Exception ignored) { }
        }
    }

    public CompletableFuture<Boolean> sendTest(String channel) {
        String ch = (channel == null || channel.isBlank()) ? "default" : channel.trim().toLowerCase(Locale.ROOT);
        String url = resolveWebhookUrl(ch);
        if (url.isEmpty()) return CompletableFuture.completedFuture(false);
        return postEmbed(url, "BadApple Discord Test",
                "Webhook test succeeded for channel `" + sanitizeDiscordText(ch) + "`.", 0x3498DB);
    }

    public void shutdown() {
        executor.shutdownNow();
        instance = null;
    }

    private CompletableFuture<Boolean> postEmbed(String url, String title, String description, int color) {
        JsonObject embed = new JsonObject();
        embed.addProperty("title", title);
        embed.addProperty("description", description.length() > 3800 ? description.substring(0, 3800) : description);
        embed.addProperty("color", color);
        embed.addProperty("timestamp", Instant.now().toString());
        com.google.gson.JsonArray embeds = new com.google.gson.JsonArray();
        embeds.add(embed);
        JsonObject payload = new JsonObject();
        payload.add("embeds", embeds);
        return postJsonAsync(url, payload.toString());
    }

    private CompletableFuture<Boolean> postJsonAsync(String url, String jsonBody) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(8))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                        .build();
                HttpResponse<Void> resp = http.send(req, HttpResponse.BodyHandlers.discarding());
                return resp.statusCode() >= 200 && resp.statusCode() < 300;
            } catch (Exception ex) {
                if (plugin != null) {
                    plugin.getLogger().warning("Discord webhook failed: " + ex.getMessage());
                }
                return false;
            }
        }, executor);
    }
}
