package com.krumpy1337.badapple.Local.Minigames;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.Commands.KitManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.Studio.WorldEditManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Runtime engine for BadApple custom minigames (FFA, LMS, KOTH, SPLEEF, PARKOUR).
 */
public final class MinigameManager implements Listener {
    public enum MatchState { IDLE, WAITING, STARTING, ACTIVE, ENDING }

    private record SavedPlayerState(
            Location location,
            ItemStack[] contents,
            ItemStack[] armor,
            ItemStack offhand,
            GameMode gameMode,
            double health,
            int food,
            float saturation,
            float exp,
            int level,
            boolean allowFlight,
            boolean flying,
            Collection<PotionEffect> effects
    ) {}

    public static final class ArenaMatch {
        public final MinigameArena arena;
        public MatchState state = MatchState.IDLE;
        public int timerSeconds = 0;
        public final Set<UUID> participants = new LinkedHashSet<>();
        public final Set<UUID> alive = new LinkedHashSet<>();
        public final Map<UUID, Integer> scores = new HashMap<>();
        public final Map<Location, BlockData> modifiedBlocks = new LinkedHashMap<>();

        ArenaMatch(MinigameArena arena) {
            this.arena = arena;
        }
    }

    private static volatile MinigameManager instance;

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final KitManager kitManager;
    private final File file;
    private final Map<String, MinigameArena> arenas = new LinkedHashMap<>();
    private final Map<String, ArenaMatch> matches = new ConcurrentHashMap<>();
    private final Map<UUID, String> playerArena = new ConcurrentHashMap<>();
    private final Map<UUID, SavedPlayerState> savedStates = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> lastDamager = new ConcurrentHashMap<>();
    private BukkitTask tickTask;
    private BukkitTask catalogTask;
    private WorldEditManager worldEditManager;
    private SqlStorage sqlStorage;

    public MinigameManager(BadApple plugin, GroupManager groupManager, KitManager kitManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.kitManager = kitManager;
        this.file = new File(plugin.getDataFolder(), "minigames.yml");
        instance = this;
        load();
    }

    public void setWorldEditManager(WorldEditManager worldEditManager) {
        this.worldEditManager = worldEditManager;
    }

    public void setSqlStorage(SqlStorage sqlStorage) {
        this.sqlStorage = sqlStorage;
    }

    public SqlStorage getSqlStorage() {
        return sqlStorage;
    }

    public boolean saveArenaSnapshot(String arenaId) {
        MinigameArena arena = getArena(arenaId);
        return arena != null && worldEditManager != null && worldEditManager.saveArenaBlueprint(arena);
    }

    public static boolean isBypassingRegionProtection(Player player, Location loc) {
        MinigameManager mgr = instance;
        if (mgr == null || player == null) return false;
        String arenaId = mgr.playerArena.get(player.getUniqueId());
        if (arenaId == null) return false;
        ArenaMatch m = mgr.matches.get(arenaId);
        if (m == null || m.state != MatchState.ACTIVE) return false;
        return loc == null || m.arena.getPos1() == null || m.arena.getPos2() == null || m.arena.contains(loc);
    }

    public void start() {
        if (tickTask != null) tickTask.cancel();
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickAll, 20L, 20L);
        if (catalogTask != null) catalogTask.cancel();
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            catalogTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::publishCatalogSnapshot, 40L, 100L);
        }
    }

    public void shutdown() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (catalogTask != null) {
            catalogTask.cancel();
            catalogTask = null;
        }
        for (UUID uuid : new ArrayList<>(playerArena.keySet())) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) leaveArena(p, false);
        }
        for (ArenaMatch m : matches.values()) {
            restoreBlocks(m);
        }
        matches.clear();
        instance = null;
    }

    public void load() {
        arenas.clear();
        if (!file.isFile()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("arenas");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(id);
            if (sec == null) continue;
            MinigameArena arena = MinigameArena.loadFrom(id, sec);
            arenas.put(arena.getId(), arena);
            matches.put(arena.getId(), new ArenaMatch(arena));
        }
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        ConfigurationSection root = yml.createSection("arenas");
        for (MinigameArena arena : arenas.values()) {
            arena.saveTo(root.createSection(arena.getId()));
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yml.save(file);
        } catch (IOException ignored) { }
    }

    public Collection<MinigameArena> getArenas() {
        return Collections.unmodifiableCollection(arenas.values());
    }

    public MinigameArena getArena(String id) {
        return id == null ? null : arenas.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public ArenaMatch getMatch(String id) {
        return id == null ? null : matches.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public boolean isInMatch(Player player) {
        return player != null && playerArena.containsKey(player.getUniqueId());
    }

    public MinigameArena createArena(String id, MinigameMode mode) {
        String key = id.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (key.isEmpty() || arenas.containsKey(key)) return null;
        MinigameArena arena = new MinigameArena(key);
        arena.setMode(mode == null ? MinigameMode.FFA : mode);
        if (arena.getMode() == MinigameMode.PARKOUR) arena.setMinPlayers(1);
        arenas.put(key, arena);
        matches.put(key, new ArenaMatch(arena));
        save();
        return arena;
    }

    public boolean deleteArena(String id) {
        String key = id.trim().toLowerCase(Locale.ROOT);
        ArenaMatch m = matches.get(key);
        if (m != null && m.state != MatchState.IDLE) {
            stopMatch(m, null, "Arena deleted by an admin.");
        }
        matches.remove(key);
        boolean removed = arenas.remove(key) != null;
        if (removed) save();
        return removed;
    }

    public boolean joinArena(Player player, String arenaId) {
        if (player == null || arenaId == null) return false;
        if (playerArena.containsKey(player.getUniqueId())) {
            player.sendMessage("§cYou are already in a minigame! Use §f/minigame leave §cfirst.");
            return false;
        }
        ArenaMatch m = getMatch(arenaId);
        if (m == null) {
            player.sendMessage("§cArena '" + arenaId + "' does not exist.");
            return false;
        }
        if (!m.arena.isEnabled() || !m.arena.isReady()) {
            player.sendMessage("§cArena §f" + m.arena.getId() + " §cis not enabled or fully configured yet.");
            return false;
        }
        if (m.state == MatchState.ACTIVE || m.state == MatchState.ENDING) {
            player.sendMessage("§cA match is already running in §f" + m.arena.getId() + "§c.");
            return false;
        }
        if (m.participants.size() >= m.arena.getMaxPlayers()) {
            player.sendMessage("§cArena §f" + m.arena.getId() + " §cis full.");
            return false;
        }

        captureState(player);
        m.participants.add(player.getUniqueId());
        playerArena.put(player.getUniqueId(), m.arena.getId());
        if (m.state == MatchState.IDLE) {
            m.state = MatchState.WAITING;
        }

        Location lobby = m.arena.getWaitingLobby() != null ? m.arena.getWaitingLobby() : m.arena.getSpawnPoints().get(0);
        player.teleport(lobby);
        prepareLobbyInventory(player);
        broadcastArena(m, "§a[+] §f" + player.getName() + " §7joined (§e" + m.participants.size() + "§7/§e" + m.arena.getMaxPlayers() + "§7).");

        if (m.state == MatchState.WAITING && m.participants.size() >= m.arena.getMinPlayers()) {
            m.state = MatchState.STARTING;
            m.timerSeconds = m.arena.getCountdownSeconds();
            broadcastArena(m, "§eMatch starting in §f" + m.timerSeconds + "s§e!");
        }
        return true;
    }

    public boolean leaveArena(Player player, boolean notify) {
        if (player == null) return false;
        String id = playerArena.remove(player.getUniqueId());
        if (id == null) return false;
        ArenaMatch m = matches.get(id);
        if (m != null) {
            m.participants.remove(player.getUniqueId());
            m.alive.remove(player.getUniqueId());
            m.scores.remove(player.getUniqueId());
            if (notify) broadcastArena(m, "§c[-] §f" + player.getName() + " §7left the arena.");
            checkMatchContinuation(m);
        }
        lastDamager.remove(player.getUniqueId());
        restoreState(player);
        if (notify) player.sendMessage("§eYou left the minigame.");
        return true;
    }

    public boolean forceStart(String arenaId) {
        ArenaMatch m = getMatch(arenaId);
        if (m == null || m.participants.isEmpty()) return false;
        if (m.state == MatchState.WAITING || m.state == MatchState.STARTING) {
            startMatch(m);
            return true;
        }
        return false;
    }

    public boolean forceStop(String arenaId) {
        ArenaMatch m = getMatch(arenaId);
        if (m == null || m.state == MatchState.IDLE) return false;
        stopMatch(m, null, "Match stopped by an administrator.");
        return true;
    }

    private void tickAll() {
        for (ArenaMatch m : matches.values()) {
            switch (m.state) {
                case WAITING -> {
                    for (UUID u : m.participants) {
                        Player p = Bukkit.getPlayer(u);
                        if (p != null) {
                            p.sendActionBar(Component.text("§7Waiting for players: §e" + m.participants.size() + "/" + m.arena.getMinPlayers()));
                        }
                    }
                }
                case STARTING -> {
                    if (m.participants.size() < m.arena.getMinPlayers()) {
                        m.state = MatchState.WAITING;
                        broadcastArena(m, "§cNot enough players. Countdown paused.");
                        continue;
                    }
                    m.timerSeconds--;
                    if (m.timerSeconds <= 5 && m.timerSeconds > 0) {
                        broadcastArena(m, "§eStarting in §c" + m.timerSeconds + "§e...");
                        for (UUID u : m.participants) {
                            Player p = Bukkit.getPlayer(u);
                            if (p != null) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.2f);
                        }
                    }
                    if (m.timerSeconds <= 0) startMatch(m);
                }
                case ACTIVE -> tickActiveMatch(m);
                case ENDING -> {
                    m.timerSeconds--;
                    if (m.timerSeconds <= 0) finishCleanup(m);
                }
                default -> { }
            }
        }
    }

    private void startMatch(ArenaMatch m) {
        m.state = MatchState.ACTIVE;
        m.timerSeconds = m.arena.getDurationSeconds();
        m.alive.clear();
        m.scores.clear();
        m.modifiedBlocks.clear();

        List<Location> spawns = m.arena.getSpawnPoints();
        int idx = 0;
        for (UUID u : new ArrayList<>(m.participants)) {
            Player p = Bukkit.getPlayer(u);
            if (p == null || !p.isOnline()) {
                m.participants.remove(u);
                playerArena.remove(u);
                continue;
            }
            m.alive.add(u);
            m.scores.put(u, 0);
            Location sp = spawns.get(idx % spawns.size());
            idx++;
            p.teleport(sp);
            equipMatchLoadout(p, m.arena);
            p.showTitle(Title.title(
                    TextUtil.parse(m.arena.getDisplayName()),
                    Component.text("§e" + m.arena.getMode().getDisplayName() + " — GO!"),
                    Title.Times.times(Duration.ofMillis(150), Duration.ofSeconds(2), Duration.ofMillis(350))));
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1.3f);
        }
    }

    private void tickActiveMatch(ArenaMatch m) {
        m.timerSeconds--;
        if (m.arena.getMode() == MinigameMode.KOTH && m.arena.getGoalLocation() != null) {
            Location hill = m.arena.getGoalLocation();
            for (UUID u : new ArrayList<>(m.alive)) {
                Player p = Bukkit.getPlayer(u);
                if (p != null && p.getWorld().equals(hill.getWorld()) && p.getLocation().distanceSquared(hill) <= 16.0) {
                    int pts = m.scores.merge(u, 1, Integer::sum);
                    p.sendActionBar(Component.text("§6⚑ Controlling Hill: §e" + pts + "/30"));
                    if (pts >= 30) {
                        stopMatch(m, p, "§f" + p.getName() + " §6conquered the hill!");
                        return;
                    }
                }
            }
        } else if (m.arena.getMode() == MinigameMode.PARKOUR && m.arena.getGoalLocation() != null) {
            Location goal = m.arena.getGoalLocation();
            int minY = m.arena.getMinY();
            for (UUID u : new ArrayList<>(m.alive)) {
                Player p = Bukkit.getPlayer(u);
                if (p == null) continue;
                if (p.getLocation().getY() < minY) {
                    p.teleport(m.arena.getSpawnPoints().get(0));
                    p.sendMessage("§eTeleported back to parkour start!");
                } else if (p.getWorld().equals(goal.getWorld()) && p.getLocation().distanceSquared(goal) <= 6.25) {
                    stopMatch(m, p, "§f" + p.getName() + " §acompleted the parkour!");
                    return;
                }
            }
        } else if (m.arena.getMode() == MinigameMode.SPLEEF) {
            int minY = m.arena.getMinY();
            for (UUID u : new ArrayList<>(m.alive)) {
                Player p = Bukkit.getPlayer(u);
                if (p != null && p.getLocation().getY() < minY) {
                    eliminatePlayer(m, p, null);
                }
            }
        }

        if (m.timerSeconds <= 0) {
            Player top = null;
            int best = -1;
            for (var e : m.scores.entrySet()) {
                if (e.getValue() > best) {
                    Player p = Bukkit.getPlayer(e.getKey());
                    if (p != null) {
                        best = e.getValue();
                        top = p;
                    }
                }
            }
            stopMatch(m, top, top != null ? "§f" + top.getName() + " §awon on time!" : "§eTime's up! Match ended.");
        }
    }

    private void checkMatchContinuation(ArenaMatch m) {
        if (m.state == MatchState.ACTIVE && (m.arena.getMode() == MinigameMode.LMS || m.arena.getMode() == MinigameMode.SPLEEF)) {
            if (m.alive.size() <= 1) {
                Player winner = m.alive.isEmpty() ? null : Bukkit.getPlayer(m.alive.iterator().next());
                stopMatch(m, winner, winner != null ? "§f" + winner.getName() + " §6is the last player standing!" : "§eMatch ended.");
            }
        } else if (m.state == MatchState.ACTIVE && m.participants.isEmpty()) {
            finishCleanup(m);
        } else if ((m.state == MatchState.WAITING || m.state == MatchState.STARTING) && m.participants.isEmpty()) {
            m.state = MatchState.IDLE;
        }
    }

    private void stopMatch(ArenaMatch m, Player winner, String reason) {
        m.state = MatchState.ENDING;
        m.timerSeconds = 3;
        broadcastArena(m, "§6§lMATCH OVER! §f" + reason);
        if (winner != null && m.arena.getRewardCoins() > 0) {
            groupManager.addCoins(winner, m.arena.getRewardCoins());
            winner.sendMessage("§a✔ You won §e+" + m.arena.getRewardCoins() + " Coins§a!");
        }
        if (winner != null) {
            recordWin(winner);
        }
        for (UUID u : m.participants) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                p.showTitle(Title.title(
                        Component.text(winner != null ? "§6" + winner.getName() + " Wins!" : "§eMatch Over"),
                        Component.text(reason),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(400))));
            }
        }
    }

    private void finishCleanup(ArenaMatch m) {
        restoreBlocks(m);
        for (UUID u : new ArrayList<>(m.participants)) {
            playerArena.remove(u);
            lastDamager.remove(u);
            Player p = Bukkit.getPlayer(u);
            if (p != null) restoreState(p);
        }
        m.participants.clear();
        m.alive.clear();
        m.scores.clear();
        m.state = MatchState.IDLE;
        m.timerSeconds = 0;
    }

    private void restoreBlocks(ArenaMatch m) {
        if (!m.modifiedBlocks.isEmpty()) {
            for (var e : m.modifiedBlocks.entrySet()) {
                e.getKey().getBlock().setBlockData(e.getValue(), false);
            }
            m.modifiedBlocks.clear();
        }
        if (worldEditManager != null) {
            worldEditManager.restoreArenaBlueprint(m.arena);
        }
    }

    private void recordWin(Player winner) {
        if (sqlStorage == null || !sqlStorage.isEnabled() || winner == null) return;
        String name = winner.getName();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Gson gson = new Gson();
            String raw = sqlStorage.getSetting("minigame_wins");
            Map<String, Integer> map = new LinkedHashMap<>();
            if (raw != null && !raw.isBlank()) {
                try {
                    Map<String, Integer> parsed = gson.fromJson(raw, new TypeToken<Map<String, Integer>>() {}.getType());
                    if (parsed != null) map.putAll(parsed);
                } catch (Exception ignored) { }
            }
            map.merge(name, 1, Integer::sum);
            sqlStorage.setSetting("minigame_wins", gson.toJson(map));
        });
    }

    private void publishCatalogSnapshot() {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        String serverLabel = ChatListener.resolveServerLabel(plugin);
        List<Map<String, Object>> list = new ArrayList<>();
        for (MinigameArena arena : arenas.values()) {
            if (!arena.isEnabled() || !arena.isReady()) continue;
            ArenaMatch m = matches.get(arena.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("server", serverLabel);
            row.put("id", arena.getId());
            row.put("mode", arena.getMode().name());
            row.put("state", m != null ? m.state.name() : "IDLE");
            row.put("players", m != null ? m.participants.size() : 0);
            row.put("maxPlayers", arena.getMaxPlayers());
            row.put("rewardCoins", arena.getRewardCoins());
            row.put("updatedAt", System.currentTimeMillis());
            list.add(row);
        }
        sqlStorage.setSetting("mg_catalog:" + serverLabel, new Gson().toJson(list));
    }

    public List<Map<String, Object>> getSummary() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (MinigameArena a : arenas.values()) {
            ArenaMatch m = matches.get(a.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.getId());
            row.put("mode", a.getMode().name());
            row.put("enabled", a.isEnabled());
            row.put("ready", a.isReady());
            row.put("state", m != null ? m.state.name() : "IDLE");
            row.put("players", m != null ? m.participants.size() : 0);
            row.put("maxPlayers", a.getMaxPlayers());
            row.put("rewardCoins", a.getRewardCoins());
            out.add(row);
        }
        return out;
    }

    private void eliminatePlayer(ArenaMatch m, Player victim, Player killer) {
        if (killer != null) {
            m.scores.merge(killer.getUniqueId(), 1, Integer::sum);
            broadcastArena(m, "§c☠ §f" + victim.getName() + " §7was eliminated by §f" + killer.getName() + "§7.");
        } else {
            broadcastArena(m, "§c☠ §f" + victim.getName() + " §7was eliminated.");
        }
        if (m.arena.getMode() == MinigameMode.FFA || m.arena.getMode() == MinigameMode.KOTH) {
            List<Location> spawns = m.arena.getSpawnPoints();
            Location sp = spawns.get(ThreadLocalRandom.current().nextInt(spawns.size()));
            victim.teleport(sp);
            equipMatchLoadout(victim, m.arena);
        } else {
            m.alive.remove(victim.getUniqueId());
            victim.setGameMode(GameMode.SPECTATOR);
            victim.getInventory().clear();
            Location spec = m.arena.getSpectatorSpawn() != null ? m.arena.getSpectatorSpawn() : m.arena.getSpawnPoints().get(0);
            victim.teleport(spec);
            checkMatchContinuation(m);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        String id = playerArena.get(victim.getUniqueId());
        if (id == null) return;
        ArenaMatch m = matches.get(id);
        if (m == null || m.state != MatchState.ACTIVE || !m.alive.contains(victim.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (m.arena.getMode() == MinigameMode.PARKOUR || m.arena.getMode() == MinigameMode.SPLEEF) {
            event.setCancelled(true);
            return;
        }
        if (event instanceof EntityDamageByEntityEvent byEnt && byEnt.getDamager() instanceof Player attacker) {
            lastDamager.put(victim.getUniqueId(), attacker.getUniqueId());
        }
        if (victim.getHealth() - event.getFinalDamage() <= 0.0) {
            event.setCancelled(true);
            UUID killerId = lastDamager.remove(victim.getUniqueId());
            Player killer = killerId != null ? Bukkit.getPlayer(killerId) : null;
            eliminatePlayer(m, victim, killer);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockBreak(BlockBreakEvent event) {
        Player p = event.getPlayer();
        String id = playerArena.get(p.getUniqueId());
        if (id == null) return;
        ArenaMatch m = matches.get(id);
        if (m == null || m.state != MatchState.ACTIVE || m.arena.getMode() != MinigameMode.SPLEEF) {
            event.setCancelled(true);
            return;
        }
        Block b = event.getBlock();
        Material type = b.getType();
        if (m.arena.contains(b.getLocation()) && (type == Material.SNOW_BLOCK || type == Material.POWDER_SNOW
                || type == Material.CLAY || type == Material.TNT || type == Material.DIRT)) {
            m.modifiedBlocks.putIfAbsent(b.getLocation().clone(), b.getBlockData().clone());
            event.setDropItems(false);
        } else {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (playerArena.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        if (!playerArena.containsKey(p.getUniqueId())) return;
        ItemStack hand = event.getItem();
        if (hand != null && hand.getType() == Material.RED_BED && hand.hasItemMeta()) {
            event.setCancelled(true);
            leaveArena(p, true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        leaveArena(event.getPlayer(), true);
    }

    private void captureState(Player p) {
        savedStates.put(p.getUniqueId(), new SavedPlayerState(
                p.getLocation().clone(),
                cloneArray(p.getInventory().getStorageContents()),
                cloneArray(p.getInventory().getArmorContents()),
                p.getInventory().getItemInOffHand().clone(),
                p.getGameMode(),
                p.getHealth(),
                p.getFoodLevel(),
                p.getSaturation(),
                p.getExp(),
                p.getLevel(),
                p.getAllowFlight(),
                p.isFlying(),
                new ArrayList<>(p.getActivePotionEffects())
        ));
    }

    private void restoreState(Player p) {
        SavedPlayerState s = savedStates.remove(p.getUniqueId());
        if (s == null) return;
        p.getInventory().clear();
        p.getInventory().setStorageContents(s.contents());
        p.getInventory().setArmorContents(s.armor());
        p.getInventory().setItemInOffHand(s.offhand());
        for (PotionEffect pe : p.getActivePotionEffects()) p.removePotionEffect(pe.getType());
        for (PotionEffect pe : s.effects()) p.addPotionEffect(pe);
        p.setGameMode(s.gameMode());
        p.setAllowFlight(s.allowFlight());
        p.setFlying(s.flying());
        p.setHealth(Math.max(1.0, Math.min(20.0, s.health())));
        p.setFoodLevel(s.food());
        p.setSaturation(s.saturation());
        p.setLevel(s.level());
        p.setExp(s.exp());
        if (s.location() != null && s.location().getWorld() != null) {
            p.teleport(s.location());
        }
    }

    private static ItemStack[] cloneArray(ItemStack[] src) {
        ItemStack[] out = new ItemStack[src.length];
        for (int i = 0; i < src.length; i++) {
            out[i] = src[i] == null ? null : src[i].clone();
        }
        return out;
    }

    private void prepareLobbyInventory(Player p) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(new ItemStack[4]);
        p.setGameMode(GameMode.ADVENTURE);
        p.setHealth(20.0);
        p.setFoodLevel(20);
        p.getInventory().setItem(8, GuiItemFactory.createItem(Material.RED_BED, "§cLeave Arena",
                List.of("§7Right-click to leave the minigame")));
    }

    private void equipMatchLoadout(Player p, MinigameArena arena) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(new ItemStack[4]);
        for (PotionEffect pe : p.getActivePotionEffects()) p.removePotionEffect(pe.getType());
        p.setHealth(20.0);
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setGameMode(arena.getMode() == MinigameMode.PARKOUR ? GameMode.ADVENTURE : GameMode.SURVIVAL);

        if (arena.getKitName() != null && !arena.getKitName().isBlank() && kitManager != null) {
            List<ItemStack> items = kitManager.getKitItems(arena.getKitName());
            if (!items.isEmpty()) {
                for (ItemStack it : items) p.getInventory().addItem(it.clone());
                return;
            }
        }
        switch (arena.getMode()) {
            case FFA, LMS, KOTH -> {
                p.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
                p.getInventory().setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
                p.getInventory().setLeggings(new ItemStack(Material.IRON_LEGGINGS));
                p.getInventory().setBoots(new ItemStack(Material.IRON_BOOTS));
                p.getInventory().addItem(new ItemStack(Material.IRON_SWORD), new ItemStack(Material.GOLDEN_APPLE, 3));
            }
            case SPLEEF -> {
                ItemStack shovel = new ItemStack(Material.DIAMOND_SHOVEL);
                ItemMeta meta = shovel.getItemMeta();
                if (meta != null) {
                    meta.setUnbreakable(true);
                    meta.addEnchant(Enchantment.EFFICIENCY, 5, true);
                    shovel.setItemMeta(meta);
                }
                p.getInventory().addItem(shovel);
            }
            case PARKOUR -> p.getInventory().setItem(8, GuiItemFactory.createItem(Material.RED_BED, "§cLeave Parkour",
                    List.of("§7Right-click to leave")));
        }
    }

    private void broadcastArena(ArenaMatch m, String msg) {
        for (UUID u : m.participants) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.sendMessage(msg);
        }
    }
}
