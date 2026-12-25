package com.krumpy1337.badapple.Local.Permissions;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe cached store for group and track YAML configurations.
 */
public final class GroupConfig {
    private static final ConcurrentHashMap<String, GroupRecord> GROUP_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, List<String>> TRACK_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean groupsLoaded = false;
    private static volatile boolean tracksLoaded = false;
    private static volatile SqlStorage storage = null;

    public static final List<String> ALL_BADAPPLE_PERMISSIONS = List.of(
            "badapple.admin", "badapple.dev", "badapple.group", "badapple.punish", "badapple.vanish",
            "badapple.broadcast", "badapple.fly", "badapple.fly.other", "badapple.gamemode",
            "badapple.gamemode.other", "badapple.nickname", "badapple.nickname.other",
            "badapple.cosmetics", "badapple.tp", "badapple.bypass",
            "badapple.chunkpregeneration", "badapple.api",
            "badapple.chat", "badapple.chat.color"
    );

    public static final Map<String, List<String>> DEFAULT_GROUP_PERMISSIONS;
    static {
        Map<String, List<String>> m = new LinkedHashMap<>();
        m.put("Copper", List.of("badapple.cosmetics"));
        m.put("Iron", List.of("essentials.home", "essentials.sethome", "essentials.spawn", "essentials.msg"));
        m.put("Gold", List.of("essentials.back", "essentials.workbench", "essentials.hat"));
        m.put("Emerald", List.of("badapple.fly", "essentials.enderchest", "essentials.feed"));
        m.put("Diamond", List.of("badapple.nickname", "badapple.chat.color", "essentials.heal", "essentials.anvil"));
        m.put("Mod", List.of("badapple.punish", "badapple.tp", "badapple.vanish", "badapple.bypass",
                "essentials.mute", "essentials.kick", "essentials.tempban", "essentials.socialspy"));
        m.put("Admin", List.of("badapple.admin", "badapple.chat", "badapple.group", "badapple.broadcast",
                "badapple.gamemode", "badapple.gamemode.other", "badapple.fly.other", "badapple.nickname.other",
                "badapple.chunkpregeneration", "badapple.api",
                "essentials.ban", "essentials.unban", "essentials.gamemode", "essentials.tp"));
        m.put("Developer", List.of("badapple.dev", "badapple.*", "*"));
        DEFAULT_GROUP_PERMISSIONS = Collections.unmodifiableMap(m);
    }

    public static void setStorage(SqlStorage sqlStorage) {
        storage = sqlStorage;
    }

    private static final class GroupRecord {
        final String name;
        String prefix;
        String inherits;
        int weight;
        List<String> permissions;
        List<String> cosmetics;

        GroupRecord(String name, String prefix, String inherits, int weight, List<String> permissions, List<String> cosmetics) {
            this.name = name;
            this.prefix = prefix == null ? "" : prefix;
            this.inherits = inherits == null ? "" : inherits;
            this.weight = Math.max(1, weight);
            this.permissions = permissions == null ? new ArrayList<>() : new ArrayList<>(permissions);
            this.cosmetics = cosmetics == null ? new ArrayList<>() : new ArrayList<>(cosmetics);
        }
    }

    private GroupConfig() {
    }

    public static BadApple getPluginInstance() {
        return BadApple.getPlugin(BadApple.class);
    }

    public static FileConfiguration getConfig() {
        return getPluginInstance().getConfig();
    }

    public static File getGroupsFolder() {
        return new File(getPluginInstance().getDataFolder(), "groups");
    }

    public static File getTracksFolder() {
        return new File(getPluginInstance().getDataFolder(), "tracks");
    }

    public static void reload() {
        groupsLoaded = false;
        tracksLoaded = false;
        GROUP_CACHE.clear();
        TRACK_CACHE.clear();
        ensureGroupsLoaded();
        ensureTracksLoaded();
    }

    public static void ensureGroupsLoaded() {
        File groupsFolder = getGroupsFolder();
        if (!groupsFolder.exists()) {
            groupsFolder.mkdirs();
        }

        File[] files = groupsFolder.listFiles();
        if (files == null || files.length == 0) {
            new com.krumpy1337.badapple.Local.Folders.SetupFolders(getPluginInstance()).CreateDefaultGroups();
        }

        ensureDefaultGroupMetadata();
        loadAllGroupsIntoCache();
        syncGroupsWithSql();
        groupsLoaded = true;
    }

    private static void syncGroupsWithSql() {
        if (storage == null || !storage.isEnabled()) return;
        Map<String, SqlStorage.StoredGroup> remote = storage.loadAllGroups();
        if (remote.isEmpty()) {
            for (GroupRecord record : GROUP_CACHE.values()) {
                storage.saveGroup(toStoredGroup(record));
            }
        } else {
            GROUP_CACHE.clear();
            for (var entry : remote.entrySet()) {
                SqlStorage.StoredGroup g = entry.getValue();
                List<String> defaults = DEFAULT_GROUP_PERMISSIONS.get(g.name());
                List<String> mergedPerms = defaults != null
                        ? mergeValues(defaults, g.permissions())
                        : dedupePreserveOrder(g.permissions());
                GroupRecord record = new GroupRecord(g.name(), g.prefix(), g.inherits(), g.weight(), mergedPerms, g.cosmetics());
                GROUP_CACHE.put(entry.getKey(), record);
                if (!mergedPerms.equals(g.permissions())) {
                    storage.saveGroup(toStoredGroup(record));
                    saveRecordToYaml(record);
                }
            }
        }
    }

    private static void saveRecordToYaml(GroupRecord record) {
        File groupFile = new File(getGroupsFolder(), record.name + ".yml");
        YamlConfiguration yaml = groupFile.exists() ? YamlConfiguration.loadConfiguration(groupFile) : new YamlConfiguration();
        yaml.set("prefix", record.prefix);
        yaml.set("inherits", record.inherits);
        yaml.set("weight", record.weight);
        yaml.set("permissions", new ArrayList<>(record.permissions));
        yaml.set("cosmetics", new ArrayList<>(record.cosmetics));
        try {
            yaml.save(groupFile);
        } catch (IOException ignored) { }
    }

    public static boolean syncFromStorage() {
        if (storage == null || !storage.isEnabled()) return false;
        boolean changed = false;

        Map<String, SqlStorage.StoredGroup> remoteGroups = storage.loadAllGroups();
        if (!remoteGroups.isEmpty()) {
            for (var entry : remoteGroups.entrySet()) {
                String key = entry.getKey();
                SqlStorage.StoredGroup g = entry.getValue();
                GroupRecord existing = GROUP_CACHE.get(key);
                if (existing == null
                        || !existing.name.equals(g.name())
                        || !existing.prefix.equals(g.prefix())
                        || !existing.inherits.equals(g.inherits())
                        || existing.weight != Math.max(1, g.weight())
                        || !existing.permissions.equals(g.permissions())
                        || !existing.cosmetics.equals(g.cosmetics())) {
                    GROUP_CACHE.put(key, new GroupRecord(g.name(), g.prefix(), g.inherits(), g.weight(), g.permissions(), g.cosmetics()));
                    changed = true;
                }
            }
            if (GROUP_CACHE.keySet().retainAll(remoteGroups.keySet())) {
                changed = true;
            }
        }

        Map<String, List<String>> remoteTracks = storage.loadAllTracks();
        if (!remoteTracks.isEmpty()) {
            Map<String, List<String>> normalized = new HashMap<>();
            for (var entry : remoteTracks.entrySet()) {
                String key = entry.getKey().toLowerCase(Locale.ROOT);
                List<String> val = new ArrayList<>(entry.getValue());
                normalized.put(key, val);
                List<String> existing = TRACK_CACHE.get(key);
                if (existing == null || !existing.equals(val)) {
                    TRACK_CACHE.put(key, val);
                    changed = true;
                }
            }
            if (TRACK_CACHE.keySet().retainAll(normalized.keySet())) {
                changed = true;
            }
        }
        return changed;
    }

    private static SqlStorage.StoredGroup toStoredGroup(GroupRecord record) {
        return new SqlStorage.StoredGroup(record.name, record.prefix, record.inherits, record.weight,
                new ArrayList<>(record.permissions), new ArrayList<>(record.cosmetics));
    }

    private static void ensureLoaded() {
        if (!groupsLoaded) {
            ensureGroupsLoaded();
        }
    }

    private static void loadAllGroupsIntoCache() {
        GROUP_CACHE.clear();
        for (File file : getGroupFiles()) {
            String fileName = file.getName();
            String name = fileName.substring(0, fileName.length() - 4);
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            GROUP_CACHE.put(name.toLowerCase(Locale.ROOT), new GroupRecord(
                    name,
                    yaml.getString("prefix", ""),
                    yaml.getString("inherits", ""),
                    yaml.getInt("weight", 100),
                    yaml.getStringList("permissions"),
                    dedupePreserveOrder(yaml.getStringList("cosmetics"))
            ));
        }
    }

    private static void ensureDefaultGroupMetadata() {
        Map<String, List<String>> defaultCosmetics = new HashMap<>();
        defaultCosmetics.put("Admin", Arrays.asList(
                "trail: staff_glow", "particle: starfall", "trail: arc_prism", "particle: crystal_bloom",
                "trail: ember_run", "particle: spark_burst", "wing: staff_wings", "wing: copper_wings",
                "wing: iron_wings", "wing: gold_wings", "wing: emerald_wings", "wing: diamond_wings"
        ));
        defaultCosmetics.put("Mod", defaultCosmetics.get("Admin"));
        defaultCosmetics.put("Developer", Arrays.asList(
                "trail: staff_glow", "particle: starfall", "trail: arc_prism", "particle: crystal_bloom",
                "trail: ember_run", "particle: spark_burst", "trail: aether_aura", "particle: rainbow_rush",
                "wing: staff_wings", "wing: copper_wings", "wing: iron_wings", "wing: gold_wings",
                "wing: emerald_wings", "wing: diamond_wings"
        ));
        defaultCosmetics.put("Copper", Arrays.asList("trail: ember_run", "particle: spark_burst", "wing: copper_wings"));
        defaultCosmetics.put("Iron", Arrays.asList("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "wing: iron_wings"));
        defaultCosmetics.put("Gold", Arrays.asList("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "trail: gold_dust", "particle: coin_burst", "wing: gold_wings"));
        defaultCosmetics.put("Emerald", Arrays.asList("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "trail: gold_dust", "particle: coin_burst", "trail: emerald_swirl", "particle: emerald_bloom", "wing: emerald_wings"));
        defaultCosmetics.put("Diamond", Arrays.asList("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "trail: gold_dust", "particle: coin_burst", "trail: emerald_swirl", "particle: emerald_bloom", "trail: arc_prism", "particle: crystal_bloom", "wing: diamond_wings"));

        String[][] defaults = {
                {"Admin", "&7[&4&lADMIN&r&7] &r", "Mod", "10"},
                {"Mod", "&7[&6&lMOD&r&7] &r", "Diamond", "20"},
                {"Developer", "&7[&d&lDEV&r&7] &r", "Admin", "1"},
                {"Copper", "&8[&6Copper&8] &r", "", "500"},
                {"Iron", "&8[&7Iron&8] &r", "Copper", "400"},
                {"Gold", "&8[&eGold&8] &r", "Iron", "300"},
                {"Emerald", "&8[&aEmerald&8] &r", "Gold", "200"},
                {"Diamond", "&8[&bDiamond&8] &r", "Emerald", "100"}
        };

        for (String[] group : defaults) {
            String groupName = group[0];
            File groupFile = new File(getGroupsFolder(), groupName + ".yml");
            YamlConfiguration yaml = groupFile.exists() ? YamlConfiguration.loadConfiguration(groupFile) : new YamlConfiguration();
            List<String> defaultCosmeticValues = defaultCosmetics.getOrDefault(groupName, Collections.emptyList());
            List<String> defaultPerms = DEFAULT_GROUP_PERMISSIONS.getOrDefault(groupName, Collections.emptyList());

            if (!groupFile.exists()) {
                yaml.set("prefix", group[1]);
                yaml.set("inherits", group[2]);
                yaml.set("weight", Integer.parseInt(group[3]));
                yaml.set("permissions", new ArrayList<>(defaultPerms));
                yaml.set("cosmetics", defaultCosmeticValues);
            } else {
                if (yaml.getString("prefix") == null || yaml.getString("prefix").trim().isEmpty()) {
                    yaml.set("prefix", group[1]);
                }
                if (yaml.getString("inherits") == null || yaml.getString("inherits").trim().isEmpty()) {
                    yaml.set("inherits", group[2]);
                }
                if (yaml.getInt("weight", 0) <= 0) {
                    yaml.set("weight", Integer.parseInt(group[3]));
                }
                yaml.set("permissions", mergeValues(defaultPerms, yaml.getStringList("permissions")));
                yaml.set("cosmetics", mergeValues(defaultCosmeticValues, yaml.getStringList("cosmetics")));
            }

            yaml.set("permissions", dedupePreserveOrder(yaml.getStringList("permissions")));
            yaml.set("cosmetics", dedupePreserveOrder(yaml.getStringList("cosmetics")));
            try {
                yaml.save(groupFile);
            } catch (IOException e) {
                throw new RuntimeException("Failed to sync default metadata for group: " + groupName, e);
            }
        }
    }

    private static List<String> mergeValues(List<String> defaults, List<String> current) {
        List<String> merged = new ArrayList<>();
        if (defaults != null) merged.addAll(defaults);
        if (current != null) {
            for (String item : current) {
                if (item != null && !item.trim().isEmpty() && !merged.contains(item.trim())) {
                    merged.add(item.trim());
                }
            }
        }
        return dedupePreserveOrder(merged);
    }

    private static List<String> dedupePreserveOrder(List<String> values) {
        List<String> cleaned = new ArrayList<>();
        if (values == null) return cleaned;
        for (String value : values) {
            String trimmed = value == null ? "" : value.trim();
            if (!trimmed.isEmpty() && !cleaned.contains(trimmed)) {
                cleaned.add(trimmed);
            }
        }
        return cleaned;
    }

    private static List<String> parsePermissions(String rawPermissions) {
        List<String> permissions = new ArrayList<>();
        if (rawPermissions == null || rawPermissions.trim().isEmpty()) return permissions;
        for (String permission : rawPermissions.split(",")) {
            String trimmed = permission.trim();
            if (!trimmed.isEmpty()) permissions.add(trimmed);
        }
        return permissions;
    }

    public static String normalizeGroupName(String groupName) {
        return groupName == null ? "" : groupName.trim();
    }

    public static List<File> getGroupFiles() {
        File groupsFolder = getGroupsFolder();
        if (!groupsFolder.exists()) return Collections.emptyList();
        File[] files = groupsFolder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return Collections.emptyList();
        List<File> groupFiles = new ArrayList<>();
        Collections.addAll(groupFiles, files);
        return groupFiles;
    }

    public static String resolveGroupName(String groupName) {
        ensureLoaded();
        String normalized = normalizeGroupName(groupName);
        if (normalized.isEmpty()) return null;
        GroupRecord record = GROUP_CACHE.get(normalized.toLowerCase(Locale.ROOT));
        return record != null ? record.name : null;
    }

    public static boolean groupExists(String groupName) {
        return resolveGroupName(groupName) != null;
    }

    private static GroupRecord getRecord(String groupName) {
        ensureLoaded();
        String normalized = normalizeGroupName(groupName);
        if (normalized.isEmpty()) return null;
        return GROUP_CACHE.get(normalized.toLowerCase(Locale.ROOT));
    }

    private static void saveRecord(GroupRecord record) {
        File file = new File(getGroupsFolder(), record.name + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("prefix", record.prefix);
        yaml.set("inherits", record.inherits);
        yaml.set("weight", record.weight);
        yaml.set("permissions", new ArrayList<>(record.permissions));
        yaml.set("cosmetics", new ArrayList<>(record.cosmetics));
        try {
            yaml.save(file);
        } catch (IOException e) {
            throw new RuntimeException("Failed to save group file: " + record.name, e);
        }
        if (storage != null && storage.isEnabled()) {
            storage.saveGroup(toStoredGroup(record));
        }
    }

    public static void createGroup(String groupName) {
        ensureLoaded();
        String name = normalizeGroupName(groupName);
        if (name.isEmpty() || groupExists(name)) return;
        GroupRecord record = new GroupRecord(name, "&7[" + name + "] &r", "", 100, new ArrayList<>(), new ArrayList<>());
        GROUP_CACHE.put(name.toLowerCase(Locale.ROOT), record);
        saveRecord(record);
    }

    public static void renameGroup(String oldGroupName, String newGroupName) {
        ensureLoaded();
        GroupRecord oldRecord = getRecord(oldGroupName);
        String newName = normalizeGroupName(newGroupName);
        if (oldRecord == null || newName.isEmpty() || groupExists(newName)) return;

        File oldFile = new File(getGroupsFolder(), oldRecord.name + ".yml");
        GroupRecord newRecord = new GroupRecord(newName, oldRecord.prefix, oldRecord.inherits, oldRecord.weight, oldRecord.permissions, oldRecord.cosmetics);
        GROUP_CACHE.remove(oldRecord.name.toLowerCase(Locale.ROOT));
        GROUP_CACHE.put(newName.toLowerCase(Locale.ROOT), newRecord);
        saveRecord(newRecord);
        if (oldFile.exists() && !oldRecord.name.equalsIgnoreCase(newName)) {
            oldFile.delete();
        }
    }

    public static void deleteGroup(String groupName) {
        ensureLoaded();
        GroupRecord record = getRecord(groupName);
        if (record == null) return;
        GROUP_CACHE.remove(record.name.toLowerCase(Locale.ROOT));
        File file = new File(getGroupsFolder(), record.name + ".yml");
        if (file.exists()) file.delete();
        if (storage != null && storage.isEnabled()) {
            storage.deleteGroup(record.name);
        }
    }

    public static void setGroupPrefix(String groupName, String prefix) {
        GroupRecord record = getRecord(groupName);
        if (record == null || prefix == null) return;
        record.prefix = prefix;
        saveRecord(record);
    }

    public static void setParentGroup(String groupName, String parentGroupName) {
        GroupRecord record = getRecord(groupName);
        if (record == null) return;
        String parent = parentGroupName == null ? "" : normalizeGroupName(parentGroupName);
        if (!parent.isEmpty()) {
            String resolvedParent = resolveGroupName(parent);
            if (resolvedParent == null) return;
            parent = resolvedParent;
        }
        record.inherits = parent;
        saveRecord(record);
    }

    public static void setGroupWeight(String groupName, int weight) {
        GroupRecord record = getRecord(groupName);
        if (record == null) return;
        record.weight = Math.max(1, weight);
        saveRecord(record);
    }

    public static int getGroupWeight(String groupName) {
        GroupRecord record = getRecord(groupName);
        return record == null ? 100 : record.weight;
    }

    public static String getParentGroup(String groupName) {
        GroupRecord record = getRecord(groupName);
        return record == null ? "" : record.inherits;
    }

    public static String getGroupPrefix(String groupName) {
        GroupRecord record = getRecord(groupName);
        return record == null ? "" : record.prefix;
    }

    public static void addPermission(String groupName, String permission) {
        GroupRecord record = getRecord(groupName);
        if (record == null || permission == null) return;
        String node = permission.trim();
        if (node.isEmpty() || record.permissions.contains(node)) return;
        record.permissions.add(node);
        saveRecord(record);
    }

    public static void removePermission(String groupName, String permission) {
        GroupRecord record = getRecord(groupName);
        if (record == null || permission == null) return;
        String node = permission.trim();
        if (node.isEmpty()) return;
        if (record.permissions.remove(node)) {
            saveRecord(record);
        }
    }

    public static List<String> getPermissions(String groupName) {
        GroupRecord record = getRecord(groupName);
        return record == null ? new ArrayList<>() : new ArrayList<>(record.permissions);
    }

    public static List<String> getEffectivePermissions(String groupName) {
        return getEffectivePermissions(groupName, new HashSet<>());
    }

    private static List<String> getEffectivePermissions(String groupName, Set<String> visited) {
        String group = resolveGroupName(groupName);
        if (group == null || !visited.add(group.toLowerCase(Locale.ROOT))) {
            return new ArrayList<>();
        }
        List<String> effective = new ArrayList<>();
        if (group.equalsIgnoreCase("Developer") || group.equalsIgnoreCase("Dev")) {
            for (String otherGroup : getGroups()) {
                if (!otherGroup.equalsIgnoreCase(group)) {
                    for (String perm : getEffectivePermissions(otherGroup, new HashSet<>(visited))) {
                        if (!effective.contains(perm)) effective.add(perm);
                    }
                }
            }
        }
        String inherited = getParentGroup(group);
        if (!inherited.isEmpty()) {
            for (String perm : getEffectivePermissions(inherited, new HashSet<>(visited))) {
                if (!effective.contains(perm)) effective.add(perm);
            }
        }
        for (String permission : getPermissions(group)) {
            if (!effective.contains(permission)) effective.add(permission);
        }
        return effective;
    }

    public static List<String> getCosmetics(String groupName) {
        GroupRecord record = getRecord(groupName);
        return record == null ? new ArrayList<>() : new ArrayList<>(record.cosmetics);
    }

    public static List<String> getEffectiveCosmetics(String groupName) {
        return getEffectiveCosmetics(groupName, new HashSet<>());
    }

    private static List<String> getEffectiveCosmetics(String groupName, Set<String> visited) {
        String group = resolveGroupName(groupName);
        if (group == null || !visited.add(group.toLowerCase(Locale.ROOT))) {
            return new ArrayList<>();
        }
        List<String> effective = new ArrayList<>();
        String inherited = getParentGroup(group);
        if (!inherited.isEmpty()) {
            effective.addAll(getEffectiveCosmetics(inherited, new HashSet<>(visited)));
        }
        if (group.equalsIgnoreCase("Admin") || group.equalsIgnoreCase("Mod")
                || group.equalsIgnoreCase("Developer") || group.equalsIgnoreCase("Dev")) {
            for (String otherGroup : getGroups()) {
                if (!otherGroup.equalsIgnoreCase(group)) {
                    effective.addAll(getEffectiveCosmetics(otherGroup, new HashSet<>(visited)));
                }
            }
        }
        effective.addAll(getCosmetics(group));
        return dedupePreserveOrder(effective);
    }

    public static List<String> getGroups() {
        ensureLoaded();
        List<String> groups = new ArrayList<>();
        for (GroupRecord record : GROUP_CACHE.values()) {
            groups.add(record.name);
        }
        return groups;
    }

    public static void ensureTracksLoaded() {
        File tracksFolder = getTracksFolder();
        if (!tracksFolder.exists()) tracksFolder.mkdirs();
        loadAllTracksIntoCache();
        tracksLoaded = true;

        if (TRACK_CACHE.isEmpty()) {
            createTrack("staff", Arrays.asList("Mod", "Admin", "Developer"));
        } else {
            String staffTrack = resolveTrackName("staff");
            if (staffTrack != null) {
                List<String> groups = getTrackGroups(staffTrack);
                boolean changed = false;
                for (String group : Arrays.asList("Mod", "Admin", "Developer")) {
                    if (!groups.contains(group)) {
                        groups.add(group);
                        changed = true;
                    }
                }
                if (changed) {
                    TRACK_CACHE.put(staffTrack.toLowerCase(Locale.ROOT), new ArrayList<>(groups));
                    saveTrackList(staffTrack, groups);
                    applyTrackInheritance(staffTrack, groups);
                }
            }
        }

        if (resolveTrackName("users") == null) {
            createTrack("users", Arrays.asList("Copper", "Iron", "Gold", "Emerald", "Diamond"));
        }
        if (storage != null && storage.isEnabled()) {
            Map<String, List<String>> remote = storage.loadAllTracks();
            if (remote.isEmpty()) {
                for (String track : getTracks()) {
                    storage.saveTrack(track, getTrackGroups(track));
                }
            } else {
                TRACK_CACHE.clear();
                for (var entry : remote.entrySet()) {
                    TRACK_CACHE.put(entry.getKey().toLowerCase(Locale.ROOT), new ArrayList<>(entry.getValue()));
                }
            }
        }
    }

    private static void ensureTracks() {
        if (!tracksLoaded) ensureTracksLoaded();
    }

    private static void loadAllTracksIntoCache() {
        TRACK_CACHE.clear();
        File tracksFolder = getTracksFolder();
        File[] files = tracksFolder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return;
        for (File file : files) {
            String name = file.getName().substring(0, file.getName().length() - 4);
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            TRACK_CACHE.put(name.toLowerCase(Locale.ROOT), new ArrayList<>(yaml.getStringList("groups")));
        }
    }

    public static List<String> getTracks() {
        ensureTracks();
        List<String> tracks = new ArrayList<>();
        File tracksFolder = getTracksFolder();
        File[] files = tracksFolder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null) {
            for (File file : files) tracks.add(file.getName().substring(0, file.getName().length() - 4));
        }
        return tracks;
    }

    public static String normalizeTrackName(String trackName) {
        return trackName == null ? "" : trackName.trim();
    }

    public static String resolveTrackName(String trackName) {
        String normalized = normalizeTrackName(trackName);
        if (normalized.isEmpty()) return null;
        for (String track : getTracks()) {
            if (track.equalsIgnoreCase(normalized)) return track;
        }
        return null;
    }

    public static void createTrack(String trackName, List<String> groups) {
        ensureTracks();
        String track = normalizeTrackName(trackName);
        if (track.isEmpty() || resolveTrackName(track) != null) return;
        List<String> orderedGroups = new ArrayList<>();
        for (String group : groups) {
            String resolved = resolveGroupName(group);
            if (resolved != null && !orderedGroups.contains(resolved)) orderedGroups.add(resolved);
        }
        TRACK_CACHE.put(track.toLowerCase(Locale.ROOT), orderedGroups);
        saveTrackList(track, orderedGroups);
        for (int i = 1; i < orderedGroups.size(); i++) {
            setParentGroup(orderedGroups.get(i), orderedGroups.get(i - 1));
        }
    }

    public static void addGroupToTrack(String trackName, String groupName) {
        String track = resolveTrackName(trackName);
        String group = resolveGroupName(groupName);
        if (track == null || group == null) return;
        List<String> groups = getTrackGroups(track);
        if (!groups.contains(group)) {
            groups.add(group);
            TRACK_CACHE.put(track.toLowerCase(Locale.ROOT), groups);
            saveTrackList(track, groups);
            applyTrackInheritance(track, groups);
        }
    }

    public static void removeGroupFromTrack(String trackName, String groupName) {
        String track = resolveTrackName(trackName);
        String group = resolveGroupName(groupName);
        if (track == null || group == null) return;
        List<String> groups = getTrackGroups(track);
        if (groups.remove(group)) {
            TRACK_CACHE.put(track.toLowerCase(Locale.ROOT), groups);
            saveTrackList(track, groups);
            applyTrackInheritance(track, groups);
        }
    }

    public static List<String> getTrackGroups(String trackName) {
        ensureTracks();
        String track = resolveTrackName(trackName);
        if (track == null) return new ArrayList<>();
        List<String> cached = TRACK_CACHE.get(track.toLowerCase(Locale.ROOT));
        return cached == null ? new ArrayList<>() : new ArrayList<>(cached);
    }

    public static String getTrackForGroup(String groupName) {
        String group = resolveGroupName(groupName);
        if (group == null) return "";
        for (String track : getTracks()) {
            if (getTrackGroups(track).contains(group)) return track;
        }
        return "";
    }

    public static void applyTrackInheritance(String trackName, List<String> groups) {
        if (groups == null || groups.isEmpty()) return;
        for (int i = 1; i < groups.size(); i++) {
            String previous = resolveGroupName(groups.get(i - 1));
            String current = resolveGroupName(groups.get(i));
            if (previous != null && current != null) setParentGroup(current, previous);
        }
        for (String group : groups) {
            String resolved = resolveGroupName(group);
            if (resolved == null) continue;
            String parent = getParentGroup(resolved);
            if (parent.isEmpty() || groups.contains(parent)) continue;
            String parentTrack = getTrackForGroup(parent);
            if (!parentTrack.isEmpty() && !parentTrack.equalsIgnoreCase(trackName)) continue;
            setParentGroup(resolved, "");
        }
    }

    private static void saveTrackList(String trackName, List<String> groups) {
        File trackFile = new File(getTracksFolder(), trackName + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("groups", new ArrayList<>(groups));
        try {
            yaml.save(trackFile);
        } catch (IOException e) {
            throw new RuntimeException("Failed to save track file: " + trackName, e);
        }
        if (storage != null && storage.isEnabled()) {
            storage.saveTrack(trackName, groups);
        }
    }
}
