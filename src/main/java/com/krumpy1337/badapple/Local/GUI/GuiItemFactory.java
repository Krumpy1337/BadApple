package com.krumpy1337.badapple.Local.GUI;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.Collections;
import java.util.List;

public final class GuiItemFactory {
    public static final int[] CONTENT_SLOTS_54 = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    private GuiItemFactory() {}

    public static void fillWithGlass(Inventory inventory, Material material) {
        ItemStack pane = createGlassPane(material);
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (inventory.getItem(slot) == null) inventory.setItem(slot, pane);
        }
    }

    public static void fillBorder(Inventory inventory, Material material) {
        int size = inventory.getSize();
        int rows = size / 9;
        ItemStack pane = createGlassPane(material);
        for (int slot = 0; slot < size; slot++) {
            int row = slot / 9;
            int col = slot % 9;
            if (row == 0 || row == rows - 1 || col == 0 || col == 8) {
                if (inventory.getItem(slot) == null) inventory.setItem(slot, pane);
            }
        }
    }

    public static ItemStack createGlassPane(Material material) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            item.setItemMeta(meta);
        }
        return item;
    }

    public static ItemStack createItem(Material material, String title, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(title);
            meta.setLore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }

    public static ItemStack createGlowingItem(Material material, String title, List<String> lore) {
        ItemStack item = createItem(material, title, lore);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    public static ItemStack createBackButton(String description) {
        return createItem(Material.ARROW, "§9Back", Collections.singletonList(description));
    }

    public static ItemStack createCloseButton() {
        return createItem(Material.BARRIER, "§cClose", Collections.singletonList("§7Close this menu."));
    }

    public static ItemStack createPlayerHead(String ownerName, String title, List<String> lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        if (item.getItemMeta() instanceof SkullMeta skullMeta) {
            skullMeta.setOwningPlayer(Bukkit.getOfflinePlayer(ownerName));
            skullMeta.setDisplayName(title);
            skullMeta.setLore(lore);
            skullMeta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(skullMeta);
            return item;
        }
        return createItem(Material.PLAYER_HEAD, title, lore);
    }
}
