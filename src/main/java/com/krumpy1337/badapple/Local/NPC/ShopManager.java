package com.krumpy1337.badapple.Local.NPC;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages configurable Coin-backed Shopkeepers (shops.yml + optional SQL template sync) and player shop GUIs.
 */
public final class ShopManager implements Listener {
    public record ShopEntry(ItemStack item, int buyPrice, int sellPrice) {}

    public static final class ShopDefinition {
        private final String id;
        private String title;
        private final List<ShopEntry> entries = new ArrayList<>();

        public ShopDefinition(String id, String title) {
            this.id = id.trim().toLowerCase(Locale.ROOT);
            this.title = (title == null || title.isBlank()) ? "&8Shop: " + id : title;
        }

        public String getId() { return id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title == null ? id : title; }
        public List<ShopEntry> getEntries() { return entries; }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final File file;
    private final Map<String, ShopDefinition> shops = new ConcurrentHashMap<>();

    public ShopManager(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.file = new File(plugin.getDataFolder(), "shops.yml");
        load();
    }

    public void load() {
        shops.clear();
        if (!file.isFile()) {
            seedDefaults();
            save();
        } else {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection root = yaml.getConfigurationSection("shops");
            if (root != null) {
                for (String id : root.getKeys(false)) {
                    ConfigurationSection sec = root.getConfigurationSection(id);
                    if (sec != null) {
                        ShopDefinition def = parseShopSection(id, sec);
                        shops.put(def.getId(), def);
                    }
                }
            }
        }
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            Map<String, String> remote = sqlStorage.loadSharedTemplates("shop");
            for (var entry : remote.entrySet()) {
                if (entry.getValue() == null || entry.getValue().isBlank()) continue;
                YamlConfiguration y = YamlConfiguration.loadConfiguration(new StringReader(entry.getValue()));
                ShopDefinition def = parseShopSection(entry.getKey(), y);
                shops.put(def.getId(), def);
            }
        }
    }

    private ShopDefinition parseShopSection(String id, ConfigurationSection sec) {
        ShopDefinition def = new ShopDefinition(id, sec.getString("title", "&8Shop: " + id));
        ConfigurationSection itemsSec = sec.getConfigurationSection("items");
        if (itemsSec != null) {
            for (String k : itemsSec.getKeys(false)) {
                ConfigurationSection is = itemsSec.getConfigurationSection(k);
                if (is == null) continue;
                ItemStack stack = is.getItemStack("item");
                if (stack == null || stack.getType() == Material.AIR) continue;
                int buy = Math.max(0, is.getInt("buy", 0));
                int sell = Math.max(0, is.getInt("sell", 0));
                def.getEntries().add(new ShopEntry(stack, buy, sell));
            }
        }
        return def;
    }

    private void seedDefaults() {
        ShopDefinition general = new ShopDefinition("general_store", "&8General Store");
        general.getEntries().add(new ShopEntry(new ItemStack(Material.OAK_LOG, 16), 40, 15));
        general.getEntries().add(new ShopEntry(new ItemStack(Material.STONE_BRICKS, 32), 60, 20));
        general.getEntries().add(new ShopEntry(new ItemStack(Material.COOKED_BEEF, 16), 50, 15));
        general.getEntries().add(new ShopEntry(new ItemStack(Material.TORCH, 32), 25, 5));
        general.getEntries().add(new ShopEntry(new ItemStack(Material.IRON_PICKAXE, 1), 150, 40));
        general.getEntries().add(new ShopEntry(new ItemStack(Material.GOLDEN_APPLE, 1), 250, 80));
        shops.put(general.getId(), general);

        ShopDefinition rare = new ShopDefinition("rare_merchant", "&5Rare Merchant");
        rare.getEntries().add(new ShopEntry(new ItemStack(Material.ENDER_PEARL, 4), 200, 60));
        rare.getEntries().add(new ShopEntry(new ItemStack(Material.EXPERIENCE_BOTTLE, 16), 300, 75));
        rare.getEntries().add(new ShopEntry(new ItemStack(Material.DIAMOND, 1), 500, 200));
        rare.getEntries().add(new ShopEntry(new ItemStack(Material.WIND_CHARGE, 8), 250, 50));
        rare.getEntries().add(new ShopEntry(new ItemStack(Material.TOTEM_OF_UNDYING, 1), 5000, 1000));
        shops.put(rare.getId(), rare);
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (ShopDefinition def : shops.values()) {
            ConfigurationSection sec = yaml.createSection("shops." + def.getId());
            writeShopSection(def, sec);
        }
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ignored) { }
    }

    public void syncTemplateToSql(ShopDefinition def) {
        if (sqlStorage == null || !sqlStorage.isEnabled() || def == null) return;
        YamlConfiguration yaml = new YamlConfiguration();
        writeShopSection(def, yaml);
        sqlStorage.saveSharedTemplate("shop", def.getId(), yaml.saveToString());
    }

    private void writeShopSection(ShopDefinition def, ConfigurationSection sec) {
        sec.set("title", def.getTitle());
        ConfigurationSection items = sec.createSection("items");
        for (int i = 0; i < def.getEntries().size(); i++) {
            ShopEntry e = def.getEntries().get(i);
            ConfigurationSection es = items.createSection(String.valueOf(i));
            es.set("item", e.item());
            es.set("buy", e.buyPrice());
            es.set("sell", e.sellPrice());
        }
    }

    public List<ShopDefinition> getAllShops() {
        List<ShopDefinition> list = new ArrayList<>(shops.values());
        list.sort((a, b) -> a.getId().compareToIgnoreCase(b.getId()));
        return list;
    }

    public ShopDefinition getShop(String id) {
        if (id == null) return null;
        return shops.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public ShopDefinition createShop(String id) {
        String clean = id.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (clean.isEmpty()) clean = "shop_" + (shops.size() + 1);
        ShopDefinition def = new ShopDefinition(clean, "&8" + clean);
        shops.put(clean, def);
        save();
        syncTemplateToSql(def);
        return def;
    }

    public boolean deleteShop(String id) {
        if (id == null) return false;
        String clean = id.trim().toLowerCase(Locale.ROOT);
        ShopDefinition removed = shops.remove(clean);
        if (removed != null) {
            save();
            if (sqlStorage != null && sqlStorage.isEnabled()) {
                sqlStorage.deleteSharedTemplate("shop", clean);
            }
            return true;
        }
        return false;
    }

    public void reloadFromSql() {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Map<String, String> remote = sqlStorage.loadSharedTemplates("shop");
        for (var entry : remote.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isBlank()) continue;
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new StringReader(entry.getValue()));
            ShopDefinition def = parseShopSection(entry.getKey(), y);
            shops.put(def.getId(), def);
        }
    }

    public void openShop(Player player, String shopId) {
        ShopDefinition def = getShop(shopId);
        if (def == null) {
            player.sendMessage("§cThis shopkeeper's shop ('" + shopId + "') does not exist.");
            return;
        }
        Inventory inv = Bukkit.createInventory(new ShopHolder(def.getId()), 54,
                com.krumpy1337.badapple.Global.TextUtil.toLegacySection(def.getTitle()));
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int balance = groupManager.getCoins(player);
        inv.setItem(4, GuiItemFactory.createItem(Material.GOLD_INGOT,
                "§6Your Balance: §e" + balance + " Coins",
                List.of("§7Left-click item: §aBuy 1x", "§7Shift+Left-click: §aBuy 8x", "§7Right-click: §eSell 1x §7| §eShift+Right: Sell All")));

        List<ShopEntry> entries = def.getEntries();
        for (int i = 0; i < entries.size() && i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
            ShopEntry e = entries.get(i);
            ItemStack display = e.item().clone();
            ItemMeta meta = display.getItemMeta();
            if (meta != null) {
                List<String> lore = meta.hasLore() && meta.getLore() != null
                        ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                lore.add("§8──────────────────");
                if (e.buyPrice() > 0) {
                    lore.add("§aBuy Price: §e" + e.buyPrice() + " Coins §7(Left-click / Shift x8)");
                } else {
                    lore.add("§8Not for sale (buy disabled)");
                }
                if (e.sellPrice() > 0) {
                    lore.add("§bSell Value: §e" + e.sellPrice() + " Coins §7(Right-click / Shift All)");
                }
                meta.setLore(lore);
                display.setItemMeta(meta);
            }
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], display);
        }

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onShopClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof ShopHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        if (slot == 49) {
            player.closeInventory();
            return;
        }
        ShopDefinition def = getShop(holder.shopId);
        if (def == null) {
            player.closeInventory();
            return;
        }

        int entryIdx = -1;
        for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
            if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot) {
                entryIdx = i;
                break;
            }
        }
        if (entryIdx < 0 || entryIdx >= def.getEntries().size()) return;

        ShopEntry entry = def.getEntries().get(entryIdx);
        ClickType click = event.getClick();
        boolean isRight = click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT;
        boolean isShift = click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT;

        if (!isRight) {
            if (entry.buyPrice() <= 0) {
                player.sendMessage(Component.text("This item cannot be purchased.", NamedTextColor.RED));
                return;
            }
            int mult = isShift && entry.item().getMaxStackSize() > 1 ? 8 : 1;
            int cost = entry.buyPrice() * mult;
            int bal = groupManager.getCoins(player);
            if (bal < cost) {
                player.sendMessage(Component.text("Not enough coins! Need " + cost + " Coins.", NamedTextColor.RED));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                return;
            }
            groupManager.setCoins(player, bal - cost);
            for (int m = 0; m < mult; m++) {
                Map<Integer, ItemStack> overflow = player.getInventory().addItem(entry.item().clone());
                for (ItemStack drop : overflow.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), drop);
                }
            }
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.25f);
            player.sendMessage(Component.text("Purchased " + (entry.item().getAmount() * mult) + "x "
                    + entry.item().getType().name() + " for " + cost + " Coins.", NamedTextColor.GREEN));
            openShop(player, def.getId());
        } else {
            if (entry.sellPrice() <= 0) {
                player.sendMessage(Component.text("This shopkeeper does not buy that item.", NamedTextColor.RED));
                return;
            }
            int unitSize = Math.max(1, entry.item().getAmount());
            int totalFound = 0;
            ItemStack[] contents = player.getInventory().getStorageContents();
            for (ItemStack item : contents) {
                if (item != null && item.isSimilar(entry.item())) {
                    totalFound += item.getAmount();
                }
            }
            if (totalFound < unitSize) {
                player.sendMessage(Component.text("You need at least " + unitSize + "x " + entry.item().getType().name() + " to sell.", NamedTextColor.RED));
                return;
            }
            int batchesToSell = isShift ? (totalFound / unitSize) : 1;
            int itemsToRemove = batchesToSell * unitSize;
            int earned = batchesToSell * entry.sellPrice();

            for (int i = 0; i < contents.length && itemsToRemove > 0; i++) {
                ItemStack item = contents[i];
                if (item != null && item.isSimilar(entry.item())) {
                    int take = Math.min(itemsToRemove, item.getAmount());
                    item.setAmount(item.getAmount() - take);
                    if (item.getAmount() <= 0) contents[i] = null;
                    itemsToRemove -= take;
                }
            }
            player.getInventory().setStorageContents(contents);
            groupManager.addCoins(player, earned);
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
            player.sendMessage(Component.text("Sold " + (batchesToSell * unitSize) + "x "
                    + entry.item().getType().name() + " for +" + earned + " Coins.", NamedTextColor.GOLD));
            openShop(player, def.getId());
        }
    }

    private static final class ShopHolder implements InventoryHolder {
        private final String shopId;
        private ShopHolder(String shopId) { this.shopId = shopId; }
        @Override public Inventory getInventory() { return null; }
    }
}
