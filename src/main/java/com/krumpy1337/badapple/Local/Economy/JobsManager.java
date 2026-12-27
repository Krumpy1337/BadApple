package com.krumpy1337.badapple.Local.Economy;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Passive SMP income jobs (/jobs): Miner, Lumberjack, Farmer, Hunter, Builder.
 */
public final class JobsManager implements CommandExecutor, TabCompleter, Listener {
    public enum JobType {
        MINER("Miner", Material.DIAMOND_PICKAXE, "Mine stone, deepslate & ores for Coins"),
        LUMBERJACK("Lumberjack", Material.DIAMOND_AXE, "Chop logs & wood for Coins"),
        FARMER("Farmer", Material.WHEAT, "Harvest mature crops for Coins"),
        HUNTER("Hunter", Material.DIAMOND_SWORD, "Slay hostile mobs for Coins"),
        BUILDER("Builder", Material.BRICKS, "Place blocks & build structures for Coins");

        public final String displayName;
        public final Material icon;
        public final String description;

        JobType(String displayName, Material icon, String description) {
            this.displayName = displayName;
            this.icon = icon;
            this.description = description;
        }
    }

    public static final class JobProgress {
        public int level = 1;
        public int xp = 0;

        public int nextLevelXp() {
            return 100 + (level - 1) * 75;
        }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final File file;
    private final Map<UUID, Set<JobType>> activeJobs = new ConcurrentHashMap<>();
    private final Map<UUID, Map<JobType, JobProgress>> progress = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastActionBar = new ConcurrentHashMap<>();
    private final Map<String, Boolean> placedRing = Collections.synchronizedMap(new LinkedHashMap<>(2048, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > 2048;
        }
    });

    public JobsManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.file = new File(plugin.getDataFolder(), "jobs.yml");
        load();
    }

    public void load() {
        activeJobs.clear();
        progress.clear();
        if (!file.isFile()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("players");
        if (root == null) return;
        for (String u : root.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(u);
                Set<JobType> set = new LinkedHashSet<>();
                for (String j : root.getStringList(u + ".active")) {
                    try { set.add(JobType.valueOf(j.toUpperCase(Locale.ROOT))); } catch (IllegalArgumentException ignored) { }
                }
                activeJobs.put(uuid, set);
                Map<JobType, JobProgress> pmap = new ConcurrentHashMap<>();
                ConfigurationSection ps = root.getConfigurationSection(u + ".progress");
                if (ps != null) {
                    for (String j : ps.getKeys(false)) {
                        try {
                            JobType jt = JobType.valueOf(j.toUpperCase(Locale.ROOT));
                            JobProgress jp = new JobProgress();
                            jp.level = Math.max(1, ps.getInt(j + ".level", 1));
                            jp.xp = Math.max(0, ps.getInt(j + ".xp", 0));
                            pmap.put(jt, jp);
                        } catch (IllegalArgumentException ignored) { }
                    }
                }
                progress.put(uuid, pmap);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    public synchronized void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (var e : activeJobs.entrySet()) {
            yml.set("players." + e.getKey() + ".active", e.getValue().stream().map(Enum::name).toList());
        }
        for (var e : progress.entrySet()) {
            for (var je : e.getValue().entrySet()) {
                String p = "players." + e.getKey() + ".progress." + je.getKey().name() + ".";
                yml.set(p + "level", je.getValue().level);
                yml.set(p + "xp", je.getValue().xp);
            }
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yml.save(file);
        } catch (IOException ignored) { }
    }

    public int getMaxJobs(Player p) {
        return (p != null && (p.hasPermission("badapple.jobs.vip") || p.hasPermission("badapple.fly"))) ? 3 : 2;
    }

    public boolean toggleJob(Player player, JobType job) {
        Set<JobType> set = activeJobs.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet());
        if (set.remove(job)) {
            save();
            player.sendMessage("§eLeft job: §f" + job.displayName);
            return false;
        }
        int max = getMaxJobs(player);
        if (set.size() >= max) {
            player.sendMessage("§cYou can only hold §f" + max + " §cjobs at once. Leave one first.");
            return false;
        }
        set.add(job);
        save();
        player.sendMessage("§a✔ Joined job: §f" + job.displayName + "§a!");
        return true;
    }

    public void reward(Player player, JobType job, int baseCoins, int xpGain) {
        Set<JobType> set = activeJobs.get(player.getUniqueId());
        if (set == null || !set.contains(job)) return;
        JobProgress jp = progress.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>())
                .computeIfAbsent(job, k -> new JobProgress());
        double mult = 1.0 + Math.min(1.5, (jp.level - 1) * 0.1);
        int coins = Math.max(1, (int) Math.round(baseCoins * mult));
        groupManager.addCoins(player, coins);
        jp.xp += xpGain;
        while (jp.xp >= jp.nextLevelXp()) {
            jp.xp -= jp.nextLevelXp();
            jp.level++;
            player.sendMessage("§6§lJOB LEVEL UP! §f" + job.displayName + " §7is now §eLv." + jp.level + "§7!");
        }
        long now = System.currentTimeMillis();
        if (now - lastActionBar.getOrDefault(player.getUniqueId(), 0L) >= 1500L) {
            lastActionBar.put(player.getUniqueId(), now);
            player.sendActionBar(Component.text("§e+" + coins + " Coins §8│ §a" + job.displayName
                    + " Lv." + jp.level + " §7(" + jp.xp + "/" + jp.nextLevelXp() + " XP)"));
        }
    }

    private static String blockKey(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        placedRing.put(blockKey(event.getBlockPlaced()), Boolean.TRUE);
        reward(event.getPlayer(), JobType.BUILDER, 1, 2);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block b = event.getBlock();
        Material m = b.getType();
        String key = blockKey(b);
        boolean wasPlaced = placedRing.remove(key) != null;

        if (!wasPlaced) {
            int oreCoins = rewardForOre(m);
            if (oreCoins > 0) {
                reward(event.getPlayer(), JobType.MINER, oreCoins, oreCoins * 3);
                return;
            }
            if (m.name().endsWith("_LOG") || m.name().endsWith("_WOOD") || m.name().endsWith("_STEM")) {
                reward(event.getPlayer(), JobType.LUMBERJACK, 2, 4);
                return;
            }
        }
        if (b.getBlockData() instanceof Ageable age && age.getAge() >= age.getMaximumAge()) {
            reward(event.getPlayer(), JobType.FARMER, 2, 5);
        } else if (m == Material.SUGAR_CANE || m == Material.PUMPKIN || m == Material.MELON) {
            if (!wasPlaced) reward(event.getPlayer(), JobType.FARMER, 2, 4);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        if (event.getEntity() instanceof Monster || event.getEntityType() == EntityType.ENDER_DRAGON
                || event.getEntityType() == EntityType.WITHER) {
            reward(killer, JobType.HUNTER, 4, 8);
        }
    }

    public static int rewardForOre(Material m) {
        return switch (m) {
            case DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE, EMERALD_ORE, DEEPSLATE_EMERALD_ORE, ANCIENT_DEBRIS -> 8;
            case GOLD_ORE, DEEPSLATE_GOLD_ORE, REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE, LAPIS_ORE, DEEPSLATE_LAPIS_ORE -> 4;
            case IRON_ORE, DEEPSLATE_IRON_ORE, COPPER_ORE, DEEPSLATE_COPPER_ORE, NETHER_QUARTZ_ORE -> 3;
            case COAL_ORE, DEEPSLATE_COAL_ORE, NETHER_GOLD_ORE -> 2;
            case STONE, DEEPSLATE -> 1;
            default -> 0;
        };
    }

    public void openJobsGui(Player player) {
        Inventory inv = Bukkit.createInventory(new JobsGuiHolder(), 27, "§8Jobs & Careers");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        Set<JobType> active = activeJobs.getOrDefault(player.getUniqueId(), Collections.emptySet());
        Map<JobType, JobProgress> pmap = progress.getOrDefault(player.getUniqueId(), Collections.emptyMap());
        int[] slots = {11, 12, 13, 14, 15};
        JobType[] vals = JobType.values();
        for (int i = 0; i < vals.length; i++) {
            JobType jt = vals[i];
            boolean joined = active.contains(jt);
            JobProgress jp = pmap.getOrDefault(jt, new JobProgress());
            List<String> lore = List.of(
                    "§7" + jt.description,
                    "§7Status: " + (joined ? "§aEMPLOYED" : "§7Available"),
                    "§7Level: §eLv." + jp.level + " §8(" + jp.xp + "/" + jp.nextLevelXp() + " XP)",
                    joined ? "§cClick to leave job" : "§aClick to join job");
            inv.setItem(slots[i], joined
                    ? GuiItemFactory.createGlowingItem(jt.icon, "§a" + jt.displayName, lore)
                    : GuiItemFactory.createItem(jt.icon, "§e" + jt.displayName, lore));
        }

        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 22, player);
        else inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof JobsGuiHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        int slot = event.getSlot();
        if (slot == 22) { player.closeInventory(); return; }
        int idx = slot - 11;
        if (idx >= 0 && idx < JobType.values().length) {
            toggleJob(player, JobType.values()[idx]);
            openJobsGui(player);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly players can manage jobs.");
            return true;
        }
        if (args.length >= 2 && ("join".equalsIgnoreCase(args[0]) || "leave".equalsIgnoreCase(args[0]))) {
            try {
                JobType jt = JobType.valueOf(args[1].toUpperCase(Locale.ROOT));
                toggleJob(p, jt);
            } catch (IllegalArgumentException e) {
                p.sendMessage("§cUnknown job. Options: MINER, LUMBERJACK, FARMER, HUNTER, BUILDER");
            }
            return true;
        }
        MenuNavigation.reset(p);
        openJobsGui(p);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("join", "leave");
        if (args.length == 2) return List.of("miner", "lumberjack", "farmer", "hunter", "builder");
        return Collections.emptyList();
    }

    private static final class JobsGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
