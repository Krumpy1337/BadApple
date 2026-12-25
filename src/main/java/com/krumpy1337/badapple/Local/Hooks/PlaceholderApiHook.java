package com.krumpy1337.badapple.Local.Hooks;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * Optional PlaceholderAPI expansion for BadApple. Loaded only if PlaceholderAPI is installed.
 */
public final class PlaceholderApiHook {
    private PlaceholderApiHook() {}

    public static void registerIfPresent(BadApple plugin, GroupManager groups) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return;
        new BadAppleExpansion(plugin, groups).register();
        plugin.getLogger().info("Hooked into PlaceholderAPI.");
    }

    private static final class BadAppleExpansion extends PlaceholderExpansion {
        private final BadApple plugin;
        private final GroupManager groups;

        private BadAppleExpansion(BadApple plugin, GroupManager groups) {
            this.plugin = plugin;
            this.groups = groups;
        }

        @Override public String getIdentifier() { return "badapple"; }
        @Override public String getAuthor() { return "Krumpy1337"; }
        @Override public String getVersion() { return plugin.getPluginMeta().getVersion(); }
        @Override public boolean persist() { return true; }

        @Override
        public String onRequest(OfflinePlayer offlinePlayer, String params) {
            if (offlinePlayer == null || !offlinePlayer.isOnline()) return "";
            Player player = offlinePlayer.getPlayer();
            if (player == null) return "";
            String group = groups.getGroup(player);
            return switch (params.toLowerCase()) {
                case "group" -> group;
                case "prefix" -> groups.groupPrefix(group);
                case "suffix" -> groups.getUserSuffix(player);
                case "coins" -> String.valueOf(groups.getCoins(player));
                case "rank_weight" -> String.valueOf(groups.getGroupWeight(group));
                case "muted" -> String.valueOf(groups.isMuted(player));
                case "vanished" -> String.valueOf(VanishManager.isVanished(player));
                default -> null;
            };
        }
    }
}
