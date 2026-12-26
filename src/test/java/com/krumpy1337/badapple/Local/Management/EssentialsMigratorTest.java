package com.krumpy1337.badapple.Local.Management;

import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EssentialsMigratorTest {

    @Test
    void importsSpawnWarpsHomesAndBalancesIdempotently(@TempDir Path tempDir) throws Exception {
        Path essDir = tempDir.resolve("Essentials");
        Path warpsDir = essDir.resolve("warps");
        Path userDir = essDir.resolve("userdata");
        Files.createDirectories(warpsDir);
        Files.createDirectories(userDir);

        Files.writeString(essDir.resolve("spawn.yml"), """
                spawns:
                  default:
                    world-name: smp
                    x: 6.5
                    y: 104.0
                    z: 0.4
                    yaw: 89.3
                    pitch: 3.3
                """, StandardCharsets.UTF_8);

        Files.writeString(warpsDir.resolve("docks.yml"), """
                world-name: smp
                x: 120.25
                y: 64.0
                z: -45.5
                yaw: 180.0
                pitch: 0.0
                name: docks
                lastowner: 7af580e6-0e15-47d5-a301-6869c2461000
                """, StandardCharsets.UTF_8);

        UUID playerId = UUID.fromString("7af580e6-0e15-47d5-a301-6869c2461000");
        Files.writeString(userDir.resolve(playerId + ".yml"), """
                last-account-name: 9cx_
                money: '250.75'
                homes:
                  home:
                    world-name: smp
                    x: 1334.0
                    y: 116.0
                    z: 1074.5
                    yaw: 0.0
                    pitch: 0.0
                """, StandardCharsets.UTF_8);

        YamlConfiguration config = new YamlConfiguration();
        List<SqlStorage.WarpRecord> warps = new ArrayList<>();
        List<SqlStorage.HomeRecord> homes = new ArrayList<>();
        Map<UUID, Integer> coins = new LinkedHashMap<>();

        EssentialsMigrator.MigrationSink sink = new EssentialsMigrator.MigrationSink() {
            @Override
            public boolean saveWarp(SqlStorage.WarpRecord warp) {
                warps.add(warp);
                return true;
            }

            @Override
            public boolean saveHome(SqlStorage.HomeRecord home) {
                homes.add(home);
                return true;
            }

            @Override
            public void addCoins(UUID uuid, String knownName, int amount) {
                coins.merge(uuid, amount, Integer::sum);
            }
        };

        EssentialsMigrator.MigrationReport report = EssentialsMigrator.migrateFromFolder(
                essDir.toFile(), config, () -> {}, "SMP", sink, false);

        assertFalse(report.skipped());
        assertTrue(report.spawnImported());
        assertEquals(1, report.warpsImported());
        assertEquals(1, report.homesImported());
        assertEquals(1, report.balancesImported());
        assertEquals("smp", config.getString("spawn.world"));
        assertEquals(6.5, config.getDouble("spawn.x"), 0.001);
        assertEquals("docks", warps.get(0).warpName());
        assertEquals("9cx_", warps.get(0).createdBy());
        assertEquals("home", homes.get(0).homeName());
        assertEquals(251, coins.get(playerId));
        assertTrue(config.getBoolean("essentials-migrated"));

        EssentialsMigrator.MigrationReport second = EssentialsMigrator.migrateFromFolder(
                essDir.toFile(), config, () -> {}, "SMP", sink, false);
        assertTrue(second.skipped());
    }

    @Test
    void stripsEssentialsAndChunkyPermissionsFromGroups() {
        List<String> cleaned = GroupConfig.stripGlobalWildcard(List.of(
                "*", "badapple.admin", "essentials.spawn", "ESSENTIALS.TP", "chunky.*", "badapple.kit"
        ));
        assertEquals(List.of("badapple.admin", "badapple.kit"), cleaned);
    }
}
