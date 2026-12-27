package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Claims.ClaimManager;
import com.krumpy1337.badapple.Local.Economy.JobsManager;
import com.krumpy1337.badapple.Local.Management.BadAppleUpdater;
import com.krumpy1337.badapple.Local.Moderation.BlockAuditManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.Studio.WorldEditManager;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for BadApple v2.6.0 features (updater comparison, claims, SQLite audit, WorldEdit math/blueprints, jobs).
 */
class V26FeaturesTest {
    @TempDir
    Path tempDir;

    @Test
    void updaterComparesVersionsAndParsesDurations() {
        assertTrue(BadAppleUpdater.compareVersions("2.6.0", "2.5.0") > 0);
        assertEquals(0, BadAppleUpdater.compareVersions("2.6.0", "2.6.0"));
        assertTrue(BadAppleUpdater.compareVersions("2.5.0", "2.6.0") < 0);

        BadAppleUpdater.UpdateInfo ghOnly = BadAppleUpdater.pickBestUpdate(
                "2.7.0",
                null,
                new BadAppleUpdater.UpdateInfo("2.7.0", "2.7.1", true, "https://github.com/Krumpy1337/BadApple/releases/download/v2.7.1/BadApple-2.7.1.jar", "GitHub", "")
        );
        assertTrue(ghOnly.updateAvailable());
        assertEquals("GitHub", ghOnly.source());
        assertEquals("2.7.1", ghOnly.latestVersion());

        assertEquals(900_000L, BlockAuditManager.parseDurationMs("15m"));
        assertEquals(7_200_000L, BlockAuditManager.parseDurationMs("2h"));
        assertEquals(86_400_000L, BlockAuditManager.parseDurationMs("1d"));
        assertTrue(BlockAuditManager.parseDurationMs("bad") < 0L);
    }

    @Test
    void claimTrustTiersAndChunkKeysWork() {
        assertTrue(ClaimManager.TrustTier.BUILDER.allows(ClaimManager.TrustTier.CONTAINER));
        assertTrue(ClaimManager.TrustTier.CONTAINER.allows(ClaimManager.TrustTier.ACCESS));
        assertFalse(ClaimManager.TrustTier.ACCESS.allows(ClaimManager.TrustTier.CONTAINER));
        assertEquals(ClaimManager.TrustTier.CONTAINER, ClaimManager.TrustTier.parse("chest"));
        assertEquals("world:-3:7", ClaimManager.chunkKey("World", -3, 7));
    }

    @Test
    void sqliteBlockAuditInsertQueryAndRollbackFlagsWork() {
        SqlStorage sql = new SqlStorage(Logger.getLogger("BadAppleTest"), tempDir.toFile(),
                "sqlite", "audit-test.db", "", 5432, "", "", "", false);
        assertTrue(sql.init());
        try {
            sql.initBlockAuditTable();
            long now = System.currentTimeMillis();
            UUID actor = UUID.randomUUID();
            sql.insertBlockAuditBatch(List.of(
                    new SqlStorage.BlockAuditRecord(0, "world", 10, 64, 20,
                            actor.toString(), "Tester", "BREAK",
                            "DIAMOND_ORE", "minecraft:diamond_ore", "AIR", "minecraft:air",
                            "", false, now)
            ));
            var at = sql.queryBlockAuditAt("world", 10, 64, 20, 5);
            assertEquals(1, at.size());
            assertEquals("Tester", at.get(0).actorName());
            assertFalse(at.get(0).rolledBack());

            var rb = sql.queryAuditForRollback("world", 10, 64, 20, 10, "Tester", now - 60_000L, false);
            assertEquals(1, rb.size());
            sql.markAuditRolledBack(List.of(rb.get(0).id()), true);

            var after = sql.queryBlockAuditAt("world", 10, 64, 20, 5);
            assertTrue(after.get(0).rolledBack());
        } finally {
            sql.close();
        }
    }

    @Test
    void worldEditShapesRotationAndBlueprintRoundTripWork() throws Exception {
        assertFalse(WorldEditManager.computeCylinderOffsets(3, 2, false).isEmpty());
        assertFalse(WorldEditManager.computeSphereOffsets(3, true).isEmpty());
        assertTrue(WorldEditManager.computeSphereOffsets(3, false).size() > WorldEditManager.computeSphereOffsets(3, true).size());

        WorldEditManager.Clipboard clip = new WorldEditManager.Clipboard(
                2, 1, 1,
                new String[]{"minecraft:stone", "minecraft:gold_block"},
                new int[]{0, 1});
        WorldEditManager.Clipboard rot = WorldEditManager.rotateClipboard(clip, 90);
        assertEquals(1, rot.width());
        assertEquals(1, rot.height());
        assertEquals(2, rot.length());

        File bp = tempDir.resolve("test.bablueprint").toFile();
        WorldEditManager.saveBlueprintToFile(bp, clip);
        WorldEditManager.Clipboard loaded = WorldEditManager.loadBlueprintFromFile(bp);
        assertEquals(clip.width(), loaded.width());
        assertEquals(clip.height(), loaded.height());
        assertEquals(clip.length(), loaded.length());
        assertArrayEquals(clip.palette(), loaded.palette());
        assertArrayEquals(clip.indices(), loaded.indices());
    }

    @Test
    void jobsOreRewardsConfigured() {
        assertTrue(JobsManager.rewardForOre(Material.DIAMOND_ORE) > JobsManager.rewardForOre(Material.COAL_ORE));
        assertEquals(0, JobsManager.rewardForOre(Material.DIRT));
    }
}
