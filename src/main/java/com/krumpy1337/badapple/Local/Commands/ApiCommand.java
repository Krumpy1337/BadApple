package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Management.ServerApi;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

public final class ApiCommand implements CommandExecutor, TabCompleter {
    private final BadApple plugin;
    private final ServerApi api;

    public ApiCommand(BadApple plugin, ServerApi api) {
        this.plugin = plugin;
        this.api = api;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only an in-game operator can manage API keys. Keys are never printed to the console.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.api")) {
            player.sendMessage("§cYou do not have permission to manage API keys.");
            return true;
        }

        String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "generate", "rotate" -> {
                if (!api.isEnabled()) {
                    player.sendMessage("§cThe API listener is unavailable. Check api.enabled, bind-address, port, and the server log.");
                    return true;
                }
                String key = api.generateKey();
                player.sendMessage("§aAPI key generated. Copy it now; it cannot be viewed again.");
                sendCopyable(player, "API key", key);
                sendApiUrl(player);
                player.sendMessage("§7This replaces any existing API key.");
            }
            case "revoke" -> player.sendMessage(api.revokeKey()
                    ? "§aAPI key revoked."
                    : "§eThere is no API key to revoke.");
            case "url" -> {
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /api url <https://your-domain>");
                    return true;
                }
                String url = args[1].trim().replaceAll("/+$", "");
                if (!url.startsWith("https://") && !url.startsWith("http://127.0.0.1")) {
                    player.sendMessage("§cPublic API URL must start with https:// (or http://127.0.0.1 for local testing).");
                    return true;
                }
                plugin.getConfig().set("api.public-url", url);
                plugin.saveConfig();
                player.sendMessage("§aSaved api.public-url: §e" + url);
            }
            case "status" -> {
                player.sendMessage("§7API listener: " + (api.isEnabled() ? "§a" + api.getAddress() : "§cdisabled"));
                player.sendMessage("§7API key: " + (api.hasKey() ? "§aconfigured" : "§cnot configured (run /api generate)"));
                sendApiUrl(player);
            }
            default -> player.sendMessage("§7Usage: /api [status|generate|rotate|revoke|url <https-url>]");
        }
        return true;
    }

    private void sendApiUrl(Player player) {
        String publicUrl = api.getPublicUrl();
        if (publicUrl.isBlank()) {
            player.sendMessage("§eAPI URL not configured. Run §f/api url https://... §eor set api.public-url in config.yml.");
            return;
        }
        sendCopyable(player, "API URL", publicUrl);
    }

    private void sendCopyable(Player player, String label, String value) {
        TextComponent copyable = new TextComponent("§7" + label + ": §e" + value + " §a[Click to copy]");
        copyable.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, value));
        copyable.setHoverEvent(new HoverEvent(
                HoverEvent.Action.SHOW_TEXT,
                new Text("Click to copy the " + label + ".")));
        player.spigot().sendMessage(copyable);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        return List.of("status", "generate", "rotate", "revoke", "url").stream()
                .filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT)))
                .toList();
    }
}
