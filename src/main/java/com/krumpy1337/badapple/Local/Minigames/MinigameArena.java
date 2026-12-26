package com.krumpy1337.badapple.Local.Minigames;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Serializable minigame arena definition stored in plugins/BadApple/minigames.yml.
 */
public final class MinigameArena {
    private final String id;
    private String displayName;
    private boolean enabled = false;
    private MinigameMode mode = MinigameMode.FFA;
    private String worldName = "";
    private int minPlayers = 2;
    private int maxPlayers = 12;
    private int countdownSeconds = 15;
    private int durationSeconds = 180;
    private int rewardCoins = 50;
    private String kitName = "";

    private Location waitingLobby;
    private Location spectatorSpawn;
    private Location goalLocation;
    private Location pos1;
    private Location pos2;
    private final List<Location> spawnPoints = new ArrayList<>();

    public MinigameArena(String id) {
        this.id = id.trim().toLowerCase(Locale.ROOT);
        this.displayName = "&b" + this.id;
    }

    public String getId() { return id; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = (displayName == null || displayName.isBlank()) ? "&b" + id : displayName; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public MinigameMode getMode() { return mode; }
    public void setMode(MinigameMode mode) { this.mode = mode == null ? MinigameMode.FFA : mode; }

    public String getWorldName() { return worldName; }
    public void setWorldName(String worldName) { this.worldName = worldName == null ? "" : worldName.trim(); }

    public int getMinPlayers() { return minPlayers; }
    public void setMinPlayers(int minPlayers) { this.minPlayers = Math.max(1, Math.min(64, minPlayers)); }

    public int getMaxPlayers() { return maxPlayers; }
    public void setMaxPlayers(int maxPlayers) { this.maxPlayers = Math.max(this.minPlayers, Math.min(100, maxPlayers)); }

    public int getCountdownSeconds() { return countdownSeconds; }
    public void setCountdownSeconds(int countdownSeconds) { this.countdownSeconds = Math.max(3, Math.min(120, countdownSeconds)); }

    public int getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(int durationSeconds) { this.durationSeconds = Math.max(30, Math.min(1800, durationSeconds)); }

    public int getRewardCoins() { return rewardCoins; }
    public void setRewardCoins(int rewardCoins) { this.rewardCoins = Math.max(0, Math.min(100_000, rewardCoins)); }

    public String getKitName() { return kitName; }
    public void setKitName(String kitName) { this.kitName = kitName == null ? "" : kitName.trim().toLowerCase(Locale.ROOT); }

    public Location getWaitingLobby() { return waitingLobby; }
    public void setWaitingLobby(Location waitingLobby) {
        this.waitingLobby = waitingLobby;
        if (waitingLobby != null && waitingLobby.getWorld() != null && worldName.isEmpty()) {
            worldName = waitingLobby.getWorld().getName();
        }
    }

    public Location getSpectatorSpawn() { return spectatorSpawn; }
    public void setSpectatorSpawn(Location spectatorSpawn) { this.spectatorSpawn = spectatorSpawn; }

    public Location getGoalLocation() { return goalLocation; }
    public void setGoalLocation(Location goalLocation) { this.goalLocation = goalLocation; }

    public Location getPos1() { return pos1; }
    public void setPos1(Location pos1) {
        this.pos1 = pos1;
        if (pos1 != null && pos1.getWorld() != null) worldName = pos1.getWorld().getName();
    }

    public Location getPos2() { return pos2; }
    public void setPos2(Location pos2) {
        this.pos2 = pos2;
        if (pos2 != null && pos2.getWorld() != null) worldName = pos2.getWorld().getName();
    }

    public List<Location> getSpawnPoints() { return spawnPoints; }

    public boolean isReady() {
        if (worldName == null || worldName.isBlank() || spawnPoints.isEmpty()) return false;
        if ((mode == MinigameMode.KOTH || mode == MinigameMode.PARKOUR) && goalLocation == null) return false;
        return true;
    }

    public boolean contains(Location loc) {
        if (loc == null || loc.getWorld() == null || pos1 == null || pos2 == null) return false;
        if (!loc.getWorld().getName().equalsIgnoreCase(worldName)) return false;
        int minX = Math.min(pos1.getBlockX(), pos2.getBlockX());
        int minY = Math.min(pos1.getBlockY(), pos2.getBlockY());
        int minZ = Math.min(pos1.getBlockZ(), pos2.getBlockZ());
        int maxX = Math.max(pos1.getBlockX(), pos2.getBlockX());
        int maxY = Math.max(pos1.getBlockY(), pos2.getBlockY());
        int maxZ = Math.max(pos1.getBlockZ(), pos2.getBlockZ());
        return loc.getBlockX() >= minX && loc.getBlockX() <= maxX
                && loc.getBlockY() >= minY && loc.getBlockY() <= maxY
                && loc.getBlockZ() >= minZ && loc.getBlockZ() <= maxZ;
    }

    public int getMinY() {
        if (pos1 != null && pos2 != null) return Math.min(pos1.getBlockY(), pos2.getBlockY());
        return -64;
    }

    public void saveTo(ConfigurationSection sec) {
        sec.set("displayName", displayName);
        sec.set("enabled", enabled);
        sec.set("mode", mode.name());
        sec.set("worldName", worldName);
        sec.set("minPlayers", minPlayers);
        sec.set("maxPlayers", maxPlayers);
        sec.set("countdownSeconds", countdownSeconds);
        sec.set("durationSeconds", durationSeconds);
        sec.set("rewardCoins", rewardCoins);
        sec.set("kitName", kitName);
        writeLoc(sec.createSection("waitingLobby"), waitingLobby);
        writeLoc(sec.createSection("spectatorSpawn"), spectatorSpawn);
        writeLoc(sec.createSection("goalLocation"), goalLocation);
        writeLoc(sec.createSection("pos1"), pos1);
        writeLoc(sec.createSection("pos2"), pos2);
        ConfigurationSection sp = sec.createSection("spawnPoints");
        for (int i = 0; i < spawnPoints.size(); i++) {
            writeLoc(sp.createSection("p" + i), spawnPoints.get(i));
        }
    }

    public static MinigameArena loadFrom(String id, ConfigurationSection sec) {
        MinigameArena arena = new MinigameArena(id);
        arena.setDisplayName(sec.getString("displayName", "&b" + id));
        arena.setEnabled(sec.getBoolean("enabled", false));
        try {
            arena.setMode(MinigameMode.valueOf(sec.getString("mode", "FFA").toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ignored) { }
        arena.setWorldName(sec.getString("worldName", ""));
        arena.setMinPlayers(sec.getInt("minPlayers", arena.getMode() == MinigameMode.PARKOUR ? 1 : 2));
        arena.setMaxPlayers(sec.getInt("maxPlayers", 12));
        arena.setCountdownSeconds(sec.getInt("countdownSeconds", 15));
        arena.setDurationSeconds(sec.getInt("durationSeconds", 180));
        arena.setRewardCoins(sec.getInt("rewardCoins", 50));
        arena.setKitName(sec.getString("kitName", ""));
        arena.setWaitingLobby(readLoc(sec.getConfigurationSection("waitingLobby")));
        arena.setSpectatorSpawn(readLoc(sec.getConfigurationSection("spectatorSpawn")));
        arena.setGoalLocation(readLoc(sec.getConfigurationSection("goalLocation")));
        arena.setPos1(readLoc(sec.getConfigurationSection("pos1")));
        arena.setPos2(readLoc(sec.getConfigurationSection("pos2")));
        ConfigurationSection sp = sec.getConfigurationSection("spawnPoints");
        if (sp != null) {
            for (String key : sp.getKeys(false)) {
                Location l = readLoc(sp.getConfigurationSection(key));
                if (l != null) arena.getSpawnPoints().add(l);
            }
        }
        return arena;
    }

    private static void writeLoc(ConfigurationSection sec, Location loc) {
        if (loc == null || loc.getWorld() == null) return;
        sec.set("world", loc.getWorld().getName());
        sec.set("x", loc.getX());
        sec.set("y", loc.getY());
        sec.set("z", loc.getZ());
        sec.set("yaw", loc.getYaw());
        sec.set("pitch", loc.getPitch());
    }

    private static Location readLoc(ConfigurationSection sec) {
        if (sec == null) return null;
        String w = sec.getString("world", "");
        if (w == null || w.isBlank()) return null;
        World world = Bukkit.getWorld(w);
        if (world == null) return null;
        return new Location(world, sec.getDouble("x"), sec.getDouble("y"), sec.getDouble("z"),
                (float) sec.getDouble("yaw"), (float) sec.getDouble("pitch"));
    }
}
