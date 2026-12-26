package com.krumpy1337.badapple.Global;

import com.krumpy1337.badapple.Local.Commands.GroupMenuCommand;
import com.krumpy1337.badapple.Local.Commands.PluginsMenuCommand;
import com.krumpy1337.badapple.Local.Commands.ServerBioCommand;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkMenuCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

/**
 * Intercepts private-message commands and formats them with Paper Adventure Components.
 */
public class EssentialsCommandBridge implements Listener {
    private final GroupManager groupManager = new GroupManager();

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String msg = event.getMessage();
        Player sender = event.getPlayer();

        if (GroupMenuCommand.hasPendingInput(sender)
                || ChunkMenuCommand.hasPendingInput(sender)
                || PluginsMenuCommand.hasPendingInput(sender)
                || ServerBioCommand.hasPendingInput(sender)) {
            return;
        }

        String lower = msg.toLowerCase();
        String[] aliases = {"/msg ", "/tell ", "/m ", "/pm ", "/whisper ", "/w "};
        boolean matched = false;
        for (String a : aliases) {
            if (lower.startsWith(a)) {
                matched = true;
                break;
            }
        }
        if (!matched) return;

        String[] parts = msg.split(" ", 3);
        if (parts.length < 3) {
            sender.sendMessage(Component.text("Usage: /msg <player> <message>", NamedTextColor.RED));
            event.setCancelled(true);
            return;
        }

        Player target = Bukkit.getPlayerExact(parts[1]);
        if (target == null) {
            sender.sendMessage(Component.text("Player is not online.", NamedTextColor.RED));
            event.setCancelled(true);
            return;
        }

        if (groupManager.isMuted(sender) || sender.hasMetadata("muted")) {
            sender.sendMessage(Component.text("You are muted and cannot message others.", NamedTextColor.RED));
            event.setCancelled(true);
            return;
        }

        if (!groupManager.isPrivateMessagesEnabled(target) && !groupManager.isStaff(sender)) {
            sender.sendMessage(Component.text(target.getName() + " has private messages disabled.", NamedTextColor.RED));
            event.setCancelled(true);
            return;
        }

        String groupName = groupManager.getGroup(sender);
        String rankName = (groupName == null || groupName.isEmpty()) ? "Player" : groupName;
        String roleName = switch (rankName.toLowerCase()) {
            case "admin" -> "Administrator";
            case "mod" -> "Moderator";
            case "developer", "dev" -> "Developer";
            default -> rankName;
        };

        String prefixText = groupManager.groupPrefix(groupName);
        String suffixText = groupManager.getUserSuffix(sender);
        Component prefixComp = prefixText.isEmpty() ? Component.empty() : TextUtil.parse(prefixText)
                .hoverEvent(HoverEvent.showText(Component.text("Rank: " + rankName + "\nRole: " + roleName)));

        Component nameComp = Component.text(sender.getName());
        if (suffixText != null && !suffixText.trim().isEmpty()) {
            nameComp = nameComp.append(Component.space()).append(TextUtil.parse(suffixText.trim()));
        }
        nameComp = nameComp
                .hoverEvent(HoverEvent.showText(Component.text("Rank: " + rankName + "\nRole: " + roleName + "\nClick to message @" + sender.getName())))
                .clickEvent(ClickEvent.suggestCommand("/msg " + sender.getName() + " "));

        Component messageComp = Component.text(parts[2], NamedTextColor.WHITE);
        target.sendMessage(prefixComp.append(nameComp).append(Component.text(" >> ", NamedTextColor.GREEN)).append(messageComp));
        sender.sendMessage(Component.text("To ", NamedTextColor.GRAY)
                .append(Component.text(target.getName(), NamedTextColor.WHITE))
                .append(Component.text(": ", NamedTextColor.GRAY))
                .append(messageComp));

        event.setCancelled(true);
    }
}
