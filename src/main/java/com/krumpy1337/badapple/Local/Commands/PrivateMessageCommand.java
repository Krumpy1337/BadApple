package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cross-server private messaging (/msg <player> <message> and /r <message>) with Paper Adventure hover/click.
 */
public final class PrivateMessageCommand implements CommandExecutor, TabCompleter, Listener {
    private static final Map<UUID, String> LAST_REPLY = new ConcurrentHashMap<>();

    @FunctionalInterface
    public interface SpySink {
        void onPrivateMessage(String server, String sender, String target, String message);
    }

    private static volatile SpySink spySink;

    public static void setSpySink(SpySink sink) {
        spySink = sink;
    }

    public static void notifySpy(String server, String sender, String target, String message) {
        SpySink sink = spySink;
        if (sink != null) {
            sink.onPrivateMessage(server, sender, target, message);
        }
    }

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
            sender.sendMessage(Component.text("Only players can send private messages.", NamedTextColor.RED));
            return true;
        }
        boolean isReply = "reply".equalsIgnoreCase(command.getName()) || "r".equalsIgnoreCase(label);
        return handlePrivateMessage(player, isReply, args);
    }

    public boolean handlePrivateMessage(Player player, boolean isReply, String[] args) {
        if (groupManager.isMuted(player) || player.hasMetadata("muted")) {
            player.sendMessage(Component.text("You are muted and cannot send private messages.", NamedTextColor.RED));
            return true;
        }

        String targetName;
        String message;
        if (isReply) {
            if (args.length < 1 || args[0].isBlank()) {
                player.sendMessage(Component.text("Usage: /r <message>", NamedTextColor.RED));
                return true;
            }
            targetName = LAST_REPLY.get(player.getUniqueId());
            if (targetName == null || targetName.isBlank()) {
                player.sendMessage(Component.text("You have nobody to reply to.", NamedTextColor.RED));
                return true;
            }
            message = String.join(" ", args);
        } else {
            if (args.length < 2 || args[0].isBlank()) {
                player.sendMessage(Component.text("Usage: /msg <player> <message>", NamedTextColor.RED));
                return true;
            }
            targetName = args[0];
            message = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        }

        if (targetName.equalsIgnoreCase(player.getName())) {
            player.sendMessage(Component.text("You cannot message yourself.", NamedTextColor.RED));
            return true;
        }

        String realGroup = groupManager.getRealGroup(player);
        String realGroupDisplay = (realGroup == null || realGroup.isBlank()) ? "Copper" : realGroup;
        String senderPrefix = groupManager.groupPrefix(realGroup);

        Player localTarget = Bukkit.getPlayerExact(targetName);
        if (localTarget != null) {
            if (VanishManager.isVanished(localTarget) && !groupManager.isStaff(player)) {
                player.sendMessage(Component.text("Player '" + targetName + "' is not online.", NamedTextColor.RED));
                return true;
            }
            if (!groupManager.isPrivateMessagesEnabled(localTarget) && !groupManager.isStaff(player)) {
                player.sendMessage(Component.text(localTarget.getName() + " has private messages disabled.", NamedTextColor.RED));
                return true;
            }
            if (groupManager.isIgnoring(localTarget, player.getUniqueId()) && !groupManager.isStaff(player)) {
                player.sendMessage(Component.text("You cannot message " + localTarget.getName() + ".", NamedTextColor.RED));
                return true;
            }
            deliverIncoming(localTarget, "", player.getName(), realGroupDisplay, senderPrefix, message);
            notifySpy("", player.getName(), localTarget.getName(), message);
            LAST_REPLY.put(player.getUniqueId(), localTarget.getName());
            sendOutgoingConfirmation(player, localTarget.getName(), message);
            return true;
        }

        if (sqlStorage != null && sqlStorage.isPostgres()) {
            String localServer = ChatListener.resolveServerLabel(plugin);
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                var entry = sqlStorage.findPlayerUuidByName(targetName);
                SqlStorage.PresenceRecord presence = entry != null ? sqlStorage.getPresence(entry.getKey()) : null;
                boolean remoteOnline = presence != null && presence.online()
                        && (System.currentTimeMillis() - presence.updatedAt()) <= 90_000L;
                if (!remoteOnline) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (player.isOnline()) {
                            player.sendMessage(Component.text("Player '" + targetName + "' is not online.", NamedTextColor.RED));
                        }
                    });
                    return;
                }
                String resolvedName = entry.getValue();
                sqlStorage.publishChat(localServer, "pm", resolvedName, player.getUniqueId().toString(),
                        player.getName(), realGroupDisplay, senderPrefix, "", message);
                notifySpy(localServer, player.getName(), resolvedName, message);
                LAST_REPLY.put(player.getUniqueId(), resolvedName);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        sendOutgoingConfirmation(player, resolvedName + " (" + presence.serverName() + ")", message);
                    }
                });
            });
        } else {
            player.sendMessage(Component.text("Player '" + targetName + "' is not online.", NamedTextColor.RED));
        }
        return true;
    }

    private void sendOutgoingConfirmation(Player sender, String targetLabel, String message) {
        String senderGroup = groupManager.isTesting(sender)
                ? groupManager.getGroup(sender) + " (testing)"
                : groupManager.getRealGroup(sender);
        Component head = Component.text("[You -> " + targetLabel + "] ", NamedTextColor.GRAY)
                .hoverEvent(HoverEvent.showText(Component.text("Group: " + senderGroup)));
        sender.sendMessage(head.append(Component.text(message, NamedTextColor.WHITE)));
    }

    public static void deliverIncoming(Player receiver, String fromServer, String senderName, String message) {
        deliverIncoming(receiver, fromServer, senderName, "", "", message);
    }

    public static void deliverIncoming(Player receiver, String fromServer, String senderName,
                                       String senderGroup, String senderPrefix, String message) {
        String tag = (fromServer == null || fromServer.isBlank())
                ? "[" + senderName + " -> You] "
                : "[" + fromServer + " | " + senderName + " -> You] ";
        String groupText = (senderGroup == null || senderGroup.isBlank()) ? "Player" : senderGroup;
        Component prefixComp = (senderPrefix == null || senderPrefix.isBlank())
                ? Component.empty()
                : TextUtil.parse(senderPrefix);
        Component header = Component.text(tag, NamedTextColor.LIGHT_PURPLE)
                .hoverEvent(HoverEvent.showText(Component.text("Group: " + groupText + "\nClick to reply")))
                .clickEvent(ClickEvent.suggestCommand("/msg " + senderName + " "));
        receiver.sendMessage(prefixComp.append(header).append(Component.text(message, NamedTextColor.WHITE)));
        recordReplyTarget(receiver, senderName);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && !"reply".equalsIgnoreCase(command.getName()) && !"r".equalsIgnoreCase(alias)) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            boolean isStaff = !(sender instanceof Player p) || groupManager.isStaff(p);
            Set<String> names = new LinkedHashSet<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (VanishManager.isVanished(p) && !isStaff) continue;
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    names.add(p.getName());
                }
            }
            if (sqlStorage != null && sqlStorage.isPostgres()) {
                for (SqlStorage.KnownPlayerRecord rec : sqlStorage.listKnownPlayers(prefix, 30)) {
                    if (rec.online() && rec.name().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                        names.add(rec.name());
                    }
                }
            }
            return new ArrayList<>(names);
        }
        return Collections.emptyList();
    }
}
