package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Management.DiscordBridge;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Manages the Discord webhook bridge (/discord <status|toggle|relay|setwebhook|test>).
 */
public final class DiscordCommand implements CommandExecutor, TabCompleter {
    private static final List<String> CHANNELS = List.of("default", "tickets", "moderation", "chat", "lifecycle");
    private static final List<String> RELAYS = List.of("tickets", "moderation", "chat", "lifecycle");

    private final BadApple plugin;
    private final DiscordBridge bridge;

    public DiscordCommand(BadApple plugin, DiscordBridge bridge) {
        this.plugin = plugin;
        this.bridge = bridge;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!VanillaOpManager.isEffectiveOp(sender)
                && !sender.hasPermission("badapple.discord")
                && !sender.hasPermission("badapple.admin")) {
            sender.sendMessage("§cYou do not have permission to manage the Discord bridge.");
            return true;
        }
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "status" -> {
                sender.sendMessage("§9§lDiscord Bridge Status");
                sender.sendMessage("§7Enabled: " + (bridge.isEnabled() ? "§aON" : "§cOFF"));
                for (String r : RELAYS) {
                    boolean on = bridge.isRelayEnabled(r);
                    boolean hasUrl = !bridge.resolveWebhookUrl(r).isEmpty();
                    sender.sendMessage("§7  " + r + ": " + (on ? "§aON" : "§cOFF")
                            + " §8| Webhook: " + (hasUrl ? "§aConfigured" : "§eUnset"));
                }
                return true;
            }
            case "toggle" -> {
                boolean next = !bridge.isEnabled();
                plugin.getConfig().set("discord.enabled", next);
                plugin.saveConfig();
                sender.sendMessage("§9[Discord] §7Bridge is now " + (next ? "§aENABLED" : "§cDISABLED") + "§7.");
                return true;
            }
            case "relay" -> {
                if (args.length < 2 || !RELAYS.contains(args[1].toLowerCase(Locale.ROOT))) {
                    sender.sendMessage("§cUsage: /discord relay <tickets|moderation|chat|lifecycle> [on|off]");
                    return true;
                }
                String ch = args[1].toLowerCase(Locale.ROOT);
                boolean next = args.length >= 3
                        ? ("on".equalsIgnoreCase(args[2]) || "true".equalsIgnoreCase(args[2]))
                        : !bridge.isRelayEnabled(ch);
                plugin.getConfig().set("discord.relay-" + ch, next);
                plugin.saveConfig();
                sender.sendMessage("§9[Discord] §7Relay §f" + ch + " §7is now " + (next ? "§aON" : "§cOFF") + "§7.");
                return true;
            }
            case "setwebhook" -> {
                if (args.length < 3 || !CHANNELS.contains(args[1].toLowerCase(Locale.ROOT))) {
                    sender.sendMessage("§cUsage: /discord setwebhook <default|tickets|moderation|chat|lifecycle> <url|clear>");
                    return true;
                }
                String ch = args[1].toLowerCase(Locale.ROOT);
                String val = args[2].trim();
                if ("clear".equalsIgnoreCase(val) || "none".equalsIgnoreCase(val)) {
                    plugin.getConfig().set("discord.webhooks." + ch, "");
                    plugin.saveConfig();
                    sender.sendMessage("§9[Discord] §eCleared webhook for §f" + ch + "§e.");
                    return true;
                }
                if (!DiscordBridge.isValidWebhookUrl(val)) {
                    sender.sendMessage("§cWebhook URL must start with https://discord.com/api/webhooks/ or https://discordapp.com/api/webhooks/");
                    return true;
                }
                plugin.getConfig().set("discord.webhooks." + ch, val);
                plugin.saveConfig();
                sender.sendMessage("§9[Discord] §aSaved webhook for §f" + ch + "§a.");
                return true;
            }
            case "test" -> {
                String ch = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "default";
                if (bridge.resolveWebhookUrl(ch).isEmpty()) {
                    sender.sendMessage("§cNo webhook configured for '" + ch + "'. Use /discord setwebhook " + ch + " <url>");
                    return true;
                }
                sender.sendMessage("§9[Discord] §7Sending test webhook for §f" + ch + "§7...");
                bridge.sendTest(ch).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () ->
                        sender.sendMessage(ok ? "§a✔ Discord webhook test succeeded!" : "§c✖ Discord webhook test failed.")));
                return true;
            }
            default -> {
                sender.sendMessage("§cUsage: /discord <status|toggle|relay|setwebhook|test>");
                return true;
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("status", "toggle", "relay", "setwebhook", "test");
        }
        if (args.length == 2) {
            if ("relay".equalsIgnoreCase(args[0])) return RELAYS;
            if ("setwebhook".equalsIgnoreCase(args[0]) || "test".equalsIgnoreCase(args[0])) return CHANNELS;
        }
        if (args.length == 3 && "relay".equalsIgnoreCase(args[0])) {
            return Arrays.asList("on", "off");
        }
        return Collections.emptyList();
    }
}
