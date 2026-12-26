package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.BanList;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Staff punishment GUI with duration presets, reason presets, and SQL audit history.
 */
public class PunishMenuCommand implements CommandExecutor, Listener, TabCompleter {
    private final GroupManager groupManager;
    private final GroupMenuCommand groupMenuCommand;

    public PunishMenuCommand(GroupManager groupManager, GroupMenuCommand groupMenuCommand) {
        this.groupManager = groupManager;
        this.groupMenuCommand = groupMenuCommand;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.punish")) {
            player.sendMessage("§cYou do not have permission to punish players.");
            return true;
        }
        if (args.length > 0) {
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                player.sendMessage("§cPlayer not found or not online.");
                return true;
            }
            MenuNavigation.reset(player);
            openActionMenu(player, target.getName());
            return true;
        }
        MenuNavigation.reset(player);
        openPlayerMenu(player, 0);
        return true;
    }

    public void openPlayerMenu(Player player) {
        openPlayerMenu(player, 0);
    }

    public void openPlayerMenu(Player player, int page) {
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) online.size() / perPage));
        int currentPage = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inventory = Bukkit.createInventory(new PunishMenuHolder("PLAYERS", null, null, 0L, currentPage), 54, "§8Punish Menu");
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        if (online.isEmpty()) {
            inventory.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Players Online",
                    Collections.singletonList("§7There are no players connected.")));
        } else {
            int start = currentPage * perPage;
            int end = Math.min(online.size(), start + perPage);
            for (int i = start; i < end; i++) {
                Player target = online.get(i);
                boolean muted = groupManager.isMuted(target);
                inventory.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], GuiItemFactory.createPlayerHead(
                        target.getName(),
                        "§a" + target.getName(),
                        List.of(
                                "§7Group: §f" + groupManager.getGroup(target),
                                "§7Muted: " + (muted ? "§cYes" : "§aNo"),
                                "§eClick to open actions."
                        )));
            }
        }

        if (currentPage > 0) inventory.setItem(45, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        MenuNavigation.placeBackButton(inventory, 48, player);
        inventory.setItem(49, GuiItemFactory.createCloseButton());
        if (currentPage + 1 < totalPages) inventory.setItem(53, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inventory);
    }

    public void openActionMenu(Player player, String targetName) {
        openActionMenu(player, targetName, false);
    }

    public void openActionMenuExternal(Player player, String targetName) {
        openActionMenu(player, targetName, true);
    }

    private void openActionMenu(Player player, String targetName, boolean external) {
        Player target = Bukkit.getPlayerExact(targetName);
        boolean muted = target != null && groupManager.isMuted(target);

        Inventory inventory = Bukkit.createInventory(new PunishMenuHolder("ACTION", targetName, null, 0L, external ? -1 : 0), 27, "§8Punish: " + targetName);
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        inventory.setItem(4, GuiItemFactory.createPlayerHead(targetName, "§b" + targetName,
                List.of("§7Group: §f" + (target != null ? groupManager.getGroup(target) : "Unknown"),
                        "§7Muted: " + (muted ? "§cYes" : "§aNo"))));

        inventory.setItem(10, GuiItemFactory.createItem(Material.REDSTONE, "§cKick",
                Collections.singletonList("§7Kick this player from the server.")));
        inventory.setItem(11, GuiItemFactory.createItem(Material.IRON_AXE, "§4Ban",
                Collections.singletonList("§7Choose duration and reason.")));
        inventory.setItem(13, GuiItemFactory.createItem(muted ? Material.PAPER : Material.BOOK,
                muted ? "§aUnmute" : "§eMute",
                Collections.singletonList(muted ? "§7Allow this player to speak again." : "§7Choose duration and reason.")));
        inventory.setItem(15, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§dHistory",
                Collections.singletonList("§7View recent moderation audit log.")));
        inventory.setItem(16, GuiItemFactory.createItem(Material.NAME_TAG, "§bGroup Settings",
                Collections.singletonList("§7Open this player's group & rank tools.")));

        inventory.setItem(22, GuiItemFactory.createBackButton(
                external && MenuNavigation.hasBack(player)
                        ? "§7Return to §f" + MenuNavigation.peekLabel(player)
                        : "§7Return to player list."));
        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inventory);
    }

    private void openDurationMenu(Player player, String targetName, String action) {
        Inventory inv = Bukkit.createInventory(new PunishMenuHolder("DURATION", targetName, action, 0L, 0), 27,
                "§8" + action + " Duration: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.CLOCK, "§e15 Minutes", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(11, GuiItemFactory.createItem(Material.CLOCK, "§e1 Hour", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(12, GuiItemFactory.createItem(Material.CLOCK, "§61 Day", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(14, GuiItemFactory.createItem(Material.CLOCK, "§c7 Days", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(16, GuiItemFactory.createItem(Material.BEDROCK, "§4Permanent", Collections.singletonList("§cNo expiration")));
        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to player actions."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openReasonMenu(Player player, String targetName, String action, long durationMs) {
        Inventory inv = Bukkit.createInventory(new PunishMenuHolder("REASON", targetName, action, durationMs, 0), 27,
                "§8" + action + " Reason: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.PAPER, "§eSpam", Collections.singletonList("§7Chat flooding or advertising")));
        inv.setItem(11, GuiItemFactory.createItem(Material.PAPER, "§eToxicity", Collections.singletonList("§7Harassment or abuse")));
        inv.setItem(13, GuiItemFactory.createItem(Material.TNT, "§cGriefing", Collections.singletonList("§7Destroying player builds")));
        inv.setItem(15, GuiItemFactory.createItem(Material.DIAMOND_SWORD, "§4Cheating", Collections.singletonList("§7Unfair client modifications")));
        inv.setItem(16, GuiItemFactory.createItem(Material.BARRIER, "§cRule Violation", Collections.singletonList("§7General server rule violation")));
        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to duration picker."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openHistoryMenu(Player player, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        Inventory inv = Bukkit.createInventory(new PunishMenuHolder("HISTORY", targetName, null, 0L, 0), 54,
                "§8History: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        List<SqlStorage.PunishmentRecord> records = target != null
                ? groupManager.getPlayerPunishments(target.getUniqueId(), 28)
                : Collections.emptyList();

        if (records.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.PAPER, "§7No Recorded History",
                    Collections.singletonList("§7No punishments logged in SQL storage.")));
        } else {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm");
            int max = Math.min(records.size(), GuiItemFactory.CONTENT_SLOTS_54.length);
            for (int i = 0; i < max; i++) {
                var rec = records.get(i);
                String exp = rec.expiresAt() <= 0 ? "Permanent" : fmt.format(new Date(rec.expiresAt()));
                inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(
                        "BAN".equals(rec.action()) ? Material.IRON_AXE : Material.BOOK,
                        "§e" + rec.action() + " §7(#" + rec.id() + ")",
                        List.of(
                                "§7By: §f" + rec.actorName(),
                                "§7Reason: §f" + (rec.reason().isEmpty() ? "None" : rec.reason()),
                                "§7When: §f" + fmt.format(new Date(rec.createdAt())),
                                "§7Expires: §f" + exp
                        )));
            }
        }

        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to " + targetName + "."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof PunishMenuHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack current = event.getCurrentItem();
        if (current == null || current.getType() == Material.AIR || !current.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, current)) return;

        int slot = event.getSlot();
        switch (holder.mode) {
            case "PLAYERS" -> {
                if (slot == 49) player.closeInventory();
                else if (slot == 45 && holder.page > 0) openPlayerMenu(player, holder.page - 1);
                else if (slot == 53) openPlayerMenu(player, holder.page + 1);
                else if (current.getType() == Material.PLAYER_HEAD) {
                    String selected = ChatColor.stripColor(current.getItemMeta().getDisplayName());
                    if (Bukkit.getPlayerExact(selected) != null) openActionMenu(player, selected);
                    else {
                        player.sendMessage("§cPlayer is no longer online.");
                        openPlayerMenu(player, holder.page);
                    }
                }
            }
            case "ACTION" -> {
                String targetName = holder.targetName;
                if (slot == 22) {
                    if (holder.page == -1 && MenuNavigation.popBack(player)) return;
                    openPlayerMenu(player, 0);
                    return;
                }
                if (slot == 16) {
                    MenuNavigation.navigate(player, "Punish: " + targetName,
                            () -> {
                                if (holder.page == -1) openActionMenuExternal(player, targetName);
                                else openActionMenu(player, targetName);
                            },
                            () -> groupMenuCommand.openPlayerActionMenuExternal(player, targetName));
                    return;
                }
                if (slot == 15) { openHistoryMenu(player, targetName); return; }
                if (targetName == null || targetName.isEmpty()) return;

                Player target = Bukkit.getPlayerExact(targetName);
                if (target == null) {
                    player.sendMessage("§cPlayer is no longer online.");
                    openPlayerMenu(player, 0);
                    return;
                }
                switch (slot) {
                    case 10 -> {
                        target.kickPlayer("§cYou were kicked by §e" + player.getName());
                        groupManager.recordPunishment(target.getUniqueId(), target.getName(), player.getName(),
                                "KICK", "Kicked by staff", 0L);
                        player.sendMessage("§aKicked §f" + target.getName() + "§a.");
                        openPlayerMenu(player, 0);
                    }
                    case 11 -> openDurationMenu(player, targetName, "BAN");
                    case 13 -> {
                        if (groupManager.isMuted(target)) {
                            groupManager.unmutePlayer(target, player.getName());
                            target.sendMessage("§aYou have been unmuted by §e" + player.getName() + "§a.");
                            player.sendMessage("§aUnmuted §f" + target.getName() + "§a.");
                            openActionMenu(player, targetName);
                        } else {
                            openDurationMenu(player, targetName, "MUTE");
                        }
                    }
                    default -> { }
                }
            }
            case "DURATION" -> {
                if (slot == 22) { openActionMenu(player, holder.targetName); return; }
                long durationMs = switch (slot) {
                    case 10 -> TimeUnit.MINUTES.toMillis(15);
                    case 11 -> TimeUnit.HOURS.toMillis(1);
                    case 12 -> TimeUnit.DAYS.toMillis(1);
                    case 14 -> TimeUnit.DAYS.toMillis(7);
                    case 16 -> 0L;
                    default -> -1L;
                };
                if (durationMs >= 0L) openReasonMenu(player, holder.targetName, holder.action, durationMs);
            }
            case "REASON" -> {
                if (slot == 22) { openDurationMenu(player, holder.targetName, holder.action); return; }
                String reason = switch (slot) {
                    case 10 -> "Spam";
                    case 11 -> "Toxicity";
                    case 13 -> "Griefing";
                    case 15 -> "Cheating";
                    case 16 -> "Rule Violation";
                    default -> "";
                };
                if (reason.isEmpty()) return;
                executePunishment(player, holder.targetName, holder.action, holder.durationMs, reason);
            }
            case "HISTORY" -> {
                if (slot == 49) openActionMenu(player, holder.targetName);
            }
            default -> { }
        }
    }

    private void executePunishment(Player staff, String targetName, String action, long durationMs, String reason) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            staff.sendMessage("§cPlayer is no longer online.");
            openPlayerMenu(staff, 0);
            return;
        }
        String durLabel = durationMs <= 0 ? "Permanent" : formatDuration(durationMs);
        if ("BAN".equals(action)) {
            Date expires = durationMs > 0 ? new Date(System.currentTimeMillis() + durationMs) : null;
            Bukkit.getBanList(BanList.Type.NAME).addBan(target.getName(),
                    "§c" + reason + " §7(" + durLabel + ")", expires, staff.getName());
            groupManager.recordPunishment(target.getUniqueId(), target.getName(), staff.getName(),
                    "BAN", reason, expires != null ? expires.getTime() : 0L);
            target.kickPlayer("§cBanned (" + durLabel + "): §f" + reason + "\n§7By: §e" + staff.getName());
            staff.sendMessage("§aBanned §f" + target.getName() + " §7(" + durLabel + " - " + reason + ").");
            openPlayerMenu(staff, 0);
        } else if ("MUTE".equals(action)) {
            groupManager.mutePlayer(target, staff.getName(), reason, durationMs);
            target.sendMessage("§cYou have been muted (" + durLabel + ") by §e" + staff.getName() + "§c: §f" + reason);
            staff.sendMessage("§eMuted §f" + target.getName() + " §7(" + durLabel + " - " + reason + ").");
            openActionMenu(staff, targetName);
        }
    }

    private String formatDuration(long ms) {
        long mins = TimeUnit.MILLISECONDS.toMinutes(ms);
        if (mins < 60) return mins + "m";
        long hours = TimeUnit.MILLISECONDS.toHours(ms);
        if (hours < 24) return hours + "h";
        return TimeUnit.MILLISECONDS.toDays(ms) + "d";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> matches = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(args[0].toLowerCase())) matches.add(p.getName());
            }
            return matches;
        }
        return Collections.emptyList();
    }

    private static final class PunishMenuHolder implements InventoryHolder {
        private final String mode;
        private final String targetName;
        private final String action;
        private final long durationMs;
        private final int page;

        private PunishMenuHolder(String mode, String targetName, String action, long durationMs, int page) {
            this.mode = mode;
            this.targetName = targetName;
            this.action = action;
            this.durationMs = durationMs;
            this.page = page;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
