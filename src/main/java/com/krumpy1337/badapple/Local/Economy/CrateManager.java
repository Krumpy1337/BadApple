package com.krumpy1337.badapple.Local.Economy;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Claims.ClaimManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Virtual & Physical Lobby Reward Crates (/crates) with animated rolling reel GUI.
 */
public final class CrateManager implements CommandExecutor, TabCompleter, Listener {
    public enum CrateTier {
        DAILY("Daily Crate", Material.CHEST, "§a", 150, 400),
        QUEST("Quest Crate", Material.ENDER_CHEST, "§b", 350, 900),
        MYTHIC("Mythic Crate", Material.SHULKER_BOX, "§d", 900, 2500);

        public final String displayName;
        public final Material icon;
        public final String color;
        public final int minCoins;
        public final int maxCoins;

        CrateTier(String displayName, Material icon, String color, int minCoins, int maxCoins) {
            this.displayName = displayName;
            this.icon = icon;
            this.color = color;
            this.minCoins = minCoins;
            this.maxCoins = maxCoins;
        }
    }

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final File file;
    private final Map<String, CrateTier> crateBlocks = new ConcurrentHashMap<>();
    private final Map<UUID, Map<CrateTier, Integer>> localKeys = new ConcurrentHashMap<>();
    private ClaimManager claimManager;

    public CrateManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.file = new File(plugin.getDataFolder(), "crates.yml");
        load();
    }

    public void setClaimManager(ClaimManager claimManager) {
        this.claimManager = claimManager;
    }

    public void load() {
        crateBlocks.clear();
        localKeys.clear();
        if (!file.isFile()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection blocks = yml.getConfigurationSection("blocks");
        if (blocks != null) {
            for (String key : blocks.getKeys(false)) {
                try { crateBlocks.put(key, CrateTier.valueOf(blocks.getString(key, "DAILY"))); }
                catch (IllegalArgumentException ignored) { }
            }
        }
        ConfigurationSection keys = yml.getConfigurationSection("keys");
        if (keys != null) {
            for (String u : keys.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(u);
                    Map<CrateTier, Integer> map = new ConcurrentHashMap<>();
                    for (CrateTier t : CrateTier.values()) {
                        int val = keys.getInt(u + "." + t.name(), 0);
                        if (val > 0) map.put(t, val);
                    }
                    localKeys.put(uuid, map);
                } catch (IllegalArgumentException ignored) { }
            }
        }
    }

    public synchronized void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (var e : crateBlocks.entrySet()) yml.set("blocks." + e.getKey(), e.getValue().name());
        for (var e : localKeys.entrySet()) {
            for (var te : e.getValue().entrySet()) {
                if (te.getValue() > 0) yml.set("keys." + e.getKey() + "." + te.getKey().name(), te.getValue());
            }
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yml.save(file);
        } catch (IOException ignored) { }
    }

    private String sqlKey(UUID uuid, CrateTier tier) {
        return "crate_key:" + uuid + ":" + tier.name();
    }

    public int getKeys(UUID uuid, CrateTier tier) {
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            String raw = sqlStorage.getSetting(sqlKey(uuid, tier));
            if (raw != null && !raw.isBlank()) {
                try { return Math.max(0, Integer.parseInt(raw.trim())); } catch (NumberFormatException ignored) { }
            }
        }
        return localKeys.getOrDefault(uuid, Collections.emptyMap()).getOrDefault(tier, 0);
    }

    public void addKeys(UUID uuid, CrateTier tier, int amount) {
        if (uuid == null || tier == null || amount == 0) return;
        int next = Math.max(0, getKeys(uuid, tier) + amount);
        localKeys.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(tier, next);
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.setSetting(sqlKey(uuid, tier), String.valueOf(next));
        }
        save();
    }

    public void openCratesGui(Player player) {
        Inventory inv = Bukkit.createInventory(new CratesGuiHolder(), 27, "§8Reward Crates Vault");
        GuiItemFactory.fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE);

        int[] slots = {11, 13, 15};
        CrateTier[] tiers = CrateTier.values();
        for (int i = 0; i < tiers.length; i++) {
            CrateTier t = tiers[i];
            int count = getKeys(player.getUniqueId(), t);
            inv.setItem(slots[i], GuiItemFactory.createItem(t.icon, t.color + "§l" + t.displayName,
                    List.of("§7Your Keys: §e" + count,
                            "§7Coin Jackpot: §6" + t.minCoins + " - " + t.maxCoins + " Coins",
                            "§7Bonus: §a+1 Claim Slot §7or §dKey Upgrade",
                            count > 0 ? "§aClick to roll!" : "§7Earn keys via /daily & /quests!")));
        }

        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 22, player);
        else inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    public void rollCrate(Player player, CrateTier tier) {
        int have = getKeys(player.getUniqueId(), tier);
        if (have <= 0) {
            player.sendMessage("§cYou have 0 " + tier.displayName + " keys! Earn keys from /daily and /quests.");
            return;
        }
        addKeys(player.getUniqueId(), tier, -1);

        Inventory reel = Bukkit.createInventory(new ReelGuiHolder(), 27, "§8Opening " + tier.displayName + "...");
        GuiItemFactory.fillBorder(reel, Material.GRAY_STAINED_GLASS_PANE);
        reel.setItem(4, GuiItemFactory.createGlowingItem(Material.HOPPER, "§e▼ WINNER ▼", List.of()));
        player.openInventory(reel);

        Material[] pool = {Material.GOLD_INGOT, Material.EMERALD, Material.DIAMOND, Material.NETHER_STAR, Material.GRASS_BLOCK};
        final int[] step = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!player.isOnline()) { task.cancel(); return; }
            step[0]++;
            for (int s = 10; s <= 16; s++) {
                Material m = pool[ThreadLocalRandom.current().nextInt(pool.length)];
                reel.setItem(s, GuiItemFactory.createItem(m, "§eRolling...", List.of()));
            }
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.3f);
            if (step[0] >= 10) {
                task.cancel();
                awardCratePrize(player, tier, reel);
            }
        }, 2L, 3L);
    }

    private void awardCratePrize(Player player, CrateTier tier, Inventory reel) {
        int roll = ThreadLocalRandom.current().nextInt(100);
        String msg;
        ItemStack winItem;
        if (roll < 15 && claimManager != null) {
            claimManager.addBonusChunks(player.getUniqueId(), 1);
            msg = "§a✔ +1 Bonus Land Claim Chunk!";
            winItem = GuiItemFactory.createGlowingItem(Material.GRASS_BLOCK, msg, List.of("§7Added permanently to /claim!"));
        } else if (roll < 28 && tier != CrateTier.MYTHIC) {
            CrateTier up = tier == CrateTier.DAILY ? CrateTier.QUEST : CrateTier.MYTHIC;
            addKeys(player.getUniqueId(), up, 1);
            msg = "§d✔ Upgraded to +1 " + up.displayName + " Key!";
            winItem = GuiItemFactory.createGlowingItem(Material.NETHER_STAR, msg, List.of("§7Check /crates!"));
        } else {
            int coins = ThreadLocalRandom.current().nextInt(tier.minCoins, tier.maxCoins + 1);
            groupManager.addCoins(player, coins);
            msg = "§6✔ +" + coins + " Coins!";
            winItem = GuiItemFactory.createGlowingItem(Material.GOLD_BLOCK, msg, List.of("§7Added to your /bal!"));
        }
        reel.setItem(13, winItem);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        player.sendMessage(tier.color + "§l[" + tier.displayName + "] " + msg);
    }

    private static String blockKey(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    @EventHandler
    public void onCrateBlockClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) return;
        CrateTier tier = crateBlocks.get(blockKey(event.getClickedBlock()));
        if (tier == null) return;
        event.setCancelled(true);
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            rollCrate(event.getPlayer(), tier);
        } else if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            openCratesGui(event.getPlayer());
        }
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof ReelGuiHolder) {
            event.setCancelled(true);
            return;
        }
        if (!(top.getHolder() instanceof CratesGuiHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        switch (event.getSlot()) {
            case 11 -> rollCrate(player, CrateTier.DAILY);
            case 13 -> rollCrate(player, CrateTier.QUEST);
            case 15 -> rollCrate(player, CrateTier.MYTHIC);
            case 22 -> player.closeInventory();
            default -> { }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 3 && "givekey".equalsIgnoreCase(args[0])) {
            if (!(sender instanceof Player p) || p.hasPermission("badapple.crates.admin")
                    || p.hasPermission("badapple.admin") || VanillaOpManager.isEffectiveOp(sender)) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage("§cPlayer must be online."); return true; }
                CrateTier tier;
                try { tier = CrateTier.valueOf(args[2].toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException e) { sender.sendMessage("§cTiers: DAILY, QUEST, MYTHIC"); return true; }
                int amt = args.length >= 4 ? Math.max(1, Integer.parseInt(args[3])) : 1;
                addKeys(target.getUniqueId(), tier, amt);
                sender.sendMessage("§aGave §f" + amt + "x " + tier.displayName + " §akey to §b" + target.getName() + "§a.");
                target.sendMessage("§d✔ Received §f" + amt + "x " + tier.displayName + " §dkey! Open with §e/crates§d.");
                return true;
            }
            sender.sendMessage("§cAdmin permission required.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open /crates.");
            return true;
        }
        if (args.length >= 2 && "setblock".equalsIgnoreCase(args[0])) {
            if (!player.hasPermission("badapple.crates.admin") && !player.hasPermission("badapple.admin")
                    && !VanillaOpManager.isEffectiveOp(player)) {
                player.sendMessage("§cAdmin permission required.");
                return true;
            }
            Block target = player.getTargetBlockExact(6);
            if (target == null) { player.sendMessage("§cLook at a block within 6 blocks."); return true; }
            try {
                CrateTier tier = CrateTier.valueOf(args[1].toUpperCase(Locale.ROOT));
                crateBlocks.put(blockKey(target), tier);
                save();
                player.sendMessage("§a✔ Bound target block as a §f" + tier.displayName + "§a!");
            } catch (IllegalArgumentException e) {
                player.sendMessage("§cTiers: DAILY, QUEST, MYTHIC");
            }
            return true;
        }
        MenuNavigation.reset(player);
        openCratesGui(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("setblock", "givekey");
        if (args.length == 2 && "setblock".equalsIgnoreCase(args[0])) return List.of("DAILY", "QUEST", "MYTHIC");
        if (args.length == 3 && "givekey".equalsIgnoreCase(args[0])) return List.of("DAILY", "QUEST", "MYTHIC");
        return Collections.emptyList();
    }

    private static final class CratesGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }

    private static final class ReelGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
