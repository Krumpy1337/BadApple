package com.krumpy1337.badapple.Local.Social;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Cross-server SQL Auction House (/ah, /ah sell <price>) with atomic purchases and Collection Bin.
 */
public final class AuctionHouseManager implements CommandExecutor, Listener, TabCompleter {
    private static final long LISTING_TTL_MS = 48L * 3600L * 1000L;

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final NamespacedKey listingIdKey;

    public AuctionHouseManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.listingIdKey = new NamespacedKey(plugin, "ah_listing_id");
    }

    public void handleRelay(SqlStorage.ChatRecord rec) {
        if (rec == null || rec.message() == null || !rec.message().startsWith("AH_SOLD|")) return;
        String[] parts = rec.message().split("\\|", 4);
        if (parts.length < 4) return;
        String sellerName = parts[1];
        String itemName = parts[2];
        String price = parts[3];
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player seller = Bukkit.getPlayerExact(sellerName);
            if (seller != null) {
                seller.sendMessage("§6[AuctionHouse] §aYour §f" + itemName + " §asold for §e" + price
                        + " Coins§a! Open §e/ah §a-> Collection Bin to claim.");
                seller.playSound(seller.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f);
            }
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use the Auction House.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.ah")) {
            player.sendMessage("§cYou do not have permission to use the Auction House.");
            return true;
        }
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cAuction House requires SQL storage.");
            return true;
        }

        if (args.length >= 1 && "sell".equalsIgnoreCase(args[0])) {
            if (args.length < 2) {
                player.sendMessage("§cUsage: /ah sell <price>");
                return true;
            }
            int price;
            try {
                price = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                player.sendMessage("§cPrice must be a whole number.");
                return true;
            }
            if (price < 1 || price > 10_000_000) {
                player.sendMessage("§cPrice must be between 1 and 10,000,000 Coins.");
                return true;
            }
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.getType() == Material.AIR || hand.getAmount() <= 0) {
                player.sendMessage("§cHold the item you want to auction in your main hand.");
                return true;
            }
            ItemStack toSell = hand.clone();
            player.getInventory().setItemInMainHand(null);

            String itemYaml = serializeItem(toSell);
            String itemName = toSell.getAmount() + "x " + formatMaterial(toSell.getType());
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                long id = sqlStorage.createAuctionListing(
                        player.getUniqueId(), player.getName(), itemYaml, itemName,
                        price, System.currentTimeMillis() + LISTING_TTL_MS);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (id > 0L) {
                        player.sendMessage("§a✔ Listed §f" + itemName + " §aon /ah for §e" + price + " Coins§a!");
                    } else {
                        giveOrDrop(player, toSell);
                        player.sendMessage("§cCould not create auction listing.");
                    }
                });
            });
            return true;
        }

        MenuNavigation.reset(player);
        openBrowse(player, 0);
        return true;
    }

    public void openBrowse(Player player, int page) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.AuctionRecord> active = sqlStorage.loadActiveAuctions(150);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
                int totalPages = Math.max(1, (int) Math.ceil((double) active.size() / perPage));
                int current = Math.max(0, Math.min(page, totalPages - 1));

                Inventory inv = Bukkit.createInventory(new AhHolder("BROWSE", current), 54,
                        "§8Auction House (" + active.size() + ")");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                if (active.isEmpty()) {
                    inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§eNo Active Listings",
                            List.of("§7Hold an item and run:", "§f/ah sell <price>")));
                } else {
                    int start = current * perPage;
                    int end = Math.min(active.size(), start + perPage);
                    for (int i = start; i < end; i++) {
                        var rec = active.get(i);
                        ItemStack display = deserializeItem(rec.itemYaml());
                        if (display == null) display = new ItemStack(Material.PAPER);
                        ItemMeta meta = display.getItemMeta();
                        if (meta != null) {
                            List<String> lore = meta.hasLore() && meta.getLore() != null
                                    ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                            lore.add("§8──────────────────");
                            lore.add("§7Seller: §b" + rec.sellerName());
                            lore.add("§7Price: §e" + rec.price() + " Coins");
                            lore.add(rec.sellerUuid().equals(player.getUniqueId())
                                    ? "§cYour listing (open Collection Bin to cancel)"
                                    : "§aClick to Buy!");
                            meta.setLore(lore);
                            meta.getPersistentDataContainer().set(listingIdKey, PersistentDataType.LONG, rec.id());
                            display.setItemMeta(meta);
                        }
                        inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], display);
                    }
                }

                inv.setItem(45, GuiItemFactory.createItem(Material.CHEST, "§6My Listings & Collection Bin",
                        Collections.singletonList("§eClaim sold Coins, bought items, or cancel listings.")));
                if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
                MenuNavigation.placeBackButton(inv, 48, player);
                inv.setItem(49, GuiItemFactory.createCloseButton());
                inv.setItem(50, GuiItemFactory.createItem(Material.GOLD_INGOT, "§6Balance: §e" + groupManager.getCoins(player) + "c",
                        Collections.singletonList("§7Sell with §f/ah sell <price>")));
                if (current + 1 < totalPages) inv.setItem(53, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                player.openInventory(inv);
            });
        });
    }

    private void openCollectionBin(Player player) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.AuctionRecord> mine = sqlStorage.loadPlayerAuctions(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new AhHolder("BIN", 0), 54, "§8My Listings & Collection Bin");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                if (mine.isEmpty()) {
                    inv.setItem(22, GuiItemFactory.createItem(Material.CHEST, "§7Collection Bin Empty",
                            Collections.singletonList("§7Sold coins, won items & active listings appear here.")));
                } else {
                    int max = Math.min(mine.size(), GuiItemFactory.CONTENT_SLOTS_54.length);
                    for (int i = 0; i < max; i++) {
                        var rec = mine.get(i);
                        ItemStack display = deserializeItem(rec.itemYaml());
                        if (display == null) display = new ItemStack(Material.PAPER);
                        ItemMeta meta = display.getItemMeta();
                        if (meta != null) {
                            List<String> lore = new ArrayList<>();
                            lore.add("§7Price: §e" + rec.price() + " Coins");
                            if (rec.sellerUuid().equals(player.getUniqueId())) {
                                if ("ACTIVE".equals(rec.status())) {
                                    lore.add("§aStatus: ACTIVE");
                                    lore.add("§cClick to Cancel & Reclaim Item");
                                } else if ("SOLD".equals(rec.status()) && !rec.sellerClaimed()) {
                                    lore.add("§aStatus: SOLD to §f" + rec.buyerName());
                                    lore.add("§eClick to Claim +" + rec.price() + " Coins!");
                                } else {
                                    lore.add("§7Status: " + rec.status());
                                    lore.add("§eClick to Reclaim Item");
                                }
                            } else {
                                lore.add("§aPurchased Item!");
                                lore.add("§eClick to Claim Item into Inventory");
                            }
                            meta.setLore(lore);
                            meta.getPersistentDataContainer().set(listingIdKey, PersistentDataType.LONG, rec.id());
                            display.setItemMeta(meta);
                        }
                        inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], display);
                    }
                }

                inv.setItem(49, GuiItemFactory.createBackButton("§7Return to Auction House."));
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                player.openInventory(inv);
            });
        });
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof AhHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR || !clicked.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        int slot = event.getSlot();
        if ("BROWSE".equals(holder.view)) {
            if (slot == 49) { player.closeInventory(); return; }
            if (slot == 45) { openCollectionBin(player); return; }
            if (slot == 47 && holder.page > 0) { openBrowse(player, holder.page - 1); return; }
            if (slot == 53) { openBrowse(player, holder.page + 1); return; }
            Long id = clicked.getItemMeta().getPersistentDataContainer().get(listingIdKey, PersistentDataType.LONG);
            if (id != null && id > 0L) handleBuy(player, id, holder.page);
            return;
        }

        if ("BIN".equals(holder.view)) {
            if (slot == 49) { openBrowse(player, 0); return; }
            Long id = clicked.getItemMeta().getPersistentDataContainer().get(listingIdKey, PersistentDataType.LONG);
            if (id != null && id > 0L) handleBinClaim(player, id);
        }
    }

    private void handleBuy(Player buyer, long id, int page) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.AuctionRecord rec = sqlStorage.getAuction(id);
            if (rec == null || !"ACTIVE".equals(rec.status())) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    buyer.sendMessage("§cThat listing is no longer available.");
                    openBrowse(buyer, page);
                });
                return;
            }
            if (rec.sellerUuid().equals(buyer.getUniqueId())) {
                Bukkit.getScheduler().runTask(plugin, () -> buyer.sendMessage("§cYou cannot buy your own listing."));
                return;
            }
            int coins = groupManager.getCoins(buyer);
            if (coins < rec.price()) {
                Bukkit.getScheduler().runTask(plugin, () -> buyer.sendMessage("§cYou need §e" + rec.price() + " Coins §cto buy this."));
                return;
            }
            if (!sqlStorage.buyAuctionListing(id, buyer.getUniqueId(), buyer.getName(), System.currentTimeMillis())) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    buyer.sendMessage("§cSomeone else just bought that item!");
                    openBrowse(buyer, page);
                });
                return;
            }
            if (sqlStorage.markAuctionItemClaimed(id, buyer.getUniqueId())) {
                if (sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "social", "",
                            buyer.getUniqueId().toString(), buyer.getName(), "", "", "",
                            "AH_SOLD|" + rec.sellerName() + "|" + rec.itemName() + "|" + rec.price());
                }
                Bukkit.getScheduler().runTask(plugin, () -> {
                    groupManager.setCoins(buyer, Math.max(0, groupManager.getCoins(buyer) - rec.price()));
                    ItemStack item = deserializeItem(rec.itemYaml());
                    if (item != null) giveOrDrop(buyer, item);
                    buyer.playSound(buyer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.3f);
                    buyer.sendMessage("§a✔ Bought §f" + rec.itemName() + " §afor §e" + rec.price() + " Coins§a!");
                    Player localSeller = Bukkit.getPlayer(rec.sellerUuid());
                    if (localSeller != null) {
                        localSeller.sendMessage("§6[AuctionHouse] §aYour §f" + rec.itemName() + " §asold for §e" + rec.price() + " Coins§a! Claim in §e/ah§a.");
                    }
                    openBrowse(buyer, page);
                });
            }
        });
    }

    private void handleBinClaim(Player player, long id) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.AuctionRecord rec = sqlStorage.getAuction(id);
            if (rec == null) return;
            if (rec.sellerUuid().equals(player.getUniqueId())) {
                if ("ACTIVE".equals(rec.status())) {
                    if (sqlStorage.cancelAuctionListing(id, player.getUniqueId())
                            && sqlStorage.markAuctionSellerClaimed(id, player.getUniqueId())) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            ItemStack it = deserializeItem(rec.itemYaml());
                            if (it != null) giveOrDrop(player, it);
                            player.sendMessage("§eCancelled listing and reclaimed §f" + rec.itemName() + "§e.");
                            openCollectionBin(player);
                        });
                    }
                } else if ("SOLD".equals(rec.status()) && !rec.sellerClaimed()) {
                    if (sqlStorage.markAuctionSellerClaimed(id, player.getUniqueId())) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            groupManager.addCoins(player, rec.price());
                            groupManager.TabManager();
                            player.sendMessage("§a✔ Claimed §e+" + rec.price() + " Coins §afrom your sale!");
                            openCollectionBin(player);
                        });
                    }
                } else if (!rec.sellerClaimed() && sqlStorage.markAuctionSellerClaimed(id, player.getUniqueId())) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        ItemStack it = deserializeItem(rec.itemYaml());
                        if (it != null) giveOrDrop(player, it);
                        openCollectionBin(player);
                    });
                }
            } else if ("SOLD".equals(rec.status()) && !rec.itemClaimed()
                    && sqlStorage.markAuctionItemClaimed(id, player.getUniqueId())) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    ItemStack it = deserializeItem(rec.itemYaml());
                    if (it != null) giveOrDrop(player, it);
                    player.sendMessage("§a✔ Claimed §f" + rec.itemName() + "§a!");
                    openCollectionBin(player);
                });
            }
        });
    }

    private static String serializeItem(ItemStack item) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("item", item);
        return y.saveToString();
    }

    private static ItemStack deserializeItem(String yamlStr) {
        if (yamlStr == null || yamlStr.isBlank()) return null;
        try {
            return YamlConfiguration.loadConfiguration(new StringReader(yamlStr)).getItemStack("item");
        } catch (Exception e) {
            return null;
        }
    }

    private static String formatMaterial(Material mat) {
        String[] parts = mat.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        var left = player.getInventory().addItem(item);
        for (ItemStack drop : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), drop);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("sell");
        return Collections.emptyList();
    }

    private static final class AhHolder implements InventoryHolder {
        private final String view;
        private final int page;
        private AhHolder(String view, int page) { this.view = view; this.page = page; }
        @Override
        public Inventory getInventory() { return null; }
    }
}
