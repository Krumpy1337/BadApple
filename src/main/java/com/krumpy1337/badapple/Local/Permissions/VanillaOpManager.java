package com.krumpy1337.badapple.Local.Permissions;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.RemoteServerCommandEvent;
import org.bukkit.event.server.ServerCommandEvent;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Controls vanilla Minecraft OP policy (disabled by default; overrideable in /admin or config.yml).
 */
public final class VanillaOpManager implements Listener {
    private static volatile BadApple pluginRef;
    private static volatile SqlStorage sqlRef;
    private static volatile GroupManager groupManagerRef;

    public static void init(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        pluginRef = plugin;
        sqlRef = sqlStorage;
        groupManagerRef = groupManager;
        enforcePolicy();
    }

    public static boolean isVanillaOpAllowed() {
        return pluginRef != null && pluginRef.getConfig().getBoolean("security.allow-vanilla-op", false);
    }

    public static boolean isEffectiveOp(CommandSender sender) {
        if (sender == null) return false;
        if (!(sender instanceof Player player)) {
            return sender.isOp();
        }
        if (!isVanillaOpAllowed() || !player.isOp()) return false;
        if (StaffTwoFactorManager.isLocked(player)) return false;
        return groupManagerRef == null || !groupManagerRef.isTesting(player);
    }

    public static int setVanillaOpAllowed(boolean allowed) {
        if (pluginRef != null) {
            pluginRef.getConfig().set("security.allow-vanilla-op", allowed);
            pluginRef.saveConfig();
        }
        if (sqlRef != null && sqlRef.isPostgres()) {
            sqlRef.setSetting("allow_vanilla_op", String.valueOf(allowed));
        }
        VerboseLogger.log("SEC", "Vanilla Minecraft OP override set to " + (allowed ? "ON" : "OFF"));
        return enforcePolicy();
    }

    public static int enforcePolicy() {
        if (Bukkit.getServer() == null) return 0;
        if (isVanillaOpAllowed()) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                PermissionManager.applyGroupPermissions(p);
            }
            return 0;
        }

        OpStateManager.clearAllStashes();
        int stripped = 0;
        for (OfflinePlayer op : new ArrayList<>(Bukkit.getOperators())) {
            if (op.isOp()) {
                op.setOp(false);
                stripped++;
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isOp()) {
                p.setOp(false);
                stripped++;
            }
            PermissionManager.applyGroupPermissions(p);
        }

        if (Bukkit.getOperators().isEmpty()) {
            File opsJson = new File("ops.json");
            if (opsJson.isFile() && opsJson.length() > 4L) {
                try {
                    Files.writeString(opsJson.toPath(), "[]\n", StandardCharsets.UTF_8);
                } catch (IOException ignored) { }
            }
        }
        if (stripped > 0) {
            VerboseLogger.log("SEC", "Enforced Vanilla OP OFF: stripped " + stripped + " operator(s).");
        }
        return stripped;
    }

    public static boolean isOpOrDeopCommand(String rawCommand) {
        if (rawCommand == null) return false;
        String trimmed = rawCommand.trim();
        if (trimmed.isEmpty()) return false;
        if (trimmed.startsWith("/")) trimmed = trimmed.substring(1).trim();
        if (trimmed.isEmpty()) return false;
        String root = trimmed.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0 && colon + 1 < root.length()) {
            root = root.substring(colon + 1);
        }
        return "op".equals(root) || "deop".equals(root);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (isVanillaOpAllowed()) return;
        Player p = event.getPlayer();
        if (p.isOp()) {
            p.setOp(false);
            VerboseLogger.log("SEC", "Stripped vanilla OP on join from " + p.getName());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (isVanillaOpAllowed()) return;
        if (!isOpOrDeopCommand(event.getMessage())) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage("§cVanilla Minecraft OP is disabled by BadApple security. Use §e/group §cor §e/groupmenu §cto manage ranks (or enable Vanilla OP in §e/admin§c).");
        VerboseLogger.log("SEC", "Blocked player OP/DEOP command from " + event.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onServerCommand(ServerCommandEvent event) {
        if (isVanillaOpAllowed()) return;
        if (!isOpOrDeopCommand(event.getCommand())) return;
        event.setCancelled(true);
        event.getSender().sendMessage("[BadApple] Vanilla Minecraft OP is disabled (security.allow-vanilla-op=false). Use 'group adduser <Group> <player>' or enable Vanilla OP in /admin.");
        VerboseLogger.log("SEC", "Blocked console/RCON OP/DEOP command: " + event.getCommand());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRemoteServerCommand(RemoteServerCommandEvent event) {
        if (isVanillaOpAllowed()) return;
        if (!isOpOrDeopCommand(event.getCommand())) return;
        event.setCancelled(true);
        event.getSender().sendMessage("[BadApple] Vanilla Minecraft OP is disabled (security.allow-vanilla-op=false). Use 'group adduser <Group> <player>' or enable Vanilla OP in /admin.");
        VerboseLogger.log("SEC", "Blocked RCON OP/DEOP command: " + event.getCommand());
    }
}
