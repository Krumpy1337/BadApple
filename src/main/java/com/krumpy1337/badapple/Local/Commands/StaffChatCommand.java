package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cross-server staff chat (/sc [message]) with toggle mode.
 */
public final class StaffChatCommand implements CommandExecutor, TabCompleter, Listener {
    private static final Set<UUID> TOGGLED = ConcurrentHashMap.newKeySet();

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;

    public StaffChatCommand(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
    }

    public static boolean isStaffChatToggled(Player player) {
        return player != null && TOGGLED.contains(player.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        TOGGLED.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!VanillaOpManager.isEffectiveOp(sender)
                && !sender.hasPermission("badapple.staffchat")
                && !sender.hasPermission("badapple.punish")
                && !(sender instanceof Player p && groupManager.isStaff(p))) {
            sender.sendMessage("§cStaff only: you do not have permission for staff chat.");
            return true;
        }

        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§cUsage: /sc <message>");
                return true;
            }
            if (TOGGLED.remove(player.getUniqueId())) {
                player.sendMessage("§eStaff chat §cOFF§e. Messages will go to public chat.");
            } else {
                TOGGLED.add(player.getUniqueId());
                player.sendMessage("§eStaff chat §aON§e. All messages will go to staff chat.");
            }
            return true;
        }

        String msg = String.join(" ", args);
        if (sender instanceof Player player) {
            sendStaffMessage(plugin, sqlStorage, groupManager, player, msg);
        } else {
            String server = ChatListener.resolveServerLabel(plugin);
            broadcastLocal(groupManager, server, "CONSOLE", msg);
            if (sqlStorage != null && sqlStorage.isPostgres()) {
                sqlStorage.publishChat(server, "staff", "", "CONSOLE", "CONSOLE", "", "", "", msg);
            }
        }
        return true;
    }

    public static void sendStaffMessage(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager,
                                        Player sender, String message) {
        String server = ChatListener.resolveServerLabel(plugin);
        broadcastLocal(groupManager, server, sender.getName(), message);
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.publishChat(server, "staff", "", sender.getUniqueId().toString(),
                    sender.getName(), groupManager.getGroup(sender), "", "", message);
        }
    }

    public static void broadcastLocal(GroupManager groupManager, String server, String senderName, String message) {
        Component comp = Component.text("[Staff] ", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                .append(Component.text("[" + server + "] ", NamedTextColor.DARK_AQUA).decoration(TextDecoration.BOLD, false))
                .append(Component.text(senderName, NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false))
                .append(Component.text(" >> ", NamedTextColor.DARK_GRAY).decoration(TextDecoration.BOLD, false))
                .append(Component.text(message, NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.BOLD, false));

        for (Player p : Bukkit.getOnlinePlayers()) {
            if (VanillaOpManager.isEffectiveOp(p) || p.hasPermission("badapple.punish") || groupManager.isStaff(p)) {
                p.sendMessage(comp);
            }
        }
        Bukkit.getConsoleSender().sendMessage(comp);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }
}
