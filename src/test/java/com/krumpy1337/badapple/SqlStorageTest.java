package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        storage.close();
    }
}
