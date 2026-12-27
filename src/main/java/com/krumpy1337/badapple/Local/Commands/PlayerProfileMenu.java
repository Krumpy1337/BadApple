package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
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

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Staff-only player profile GUI triggered by right-clicking a player or running /profile <player> (supports offline & cross-server).
 */
public final class PlayerProfileMenu implements CommandExecutor, Listener, TabCompleter {
    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final GroupMenuCommand groupMenuCommand;
    private final PunishMenuCommand punishMenuCommand;

    public PlayerProfileMenu(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager,
                             GroupMenuCommand groupMenuCommand, PunishMenuCommand punishMenuCommand) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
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
        MenuNavigation.reset(staff);
        openProfileByName(staff, args[0]);
        return true;
    }

    @EventHandler
    public void onPlayerRightClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(event.getRightClicked() instanceof Player target)) return;
        if (target.hasMetadata("NPC")) return;

        Player staff = event.getPlayer();
        if (ModModeManager.isInModMode(staff) && ModModeManager.isHoldingModTool(staff)) return;
        if (!groupManager.isStaff(staff)) return;

        event.setCancelled(true);
        MenuNavigation.reset(staff);
        openProfile(staff, target);
    }

    public void openProfileByName(Player staff, String targetName) {
        Player local = Bukkit.getPlayerExact(targetName);
        if (local != null) {
            openProfile(staff, local);
            return;
        }
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                SqlStorage.StoredPlayer stored = sqlStorage.findPlayerByName(targetName);
                SqlStorage.PresenceRecord pres = stored != null ? sqlStorage.getPresence(stored.uuid()) : null;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!staff.isOnline()) return;
                    if (stored == null) {
                        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(targetName);
                        if (cached == null) {
                            staff.sendMessage("§cPlayer '" + targetName + "' not found.");
                            return;
                        }
                        String name = cached.getName() != null ? cached.getName() : targetName;
                        openOfflineProfile(staff, cached.getUniqueId(), name,
                                groupManager.getGroupByUuid(cached.getUniqueId(), name), 0, false, false, "");
                    } else {
                        boolean netOnline = pres != null && pres.online() && (System.currentTimeMillis() - pres.updatedAt()) <= 90_000L;
                        openOfflineProfile(staff, stored.uuid(), stored.name(), stored.group(),
                                stored.coins(), stored.muted(), stored.flyEnabled(),
                                netOnline ? pres.serverName() : "");
                    }
                });
            });
            return;
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(targetName);
        if (cached == null) {
            staff.sendMessage("§cPlayer not found or not online.");
            return;
        }
        String name = cached.getName() != null ? cached.getName() : targetName;
        openOfflineProfile(staff, cached.getUniqueId(), name,
                groupManager.getGroupByUuid(cached.getUniqueId(), name), 0, false, false, "");
    }

    public void openProfile(Player staff, Player target) {
        Inventory inv = Bukkit.createInventory(new ProfileHolder(target.getName(), ""), 27, "§8Profile: " + target.getName());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        String group = groupManager.getGroup(target);
        boolean muted = groupManager.isMuted(target);
        boolean vanished = VanishManager.isVanished(target);
        boolean fly = target.getAllowFlight();

        inv.setItem(4, GuiItemFactory.createPlayerHead(target.getName(), "§b" + target.getName() + " §a(Online Here)", List.of(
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

    private void openOfflineProfile(Player staff, UUID uuid, String targetName, String group,
                                    int coins, boolean muted, boolean fly, String remoteServer) {
        boolean remoteOnline = remoteServer != null && !remoteServer.isBlank();
        Inventory inv = Bukkit.createInventory(new ProfileHolder(targetName, remoteServer == null ? "" : remoteServer),
                27, "§8Profile: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createPlayerHead(targetName,
                (remoteOnline ? "§b" : "§7") + targetName + (remoteOnline ? " §b(On " + remoteServer + ")" : " §7(Offline)"),
                List.of(
                        "§7UUID: §8" + uuid,
                        "§7Group: §f" + group + " §7| Coins: §a" + coins,
                        "§7Muted: " + (muted ? "§cYes" : "§aNo") + " §7| Fly: " + (fly ? "§aON" : "§7OFF")
                )));

        inv.setItem(10, GuiItemFactory.createItem(Material.NAME_TAG, "§aGroup & Ranks",
                Collections.singletonList("§eManage " + targetName + "'s group, suffix & perms.")));
        inv.setItem(11, GuiItemFactory.createItem(Material.IRON_AXE, "§cPunish & History",
                Collections.singletonList("§eKick, temp-ban, temp-mute, or view history.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.BARRIER, "§7Inspect Inventory",
                Collections.singletonList("§cLocal-only: player is not on this server.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.BARRIER, "§7Inspect Ender Chest",
                Collections.singletonList("§cLocal-only: player is not on this server.")));
        inv.setItem(14, GuiItemFactory.createItem(Material.BARRIER, "§7Fly Toggle",
                Collections.singletonList("§cLocal-only: player is not on this server.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.BARRIER, "§7Heal & Feed",
                Collections.singletonList("§cLocal-only: player is not on this server.")));
        if (remoteOnline && plugin.isVelocityProxy()) {
            inv.setItem(16, GuiItemFactory.createItem(Material.RECOVERY_COMPASS, "§bJump to " + remoteServer,
                    Collections.singletonList("§eClick to switch to §f" + remoteServer + " §evia Velocity.")));
        } else {
            inv.setItem(16, GuiItemFactory.createItem(Material.BARRIER, "§7Summon Here",
                    Collections.singletonList("§cPlayer is offline.")));
        }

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

        if (slot == 10) {
            MenuNavigation.navigate(staff, "Profile: " + holder.targetName,
                    () -> openProfileByName(staff, holder.targetName),
                    () -> groupMenuCommand.openPlayerActionMenuExternal(staff, holder.targetName));
            return;
        }
        if (slot == 11) {
            MenuNavigation.navigate(staff, "Profile: " + holder.targetName,
                    () -> openProfileByName(staff, holder.targetName),
                    () -> punishMenuCommand.openActionMenuExternal(staff, holder.targetName));
            return;
        }

        Player target = Bukkit.getPlayerExact(holder.targetName);
        if (target == null) {
            if (slot == 16 && !holder.remoteServer.isBlank() && plugin.isVelocityProxy()) {
                staff.closeInventory();
                try {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    DataOutputStream out = new DataOutputStream(b);
                    out.writeUTF("Connect");
                    out.writeUTF(holder.remoteServer.toLowerCase(Locale.ROOT));
                    staff.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
                    staff.sendMessage("§aConnecting you to §e" + holder.remoteServer + "§a...");
                } catch (Exception ex) {
                    staff.sendMessage("§cCould not connect to " + holder.remoteServer + ".");
                }
            } else {
                staff.sendMessage("§cThat action requires the player to be online on this server.");
            }
            return;
        }

        switch (slot) {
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
        String prefix = args[0].toLowerCase(Locale.ROOT);
        Set<String> matches = new LinkedHashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) matches.add(p.getName());
        }
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            for (var rec : sqlStorage.listKnownPlayers(prefix, 25)) {
                if (rec.name().toLowerCase(Locale.ROOT).startsWith(prefix)) matches.add(rec.name());
            }
        }
        return new ArrayList<>(matches);
    }

    private static final class ProfileHolder implements InventoryHolder {
        private final String targetName;
        private final String remoteServer;

        private ProfileHolder(String targetName, String remoteServer) {
            this.targetName = targetName;
            this.remoteServer = remoteServer;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
