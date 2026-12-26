package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Clean bordered GUI for players to browse, enable, and clear unlocked cosmetics.
 */
public class CosmeticsCommand implements CommandExecutor, Listener, TabCompleter {
    private static final String HUB_TITLE = "§8Cosmetics";
    private static final List<String> ALL_COSMETICS = List.of(
            "trail: ember_run", "trail: mist_vapor", "trail: gold_dust", "trail: emerald_swirl",
            "trail: arc_prism", "trail: aether_aura", "trail: staff_glow",
            "particle: spark_burst", "particle: ring_of_fate", "particle: coin_burst",
            "particle: emerald_bloom", "particle: crystal_bloom", "particle: rainbow_rush", "particle: starfall",
            "wing: copper_wings", "wing: iron_wings", "wing: gold_wings",
            "wing: emerald_wings", "wing: diamond_wings", "wing: staff_wings"
    );
    private final GroupManager groupManager;
    private final NamespacedKey cosmeticKey;

    public CosmeticsCommand() {
        this(new GroupManager());
    }

    public CosmeticsCommand(GroupManager groupManager) {
        this.groupManager = groupManager;
        this.cosmeticKey = new NamespacedKey(BadApple.getPlugin(BadApple.class), "cosmetic_key");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }

        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.cosmetics")) {
            if (player.getWorld() == null || !"lobby".equalsIgnoreCase(player.getWorld().getName())) {
                player.sendMessage("§cYou do not have permission to manage cosmetics.");
                return true;
            }
        }

        MenuNavigation.reset(player);
        openMenu(player);
        return true;
    }

    public void openMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(new CosmeticsHolder("HUB"), 27, HUB_TITLE);
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        List<String> unlocked = groupManager.getPlayerCosmetics(player);
        String active = groupManager.getActiveCosmetic(player);

        if (unlocked.isEmpty()) {
            inventory.setItem(13, GuiItemFactory.createItem(Material.BARRIER, "§cNo Cosmetics Unlocked",
                    Collections.singletonList("§7Your current rank has no cosmetic unlocks.")));
            MenuNavigation.placeBackButton(inventory, 21, player);
            inventory.setItem(22, GuiItemFactory.createCloseButton());
            GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);
            player.openInventory(inventory);
            return;
        }

        long trailCount = unlocked.stream().filter(c -> c.toLowerCase(Locale.ROOT).startsWith("trail:")).count();
        long particleCount = unlocked.stream().filter(c -> c.toLowerCase(Locale.ROOT).startsWith("particle:")).count();
        long wingCount = unlocked.stream().filter(c -> c.toLowerCase(Locale.ROOT).startsWith("wing:")).count();

        inventory.setItem(4, active.isEmpty()
                ? GuiItemFactory.createItem(Material.GRAY_DYE, "§7Active Cosmetic: §fNone",
                Collections.singletonList("§7Choose a category below to equip one."))
                : GuiItemFactory.createGlowingItem(Material.LIME_DYE, "§aActive: §f" + prettyName(active),
                List.of("§7Key: §f" + active, "§7Click §cClear Active §7below to unequip.")));

        inventory.setItem(11, GuiItemFactory.createItem(Material.BLAZE_POWDER, "§6Trails",
                List.of("§7Unlocked: §f" + trailCount, "§eClick to browse trails.")));
        inventory.setItem(13, GuiItemFactory.createItem(Material.FIREWORK_ROCKET, "§eParticles",
                List.of("§7Unlocked: §f" + particleCount, "§eClick to browse particles.")));
        inventory.setItem(15, GuiItemFactory.createItem(Material.PHANTOM_MEMBRANE, "§dWings",
                List.of("§7Unlocked: §f" + wingCount, "§eClick to browse wings.")));

        inventory.setItem(21, GuiItemFactory.createItem(Material.MILK_BUCKET, "§cClear Active",
                Collections.singletonList("§7Disable your active cosmetic.")));
        boolean hidden = groupManager.isCosmeticsHidden(player);
        inventory.setItem(22, GuiItemFactory.createItem(hidden ? Material.ENDER_EYE : Material.FERMENTED_SPIDER_EYE,
                hidden ? "§eParticles: §cHidden" : "§eParticles: §aVisible",
                Collections.singletonList("§7Toggle your cosmetics visibility for FPS.")));
        inventory.setItem(23, GuiItemFactory.createCloseButton());
        MenuNavigation.placeBackButton(inventory, 18, player);
        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);

        player.openInventory(inventory);
    }

    private void openCategoryMenu(Player player, String category) {
        List<String> unlocked = groupManager.getPlayerCosmetics(player);
        List<String> matches = new ArrayList<>();
        String prefix = category.toLowerCase(Locale.ROOT) + ":";
        for (String cosmetic : ALL_COSMETICS) {
            if (cosmetic.startsWith(prefix)) matches.add(cosmetic);
        }
        for (String cosmetic : unlocked) {
            if (cosmetic != null && cosmetic.toLowerCase(Locale.ROOT).startsWith(prefix)
                    && matches.stream().noneMatch(m -> m.equalsIgnoreCase(cosmetic))) {
                matches.add(cosmetic);
            }
        }

        Inventory inventory = Bukkit.createInventory(new CosmeticsHolder(category.toUpperCase(Locale.ROOT)), 54,
                "§8Cosmetics - " + capitalize(category) + "s");
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        if (matches.isEmpty()) {
            inventory.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Cosmetics",
                    Collections.singletonList("§7No cosmetics in this category.")));
        } else {
            int coins = groupManager.getCoins(player);
            int price = "wing".equalsIgnoreCase(category) ? 500 : 250;
            int max = Math.min(matches.size(), GuiItemFactory.CONTENT_SLOTS_54.length);
            for (int i = 0; i < max; i++) {
                String cosmetic = matches.get(i);
                boolean isUnlocked = unlocked.stream().anyMatch(c -> c.equalsIgnoreCase(cosmetic));
                boolean enabled = isUnlocked && groupManager.isCosmeticEnabled(player, cosmetic);
                Material icon = isUnlocked ? resolveIcon(category, cosmetic) : Material.GRAY_DYE;
                String title = isUnlocked
                        ? (enabled ? "§a✔ " : "§f") + prettyName(cosmetic)
                        : "§7\uD83D\uDD12 " + prettyName(cosmetic);
                List<String> lore = isUnlocked
                        ? List.of(
                                enabled ? "§aCurrently Equipped" : "§7Status: §cInactive",
                                enabled ? "§eClick to disable" : "§eClick to equip")
                        : List.of(
                                "§cLocked",
                                "§7Price: §e" + price + " coins §7(You have §a" + coins + "§7)",
                                coins >= price ? "§aClick to purchase & equip!" : "§cNot enough coins.");
                ItemStack item = enabled
                        ? GuiItemFactory.createGlowingItem(icon, title, lore)
                        : GuiItemFactory.createItem(icon, title, lore);
                ItemMeta meta = item.getItemMeta();
                if (meta != null) {
                    meta.getPersistentDataContainer().set(cosmeticKey, PersistentDataType.STRING, cosmetic);
                    item.setItemMeta(meta);
                }
                inventory.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], item);
            }
        }

        inventory.setItem(48, GuiItemFactory.createBackButton("§7Return to cosmetics hub."));
        inventory.setItem(49, GuiItemFactory.createItem(Material.MILK_BUCKET, "§cClear Active",
                Collections.singletonList("§7Unequip your current cosmetic.")));
        inventory.setItem(50, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);

        player.openInventory(inventory);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory topInventory = event.getView().getTopInventory();
        if (!(topInventory.getHolder() instanceof CosmeticsHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != topInventory) return;

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, item)) return;

        int slot = event.getSlot();
        if ("HUB".equals(holder.mode)) {
            switch (slot) {
                case 11 -> openCategoryMenu(player, "trail");
                case 13 -> openCategoryMenu(player, "particle");
                case 15 -> openCategoryMenu(player, "wing");
                case 21 -> {
                    groupManager.setEnabledCosmetics(player, Collections.emptyList());
                    player.sendMessage("§aCleared your active cosmetic.");
                    openMenu(player);
                }
                case 22 -> {
                    boolean next = !groupManager.isCosmeticsHidden(player);
                    groupManager.setCosmeticsHidden(player, next);
                    player.sendMessage(next ? "§eCosmetic particles hidden for you." : "§aCosmetic particles visible again.");
                    openMenu(player);
                }
                case 23 -> player.closeInventory();
                default -> { }
            }
            return;
        }

        if (slot == 48) {
            openMenu(player);
            return;
        }
        if (slot == 49) {
            groupManager.setEnabledCosmetics(player, Collections.emptyList());
            player.sendMessage("§aCleared your active cosmetic.");
            openCategoryMenu(player, holder.mode.toLowerCase(Locale.ROOT));
            return;
        }
        if (slot == 50) {
            player.closeInventory();
            return;
        }

        String cosmetic = item.getItemMeta().getPersistentDataContainer().get(cosmeticKey, PersistentDataType.STRING);
        if (cosmetic == null || cosmetic.isEmpty()) return;

        if (groupManager.getPlayerCosmetics(player).stream().noneMatch(c -> c.equalsIgnoreCase(cosmetic))) {
            int price = cosmetic.toLowerCase(Locale.ROOT).startsWith("wing:") ? 500 : 250;
            int coins = groupManager.getCoins(player);
            if (coins < price) {
                player.sendMessage("§cYou need §e" + price + " coins §cto unlock §f" + prettyName(cosmetic) + "§c.");
                return;
            }
            groupManager.setCoins(player, coins - price);
            groupManager.addUserPermission(player, "cosmetic:" + cosmetic);
            groupManager.setEnabledCosmetics(player, List.of(cosmetic));
            groupManager.TabManager();
            player.sendMessage("§aPurchased & equipped §f" + prettyName(cosmetic) + " §afor §e" + price + " coins§a!");
            openCategoryMenu(player, holder.mode.toLowerCase(Locale.ROOT));
            return;
        }

        boolean wasEnabled = groupManager.isCosmeticEnabled(player, cosmetic);
        groupManager.setEnabledCosmetics(player, wasEnabled ? Collections.emptyList() : List.of(cosmetic));
        player.sendMessage(wasEnabled
                ? "§eDisabled §f" + prettyName(cosmetic) + "§e."
                : "§aEquipped §f" + prettyName(cosmetic) + "§a.");
        openCategoryMenu(player, holder.mode.toLowerCase(Locale.ROOT));
    }

    private Material resolveIcon(String category, String cosmetic) {
        String lower = cosmetic.toLowerCase(Locale.ROOT);
        if (lower.contains("ember") || lower.contains("copper")) return Material.BLAZE_POWDER;
        if (lower.contains("gold") || lower.contains("coin")) return Material.GOLD_INGOT;
        if (lower.contains("emerald")) return Material.EMERALD;
        if (lower.contains("diamond") || lower.contains("prism") || lower.contains("crystal")) return Material.DIAMOND;
        if (lower.contains("iron") || lower.contains("mist")) return Material.IRON_INGOT;
        if (lower.contains("staff") || lower.contains("aether")) return Material.NETHER_STAR;
        return switch (category.toLowerCase(Locale.ROOT)) {
            case "trail" -> Material.FEATHER;
            case "particle" -> Material.FIREWORK_STAR;
            case "wing" -> Material.PHANTOM_MEMBRANE;
            default -> Material.AMETHYST_SHARD;
        };
    }

    private String capitalize(String value) {
        if (value == null || value.isEmpty()) return "";
        return Character.toUpperCase(value.charAt(0)) + value.substring(1).toLowerCase(Locale.ROOT);
    }

    private String prettyName(String cosmetic) {
        if (cosmetic == null || cosmetic.isBlank()) return "Unknown";
        int colon = cosmetic.indexOf(':');
        String raw = colon >= 0 ? cosmetic.substring(colon + 1).trim() : cosmetic.trim();
        String[] parts = raw.split("[_-]");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.length() == 0 ? raw : sb.toString();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private static final class CosmeticsHolder implements InventoryHolder {
        private final String mode;

        private CosmeticsHolder(String mode) {
            this.mode = mode;
        }

        @Override
        public Inventory getInventory() {
            return null;
        }
    }
}
