package com.krumpy1337.badapple.Local.Permissions;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe cached runtime facade for player groups, cosmetics, mutes, coins and tablist.
 */
public class GroupManager extends Groups {
    private static final ConcurrentHashMap<UUID, PlayerProfile> PLAYER_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, String> TESTING_GROUPS = new ConcurrentHashMap<>();
    private static final ExecutorService YAML_WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "BadApple-YAML-Writer");
        t.setDaemon(true);
        return t;
    });
    private static volatile SqlStorage storage = null;

    public static void setStorage(SqlStorage sqlStorage) {
        storage = sqlStorage;
    }

    public static void shutdown() {
        YAML_WRITER.shutdown();
        try {
            YAML_WRITER.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class PlayerProfile {
        String name;
        String group = "Copper";
        String customSuffix = "";
        int coins = 0;
        List<String> customPermissions = new ArrayList<>();
        String enabledCosmetic = "";
        boolean muted = false;
        long muteExpiresAt = 0L;
        boolean flyEnabled = false;
        boolean cosmeticsHidden = false;
        boolean playersHidden = false;
        boolean doubleJumpEnabled = true;
        boolean privateMessagesEnabled = true;
        boolean lobbySpeedEnabled = false;
        String staffPinHash = "";
        String language = "en";
        Map<String, String> socialLinks = new HashMap<>();
        String equippedHat = "";
        String equippedOutfit = "";
        String equippedGadget = "";
        String activePet = "";
        String petCustomName = "";
        boolean petSitting = false;
        List<String> achievements = new ArrayList<>();
        String customTabName = "";
        boolean serverOwner = false;
        String tempGroup = "";
        String tempGroupFallback = "Copper";
        long tempGroupExpiresAt = 0L;
        Map<String, Long> tempPermissions = new HashMap<>();
        double coinBoosterMultiplier = 1.0;
        long coinBoosterExpiresAt = 0L;
        boolean hudEnabled = true;
        long lastDailyClaimEpochDay = 0L;
        int dailyStreak = 0;
        long playtimeSeconds = 0L;
        List<String> claimedPlaytimeMilestones = new ArrayList<>();
        List<String> ignoredPlayers = new ArrayList<>();
        Map<String, Long> kitCooldowns = new HashMap<>();
        volatile boolean dirty = false;
    }

    private static File playerFile(UUID uuid) {
        return new File(BadApple.getPlugin(BadApple.class).getDataFolder(), "players/" + uuid + ".yml");
    }

    private static PlayerProfile loadProfile(UUID uuid, String knownName) {
        return PLAYER_CACHE.computeIfAbsent(uuid, id -> {
            if (storage != null && storage.isEnabled()) {
                SqlStorage.StoredPlayer remote = storage.loadPlayer(id);
                if (remote != null) {
                    PlayerProfile profile = new PlayerProfile();
                    profile.name = (remote.name() != null && !remote.name().isBlank()) ? remote.name() : knownName;
                    profile.group = remote.group();
                    profile.customSuffix = remote.customSuffix();
                    profile.coins = Math.max(0, remote.coins());
                    profile.customPermissions = new ArrayList<>(remote.customPermissions());
                    profile.enabledCosmetic = remote.enabledCosmetic() == null ? "" : remote.enabledCosmetic();
                    profile.muted = remote.muted();
                    profile.muteExpiresAt = remote.muteExpiresAt();
                    profile.flyEnabled = remote.flyEnabled();
                    applyPreferencesJson(profile, remote.preferencesJson());
                    return profile;
                }
            }
            PlayerProfile profile = new PlayerProfile();
            profile.name = knownName;
            File file = playerFile(id);
            if (file.isFile()) {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
                String storedName = yaml.getString("Name:", "");
                if (storedName != null && !storedName.isBlank()) profile.name = storedName;
                String grp = yaml.getString("Group:", "Copper");
                profile.group = (grp == null || grp.isBlank()) ? "Copper" : grp;
                profile.coins = Math.max(0, yaml.getInt("Coins:", 0));
                String suffix = yaml.getString("custom-suffix", "");
                profile.customSuffix = suffix == null ? "" : suffix;
                List<String> perms = yaml.getStringList("custom-permissions");
                profile.customPermissions = perms == null ? new ArrayList<>() : new ArrayList<>(perms);
                List<String> cosmetics = yaml.getStringList("enabled-cosmetics");
                if (cosmetics != null && !cosmetics.isEmpty()) {
                    for (String c : cosmetics) {
                        if (c != null && !c.isBlank()) profile.enabledCosmetic = c.trim();
                    }
                }
                profile.muted = yaml.getBoolean("muted", false);
                profile.muteExpiresAt = yaml.getLong("mute-expires-at", 0L);
                profile.flyEnabled = yaml.getBoolean("fly", false);
                profile.cosmeticsHidden = yaml.getBoolean("cosmetics-hidden", false);
                profile.playersHidden = yaml.getBoolean("pref-hide-players", false);
                profile.doubleJumpEnabled = yaml.getBoolean("pref-double-jump", true);
                profile.privateMessagesEnabled = yaml.getBoolean("pref-allow-msg", true);
                profile.lobbySpeedEnabled = yaml.getBoolean("pref-lobby-speed", false);
                profile.staffPinHash = yaml.getString("staff-pin-hash", "");
                profile.language = yaml.getString("language", "en");
                profile.equippedHat = yaml.getString("equipped-hat", "");
                profile.equippedOutfit = yaml.getString("equipped-outfit", "");
                profile.equippedGadget = yaml.getString("equipped-gadget", "");
                profile.activePet = yaml.getString("active-pet", "");
                profile.petCustomName = yaml.getString("pet-custom-name", "");
                profile.petSitting = yaml.getBoolean("pet-sitting", false);
                profile.customTabName = yaml.getString("custom-tab-name", "");
                profile.serverOwner = yaml.getBoolean("server-owner", false);
                List<String> ach = yaml.getStringList("achievements");
                if (ach != null) profile.achievements = new ArrayList<>(ach);
                var socSec = yaml.getConfigurationSection("social-links");
                if (socSec != null) {
                    for (String k : socSec.getKeys(false)) {
                        String v = socSec.getString(k, "");
                        if (v != null && !v.isBlank()) profile.socialLinks.put(k, v);
                    }
                }
                if (storage != null && storage.isEnabled()) {
                    storage.savePlayer(toStoredPlayer(id, profile));
                }
            }
            if (!profile.serverOwner && isConfiguredOwner(id, profile.name)) {
                profile.serverOwner = true;
            }
            return profile;
        });
    }

    private static boolean isConfiguredOwner(UUID uuid, String name) {
        try {
            BadApple plugin = BadApple.getPlugin(BadApple.class);
            if (plugin == null) return false;
            List<String> list = plugin.getConfig().getStringList("security.server-owners");
            if (list.isEmpty()) return false;
            String uid = uuid != null ? uuid.toString() : "";
            for (String entry : list) {
                if (entry == null || entry.isBlank()) continue;
                String t = entry.trim();
                if ((!uid.isEmpty() && t.equalsIgnoreCase(uid))
                        || (name != null && !name.isBlank() && t.equalsIgnoreCase(name.trim()))) {
                    return true;
                }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private static String encodePreferencesJson(PlayerProfile profile) {
        JsonObject obj = new JsonObject();
        obj.addProperty("cosmeticsHidden", profile.cosmeticsHidden);
        obj.addProperty("playersHidden", profile.playersHidden);
        obj.addProperty("doubleJumpEnabled", profile.doubleJumpEnabled);
        obj.addProperty("privateMessagesEnabled", profile.privateMessagesEnabled);
        obj.addProperty("lobbySpeedEnabled", profile.lobbySpeedEnabled);
        if (profile.staffPinHash != null && !profile.staffPinHash.isEmpty()) {
            obj.addProperty("staffPinHash", profile.staffPinHash);
        }
        if (profile.language != null && !profile.language.isEmpty()) obj.addProperty("language", profile.language);
        if (profile.equippedHat != null && !profile.equippedHat.isEmpty()) obj.addProperty("equippedHat", profile.equippedHat);
        if (profile.equippedOutfit != null && !profile.equippedOutfit.isEmpty()) obj.addProperty("equippedOutfit", profile.equippedOutfit);
        if (profile.equippedGadget != null && !profile.equippedGadget.isEmpty()) obj.addProperty("equippedGadget", profile.equippedGadget);
        if (profile.activePet != null && !profile.activePet.isEmpty()) obj.addProperty("activePet", profile.activePet);
        if (profile.petCustomName != null && !profile.petCustomName.isEmpty()) obj.addProperty("petCustomName", profile.petCustomName);
        if (profile.petSitting) obj.addProperty("petSitting", true);
        if (profile.customTabName != null && !profile.customTabName.isEmpty()) obj.addProperty("customTabName", profile.customTabName);
        if (profile.serverOwner) obj.addProperty("serverOwner", true);
        if (profile.tempGroup != null && !profile.tempGroup.isEmpty() && profile.tempGroupExpiresAt > 0L) {
            obj.addProperty("tempGroup", profile.tempGroup);
            obj.addProperty("tempGroupFallback", profile.tempGroupFallback == null ? "Copper" : profile.tempGroupFallback);
            obj.addProperty("tempGroupExpiresAt", profile.tempGroupExpiresAt);
        }
        if (profile.tempPermissions != null && !profile.tempPermissions.isEmpty()) {
            JsonObject tp = new JsonObject();
            for (var e : profile.tempPermissions.entrySet()) {
                if (e.getValue() != null && e.getValue() > 0L) tp.addProperty(e.getKey(), e.getValue());
            }
            if (tp.size() > 0) obj.add("tempPermissions", tp);
        }
        if (profile.coinBoosterMultiplier > 1.0 && profile.coinBoosterExpiresAt > 0L) {
            obj.addProperty("coinBoosterMultiplier", profile.coinBoosterMultiplier);
            obj.addProperty("coinBoosterExpiresAt", profile.coinBoosterExpiresAt);
        }
        obj.addProperty("hudEnabled", profile.hudEnabled);
        if (profile.lastDailyClaimEpochDay > 0L) obj.addProperty("lastDailyClaimEpochDay", profile.lastDailyClaimEpochDay);
        if (profile.dailyStreak > 0) obj.addProperty("dailyStreak", profile.dailyStreak);
        if (profile.playtimeSeconds > 0L) obj.addProperty("playtimeSeconds", profile.playtimeSeconds);
        if (profile.claimedPlaytimeMilestones != null && !profile.claimedPlaytimeMilestones.isEmpty()) {
            JsonArray pm = new JsonArray();
            for (String m : profile.claimedPlaytimeMilestones) pm.add(m);
            obj.add("claimedPlaytimeMilestones", pm);
        }
        if (profile.socialLinks != null && !profile.socialLinks.isEmpty()) {
            JsonObject soc = new JsonObject();
            for (var e : profile.socialLinks.entrySet()) {
                if (e.getValue() != null && !e.getValue().isBlank()) soc.addProperty(e.getKey(), e.getValue());
            }
            obj.add("socialLinks", soc);
        }
        if (profile.achievements != null && !profile.achievements.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (String a : profile.achievements) arr.add(a);
            obj.add("achievements", arr);
        }
        if (profile.ignoredPlayers != null && !profile.ignoredPlayers.isEmpty()) {
            JsonArray ign = new JsonArray();
            for (String id : profile.ignoredPlayers) ign.add(id);
            obj.add("ignoredPlayers", ign);
        }
        if (profile.kitCooldowns != null && !profile.kitCooldowns.isEmpty()) {
            JsonObject kc = new JsonObject();
            long now = System.currentTimeMillis();
            for (var e : profile.kitCooldowns.entrySet()) {
                if (e.getValue() != null && e.getValue() > now) {
                    kc.addProperty(e.getKey(), e.getValue());
                }
            }
            if (kc.size() > 0) obj.add("kitCooldowns", kc);
        }
        return obj.toString();
    }

    private static void applyPreferencesJson(PlayerProfile profile, String json) {
        if (json == null || json.isBlank()) return;
        try {
            var el = JsonParser.parseString(json);
            if (!el.isJsonObject()) return;
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("cosmeticsHidden")) profile.cosmeticsHidden = obj.get("cosmeticsHidden").getAsBoolean();
            if (obj.has("playersHidden")) profile.playersHidden = obj.get("playersHidden").getAsBoolean();
            if (obj.has("doubleJumpEnabled")) profile.doubleJumpEnabled = obj.get("doubleJumpEnabled").getAsBoolean();
            if (obj.has("privateMessagesEnabled")) profile.privateMessagesEnabled = obj.get("privateMessagesEnabled").getAsBoolean();
            if (obj.has("lobbySpeedEnabled")) profile.lobbySpeedEnabled = obj.get("lobbySpeedEnabled").getAsBoolean();
            if (obj.has("staffPinHash")) profile.staffPinHash = obj.get("staffPinHash").getAsString();
            if (obj.has("language")) profile.language = obj.get("language").getAsString();
            if (obj.has("equippedHat")) profile.equippedHat = obj.get("equippedHat").getAsString();
            if (obj.has("equippedOutfit")) profile.equippedOutfit = obj.get("equippedOutfit").getAsString();
            if (obj.has("equippedGadget")) profile.equippedGadget = obj.get("equippedGadget").getAsString();
            if (obj.has("activePet")) profile.activePet = obj.get("activePet").getAsString();
            if (obj.has("petCustomName")) profile.petCustomName = obj.get("petCustomName").getAsString();
            if (obj.has("petSitting")) profile.petSitting = obj.get("petSitting").getAsBoolean();
            if (obj.has("customTabName")) profile.customTabName = obj.get("customTabName").getAsString();
            if (obj.has("serverOwner")) profile.serverOwner = obj.get("serverOwner").getAsBoolean();
            if (obj.has("tempGroup")) profile.tempGroup = obj.get("tempGroup").getAsString();
            if (obj.has("tempGroupFallback")) profile.tempGroupFallback = obj.get("tempGroupFallback").getAsString();
            if (obj.has("tempGroupExpiresAt")) profile.tempGroupExpiresAt = obj.get("tempGroupExpiresAt").getAsLong();
            if (obj.has("tempPermissions") && obj.get("tempPermissions").isJsonObject()) {
                profile.tempPermissions.clear();
                for (var e : obj.getAsJsonObject("tempPermissions").entrySet()) {
                    profile.tempPermissions.put(e.getKey(), e.getValue().getAsLong());
                }
            }
            if (obj.has("coinBoosterMultiplier")) profile.coinBoosterMultiplier = obj.get("coinBoosterMultiplier").getAsDouble();
            if (obj.has("coinBoosterExpiresAt")) profile.coinBoosterExpiresAt = obj.get("coinBoosterExpiresAt").getAsLong();
            if (obj.has("hudEnabled")) profile.hudEnabled = obj.get("hudEnabled").getAsBoolean();
            if (obj.has("lastDailyClaimEpochDay")) profile.lastDailyClaimEpochDay = obj.get("lastDailyClaimEpochDay").getAsLong();
            if (obj.has("dailyStreak")) profile.dailyStreak = obj.get("dailyStreak").getAsInt();
            if (obj.has("playtimeSeconds")) profile.playtimeSeconds = obj.get("playtimeSeconds").getAsLong();
            if (obj.has("claimedPlaytimeMilestones") && obj.get("claimedPlaytimeMilestones").isJsonArray()) {
                profile.claimedPlaytimeMilestones.clear();
                for (JsonElement m : obj.getAsJsonArray("claimedPlaytimeMilestones")) {
                    profile.claimedPlaytimeMilestones.add(m.getAsString());
                }
            }
            if (obj.has("socialLinks") && obj.get("socialLinks").isJsonObject()) {
                profile.socialLinks.clear();
                for (var e : obj.getAsJsonObject("socialLinks").entrySet()) {
                    profile.socialLinks.put(e.getKey(), e.getValue().getAsString());
                }
            }
            if (obj.has("achievements") && obj.get("achievements").isJsonArray()) {
                profile.achievements.clear();
                for (JsonElement a : obj.getAsJsonArray("achievements")) {
                    profile.achievements.add(a.getAsString());
                }
            }
            if (obj.has("ignoredPlayers") && obj.get("ignoredPlayers").isJsonArray()) {
                profile.ignoredPlayers.clear();
                for (JsonElement id : obj.getAsJsonArray("ignoredPlayers")) {
                    profile.ignoredPlayers.add(id.getAsString());
                }
            }
            if (obj.has("kitCooldowns") && obj.get("kitCooldowns").isJsonObject()) {
                profile.kitCooldowns.clear();
                for (var e : obj.getAsJsonObject("kitCooldowns").entrySet()) {
                    profile.kitCooldowns.put(e.getKey().toLowerCase(java.util.Locale.ROOT), e.getValue().getAsLong());
                }
            }
        } catch (Exception ignored) { }
    }

    private static SqlStorage.StoredPlayer toStoredPlayer(UUID uuid, PlayerProfile profile) {
        return new SqlStorage.StoredPlayer(
                uuid, profile.name, profile.group, profile.customSuffix,
                profile.coins, new ArrayList<>(profile.customPermissions),
                profile.enabledCosmetic, profile.muted, profile.muteExpiresAt, profile.flyEnabled,
                encodePreferencesJson(profile));
    }

    public void preloadPlayerAsync(UUID uuid, String knownName) {
        if (uuid == null) return;
        PLAYER_CACHE.remove(uuid);
        PlayerProfile loaded = loadProfile(uuid, knownName);
        if (loaded.group == null || loaded.group.isBlank()) {
            loaded.group = "Copper";
            saveProfile(uuid, loaded);
        } else if (storage != null && storage.isEnabled() && storage.loadPlayer(uuid) == null) {
            saveProfile(uuid, loaded);
        }
    }

    public void flushPlayerSync(Player player) {
        if (player == null || storage == null || !storage.isPostgres()) return;
        PlayerProfile profile = PLAYER_CACHE.get(player.getUniqueId());
        if (profile == null || !profile.dirty) return;
        storage.savePlayerSync(toStoredPlayer(player.getUniqueId(), profile));
        profile.dirty = false;
    }

    public boolean syncOnlinePlayersFromStorage() {
        if (storage == null || !storage.isEnabled()) return false;
        boolean changed = false;
        for (Player p : Bukkit.getOnlinePlayers()) {
            SqlStorage.StoredPlayer remote = storage.loadPlayer(p.getUniqueId());
            if (remote == null) continue;
            PlayerProfile current = PLAYER_CACHE.get(p.getUniqueId());
            String remotePrefs = remote.preferencesJson() == null || remote.preferencesJson().isBlank() ? "{}" : remote.preferencesJson();
            String currentPrefs = current == null ? "" : encodePreferencesJson(current);
            if (current == null
                    || !Objects.equals(current.group, remote.group())
                    || !Objects.equals(current.customSuffix, remote.customSuffix())
                    || current.coins != remote.coins()
                    || current.muted != remote.muted()
                    || current.muteExpiresAt != remote.muteExpiresAt()
                    || current.flyEnabled != remote.flyEnabled()
                    || !Objects.equals(current.enabledCosmetic, remote.enabledCosmetic())
                    || !Objects.equals(current.customPermissions, remote.customPermissions())
                    || !Objects.equals(currentPrefs, remotePrefs)) {
                PlayerProfile updated = new PlayerProfile();
                updated.name = p.getName();
                updated.group = remote.group();
                updated.customSuffix = remote.customSuffix();
                updated.coins = Math.max(0, remote.coins());
                updated.customPermissions = new ArrayList<>(remote.customPermissions());
                updated.enabledCosmetic = remote.enabledCosmetic() == null ? "" : remote.enabledCosmetic();
                updated.muted = remote.muted();
                updated.muteExpiresAt = remote.muteExpiresAt();
                updated.flyEnabled = remote.flyEnabled();
                applyPreferencesJson(updated, remotePrefs);
                PLAYER_CACHE.put(p.getUniqueId(), updated);
                changed = true;
            }
        }
        return changed;
    }

    private static void saveProfile(UUID uuid, PlayerProfile profile) {
        profile.dirty = true;
        final String name = profile.name;
        final String group = profile.group;
        final int coins = Math.max(0, profile.coins);
        final String customSuffix = profile.customSuffix;
        final List<String> customPermissions = new ArrayList<>(profile.customPermissions);
        final String enabledCosmetic = profile.enabledCosmetic;
        final boolean muted = profile.muted;
        final long muteExpiresAt = profile.muteExpiresAt;
        final boolean flyEnabled = profile.flyEnabled;
        final boolean cosmeticsHidden = profile.cosmeticsHidden;
        final boolean playersHidden = profile.playersHidden;
        final boolean doubleJumpEnabled = profile.doubleJumpEnabled;
        final boolean privateMessagesEnabled = profile.privateMessagesEnabled;
        final boolean lobbySpeedEnabled = profile.lobbySpeedEnabled;
        final String staffPinHash = profile.staffPinHash == null ? "" : profile.staffPinHash;
        final String language = profile.language == null ? "en" : profile.language;
        final Map<String, String> socialLinks = new HashMap<>(profile.socialLinks);
        final String equippedHat = profile.equippedHat == null ? "" : profile.equippedHat;
        final String equippedOutfit = profile.equippedOutfit == null ? "" : profile.equippedOutfit;
        final String equippedGadget = profile.equippedGadget == null ? "" : profile.equippedGadget;
        final String activePet = profile.activePet == null ? "" : profile.activePet;
        final String petCustomName = profile.petCustomName == null ? "" : profile.petCustomName;
        final boolean petSitting = profile.petSitting;
        final List<String> achievements = new ArrayList<>(profile.achievements);
        final String customTabName = profile.customTabName == null ? "" : profile.customTabName;
        final boolean serverOwner = profile.serverOwner;

        YAML_WRITER.submit(() -> {
            File file = playerFile(uuid);
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();

            YamlConfiguration yaml = file.isFile() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
            if (name != null && !name.isBlank()) {
                yaml.set("Name:", name);
            }
            yaml.set("Group:", group);
            yaml.set("Coins:", coins);
            yaml.set("custom-suffix", customSuffix);
            yaml.set("custom-permissions", customPermissions);
            yaml.set("enabled-cosmetics", enabledCosmetic.isEmpty() ? Collections.emptyList() : List.of(enabledCosmetic));
            yaml.set("muted", muted);
            yaml.set("mute-expires-at", muteExpiresAt);
            yaml.set("fly", flyEnabled);
            yaml.set("cosmetics-hidden", cosmeticsHidden);
            yaml.set("pref-hide-players", playersHidden);
            yaml.set("pref-double-jump", doubleJumpEnabled);
            yaml.set("pref-allow-msg", privateMessagesEnabled);
            yaml.set("pref-lobby-speed", lobbySpeedEnabled);
            yaml.set("staff-pin-hash", staffPinHash);
            yaml.set("language", language);
            yaml.set("equipped-hat", equippedHat);
            yaml.set("equipped-outfit", equippedOutfit);
            yaml.set("equipped-gadget", equippedGadget);
            yaml.set("active-pet", activePet);
            yaml.set("pet-custom-name", petCustomName);
            yaml.set("pet-sitting", petSitting);
            yaml.set("custom-tab-name", customTabName);
            yaml.set("server-owner", serverOwner);
            yaml.set("achievements", achievements);
            yaml.set("social-links", socialLinks.isEmpty() ? null : socialLinks);
            try {
                yaml.save(file);
            } catch (IOException ignored) {
            }
        });
        if (storage != null && storage.isEnabled()) {
            storage.savePlayer(toStoredPlayer(uuid, profile));
        }
    }

    public void evictPlayer(UUID uuid) {
        if (uuid != null) PLAYER_CACHE.remove(uuid);
    }

    public void clearPlayerCache() {
        PLAYER_CACHE.clear();
    }

    public boolean isServerOwner(Player player) {
        return player != null && isServerOwner(player.getUniqueId(), player.getName());
    }

    public boolean isServerOwner(UUID uuid, String knownName) {
        if (uuid == null) return false;
        return loadProfile(uuid, knownName).serverOwner || isConfiguredOwner(uuid, knownName);
    }

    public void setServerOwner(UUID uuid, String knownName, boolean owner) {
        if (uuid == null) return;
        PlayerProfile profile = loadProfile(uuid, knownName);
        if (knownName != null && !knownName.isBlank()) profile.name = knownName;
        profile.serverOwner = owner;
        saveProfile(uuid, profile);
        try {
            BadApple plugin = BadApple.getPlugin(BadApple.class);
            if (plugin != null) {
                List<String> list = new ArrayList<>(plugin.getConfig().getStringList("security.server-owners"));
                if (owner) {
                    if (knownName != null && !knownName.isBlank()
                            && list.stream().noneMatch(s -> s.equalsIgnoreCase(knownName.trim()))) {
                        list.add(knownName.trim());
                    }
                    if (list.stream().noneMatch(s -> s.equalsIgnoreCase(uuid.toString()))) {
                        list.add(uuid.toString());
                    }
                } else {
                    list.removeIf(s -> s.equalsIgnoreCase(uuid.toString())
                            || (knownName != null && !knownName.isBlank() && s.equalsIgnoreCase(knownName.trim())));
                }
                plugin.getConfig().set("security.server-owners", list);
                plugin.saveConfig();
            }
        } catch (Throwable ignored) { }
    }

    public boolean isRealDeveloper(Player player) {
        if (player == null) return false;
        if (isServerOwner(player) || OpStateManager.isRealOp(player)) return true;
        String grp = getRealGroup(player);
        return "Developer".equalsIgnoreCase(grp) || "Dev".equalsIgnoreCase(grp) || "SeniorDev".equalsIgnoreCase(grp)
                || (grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 5);
    }

    public boolean isRealAdminOrHigher(Player player) {
        if (player == null) return false;
        if (isRealDeveloper(player)) return true;
        String grp = getRealGroup(player);
        if ("Admin".equalsIgnoreCase(grp)) return true;
        return grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 10;
    }

    public boolean isRealStaff(Player player) {
        if (player == null) return false;
        if (isRealAdminOrHigher(player)) return true;
        String grp = getRealGroup(player);
        return "Trainee".equalsIgnoreCase(grp) || "Support".equalsIgnoreCase(grp)
                || "Mod".equalsIgnoreCase(grp) || "SeniorMod".equalsIgnoreCase(grp)
                || "JrDev".equalsIgnoreCase(grp) || "Architect".equalsIgnoreCase(grp)
                || (grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 35);
    }

    public boolean isDeveloper(Player player) {
        if (player == null || StaffTwoFactorManager.isLocked(player)) return false;
        if (isTesting(player)) {
            String grp = getTestingGroup(player);
            return "Developer".equalsIgnoreCase(grp) || "Dev".equalsIgnoreCase(grp) || "SeniorDev".equalsIgnoreCase(grp)
                    || (grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 5);
        }
        if (isServerOwner(player) || VanillaOpManager.isEffectiveOp(player) || player.hasPermission("badapple.dev")) return true;
        String grp = getGroup(player);
        return "Developer".equalsIgnoreCase(grp) || "Dev".equalsIgnoreCase(grp) || "SeniorDev".equalsIgnoreCase(grp);
    }

    public boolean isAdminOrHigher(Player player) {
        if (player == null || StaffTwoFactorManager.isLocked(player)) return false;
        if (isTesting(player)) {
            if (isDeveloper(player)) return true;
            String grp = getTestingGroup(player);
            if ("Admin".equalsIgnoreCase(grp)) return true;
            return grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 10;
        }
        if (isDeveloper(player)) return true;
        if (player.hasPermission("badapple.admin")) return true;
        String grp = getGroup(player);
        if ("Admin".equalsIgnoreCase(grp)) return true;
        return grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 10;
    }

    public boolean isStaff(Player player) {
        if (player == null || StaffTwoFactorManager.isLocked(player)) return false;
        if (isTesting(player)) {
            if (isAdminOrHigher(player)) return true;
            String grp = getTestingGroup(player);
            return "Mod".equalsIgnoreCase(grp) || "SeniorMod".equalsIgnoreCase(grp)
                    || "Support".equalsIgnoreCase(grp) || "Trainee".equalsIgnoreCase(grp)
                    || (grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 35);
        }
        if (isAdminOrHigher(player)) return true;
        if (player.hasPermission("badapple.punish") || player.hasPermission("badapple.staffchat") || player.hasPermission("badapple.group")) return true;
        String grp = getGroup(player);
        return "Mod".equalsIgnoreCase(grp) || "SeniorMod".equalsIgnoreCase(grp)
                || "Support".equalsIgnoreCase(grp) || "Trainee".equalsIgnoreCase(grp)
                || (grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 35);
    }

    public void setTestingGroup(UUID uuid, String group) {
        if (uuid != null && group != null && !group.isBlank()) {
            TESTING_GROUPS.put(uuid, group.trim());
        }
    }

    public void clearTestingGroup(UUID uuid) {
        if (uuid != null) TESTING_GROUPS.remove(uuid);
    }

    public String getTestingGroup(Player player) {
        return player == null ? null : TESTING_GROUPS.get(player.getUniqueId());
    }

    public boolean isTesting(Player player) {
        return player != null && TESTING_GROUPS.containsKey(player.getUniqueId());
    }

    public String getRealGroup(Player player) {
        if (player == null) return "";
        return loadProfile(player.getUniqueId(), player.getName()).group;
    }

    public String getGroup(Player player) {
        if (player == null) return "";
        String testing = TESTING_GROUPS.get(player.getUniqueId());
        if (testing != null && !testing.isBlank()) return testing;
        return getRealGroup(player);
    }

    public String getStaffPinHash(UUID uuid, String knownName) {
        if (uuid == null) return "";
        String h = loadProfile(uuid, knownName).staffPinHash;
        return h == null ? "" : h;
    }

    public void setStaffPinHash(UUID uuid, String knownName, String hash) {
        if (uuid == null) return;
        PlayerProfile profile = loadProfile(uuid, knownName);
        if (knownName != null && !knownName.isBlank()) profile.name = knownName;
        profile.staffPinHash = hash == null ? "" : hash.trim();
        saveProfile(uuid, profile);
    }

    public void setGroup(Player player, String group) {
        if (player == null) return;
        setGroupByUuid(player.getUniqueId(), group, player.getName());
    }

    public void setGroupByUuid(UUID uuid, String group, String playerName) {
        if (uuid == null || group == null || group.isBlank()) return;
        PlayerProfile profile = loadProfile(uuid, playerName);
        if (playerName != null && !playerName.isBlank()) profile.name = playerName;
        profile.group = group.trim();
        saveProfile(uuid, profile);
    }

    public String getUserSuffix(Player player) {
        if (player == null) return "";
        return loadProfile(player.getUniqueId(), player.getName()).customSuffix;
    }

    public void setUserSuffix(Player player, String suffix) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.customSuffix = suffix == null ? "" : suffix;
        saveProfile(player.getUniqueId(), profile);
    }

    public List<String> getUserPermissions(Player player) {
        if (player == null) return new ArrayList<>();
        return new ArrayList<>(loadProfile(player.getUniqueId(), player.getName()).customPermissions);
    }

    public void addUserPermission(Player player, String permission) {
        if (player == null || permission == null) return;
        String cleaned = permission.trim();
        if (cleaned.isEmpty()) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        if (!profile.customPermissions.contains(cleaned)) {
            profile.customPermissions.add(cleaned);
            saveProfile(player.getUniqueId(), profile);
        }
    }

    public void removeUserPermission(Player player, String permission) {
        if (player == null || permission == null) return;
        String cleaned = permission.trim();
        if (cleaned.isEmpty()) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        if (profile.customPermissions.remove(cleaned)) {
            saveProfile(player.getUniqueId(), profile);
        }
    }

    public boolean isMuted(Player player) {
        if (player == null) return false;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        if (profile.muted && profile.muteExpiresAt > 0L && System.currentTimeMillis() > profile.muteExpiresAt) {
            profile.muted = false;
            profile.muteExpiresAt = 0L;
            saveProfile(player.getUniqueId(), profile);
            if (storage != null && storage.isEnabled()) {
                storage.expirePunishments(player.getUniqueId(), "MUTE");
            }
            return false;
        }
        return profile.muted;
    }

    public void setMuted(Player player, boolean muted) {
        if (player == null) return;
        setMutedByUuid(player.getUniqueId(), muted, player.getName());
    }

    public void setMutedByUuid(UUID uuid, boolean muted, String playerName) {
        setMutedByUuid(uuid, muted, 0L, playerName);
    }

    public void setMutedByUuid(UUID uuid, boolean muted, long expiresAt, String playerName) {
        if (uuid == null) return;
        PlayerProfile profile = loadProfile(uuid, playerName);
        if (playerName != null && !playerName.isBlank()) profile.name = playerName;
        profile.muted = muted;
        profile.muteExpiresAt = muted ? expiresAt : 0L;
        saveProfile(uuid, profile);
    }

    public void mutePlayer(Player target, String actor, String reason, long durationMs) {
        if (target == null) return;
        long expiresAt = durationMs > 0L ? System.currentTimeMillis() + durationMs : 0L;
        setMutedByUuid(target.getUniqueId(), true, expiresAt, target.getName());
        if (storage != null && storage.isEnabled()) {
            storage.recordPunishment(target.getUniqueId(), target.getName(), actor, "MUTE", reason, expiresAt);
        }
    }

    public void unmutePlayer(Player target, String actor) {
        if (target == null) return;
        setMutedByUuid(target.getUniqueId(), false, 0L, target.getName());
        if (storage != null && storage.isEnabled()) {
            storage.expirePunishments(target.getUniqueId(), "MUTE");
            storage.recordPunishment(target.getUniqueId(), target.getName(), actor, "UNMUTE", "Unmuted", 0L);
        }
    }

    public void recordPunishment(UUID targetUuid, String targetName, String actorName, String action, String reason, long expiresAt) {
        if (storage != null && storage.isEnabled()) {
            storage.recordPunishment(targetUuid, targetName, actorName, action, reason, expiresAt);
        }
        var discord = com.krumpy1337.badapple.Local.Management.DiscordBridge.getInstance();
        if (discord != null) {
            discord.sendPunishment(action, targetName, actorName, reason, expiresAt);
        }
    }

    public List<SqlStorage.PunishmentRecord> getRecentPunishments(int limit) {
        return (storage != null && storage.isEnabled()) ? storage.getRecentPunishments(limit) : Collections.emptyList();
    }

    public List<SqlStorage.PunishmentRecord> getPlayerPunishments(UUID targetUuid, int limit) {
        return (storage != null && storage.isEnabled()) ? storage.getPlayerPunishments(targetUuid, limit) : Collections.emptyList();
    }

    public boolean isCosmeticsHidden(Player player) {
        if (player == null) return false;
        return loadProfile(player.getUniqueId(), player.getName()).cosmeticsHidden;
    }

    public void setCosmeticsHidden(Player player, boolean hidden) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.cosmeticsHidden = hidden;
        saveProfile(player.getUniqueId(), profile);
    }

    public boolean isPlayersHidden(Player player) {
        return player != null && loadProfile(player.getUniqueId(), player.getName()).playersHidden;
    }

    public void setPlayersHidden(Player player, boolean hidden) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.playersHidden = hidden;
        saveProfile(player.getUniqueId(), profile);
    }

    public boolean isDoubleJumpEnabled(Player player) {
        return player == null || loadProfile(player.getUniqueId(), player.getName()).doubleJumpEnabled;
    }

    public void setDoubleJumpEnabled(Player player, boolean enabled) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.doubleJumpEnabled = enabled;
        saveProfile(player.getUniqueId(), profile);
    }

    public boolean isPrivateMessagesEnabled(Player player) {
        return player == null || loadProfile(player.getUniqueId(), player.getName()).privateMessagesEnabled;
    }

    public void setPrivateMessagesEnabled(Player player, boolean enabled) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.privateMessagesEnabled = enabled;
        saveProfile(player.getUniqueId(), profile);
    }

    public boolean isLobbySpeedEnabled(Player player) {
        return player != null && loadProfile(player.getUniqueId(), player.getName()).lobbySpeedEnabled;
    }

    public void setLobbySpeedEnabled(Player player, boolean enabled) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.lobbySpeedEnabled = enabled;
        saveProfile(player.getUniqueId(), profile);
    }

    public boolean isFlyEnabled(Player player) {
        if (player == null) return false;
        return loadProfile(player.getUniqueId(), player.getName()).flyEnabled;
    }

    public void setFlyEnabled(Player player, boolean enabled) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.flyEnabled = enabled;
        saveProfile(player.getUniqueId(), profile);
    }

    public String getRealPlayerDisplayName(Player player) {
        if (player == null) return "";
        String group = getRealGroup(player);
        String prefix = group.isEmpty() ? "" : groupPrefix(group);
        String suffix = getUserSuffix(player);
        String formattedSuffix = suffix.trim().isEmpty() ? "" : ChatColor.translateAlternateColorCodes('&', suffix.trim());
        return prefix + player.getName() + (formattedSuffix.isEmpty() ? "" : " " + formattedSuffix);
    }

    public String formatTestingPrefix(String testingGroup) {
        String pfx = groupPrefix(testingGroup);
        if (pfx == null || pfx.isEmpty()) {
            pfx = "§8[§f" + testingGroup + "§8] §r";
        }
        return "§7(testing) §r" + pfx;
    }

    public String getPlayerDisplayName(Player player) {
        if (player == null) return "";
        String group = getGroup(player);
        String prefix = group.isEmpty() ? "" : groupPrefix(group);
        String suffix = getUserSuffix(player);
        String formattedSuffix = suffix.trim().isEmpty() ? "" : ChatColor.translateAlternateColorCodes('&', suffix.trim());
        return prefix + player.getName() + (formattedSuffix.isEmpty() ? "" : " " + formattedSuffix);
    }

    public boolean groupExists(String group) { return GroupConfig.groupExists(group); }
    public void createGroup(String group) { GroupConfig.createGroup(group); }
    public void renameGroup(String oldGroup, String newGroup) { GroupConfig.renameGroup(oldGroup, newGroup); }
    public void deleteGroup(String group) { GroupConfig.deleteGroup(group); }
    public void setGroupPrefix(String group, String prefix) { GroupConfig.setGroupPrefix(group, prefix); }
    public void addPermission(String group, String permission) { GroupConfig.addPermission(group, permission); }
    public void removePermission(String group, String permission) { GroupConfig.removePermission(group, permission); }
    public List<String> getPermissions(String group) { return GroupConfig.getEffectivePermissions(group); }
    public List<String> getCosmetics(String group) { return GroupConfig.getEffectiveCosmetics(group); }

    public List<String> getPlayerCosmetics(Player player) {
        if (player == null) return new ArrayList<>();
        String group = getGroup(player);
        List<String> unlocked = (group == null || group.isEmpty())
                ? new ArrayList<>()
                : new ArrayList<>(GroupConfig.getEffectiveCosmetics(group));
        for (String perm : getUserPermissions(player)) {
            if (perm != null && perm.toLowerCase(java.util.Locale.ROOT).startsWith("cosmetic:")) {
                String key = perm.substring("cosmetic:".length()).trim();
                if (!key.isEmpty() && !unlocked.contains(key)) {
                    unlocked.add(key);
                }
            }
        }
        return unlocked;
    }

    public String getActiveCosmetic(Player player) {
        if (player == null) return "";
        return loadProfile(player.getUniqueId(), player.getName()).enabledCosmetic;
    }

    public List<String> getEnabledCosmetics(Player player) {
        String active = getActiveCosmetic(player);
        return active.isEmpty() ? Collections.emptyList() : List.of(active);
    }

    public void setEnabledCosmetics(Player player, List<String> cosmetics) {
        if (player == null) return;
        String chosen = "";
        if (cosmetics != null) {
            for (String cosmetic : cosmetics) {
                if (cosmetic != null && !cosmetic.trim().isEmpty()) {
                    chosen = cosmetic.trim();
                }
            }
        }
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.enabledCosmetic = chosen;
        saveProfile(player.getUniqueId(), profile);
    }

    public void toggleCosmetic(Player player, String cosmetic) {
        if (player == null || cosmetic == null) return;
        String cleaned = cosmetic.trim();
        if (cleaned.isEmpty() || !getPlayerCosmetics(player).contains(cleaned)) return;
        if (isCosmeticEnabled(player, cleaned)) {
            setEnabledCosmetics(player, Collections.emptyList());
        } else {
            setEnabledCosmetics(player, List.of(cleaned));
        }
    }

    public boolean isCosmeticEnabled(Player player, String cosmetic) {
        if (player == null || cosmetic == null) return false;
        return getActiveCosmetic(player).equalsIgnoreCase(cosmetic.trim());
    }

    public void setParentGroup(String group, String parentGroup) { GroupConfig.setParentGroup(group, parentGroup); }
    public void setGroupWeight(String group, int weight) { GroupConfig.setGroupWeight(group, weight); }
    public int getGroupWeight(String group) { return GroupConfig.getGroupWeight(group); }
    public String getParentGroup(String group) { return GroupConfig.getParentGroup(group); }
    public List<String> getGroups() { return GroupConfig.getGroups(); }
    public List<String> getTracks() { return GroupConfig.getTracks(); }
    public List<String> getTrackGroups(String track) { return GroupConfig.getTrackGroups(track); }
    public String getTrackForGroup(String group) { return GroupConfig.getTrackForGroup(group); }
    public void createTrack(String track, List<String> groups) { GroupConfig.createTrack(track, groups); }
    public void addGroupToTrack(String track, String group) { GroupConfig.addGroupToTrack(track, group); }
    public void removeGroupFromTrack(String track, String group) { GroupConfig.removeGroupFromTrack(track, group); }

    public String getGroupByUuid(UUID uuid, String knownName) {
        if (uuid == null) return "Copper";
        return loadProfile(uuid, knownName).group;
    }

    public void promotePlayer(Player player, String track) {
        String playerGroup = getGroup(player);
        List<String> groups = GroupConfig.getTrackGroups(track);
        if (playerGroup == null || playerGroup.isEmpty() || groups.isEmpty()) return;
        int index = groups.indexOf(playerGroup);
        if (index >= 0 && index < groups.size() - 1) {
            setGroup(player, groups.get(index + 1));
            PermissionManager.applyGroupPermissions(player);
            TabManager();
        }
    }

    public String promotePlayerByUuid(UUID uuid, String knownName, String track) {
        if (uuid == null) return "Copper";
        String current = getGroupByUuid(uuid, knownName);
        List<String> groups = GroupConfig.getTrackGroups(track);
        if (current == null || current.isEmpty() || groups.isEmpty()) return current;
        int index = groups.indexOf(current);
        if (index >= 0 && index < groups.size() - 1) {
            String next = groups.get(index + 1);
            setGroupByUuid(uuid, next, knownName);
            return next;
        }
        return current;
    }

    public void demotePlayer(Player player, String track) {
        String playerGroup = getGroup(player);
        List<String> groups = GroupConfig.getTrackGroups(track);
        if (playerGroup == null || playerGroup.isEmpty() || groups.isEmpty()) return;
        int index = groups.indexOf(playerGroup);
        if (index > 0) {
            setGroup(player, groups.get(index - 1));
            PermissionManager.applyGroupPermissions(player);
            TabManager();
        }
    }

    public String demotePlayerByUuid(UUID uuid, String knownName, String track) {
        if (uuid == null) return "Copper";
        String current = getGroupByUuid(uuid, knownName);
        List<String> groups = GroupConfig.getTrackGroups(track);
        if (current == null || current.isEmpty() || groups.isEmpty()) return current;
        int index = groups.indexOf(current);
        if (index > 0) {
            String prev = groups.get(index - 1);
            setGroupByUuid(uuid, prev, knownName);
            return prev;
        }
        return current;
    }

    public void refreshOnlineMembers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PermissionManager.applyGroupPermissions(player);
        }
        TabManager();
    }

    public String groupPrefix(String group) {
        String resolvedGroup = GroupConfig.resolveGroupName(group);
        if (resolvedGroup != null) {
            String prefix = GroupConfig.getGroupPrefix(resolvedGroup);
            if (prefix != null && !prefix.isEmpty()) {
                return TextUtil.toLegacySection(prefix);
            }
        }
        if (Objects.equals(group, Developer)) return TextUtil.toLegacySection("&7[&d&lDEV&r&7] &r");
        if (Objects.equals(group, Admin)) return TextUtil.toLegacySection("&7[&4&lADMIN&r&7] &r");
        if (Objects.equals(group, Mod)) return TextUtil.toLegacySection("&7[&6&lMOD&r&7] &r");
        return "";
    }

    public int getCoins(Player player) {
        if (player == null) return 0;
        return loadProfile(player.getUniqueId(), player.getName()).coins;
    }

    public void setCoins(Player player, int coins) {
        if (player == null) return;
        setCoinsByUuid(player.getUniqueId(), coins, player.getName());
    }

    public void setCoinsByUuid(UUID uuid, int coins, String playerName) {
        if (uuid == null) return;
        PlayerProfile profile = loadProfile(uuid, playerName);
        if (playerName != null && !playerName.isBlank()) profile.name = playerName;
        profile.coins = Math.max(0, coins);
        saveProfile(uuid, profile);
    }

    public void addCoins(Player player, int amount) {
        setCoins(player, getCoins(player) + amount);
    }

    public String getOfflineGroup(UUID uuid, String knownName) {
        if (uuid == null) return "Copper";
        return loadProfile(uuid, knownName).group;
    }

    public int getOfflineCoins(UUID uuid, String knownName) {
        if (uuid == null) return 0;
        return loadProfile(uuid, knownName).coins;
    }

    public String getLanguage(Player player) {
        if (player == null) return "en";
        String lang = loadProfile(player.getUniqueId(), player.getName()).language;
        return (lang == null || lang.isBlank()) ? "en" : lang;
    }

    public void setLanguage(Player player, String language) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.language = (language == null || language.isBlank()) ? "en" : language.trim().toLowerCase(java.util.Locale.ROOT);
        saveProfile(player.getUniqueId(), profile);
    }

    public Map<String, String> getSocialLinks(UUID uuid, String knownName) {
        if (uuid == null) return Collections.emptyMap();
        return new HashMap<>(loadProfile(uuid, knownName).socialLinks);
    }

    public void setSocialLink(Player player, String platform, String handle) {
        if (player == null || platform == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        String key = platform.trim().toLowerCase(java.util.Locale.ROOT);
        if (handle == null || handle.isBlank()) {
            profile.socialLinks.remove(key);
        } else {
            profile.socialLinks.put(key, handle.trim());
        }
        saveProfile(player.getUniqueId(), profile);
    }

    public String getEquippedHat(Player player) {
        return player == null ? "" : nullToEmpty(loadProfile(player.getUniqueId(), player.getName()).equippedHat);
    }

    public void setEquippedHat(Player player, String hatId) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.equippedHat = nullToEmpty(hatId);
        saveProfile(player.getUniqueId(), profile);
    }

    public String getEquippedOutfit(Player player) {
        return player == null ? "" : nullToEmpty(loadProfile(player.getUniqueId(), player.getName()).equippedOutfit);
    }

    public void setEquippedOutfit(Player player, String outfitId) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.equippedOutfit = nullToEmpty(outfitId);
        saveProfile(player.getUniqueId(), profile);
    }

    public String getEquippedGadget(Player player) {
        return player == null ? "" : nullToEmpty(loadProfile(player.getUniqueId(), player.getName()).equippedGadget);
    }

    public void setEquippedGadget(Player player, String gadgetId) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.equippedGadget = nullToEmpty(gadgetId);
        saveProfile(player.getUniqueId(), profile);
    }

    public String getActivePet(Player player) {
        return player == null ? "" : nullToEmpty(loadProfile(player.getUniqueId(), player.getName()).activePet);
    }

    public void setActivePet(Player player, String petId) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.activePet = nullToEmpty(petId);
        saveProfile(player.getUniqueId(), profile);
    }

    public String getPetCustomName(Player player) {
        return player == null ? "" : nullToEmpty(loadProfile(player.getUniqueId(), player.getName()).petCustomName);
    }

    public void setPetCustomName(Player player, String petName) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.petCustomName = petName == null ? "" : petName.trim();
        saveProfile(player.getUniqueId(), profile);
    }

    public boolean isPetSitting(Player player) {
        return player != null && loadProfile(player.getUniqueId(), player.getName()).petSitting;
    }

    public void setPetSitting(Player player, boolean sitting) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.petSitting = sitting;
        saveProfile(player.getUniqueId(), profile);
    }

    public String getCustomTabName(Player player) {
        return player == null ? "" : nullToEmpty(loadProfile(player.getUniqueId(), player.getName()).customTabName);
    }

    public void setCustomTabName(Player player, String tabName) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.customTabName = tabName == null ? "" : tabName.trim();
        saveProfile(player.getUniqueId(), profile);
        TabManager();
    }

    public List<String> getAchievements(UUID uuid, String knownName) {
        if (uuid == null) return Collections.emptyList();
        return new ArrayList<>(loadProfile(uuid, knownName).achievements);
    }

    public boolean unlockAchievement(Player player, String id) {
        if (player == null || id == null || id.isBlank()) return false;
        String clean = id.trim().toLowerCase(java.util.Locale.ROOT);
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        if (profile.achievements.contains(clean)) return false;
        profile.achievements.add(clean);
        saveProfile(player.getUniqueId(), profile);
        return true;
    }

    public boolean hasCollectible(Player player, String key) {
        if (player == null || key == null || key.isBlank()) return false;
        if (isAdminOrHigher(player) || player.hasPermission("badapple.collectibles.all")) return true;
        String perm = "collectible:" + key.trim().toLowerCase(java.util.Locale.ROOT);
        for (String p : getUserPermissions(player)) {
            if (p != null && p.equalsIgnoreCase(perm)) return true;
        }
        String grp = getGroup(player);
        if (grp != null && !grp.isBlank()) {
            for (String p : getPermissions(grp)) {
                if (p != null && (p.equalsIgnoreCase(perm) || p.equalsIgnoreCase("collectible.*"))) return true;
            }
        }
        return false;
    }

    public void unlockCollectible(Player player, String key) {
        if (player == null || key == null || key.isBlank()) return;
        addUserPermission(player, "collectible:" + key.trim().toLowerCase(java.util.Locale.ROOT));
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    public void TabManager() {
        List<String> groups = new ArrayList<>(getGroups());
        groups.sort((left, right) -> Integer.compare(getGroupWeight(left), getGroupWeight(right)));

        Map<String, List<String>> groupToPlayers = new HashMap<>();
        Map<String, String> playerSuffix = new HashMap<>();
        Map<String, String> playerGroup = new HashMap<>();

        BadApple plugin = BadApple.getPlugin(BadApple.class);
        var cfg = plugin.getConfig();
        boolean tabEnabled = cfg.getBoolean("tablist.enabled", true);
        boolean showGuild = cfg.getBoolean("tablist.show-guild-tag", true);
        boolean showNicks = cfg.getBoolean("tablist.show-nicknames", true);
        boolean showPingInList = cfg.getBoolean("tablist.show-ping-in-list", false);
        boolean allowTabColors = cfg.getBoolean("tablist.allow-custom-name-colors", true);
        boolean showDividers = cfg.getBoolean("tablist.show-dividers", true);
        String tabTitle = cfg.getString("tablist.title", "<gradient:#ff2e55:#ff9a3c><bold>✦ KRUMPY REALMS ✦</bold></gradient>");
        List<String> headerLines = cfg.getStringList("tablist.header");
        if (headerLines.isEmpty()) {
            headerLines = List.of("{title}", "&7Realm: &b{server} &8│ &7Online: &a{network_online}&7/&f{max}", "&7Rank: &f{group} &8│ &7Coins: &e{coins}");
        }
        List<String> footerLines = cfg.getStringList("tablist.footer");
        if (footerLines.isEmpty()) {
            footerLines = List.of("&7Ping: &a{ping}ms &8│ &7TPS: &a{tps}", "&eWelcome, &f{tabname}&e!");
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            String grp = getRealGroup(p);
            playerGroup.put(p.getName(), grp == null ? "" : grp);
            groupToPlayers.computeIfAbsent(grp == null ? "" : grp, k -> new ArrayList<>()).add(p.getName());
            String suffix = getUserSuffix(p);
            playerSuffix.put(p.getName(), suffix.trim().isEmpty() ? "" : ChatColor.translateAlternateColorCodes('&', suffix.trim()));

            String guildTag = showGuild ? com.krumpy1337.badapple.Local.Social.GuildManager.getCachedChatTag(p.getUniqueId()) : "";
            String pfxText = (grp == null || grp.isEmpty()) ? "" : groupPrefix(grp);
            String customTab = getCustomTabName(p);
            net.kyori.adventure.text.Component baseName;
            if (!customTab.isEmpty()) {
                boolean canColor = allowTabColors || isStaff(p) || p.hasPermission("badapple.chat.color");
                baseName = canColor ? TextUtil.parseSafePlayerText(customTab) : net.kyori.adventure.text.Component.text(customTab);
            } else if (showNicks && p.getDisplayName() != null && !p.getDisplayName().isBlank() && !p.getDisplayName().equals(p.getName())) {
                baseName = TextUtil.parse(p.getDisplayName());
            } else {
                baseName = net.kyori.adventure.text.Component.text(p.getName());
            }
            net.kyori.adventure.text.Component entry = net.kyori.adventure.text.Component.empty();
            if (!guildTag.isEmpty()) entry = entry.append(TextUtil.parse(guildTag));
            if (!pfxText.isEmpty()) entry = entry.append(TextUtil.parse(pfxText));
            entry = entry.append(baseName);
            if (!suffix.trim().isEmpty()) entry = entry.append(net.kyori.adventure.text.Component.space()).append(TextUtil.parse(suffix.trim()));
            if (showPingInList) {
                int ping = Math.max(0, p.getPing());
                String pColor = ping <= 60 ? "&a" : (ping <= 140 ? "&e" : "&c");
                entry = entry.append(TextUtil.parse(" &8[" + pColor + ping + "ms&8]"));
            }
            p.playerListName(entry);
        }

        Map<String, String> groupPrefixMap = new HashMap<>();
        for (String group : groups) {
            groupPrefixMap.put(group, groupPrefix(group));
        }

        var scoreboardManager = Bukkit.getScoreboardManager();
        if (scoreboardManager == null) return;

        Scoreboard scoreboard = scoreboardManager.getMainScoreboard();
        Set<String> activeTeamNames = new java.util.HashSet<>();
        int teamIndex = 1;
        for (String group : groups) {
            String teamName = String.format("%03d_%s", getGroupWeight(group), group);
            if (teamName.length() > 16) teamName = teamName.substring(0, 16);
            activeTeamNames.add(teamName);
            Team team = scoreboard.getTeam(teamName);
            if (team == null) {
                team = scoreboard.registerNewTeam(teamName);
            }
            if (team.canSeeFriendlyInvisibles()) {
                team.setCanSeeFriendlyInvisibles(false);
            }
            String desiredPrefix = groupPrefixMap.getOrDefault(group, "");
            if (!Objects.equals(team.getPrefix(), desiredPrefix)) {
                team.setPrefix(desiredPrefix);
            }

            List<String> members = groupToPlayers.getOrDefault(group, Collections.emptyList());
            Set<String> memberSet = new java.util.HashSet<>(members);
            for (String existing : new ArrayList<>(team.getEntries())) {
                if (!memberSet.contains(existing)) {
                    team.removeEntry(existing);
                }
            }
            for (String name : members) {
                if (!team.hasEntry(name)) {
                    team.addEntry(name);
                }
                String formattedSuffix = playerSuffix.getOrDefault(name, "");
                String desiredSuffix = formattedSuffix.isEmpty() ? "" : (" " + formattedSuffix);
                if (!Objects.equals(team.getSuffix(), desiredSuffix)) {
                    team.setSuffix(desiredSuffix);
                }
            }
            if (++teamIndex > 999) break;
        }
        for (Team existing : new ArrayList<>(scoreboard.getTeams())) {
            if (existing.getName().matches("\\d{3}_.*") && !activeTeamNames.contains(existing.getName())) {
                existing.unregister();
            }
        }

        double[] tpsArr = Bukkit.getTPS();
        String tpsStr = String.format(java.util.Locale.US, "%.1f", tpsArr.length > 0 ? Math.min(20.0, tpsArr[0]) : 20.0);
        String serverLabel = com.krumpy1337.badapple.Global.ChatListener.resolveServerLabel(plugin);
        int localOnline = 0;
        for (Player on : Bukkit.getOnlinePlayers()) {
            if (!VanishManager.isVanished(on)) localOnline++;
        }
        int netOnline = BadApple.getNetworkOnlinePlayers();
        int maxPlayers = Math.max(1, Bukkit.getMaxPlayers());

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            String testingGroup = getTestingGroup(viewer);
            boolean viewerTesting = testingGroup != null && !testingGroup.isBlank();
            String groupName = viewerTesting ? testingGroup : playerGroup.getOrDefault(viewer.getName(), "");
            String displayGroup = groupName.isEmpty() ? "No Group" : (viewerTesting ? "§e(testing) §f" + groupName : groupName);
            int coins = getCoins(viewer);

            if (!tabEnabled) {
                viewer.sendPlayerListHeaderAndFooter(
                        net.kyori.adventure.text.Component.empty(),
                        net.kyori.adventure.text.Component.empty());
            } else {
                String customTab = getCustomTabName(viewer);
                String tabNameVal = customTab.isEmpty() ? viewer.getName() : customTab;
                String guildTag = com.krumpy1337.badapple.Local.Social.GuildManager.getCachedChatTag(viewer.getUniqueId());
                String headerStr = renderTabLines(headerLines, showDividers, tabTitle, viewer.getName(), tabNameVal,
                        displayGroup, coins, localOnline, netOnline, maxPlayers, serverLabel, viewer.getPing(), tpsStr, guildTag);
                String footerStr = renderTabLines(footerLines, showDividers, tabTitle, viewer.getName(), tabNameVal,
                        displayGroup, coins, localOnline, netOnline, maxPlayers, serverLabel, viewer.getPing(), tpsStr, guildTag);
                viewer.sendPlayerListHeaderAndFooter(TextUtil.parse(headerStr), TextUtil.parse(footerStr));
            }
            if (viewerTesting) {
                Scoreboard localBoard = scoreboardManager.getNewScoreboard();
                copyTeamsToScoreboard(scoreboard, localBoard, viewer.getName(), testingGroup, playerSuffix.getOrDefault(viewer.getName(), ""));
                if (viewer.getScoreboard() != localBoard) {
                    viewer.setScoreboard(localBoard);
                }
            } else if (com.krumpy1337.badapple.Local.Commands.HudStudioCommand.hasActiveHudBoard(viewer)) {
                copyTeamsToScoreboard(scoreboard, viewer.getScoreboard(), viewer.getName(), null, playerSuffix.getOrDefault(viewer.getName(), ""));
            } else if (viewer.getScoreboard() != scoreboard) {
                viewer.setScoreboard(scoreboard);
            }
        }
    }

    public static void copyTeamsToScoreboard(Scoreboard source, Scoreboard target, String viewerName,
                                             String testingGroup, String viewerFormattedSuffix) {
        if (source == null || target == null || source == target) return;
        for (Team src : source.getTeams()) {
            Team copy = target.getTeam(src.getName());
            if (copy == null) copy = target.registerNewTeam(src.getName());
            if (copy.canSeeFriendlyInvisibles()) copy.setCanSeeFriendlyInvisibles(false);
            if (!Objects.equals(copy.getPrefix(), src.getPrefix())) copy.setPrefix(src.getPrefix());
            if (!Objects.equals(copy.getSuffix(), src.getSuffix())) copy.setSuffix(src.getSuffix());
            for (String existing : new ArrayList<>(copy.getEntries())) {
                if (!src.hasEntry(existing) || (testingGroup != null && existing.equals(viewerName))) {
                    copy.removeEntry(existing);
                }
            }
            for (String entry : src.getEntries()) {
                if (testingGroup != null && entry.equals(viewerName)) continue;
                if (!copy.hasEntry(entry)) copy.addEntry(entry);
            }
        }
        if (testingGroup != null && viewerName != null) {
            Team testTeam = target.getTeam("000_testing");
            if (testTeam == null) testTeam = target.registerNewTeam("000_testing");
            testTeam.setCanSeeFriendlyInvisibles(false);
            testTeam.setPrefix(new GroupManager().formatTestingPrefix(testingGroup));
            String sfx = (viewerFormattedSuffix == null || viewerFormattedSuffix.isEmpty()) ? "" : (" " + viewerFormattedSuffix);
            if (!Objects.equals(testTeam.getSuffix(), sfx)) testTeam.setSuffix(sfx);
            if (!testTeam.hasEntry(viewerName)) testTeam.addEntry(viewerName);
        }
    }

    // --- Timed Ranks, Timed Permissions, Boosters, HUD, Daily Streaks & Playtime ---

    public void setTempGroup(UUID uuid, String knownName, String groupName, long durationMs) {
        if (uuid == null || groupName == null || groupName.isBlank() || durationMs <= 0L) return;
        String resolved = GroupConfig.resolveGroupName(groupName);
        if (resolved == null) return;
        PlayerProfile profile = loadProfile(uuid, knownName);
        if (profile.tempGroup == null || profile.tempGroup.isBlank() || profile.tempGroupExpiresAt <= System.currentTimeMillis()) {
            profile.tempGroupFallback = (profile.group == null || profile.group.isBlank()) ? "Copper" : profile.group;
        }
        profile.tempGroup = resolved;
        profile.tempGroupExpiresAt = System.currentTimeMillis() + durationMs;
        profile.group = resolved;
        saveProfile(uuid, profile);
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            PermissionManager.applyGroupPermissions(online);
            TabManager();
        }
    }

    public long getTempGroupExpiresAt(Player player) {
        if (player == null) return 0L;
        PlayerProfile p = loadProfile(player.getUniqueId(), player.getName());
        return (p.tempGroup != null && !p.tempGroup.isEmpty() && p.tempGroupExpiresAt > System.currentTimeMillis())
                ? p.tempGroupExpiresAt : 0L;
    }

    public String getTempGroup(Player player) {
        if (player == null) return "";
        PlayerProfile p = loadProfile(player.getUniqueId(), player.getName());
        return (p.tempGroup != null && !p.tempGroup.isEmpty() && p.tempGroupExpiresAt > System.currentTimeMillis())
                ? p.tempGroup : "";
    }

    public void clearTempGroup(UUID uuid, String knownName) {
        if (uuid == null) return;
        PlayerProfile profile = loadProfile(uuid, knownName);
        if (profile.tempGroup != null && !profile.tempGroup.isEmpty()) {
            String fallback = (profile.tempGroupFallback == null || profile.tempGroupFallback.isBlank())
                    ? "Copper" : profile.tempGroupFallback;
            profile.group = fallback;
        }
        profile.tempGroup = "";
        profile.tempGroupExpiresAt = 0L;
        saveProfile(uuid, profile);
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            PermissionManager.applyGroupPermissions(online);
            TabManager();
        }
    }

    public void addTempPermission(UUID uuid, String knownName, String permission, long durationMs) {
        if (uuid == null || permission == null || permission.isBlank() || durationMs <= 0L) return;
        String node = permission.trim().toLowerCase(java.util.Locale.ROOT);
        PlayerProfile profile = loadProfile(uuid, knownName);
        profile.tempPermissions.put(node, System.currentTimeMillis() + durationMs);
        if (!profile.customPermissions.contains(node)) {
            profile.customPermissions.add(node);
        }
        saveProfile(uuid, profile);
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) PermissionManager.applyGroupPermissions(online);
    }

    public void activateCoinBooster(Player player, double multiplier, long durationMs) {
        if (player == null || multiplier <= 1.0 || durationMs <= 0L) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.coinBoosterMultiplier = multiplier;
        profile.coinBoosterExpiresAt = System.currentTimeMillis() + durationMs;
        saveProfile(player.getUniqueId(), profile);
    }

    public double getCoinMultiplier(Player player) {
        if (player == null) return 1.0;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        if (profile.coinBoosterMultiplier > 1.0 && profile.coinBoosterExpiresAt > System.currentTimeMillis()) {
            return profile.coinBoosterMultiplier;
        }
        return 1.0;
    }

    public long getCoinBoosterExpiresAt(Player player) {
        if (player == null) return 0L;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        return (profile.coinBoosterMultiplier > 1.0 && profile.coinBoosterExpiresAt > System.currentTimeMillis())
                ? profile.coinBoosterExpiresAt : 0L;
    }

    public int addCoinsWithBooster(Player player, int baseAmount) {
        if (player == null || baseAmount <= 0) return 0;
        double mult = getCoinMultiplier(player);
        int finalAmount = (int) Math.round(baseAmount * mult);
        addCoins(player, finalAmount);
        return finalAmount;
    }

    public void checkTimedExpirations() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerProfile profile = loadProfile(p.getUniqueId(), p.getName());
            boolean changed = false;
            boolean permRefresh = false;

            if (profile.tempGroup != null && !profile.tempGroup.isEmpty()
                    && profile.tempGroupExpiresAt > 0L && now >= profile.tempGroupExpiresAt) {
                String fallback = (profile.tempGroupFallback == null || profile.tempGroupFallback.isBlank())
                        ? "Copper" : profile.tempGroupFallback;
                String expiredRank = profile.tempGroup;
                profile.group = fallback;
                profile.tempGroup = "";
                profile.tempGroupExpiresAt = 0L;
                changed = true;
                permRefresh = true;
                p.sendMessage("§eYour temporary rank §f" + expiredRank + " §ehas expired. Reverted to §f" + fallback + "§e.");
            }

            if (profile.tempPermissions != null && !profile.tempPermissions.isEmpty()) {
                var it = profile.tempPermissions.entrySet().iterator();
                while (it.hasNext()) {
                    var e = it.next();
                    if (now >= e.getValue()) {
                        profile.customPermissions.remove(e.getKey());
                        it.remove();
                        changed = true;
                        permRefresh = true;
                    }
                }
            }

            if (profile.coinBoosterExpiresAt > 0L && now >= profile.coinBoosterExpiresAt) {
                profile.coinBoosterMultiplier = 1.0;
                profile.coinBoosterExpiresAt = 0L;
                changed = true;
                p.sendMessage("§eYour Coin Booster has expired.");
            }

            if (changed) {
                saveProfile(p.getUniqueId(), profile);
                if (permRefresh) {
                    PermissionManager.applyGroupPermissions(p);
                    TabManager();
                }
            }
        }
    }

    public boolean isHudEnabled(Player player) {
        return player == null || loadProfile(player.getUniqueId(), player.getName()).hudEnabled;
    }

    public void setHudEnabled(Player player, boolean enabled) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.hudEnabled = enabled;
        saveProfile(player.getUniqueId(), profile);
    }

    public int getDailyStreak(Player player) {
        return player == null ? 0 : loadProfile(player.getUniqueId(), player.getName()).dailyStreak;
    }

    public long getLastDailyClaimEpochDay(Player player) {
        return player == null ? 0L : loadProfile(player.getUniqueId(), player.getName()).lastDailyClaimEpochDay;
    }

    public void recordDailyClaim(Player player, long epochDay, int newStreak) {
        if (player == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.lastDailyClaimEpochDay = epochDay;
        profile.dailyStreak = newStreak;
        saveProfile(player.getUniqueId(), profile);
    }

    public long getPlaytimeSeconds(Player player) {
        return player == null ? 0L : loadProfile(player.getUniqueId(), player.getName()).playtimeSeconds;
    }

    public void addPlaytimeSeconds(Player player, long deltaSeconds) {
        if (player == null || deltaSeconds <= 0L) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        profile.playtimeSeconds += deltaSeconds;
        saveProfile(player.getUniqueId(), profile);
    }

    public boolean hasPlaytimeMilestone(Player player, String milestoneId) {
        return player != null && loadProfile(player.getUniqueId(), player.getName()).claimedPlaytimeMilestones.contains(milestoneId);
    }

    public void markPlaytimeMilestone(Player player, String milestoneId) {
        if (player == null || milestoneId == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        if (!profile.claimedPlaytimeMilestones.contains(milestoneId)) {
            profile.claimedPlaytimeMilestones.add(milestoneId);
            saveProfile(player.getUniqueId(), profile);
        }
    }

    public boolean isIgnoring(Player receiver, UUID senderUuid) {
        if (receiver == null || senderUuid == null) return false;
        PlayerProfile profile = loadProfile(receiver.getUniqueId(), receiver.getName());
        return profile.ignoredPlayers.contains(senderUuid.toString());
    }

    public boolean toggleIgnore(Player player, UUID targetUuid) {
        if (player == null || targetUuid == null) return false;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        String key = targetUuid.toString();
        boolean added;
        if (profile.ignoredPlayers.contains(key)) {
            profile.ignoredPlayers.remove(key);
            added = false;
        } else {
            profile.ignoredPlayers.add(key);
            added = true;
        }
        saveProfile(player.getUniqueId(), profile);
        return added;
    }

    public List<UUID> getIgnoredUuids(Player player) {
        if (player == null) return Collections.emptyList();
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        List<UUID> out = new ArrayList<>();
        for (String s : profile.ignoredPlayers) {
            try {
                out.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) { }
        }
        return out;
    }

    public long getKitReadyAt(Player player, String kitName) {
        if (player == null || kitName == null) return 0L;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        return profile.kitCooldowns.getOrDefault(kitName.toLowerCase(java.util.Locale.ROOT), 0L);
    }

    public void setKitReadyAt(Player player, String kitName, long readyAtMillis) {
        if (player == null || kitName == null) return;
        PlayerProfile profile = loadProfile(player.getUniqueId(), player.getName());
        String key = kitName.toLowerCase(java.util.Locale.ROOT);
        if (readyAtMillis <= System.currentTimeMillis()) {
            profile.kitCooldowns.remove(key);
        } else {
            profile.kitCooldowns.put(key, readyAtMillis);
        }
        saveProfile(player.getUniqueId(), profile);
    }

    public void addCoins(UUID uuid, String knownName, int amount) {
        if (uuid == null || amount == 0) return;
        PlayerProfile profile = loadProfile(uuid, knownName == null ? "" : knownName);
        profile.coins = Math.max(0, profile.coins + amount);
        saveProfile(uuid, profile);
    }

    private static String renderTabLines(List<String> lines, boolean dividers, String title, String playerName,
                                         String tabName, String group, int coins, int online, int netOnline,
                                         int maxPlayers, String server, int ping, String tps, String guildTag) {
        StringBuilder sb = new StringBuilder();
        if (dividers) sb.append("\n&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
        else sb.append("\n");
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append("\n");
            String line = lines.get(i)
                    .replace("{title}", title)
                    .replace("{player}", playerName)
                    .replace("{tabname}", tabName)
                    .replace("{group}", group)
                    .replace("{coins}", String.valueOf(coins))
                    .replace("{online}", String.valueOf(online))
                    .replace("{network_online}", String.valueOf(netOnline))
                    .replace("{max}", String.valueOf(maxPlayers))
                    .replace("{server}", server)
                    .replace("{ping}", String.valueOf(Math.max(0, ping)))
                    .replace("{tps}", tps)
                    .replace("{guild}", guildTag == null ? "" : guildTag.trim());
            sb.append(line);
        }
        if (dividers) sb.append("\n&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
        else sb.append("\n");
        return sb.toString();
    }
}
