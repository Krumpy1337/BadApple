package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.PermissionManager;
import com.krumpy1337.badapple.Local.Social.AchievementManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Interactive Rank Store & Perks showcase (/store, /ranks) with Coin upgrades and clickable Web Store URL.
 */
public final class RankStoreMenu implements CommandExecutor, Listener, TabCompleter {
    private record RankTier(String groupName, Material icon, String titleColor, int slot, List<String> perks) {}

    private static final List<RankTier> TIERS = List.of(
            new RankTier("Copper", Material.COPPER_INGOT, "§6", 11, List.of(
                    "§7• §fStarter Survival & Lobby access",
                    "§7• §f/myprofile, /f (Friends), /p (Party), /g (Guild)",
                    "§7• §f/tpa, /pay, /bal, /msg, /compass",
                    "§7• §fBase Cosmetics & Collectibles access"
            )),
            new RankTier("Iron", Material.IRON_INGOT, "§f", 12, List.of(
                    "§7• §aAll Copper perks included",
                    "§7• §f/sethome, /home, /warp, /kit",
                    "§7• §bBonus Hat: §fAstronaut Helmet",
                    "§7• §f2x Home & Wardrobe convenience"
            )),
            new RankTier("Gold", Material.GOLD_INGOT, "§e", 13, List.of(
                    "§7• §aAll Iron perks included",
                    "§7• §f/back, /workbench, /hat, /ptime, /pweather",
                    "§7• §dBonus Pet: §fWolf Pup Companion",
                    "§7• §eBonus Gadget: §fConfetti Popper"
            )),
            new RankTier("Emerald", Material.EMERALD, "§a", 14, List.of(
                    "§7• §aAll Gold perks included",
                    "§7• §f/fly (SMP flight), /enderchest, /feed, /near",
                    "§7• §bBonus Outfit: §fEmerald Envoy Suit",
                    "§7• §dBonus Pet: §fAllay Sprite Companion"
            )),
            new RankTier("Diamond", Material.DIAMOND, "§b", 15, List.of(
                    "§7• §aAll Emerald perks included",
                    "§7• §f/nick & Colored Chat (& codes + RGB)",
                    "§7• §f/heal, /anvil, /stonecutter, /loom",
                    "§7• §dBonus Suit: §fChroma Prism RGB + Monarch Crown",
                    "§7• §bBonus Pet: §fBreeze Wisp Companion"
            ))
    );

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final AchievementManager achievementManager;
    private final NamespacedKey rankKey;
    private final Map<UUID, Runnable> backCallbacks = new ConcurrentHashMap<>();

    public RankStoreMenu(BadApple plugin, GroupManager groupManager, AchievementManager achievementManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.achievementManager = achievementManager;
        this.rankKey = new NamespacedKey(plugin, "store_rank_name");
    }

    public void openStore(Player player, Runnable onBack) {
        if (onBack != null) backCallbacks.put(player.getUniqueId(), onBack);
        else backCallbacks.remove(player.getUniqueId());

        String currentGroup = groupManager.getRealGroup(player);
        int currentWeight = groupManager.getGroupWeight(currentGroup);
        int currentCredit = plugin.getConfig().getInt("store.rank-prices." + currentGroup, 0);
        int coins = groupManager.getCoins(player);
        boolean allowCoinUpgrades = plugin.getConfig().getBoolean("store.allow-coin-upgrades", true);
        String storeUrl = plugin.getConfig().getString("store.url", "https://krumpy.xyz/store");

        Inventory inv = Bukkit.createInventory(new StoreHolder(), 54, "§8Rank Store & Perks");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createGlowingItem(Material.NETHER_STAR, "§6Krumpy Realms Rank Store",
                List.of("§7Current Rank: " + groupManager.groupPrefix(currentGroup) + "§f" + currentGroup,
                        "§7Your Balance: §e" + coins + " Coins §8(F2P Credit: §a" + currentCredit + "c§8)",
                        "§7Web Store: §b" + storeUrl)));

        for (RankTier tier : TIERS) {
            int tierWeight = groupManager.getGroupWeight(tier.groupName());
            String prefix = groupManager.groupPrefix(tier.groupName());
            boolean isCurrent = tier.groupName().equalsIgnoreCase(currentGroup);
            boolean isUnlocked = currentWeight <= tierWeight;
            int basePrice = plugin.getConfig().getInt("store.rank-prices." + tier.groupName(), 0);
            int upgradePrice = Math.max(0, basePrice - currentCredit);

            List<String> lore = new ArrayList<>();
            lore.add("§7Prefix Preview: " + (prefix.isEmpty() ? tier.titleColor() + tier.groupName() : prefix + player.getName()));
            lore.add("§8──────────────────");
            lore.addAll(tier.perks());
            lore.add("§8──────────────────");
            if (isCurrent) {
                lore.add("§a✔ YOUR CURRENT RANK");
            } else if (isUnlocked) {
                lore.add("§a✔ INCLUDED IN YOUR RANK");
            } else {
                if (allowCoinUpgrades && basePrice > 0) {
                    if (currentCredit > 0) {
                        lore.add("§7Base Value: §8" + basePrice + " Coins §7(Credit: §a-" + currentCredit + "§7)");
                    }
                    lore.add("§7Upgrade Cost: §e" + upgradePrice + " Coins "
                            + (coins >= upgradePrice ? "§a(Left-click to Unlock!)" : "§c(Need " + (upgradePrice - coins) + " more)"));
                    lore.add("§7F2P Progress: " + progressBar(coins, upgradePrice));
                }
                lore.add("§bRight-click: §fOpen Web Store Page");
            }

            ItemStack item = isCurrent || isUnlocked
                    ? GuiItemFactory.createGlowingItem(tier.icon(), tier.titleColor() + "§l" + tier.groupName() + " Rank", lore)
                    : GuiItemFactory.createItem(tier.icon(), tier.titleColor() + "§l" + tier.groupName() + " Rank", lore);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.getPersistentDataContainer().set(rankKey, PersistentDataType.STRING, tier.groupName());
                item.setItemMeta(meta);
            }
            inv.setItem(tier.slot(), item);
        }

        inv.setItem(29, GuiItemFactory.createItem(Material.AMETHYST_CLUSTER, "§d✦ Beta Tester Rank",
                List.of("§7Prefix: §8[§d✦ Beta§8]",
                        "§7• §fJoin during Maintenance Mode!",
                        "§7• §fIncludes Gold perks + Sculk Visor + Axolotl Pet",
                        "§7• §eAwarded to community beta testers.")));
        double activeMult = groupManager.getCoinMultiplier(player);
        inv.setItem(30, GuiItemFactory.createItem(Material.EXPERIENCE_BOTTLE, "§e1.5x Coin Booster §7(1 Hour)",
                List.of("§7Multiplies Daily & Playtime Coin rewards.",
                        activeMult > 1.0 ? "§aActive Booster: §e" + activeMult + "x" : "§7Cost: §e750 Coins",
                        "§aClick to activate for 1 hour!")));
        inv.setItem(31, GuiItemFactory.createItem(Material.GOLD_BLOCK, "§eVisit Web Store",
                List.of("§7Support the network & unlock ranks,", "§7crates, and exclusive cosmetics!", "§b" + storeUrl, "", "§eClick to send link to chat.")));
        inv.setItem(32, GuiItemFactory.createGlowingItem(Material.DRAGON_BREATH, "§6§l2.0x Coin Booster §7(1 Hour)",
                List.of("§7Double Daily & Playtime Coin rewards!",
                        activeMult > 1.0 ? "§aActive Booster: §e" + activeMult + "x" : "§7Cost: §e1,500 Coins",
                        "§aClick to activate for 1 hour!")));
        inv.setItem(33, GuiItemFactory.createItem(Material.BELL, "§cContent Creator Track",
                List.of("§7Ranks: §5Twitch §7→ §cYouTube §7→ §6✦ Partner",
                        "§7• §fExclusive Creator pets, outfits & gadgets",
                        "§7• §fPartner includes /vanish & Maintenance bypass",
                        "§7• §eApply via Discord / Staff.")));

        if (onBack != null) inv.setItem(48, GuiItemFactory.createBackButton("§7Return to My Profile"));
        else MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof StoreHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        if (slot == 48) {
            Runnable back = backCallbacks.remove(player.getUniqueId());
            if (back != null) back.run();
            return;
        }
        if (slot == 49) {
            player.closeInventory();
            return;
        }
        if (slot == 30 || slot == 32) {
            double mult = slot == 30 ? 1.5 : 2.0;
            int cost = slot == 30 ? 750 : 1500;
            int curCoins = groupManager.getCoins(player);
            if (curCoins < cost) {
                player.sendMessage("§cYou need §e" + cost + " Coins §cto activate a " + mult + "x Coin Booster.");
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                return;
            }
            groupManager.setCoins(player, curCoins - cost);
            groupManager.activateCoinBooster(player, mult, 3_600_000L);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.4f);
            player.sendMessage("§a★ Activated §e" + mult + "x Coin Booster §afor §b1 Hour§a!");
            openStore(player, backCallbacks.get(player.getUniqueId()));
            return;
        }
        if (slot == 31) {
            sendWebStoreLink(player);
            player.closeInventory();
            return;
        }

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        String targetRank = clicked.getItemMeta().getPersistentDataContainer().get(rankKey, PersistentDataType.STRING);
        if (targetRank == null || targetRank.isBlank()) return;

        if (event.getClick().isRightClick()) {
            sendWebStoreLink(player);
            player.closeInventory();
            return;
        }

        if (!plugin.getConfig().getBoolean("store.allow-coin-upgrades", true)) {
            sendWebStoreLink(player);
            return;
        }

        String cur = groupManager.getRealGroup(player);
        int curW = groupManager.getGroupWeight(cur);
        int targetW = groupManager.getGroupWeight(targetRank);
        if (curW <= targetW) {
            player.sendMessage("§aYou already have §e" + targetRank + " §aperks unlocked!");
            return;
        }
        int basePrice = plugin.getConfig().getInt("store.rank-prices." + targetRank, 0);
        if (basePrice <= 0) {
            sendWebStoreLink(player);
            return;
        }
        int credit = plugin.getConfig().getInt("store.rank-prices." + cur, 0);
        int price = Math.max(0, basePrice - credit);
        int coins = groupManager.getCoins(player);
        if (coins < price) {
            player.sendMessage("§cYou need §e" + price + " Coins §cto upgrade to §b" + targetRank + "§c.");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return;
        }
        groupManager.setCoins(player, coins - price);
        groupManager.setGroup(player, targetRank);
        PermissionManager.applyGroupPermissions(player);
        groupManager.TabManager();
        player.sendMessage("§a★ Congratulations! Upgraded your rank to §b" + targetRank + " §afor §e" + price + " Coins§a!");
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.15f);
        if (achievementManager != null) achievementManager.checkBalanceMilestones(player);
        openStore(player, backCallbacks.get(player.getUniqueId()));
    }

    private static String progressBar(int current, int target) {
        if (target <= 0) return "§a■■■■■■■■■■ 100%";
        double pct = Math.min(1.0, Math.max(0.0, current / (double) target));
        int filled = (int) Math.round(pct * 10);
        return "§a" + "■".repeat(filled) + "§7" + "□".repeat(10 - filled) + " §e" + Math.round(pct * 100) + "%";
    }

    private void sendWebStoreLink(Player player) {
        String storeUrl = plugin.getConfig().getString("store.url", "https://krumpy.xyz/store");
        player.sendMessage(Component.text("Store » ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("Click here to open the Rank Store: ", NamedTextColor.GRAY))
                .append(Component.text(storeUrl, NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.openUrl(storeUrl))
                        .hoverEvent(HoverEvent.showText(Component.text("Open " + storeUrl, NamedTextColor.GREEN)))));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        backCallbacks.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open /store.");
            return true;
        }
        MenuNavigation.reset(player);
        openStore(player, null);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private static final class StoreHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }
}
