package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Management.DiscordBridge;
import com.krumpy1337.badapple.Local.Minigames.MinigameArena;
import com.krumpy1337.badapple.Local.Minigames.MinigameMode;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class V24FeaturesTest {

    @Test
    void discordSanitizerStripsColorsAndNeutralizesMentions() {
        String out = DiscordBridge.sanitizeDiscordText("§cHello &a@everyone and @here <@123456>");
        assertFalse(out.contains("§"));
        assertFalse(out.contains("&a"));
        assertFalse(out.contains("@everyone"));
        assertFalse(out.contains("@here"));
        assertFalse(out.contains("<@"));
        assertTrue(out.contains("Hello"));
    }

    @Test
    void discordWebhookUrlValidation() {
        assertTrue(DiscordBridge.isValidWebhookUrl("https://discord.com/api/webhooks/123/abc"));
        assertTrue(DiscordBridge.isValidWebhookUrl("https://discordapp.com/api/webhooks/123/abc"));
        assertFalse(DiscordBridge.isValidWebhookUrl("http://discord.com/api/webhooks/123/abc"));
        assertFalse(DiscordBridge.isValidWebhookUrl("https://evil.example/webhook"));
    }

    @Test
    void minigameArenaReadinessAndYamlRoundTrip() {
        MinigameArena arena = new MinigameArena("frost_spleef");
        arena.setMode(MinigameMode.SPLEEF);
        arena.setEnabled(true);
        arena.setWorldName("minigames");
        arena.setMinPlayers(2);
        arena.setMaxPlayers(16);
        arena.setDurationSeconds(240);
        arena.setRewardCoins(100);
        arena.setKitName("spleef_pro");
        assertFalse(arena.isReady(), "Arena without spawnPoints should not be ready");

        YamlConfiguration yml = new YamlConfiguration();
        arena.saveTo(yml.createSection("arenas.frost_spleef"));
        MinigameArena loaded = MinigameArena.loadFrom("frost_spleef", yml.getConfigurationSection("arenas.frost_spleef"));
        assertEquals("frost_spleef", loaded.getId());
        assertEquals(MinigameMode.SPLEEF, loaded.getMode());
        assertTrue(loaded.isEnabled());
        assertEquals(16, loaded.getMaxPlayers());
        assertEquals(240, loaded.getDurationSeconds());
        assertEquals(100, loaded.getRewardCoins());
        assertEquals("spleef_pro", loaded.getKitName());
    }

    @Test
    void sqlStorageTicketsAndAuctionsRoundTripForApi(@TempDir Path tempDir) {
        SqlStorage storage = new SqlStorage(
                java.util.logging.Logger.getLogger("V24Test"),
                tempDir.toFile(), "sqlite", "v24.db", "", 5432, "badapple", "badapple", "", false);
        storage.init();
        assertTrue(storage.isEnabled());

        UUID rep = UUID.randomUUID();
        long tid = storage.createTicket("REPORT", rep, "Alice", "Bob", "SMP", "Griefing");
        assertTrue(tid > 0);
        assertTrue(storage.updateTicket(tid, "RESOLVED", "Nodeyard", "Handled"));
        List<SqlStorage.TicketRecord> tickets = storage.loadTickets(true, 10);
        assertEquals(1, tickets.size());
        assertEquals("RESOLVED", tickets.get(0).status());
        assertEquals("Handled", tickets.get(0).resolution());

        UUID seller = UUID.randomUUID();
        long aid = storage.createAuctionListing(seller, "Alice", "item: STONE", "1x STONE", 50,
                System.currentTimeMillis() + 60_000L);
        assertTrue(aid > 0);
        assertEquals(1, storage.loadActiveAuctions(10).size());
        assertTrue(storage.cancelAuctionListing(aid, seller));
        assertEquals(0, storage.loadActiveAuctions(10).size());
        storage.close();
    }
}
