package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Staff-only player profile GUI triggered by right-clicking a player or running /profile <player>.
 */
public final class PlayerProfileMenu implements CommandExecutor, Listener, TabCompleter {
    private final GroupManager groupManager;
    private final GroupMenuCommand groupMenuCommand;
    private final PunishMenuCommand punishMenuCommand;

    public PlayerProfileMenu(GroupManager groupManager, GroupMenuCommand groupMenuCommand, PunishMenuCommand punishMenuCommand) {
        this.groupManager = groupManager;
        this.groupMenuCommand = groupMenuCommand;
        this.punishMenuCommand = punishMenuCommand;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player staff)) {
            sender.sendMessage("§cOnly players can open the player profile GUI.");
            return true;
        }
        if (!groupManager.isStaff(staff)) {
            staff.sendMessage("§cStaff only: you do not have permission to inspect players.");
            return true;
        }
        if (args.length < 1) {
            staff.sendMessage("§cUsage: /profile <player>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            staff.sendMessage("§cPlayer not found or not online.");
            return true;
        }
        MenuNavigation.reset(staff);
        openProfile(staff, target);
        return true;
    }

    @EventHandler
    public void onPlayerRightClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(event.getRightClicked() instanceof Player target)) return;
        if (target.hasMetadata("NPC")) return;

        Player staff = event.getPlayer();
        if (!groupManager.isStaff(staff)) return;

        event.setCancelled(true);
        MenuNavigation.reset(staff);
        openProfile(staff, target);
    }

    public void openProfile(Player staff, Player target) {
        Inventory inv = Bukkit.createInventory(new ProfileHolder(target.getName()), 27, "§8Profile: " + target.getName());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        String group = groupManager.getGroup(target);
        boolean muted = groupManager.isMuted(target);
        boolean vanished = VanishManager.isVanished(target);
        boolean fly = target.getAllowFlight();

        inv.setItem(4, GuiItemFactory.createPlayerHead(target.getName(), "§b" + target.getName(), List.of(
                "§7UUID: §8" + target.getUniqueId(),
                "§7Group: §f" + group + " §7| Coins: §a" + groupManager.getCoins(target),
                "§7Ping: §f" + target.getPing() + "ms §7| World: §f" + target.getWorld().getName(),
                "§7HP: §c" + (int) Math.ceil(target.getHealth()) + " §7| Food: §6" + target.getFoodLevel() + " §7| Mode: §f" + target.getGameMode().name(),
                "§7Muted: " + (muted ? "§cYes" : "§aNo") + " §7| Vanished: " + (vanished ? "§aYes" : "§7No") + " §7| Fly: " + (fly ? "§aON" : "§7OFF")
        )));

        inv.setItem(10, GuiItemFactory.createItem(Material.NAME_TAG, "§aGroup & Ranks",
                Collections.singletonList("§eManage " + target.getName() + "'s group, suffix & perms.")));
        inv.setItem(11, GuiItemFactory.createItem(Material.IRON_AXE, "§cPunish & History",
                Collections.singletonList("§eKick, temp-ban, temp-mute, or view history.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.CHEST, "§eInspect Inventory",
                Collections.singletonList("§eView " + target.getName() + "'s live inventory.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.ENDER_CHEST, "§dInspect Ender Chest",
                Collections.singletonList("§eView " + target.getName() + "'s Ender Chest.")));
        inv.setItem(14, GuiItemFactory.createItem(Material.FEATHER, fly ? "§bFly: §aON" : "§bFly: §cOFF",
                Collections.singletonList("§eClick to toggle flight for " + target.getName() + ".")));
        inv.setItem(15, GuiItemFactory.createItem(Material.GOLDEN_APPLE, "§aHeal & Feed",
                Collections.singletonList("§eRestore health and hunger.")));
        inv.setItem(16, GuiItemFactory.createItem(Material.ENDER_PEARL, "§6Summon Here",
                Collections.singletonList("§eTeleport " + target.getName() + " to you.")));

        MenuNavigation.placeBackButton(inv, 21, staff);
        inv.setItem(22, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        staff.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player staff)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof ProfileHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(staff, event.getCurrentItem())) return;

        int slot = event.getSlot();
        if (slot == 22) { staff.closeInventory(); return; }

        Player target = Bukkit.getPlayerExact(holder.targetName);
        if (target == null) {
            staff.sendMessage("§cPlayer is no longer online.");
            staff.closeInventory();
            return;
        }

        switch (slot) {
            case 10 -> MenuNavigation.navigate(staff, "Profile: " + target.getName(),
                    () -> openProfile(staff, target),
                    () -> groupMenuCommand.openPlayerActionMenuExternal(staff, target.getName()));
            case 11 -> MenuNavigation.navigate(staff, "Profile: " + target.getName(),
                    () -> openProfile(staff, target),
                    () -> punishMenuCommand.openActionMenuExternal(staff, target.getName()));
            case 12 -> staff.openInventory(target.getInventory());
            case 13 -> staff.openInventory(target.getEnderChest());
            case 14 -> {
                boolean next = !target.getAllowFlight();
                target.setAllowFlight(next);
                target.setFlying(next);
                groupManager.setFlyEnabled(target, next);
                staff.sendMessage("§aSet fly for §f" + target.getName() + " §ato " + (next ? "§aON" : "§cOFF"));
                openProfile(staff, target);
            }
            case 15 -> {
                var maxHp = target.getAttribute(Attribute.MAX_HEALTH);
                target.setHealth(maxHp != null ? maxHp.getValue() : 20.0);
                target.setFoodLevel(20);
                target.setSaturation(20f);
                staff.sendMessage("§aHealed and fed §f" + target.getName() + "§a.");
                openProfile(staff, target);
            }
            case 16 -> {
                target.teleport(staff.getLocation());
                staff.sendMessage("§aSummoned §f" + target.getName() + " §ato you.");
                staff.closeInventory();
            }
            default -> { }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return Collections.emptyList();
        List<String> matches = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase().startsWith(args[0].toLowerCase())) matches.add(p.getName());
        }
        return matches;
    }

    private static final class ProfileHolder implements InventoryHolder {
        private final String targetName;

        private ProfileHolder(String targetName) {
            this.targetName = targetName;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
