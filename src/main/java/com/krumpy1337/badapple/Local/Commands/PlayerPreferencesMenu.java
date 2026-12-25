package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Collections;
import java.util.List;

/**
 * Player Preferences GUI opened from the Lobby hotbar cog (slot 8).
 */
public final class PlayerPreferencesMenu implements Listener {
    private final BadApple plugin;
    private final GroupManager groupManager;

    public PlayerPreferencesMenu(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
    }

    public void openMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new PrefHolder(), 27, "§8Player Preferences");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        boolean playersHidden = groupManager.isPlayersHidden(player);
        inv.setItem(10, GuiItemFactory.createItem(playersHidden ? Material.GRAY_DYE : Material.LIME_DYE,
                playersHidden ? "§ePlayers: §cHidden" : "§ePlayers: §aVisible",
                List.of("§7Toggle visibility of other players.", "§eClick to toggle.")));

        boolean cosmeticsHidden = groupManager.isCosmeticsHidden(player);
        inv.setItem(11, GuiItemFactory.createItem(cosmeticsHidden ? Material.BARRIER : Material.FIREWORK_ROCKET,
                cosmeticsHidden ? "§dCosmetics: §cHidden" : "§dCosmetics: §aVisible",
                List.of("§7Hide cosmetic particles for FPS.", "§eClick to toggle.")));

        boolean doubleJump = groupManager.isDoubleJumpEnabled(player);
        inv.setItem(13, GuiItemFactory.createItem(Material.FEATHER,
                doubleJump ? "§bDouble-Jump: §aON" : "§bDouble-Jump: §cOFF",
                List.of("§7Toggle lobby double-jump.", "§eClick to toggle.")));

        boolean allowMsg = groupManager.isPrivateMessagesEnabled(player);
        inv.setItem(15, GuiItemFactory.createItem(Material.PAPER,
                allowMsg ? "§aPrivate Messages: §aON" : "§aPrivate Messages: §cOFF",
                List.of("§7Allow non-staff /msg DMs.", "§eClick to toggle.")));

        boolean speed = groupManager.isLobbySpeedEnabled(player);
        inv.setItem(16, GuiItemFactory.createItem(Material.SUGAR,
                speed ? "§6Lobby Speed Boost: §aON" : "§6Lobby Speed Boost: §cOFF",
                List.of("§7Toggle Speed II in lobby mode.", "§eClick to toggle.")));

        inv.setItem(22, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void applyPlayerVisibility(Player player) {
        boolean hidden = groupManager.isPlayersHidden(player);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(player)) continue;
            if (hidden || VanishManager.isVanished(other)) {
                player.hidePlayer(plugin, other);
            } else {
                player.showPlayer(plugin, other);
            }
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof PrefHolder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        switch (event.getSlot()) {
            case 10 -> {
                boolean next = !groupManager.isPlayersHidden(player);
                groupManager.setPlayersHidden(player, next);
                applyPlayerVisibility(player);
                player.sendMessage(next ? "§ePlayers are now hidden." : "§aPlayers are now visible.");
                openMenu(player);
            }
            case 11 -> {
                boolean next = !groupManager.isCosmeticsHidden(player);
                groupManager.setCosmeticsHidden(player, next);
                player.sendMessage(next ? "§eCosmetic particles hidden." : "§aCosmetic particles visible.");
                openMenu(player);
            }
            case 13 -> {
                boolean next = !groupManager.isDoubleJumpEnabled(player);
                groupManager.setDoubleJumpEnabled(player, next);
                if (player.getGameMode() == GameMode.ADVENTURE) {
                    player.setAllowFlight(next);
                }
                player.sendMessage("§7Lobby double-jump set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 15 -> {
                boolean next = !groupManager.isPrivateMessagesEnabled(player);
                groupManager.setPrivateMessagesEnabled(player, next);
                player.sendMessage("§7Private messages set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 16 -> {
                boolean next = !groupManager.isLobbySpeedEnabled(player);
                groupManager.setLobbySpeedEnabled(player, next);
                if (next && "lobby".equalsIgnoreCase(plugin.getConfig().getString("server.mode", ""))) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, Integer.MAX_VALUE, 1, false, false, false));
                } else {
                    player.removePotionEffect(PotionEffectType.SPEED);
                }
                player.sendMessage("§7Lobby speed boost set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 22 -> player.closeInventory();
            default -> { }
        }
    }

    private static final class PrefHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
