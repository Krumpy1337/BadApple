package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Broadcasts formatted announcements with big Adventure Titles (supports Title | Subtitle and -g/--global).
 */
public class BroadcastCommand implements CommandExecutor, TabCompleter {
    private final BadApple plugin;
    private final SqlStorage sqlStorage;

    public BroadcastCommand(BadApple plugin, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!VanillaOpManager.isEffectiveOp(sender) && !sender.hasPermission("badapple.broadcast")) {
            sender.sendMessage("§cYou do not have permission to broadcast.");
            return true;
        }

        if (args.length == 0) {
            sender.sendMessage("§cUsage: /broadcast [-g|--global] <title | subtitle | message>");
            return true;
        }

        boolean global = false;
        int start = 0;
        if ("-g".equalsIgnoreCase(args[0]) || "--global".equalsIgnoreCase(args[0])) {
            global = true;
            start = 1;
        }
        if (start >= args.length) {
            sender.sendMessage("§cUsage: /broadcast [-g|--global] <message>");
            return true;
        }

        String raw = String.join(" ", Arrays.copyOfRange(args, start, args.length));
        displayBroadcastLocal(raw);

        if (global && sqlStorage != null && sqlStorage.isPostgres()) {
            String server = ChatListener.resolveServerLabel(plugin);
            String senderName = sender instanceof Player p ? p.getName() : "CONSOLE";
            String senderUuid = sender instanceof Player p ? p.getUniqueId().toString() : "CONSOLE";
            sqlStorage.publishChat(server, "broadcast", "", senderUuid, senderName, "", "", "", raw);
        }
        return true;
    }

    public static void displayBroadcastLocal(String rawMessage) {
        String titleText = "SERVER ANNOUNCEMENT";
        String subText = rawMessage;
        int pipe = rawMessage.indexOf('|');
        if (pipe > 0 && pipe + 1 < rawMessage.length()) {
            titleText = rawMessage.substring(0, pipe).trim();
            subText = rawMessage.substring(pipe + 1).trim();
        }

        Component titleComp = pipe > 0
                ? TextUtil.parse(titleText)
                : Component.text(titleText, NamedTextColor.AQUA, TextDecoration.BOLD);
        Component subComp = TextUtil.parse(subText);

        Component chatBanner = TextUtil.parse("&7[&b&lBROADCAST&r&7] &r").append(
                pipe > 0 ? titleComp.append(Component.text(" - ", NamedTextColor.DARK_GRAY)).append(subComp) : subComp
        );
        Bukkit.broadcast(chatBanner);

        Title title = Title.title(
                titleComp,
                subComp,
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(700))
        );
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.showTitle(title);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0F, 1.3F);
            spawnBurstParticles(player);
        }
    }

    private static void spawnBurstParticles(Player player) {
        Location center = player.getLocation().clone().add(0, 1.4, 0);
        for (int i = 0; i < 24; i++) {
            double angle = (Math.PI * 2 / 24) * i;
            double radius = 1.2 + ((i % 4) * 0.15);
            double x = center.getX() + Math.cos(angle) * radius;
            double y = center.getY() + 0.35 * Math.sin(i * 0.75);
            double z = center.getZ() + Math.sin(angle) * radius;
            player.spawnParticle(Particle.END_ROD, x, y, z, 1, 0.04, 0.04, 0.04, 0.01);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && "--global".startsWith(args[0].toLowerCase())) {
            return List.of("--global", "-g");
        }
        return Collections.emptyList();
    }
}
