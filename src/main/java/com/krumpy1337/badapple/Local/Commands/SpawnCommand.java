package com.krumpy1337.badapple.Local.Commands;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import java.util.ArrayList;
import java.util.Locale;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.List;

/**
 * Handles /spawn and /setspawn using config.yml spawn coordinates.
 */
public final class SpawnCommand implements CommandExecutor, TabCompleter, Listener {
    private final BadApple plugin;
    private HomeWarpManager homeWarpManager;

    public SpawnCommand(BadApple plugin) {
        this.plugin = plugin;
    }

    public void setHomeWarpManager(HomeWarpManager homeWarpManager) {
        this.homeWarpManager = homeWarpManager;
    }

    public static Location getSpawnLocation(BadApple plugin, World fallbackWorld) {
        String worldName = plugin.getConfig().getString("spawn.world", "");
        if (worldName != null && !worldName.isBlank()) {
            World world = Bukkit.getWorld(worldName);
            if (world != null) {
                double x = plugin.getConfig().getDouble("spawn.x", world.getSpawnLocation().getX());
                double y = plugin.getConfig().getDouble("spawn.y", world.getSpawnLocation().getY());
                double z = plugin.getConfig().getDouble("spawn.z", world.getSpawnLocation().getZ());
                float yaw = (float) plugin.getConfig().getDouble("spawn.yaw", 0.0);
                float pitch = (float) plugin.getConfig().getDouble("spawn.pitch", 0.0);
                return new Location(world, x, y, z, yaw, pitch);
            }
        }
        return fallbackWorld != null ? fallbackWorld.getSpawnLocation() : Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    public static boolean hasConfiguredSpawn(BadApple plugin) {
        String worldName = plugin.getConfig().getString("spawn.world", "");
        return worldName != null && !worldName.isBlank() && Bukkit.getWorld(worldName) != null;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if ("setspawn".equalsIgnoreCase(command.getName())) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§cOnly players can use this command.");
                return true;
            }
            if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.admin")) {
                player.sendMessage("§cYou do not have permission to set spawn.");
                return true;
            }
            if (!SetupModeManager.requireSetupMode(player, "set server spawn")) {
                return true;
            }
            setSpawnLocation(plugin, player);
            return true;
        }

        if (args.length >= 1) {
            if (!VanillaOpManager.isEffectiveOp(sender)
                    && !sender.hasPermission("badapple.spawn.other")
                    && !sender.hasPermission("badapple.admin")) {
                sender.sendMessage("§cYou do not have permission to send other players to spawn.");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("§cPlayer '" + args[0] + "' is not online.");
                return true;
            }
            if (homeWarpManager != null) {
                homeWarpManager.recordBackLocation(target, target.getLocation());
            }
            target.teleport(getSpawnLocation(plugin, target.getWorld()));
            target.sendMessage("§aTeleported to spawn.");
            sender.sendMessage("§aSent §f" + target.getName() + " §ato spawn.");
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cUsage: /spawn <player>");
            return true;
        }

        if (homeWarpManager != null) {
            homeWarpManager.recordBackLocation(player, player.getLocation());
        }
        player.teleport(getSpawnLocation(plugin, player.getWorld()));
        player.sendMessage("§aTeleported to spawn.");
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        if (!hasConfiguredSpawn(plugin)) return;
        boolean overrideBed = plugin.getConfig().getBoolean("spawn.override-bed-respawn", false);
        if (!overrideBed && (event.isBedSpawn() || event.isAnchorSpawn())) return;
        event.setRespawnLocation(getSpawnLocation(plugin, event.getPlayer().getWorld()));
    }

    @EventHandler
    public void onFirstJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.hasPlayedBefore() || !hasConfiguredSpawn(plugin)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.teleport(getSpawnLocation(plugin, player.getWorld()));
            }
        });
    }

    public static void setSpawnLocation(BadApple plugin, Player player) {
        Location loc = player.getLocation();
        plugin.getConfig().set("spawn.world", loc.getWorld().getName());
        plugin.getConfig().set("spawn.x", loc.getX());
        plugin.getConfig().set("spawn.y", loc.getY());
        plugin.getConfig().set("spawn.z", loc.getZ());
        plugin.getConfig().set("spawn.yaw", loc.getYaw());
        plugin.getConfig().set("spawn.pitch", loc.getPitch());
        plugin.saveConfig();
        loc.getWorld().setSpawnLocation(loc);
        player.sendMessage(String.format("§aSet server spawn to §f%s (%.1f, %.1f, %.1f)§a.",
                loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ()));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if ("spawn".equalsIgnoreCase(command.getName()) && args.length == 1
                && (VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission("badapple.spawn.other")
                || sender.hasPermission("badapple.admin"))) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    out.add(p.getName());
                }
            }
            return out;
        }
        return Collections.emptyList();
    }
}
