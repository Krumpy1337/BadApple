package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.PermissionManager;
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
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Redesigned, bordered GUI-driven manager for groups, permissions, tracks, and players.
 */
public class GroupMenuCommand implements CommandExecutor, Listener, TabCompleter {
    private static final List<String> FALLBACK_PERMISSIONS = Arrays.asList("badapple.group", "minecraft.command.op");
    private static final long PERM_CACHE_TTL_MS = 30_000L;
    private static volatile Map<String, List<String>> permCache = null;
    private static volatile long permCacheTs = 0L;

    private static final Map<UUID, PendingInput> PENDING_INPUT = new ConcurrentHashMap<>();

    private final GroupManager groupManager;
    private final CosmeticsCommand cosmeticsCommand;
    private final NamespacedKey valueKey;

    public GroupMenuCommand(GroupManager groupManager, CosmeticsCommand cosmeticsCommand) {
        this.groupManager = groupManager;
        this.cosmeticsCommand = cosmeticsCommand;
        this.valueKey = new NamespacedKey(BadApple.getPlugin(BadApple.class), "menu_value");
    }

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING_INPUT.containsKey(player.getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.group")) {
            player.sendMessage("§cYou do not have permission to manage groups.");
            return true;
        }
        MenuNavigation.reset(player);
        openMainMenu(player);
        return true;
    }

    public void openMainMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new MenuHolder("MAIN", "", 0, ""), 27, "§8Group & Rank Manager");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.NAME_TAG, "§aGroups",
                List.of("§7Total groups: §f" + groupManager.getGroups().size(), "§eClick to browse or create groups.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§bPlayers",
                List.of("§7Online: §f" + Bukkit.getOnlinePlayers().size(), "§eClick to manage player ranks & suffixes.")));
        inv.setItem(14, GuiItemFactory.createItem(Material.MAP, "§dTracks",
                List.of("§7Total tracks: §f" + groupManager.getTracks().size(), "§eClick to manage promotion tracks.")));
        inv.setItem(16, GuiItemFactory.createItem(Material.FIREWORK_ROCKET, "§6Cosmetics",
                Collections.singletonList("§eClick to open the cosmetics menu.")));
        MenuNavigation.placeBackButton(inv, 21, player);
        inv.setItem(22, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openGroupDirectory(Player player, int page) {
        List<String> groups = new ArrayList<>(groupManager.getGroups());
        groups.sort((a, b) -> Integer.compare(groupManager.getGroupWeight(a), groupManager.getGroupWeight(b)));

        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) groups.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new MenuHolder("GROUP_DIR", "", current, ""), 54, "§8Groups");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = current * perPage;
        int end = Math.min(groups.size(), start + perPage);
        for (int i = start; i < end; i++) {
            String group = groups.get(i);
            String parent = groupManager.getParentGroup(group);
            String track = groupManager.getTrackForGroup(group);
            ItemStack item = tagItem(GuiItemFactory.createItem(Material.NAME_TAG, "§a" + group, List.of(
                    "§7Prefix: §r" + groupManager.groupPrefix(group),
                    "§7Weight: §f" + groupManager.getGroupWeight(group),
                    "§7Parent: §f" + (parent.isEmpty() ? "none" : parent),
                    "§7Track: §f" + (track.isEmpty() ? "none" : track),
                    "§7Permissions: §f" + groupManager.getPermissions(group).size(),
                    "§eClick to manage."
            )), group);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], item);
        }

        inv.setItem(45, GuiItemFactory.createItem(Material.EMERALD, "§aCreate Group", Collections.singletonList("§eClick to type a new group name.")));
        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to main menu."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        inv.setItem(53, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openGroupDetail(Player player, String group) {
        String parent = groupManager.getParentGroup(group);
        Inventory inv = Bukkit.createInventory(new MenuHolder("GROUP_DETAIL", group, 0, ""), 27, "§8Group: " + group);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createItem(Material.NETHER_STAR, "§a" + group, List.of(
                "§7Prefix: §r" + groupManager.groupPrefix(group),
                "§7Weight: §f" + groupManager.getGroupWeight(group),
                "§7Parent: §f" + (parent.isEmpty() ? "none" : parent)
        )));

        inv.setItem(10, GuiItemFactory.createItem(Material.ANVIL, "§eRename", Collections.singletonList("§eClick to type a new name.")));
        inv.setItem(11, GuiItemFactory.createItem(Material.NAME_TAG, "§6Set Prefix", Collections.singletonList("§eClick to type a new prefix.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.FEATHER, "§dSet Weight", Collections.singletonList("§eClick to type a weight number.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.LEAD, "§bSet Parent", Collections.singletonList("§eClick to type parent group (or 'none').")));
        inv.setItem(14, GuiItemFactory.createItem(Material.BOOK, "§aPermissions", Collections.singletonList("§eClick to toggle permissions.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§bAssign Player", Collections.singletonList("§eClick to assign an online player.")));
        inv.setItem(16, GuiItemFactory.createItem(Material.RED_WOOL, "§cDelete Group", Collections.singletonList("§cPermanently delete this group.")));

        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to groups."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openConfirmDeleteGroup(Player player, String group) {
        Inventory inv = Bukkit.createInventory(new MenuHolder("CONFIRM_DELETE", group, 0, ""), 27, "§8Delete " + group + "?");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);
        inv.setItem(4, GuiItemFactory.createItem(Material.RED_WOOL, "§cDelete Group: §f" + group,
                Collections.singletonList("§7This action cannot be undone.")));
        inv.setItem(11, GuiItemFactory.createItem(Material.LIME_WOOL, "§aConfirm Delete",
                Collections.singletonList("§cPermanently delete §f" + group)));
        inv.setItem(15, GuiItemFactory.createItem(Material.RED_STAINED_GLASS_PANE, "§eCancel",
                Collections.singletonList("§7Return to group settings.")));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openAssignPlayerMenu(Player player, String group, int page) {
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) online.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new MenuHolder("ASSIGN_PLAYER", group, current, ""), 54, "§8Assign to " + group);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        if (online.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Players Online", Collections.emptyList()));
        } else {
            int start = current * perPage;
            int end = Math.min(online.size(), start + perPage);
            for (int i = start; i < end; i++) {
                Player target = online.get(i);
                String cur = groupManager.getGroup(target);
                boolean inGroup = group.equalsIgnoreCase(cur);
                ItemStack head = tagItem(GuiItemFactory.createPlayerHead(target.getName(),
                        (inGroup ? "§a✔ " : "§f") + target.getName(),
                        List.of("§7Current group: §f" + cur, "§eClick to assign to §f" + group)), target.getName());
                inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], head);
            }
        }

        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to " + group + "."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openPermissionFolders(Player player, String group, int page) {
        Map<String, List<String>> map = gatherPermissionsByPlugin();
        List<String> keys = new ArrayList<>(map.keySet());
        Collections.sort(keys);

        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) keys.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new MenuHolder("PERM_FOLDERS", group, current, ""), 54, "§8Perms: " + group);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = current * perPage;
        int end = Math.min(keys.size(), start + perPage);
        for (int i = start; i < end; i++) {
            String key = keys.get(i);
            ItemStack item = tagItem(GuiItemFactory.createItem(Material.CHEST, "§e" + key,
                    List.of("§7Nodes: §f" + map.get(key).size(), "§eClick to browse nodes.")), key);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], item);
        }

        inv.setItem(45, GuiItemFactory.createItem(Material.PAPER, "§aAdd Custom Node", Collections.singletonList("§eClick to type a permission node.")));
        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to " + group + "."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openPermissionNodes(Player player, String group, String pluginKey, int page) {
        List<String> perms = gatherPermissionsByPlugin().getOrDefault(pluginKey, Collections.emptyList());
        List<String> direct = GroupConfig.getPermissions(group);
        List<String> effective = groupManager.getPermissions(group);

        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) perms.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new MenuHolder("PERM_NODES", group, current, pluginKey), 54, "§8Perms: " + pluginKey);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = current * perPage;
        int end = Math.min(perms.size(), start + perPage);
        for (int i = start; i < end; i++) {
            String perm = perms.get(i);
            boolean hasDirect = direct.contains(perm);
            boolean hasEffective = effective.contains(perm);
            Material mat = hasDirect ? Material.LIME_DYE : (hasEffective ? Material.YELLOW_DYE : Material.GRAY_DYE);
            String title = (hasDirect ? "§a✔ " : hasEffective ? "§e~ " : "§7") + perm;
            List<String> lore = List.of(
                    hasDirect ? "§aDirect permission" : hasEffective ? "§eInherited permission" : "§7Not granted",
                    hasDirect ? "§eClick to remove." : "§eClick to add."
            );
            ItemStack item = hasDirect
                    ? GuiItemFactory.createGlowingItem(mat, title, lore)
                    : GuiItemFactory.createItem(mat, title, lore);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], tagItem(item, perm));
        }

        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to plugin folders."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openPlayerManagementMenu(Player player) {
        openPlayerDirectory(player, 0);
    }

    private void openPlayerDirectory(Player player, int page) {
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) online.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new MenuHolder("PLAYER_DIR", "", current, ""), 54, "§8Players");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        if (online.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Players Online", Collections.emptyList()));
        } else {
            int start = current * perPage;
            int end = Math.min(online.size(), start + perPage);
            for (int i = start; i < end; i++) {
                Player target = online.get(i);
                ItemStack head = tagItem(GuiItemFactory.createPlayerHead(target.getName(), "§b" + target.getName(), List.of(
                        "§7Group: §f" + groupManager.getGroup(target),
                        "§7Coins: §a" + groupManager.getCoins(target),
                        "§eClick to manage."
                )), target.getName());
                inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], head);
            }
        }

        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to main menu."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openPlayerActionMenu(Player player, String targetName) {
        openPlayerActionMenu(player, targetName, false);
    }

    public void openPlayerActionMenuExternal(Player player, String targetName) {
        openPlayerActionMenu(player, targetName, true);
    }

    private void openPlayerActionMenu(Player player, String targetName, boolean external) {
        Player target = Bukkit.getPlayerExact(targetName);
        String group = target != null ? groupManager.getGroup(target) : "Offline";
        String suffix = target != null ? groupManager.getUserSuffix(target) : "";
        String track = target != null ? groupManager.getTrackForGroup(group) : "";

        Inventory inv = Bukkit.createInventory(new MenuHolder("PLAYER_DETAIL", targetName, 0, external ? "EXTERNAL" : ""), 27, "§8Player: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createPlayerHead(targetName, "§b" + targetName, List.of(
                "§7Group: §f" + group,
                "§7Suffix: §r" + (suffix.isEmpty() ? "none" : suffix),
                "§7Track: §f" + (track.isEmpty() ? "none" : track)
        )));

        inv.setItem(10, GuiItemFactory.createItem(Material.NAME_TAG, "§aChange Group", Collections.singletonList("§eClick to choose a group.")));
        inv.setItem(11, GuiItemFactory.createItem(Material.PAPER, "§6Set Suffix", Collections.singletonList("§eClick to type a custom suffix (or 'clear').")));
        inv.setItem(12, GuiItemFactory.createItem(Material.BOOK, "§dAdd Custom Perm", Collections.singletonList("§eClick to type a permission node.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.GOLDEN_AXE, "§aPromote", Collections.singletonList("§7Promote along track: §f" + (track.isEmpty() ? "none" : track))));
        inv.setItem(14, GuiItemFactory.createItem(Material.IRON_AXE, "§eDemote", Collections.singletonList("§7Demote along track: §f" + (track.isEmpty() ? "none" : track))));
        inv.setItem(16, GuiItemFactory.createItem(Material.GOLD_INGOT, "§aAdd 100 Coins", Collections.singletonList("§eClick to grant +100 coins.")));

        inv.setItem(22, GuiItemFactory.createBackButton(
                external && MenuNavigation.hasBack(player)
                        ? "§7Return to §f" + MenuNavigation.peekLabel(player)
                        : "§7Return to players."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openPlayerGroupPicker(Player player, String targetName, int page) {
        List<String> groups = new ArrayList<>(groupManager.getGroups());
        groups.sort((a, b) -> Integer.compare(groupManager.getGroupWeight(a), groupManager.getGroupWeight(b)));

        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) groups.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new MenuHolder("PLAYER_GROUP_PICK", targetName, current, ""), 54, "§8Set Group: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = current * perPage;
        int end = Math.min(groups.size(), start + perPage);
        for (int i = start; i < end; i++) {
            String group = groups.get(i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], tagItem(
                    GuiItemFactory.createItem(Material.NAME_TAG, "§a" + group,
                            List.of("§7Prefix: §r" + groupManager.groupPrefix(group), "§eClick to assign.")), group));
        }

        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to " + targetName + "."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openTrackDirectory(Player player, int page) {
        List<String> tracks = new ArrayList<>(groupManager.getTracks());
        Collections.sort(tracks);

        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) tracks.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new MenuHolder("TRACK_DIR", "", current, ""), 54, "§8Tracks");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = current * perPage;
        int end = Math.min(tracks.size(), start + perPage);
        for (int i = start; i < end; i++) {
            String track = tracks.get(i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], tagItem(
                    GuiItemFactory.createItem(Material.MAP, "§d" + track, List.of(
                            "§7Order: §f" + String.join(" -> ", groupManager.getTrackGroups(track)),
                            "§eClick to manage."
                    )), track));
        }

        inv.setItem(45, GuiItemFactory.createItem(Material.EMERALD, "§aCreate Track", Collections.singletonList("§eClick to type a new track name.")));
        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to main menu."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openTrackDetail(Player player, String track) {
        Inventory inv = Bukkit.createInventory(new MenuHolder("TRACK_DETAIL", track, 0, ""), 27, "§8Track: " + track);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createItem(Material.MAP, "§d" + track,
                Collections.singletonList("§7Order: §f" + String.join(" -> ", groupManager.getTrackGroups(track)))));
        inv.setItem(11, GuiItemFactory.createItem(Material.GREEN_WOOL, "§aAdd Group",
                Collections.singletonList("§eClick to type a group name to append.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.RED_WOOL, "§cRemove Group",
                Collections.singletonList("§eClick to type a group name to remove.")));
        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to tracks."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof MenuHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, item)) return;

        int slot = event.getSlot();
        String val = readTag(item);

        switch (holder.mode) {
            case "MAIN" -> {
                switch (slot) {
                    case 10 -> openGroupDirectory(player, 0);
                    case 12 -> openPlayerDirectory(player, 0);
                    case 14 -> openTrackDirectory(player, 0);
                    case 16 -> MenuNavigation.navigate(player, "Group Manager", () -> openMainMenu(player), () -> cosmeticsCommand.openMenu(player));
                    case 22 -> player.closeInventory();
                    default -> { }
                }
            }
            case "GROUP_DIR" -> {
                if (slot == 45) prompt(player, InputType.CREATE_GROUP, "", "§eType the new group name in chat (or 'cancel'):");
                else if (slot == 47 && holder.page > 0) openGroupDirectory(player, holder.page - 1);
                else if (slot == 49) openMainMenu(player);
                else if (slot == 51) openGroupDirectory(player, holder.page + 1);
                else if (slot == 53) player.closeInventory();
                else if (!val.isEmpty()) openGroupDetail(player, val);
            }
            case "GROUP_DETAIL" -> {
                String group = holder.target;
                switch (slot) {
                    case 10 -> prompt(player, InputType.RENAME_GROUP, group, "§eType the new name for §f" + group + "§e (or 'cancel'):");
                    case 11 -> prompt(player, InputType.SET_PREFIX, group, "§eType the new prefix for §f" + group + "§e (supports & colors, or 'cancel'):");
                    case 12 -> prompt(player, InputType.SET_WEIGHT, group, "§eType the integer weight for §f" + group + "§e (or 'cancel'):");
                    case 13 -> prompt(player, InputType.SET_PARENT, group, "§eType the parent group for §f" + group + "§e (or 'none'/'cancel'):");
                    case 14 -> openPermissionFolders(player, group, 0);
                    case 15 -> openAssignPlayerMenu(player, group, 0);
                    case 16 -> openConfirmDeleteGroup(player, group);
                    case 22 -> openGroupDirectory(player, 0);
                    default -> { }
                }
            }
            case "CONFIRM_DELETE" -> {
                if (slot == 11) {
                    groupManager.deleteGroup(holder.target);
                    groupManager.refreshOnlineMembers();
                    player.sendMessage("§cDeleted group §f" + holder.target + "§c.");
                    openGroupDirectory(player, 0);
                } else if (slot == 15) {
                    openGroupDetail(player, holder.target);
                }
            }
            case "ASSIGN_PLAYER" -> {
                if (slot == 47 && holder.page > 0) openAssignPlayerMenu(player, holder.target, holder.page - 1);
                else if (slot == 49) openGroupDetail(player, holder.target);
                else if (slot == 51) openAssignPlayerMenu(player, holder.target, holder.page + 1);
                else if (!val.isEmpty()) {
                    Player target = Bukkit.getPlayerExact(val);
                    if (target != null) {
                        groupManager.setGroup(target, holder.target);
                        PermissionManager.applyGroupPermissions(target);
                        groupManager.TabManager();
                        player.sendMessage("§aAssigned §f" + target.getName() + "§a to §f" + holder.target + "§a.");
                    }
                    openAssignPlayerMenu(player, holder.target, holder.page);
                }
            }
            case "PERM_FOLDERS" -> {
                if (slot == 45) prompt(player, InputType.ADD_GROUP_PERM, holder.target, "§eType the permission node to add to §f" + holder.target + "§e:");
                else if (slot == 47 && holder.page > 0) openPermissionFolders(player, holder.target, holder.page - 1);
                else if (slot == 49) openGroupDetail(player, holder.target);
                else if (slot == 51) openPermissionFolders(player, holder.target, holder.page + 1);
                else if (!val.isEmpty()) openPermissionNodes(player, holder.target, val, 0);
            }
            case "PERM_NODES" -> {
                if (slot == 47 && holder.page > 0) openPermissionNodes(player, holder.target, holder.extra, holder.page - 1);
                else if (slot == 49) openPermissionFolders(player, holder.target, 0);
                else if (slot == 51) openPermissionNodes(player, holder.target, holder.extra, holder.page + 1);
                else if (!val.isEmpty()) {
                    if (GroupConfig.getPermissions(holder.target).contains(val)) {
                        groupManager.removePermission(holder.target, val);
                        player.sendMessage("§cRemoved §f" + val + "§c from §f" + holder.target + "§c.");
                    } else {
                        groupManager.addPermission(holder.target, val);
                        player.sendMessage("§aAdded §f" + val + "§a to §f" + holder.target + "§a.");
                    }
                    groupManager.refreshOnlineMembers();
                    openPermissionNodes(player, holder.target, holder.extra, holder.page);
                }
            }
            case "PLAYER_DIR" -> {
                if (slot == 47 && holder.page > 0) openPlayerDirectory(player, holder.page - 1);
                else if (slot == 49) openMainMenu(player);
                else if (slot == 51) openPlayerDirectory(player, holder.page + 1);
                else if (!val.isEmpty()) openPlayerActionMenu(player, val);
            }
            case "PLAYER_DETAIL" -> {
                String targetName = holder.target;
                Player target = Bukkit.getPlayerExact(targetName);
                switch (slot) {
                    case 10 -> openPlayerGroupPicker(player, targetName, 0);
                    case 11 -> prompt(player, InputType.SET_SUFFIX, targetName, "§eType suffix for §f" + targetName + "§e (or 'clear'/'cancel'):");
                    case 12 -> prompt(player, InputType.ADD_USER_PERM, targetName, "§eType permission node for §f" + targetName + "§e:");
                    case 13 -> {
                        if (target != null) {
                            String track = groupManager.getTrackForGroup(groupManager.getGroup(target));
                            if (track.isEmpty()) player.sendMessage("§cPlayer's current group is not on a track.");
                            else { groupManager.promotePlayer(target, track); player.sendMessage("§aPromoted §f" + target.getName() + "§a."); }
                        } else {
                            var off = Bukkit.getOfflinePlayerIfCached(targetName);
                            if (off != null) {
                                String cur = groupManager.getGroupByUuid(off.getUniqueId(), targetName);
                                String track = groupManager.getTrackForGroup(cur);
                                if (track.isEmpty()) player.sendMessage("§cPlayer's current group is not on a track.");
                                else {
                                    String next = groupManager.promotePlayerByUuid(off.getUniqueId(), targetName, track);
                                    player.sendMessage("§aPromoted §f" + targetName + " §ato §f" + next + "§a.");
                                }
                            } else {
                                player.sendMessage("§cPlayer must be online or cached to promote.");
                            }
                        }
                        openPlayerActionMenu(player, targetName);
                    }
                    case 14 -> {
                        if (target != null) {
                            String track = groupManager.getTrackForGroup(groupManager.getGroup(target));
                            if (track.isEmpty()) player.sendMessage("§cPlayer's current group is not on a track.");
                            else { groupManager.demotePlayer(target, track); player.sendMessage("§eDemoted §f" + target.getName() + "§e."); }
                        } else {
                            var off = Bukkit.getOfflinePlayerIfCached(targetName);
                            if (off != null) {
                                String cur = groupManager.getGroupByUuid(off.getUniqueId(), targetName);
                                String track = groupManager.getTrackForGroup(cur);
                                if (track.isEmpty()) player.sendMessage("§cPlayer's current group is not on a track.");
                                else {
                                    String prev = groupManager.demotePlayerByUuid(off.getUniqueId(), targetName, track);
                                    player.sendMessage("§eDemoted §f" + targetName + " §eto §f" + prev + "§e.");
                                }
                            } else {
                                player.sendMessage("§cPlayer must be online or cached to demote.");
                            }
                        }
                        openPlayerActionMenu(player, targetName);
                    }
                    case 16 -> {
                        if (target != null) {
                            groupManager.addCoins(target, 100);
                            groupManager.TabManager();
                            player.sendMessage("§aAdded 100 coins to §f" + target.getName() + "§a.");
                        }
                        openPlayerActionMenu(player, targetName);
                    }
                    case 22 -> {
                        if ("EXTERNAL".equals(holder.extra) && MenuNavigation.popBack(player)) return;
                        openPlayerDirectory(player, 0);
                    }
                    default -> { }
                }
            }
            case "PLAYER_GROUP_PICK" -> {
                if (slot == 47 && holder.page > 0) openPlayerGroupPicker(player, holder.target, holder.page - 1);
                else if (slot == 49) openPlayerActionMenu(player, holder.target);
                else if (slot == 51) openPlayerGroupPicker(player, holder.target, holder.page + 1);
                else if (!val.isEmpty()) {
                    Player target = Bukkit.getPlayerExact(holder.target);
                    if (target != null) {
                        groupManager.setGroup(target, val);
                        PermissionManager.applyGroupPermissions(target);
                        groupManager.TabManager();
                        player.sendMessage("§aSet §f" + target.getName() + "§a's group to §f" + val + "§a.");
                    } else {
                        var off = Bukkit.getOfflinePlayerIfCached(holder.target);
                        if (off != null) {
                            groupManager.setGroupByUuid(off.getUniqueId(), val, holder.target);
                            player.sendMessage("§aSet offline player §f" + holder.target + "§a's group to §f" + val + "§a.");
                        } else {
                            player.sendMessage("§cCould not resolve offline UUID for " + holder.target + ".");
                        }
                    }
                    openPlayerActionMenu(player, holder.target);
                }
            }
            case "TRACK_DIR" -> {
                if (slot == 45) prompt(player, InputType.CREATE_TRACK, "", "§eType the new track name in chat (or 'cancel'):");
                else if (slot == 47 && holder.page > 0) openTrackDirectory(player, holder.page - 1);
                else if (slot == 49) openMainMenu(player);
                else if (slot == 51) openTrackDirectory(player, holder.page + 1);
                else if (!val.isEmpty()) openTrackDetail(player, val);
            }
            case "TRACK_DETAIL" -> {
                if (slot == 11) prompt(player, InputType.TRACK_ADD_GROUP, holder.target, "§eType group name to add to §f" + holder.target + "§e:");
                else if (slot == 15) prompt(player, InputType.TRACK_REMOVE_GROUP, holder.target, "§eType group name to remove from §f" + holder.target + "§e:");
                else if (slot == 22) openTrackDirectory(player, 0);
            }
            default -> { }
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingInput pending = PENDING_INPUT.remove(player.getUniqueId());
        if (pending == null) return;

        event.setCancelled(true);
        String msg = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(msg)) {
            player.sendMessage("§eCancelled.");
            return;
        }

        BadApple plugin = BadApple.getPlugin(BadApple.class);
        Bukkit.getScheduler().runTask(plugin, () -> handleInput(player, pending, msg));
    }

    private void handleInput(Player player, PendingInput pending, String value) {
        switch (pending.type) {
            case CREATE_GROUP -> {
                if (groupManager.groupExists(value)) player.sendMessage("§cGroup already exists.");
                else {
                    groupManager.createGroup(value);
                    player.sendMessage("§aCreated group §f" + value + "§a.");
                }
                openGroupDirectory(player, 0);
            }
            case RENAME_GROUP -> {
                groupManager.renameGroup(pending.target, value);
                groupManager.refreshOnlineMembers();
                player.sendMessage("§aRenamed §f" + pending.target + "§a to §f" + value + "§a.");
                openGroupDirectory(player, 0);
            }
            case SET_PREFIX -> {
                groupManager.setGroupPrefix(pending.target, value);
                groupManager.TabManager();
                player.sendMessage("§aUpdated prefix for §f" + pending.target + "§a.");
                openGroupDetail(player, pending.target);
            }
            case SET_WEIGHT -> {
                try {
                    int weight = Integer.parseInt(value);
                    groupManager.setGroupWeight(pending.target, weight);
                    groupManager.TabManager();
                    player.sendMessage("§aUpdated weight for §f" + pending.target + "§a.");
                } catch (NumberFormatException e) {
                    player.sendMessage("§cWeight must be a whole number.");
                }
                openGroupDetail(player, pending.target);
            }
            case SET_PARENT -> {
                String parent = "none".equalsIgnoreCase(value) ? "" : value;
                if (!parent.isEmpty() && !groupManager.groupExists(parent)) {
                    player.sendMessage("§cParent group not found.");
                } else {
                    groupManager.setParentGroup(pending.target, parent);
                    groupManager.refreshOnlineMembers();
                    player.sendMessage("§aUpdated parent for §f" + pending.target + "§a.");
                }
                openGroupDetail(player, pending.target);
            }
            case ADD_GROUP_PERM -> {
                groupManager.addPermission(pending.target, value);
                groupManager.refreshOnlineMembers();
                player.sendMessage("§aAdded permission §f" + value + "§a to §f" + pending.target + "§a.");
                openPermissionFolders(player, pending.target, 0);
            }
            case SET_SUFFIX -> {
                Player target = Bukkit.getPlayerExact(pending.target);
                if (target != null) {
                    groupManager.setUserSuffix(target, "clear".equalsIgnoreCase(value) ? "" : value);
                    groupManager.TabManager();
                    player.sendMessage("§aUpdated suffix for §f" + target.getName() + "§a.");
                }
                openPlayerActionMenu(player, pending.target);
            }
            case ADD_USER_PERM -> {
                Player target = Bukkit.getPlayerExact(pending.target);
                if (target != null) {
                    groupManager.addUserPermission(target, value);
                    PermissionManager.applyGroupPermissions(target);
                    player.sendMessage("§aAdded permission §f" + value + "§a to §f" + target.getName() + "§a.");
                }
                openPlayerActionMenu(player, pending.target);
            }
            case CREATE_TRACK -> {
                groupManager.createTrack(value, Collections.emptyList());
                player.sendMessage("§aCreated track §f" + value + "§a.");
                openTrackDirectory(player, 0);
            }
            case TRACK_ADD_GROUP -> {
                groupManager.addGroupToTrack(pending.target, value);
                groupManager.refreshOnlineMembers();
                player.sendMessage("§aUpdated track §f" + pending.target + "§a.");
                openTrackDetail(player, pending.target);
            }
            case TRACK_REMOVE_GROUP -> {
                groupManager.removeGroupFromTrack(pending.target, value);
                groupManager.refreshOnlineMembers();
                player.sendMessage("§aUpdated track §f" + pending.target + "§a.");
                openTrackDetail(player, pending.target);
            }
        }
    }

    private void prompt(Player player, InputType type, String target, String message) {
        PENDING_INPUT.put(player.getUniqueId(), new PendingInput(type, target));
        player.closeInventory();
        player.sendMessage(message);
    }

    private ItemStack tagItem(ItemStack item, String value) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(valueKey, PersistentDataType.STRING, value);
            item.setItemMeta(meta);
        }
        return item;
    }

    private String readTag(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return "";
        String val = item.getItemMeta().getPersistentDataContainer().get(valueKey, PersistentDataType.STRING);
        return val == null ? "" : val;
    }

    private Map<String, List<String>> gatherPermissionsByPlugin() {
        long now = System.currentTimeMillis();
        if (permCache != null && (now - permCacheTs) < PERM_CACHE_TTL_MS) {
            return permCache;
        }
        Map<String, List<String>> map = new HashMap<>();
        for (org.bukkit.permissions.Permission p : Bukkit.getPluginManager().getPermissions()) {
            if (p == null || p.getName().isBlank()) continue;
            String name = p.getName();
            String key = name.contains(".") ? name.substring(0, name.indexOf('.')).toLowerCase(Locale.ROOT) : "global";
            List<String> list = map.computeIfAbsent(key, k -> new ArrayList<>());
            if (!list.contains(name)) list.add(name);
        }
        for (String s : FALLBACK_PERMISSIONS) {
            String key = s.contains(".") ? s.substring(0, s.indexOf('.')) : "global";
            List<String> list = map.computeIfAbsent(key, k -> new ArrayList<>());
            if (!list.contains(s)) list.add(s);
        }
        for (List<String> list : map.values()) Collections.sort(list);
        permCache = map;
        permCacheTs = now;
        return map;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private enum InputType {
        CREATE_GROUP, RENAME_GROUP, SET_PREFIX, SET_WEIGHT, SET_PARENT, ADD_GROUP_PERM,
        SET_SUFFIX, ADD_USER_PERM, CREATE_TRACK, TRACK_ADD_GROUP, TRACK_REMOVE_GROUP
    }

    private record PendingInput(InputType type, String target) {}

    private static final class MenuHolder implements InventoryHolder {
        private final String mode;
        private final String target;
        private final int page;
        private final String extra;

        private MenuHolder(String mode, String target, int page, String extra) {
            this.mode = mode;
            this.target = target;
            this.page = page;
            this.extra = extra;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
