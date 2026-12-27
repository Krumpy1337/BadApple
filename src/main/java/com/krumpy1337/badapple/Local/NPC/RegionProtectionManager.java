package com.krumpy1337.badapple.Local.NPC;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight /worldsetup Spawn & Region Protection (/regions) with Pos1/Pos2 wand and per-region flags.
 */
public final class RegionProtectionManager implements CommandExecutor, Listener, TabCompleter {
    public static final class Region {
        public final String name;
        public String world;
        public int minX, minY, minZ;
        public int maxX, maxY, maxZ;
        public boolean build = false;
        public boolean pvp = false;
        public boolean mobSpawning = false;
        public boolean damage = true;
        public boolean hunger = true;
        public boolean explosions = false;
        public boolean interact = true;

        public Region(String name, String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this.name = name.toLowerCase(Locale.ROOT);
            this.world = world;
            this.minX = Math.min(minX, maxX);
            this.minY = Math.min(minY, maxY);
            this.minZ = Math.min(minZ, maxZ);
            this.maxX = Math.max(minX, maxX);
            this.maxY = Math.max(minY, maxY);
            this.maxZ = Math.max(minZ, maxZ);
        }

        public boolean contains(Location loc) {
            if (loc == null || loc.getWorld() == null) return false;
            if (!loc.getWorld().getName().equalsIgnoreCase(world)) return false;
            int x = loc.getBlockX();
            int y = loc.getBlockY();
            int z = loc.getBlockZ();
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final File file;
    private final NamespacedKey regionKey;
    private final Map<String, Region> regions = new ConcurrentHashMap<>();
    private final Map<UUID, Location> pos1Map = new ConcurrentHashMap<>();
    private final Map<UUID, Location> pos2Map = new ConcurrentHashMap<>();
    private final Set<UUID> pendingCreateName = ConcurrentHashMap.newKeySet();

    public RegionProtectionManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.file = new File(plugin.getDataFolder(), "regions.yml");
        this.regionKey = new NamespacedKey(plugin, "region_name");
        load();
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingCreateName.contains(player.getUniqueId());
    }

    public boolean hasPermission(CommandSender sender) {
        if (VanillaOpManager.isEffectiveOp(sender) || sender.hasPermission("badapple.worldsetup")) return true;
        return sender instanceof Player p && (groupManager.isServerOwner(p) || groupManager.isAdminOrHigher(p));
    }

    public void setPos1(Player player, Location loc) {
        if (player == null || loc == null) return;
        pos1Map.put(player.getUniqueId(), loc.clone());
        player.sendMessage("§d[Regions] §7Set §fPos1 §7to §e" + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ());
    }

    public void setPos2(Player player, Location loc) {
        if (player == null || loc == null) return;
        pos2Map.put(player.getUniqueId(), loc.clone());
        player.sendMessage("§d[Regions] §7Set §fPos2 §7to §e" + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ());
    }

    public void load() {
        regions.clear();
        if (!file.isFile()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("regions");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(name);
            if (s == null) continue;
            Region r = new Region(name, s.getString("world", "world"),
                    s.getInt("minX"), s.getInt("minY"), s.getInt("minZ"),
                    s.getInt("maxX"), s.getInt("maxY"), s.getInt("maxZ"));
            r.build = s.getBoolean("flags.build", false);
            r.pvp = s.getBoolean("flags.pvp", false);
            r.mobSpawning = s.getBoolean("flags.mob-spawning", false);
            r.damage = s.getBoolean("flags.damage", true);
            r.hunger = s.getBoolean("flags.hunger", true);
            r.explosions = s.getBoolean("flags.explosions", false);
            r.interact = s.getBoolean("flags.interact", true);
            regions.put(r.name, r);
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Region r : regions.values()) {
            String p = "regions." + r.name;
            yaml.set(p + ".world", r.world);
            yaml.set(p + ".minX", r.minX);
            yaml.set(p + ".minY", r.minY);
            yaml.set(p + ".minZ", r.minZ);
            yaml.set(p + ".maxX", r.maxX);
            yaml.set(p + ".maxY", r.maxY);
            yaml.set(p + ".maxZ", r.maxZ);
            yaml.set(p + ".flags.build", r.build);
            yaml.set(p + ".flags.pvp", r.pvp);
            yaml.set(p + ".flags.mob-spawning", r.mobSpawning);
            yaml.set(p + ".flags.damage", r.damage);
            yaml.set(p + ".flags.hunger", r.hunger);
            yaml.set(p + ".flags.explosions", r.explosions);
            yaml.set(p + ".flags.interact", r.interact);
        }
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ignored) { }
    }

    private Region getRegionAt(Location loc) {
        if (regions.isEmpty() || loc == null) return null;
        for (Region r : regions.values()) {
            if (r.contains(loc)) return r;
        }
        return null;
    }

    private boolean canBypass(Player player) {
        return player != null && (SetupModeManager.isInSetup(player)
                || com.krumpy1337.badapple.Local.Commands.StudioModeManager.isInStudio(player)
                || VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.bypass"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (canBypass(event.getPlayer())) return;
        if (com.krumpy1337.badapple.Local.Minigames.MinigameManager.isBypassingRegionProtection(
                event.getPlayer(), event.getBlock().getLocation())) return;
        Region r = getRegionAt(event.getBlock().getLocation());
        if (r != null && !r.build) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cThis area (§f" + r.name + "§c) is protected.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (canBypass(event.getPlayer())) return;
        Region r = getRegionAt(event.getBlock().getLocation());
        if (r != null && !r.build) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cThis area (§f" + r.name + "§c) is protected.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() == null || canBypass(event.getPlayer())) return;
        Region r = getRegionAt(event.getClickedBlock().getLocation());
        if (r != null && !r.interact && event.getClickedBlock().getType().isInteractable()) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cInteraction is disabled in §f" + r.name + "§c.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        if (com.krumpy1337.badapple.Local.Minigames.MinigameManager.isBypassingRegionProtection(
                victim, victim.getLocation())) return;
        Region r = getRegionAt(victim.getLocation());
        if (r == null) return;
        if (!r.damage) {
            event.setCancelled(true);
            return;
        }
        if (event instanceof EntityDamageByEntityEvent byEntity && byEntity.getDamager() instanceof Player && !r.pvp) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Region r = getRegionAt(player.getLocation());
        if (r != null && !r.hunger) {
            event.setCancelled(true);
            player.setFoodLevel(20);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMobSpawn(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof Monster)) return;
        Region r = getRegionAt(event.getLocation());
        if (r != null && !r.mobSpawning) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        Region r = getRegionAt(event.getLocation());
        if (r != null && !r.explosions) {
            event.blockList().clear();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pos1Map.remove(id);
        pos2Map.remove(id);
        pendingCreateName.remove(id);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (!pendingCreateName.remove(player.getUniqueId())) return;
        event.setCancelled(true);
        String raw = event.getMessage().trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if ("cancel".equals(raw) || raw.isEmpty()) {
            Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openRegionsGui(player); });
            return;
        }
        Location p1 = pos1Map.get(player.getUniqueId());
        Location p2 = pos2Map.get(player.getUniqueId());
        if (p1 == null || p2 == null || p1.getWorld() == null || !p1.getWorld().equals(p2.getWorld())) {
            player.sendMessage("§cSet both Pos1 and Pos2 in the same world using the Region Wand first.");
            return;
        }
        Region r = new Region(raw, p1.getWorld().getName(),
                p1.getBlockX(), p1.getBlockY(), p1.getBlockZ(),
                p2.getBlockX(), p2.getBlockY(), p2.getBlockZ());
        regions.put(r.name, r);
        save();
        player.sendMessage("§a✔ Created protected region §e" + r.name + "§a!");
        Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openRegionDetail(player, r.name); });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can manage regions.");
            return true;
        }
        if (!hasPermission(player)) {
            player.sendMessage("§cAdmin or Architect rank required.");
            return true;
        }
        MenuNavigation.reset(player);
        openRegionsGui(player);
        return true;
    }

    public void openRegionsGui(Player player) {
        Inventory inv = Bukkit.createInventory(new RegionHolder("LIST", ""), 54, "§8Region Protection (" + regions.size() + ")");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        List<Region> list = new ArrayList<>(regions.values());
        list.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        if (list.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.GOLDEN_AXE, "§eNo Regions Yet",
                    List.of("§7Use the Region Wand in §f/worldsetup", "§7to set Pos1 & Pos2, then click Create.")));
        } else {
            int idx = 0;
            for (Region r : list) {
                if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
                ItemStack item = GuiItemFactory.createItem(Material.SHIELD, "§b" + r.name, List.of(
                        "§7World: §f" + r.world,
                        "§7Bounds: §f(" + r.minX + "," + r.minY + "," + r.minZ + ") -> (" + r.maxX + "," + r.maxY + "," + r.maxZ + ")",
                        "§7Build: " + flagStr(r.build) + " §8| §7PvP: " + flagStr(r.pvp) + " §8| §7Damage: " + flagStr(r.damage),
                        "§eClick to edit flags."
                ));
                ItemMeta meta = item.getItemMeta();
                if (meta != null) {
                    meta.getPersistentDataContainer().set(regionKey, PersistentDataType.STRING, r.name);
                    item.setItemMeta(meta);
                }
                inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], item);
            }
        }

        boolean hasSel = pos1Map.containsKey(player.getUniqueId()) && pos2Map.containsKey(player.getUniqueId());
        inv.setItem(45, GuiItemFactory.createItem(hasSel ? Material.EMERALD : Material.BARRIER,
                "§a+ Create Region from Selection",
                List.of(hasSel ? "§aPos1 & Pos2 ready! Click to name." : "§cSelect Pos1 & Pos2 with Region Wand first.")));
        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openRegionDetail(Player player, String name) {
        Region r = regions.get(name.toLowerCase(Locale.ROOT));
        if (r == null) { openRegionsGui(player); return; }

        Inventory inv = Bukkit.createInventory(new RegionHolder("DETAIL", r.name), 27, "§8Region: " + r.name);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.BRICKS, "§eBuild: " + flagStr(r.build),
                Collections.singletonList("§7Allow non-staff players to place/break blocks.")));
        inv.setItem(11, GuiItemFactory.createItem(Material.DIAMOND_SWORD, "§cPvP: " + flagStr(r.pvp),
                Collections.singletonList("§7Allow player-vs-player combat.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.ZOMBIE_HEAD, "§2Mob Spawning: " + flagStr(r.mobSpawning),
                Collections.singletonList("§7Allow hostile monsters to spawn.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.GOLDEN_APPLE, "§6Damage: " + flagStr(r.damage),
                Collections.singletonList("§7Allow fall/fire/environmental damage.")));
        inv.setItem(14, GuiItemFactory.createItem(Material.COOKED_BEEF, "§aHunger: " + flagStr(r.hunger),
                Collections.singletonList("§7Allow food level to drain.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.TNT, "§4Explosions: " + flagStr(r.explosions),
                Collections.singletonList("§7Allow explosions to break blocks.")));
        inv.setItem(16, GuiItemFactory.createItem(Material.CHEST, "§bInteract: " + flagStr(r.interact),
                Collections.singletonList("§7Allow opening chests/doors/buttons.")));

        inv.setItem(21, GuiItemFactory.createItem(Material.BARRIER, "§cDelete Region",
                Collections.singletonList("§cRemove protection for §f" + r.name)));
        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to regions list."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private static String flagStr(boolean v) {
        return v ? "§aALLOW" : "§cDENY";
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof RegionHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR || !clicked.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        int slot = event.getSlot();
        if ("LIST".equals(holder.view)) {
            if (slot == 49) { player.closeInventory(); return; }
            if (slot == 45) {
                if (!pos1Map.containsKey(player.getUniqueId()) || !pos2Map.containsKey(player.getUniqueId())) {
                    player.sendMessage("§cUse the Region Wand in /worldsetup to set Pos1 & Pos2 first.");
                    return;
                }
                pendingCreateName.add(player.getUniqueId());
                player.closeInventory();
                player.sendMessage("§eType a name for the new protected region (or §ccancel§e):");
                return;
            }
            String rName = clicked.getItemMeta().getPersistentDataContainer().get(regionKey, PersistentDataType.STRING);
            if (rName != null && !rName.isBlank()) openRegionDetail(player, rName);
            return;
        }

        if ("DETAIL".equals(holder.view)) {
            if (slot == 22) { openRegionsGui(player); return; }
            Region r = regions.get(holder.regionName);
            if (r == null) { openRegionsGui(player); return; }
            switch (slot) {
                case 10 -> r.build = !r.build;
                case 11 -> r.pvp = !r.pvp;
                case 12 -> r.mobSpawning = !r.mobSpawning;
                case 13 -> r.damage = !r.damage;
                case 14 -> r.hunger = !r.hunger;
                case 15 -> r.explosions = !r.explosions;
                case 16 -> r.interact = !r.interact;
                case 21 -> {
                    regions.remove(r.name);
                    save();
                    player.sendMessage("§cDeleted region §f" + r.name + "§c.");
                    openRegionsGui(player);
                    return;
                }
                default -> { return; }
            }
            save();
            openRegionDetail(player, r.name);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private static final class RegionHolder implements InventoryHolder {
        private final String view;
        private final String regionName;
        private RegionHolder(String view, String regionName) {
            this.view = view;
            this.regionName = regionName;
        }
        @Override
        public Inventory getInventory() { return null; }
    }
}
