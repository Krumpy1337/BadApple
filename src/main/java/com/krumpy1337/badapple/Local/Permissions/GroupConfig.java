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

    public record DefaultGroupSpec(String name, String prefix, String inherits, int weight,
                                   List<String> permissions, List<String> cosmetics) {}

    public static final List<String> ALL_BADAPPLE_PERMISSIONS = List.of(
            "badapple.admin", "badapple.dev", "badapple.group", "badapple.punish", "badapple.vanish",
            "badapple.broadcast", "badapple.fly", "badapple.fly.other", "badapple.gamemode",
            "badapple.gamemode.other", "badapple.nickname", "badapple.nickname.other",
            "badapple.cosmetics", "badapple.tp", "badapple.bypass",
            "badapple.chunkpregeneration", "badapple.api",
            "badapple.chat", "badapple.chat.color",
            "badapple.worldsetup", "badapple.setup", "badapple.npc",
            "badapple.testing", "badapple.2fa",
            "badapple.myprofile", "badapple.friends", "badapple.party",
            "badapple.guild", "badapple.collectibles", "badapple.store",
            "badapple.tablist", "badapple.tabname",
            "badapple.tpa", "badapple.home", "badapple.homes.unlimited",
            "badapple.warp", "badapple.warp.admin", "badapple.back",
            "badapple.tickets", "badapple.hud", "badapple.daily", "badapple.trade", "badapple.ah",
            "badapple.staffchat", "badapple.maintenance.bypass", "badapple.collectibles.all",
            "badapple.silentjoin", "badapple.list", "badapple.rules", "badapple.afk", "badapple.ignore", "badapple.tpr",
            "badapple.workbench", "badapple.hat", "badapple.ptime", "badapple.pweather",
            "badapple.enderchest", "badapple.enderchest.other", "badapple.feed", "badapple.feed.other",
            "badapple.heal", "badapple.heal.other", "badapple.near", "badapple.dispose",
            "badapple.anvil", "badapple.grindstone", "badapple.smithingtable",
            "badapple.stonecutter", "badapple.cartographytable", "badapple.loom",
            "badapple.kit", "badapple.kit.*", "badapple.kit.other", "badapple.createkit", "badapple.delkit",
            "badapple.invsee", "badapple.seen", "badapple.whois", "badapple.socialspy",
            "badapple.god", "badapple.god.other", "badapple.speed", "badapple.time", "badapple.weather",
            "badapple.tphere", "badapple.spawn.other",
            "badapple.discord", "badapple.minigame.play", "badapple.minigame.admin",
            "badapple.studio", "badapple.modmode", "badapple.freeze",
            "badapple.claim", "badapple.claims.unlimited", "badapple.claims.bypass",
            "badapple.inspect", "badapple.rollback",
            "badapple.worldedit", "badapple.hologram", "badapple.worlds",
            "badapple.jobs", "badapple.jobs.vip", "badapple.pwarp",
            "badapple.crates", "badapple.crates.admin"
    );

    public static final Map<String, DefaultGroupSpec> DEFAULT_GROUPS;
    public static final Map<String, List<String>> DEFAULT_GROUP_PERMISSIONS;
    public static final Map<String, List<String>> DEFAULT_TRACKS;

    static {
        List<String> copperCos = List.of("trail: ember_run", "particle: spark_burst", "wing: copper_wings");
        List<String> ironCos = List.of("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "wing: iron_wings");
        List<String> goldCos = List.of("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "trail: gold_dust", "particle: coin_burst", "wing: gold_wings");
        List<String> emeraldCos = List.of("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "trail: gold_dust", "particle: coin_burst", "trail: emerald_swirl", "particle: emerald_bloom", "wing: emerald_wings");
        List<String> diamondCos = List.of("trail: ember_run", "particle: spark_burst", "trail: mist_vapor", "particle: ring_of_fate", "trail: gold_dust", "particle: coin_burst", "trail: emerald_swirl", "particle: emerald_bloom", "trail: arc_prism", "particle: crystal_bloom", "wing: diamond_wings");
        List<String> staffCos = List.of("trail: staff_glow", "particle: starfall", "trail: arc_prism", "particle: crystal_bloom", "trail: ember_run", "particle: spark_burst", "trail: aether_aura", "particle: rainbow_rush", "wing: staff_wings", "wing: copper_wings", "wing: iron_wings", "wing: gold_wings", "wing: emerald_wings", "wing: diamond_wings");

        Map<String, DefaultGroupSpec> g = new LinkedHashMap<>();
        // Users Track
        g.put("Copper", new DefaultGroupSpec("Copper", "&8[&6Copper&8] &r", "", 500, List.of(
                "badapple.cosmetics", "badapple.myprofile", "badapple.friends",
                "badapple.party", "badapple.guild", "badapple.collectibles", "badapple.store",
                "badapple.tpa", "badapple.home", "badapple.warp",
                "badapple.daily", "badapple.trade", "badapple.ah",
                "badapple.list", "badapple.rules", "badapple.afk", "badapple.ignore", "badapple.kit",
                "badapple.minigame.play", "badapple.claim", "badapple.jobs", "badapple.pwarp", "badapple.crates"
        ), copperCos));
        g.put("Iron", new DefaultGroupSpec("Iron", "&8[&7Iron&8] &r", "Copper", 400, List.of(
                "collectible:hat:astronaut_glass"
        ), ironCos));
        g.put("Gold", new DefaultGroupSpec("Gold", "&8[&eGold&8] &r", "Iron", 300, List.of(
                "badapple.back",
                "collectible:pet:wolf_pup", "collectible:gadget:confetti_popper",
                "badapple.workbench", "badapple.hat", "badapple.ptime", "badapple.pweather"
        ), goldCos));
        g.put("Emerald", new DefaultGroupSpec("Emerald", "&8[&aEmerald&8] &r", "Gold", 200, List.of(
                "badapple.fly", "badapple.tpr", "badapple.jobs.vip",
                "collectible:outfit:emerald_envoy", "collectible:pet:allay_sprite",
                "badapple.enderchest", "badapple.feed", "badapple.near", "badapple.dispose"
        ), emeraldCos));
        g.put("Diamond", new DefaultGroupSpec("Diamond", "&8[&bDiamond&8] &r", "Emerald", 100, List.of(
                "badapple.nickname", "badapple.chat.color", "badapple.tabname",
                "collectible:outfit:chroma_prism", "collectible:hat:monarch_crown", "collectible:pet:breeze_wisp",
                "badapple.heal", "badapple.anvil", "badapple.grindstone",
                "badapple.smithingtable", "badapple.stonecutter",
                "badapple.cartographytable", "badapple.loom"
        ), diamondCos));

        // Community / Special Ranks
        g.put("Beta", new DefaultGroupSpec("Beta", "&8[&d✦ Beta&8] &r", "Gold", 90, List.of(
                "badapple.maintenance.bypass", "collectible:hat:sculk_visor", "collectible:pet:axolotl_pal"
        ), goldCos));
        g.put("Champion", new DefaultGroupSpec("Champion", "&8[&6★ Champion&8] &r", "Diamond", 85, List.of(
                "collectible:hat:dragon_visage", "collectible:outfit:solar_monarch"
        ), diamondCos));

        // Content Creators Track
        g.put("Twitch", new DefaultGroupSpec("Twitch", "&8[&5&lTWITCH&r&8] &r", "Diamond", 75, List.of(
                "collectible:gadget:firework_blaster", "collectible:pet:parrot_mate"
        ), diamondCos));
        g.put("YouTube", new DefaultGroupSpec("YouTube", "&8[&c&lYOUTUBE&r&8] &r", "Twitch", 70, List.of(
                "collectible:outfit:crimson_valkyrie", "collectible:pet:panda_cub"
        ), diamondCos));
        g.put("Partner", new DefaultGroupSpec("Partner", "&8[&6&l✦ PARTNER&r&8] &r", "YouTube", 65, List.of(
                "badapple.maintenance.bypass", "badapple.collectibles.all", "badapple.vanish"
        ), staffCos));

        // Builders Track
        g.put("JrBuilder", new DefaultGroupSpec("JrBuilder", "&8[&2Jr. Builder&8] &r", "Diamond", 55, List.of(
                "badapple.maintenance.bypass", "badapple.gamemode", "badapple.fly", "badapple.tp", "badapple.speed",
                "badapple.studio", "badapple.worldedit", "badapple.hologram",
                "minecraft.command.gamemode",
                "worldedit.navigation.*", "worldedit.selection.*"
        ), diamondCos));
        g.put("Builder", new DefaultGroupSpec("Builder", "&8[&a&lBUILDER&r&8] &r", "JrBuilder", 50, List.of(
                "badapple.staffchat", "worldedit.*", "voxelsniper.*",
                "minecraft.command.fill", "minecraft.command.clone", "minecraft.command.setblock",
                "badapple.ptime", "badapple.pweather", "badapple.hat"
        ), staffCos));
        g.put("Architect", new DefaultGroupSpec("Architect", "&8[&3&lARCHITECT&r&8] &r", "Builder", 45, List.of(
                "badapple.worldsetup", "badapple.npc", "badapple.collectibles.all",
                "minecraft.command.time", "minecraft.command.weather", "minecraft.command.summon"
        ), staffCos));

        // Moderation Team Track
        g.put("Trainee", new DefaultGroupSpec("Trainee", "&8[&eTrainee&8] &r", "Diamond", 35, List.of(
                "badapple.staffchat", "badapple.2fa", "badapple.maintenance.bypass", "badapple.tickets",
                "badapple.seen", "badapple.modmode", "badapple.freeze", "badapple.inspect", "minecraft.command.kick"
        ), diamondCos));
        g.put("Support", new DefaultGroupSpec("Support", "&8[&9Support&8] &r", "Trainee", 30, List.of(
                "badapple.tp", "badapple.whois", "badapple.invsee",
                "bukkit.command.tps", "paper.command.mspt"
        ), diamondCos));
        g.put("Mod", new DefaultGroupSpec("Mod", "&7[&6&lMOD&r&7] &r", "Support", 25, List.of(
                "badapple.punish", "badapple.vanish", "badapple.bypass",
                "badapple.tphere", "badapple.socialspy", "minecraft.command.tp"
        ), staffCos));
        g.put("SeniorMod", new DefaultGroupSpec("SeniorMod", "&8[&c&lSR. MOD&r&8] &r", "Mod", 18, List.of(
                "badapple.broadcast", "badapple.chat", "badapple.fly.other",
                "minecraft.command.ban", "minecraft.command.pardon", "minecraft.command.banlist"
        ), staffCos));
        g.put("Admin", new DefaultGroupSpec("Admin", "&7[&4&lADMIN&r&7] &r", "SeniorMod", 10, List.of(
                "badapple.admin", "badapple.tablist", "badapple.worldsetup", "badapple.setup", "badapple.npc", "badapple.testing",
                "badapple.hud", "badapple.warp.admin", "badapple.homes.unlimited", "badapple.tickets",
                "badapple.group", "badapple.gamemode", "badapple.gamemode.other",
                "badapple.fly.other", "badapple.nickname.other", "badapple.chunkpregeneration",
                "badapple.api", "badapple.collectibles.all",
                "bukkit.command.plugins", "bukkit.command.version", "paper.command.*", "paper.bypass-players-limit",
                "minecraft.command.gamemode", "minecraft.command.give", "minecraft.command.clear",
                "minecraft.command.time", "minecraft.command.weather", "minecraft.command.difficulty",
                "minecraft.command.gamerule", "minecraft.command.whitelist", "minecraft.command.ban",
                "minecraft.command.ban-ip", "minecraft.command.pardon", "minecraft.command.pardon-ip",
                "minecraft.command.banlist", "minecraft.command.summon", "minecraft.command.kill",
                "minecraft.command.xp", "minecraft.command.enchant", "minecraft.command.effect",
                "minecraft.command.locate", "minecraft.command.seed", "minecraft.command.setworldspawn",
                "minecraft.command.spawnpoint", "minecraft.command.worldborder", "minecraft.command.title",
                "minecraft.command.tellraw", "minecraft.command.playsound", "minecraft.command.particle",
                "minecraft.command.fill", "minecraft.command.clone", "minecraft.command.setblock",
                "minecraft.command.forceload", "minecraft.command.attribute", "minecraft.command.bossbar",
                "minecraft.command.scoreboard", "minecraft.command.team", "minecraft.command.tag",
                "minecraft.command.spreadplayers", "minecraft.command.spectate",
                "badapple.spawn.other", "badapple.tphere", "badapple.god", "badapple.god.other",
                "badapple.speed", "badapple.time", "badapple.weather",
                "badapple.heal.other", "badapple.feed.other", "badapple.enderchest.other",
                "badapple.kit.*", "badapple.kit.other", "badapple.createkit", "badapple.delkit",
                "badapple.discord", "badapple.minigame.admin", "badapple.studio",
                "viaversion.admin", "geyser.command.*", "spark"
        ), staffCos));

        // Developers Track (no '*' wildcard; '*' belongs strictly to the Ghost Server Owner role)
        g.put("JrDev", new DefaultGroupSpec("JrDev", "&8[&dJr. Dev&8] &r", "Diamond", 8, List.of(
                "badapple.staffchat", "badapple.2fa", "badapple.maintenance.bypass", "badapple.testing",
                "badapple.gamemode", "badapple.fly", "badapple.tp",
                "badapple.modmode", "badapple.freeze",
                "bukkit.command.tps", "paper.command.mspt", "bukkit.command.plugins", "bukkit.command.version", "spark"
        ), staffCos));
        g.put("Developer", new DefaultGroupSpec("Developer", "&7[&d&lDEV&r&7] &r", "JrDev", 5, List.of(
                "badapple.dev", "badapple.admin", "badapple.tablist", "badapple.chat",
                "badapple.worldsetup", "badapple.setup", "badapple.npc", "badapple.group", "badapple.chunkpregeneration",
                "badapple.api", "badapple.collectibles.all",
                "paper.command.*", "chunky.*", "viaversion.admin", "geyser.command.*"
        ), staffCos));
        g.put("SeniorDev", new DefaultGroupSpec("SeniorDev", "&8[&5&l✦ SR. DEV&r&8] &r", "Developer", 3, List.of(
                "badapple.*", "spark.*", "worldedit.*", "paper.bypass-players-limit",
                "minecraft.command.gamemode", "minecraft.command.give", "minecraft.command.clear",
                "minecraft.command.time", "minecraft.command.weather", "minecraft.command.gamerule",
                "minecraft.command.whitelist", "minecraft.command.summon", "minecraft.command.kill",
                "minecraft.command.fill", "minecraft.command.clone", "minecraft.command.setblock",
                "minecraft.command.attribute", "minecraft.command.scoreboard", "minecraft.command.team"
        ), staffCos));

        DEFAULT_GROUPS = Collections.unmodifiableMap(g);
        Map<String, List<String>> pMap = new LinkedHashMap<>();
        for (var entry : g.entrySet()) {
            pMap.put(entry.getKey(), entry.getValue().permissions());
        }
        DEFAULT_GROUP_PERMISSIONS = Collections.unmodifiableMap(pMap);

        Map<String, List<String>> tracks = new LinkedHashMap<>();
        tracks.put("users", List.of("Copper", "Iron", "Gold", "Emerald", "Diamond"));
        tracks.put("creators", List.of("Twitch", "YouTube", "Partner"));
        tracks.put("builders", List.of("JrBuilder", "Builder", "Architect"));
        tracks.put("moderation", List.of("Trainee", "Support", "Mod", "SeniorMod", "Admin"));
        tracks.put("developers", List.of("JrDev", "Developer", "SeniorDev"));
        DEFAULT_TRACKS = Collections.unmodifiableMap(tracks);
    }

    public static List<String> stripGlobalWildcard(List<String> permissions) {
        List<String> out = new ArrayList<>();
        if (permissions == null) return out;
        for (String p : permissions) {
            if (p == null) continue;
            String trimmed = p.trim();
            if (trimmed.isEmpty() || "*".equals(trimmed)) continue;
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (lower.startsWith("essentials.") || lower.startsWith("chunky.")) continue;
            if (!out.contains(trimmed)) out.add(trimmed);
        }
        return out;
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
                DefaultGroupSpec spec = DEFAULT_GROUPS.get(g.name());
                List<String> sanitizedRemote = stripGlobalWildcard(g.permissions());
                List<String> mergedPerms = spec != null
                        ? mergeValues(spec.permissions(), sanitizedRemote)
                        : sanitizedRemote;
                String inherits = g.inherits();
                int weight = g.weight();
                if (spec != null && isLegacyHierarchy(g.name(), inherits, weight)) {
                    inherits = spec.inherits();
                    weight = spec.weight();
                }
                GroupRecord record = new GroupRecord(g.name(), g.prefix(), inherits, weight, mergedPerms, g.cosmetics());
                GROUP_CACHE.put(entry.getKey(), record);
                if (!mergedPerms.equals(g.permissions()) || !inherits.equals(g.inherits()) || weight != g.weight()) {
                    storage.saveGroup(toStoredGroup(record));
                    saveRecordToYaml(record);
                }
            }
            for (DefaultGroupSpec spec : DEFAULT_GROUPS.values()) {
                String key = spec.name().toLowerCase(Locale.ROOT);
                if (!GROUP_CACHE.containsKey(key)) {
                    GroupRecord record = new GroupRecord(spec.name(), spec.prefix(), spec.inherits(), spec.weight(),
                            new ArrayList<>(spec.permissions()), new ArrayList<>(spec.cosmetics()));
                    GROUP_CACHE.put(key, record);
                    saveRecordToYaml(record);
                    storage.saveGroup(toStoredGroup(record));
                }
            }
        }
    }

    private static boolean isLegacyHierarchy(String name, String inherits, int weight) {
        if ("Developer".equalsIgnoreCase(name)) return "Admin".equalsIgnoreCase(inherits) || weight == 1;
        if ("Admin".equalsIgnoreCase(name)) return "Mod".equalsIgnoreCase(inherits);
        if ("Mod".equalsIgnoreCase(name)) return "Diamond".equalsIgnoreCase(inherits) || weight == 20;
        return false;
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
                        || !existing.permissions.equals(stripGlobalWildcard(g.permissions()))
                        || !existing.cosmetics.equals(g.cosmetics())) {
                    GROUP_CACHE.put(key, new GroupRecord(g.name(), g.prefix(), g.inherits(), g.weight(), stripGlobalWildcard(g.permissions()), g.cosmetics()));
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
                    stripGlobalWildcard(yaml.getStringList("permissions")),
                    dedupePreserveOrder(yaml.getStringList("cosmetics"))
            ));
        }
    }

    private static void ensureDefaultGroupMetadata() {
        for (DefaultGroupSpec spec : DEFAULT_GROUPS.values()) {
            String groupName = spec.name();
            File groupFile = new File(getGroupsFolder(), groupName + ".yml");
            YamlConfiguration yaml = groupFile.exists() ? YamlConfiguration.loadConfiguration(groupFile) : new YamlConfiguration();

            if (!groupFile.exists()) {
                yaml.set("prefix", spec.prefix());
                yaml.set("inherits", spec.inherits());
                yaml.set("weight", spec.weight());
                yaml.set("permissions", new ArrayList<>(spec.permissions()));
                yaml.set("cosmetics", new ArrayList<>(spec.cosmetics()));
            } else {
                if (yaml.getString("prefix") == null || yaml.getString("prefix").trim().isEmpty()) {
                    yaml.set("prefix", spec.prefix());
                }
                String curInherits = yaml.getString("inherits", "");
                int curWeight = yaml.getInt("weight", 0);
                if (curInherits == null || curInherits.trim().isEmpty() || isLegacyHierarchy(groupName, curInherits, curWeight)) {
                    yaml.set("inherits", spec.inherits());
                }
                if (curWeight <= 0 || isLegacyHierarchy(groupName, curInherits, curWeight)) {
                    yaml.set("weight", spec.weight());
                }
                yaml.set("permissions", mergeValues(spec.permissions(), stripGlobalWildcard(yaml.getStringList("permissions"))));
                yaml.set("cosmetics", mergeValues(spec.cosmetics(), yaml.getStringList("cosmetics")));
            }

            yaml.set("permissions", stripGlobalWildcard(yaml.getStringList("permissions")));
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
        if (node.isEmpty() || "*".equals(node) || record.permissions.contains(node)) return;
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
        String inherited = getParentGroup(group);
        if (!inherited.isEmpty()) {
            for (String perm : getEffectivePermissions(inherited, new HashSet<>(visited))) {
                if (!"*".equals(perm) && !effective.contains(perm)) effective.add(perm);
            }
        }
        for (String permission : getPermissions(group)) {
            if (!"*".equals(permission) && !effective.contains(permission)) effective.add(permission);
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

        File legacyStaffTrack = new File(tracksFolder, "staff.yml");
        if (legacyStaffTrack.isFile()) legacyStaffTrack.delete();

        loadAllTracksIntoCache();
        tracksLoaded = true;

        TRACK_CACHE.remove("staff");
        if (storage != null && storage.isEnabled()) {
            storage.deleteTrack("staff");
        }

        for (var entry : DEFAULT_TRACKS.entrySet()) {
            if (resolveTrackName(entry.getKey()) == null) {
                createTrack(entry.getKey(), entry.getValue());
            }
        }

        if (storage != null && storage.isEnabled()) {
            Map<String, List<String>> remote = storage.loadAllTracks();
            remote.remove("staff");
            if (remote.isEmpty()) {
                for (String track : getTracks()) {
                    storage.saveTrack(track, getTrackGroups(track));
                }
            } else {
                TRACK_CACHE.clear();
                for (var entry : remote.entrySet()) {
                    TRACK_CACHE.put(entry.getKey().toLowerCase(Locale.ROOT), new ArrayList<>(entry.getValue()));
                }
                for (var entry : DEFAULT_TRACKS.entrySet()) {
                    String key = entry.getKey().toLowerCase(Locale.ROOT);
                    if (!TRACK_CACHE.containsKey(key)) {
                        TRACK_CACHE.put(key, new ArrayList<>(entry.getValue()));
                        saveTrackList(entry.getKey(), entry.getValue());
                        storage.saveTrack(entry.getKey(), entry.getValue());
                    }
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
