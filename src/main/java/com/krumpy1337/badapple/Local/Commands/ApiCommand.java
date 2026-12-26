package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Management.ServerApi;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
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
            player.sendMessage(Component.text("You do not have permission to manage API keys.", NamedTextColor.RED));
            return true;
        }

        String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "generate", "rotate" -> {
                if (!api.isEnabled()) {
                    player.sendMessage(Component.text("The API listener is unavailable. Check api.enabled, bind-address, port, and the server log.", NamedTextColor.RED));
                    return true;
                }
                String key = api.generateKey();
                player.sendMessage(Component.text("API key generated. Copy it now; it cannot be viewed again.", NamedTextColor.GREEN));
                sendCopyable(player, "API key", key);
                sendApiUrl(player);
                player.sendMessage(Component.text("This replaces any existing API key.", NamedTextColor.GRAY));
            }
            case "revoke" -> player.sendMessage(api.revokeKey()
                    ? Component.text("API key revoked.", NamedTextColor.GREEN)
                    : Component.text("There is no API key to revoke.", NamedTextColor.YELLOW));
            case "url" -> {
                if (args.length < 2) {
                    player.sendMessage(Component.text("Usage: /api url <https://your-domain>", NamedTextColor.RED));
                    return true;
                }
                String url = args[1].trim().replaceAll("/+$", "");
                if (!url.startsWith("https://") && !url.startsWith("http://127.0.0.1")) {
                    player.sendMessage(Component.text("Public API URL must start with https:// (or http://127.0.0.1 for local testing).", NamedTextColor.RED));
                    return true;
                }
                plugin.getConfig().set("api.public-url", url);
                plugin.saveConfig();
                player.sendMessage(Component.text("Saved api.public-url: ", NamedTextColor.GREEN)
                        .append(Component.text(url, NamedTextColor.YELLOW)));
            }
            case "status" -> {
                player.sendMessage(Component.text("API listener: ", NamedTextColor.GRAY)
                        .append(api.isEnabled()
                                ? Component.text(api.getAddress(), NamedTextColor.GREEN)
                                : Component.text("disabled", NamedTextColor.RED)));
                player.sendMessage(Component.text("API key: ", NamedTextColor.GRAY)
                        .append(api.hasKey()
                                ? Component.text("configured", NamedTextColor.GREEN)
                                : Component.text("not configured (run /api generate)", NamedTextColor.RED)));
                sendApiUrl(player);
            }
            default -> player.sendMessage(Component.text("Usage: /api [status|generate|rotate|revoke|url <https-url>]", NamedTextColor.GRAY));
        }
        return true;
    }

    private void sendApiUrl(Player player) {
        String publicUrl = api.getPublicUrl();
        if (publicUrl.isBlank()) {
            player.sendMessage(Component.text("API URL not configured. Run /api url https://... or set api.public-url in config.yml.", NamedTextColor.YELLOW));
            return;
        }
        sendCopyable(player, "API URL", publicUrl);
    }

    private void sendCopyable(Player player, String label, String value) {
        Component copyable = Component.text(label + ": ", NamedTextColor.GRAY)
                .append(Component.text(value, NamedTextColor.YELLOW))
                .append(Component.text(" [Click to copy]", NamedTextColor.GREEN))
                .clickEvent(ClickEvent.copyToClipboard(value))
                .hoverEvent(HoverEvent.showText(Component.text("Click to copy the " + label + ".")));
        player.sendMessage(copyable);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        return List.of("status", "generate", "rotate", "revoke", "url").stream()
                .filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT)))
                .toList();
    }
}
