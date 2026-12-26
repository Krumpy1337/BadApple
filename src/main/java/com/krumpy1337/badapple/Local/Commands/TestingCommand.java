package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.OpStateManager;
import com.krumpy1337.badapple.Local.Permissions.PermissionManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * /testing <group|off> command allowing Admins & Developers to su into another group with a local-only (testing) prefix.
 */
public final class TestingCommand implements CommandExecutor, TabCompleter, Listener {
    private static GroupManager staticGroupManager;

    private final GroupManager groupManager;

    public TestingCommand(GroupManager groupManager) {
        this.groupManager = groupManager;
        staticGroupManager = groupManager;
    }

    private boolean canUseTesting(Player player) {
        if (player == null || StaffTwoFactorManager.isLocked(player)) return false;
        return groupManager.isServerOwner(player) || groupManager.isRealAdminOrHigher(player) || OpStateManager.isRealOp(player);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use /testing.");
            return true;
        }
        if (!canUseTesting(player)) {
            player.sendMessage("§cAdmin or Developer rank required to use /testing.");
            return true;
        }

        if (args.length == 0) {
            if (groupManager.isTesting(player)) {
                exitTesting(player, true);
            } else {
                player.sendMessage("§eUsage: §f/testing <group|off>");
                player.sendMessage("§7Available groups: §f" + String.join(", ", GroupConfig.getGroups()));
            }
            return true;
        }

        String arg = args[0].trim();
        if ("off".equalsIgnoreCase(arg) || "exit".equalsIgnoreCase(arg) || "reset".equalsIgnoreCase(arg)) {
            if (!groupManager.isTesting(player)) {
                player.sendMessage("§7You are not currently in /testing mode.");
            } else {
                exitTesting(player, true);
            }
            return true;
        }

        String resolved = GroupConfig.resolveGroupName(arg);
        if (resolved == null) {
            player.sendMessage("§cGroup '" + arg + "' does not exist. Available: §f" + String.join(", ", GroupConfig.getGroups()));
            return true;
        }

        groupManager.setTestingGroup(player.getUniqueId(), resolved);
        PermissionManager.applyGroupPermissions(player);
        groupManager.TabManager();

        String previewPrefix = groupManager.formatTestingPrefix(resolved);
        player.sendMessage("§a§lTESTING MODE §7— Now simulating group §f" + resolved
                + " §7(local preview: " + previewPrefix + "§f" + player.getName() + "§7).");
        player.sendMessage("§7Your §e(testing) §7prefix is visible only to you. Type §f/testing off §7to return.");
        VerboseLogger.log("TEST", player.getName() + " entered /testing as group " + resolved);
        return true;
    }

    public void exitTesting(Player player, boolean notify) {
        if (player == null) return;
        String prev = groupManager.getTestingGroup(player);
        if (prev == null) return;
        groupManager.clearTestingGroup(player.getUniqueId());
        PermissionManager.applyGroupPermissions(player);
        groupManager.TabManager();
        if (notify) {
            player.sendMessage("§e§lTESTING MODE OFF §7— Restored real rank §f" + groupManager.getRealGroup(player) + "§7.");
        }
        VerboseLogger.log("TEST", player.getName() + " exited /testing (was " + prev + ")");
    }

    public static void exitTestingStatic(Player player) {
        if (player == null || staticGroupManager == null) return;
        if (!staticGroupManager.isTesting(player)) return;
        staticGroupManager.clearTestingGroup(player.getUniqueId());
        PermissionManager.applyGroupPermissions(player);
        staticGroupManager.TabManager();
    }

    public static void shutdownAll() {
        if (staticGroupManager == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            exitTestingStatic(p);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        exitTesting(event.getPlayer(), false);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1 || !(sender instanceof Player p) || !canUseTesting(p)) {
            return Collections.emptyList();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if ("off".startsWith(prefix)) out.add("off");
        for (String g : GroupConfig.getGroups()) {
            if (g.toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(g);
        }
        return out;
    }
}
