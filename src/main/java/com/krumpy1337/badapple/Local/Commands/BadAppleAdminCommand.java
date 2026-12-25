package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/**
 * Administrative CLI command: /badapple <reload|version|admin>
 */
public final class BadAppleAdminCommand implements CommandExecutor, TabCompleter {
    private final BadApple plugin;
    private final GroupManager groupManager;
    private final AdminPortalCommand adminPortal;

    public BadAppleAdminCommand(BadApple plugin, GroupManager groupManager, AdminPortalCommand adminPortal) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.adminPortal = adminPortal;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp() && !sender.hasPermission("badapple.admin")) {
            sender.sendMessage("§cYou do not have permission to manage BadApple.");
            return true;
        }
        String sub = args.length == 0 ? "version" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                plugin.reloadConfig();
                GroupConfig.reload();
                groupManager.refreshOnlineMembers();
                sender.sendMessage("§aReloaded BadApple config, groups, tracks, and online permissions.");
            }
            case "admin", "portal" -> {
                if (sender instanceof Player player) {
                    adminPortal.openPortal(player);
                } else {
                    sender.sendMessage("§cOnly players can open the /admin GUI.");
                }
            }
            case "version" -> sender.sendMessage("§bBadApple §fv" + plugin.getPluginMeta().getVersion());
            default -> sender.sendMessage("§7Usage: /badapple <reload|version|admin>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        return List.of("reload", "version", "admin").stream()
                .filter(v -> v.startsWith(args[0].toLowerCase(Locale.ROOT)))
                .toList();
    }
}
