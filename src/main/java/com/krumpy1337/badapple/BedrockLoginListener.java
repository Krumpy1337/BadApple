package com.krumpy1337.badapple;

import org.bukkit.Bukkit;

/**
 * Reports Bedrock bridge (Geyser/Floodgate) availability once at startup.
 */
public final class BedrockLoginListener {
    private BedrockLoginListener() {}

    public static void logStartupStatus(BadApple plugin) {
        boolean present = Bukkit.getPluginManager().getPlugin("Geyser-Spigot") != null
                || Bukkit.getPluginManager().getPlugin("Floodgate") != null
                || Bukkit.getPluginManager().getPlugin("Geyser") != null;
        if (present) {
            plugin.getLogger().info("Bedrock bridge detected (Geyser/Floodgate).");
        } else {
            plugin.getLogger().info("No Geyser/Floodgate plugin detected (Java-only mode).");
        }
    }
}
