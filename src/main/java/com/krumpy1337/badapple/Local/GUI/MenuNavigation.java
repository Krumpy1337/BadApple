package com.krumpy1337.badapple.Local.GUI;

import com.krumpy1337.badapple.BadApple;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player GUI breadcrumb stack so every menu opened from another menu displays a fluid Back button.
 */
public final class MenuNavigation implements Listener {
    private static final int MAX_DEPTH = 12;
    private static final Map<UUID, Deque<NavEntry>> STACKS = new ConcurrentHashMap<>();

    public record NavEntry(String label, Runnable reopen) {}

    private static NamespacedKey backKey() {
        return new NamespacedKey(BadApple.getPlugin(BadApple.class), "badapple_nav_back");
    }

    public static void reset(Player player) {
        if (player != null) STACKS.remove(player.getUniqueId());
    }

    public static void reset(UUID uuid) {
        if (uuid != null) STACKS.remove(uuid);
    }

    public static void push(UUID uuid, String currentMenuLabel, Runnable reopenCurrent) {
        if (uuid == null || reopenCurrent == null) return;
        Deque<NavEntry> stack = STACKS.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        while (stack.size() >= MAX_DEPTH) {
            stack.removeLast();
        }
        String label = (currentMenuLabel == null || currentMenuLabel.isBlank()) ? "Previous Menu" : currentMenuLabel;
        stack.push(new NavEntry(label, reopenCurrent));
    }

    public static void navigate(Player player, String currentMenuLabel, Runnable reopenCurrent, Runnable openNext) {
        if (player == null) return;
        push(player.getUniqueId(), currentMenuLabel, reopenCurrent);
        if (openNext != null) openNext.run();
    }

    public static boolean hasBack(Player player) {
        return player != null && hasBack(player.getUniqueId());
    }

    public static boolean hasBack(UUID uuid) {
        if (uuid == null) return false;
        Deque<NavEntry> stack = STACKS.get(uuid);
        return stack != null && !stack.isEmpty();
    }

    public static String peekLabel(Player player) {
        return player == null ? "" : peekLabel(player.getUniqueId());
    }

    public static String peekLabel(UUID uuid) {
        if (uuid == null) return "";
        Deque<NavEntry> stack = STACKS.get(uuid);
        if (stack == null || stack.isEmpty()) return "";
        return stack.peek().label();
    }

    public static NavEntry pop(UUID uuid) {
        if (uuid == null) return null;
        Deque<NavEntry> stack = STACKS.get(uuid);
        if (stack == null || stack.isEmpty()) return null;
        NavEntry entry = stack.pop();
        if (stack.isEmpty()) STACKS.remove(uuid);
        return entry;
    }

    public static boolean popBack(Player player) {
        if (player == null) return false;
        NavEntry entry = pop(player.getUniqueId());
        if (entry == null) return false;
        entry.reopen().run();
        return true;
    }

    public static void placeBackButton(Inventory inv, int slot, Player player) {
        if (inv == null || player == null || !hasBack(player)) return;
        ItemStack btn = GuiItemFactory.createBackButton("§7Return to §f" + peekLabel(player));
        ItemMeta meta = btn.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(backKey(), PersistentDataType.STRING, "1");
            btn.setItemMeta(meta);
        }
        inv.setItem(slot, btn);
    }

    public static boolean handleBackClick(Player player, ItemStack clicked) {
        if (player == null || clicked == null || !clicked.hasItemMeta()) return false;
        if (!clicked.getItemMeta().getPersistentDataContainer().has(backKey(), PersistentDataType.STRING)) {
            return false;
        }
        return popBack(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        STACKS.remove(event.getPlayer().getUniqueId());
    }
}
