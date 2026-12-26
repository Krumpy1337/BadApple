package com.krumpy1337.badapple.Local.Commands;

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
public final class SpawnCommand implements CommandExecutor, TabCompleter {
    private final BadApple plugin;

    public SpawnCommand(BadApple plugin) {
        this.plugin = plugin;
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
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }
        if ("setspawn".equalsIgnoreCase(command.getName())) {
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

        player.teleport(getSpawnLocation(plugin, player.getWorld()));
        player.sendMessage("§aTeleported to spawn.");
        return true;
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
        return Collections.emptyList();
    }
}
