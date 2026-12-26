package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Management.BadAppleUpdater;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlStorageTest {
    @Test
    void sqliteRoundTripPersistsGroupsPlayersAndPunishments(@TempDir Path tempDir) {
        SqlStorage storage = new SqlStorage(
                Logger.getLogger("Test"),
                tempDir.toFile(),
                "sqlite",
                "test.db",
                "127.0.0.1", 5432, "badapple", "badapple", "", false
        );
        assertTrue(storage.init());

        UUID id = UUID.randomUUID();
        storage.saveGroup(new SqlStorage.StoredGroup("Admin", "&4[ADMIN] ", "Mod", 10, List.of("badapple.*"), List.of()));
        storage.saveTrack("staff", List.of("Mod", "Admin"));
        String prefsJson = "{\"cosmeticsHidden\":true,\"playersHidden\":false,\"doubleJumpEnabled\":false,\"privateMessagesEnabled\":true,\"lobbySpeedEnabled\":true}";
        storage.savePlayerSync(new SqlStorage.StoredPlayer(id, "9cx_", "Admin", "&b[VIP]", 250, List.of("badapple.fly"), "trail: ember_run", true, 9999999999999L, true, prefsJson));
        storage.recordPunishment(id, "9cx_", "Console", "MUTE", "Testing", 9999999999999L);
        storage.setSetting("cross_server_chat", "true");
        storage.publishChat("Lobby", "staff", "", id.toString(), "9cx_", "Admin", "&4[ADMIN] ", "", "hello smp!");
        storage.recordPunishment(id, "9cx_", "Console", "BAN", "Griefing", 0L);
        storage.upsertServerHeartbeat("SMP", "smp", 3, 50, 20.0);
        storage.saveQuestProgress(new SqlStorage.QuestProgressRecord(
                id.toString(), "zombie_slayer", "ACTIVE", 4, 1, 1000L, System.currentTimeMillis()));
        storage.saveSharedTemplate("shop", "general_store", "title: '&8General Store'\n");

        // close() flushes the async write executor before shutdown
        storage.close();

        assertTrue(storage.init());
        var groups = storage.loadAllGroups();
        assertTrue(groups.containsKey("admin"));
        assertEquals(10, groups.get("admin").weight());

        var tracks = storage.loadAllTracks();
        assertEquals(List.of("Mod", "Admin"), tracks.get("staff"));

        var player = storage.loadPlayer(id);
        assertNotNull(player);
        assertEquals("Admin", player.group());
        assertEquals(250, player.coins());
        assertTrue(player.flyEnabled());
        assertTrue(player.muted());
        assertEquals(prefsJson, player.preferencesJson());
        assertEquals("true", storage.getSetting("cross_server_chat"));
        var chats = storage.fetchChatSince(0L, "SMP", 10);
        assertEquals(1, chats.size());
        assertEquals("staff", chats.get(0).channel());
        assertEquals("hello smp!", chats.get(0).message());
        assertTrue(storage.getLatestChatId() >= chats.get(0).id());
        assertNotNull(storage.getActiveBan(id));
        assertEquals(1, storage.expireBanByName("9cx_"));
        assertEquals(1, storage.getTopBalances(5).size());
        assertNotNull(storage.findPlayerByName("9cx_"));
        assertEquals(1, storage.loadAllServerStatuses().size());
        var qList = storage.loadPlayerQuests(id);
        assertEquals(1, qList.size());
        assertEquals("zombie_slayer", qList.get(0).questId());
        assertEquals(4, qList.get(0).progress());
        var shopTemplates = storage.loadSharedTemplates("shop");
        assertTrue(shopTemplates.containsKey("general_store"));

        var punishments = storage.getPlayerPunishments(id, 10);
        assertEquals(2, punishments.size());
        assertTrue(punishments.stream().anyMatch(p -> "MUTE".equals(p.action())));

        // v2.2.0 batched settings, tickets, homes, warps, and atomic auctions
        assertTrue(storage.loadAllSettings().containsKey("cross_server_chat"));
        long tId = storage.createTicket("REPORT", id, "9cx_", "griefer", "SMP", "Griefing spawn");
        assertTrue(tId > 0L);
        assertEquals(1, storage.loadTickets(false, 10).size());
        assertTrue(storage.updateTicket(tId, "RESOLVED", "9cx_", "Handled"));
        assertEquals(0, storage.loadTickets(false, 10).size());

        assertTrue(storage.saveHome(new SqlStorage.HomeRecord(id, "base", "SMP", "world", 10, 64, -20, 0f, 0f, "RED_BED", 1L)));
        assertEquals(1, storage.loadHomes(id).size());
        assertTrue(storage.saveWarp(new SqlStorage.WarpRecord("spawn", "Lobby", "world", 0, 64, 0, 0f, 0f, "BEACON", "", "", "9cx_", 1L)));
        assertEquals(1, storage.loadWarps().size());

        UUID buyer = UUID.randomUUID();
        long ahId = storage.createAuctionListing(id, "9cx_", "item: DIAMOND\n", "1x Diamond", 500, System.currentTimeMillis() + 60_000L);
        assertTrue(ahId > 0L);
        assertFalse(storage.buyAuctionListing(ahId, id, "9cx_", System.currentTimeMillis()));
        assertTrue(storage.buyAuctionListing(ahId, buyer, "Buyer", System.currentTimeMillis()));
        assertFalse(storage.buyAuctionListing(ahId, UUID.randomUUID(), "SecondBuyer", System.currentTimeMillis()));
        assertTrue(storage.markAuctionItemClaimed(ahId, buyer));
        assertTrue(storage.markAuctionSellerClaimed(ahId, id));

        assertTrue(BadAppleUpdater.compareVersions("2.2.0", "2.1.0") > 0);
        assertEquals(0, BadAppleUpdater.compareVersions("2.2.0", "2.2.0"));
        assertTrue(BadAppleUpdater.compareVersions("2.1.0", "2.2.0") < 0);

        storage.close();
    }
}
