package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * /ping [player] command showing color-coded latency for all online players or a target player.
 */
public final class PingCommand implements CommandExecutor, TabCompleter {
    private final GroupManager groupManager;

    public PingCommand(GroupManager groupManager) {
        this.groupManager = groupManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean viewerIsStaff = !(sender instanceof Player p) || groupManager.isStaff(p);

        if (args.length >= 1) {
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null || (!viewerIsStaff && VanishManager.isVanished(target))) {
                sender.sendMessage("§cPlayer not found or not online.");
                return true;
            }
            int ping = target.getPing();
            sender.sendMessage("§7" + target.getName() + "'s ping: " + formatPing(ping));
            return true;
        }

        List<Player> visible = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (viewerIsStaff || !VanishManager.isVanished(p)) visible.add(p);
        }
        visible.sort(Comparator.comparingInt(Player::getPing));

        if (visible.isEmpty()) {
            sender.sendMessage("§7No players are currently online.");
            return true;
        }

        int totalPing = 0;
        sender.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        sender.sendMessage("§b§lOnline Player Ping §7(" + visible.size() + ")");
        for (Player p : visible) {
            int ping = p.getPing();
            totalPing += ping;
            sender.sendMessage(" §8• §f" + p.getName() + " §7- " + formatPing(ping));
        }
        sender.sendMessage(" §7Average: " + formatPing(totalPing / visible.size()));
        sender.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        return true;
    }

    private String formatPing(int ping) {
        String color = ping < 80 ? "§a" : ping <= 160 ? "§e" : "§c";
        return color + ping + "ms";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return Collections.emptyList();
        boolean viewerIsStaff = !(sender instanceof Player p) || groupManager.isStaff(p);
        List<String> matches = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if ((viewerIsStaff || !VanishManager.isVanished(p))
                    && p.getName().toLowerCase().startsWith(args[0].toLowerCase())) {
                matches.add(p.getName());
            }
        }
        return matches;
    }
}
