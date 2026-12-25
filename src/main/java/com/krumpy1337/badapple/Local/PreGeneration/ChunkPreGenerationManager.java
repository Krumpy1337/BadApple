package com.krumpy1337.badapple.Local.PreGeneration;

import com.krumpy1337.badapple.BadApple;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Async, spiral-ordered, TPS-aware chunk pre-generation manager with BossBar progress.
 */
public final class ChunkPreGenerationManager {
    private final BadApple plugin;
    private final File stateFile;
    private BukkitTask runner;
    private String worldName;
    private int centerX;
    private int centerZ;
    private int radius;
    private int index;
    private boolean paused;
    private boolean keepLoaded;
    private boolean throttled;

    private final AtomicInteger inFlight = new AtomicInteger(0);
    private long startedAtMs = 0L;
    private int startedAtIndex = 0;

    private final Set<UUID> bossBarViewers = ConcurrentHashMap.newKeySet();
    private final BossBar bossBar = BossBar.bossBar(
            Component.text("Chunk Pre-Generation"), 0f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);

    public ChunkPreGenerationManager(BadApple plugin) {
        this.plugin = plugin;
        this.stateFile = new File(plugin.getDataFolder(), "pregeneration.yml");
        load();
    }

    public void start(World world, int centerX, int centerZ, int radius) {
        if (world == null) return;
        stopTask();
        this.worldName = world.getName();
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.radius = clampRadius(radius);
        this.index = 0;
        this.paused = false;
        this.throttled = false;
        this.startedAtMs = System.currentTimeMillis();
        this.startedAtIndex = 0;
        save();
        startRunner();
    }

    public void pause() { paused = true; throttled = false; stopTask(); save(); updateBossBar(); }

    public void resume() {
        if (worldName == null || worldName.isBlank()) return;
        paused = false;
        startedAtMs = System.currentTimeMillis();
        startedAtIndex = index;
        save();
        startRunner();
    }

    public void cancel() {
        stopTask();
        worldName = null;
        centerX = 0;
        centerZ = 0;
        radius = 0;
        index = 0;
        paused = false;
        throttled = false;
        save();
        hideBossBarAll();
    }

    public void setRadius(int requestedRadius) {
        radius = clampRadius(requestedRadius);
        save();
    }

    public void setKeepLoaded(boolean keepLoaded) { this.keepLoaded = keepLoaded; save(); }

    public void shutdown() {
        stopTask();
        save();
        hideBossBarAll();
    }

    public boolean isRunning() { return runner != null && !runner.isCancelled() && !paused; }
    public boolean isPaused() { return paused && worldName != null; }
    public boolean isThrottled() { return throttled; }
    public boolean hasTask() { return worldName != null && !worldName.isBlank(); }
    public String getWorldName() { return worldName; }
    public int getCenterX() { return centerX; }
    public int getCenterZ() { return centerZ; }
    public int getRadius() { return radius; }
    public int getProgress() { return index; }
    public int getTotal() { return hasTask() ? (radius * 2 + 1) * (radius * 2 + 1) : 0; }
    public boolean isKeepLoaded() { return keepLoaded; }
    public double getPercentComplete() { int total = getTotal(); return total == 0 ? 0.0 : index * 100.0 / total; }

    public double getChunksPerSecond() {
        if (!isRunning() || startedAtMs <= 0) return 0.0;
        long elapsedMs = Math.max(1000L, System.currentTimeMillis() - startedAtMs);
        return Math.max(0, index - startedAtIndex) * 1000.0 / elapsedMs;
    }

    public String getEtaFormatted() {
        double cps = getChunksPerSecond();
        int remaining = Math.max(0, getTotal() - index);
        if (cps <= 0.05 || remaining == 0) return "--";
        long sec = (long) (remaining / cps);
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + "m " + (sec % 60) + "s";
        return (sec / 3600) + "h " + ((sec % 3600) / 60) + "m";
    }

    public boolean isViewingBossBar(Player player) {
        return player != null && bossBarViewers.contains(player.getUniqueId());
    }

    public void toggleBossBar(Player player) {
        if (player == null) return;
        if (bossBarViewers.remove(player.getUniqueId())) {
            player.hideBossBar(bossBar);
        } else {
            bossBarViewers.add(player.getUniqueId());
            updateBossBar();
            player.showBossBar(bossBar);
        }
    }

    public void resumePersistedTask() {
        if (hasTask() && !paused) {
            startedAtMs = System.currentTimeMillis();
            startedAtIndex = index;
            startRunner();
        }
    }

    private void startRunner() {
        stopTask();
        World world = Bukkit.getWorld(worldName);
        if (world == null) { paused = true; save(); return; }
        int chunksPerTick = Math.max(1, plugin.getConfig().getInt("pregeneration.chunks-per-tick", 2));
        int maxInFlight = Math.max(1, plugin.getConfig().getInt("pregeneration.max-in-flight", 6));
        double minTps = plugin.getConfig().getDouble("pregeneration.min-tps", 17.5);
        runner = Bukkit.getScheduler().runTaskTimer(plugin, () -> process(world, chunksPerTick, maxInFlight, minTps), 20L, 1L);
    }

    private void process(World world, int chunksPerTick, int maxInFlight, double minTps) {
        if (paused) return;

        double[] tps = Bukkit.getTPS();
        if (tps.length > 0 && tps[0] < minTps) {
            throttled = true;
            updateBossBar();
            return;
        }
        throttled = false;

        int total = getTotal();
        int dispatched = 0;
        while (dispatched < chunksPerTick && index < total && inFlight.get() < maxInFlight) {
            int[] coords = spiralCoords(index);
            int chunkX = centerX + coords[0];
            int chunkZ = centerZ + coords[1];
            index++;
            dispatched++;
            inFlight.incrementAndGet();

            world.getChunkAtAsync(chunkX, chunkZ, true).whenComplete((chunk, err) -> {
                inFlight.decrementAndGet();
                if (!keepLoaded && chunk != null) {
                    Bukkit.getScheduler().runTask(plugin, () -> world.unloadChunkRequest(chunkX, chunkZ));
                }
            });
        }

        if ((index % 10) == 0 || index >= total) {
            updateBossBar();
        }

        if (index >= total && inFlight.get() == 0) {
            stopTask();
            paused = false;
            save();
            updateBossBar();
            plugin.getLogger().info("Chunk pre-generation completed for " + worldName + " (" + total + " chunks).");
        } else if ((index % 100) == 0) {
            save();
        }
    }

    /** Maps linear index 0..N to outward spiral (dx, dz) around (0, 0). */
    private static int[] spiralCoords(int n) {
        if (n == 0) return new int[]{0, 0};
        int k = (int) Math.ceil((Math.sqrt(n + 1) - 1) / 2);
        int t = 2 * k + 1;
        int m = t * t;
        t -= 1;
        if (n >= m - t) return new int[]{k - (m - n), -k};
        m -= t;
        if (n >= m - t) return new int[]{-k, -k + (m - n)};
        m -= t;
        if (n >= m - t) return new int[]{-k + (m - n), k};
        return new int[]{k, k - (m - n - t)};
    }

    private void updateBossBar() {
        int total = getTotal();
        float progress = total == 0 ? 0f : Math.max(0f, Math.min(1f, (float) index / total));
        bossBar.progress(progress);
        if (!hasTask()) {
            bossBar.name(Component.text("Chunk Pre-Generation: Idle"));
            bossBar.color(BossBar.Color.WHITE);
            return;
        }
        String label = String.format(Locale.US, "Pregen %s: %d/%d (%.1f%%) | %.1f/s | ETA %s%s",
                worldName, index, total, getPercentComplete(), getChunksPerSecond(), getEtaFormatted(),
                throttled ? " [TPS THROTTLED]" : paused ? " [PAUSED]" : "");
        bossBar.name(Component.text(label));
        bossBar.color(throttled ? BossBar.Color.RED : paused ? BossBar.Color.YELLOW : BossBar.Color.GREEN);
    }

    private void hideBossBarAll() {
        for (UUID id : bossBarViewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.hideBossBar(bossBar);
        }
        bossBarViewers.clear();
    }

    private void stopTask() {
        if (runner != null) { runner.cancel(); runner = null; }
    }

    private int clampRadius(int requested) {
        int max = Math.max(1, plugin.getConfig().getInt("pregeneration.max-radius", 2048));
        return Math.max(1, Math.min(requested, max));
    }

    private void load() {
        if (!stateFile.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(stateFile);
        worldName = yaml.getString("world");
        centerX = yaml.getInt("center-x", 0);
        centerZ = yaml.getInt("center-z", 0);
        radius = yaml.getInt("radius", 0);
        index = yaml.getInt("progress", 0);
        paused = yaml.getBoolean("paused", true);
        keepLoaded = yaml.getBoolean("keep-loaded", false);
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        if (worldName != null) {
            yaml.set("world", worldName);
            yaml.set("center-x", centerX);
            yaml.set("center-z", centerZ);
            yaml.set("radius", radius);
            yaml.set("progress", index);
            yaml.set("paused", paused);
        } else {
            yaml.set("world", null);
            yaml.set("center-x", 0);
            yaml.set("center-z", 0);
            yaml.set("radius", 0);
            yaml.set("progress", 0);
            yaml.set("paused", false);
        }
        yaml.set("keep-loaded", keepLoaded);
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            yaml.save(stateFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to save pregeneration.yml: " + e.getMessage());
        }
    }
}
