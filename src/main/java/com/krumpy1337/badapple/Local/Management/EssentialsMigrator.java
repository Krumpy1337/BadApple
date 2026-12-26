package com.krumpy1337.badapple.Local.Management;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * One-time automatic & manual importer for legacy EssentialsX data (spawn.yml, warps/*.yml, userdata/*.yml).
 */
public final class EssentialsMigrator {

    public record MigrationReport(
            boolean skipped,
            boolean spawnImported,
            int warpsImported,
            int homesImported,
            int balancesImported,
            List<String> warnings
    ) {}

    public interface MigrationSink {
        boolean saveWarp(SqlStorage.WarpRecord warp);
        boolean saveHome(SqlStorage.HomeRecord home);
        void addCoins(UUID uuid, String knownName, int amount);
    }

    private EssentialsMigrator() {}

    public static MigrationReport migrateFromFolder(File essentialsFolder, BadApple plugin,
                                                      SqlStorage sqlStorage, GroupManager groupManager, boolean force) {
        if (plugin == null) {
            return new MigrationReport(true, false, 0, 0, 0, List.of("Plugin instance unavailable."));
        }
        String serverName = ChatListener.resolveServerLabel(plugin);
        MigrationSink sink = new MigrationSink() {
            @Override
            public boolean saveWarp(SqlStorage.WarpRecord warp) {
                return sqlStorage != null && sqlStorage.isEnabled() && sqlStorage.saveWarp(warp);
            }

            @Override
            public boolean saveHome(SqlStorage.HomeRecord home) {
                return sqlStorage != null && sqlStorage.isEnabled() && sqlStorage.saveHome(home);
            }

            @Override
            public void addCoins(UUID uuid, String knownName, int amount) {
                if (groupManager != null && amount > 0) {
                    groupManager.addCoins(uuid, knownName, amount);
                }
            }
        };
        MigrationReport report = migrateFromFolder(
                essentialsFolder, plugin.getConfig(), plugin::saveConfig, serverName, sink, force);

        if (!report.skipped() && report.spawnImported()) {
            String worldName = plugin.getConfig().getString("spawn.world", "");
            World world = worldName == null ? null : Bukkit.getWorld(worldName);
            if (world != null) {
                Location loc = new Location(
                        world,
                        plugin.getConfig().getDouble("spawn.x"),
                        plugin.getConfig().getDouble("spawn.y"),
                        plugin.getConfig().getDouble("spawn.z"),
                        (float) plugin.getConfig().getDouble("spawn.yaw"),
                        (float) plugin.getConfig().getDouble("spawn.pitch")
                );
                Bukkit.getScheduler().runTask(plugin, () -> world.setSpawnLocation(loc));
            }
        }
        return report;
    }

    public static MigrationReport migrateFromFolder(File essentialsFolder, FileConfiguration config,
                                                      Runnable saveConfigCallback, String serverName,
                                                      MigrationSink sink, boolean force) {
        List<String> warnings = new ArrayList<>();
        if (essentialsFolder == null || !essentialsFolder.isDirectory()) {
            return new MigrationReport(true, false, 0, 0, 0, warnings);
        }
        if (!force && config != null && config.getBoolean("essentials-migrated", false)) {
            return new MigrationReport(true, false, 0, 0, 0, warnings);
        }

        boolean spawnImported = false;
        File spawnFile = new File(essentialsFolder, "spawn.yml");
        if (spawnFile.isFile() && config != null) {
            boolean alreadySet = config.getString("spawn.world", "") != null
                    && !config.getString("spawn.world", "").isBlank();
            if (force || !alreadySet) {
                YamlConfiguration spawnYml = YamlConfiguration.loadConfiguration(spawnFile);
                ConfigurationSection def = spawnYml.getConfigurationSection("spawns.default");
                if (def != null) {
                    String worldName = readWorldName(def);
                    if (!worldName.isBlank()) {
                        config.set("spawn.world", worldName);
                        config.set("spawn.x", def.getDouble("x"));
                        config.set("spawn.y", def.getDouble("y"));
                        config.set("spawn.z", def.getDouble("z"));
                        config.set("spawn.yaw", def.getDouble("yaw", 0.0));
                        config.set("spawn.pitch", def.getDouble("pitch", 0.0));
                        spawnImported = true;
                    }
                }
            }
        }

        long now = System.currentTimeMillis();
        int warpsImported = 0;
        File warpsDir = new File(essentialsFolder, "warps");
        if (warpsDir.isDirectory()) {
            File[] warpFiles = warpsDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
            if (warpFiles != null) {
                for (File wf : warpFiles) {
                    try {
                        YamlConfiguration wy = YamlConfiguration.loadConfiguration(wf);
                        String fallbackName = wf.getName().substring(0, wf.getName().length() - 4);
                        String warpName = wy.getString("name", fallbackName);
                        String worldName = readWorldName(wy);
                        if (warpName == null || warpName.isBlank() || worldName.isBlank()) continue;
                        String owner = resolveOwnerName(essentialsFolder, wy.getString("lastowner", "EssentialsImport"));
                        SqlStorage.WarpRecord rec = new SqlStorage.WarpRecord(
                                warpName.trim(),
                                serverName == null || serverName.isBlank() ? "SMP" : serverName,
                                worldName,
                                wy.getDouble("x"),
                                wy.getDouble("y"),
                                wy.getDouble("z"),
                                (float) wy.getDouble("yaw", 0.0),
                                (float) wy.getDouble("pitch", 0.0),
                                "ENDER_PEARL",
                                "",
                                "Imported from EssentialsX",
                                owner == null ? "EssentialsImport" : owner,
                                now
                        );
                        if (sink != null && sink.saveWarp(rec)) {
                            warpsImported++;
                        }
                    } catch (Exception ex) {
                        warnings.add("Warp " + wf.getName() + ": " + ex.getMessage());
                    }
                }
            }
        }

        int homesImported = 0;
        int balancesImported = 0;
        File userDir = new File(essentialsFolder, "userdata");
        if (userDir.isDirectory()) {
            File[] userFiles = userDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
            if (userFiles != null) {
                for (File uf : userFiles) {
                    String rawUuid = uf.getName().substring(0, uf.getName().length() - 4);
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(rawUuid);
                    } catch (IllegalArgumentException ex) {
                        continue;
                    }
                    try {
                        YamlConfiguration uy = YamlConfiguration.loadConfiguration(uf);
                        String lastName = uy.getString("last-account-name", "");
                        ConfigurationSection homesSec = uy.getConfigurationSection("homes");
                        if (homesSec != null && sink != null) {
                            for (String homeName : homesSec.getKeys(false)) {
                                ConfigurationSection hs = homesSec.getConfigurationSection(homeName);
                                if (hs == null) continue;
                                String worldName = readWorldName(hs);
                                if (worldName.isBlank()) continue;
                                SqlStorage.HomeRecord hr = new SqlStorage.HomeRecord(
                                        uuid,
                                        homeName,
                                        serverName == null || serverName.isBlank() ? "SMP" : serverName,
                                        worldName,
                                        hs.getDouble("x"),
                                        hs.getDouble("y"),
                                        hs.getDouble("z"),
                                        (float) hs.getDouble("yaw", 0.0),
                                        (float) hs.getDouble("pitch", 0.0),
                                        "RED_BED",
                                        now
                                );
                                if (sink.saveHome(hr)) {
                                    homesImported++;
                                }
                            }
                        }

                        String moneyRaw = uy.getString("money", "0");
                        if (moneyRaw != null && !moneyRaw.isBlank() && sink != null) {
                            try {
                                double parsed = Double.parseDouble(moneyRaw.trim());
                                int coins = (int) Math.round(parsed);
                                if (coins > 0) {
                                    sink.addCoins(uuid, lastName == null ? "" : lastName, coins);
                                    balancesImported++;
                                }
                            } catch (NumberFormatException ignored) { }
                        }
                    } catch (Exception ex) {
                        warnings.add("User " + uf.getName() + ": " + ex.getMessage());
                    }
                }
            }
        }

        if (config != null) {
            config.set("essentials-migrated", true);
        }
        if (saveConfigCallback != null) {
            saveConfigCallback.run();
        }
        return new MigrationReport(false, spawnImported, warpsImported, homesImported, balancesImported, warnings);
    }

    private static String resolveOwnerName(File essentialsFolder, String rawOwner) {
        if (rawOwner == null || rawOwner.isBlank()) return "EssentialsImport";
        String trimmed = rawOwner.trim();
        try {
            UUID.fromString(trimmed);
            File userFile = new File(new File(essentialsFolder, "userdata"), trimmed + ".yml");
            if (userFile.isFile()) {
                YamlConfiguration uy = YamlConfiguration.loadConfiguration(userFile);
                String name = uy.getString("last-account-name", "");
                if (name != null && !name.isBlank()) {
                    trimmed = name.trim();
                }
            }
        } catch (IllegalArgumentException ignored) { }
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }

    private static String readWorldName(ConfigurationSection sec) {
        String w = sec.getString("world-name", "");
        if (w == null || w.isBlank()) {
            w = sec.getString("world", "");
        }
        return w == null ? "" : w.trim();
    }
}
