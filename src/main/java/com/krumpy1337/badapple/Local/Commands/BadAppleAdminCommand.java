package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Management.BadAppleUpdater;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.PermissionManager;
import org.bukkit.Bukkit;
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
    private BadAppleUpdater updater;

    public BadAppleAdminCommand(BadApple plugin, GroupManager groupManager, AdminPortalCommand adminPortal) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.adminPortal = adminPortal;
    }

    public void setUpdater(BadAppleUpdater updater) {
        this.updater = updater;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean isOwner = !(sender instanceof Player p) || groupManager.isServerOwner(p);
        if (!isOwner && !VanillaOpManager.isEffectiveOp(sender) && !sender.hasPermission("badapple.admin")) {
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
            case "owner" -> {
                if (!isOwner) {
                    sender.sendMessage("§cConsole or Server Owner required.");
                    return true;
                }
                handleOwnerCommand(sender, args);
            }
            case "migrate-essentials" -> {
                boolean force = args.length >= 2 && "force".equalsIgnoreCase(args[1]);
                var report = plugin.runEssentialsMigration(force);
                if (report.skipped()) {
                    sender.sendMessage("§eEssentials migration skipped (no plugins/Essentials folder or already migrated; pass 'force' to re-run).");
                } else {
                    sender.sendMessage(String.format("§aMigrated EssentialsX: spawn=%s, warps=%d, homes=%d, balances=%d.",
                            report.spawnImported(), report.warpsImported(), report.homesImported(), report.balancesImported()));
                }
            }
            case "update" -> handleUpdateCommand(sender, args);
            case "version" -> sender.sendMessage("§bBadApple §fv" + plugin.getPluginMeta().getVersion());
            default -> sender.sendMessage("§7Usage: /badapple <reload|version|admin|owner|update|migrate-essentials>");
        }
        return true;
    }

    private void handleUpdateCommand(CommandSender sender, String[] args) {
        if (updater == null) {
            sender.sendMessage("§cUpdater service is not initialized.");
            return;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "stage";
        switch (action) {
            case "check" -> {
                sender.sendMessage("§b[Updater] §7Checking Modrinth & GitHub Releases...");
                updater.checkForUpdatesAsync(true).thenAccept(info -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (info.updateAvailable()) {
                        String staged = updater.isVersionStaged(info.latestVersion()) ? " §a(already staged)" : "";
                        sender.sendMessage("§e[Updater] §7Update available: §fv" + info.currentVersion()
                                + " §7→ §av" + info.latestVersion() + " §7(" + info.source() + ")" + staged
                                + "§7. Run §f/badapple update stage");
                    } else {
                        sender.sendMessage("§a[Updater] §7Running latest version §fv" + info.currentVersion() + "§7.");
                    }
                }));
            }
            case "stage" -> {
                sender.sendMessage("§b[Updater] §7Checking and staging update...");
                updater.stageUpdateAsync(sender);
            }
            case "network" -> {
                sender.sendMessage("§b[Updater] §7Staging update across network...");
                updater.stageUpdateAcrossNetwork(sender);
            }
            case "dismiss" -> updater.checkForUpdatesAsync(false).thenAccept(info -> Bukkit.getScheduler().runTask(plugin, () -> {
                String latest = info != null ? info.latestVersion() : "";
                if (latest.isBlank()) {
                    sender.sendMessage("§7No update version to dismiss.");
                    return;
                }
                plugin.getConfig().set("updater.dismissed-version", latest);
                plugin.saveConfig();
                sender.sendMessage("§7Dismissed login update prompt for §fv" + latest + "§7.");
            }));
            default -> sender.sendMessage("§7Usage: /badapple update <check|stage|network|dismiss>");
        }
    }

    private void handleOwnerCommand(CommandSender sender, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "status";
        switch (action) {
            case "list" -> {
                List<String> seeds = plugin.getConfig().getStringList("security.server-owners");
                sender.sendMessage("§7Configured Server Owners (Ghost *): §f" + (seeds.isEmpty() ? "none" : String.join(", ", seeds)));
            }
            case "status" -> {
                Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : (sender instanceof Player p ? p : null);
                if (target == null) {
                    sender.sendMessage("§cSpecify an online player: /badapple owner status <player>");
                    return;
                }
                sender.sendMessage("§7Player: §f" + target.getName()
                        + " §7| Surface Group: §b" + groupManager.getRealGroup(target)
                        + " §7| Ghost Server Owner (*): " + (groupManager.isServerOwner(target) ? "§aACTIVE" : "§cOFF"));
            }
            case "grant", "add" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /badapple owner grant <player>");
                    return;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    sender.sendMessage("§cPlayer '" + args[2] + "' must be online.");
                    return;
                }
                groupManager.setServerOwner(target.getUniqueId(), target.getName(), true);
                PermissionManager.applyGroupPermissions(target);
                sender.sendMessage("§aGranted Ghost §fServer Owner (*) §ato §b" + target.getName() + "§a (surface group unchanged: §f" + groupManager.getRealGroup(target) + "§a).");
            }
            case "revoke", "remove" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /badapple owner revoke <player>");
                    return;
                }
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    sender.sendMessage("§cPlayer '" + args[2] + "' must be online.");
                    return;
                }
                groupManager.setServerOwner(target.getUniqueId(), target.getName(), false);
                PermissionManager.applyGroupPermissions(target);
                sender.sendMessage("§eRevoked Ghost §fServer Owner (*) §efrom §b" + target.getName() + "§e.");
            }
            default -> sender.sendMessage("§7Usage: /badapple owner <status|list|grant <player>|revoke <player>>");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("reload", "version", "admin", "owner", "update", "migrate-essentials").stream()
                    .filter(v -> v.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 2 && "update".equalsIgnoreCase(args[0])) {
            return List.of("check", "stage", "network", "dismiss").stream()
                    .filter(v -> v.startsWith(args[1].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 2 && "owner".equalsIgnoreCase(args[0])) {
            return List.of("status", "list", "grant", "revoke").stream()
                    .filter(v -> v.startsWith(args[1].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        return List.of();
    }
}
