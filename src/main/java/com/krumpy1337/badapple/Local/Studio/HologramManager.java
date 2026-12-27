package com.krumpy1337.badapple.Local.Studio;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Social.DailyPlaytimeManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 3D Floating Holograms & Auto-Updating Top-10 Leaderboards powered by Paper TextDisplay / ItemDisplay entities.
 */
public final class HologramManager implements CommandExecutor, TabCompleter, Listener {
    public enum HologramType { STATIC, TOP_COINS, TOP_PLAYTIME, TOP_MINIGAMES, TOP_GUILDS }

    public static final class HologramSpec {
        public final String id;
        public HologramType type = HologramType.STATIC;
        public String world;
        public double x, y, z;
        public float scale = 1.2f;
        public Material iconMaterial = Material.AIR;
        public List<String> lines = new ArrayList<>();

        public HologramSpec(String id, String world, double x, double y, double z) {
            this.id = id.toLowerCase(Locale.ROOT);
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final NamespacedKey holoKey;
    private final File file;
    private final Map<String, HologramSpec> holograms = new LinkedHashMap<>();
    private final Map<UUID, String> pendingLineAdd = new ConcurrentHashMap<>();
    private BukkitTask refreshTask;

    public HologramManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.holoKey = new NamespacedKey(plugin, "badapple_hologram");
        this.file = new File(plugin.getDataFolder(), "holograms.yml");
    }

    public boolean hasPendingInput(Player p) {
        return p != null && pendingLineAdd.containsKey(p.getUniqueId());
    }

    public void loadAndSpawnAll() {
        despawnAllEntities();
        holograms.clear();
        if (file.isFile()) {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection root = yml.getConfigurationSection("holograms");
            if (root != null) {
                for (String id : root.getKeys(false)) {
                    ConfigurationSection s = root.getConfigurationSection(id);
                    if (s == null) continue;
                    HologramSpec spec = new HologramSpec(id, s.getString("world", "world"),
                            s.getDouble("x"), s.getDouble("y"), s.getDouble("z"));
                    try { spec.type = HologramType.valueOf(s.getString("type", "STATIC").toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ignored) { }
                    spec.scale = (float) s.getDouble("scale", 1.2);
                    Material icon = Material.matchMaterial(s.getString("icon", "AIR"));
                    spec.iconMaterial = icon != null ? icon : Material.AIR;
                    spec.lines = new ArrayList<>(s.getStringList("lines"));
                    holograms.put(spec.id, spec);
                }
            }
        }
        spawnAll();
        if (refreshTask != null) refreshTask.cancel();
        refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshDynamicLeaderboards, 40L, 1200L);
    }

    public synchronized void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (HologramSpec spec : holograms.values()) {
            String p = "holograms." + spec.id + ".";
            yml.set(p + "type", spec.type.name());
            yml.set(p + "world", spec.world);
            yml.set(p + "x", spec.x);
            yml.set(p + "y", spec.y);
            yml.set(p + "z", spec.z);
            yml.set(p + "scale", spec.scale);
            yml.set(p + "icon", spec.iconMaterial.name());
            yml.set(p + "lines", spec.lines);
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yml.save(file);
        } catch (IOException ignored) { }
    }

    public void shutdown() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
        despawnAllEntities();
    }

    private void despawnAllEntities() {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntitiesByClasses(TextDisplay.class, ItemDisplay.class)) {
                if (e.getPersistentDataContainer().has(holoKey, PersistentDataType.STRING)) {
                    e.remove();
                }
            }
        }
    }

    private void despawnId(String id) {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntitiesByClasses(TextDisplay.class, ItemDisplay.class)) {
                String tag = e.getPersistentDataContainer().get(holoKey, PersistentDataType.STRING);
                if (id.equalsIgnoreCase(tag)) e.remove();
            }
        }
    }

    private void spawnAll() {
        for (HologramSpec spec : holograms.values()) {
            spawnOne(spec, renderStaticFallback(spec));
        }
    }

    private void spawnOne(HologramSpec spec, Component text) {
        World w = Bukkit.getWorld(spec.world);
        if (w == null) return;
        despawnId(spec.id);
        Location loc = new Location(w, spec.x, spec.y, spec.z);
        TextDisplay td = w.spawn(loc, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.getPersistentDataContainer().set(holoKey, PersistentDataType.STRING, spec.id);
            d.setBillboard(Display.Billboard.CENTER);
            d.setAlignment(TextDisplay.TextAlignment.CENTER);
            d.setBackgroundColor(Color.fromARGB(140, 15, 15, 25));
            d.setShadowed(true);
            d.text(text);
            d.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(spec.scale, spec.scale, spec.scale),
                    new AxisAngle4f()));
        });
        if (spec.iconMaterial != null && spec.iconMaterial != Material.AIR) {
            w.spawn(loc.clone().add(0, 0.75 * spec.scale, 0), ItemDisplay.class, item -> {
                item.setPersistent(false);
                item.getPersistentDataContainer().set(holoKey, PersistentDataType.STRING, spec.id);
                item.setBillboard(Display.Billboard.CENTER);
                item.setItemStack(new ItemStack(spec.iconMaterial));
            });
        }
    }

    private Component renderStaticFallback(HologramSpec spec) {
        List<String> lines = spec.lines.isEmpty() ? List.of("<gold><bold>" + spec.id + "</bold></gold>") : spec.lines;
        return TextUtil.parse(String.join("\n", lines));
    }

    public void refreshDynamicLeaderboards() {
        List<HologramSpec> dynamic = holograms.values().stream()
                .filter(h -> h.type != HologramType.STATIC)
                .toList();
        if (dynamic.isEmpty()) return;

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<String, List<String>> rendered = new LinkedHashMap<>();
            for (HologramSpec spec : dynamic) {
                rendered.put(spec.id, buildLeaderboardLines(spec.type));
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (HologramSpec spec : dynamic) {
                    List<String> lines = rendered.get(spec.id);
                    if (lines == null) continue;
                    Component comp = TextUtil.parse(String.join("\n", lines));
                    boolean updated = false;
                    World w = Bukkit.getWorld(spec.world);
                    if (w != null) {
                        for (TextDisplay td : w.getEntitiesByClass(TextDisplay.class)) {
                            String tag = td.getPersistentDataContainer().get(holoKey, PersistentDataType.STRING);
                            if (spec.id.equalsIgnoreCase(tag)) {
                                td.text(comp);
                                updated = true;
                            }
                        }
                    }
                    if (!updated) spawnOne(spec, comp);
                }
            });
        });
    }

    private List<String> buildLeaderboardLines(HologramType type) {
        List<String> lines = new ArrayList<>();
        switch (type) {
            case TOP_COINS -> {
                lines.add("<gold><bold>✦ TOP COINS LEADERBOARD ✦</bold></gold>");
                if (sqlStorage != null && sqlStorage.isEnabled()) {
                    var top = sqlStorage.getTopBalances(10);
                    int i = 1;
                    for (var e : top) {
                        lines.add("&e#" + i++ + " &f" + e.name() + " &8— &6" + e.coins() + " Coins");
                    }
                }
            }
            case TOP_PLAYTIME -> {
                lines.add("<aqua><bold>✦ TOP PLAYTIME LEADERBOARD ✦</bold></aqua>");
                List<Map.Entry<String, Long>> entries = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    entries.add(Map.entry(p.getName(), groupManager.getPlaytimeSeconds(p)));
                }
                entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
                int i = 1;
                for (var e : entries.stream().limit(10).toList()) {
                    lines.add("&b#" + i++ + " &f" + e.getKey() + " &8— &a" + DailyPlaytimeManager.formatDuration(e.getValue()));
                }
            }
            case TOP_MINIGAMES -> {
                lines.add("<light_purple><bold>✦ TOP MINIGAME WINS ✦</bold></light_purple>");
                if (sqlStorage != null && sqlStorage.isEnabled()) {
                    String raw = sqlStorage.getSetting("minigame_wins");
                    if (raw != null && !raw.isBlank()) {
                        Map<String, Integer> map = new Gson().fromJson(raw, new TypeToken<Map<String, Integer>>() {}.getType());
                        if (map != null) {
                            int i = 1;
                            for (var e : map.entrySet().stream()
                                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                                    .limit(10).toList()) {
                                lines.add("&d#" + i++ + " &f" + e.getKey() + " &8— &e" + e.getValue() + " wins");
                            }
                        }
                    }
                }
            }
            case TOP_GUILDS -> {
                lines.add("<green><bold>✦ TOP GUILDS BANK ✦</bold></green>");
                if (sqlStorage != null && sqlStorage.isEnabled()) {
                    int i = 1;
                    for (var g : sqlStorage.getTopGuilds(10)) {
                        lines.add("&a#" + i++ + " &f" + g.name() + " &8[&e" + g.tag() + "&8] — &6" + g.coins() + " Coins");
                    }
                }
            }
            default -> { }
        }
        if (lines.size() == 1) lines.add("&7No entries recorded yet.");
        return lines;
    }

    public HologramSpec createHologram(String id, HologramType type, Location loc, List<String> lines, Material icon) {
        String key = id.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (key.isEmpty()) return null;
        HologramSpec spec = new HologramSpec(key, loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ());
        spec.type = type;
        spec.iconMaterial = icon != null ? icon : Material.AIR;
        if (lines != null && !lines.isEmpty()) spec.lines.addAll(lines);
        else if (type == HologramType.STATIC) spec.lines.add("<gradient:#ff2e55:#ff9a3c><bold>✦ Welcome to Krumpy Realms ✦</bold></gradient>");
        holograms.put(key, spec);
        save();
        spawnOne(spec, renderStaticFallback(spec));
        if (type != HologramType.STATIC) refreshDynamicLeaderboards();
        return spec;
    }

    public boolean deleteHologram(String id) {
        String key = id.trim().toLowerCase(Locale.ROOT);
        despawnId(key);
        boolean ok = holograms.remove(key) != null;
        if (ok) save();
        return ok;
    }

    public List<Map<String, Object>> getSummary() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (HologramSpec spec : holograms.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", spec.id);
            m.put("type", spec.type.name());
            m.put("world", spec.world);
            m.put("x", Math.round(spec.x * 10.0) / 10.0);
            m.put("y", Math.round(spec.y * 10.0) / 10.0);
            m.put("z", Math.round(spec.z * 10.0) / 10.0);
            out.add(m);
        }
        return out;
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        for (Entity e : event.getChunk().getEntities()) {
            if ((e instanceof TextDisplay || e instanceof ItemDisplay)
                    && e.getPersistentDataContainer().has(holoKey, PersistentDataType.STRING)) {
                String id = e.getPersistentDataContainer().get(holoKey, PersistentDataType.STRING);
                if (id == null || !holograms.containsKey(id.toLowerCase(Locale.ROOT))) {
                    e.remove();
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingLineAdd.remove(event.getPlayer().getUniqueId());
    }

    @SuppressWarnings("deprecation")
    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player p = event.getPlayer();
        String id = pendingLineAdd.remove(p.getUniqueId());
        if (id == null) return;
        event.setCancelled(true);
        String msg = event.getMessage();
        if ("cancel".equalsIgnoreCase(msg.trim())) {
            Bukkit.getScheduler().runTask(plugin, () -> openHoloStudio(p));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            HologramSpec spec = holograms.get(id);
            if (spec != null) {
                spec.lines.add(msg);
                save();
                spawnOne(spec, renderStaticFallback(spec));
                p.sendMessage("§aAdded line to hologram §f" + spec.id + "§a.");
            }
            openHoloStudio(p);
        });
    }

    private boolean hasPermission(CommandSender sender) {
        return VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission("badapple.hologram")
                || sender.hasPermission("badapple.studio")
                || sender.hasPermission("badapple.admin")
                || (sender instanceof Player p && (groupManager.isServerOwner(p) || groupManager.isAdminOrHigher(p)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly players can manage holograms.");
            return true;
        }
        if (!hasPermission(p)) {
            p.sendMessage("§cBuilder or Admin rank required.");
            return true;
        }
        if (args.length == 0) {
            MenuNavigation.reset(p);
            openHoloStudio(p);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "create" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: /hologram create <id> [text...]"); return true; }
                String text = args.length >= 3 ? String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)) : "";
                HologramSpec spec = createHologram(args[1], HologramType.STATIC, p.getLocation().add(0, 1.5, 0),
                        text.isEmpty() ? List.of() : List.of(text), Material.AIR);
                p.sendMessage(spec != null ? "§a✔ Spawned hologram §f" + spec.id + "§a." : "§cInvalid ID.");
            }
            case "leaderboard", "lb" -> {
                if (args.length < 3) { p.sendMessage("§cUsage: /hologram leaderboard <id> <TOP_COINS|TOP_PLAYTIME|TOP_MINIGAMES|TOP_GUILDS>"); return true; }
                HologramType type;
                try { type = HologramType.valueOf(args[2].toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException e) { p.sendMessage("§cUnknown type."); return true; }
                HologramSpec spec = createHologram(args[1], type, p.getLocation().add(0, 2.0, 0), List.of(), Material.NETHER_STAR);
                p.sendMessage(spec != null ? "§a✔ Spawned §f" + type.name() + " §aleaderboard §f" + spec.id + "§a." : "§cInvalid ID.");
            }
            case "addline" -> {
                if (args.length < 3) { p.sendMessage("§cUsage: /hologram addline <id> <text>"); return true; }
                HologramSpec spec = holograms.get(args[1].toLowerCase(Locale.ROOT));
                if (spec == null) { p.sendMessage("§cHologram not found."); return true; }
                spec.lines.add(String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)));
                save();
                spawnOne(spec, renderStaticFallback(spec));
                p.sendMessage("§aAdded line to §f" + spec.id + "§a.");
            }
            case "movehere" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: /hologram movehere <id>"); return true; }
                HologramSpec spec = holograms.get(args[1].toLowerCase(Locale.ROOT));
                if (spec == null) { p.sendMessage("§cNot found."); return true; }
                Location l = p.getLocation().add(0, 1.5, 0);
                spec.world = l.getWorld().getName();
                spec.x = l.getX(); spec.y = l.getY(); spec.z = l.getZ();
                save();
                spawnOne(spec, renderStaticFallback(spec));
                if (spec.type != HologramType.STATIC) refreshDynamicLeaderboards();
                p.sendMessage("§aMoved hologram §f" + spec.id + " §ato your location.");
            }
            case "delete" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: /hologram delete <id>"); return true; }
                p.sendMessage(deleteHologram(args[1]) ? "§eDeleted hologram." : "§cNot found.");
            }
            default -> openHoloStudio(p);
        }
        return true;
    }

    public void openHoloStudio(Player player) {
        Inventory inv = Bukkit.createInventory(new HoloGuiHolder(), 54, "§83D Holograms & Leaderboards");
        GuiItemFactory.fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createGlowingItem(Material.NAME_TAG, "§a+ Spawn Welcome Hologram",
                List.of("§7Spawns static 3D TextDisplay at your feet")));
        inv.setItem(11, GuiItemFactory.createItem(Material.GOLD_INGOT, "§6+ Spawn Top Coins Board",
                List.of("§7Auto-updating Top 10 Coin balances")));
        inv.setItem(12, GuiItemFactory.createItem(Material.CLOCK, "§b+ Spawn Top Playtime Board",
                List.of("§7Auto-updating Top Playtime leaderboard")));
        inv.setItem(13, GuiItemFactory.createItem(Material.IRON_SWORD, "§d+ Spawn Top Minigame Wins",
                List.of("§7Auto-updating cross-server wins board")));
        inv.setItem(14, GuiItemFactory.createItem(Material.SHIELD, "§a+ Spawn Top Guilds Board",
                List.of("§7Auto-updating Guild Bank leaderboard")));

        int[] slots = {19,20,21,22,23,24,25, 28,29,30,31,32,33,34};
        int idx = 0;
        for (HologramSpec spec : holograms.values()) {
            if (idx >= slots.length) break;
            inv.setItem(slots[idx++], GuiItemFactory.createItem(Material.END_CRYSTAL, "§b" + spec.id,
                    List.of("§7Type: §f" + spec.type.name(),
                            "§7World: §f" + spec.world + " §8(" + Math.round(spec.x) + "," + Math.round(spec.y) + "," + Math.round(spec.z) + ")",
                            "§aLeft-click: Add line (chat) / Refresh",
                            "§eRight-click: Move to me",
                            "§cShift+Click: Delete")));
        }

        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof HoloGuiHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        int slot = event.getSlot();
        if (slot == 49) { player.closeInventory(); return; }
        switch (slot) {
            case 10 -> {
                createHologram("holo_" + (holograms.size() + 1), HologramType.STATIC,
                        player.getLocation().add(0, 1.5, 0), List.of(), Material.NETHER_STAR);
                openHoloStudio(player);
            }
            case 11 -> {
                createHologram("top_coins_" + (holograms.size() + 1), HologramType.TOP_COINS,
                        player.getLocation().add(0, 2.0, 0), List.of(), Material.GOLD_BLOCK);
                openHoloStudio(player);
            }
            case 12 -> {
                createHologram("top_playtime_" + (holograms.size() + 1), HologramType.TOP_PLAYTIME,
                        player.getLocation().add(0, 2.0, 0), List.of(), Material.CLOCK);
                openHoloStudio(player);
            }
            case 13 -> {
                createHologram("top_minigames_" + (holograms.size() + 1), HologramType.TOP_MINIGAMES,
                        player.getLocation().add(0, 2.0, 0), List.of(), Material.DIAMOND_SWORD);
                openHoloStudio(player);
            }
            case 14 -> {
                createHologram("top_guilds_" + (holograms.size() + 1), HologramType.TOP_GUILDS,
                        player.getLocation().add(0, 2.0, 0), List.of(), Material.SHIELD);
                openHoloStudio(player);
            }
            default -> {
                if (clicked.getType() == Material.END_CRYSTAL && clicked.hasItemMeta()) {
                    String id = clicked.getItemMeta().getDisplayName().replace("§b", "");
                    HologramSpec spec = holograms.get(id);
                    if (spec == null) return;
                    if (event.isShiftClick()) {
                        deleteHologram(id);
                        openHoloStudio(player);
                    } else if (event.getClick().isRightClick()) {
                        Location l = player.getLocation().add(0, 1.5, 0);
                        spec.world = l.getWorld().getName();
                        spec.x = l.getX(); spec.y = l.getY(); spec.z = l.getZ();
                        save();
                        spawnOne(spec, renderStaticFallback(spec));
                        if (spec.type != HologramType.STATIC) refreshDynamicLeaderboards();
                        openHoloStudio(player);
                    } else if (spec.type == HologramType.STATIC) {
                        pendingLineAdd.put(player.getUniqueId(), spec.id);
                        player.closeInventory();
                        player.sendMessage("§eType the new line for §f" + spec.id + " §e(supports MiniMessage / & codes, or §ccancel§e):");
                    } else {
                        refreshDynamicLeaderboards();
                        player.sendMessage("§aRefreshed leaderboard §f" + spec.id + "§a.");
                    }
                }
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("create", "leaderboard", "addline", "movehere", "delete");
        if (args.length == 2 && !"create".equalsIgnoreCase(args[0]) && !"leaderboard".equalsIgnoreCase(args[0])) {
            return new ArrayList<>(holograms.keySet());
        }
        if (args.length == 3 && "leaderboard".equalsIgnoreCase(args[0])) {
            return List.of("TOP_COINS", "TOP_PLAYTIME", "TOP_MINIGAMES", "TOP_GUILDS");
        }
        return Collections.emptyList();
    }

    private static final class HoloGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
