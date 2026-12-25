package com.krumpy1337.badapple.Local.Permissions;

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
                if (storage != null && storage.isEnabled()) {
                    storage.savePlayer(toStoredPlayer(id, profile));
                }
            }
            return profile;
        });
    }

    private static String encodePreferencesJson(PlayerProfile profile) {
        JsonObject obj = new JsonObject();
        obj.addProperty("cosmeticsHidden", profile.cosmeticsHidden);
        obj.addProperty("playersHidden", profile.playersHidden);
        obj.addProperty("doubleJumpEnabled", profile.doubleJumpEnabled);
        obj.addProperty("privateMessagesEnabled", profile.privateMessagesEnabled);
        obj.addProperty("lobbySpeedEnabled", profile.lobbySpeedEnabled);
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

    public boolean isDeveloper(Player player) {
        if (player == null) return false;
        if (player.isOp() || player.hasPermission("badapple.dev")) return true;
        String grp = getGroup(player);
        return "Developer".equalsIgnoreCase(grp) || "Dev".equalsIgnoreCase(grp);
    }

    public boolean isAdminOrHigher(Player player) {
        if (player == null) return false;
        if (isDeveloper(player)) return true;
        String grp = getGroup(player);
        if ("Admin".equalsIgnoreCase(grp)) return true;
        return grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 10;
    }

    public boolean isStaff(Player player) {
        if (player == null) return false;
        if (isAdminOrHigher(player)) return true;
        if (player.hasPermission("badapple.punish") || player.hasPermission("badapple.group")) return true;
        String grp = getGroup(player);
        return "Mod".equalsIgnoreCase(grp) || (grp != null && !grp.isEmpty() && getGroupWeight(grp) <= 20);
    }

    public String getGroup(Player player) {
        if (player == null) return "";
        return loadProfile(player.getUniqueId(), player.getName()).group;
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

    public void TabManager() {
        List<String> groups = new ArrayList<>(getGroups());
        groups.sort((left, right) -> Integer.compare(getGroupWeight(left), getGroupWeight(right)));

        Map<String, List<String>> groupToPlayers = new HashMap<>();
        Map<String, String> playerSuffix = new HashMap<>();
        Map<String, String> playerGroup = new HashMap<>();

        for (Player p : Bukkit.getOnlinePlayers()) {
            String grp = getGroup(p);
            playerGroup.put(p.getName(), grp == null ? "" : grp);
            groupToPlayers.computeIfAbsent(grp == null ? "" : grp, k -> new ArrayList<>()).add(p.getName());
            String suffix = getUserSuffix(p);
            playerSuffix.put(p.getName(), suffix.trim().isEmpty() ? "" : ChatColor.translateAlternateColorCodes('&', suffix.trim()));
            p.setPlayerListName(getPlayerDisplayName(p));
        }

        Map<String, String> groupPrefixMap = new HashMap<>();
        for (String group : groups) {
            groupPrefixMap.put(group, groupPrefix(group));
        }

        var scoreboardManager = Bukkit.getScoreboardManager();
        if (scoreboardManager == null) return;

        Scoreboard scoreboard = scoreboardManager.getMainScoreboard();
        int teamIndex = 1;
        for (String group : groups) {
            String teamName = String.format("%03d_%s", getGroupWeight(group), group);
            if (teamName.length() > 16) teamName = teamName.substring(0, 16);
            Team team = scoreboard.getTeam(teamName);
            if (team == null) {
                team = scoreboard.registerNewTeam(teamName);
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

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            String groupName = playerGroup.getOrDefault(viewer.getName(), "");
            String displayGroup = groupName.isEmpty() ? "No Group" : groupName;
            int coins = getCoins(viewer);

            String header = "\n§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━\n"
                    + "§b§lBADAPPLE\n"
                    + "§7Group: §f" + displayGroup + "\n"
                    + "§7Coins: §a" + coins + "\n"
                    + "§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━\n";
            String footer = "\n§7Welcome back, §f" + viewer.getName() + "§7!\n";

            viewer.setPlayerListHeaderFooter(header, footer);
            if (viewer.getScoreboard() != scoreboard) {
                viewer.setScoreboard(scoreboard);
            }
        }
    }
}
