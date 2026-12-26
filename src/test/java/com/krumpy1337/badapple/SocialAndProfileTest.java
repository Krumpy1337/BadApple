package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Commands.ServerBioCommand;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.NPC.NpcManager;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Social.AchievementManager;
import com.krumpy1337.badapple.Local.Social.LocaleManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocialAndProfileTest {

    @Test
    void sqlStorageSocialCrudWorksOnSqlite(@TempDir Path tmp) throws Exception {
        SqlStorage sql = new SqlStorage(Logger.getLogger("BadAppleTest"), tmp.toFile(),
                "sqlite", "test-social.db", "", 5432, "", "", "", false);
        assertTrue(sql.init());

        try {
            UUID alice = UUID.randomUUID();
            UUID bob = UUID.randomUUID();

            sql.upsertPresence(alice, "Alice", "Lobby", true);
            sql.upsertPresence(bob, "Bob", "SMP", true);
            SqlStorage.PresenceRecord alicePres = null;
            for (int i = 0; i < 20 && (alicePres == null || sql.getPresence(bob) == null); i++) {
                Thread.sleep(50);
                alicePres = sql.getPresence(alice);
            }
            assertNotNull(alicePres);
            assertTrue(alicePres.online());
            assertEquals("Lobby", alicePres.serverName());
            assertEquals(bob, sql.findPlayerUuidByName("bob").getKey());

            // Friends
            assertTrue(sql.upsertFriendRequest(alice, "Alice", bob, "Bob"));
            List<SqlStorage.FriendRecord> bobFriends = sql.getFriendsFor(bob);
            assertEquals(1, bobFriends.size());
            assertEquals("PENDING", bobFriends.get(0).status());

            assertTrue(sql.acceptFriendRequest(bob, alice));
            assertEquals("ACCEPTED", sql.getFriendsFor(alice).get(0).status());
            assertTrue(sql.removeFriend(alice, bob));
            assertTrue(sql.getFriendsFor(alice).isEmpty());

            // Guilds
            assertTrue(sql.createGuild("g1", "Valkyrie", "VALK", alice, "Alice"));
            assertNotNull(sql.findGuildByNameOrTag("valk"));
            assertTrue(sql.upsertGuildMember(bob, "Bob", "g1", "MEMBER", true));
            assertEquals(2, sql.getGuildMembers("g1").size());
            assertTrue(sql.deleteGuild("g1"));
            assertTrue(sql.getGuildMembers("g1").isEmpty());

            // Parties
            assertTrue(sql.createParty(alice, "Alice", "Lobby"));
            assertTrue(sql.addPartyMember(bob, "Bob", alice));
            assertEquals(2, sql.getPartyMembers(alice).size());
            assertTrue(sql.promotePartyLeader(alice, bob, "Bob"));
            assertEquals(bob, sql.getPartyForMember(alice).leaderUuid());
            sql.disbandParty(bob);
            assertTrue(sql.getPartyMembers(bob).isEmpty());
        } finally {
            sql.close();
        }
    }

    @Test
    void localeManagerProvidesAllLanguagesWithoutMojibake() {
        List<String> keys = List.of(
                "hotbar.collectibles", "hotbar.myprofile", "hotbar.selector", "hotbar.store", "hotbar.prefs",
                "menu.profile.title", "profile.quests", "profile.achievements", "profile.friends",
                "profile.party", "profile.guild", "msg.language_set"
        );
        for (LocaleManager.LanguageOption opt : LocaleManager.LANGUAGES) {
            for (String key : keys) {
                String val = LocaleManager.tr(opt.code(), key);
                assertNotNull(val);
                assertFalse(val.isBlank(), "Blank translation for " + opt.code() + ":" + key);
                assertFalse(val.contains("Â"), "Mojibake detected in " + opt.code() + ":" + key);
            }
        }
    }

    @Test
    void signatureServerBioCentersCleanly() {
        String l1 = "<gradient:#ff2e55:#ff9a3c><bold>✦ KRUMPY REALMS ✦</bold></gradient> &8⟨&b26.4&8⟩";
        String l2 = "&7» &aSMP &8• &dQuests &8• &6Guilds &8• &bPets & Collectibles &7«";
        String c1 = ServerBioCommand.centerMotdLine(l1);
        String c2 = ServerBioCommand.centerMotdLine(l2);
        assertTrue(c1.startsWith(" "), "Line 1 should be padded for centering");
        assertFalse(c2.isEmpty());
        assertTrue(AchievementManager.ALL_ACHIEVEMENTS.size() >= 14);
    }

    @Test
    void menuNavigationStackPushPopAndResetWork() {
        UUID u = UUID.randomUUID();
        MenuNavigation.reset(u);
        assertFalse(MenuNavigation.hasBack(u));

        StringBuilder trace = new StringBuilder();
        MenuNavigation.push(u, "Admin Portal", () -> trace.append("Admin>"));
        MenuNavigation.push(u, "Plugins Manager", () -> trace.append("Plugins>"));
        assertTrue(MenuNavigation.hasBack(u));
        assertEquals("Plugins Manager", MenuNavigation.peekLabel(u));

        MenuNavigation.pop(u).reopen().run();
        assertEquals("Admin Portal", MenuNavigation.peekLabel(u));
        MenuNavigation.pop(u).reopen().run();
        assertFalse(MenuNavigation.hasBack(u));
        assertEquals("Plugins>Admin>", trace.toString());

        MenuNavigation.push(u, "Temp", () -> {});
        MenuNavigation.reset(u);
        assertFalse(MenuNavigation.hasBack(u));
    }

    @Test
    void npcSyntheticProfileNameIsIsolatedAndValid() {
        String s1 = NpcManager.syntheticProfileName("shop_2");
        String s2 = NpcManager.syntheticProfileName("9cx_");
        assertTrue(s1.startsWith("_ba_"));
        assertTrue(s1.length() <= 16);
        assertTrue(s1.matches("[a-zA-Z0-9_]+"));
        assertFalse("9cx_".equalsIgnoreCase(s2));
    }

    @Test
    void multiTrackRankHierarchyHasNoWildcardsAndNoSurfaceServerOwner() {
        List<String> expectedGroups = List.of(
                "Copper", "Iron", "Gold", "Emerald", "Diamond",
                "Beta", "Champion",
                "Twitch", "YouTube", "Partner",
                "JrBuilder", "Builder", "Architect",
                "Trainee", "Support", "Mod", "SeniorMod", "Admin",
                "JrDev", "Developer", "SeniorDev"
        );
        for (String name : expectedGroups) {
            assertTrue(GroupConfig.DEFAULT_GROUPS.containsKey(name), "Missing group: " + name);
        }
        assertFalse(GroupConfig.DEFAULT_GROUPS.containsKey("Server Owner"));
        assertFalse(GroupConfig.DEFAULT_GROUPS.containsKey("ServerOwner"));

        for (var spec : GroupConfig.DEFAULT_GROUPS.values()) {
            assertFalse(spec.permissions().contains("*"), "Group " + spec.name() + " must not contain '*'");
        }
        assertEquals(List.of("badapple.dev", "spark"),
                GroupConfig.stripGlobalWildcard(List.of("badapple.dev", "*", " * ", "spark")));

        assertEquals(List.of("Copper", "Iron", "Gold", "Emerald", "Diamond"), GroupConfig.DEFAULT_TRACKS.get("users"));
        assertEquals(List.of("Twitch", "YouTube", "Partner"), GroupConfig.DEFAULT_TRACKS.get("creators"));
        assertEquals(List.of("JrBuilder", "Builder", "Architect"), GroupConfig.DEFAULT_TRACKS.get("builders"));
        assertEquals(List.of("Trainee", "Support", "Mod", "SeniorMod", "Admin"), GroupConfig.DEFAULT_TRACKS.get("moderation"));
        assertEquals(List.of("JrDev", "Developer", "SeniorDev"), GroupConfig.DEFAULT_TRACKS.get("developers"));
        assertFalse(GroupConfig.DEFAULT_TRACKS.containsKey("staff"));
        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Beta").contains("badapple.maintenance.bypass"));
    }

    @Test
    void worldSetupAndSetupCommandsAreSeparated() throws Exception {
        assertTrue(GroupConfig.ALL_BADAPPLE_PERMISSIONS.contains("badapple.worldsetup"));
        assertTrue(GroupConfig.ALL_BADAPPLE_PERMISSIONS.contains("badapple.setup"));

        assertTrue(GroupConfig.DEFAULT_GROUPS.get("Architect").permissions().contains("badapple.worldsetup"));
        assertFalse(GroupConfig.DEFAULT_GROUPS.get("Architect").permissions().contains("badapple.setup"));

        for (String group : List.of("Admin", "Developer")) {
            assertTrue(GroupConfig.DEFAULT_GROUPS.get(group).permissions().contains("badapple.worldsetup"));
            assertTrue(GroupConfig.DEFAULT_GROUPS.get(group).permissions().contains("badapple.setup"));
        }

        try (var in = getClass().getResourceAsStream("/plugin.yml")) {
            assertNotNull(in, "plugin.yml should be on test classpath");
            YamlConfiguration pluginYaml = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            assertNotNull(pluginYaml.getConfigurationSection("commands.worldsetup"));
            assertNotNull(pluginYaml.getConfigurationSection("commands.setup"));
            List<String> wsAliases = pluginYaml.getStringList("commands.worldsetup.aliases");
            assertFalse(wsAliases.contains("setup"), "worldsetup aliases must not steal /setup");
        }
    }
}
