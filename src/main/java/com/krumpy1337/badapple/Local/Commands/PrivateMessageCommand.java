package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cross-server private messaging (/msg <player> <message> and /r <message>).
 */
public final class PrivateMessageCommand implements CommandExecutor, TabCompleter, Listener {
    private static final Map<UUID, String> LAST_REPLY = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;

    public PrivateMessageCommand(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
    }

    public static void recordReplyTarget(Player receiver, String senderName) {
        if (receiver != null && senderName != null && !senderName.isBlank()) {
            LAST_REPLY.put(receiver.getUniqueId(), senderName);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        LAST_REPLY.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can send private messages.");
            return true;
        }
        if (groupManager.isMuted(player)) {
            player.sendMessage("§cYou are muted and cannot send private messages.");
            return true;
        }

        String targetName;
        String message;
        if ("reply".equalsIgnoreCase(command.getName()) || "r".equalsIgnoreCase(label)) {
            if (args.length < 1) {
                player.sendMessage("§cUsage: /r <message>");
                return true;
            }
            targetName = LAST_REPLY.get(player.getUniqueId());
            if (targetName == null || targetName.isBlank()) {
                player.sendMessage("§cYou have nobody to reply to.");
                return true;
            }
            message = String.join(" ", args);
        } else {
            if (args.length < 2) {
                player.sendMessage("§cUsage: /msg <player> <message>");
                return true;
            }
            targetName = args[0];
            message = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        }

        if (targetName.equalsIgnoreCase(player.getName())) {
            player.sendMessage("§cYou cannot message yourself.");
            return true;
        }

        Player localTarget = Bukkit.getPlayerExact(targetName);
        if (localTarget != null) {
            if (!groupManager.isPrivateMessagesEnabled(localTarget) && !groupManager.isStaff(player)) {
                player.sendMessage("§c" + localTarget.getName() + " has private messages disabled.");
                return true;
            }
            deliverIncoming(localTarget, "", player.getName(), message);
            LAST_REPLY.put(player.getUniqueId(), localTarget.getName());
            player.sendMessage(Component.text("[You -> " + localTarget.getName() + "] ", NamedTextColor.GRAY)
                    .append(Component.text(message, NamedTextColor.WHITE)));
            return true;
        }

        if (sqlStorage != null && sqlStorage.isPostgres()) {
            String server = ChatListener.resolveServerLabel(plugin);
            sqlStorage.publishChat(server, "pm", targetName, player.getUniqueId().toString(),
                    player.getName(), "", "", "", message);
            LAST_REPLY.put(player.getUniqueId(), targetName);
            player.sendMessage(Component.text("[You -> " + targetName + "] ", NamedTextColor.GRAY)
                    .append(Component.text(message, NamedTextColor.WHITE)));
        } else {
            player.sendMessage("§cPlayer '" + targetName + "' is not online.");
        }
        return true;
    }

    public static void deliverIncoming(Player receiver, String fromServer, String senderName, String message) {
        String tag = (fromServer == null || fromServer.isBlank())
                ? "[" + senderName + " -> You] "
                : "[" + fromServer + " | " + senderName + " -> You] ";
        receiver.sendMessage(Component.text(tag, NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(message, NamedTextColor.WHITE)));
        recordReplyTarget(receiver, senderName);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && !"reply".equalsIgnoreCase(command.getName()) && !"r".equalsIgnoreCase(alias)) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    names.add(p.getName());
                }
            }
            return names;
        }
        return Collections.emptyList();
    }
}
