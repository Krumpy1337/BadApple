package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Teleport commands and GUI: /tp, /tpa, /tpaccept, /tpdeny with expiring requests.
 */
public class TpCommand implements CommandExecutor, Listener, TabCompleter {
    private static final String TITLE = "§8Teleport Players";
    private static final long REQUEST_TTL_MS = 60_000L;

    private record TpRequest(UUID requesterId, long createdAt) {}
    private final Map<UUID, TpRequest> pendingRequests = new HashMap<>();

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }

        String name = command.getName().toLowerCase();
        switch (name) {
            case "tp" -> {
                if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.tp")) {
                    player.sendMessage("§cStaff only: you do not have permission to use teleport.");
                    return true;
                }
                if (args.length > 0) {
                    Player target = Bukkit.getPlayerExact(args[0]);
                    if (target == null) {
                        player.sendMessage("§cPlayer not found or not online.");
                        return true;
                    }
                    player.teleport(target.getLocation());
                    player.sendMessage("§aTeleported to §f" + target.getName() + "§a.");
                    return true;
                }
                MenuNavigation.reset(player);
                openMenu(player);
                return true;
            }
            case "tpa" -> {
                if (args.length != 1) {
                    player.sendMessage("§cUsage: /tpa <player>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null) {
                    player.sendMessage("§cPlayer not found or not online.");
                    return true;
                }
                if (target.equals(player)) {
                    player.sendMessage("§cYou cannot send a teleport request to yourself.");
                    return true;
                }
                if (!VanillaOpManager.isEffectiveOp(target) && !target.hasPermission("badapple.tp")) {
                    player.sendMessage("§cThat player is not available for teleport requests.");
                    return true;
                }
                pendingRequests.put(target.getUniqueId(), new TpRequest(player.getUniqueId(), System.currentTimeMillis()));
                target.sendMessage("§a" + player.getName() + " wants to teleport to you. Type §f/tpaccept§a or §f/tpdeny§a (expires in 60s).");
                player.sendMessage("§aTeleport request sent to §f" + target.getName() + "§a.");
                return true;
            }
            case "tpaccept" -> {
                if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.tp")) {
                    player.sendMessage("§cStaff only: you do not have permission to accept teleport requests.");
                    return true;
                }
                TpRequest req = pendingRequests.remove(player.getUniqueId());
                if (req == null || (System.currentTimeMillis() - req.createdAt()) > REQUEST_TTL_MS) {
                    player.sendMessage("§cYou have no active teleport requests.");
                    return true;
                }
                Player requester = Bukkit.getPlayer(req.requesterId());
                if (requester == null) {
                    player.sendMessage("§cThe requesting player is no longer online.");
                    return true;
                }
                requester.teleport(player.getLocation());
                requester.sendMessage("§aYour teleport request was accepted by §f" + player.getName() + "§a.");
                player.sendMessage("§aAccepted §f" + requester.getName() + "§a's teleport request.");
                return true;
            }
            case "tpdeny" -> {
                if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.tp")) {
                    player.sendMessage("§cStaff only: you do not have permission to deny teleport requests.");
                    return true;
                }
                TpRequest req = pendingRequests.remove(player.getUniqueId());
                if (req == null || (System.currentTimeMillis() - req.createdAt()) > REQUEST_TTL_MS) {
                    player.sendMessage("§cYou have no active teleport requests.");
                    return true;
                }
                Player requester = Bukkit.getPlayer(req.requesterId());
                if (requester != null) {
                    requester.sendMessage("§cYour teleport request was denied by §f" + player.getName() + "§c.");
                }
                player.sendMessage("§cDenied the teleport request.");
                return true;
            }
            default -> { return false; }
        }
    }

    public void openMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(new TpHolder(), 54, TITLE);
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        int idx = 0;
        for (Player target : Bukkit.getOnlinePlayers()) {
            if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
            inventory.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], GuiItemFactory.createPlayerHead(
                    target.getName(),
                    "§a" + target.getName(),
                    List.of("§7World: §f" + target.getWorld().getName(), "§eClick to teleport.")));
        }

        if (idx == 0) {
            inventory.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Players Online",
                    Collections.singletonList("§7There are no players connected.")));
        }

        MenuNavigation.placeBackButton(inventory, 48, player);
        inventory.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inventory);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof TpHolder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, item)) return;

        if (event.getSlot() == 49) {
            player.closeInventory();
            return;
        }
        if (item.getType() != Material.PLAYER_HEAD) return;

        String targetName = ChatColor.stripColor(item.getItemMeta().getDisplayName());
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            player.sendMessage("§cThat player is no longer online.");
            openMenu(player);
            return;
        }

        player.teleport(target.getLocation());
        player.sendMessage("§aTeleported to §f" + target.getName() + "§a.");
        player.closeInventory();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> matches = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase().startsWith(args[0].toLowerCase())) matches.add(player.getName());
            }
            return matches;
        }
        return Collections.emptyList();
    }

    private static final class TpHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
