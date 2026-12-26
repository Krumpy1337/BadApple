package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Admin Tablist Management GUI (/tablist) and Player Custom Tab Name command (/tabname).
 */
public final class TablistMenuCommand implements CommandExecutor, Listener, TabCompleter {
    private static final int[] REFRESH_PRESETS = {2, 5, 10, 20};
    private static final List<String> ACCESS_MODES = List.of("ALL", "RANKED", "STAFF");
    private static final Map<UUID, PendingPrompt> PENDING = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final NamespacedKey targetPlayerKey;
    private BukkitTask refreshTask;

    public TablistMenuCommand(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.targetPlayerKey = new NamespacedKey(plugin, "tablist_target_player");
    }

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING.containsKey(player.getUniqueId());
    }

    public void startRefreshTask() {
        if (refreshTask != null) refreshTask.cancel();
        int sec = Math.max(2, plugin.getConfig().getInt("tablist.refresh-seconds", 5));
        long ticks = sec * 20L;
        refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!Bukkit.getOnlinePlayers().isEmpty() && plugin.getConfig().getBoolean("tablist.enabled", true)) {
                groupManager.TabManager();
            }
        }, ticks, ticks);
    }

    public void shutdown() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
    }

    public boolean canUseCustomTabName(Player player) {
        if (player == null) return false;
        if (groupManager.isAdminOrHigher(player) || VanillaOpManager.isEffectiveOp(player)) return true;
        String mode = plugin.getConfig().getString("tablist.custom-name-access", "ALL").toUpperCase(Locale.ROOT);
        return switch (mode) {
            case "STAFF" -> groupManager.isStaff(player);
            case "RANKED" -> groupManager.isStaff(player)
                    || player.hasPermission("badapple.tabname")
                    || player.hasPermission("badapple.nickname");
            default -> true;
        };
    }

    public void promptSelfTabName(Player player, Runnable after) {
        if (!canUseCustomTabName(player)) {
            player.sendMessage("§cCustom tablist names are restricted on this server.");
            return;
        }
        PENDING.put(player.getUniqueId(), new PendingPrompt(PromptType.SELF_NAME, player.getName(), after));
        player.closeInventory();
        player.sendMessage("§bTablist » §eType your custom tablist name in chat (max 32 chars, or 'clear' / 'cancel'):");
    }

    public void syncFromSql() {
        if (sqlStorage == null || !sqlStorage.isPostgres()) return;
        boolean changed = false;

        String en = sqlStorage.getSetting("tablist_enabled");
        if (en != null && Boolean.parseBoolean(en) != plugin.getConfig().getBoolean("tablist.enabled", true)) {
            plugin.getConfig().set("tablist.enabled", Boolean.parseBoolean(en));
            changed = true;
        }
        String title = sqlStorage.getSetting("tablist_title");
        if (title != null && !title.equals(plugin.getConfig().getString("tablist.title", ""))) {
            plugin.getConfig().set("tablist.title", title);
            changed = true;
        }
        String div = sqlStorage.getSetting("tablist_dividers");
        if (div != null && Boolean.parseBoolean(div) != plugin.getConfig().getBoolean("tablist.show-dividers", true)) {
            plugin.getConfig().set("tablist.show-dividers", Boolean.parseBoolean(div));
            changed = true;
        }
        String hdr = sqlStorage.getSetting("tablist_header");
        if (hdr != null) {
            List<String> lines = Arrays.asList(hdr.split("\\n"));
            if (!lines.equals(plugin.getConfig().getStringList("tablist.header"))) {
                plugin.getConfig().set("tablist.header", lines);
                changed = true;
            }
        }
        String ftr = sqlStorage.getSetting("tablist_footer");
        if (ftr != null) {
            List<String> lines = Arrays.asList(ftr.split("\\n"));
            if (!lines.equals(plugin.getConfig().getStringList("tablist.footer"))) {
                plugin.getConfig().set("tablist.footer", lines);
                changed = true;
            }
        }
        String gTag = sqlStorage.getSetting("tablist_show_guild");
        if (gTag != null && Boolean.parseBoolean(gTag) != plugin.getConfig().getBoolean("tablist.show-guild-tag", true)) {
            plugin.getConfig().set("tablist.show-guild-tag", Boolean.parseBoolean(gTag));
            changed = true;
        }
        String nicks = sqlStorage.getSetting("tablist_show_nicks");
        if (nicks != null && Boolean.parseBoolean(nicks) != plugin.getConfig().getBoolean("tablist.show-nicknames", true)) {
            plugin.getConfig().set("tablist.show-nicknames", Boolean.parseBoolean(nicks));
            changed = true;
        }
        String ping = sqlStorage.getSetting("tablist_show_ping");
        if (ping != null && Boolean.parseBoolean(ping) != plugin.getConfig().getBoolean("tablist.show-ping-in-list", false)) {
            plugin.getConfig().set("tablist.show-ping-in-list", Boolean.parseBoolean(ping));
            changed = true;
        }
        String access = sqlStorage.getSetting("tablist_name_access");
        if (access != null && !access.equalsIgnoreCase(plugin.getConfig().getString("tablist.custom-name-access", "ALL"))) {
            plugin.getConfig().set("tablist.custom-name-access", access.toUpperCase(Locale.ROOT));
            changed = true;
        }
        String colors = sqlStorage.getSetting("tablist_name_colors");
        if (colors != null && Boolean.parseBoolean(colors) != plugin.getConfig().getBoolean("tablist.allow-custom-name-colors", true)) {
            plugin.getConfig().set("tablist.allow-custom-name-colors", Boolean.parseBoolean(colors));
            changed = true;
        }

        if (changed) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                plugin.saveConfig();
                groupManager.TabManager();
            });
        }
    }

    private void persist(String key, String value) {
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.setSetting(key, value);
        }
    }

    public void openMenu(Player player) {
        var cfg = plugin.getConfig();
        boolean enabled = cfg.getBoolean("tablist.enabled", true);
        String title = cfg.getString("tablist.title", "<gradient:#ff2e55:#ff9a3c><bold>✦ KRUMPY REALMS ✦</bold></gradient>");
        boolean dividers = cfg.getBoolean("tablist.show-dividers", true);
        List<String> header = cfg.getStringList("tablist.header");
        List<String> footer = cfg.getStringList("tablist.footer");
        int refresh = cfg.getInt("tablist.refresh-seconds", 5);
        boolean showGuild = cfg.getBoolean("tablist.show-guild-tag", true);
        boolean showNicks = cfg.getBoolean("tablist.show-nicknames", true);
        boolean showPing = cfg.getBoolean("tablist.show-ping-in-list", false);
        String access = cfg.getString("tablist.custom-name-access", "ALL").toUpperCase(Locale.ROOT);
        boolean allowColors = cfg.getBoolean("tablist.allow-custom-name-colors", true);

        Inventory inv = Bukkit.createInventory(new TablistHolder("MAIN"), 54, "§8Tablist Manager");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createGlowingItem(Material.ITEM_FRAME, "§bTablist Overview", List.of(
                "§7Brand Title: §r" + TextUtil.toLegacySection(title),
                "§7Header Lines: §f" + header.size() + " §7| Footer Lines: §f" + footer.size(),
                "§7Custom Name Access: §e" + access + " §7| Refresh: §b" + refresh + "s",
                "§eClick to refresh tablist for everyone now.")));

        inv.setItem(10, enabled
                ? GuiItemFactory.createGlowingItem(Material.LIME_DYE, "§aTablist Customizer: §aON",
                List.of("§7Custom header, footer & player names active.", "§eClick to disable."))
                : GuiItemFactory.createItem(Material.GRAY_DYE, "§cTablist Customizer: §cOFF",
                List.of("§7Header & footer cleared.", "§eClick to enable.")));

        inv.setItem(11, GuiItemFactory.createItem(Material.NAME_TAG, "§eEdit Server / Brand Title", List.of(
                "§7Current: §r" + TextUtil.toLegacySection(title),
                "§7Supports MiniMessage gradients & & codes.",
                "§eClick to type in chat.")));

        inv.setItem(12, GuiItemFactory.createItem(Material.OAK_SIGN, "§bEdit Header Lines", List.of(
                "§7Lines: §f" + header.size(),
                "§7Placeholders: §f{title} {server} {online}",
                "§f{network_online} {max} {group} {coins}",
                "§eLeft-click: Type lines separated by |",
                "§cRight-click: Reset default header")));

        inv.setItem(13, GuiItemFactory.createItem(Material.BIRCH_SIGN, "§bEdit Footer Lines", List.of(
                "§7Lines: §f" + footer.size(),
                "§7Placeholders: §f{ping} {tps} {player} {tabname}",
                "§eLeft-click: Type lines separated by |",
                "§cRight-click: Reset default footer")));

        inv.setItem(14, dividers
                ? GuiItemFactory.createGlowingItem(Material.IRON_BARS, "§aDivider Bars: §aON",
                List.of("§7Shows sleek ━━━━━━ lines top & bottom.", "§eClick to toggle OFF."))
                : GuiItemFactory.createItem(Material.IRON_BARS, "§7Divider Bars: §cOFF",
                List.of("§7No top/bottom divider lines.", "§eClick to toggle ON.")));

        inv.setItem(15, GuiItemFactory.createItem(Material.CLOCK, "§eAuto-Refresh: §b" + refresh + "s", List.of(
                "§7Updates {ping}, {tps} & player counts.",
                "§eClick to cycle (2s / 5s / 10s / 20s).")));

        inv.setItem(16, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§dManage Player Tab Names", List.of(
                "§7Set or clear custom tablist names",
                "§7for any online player!",
                "§eClick to browse online players.")));

        // Row 2: Entry formatting & permissions
        inv.setItem(19, GuiItemFactory.createItem(showGuild ? Material.SHIELD : Material.GRAY_DYE,
                "§2Guild [TAG] in Tab: " + (showGuild ? "§aON" : "§cOFF"),
                List.of("§7Prepends players' Guild [TAG] in Tab.", "§eClick to toggle.")));

        inv.setItem(20, GuiItemFactory.createItem(showNicks ? Material.BOOK : Material.GRAY_DYE,
                "§eShow /nick in Tab: " + (showNicks ? "§aON" : "§cOFF"),
                List.of("§7Shows /nick when no custom tab name is set.", "§eClick to toggle.")));

        inv.setItem(21, GuiItemFactory.createItem(showPing ? Material.REPEATER : Material.GRAY_DYE,
                "§aShow Ping [ms] in Tab: " + (showPing ? "§aON" : "§cOFF"),
                List.of("§7Appends [12ms] next to player names.", "§eClick to toggle.")));

        inv.setItem(22, GuiItemFactory.createItem(Material.TRIPWIRE_HOOK, "§bSelf Tab Name Access: §e" + access, List.of(
                "§7Controls who can use /tabname & Preferences:",
                "§7• §aALL §7(Everyone)  §7• §eRANKED  §7• §cSTAFF",
                "§eClick to cycle access level.")));

        inv.setItem(23, GuiItemFactory.createItem(allowColors ? Material.MAGENTA_DYE : Material.GRAY_DYE,
                "§dColors in Tab Names: " + (allowColors ? "§aON" : "§cOFF"),
                List.of("§7Allow & codes / gradients in /tabname.", "§eClick to toggle.")));

        String myTab = groupManager.getCustomTabName(player);
        inv.setItem(24, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§aSet My Custom Tab Name", List.of(
                "§7Current: §r" + (myTab.isEmpty() ? "§8Default (" + player.getName() + ")" : TextUtil.toLegacySection(myTab)),
                "§eLeft-click: Type new tab name",
                "§cRight-click: Clear my custom tab name")));

        // Row 3: 5 Signature Presets
        inv.setItem(29, GuiItemFactory.createItem(Material.NETHER_STAR, "§cPreset: Krumpy Realms Signature",
                List.of("§7Gradient title, Realm/Online/Rank/Coins", "§7header + Ping/TPS/Welcome footer.", "§eClick to apply.")));
        inv.setItem(30, GuiItemFactory.createItem(Material.APPLE, "§4Preset: BadApple Cyber Minimal",
                List.of("§7Compact crimson header, no dividers.", "§eClick to apply.")));
        inv.setItem(31, GuiItemFactory.createItem(Material.BEACON, "§bPreset: Network Stats Pro",
                List.of("§7Focused on TPS, Ping, Server & Online stats.", "§eClick to apply.")));
        inv.setItem(32, GuiItemFactory.createItem(Material.GOLDEN_HELMET, "§6Preset: Guilds & RPG",
                List.of("§7Highlights Guild [TAG], Coins & Realm.", "§eClick to apply.")));
        inv.setItem(33, GuiItemFactory.createItem(Material.PAPER, "§fPreset: Classic Clean",
                List.of("§7Minimal clean server header & footer.", "§eClick to apply.")));

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openPlayersMenu(Player admin) {
        Inventory inv = Bukkit.createInventory(new TablistHolder("PLAYERS"), 54, "§8Player Tablist Names");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        int[] slots = GuiItemFactory.CONTENT_SLOTS_54;
        for (int i = 0; i < online.size() && i < slots.length; i++) {
            Player target = online.get(i);
            String custom = groupManager.getCustomTabName(target);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(target);
                sm.setDisplayName("§b" + target.getName());
                sm.setLore(List.of(
                        "§7Rank: §f" + groupManager.getRealGroup(target),
                        "§7Custom Tab Name: " + (custom.isEmpty() ? "§8None" : "§r" + TextUtil.toLegacySection(custom)),
                        "",
                        "§eLeft-click: Set custom tab name",
                        "§cRight-click: Clear custom tab name"));
                sm.getPersistentDataContainer().set(targetPlayerKey, PersistentDataType.STRING, target.getName());
                head.setItemMeta(sm);
            }
            inv.setItem(slots[i], head);
        }

        inv.setItem(48, GuiItemFactory.createBackButton("§7Return to Tablist Manager"));
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        admin.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof TablistHolder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack clicked = event.getCurrentItem();
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        int slot = event.getSlot();
        if ("PLAYERS".equals(holder.mode)) {
            if (slot == 48) { openMenu(player); return; }
            if (slot == 49) { player.closeInventory(); return; }
            if (clicked == null || !clicked.hasItemMeta()) return;
            String targetName = clicked.getItemMeta().getPersistentDataContainer().get(targetPlayerKey, PersistentDataType.STRING);
            if (targetName == null || targetName.isBlank()) return;
            Player target = Bukkit.getPlayerExact(targetName);
            if (target == null) {
                player.sendMessage("§cPlayer is no longer online.");
                openPlayersMenu(player);
                return;
            }
            if (event.getClick().isRightClick()) {
                groupManager.setCustomTabName(target, "");
                player.sendMessage("§aCleared custom tablist name for §f" + target.getName() + "§a.");
                openPlayersMenu(player);
            } else {
                PENDING.put(player.getUniqueId(), new PendingPrompt(PromptType.ADMIN_PLAYER_NAME, target.getName(), () -> openPlayersMenu(player)));
                player.closeInventory();
                player.sendMessage("§bTablist » §eType new custom tab name for §f" + target.getName() + " §e(or 'clear' / 'cancel'):");
            }
            return;
        }

        boolean right = event.getClick().isRightClick();
        switch (slot) {
            case 4 -> {
                groupManager.TabManager();
                player.sendMessage("§aRefreshed tablist for all online players.");
                openMenu(player);
            }
            case 10 -> {
                boolean next = !plugin.getConfig().getBoolean("tablist.enabled", true);
                plugin.getConfig().set("tablist.enabled", next);
                plugin.saveConfig();
                persist("tablist_enabled", String.valueOf(next));
                groupManager.TabManager();
                openMenu(player);
            }
            case 11 -> {
                PENDING.put(player.getUniqueId(), new PendingPrompt(PromptType.TITLE, "", () -> openMenu(player)));
                player.closeInventory();
                player.sendMessage("§bTablist » §eType new Server/Brand Title in chat (supports & codes & MiniMessage, or 'cancel'):");
            }
            case 12 -> {
                if (right) {
                    List<String> def = List.of("{title}", "&7Realm: &b{server} &8│ &7Online: &a{network_online}&7/&f{max}", "&7Rank: &f{group} &8│ &7Coins: &e{coins}");
                    plugin.getConfig().set("tablist.header", def);
                    plugin.saveConfig();
                    persist("tablist_header", String.join("\n", def));
                    groupManager.TabManager();
                    openMenu(player);
                } else {
                    PENDING.put(player.getUniqueId(), new PendingPrompt(PromptType.HEADER, "", () -> openMenu(player)));
                    player.closeInventory();
                    player.sendMessage("§bTablist » §eType Header lines separated by §f| §e(e.g. §f{title} | &7Online: &a{network_online}§e, or 'cancel'):");
                }
            }
            case 13 -> {
                if (right) {
                    List<String> def = List.of("&7Ping: &a{ping}ms &8│ &7TPS: &a{tps}", "&eWelcome, &f{tabname}&e! &8• &bkrumpy.xyz");
                    plugin.getConfig().set("tablist.footer", def);
                    plugin.saveConfig();
                    persist("tablist_footer", String.join("\n", def));
                    groupManager.TabManager();
                    openMenu(player);
                } else {
                    PENDING.put(player.getUniqueId(), new PendingPrompt(PromptType.FOOTER, "", () -> openMenu(player)));
                    player.closeInventory();
                    player.sendMessage("§bTablist » §eType Footer lines separated by §f| §e(or 'cancel'):");
                }
            }
            case 14 -> {
                boolean next = !plugin.getConfig().getBoolean("tablist.show-dividers", true);
                plugin.getConfig().set("tablist.show-dividers", next);
                plugin.saveConfig();
                persist("tablist_dividers", String.valueOf(next));
                groupManager.TabManager();
                openMenu(player);
            }
            case 15 -> {
                int cur = plugin.getConfig().getInt("tablist.refresh-seconds", 5);
                int next = REFRESH_PRESETS[0];
                for (int p : REFRESH_PRESETS) {
                    if (p > cur) { next = p; break; }
                }
                plugin.getConfig().set("tablist.refresh-seconds", next);
                plugin.saveConfig();
                startRefreshTask();
                openMenu(player);
            }
            case 16 -> openPlayersMenu(player);
            case 19 -> {
                boolean next = !plugin.getConfig().getBoolean("tablist.show-guild-tag", true);
                plugin.getConfig().set("tablist.show-guild-tag", next);
                plugin.saveConfig();
                persist("tablist_show_guild", String.valueOf(next));
                groupManager.TabManager();
                openMenu(player);
            }
            case 20 -> {
                boolean next = !plugin.getConfig().getBoolean("tablist.show-nicknames", true);
                plugin.getConfig().set("tablist.show-nicknames", next);
                plugin.saveConfig();
                persist("tablist_show_nicks", String.valueOf(next));
                groupManager.TabManager();
                openMenu(player);
            }
            case 21 -> {
                boolean next = !plugin.getConfig().getBoolean("tablist.show-ping-in-list", false);
                plugin.getConfig().set("tablist.show-ping-in-list", next);
                plugin.saveConfig();
                persist("tablist_show_ping", String.valueOf(next));
                groupManager.TabManager();
                openMenu(player);
            }
            case 22 -> {
                String cur = plugin.getConfig().getString("tablist.custom-name-access", "ALL").toUpperCase(Locale.ROOT);
                int idx = ACCESS_MODES.indexOf(cur);
                String next = ACCESS_MODES.get((idx + 1) % ACCESS_MODES.size());
                plugin.getConfig().set("tablist.custom-name-access", next);
                plugin.saveConfig();
                persist("tablist_name_access", next);
                openMenu(player);
            }
            case 23 -> {
                boolean next = !plugin.getConfig().getBoolean("tablist.allow-custom-name-colors", true);
                plugin.getConfig().set("tablist.allow-custom-name-colors", next);
                plugin.saveConfig();
                persist("tablist_name_colors", String.valueOf(next));
                groupManager.TabManager();
                openMenu(player);
            }
            case 24 -> {
                if (right) {
                    groupManager.setCustomTabName(player, "");
                    player.sendMessage("§aCleared your custom tablist name.");
                    openMenu(player);
                } else {
                    promptSelfTabName(player, () -> openMenu(player));
                }
            }
            case 29 -> applyPreset(player, "<gradient:#ff2e55:#ff9a3c><bold>✦ KRUMPY REALMS ✦</bold></gradient>", true,
                    List.of("{title}", "&7Realm: &b{server} &8│ &7Online: &a{network_online}&7/&f{max}", "&7Rank: &f{group} &8│ &7Coins: &e{coins}"),
                    List.of("&7Ping: &a{ping}ms &8│ &7TPS: &a{tps}", "&eWelcome, &f{tabname}&e! &8• &bkrumpy.xyz"));
            case 30 -> applyPreset(player, "<gradient:#ff1e42:#ff6b6b><bold>🍎 BADAPPLE</bold></gradient>", false,
                    List.of("{title} &8│ &f{server}", "&7Players: &a{network_online}&7/&f{max} &8• &7Rank: &f{group}"),
                    List.of("&7Ping: &a{ping}ms &8│ &bkrumpy.xyz"));
            case 31 -> applyPreset(player, "<gradient:#33ccff:#55ff99><bold>⚡ KRUMPY NETWORK ⚡</bold></gradient>", true,
                    List.of("{title}", "&7Server: &b{server} &8│ &7TPS: &a{tps} &8│ &7Ping: &a{ping}ms"),
                    List.of("&7Online: &a{network_online}&7/&f{max} &8│ &7Coins: &e{coins}"));
            case 32 -> applyPreset(player, "<gradient:#ffcc00:#ff6600><bold>★ KRUMPY REALMS ★</bold></gradient>", true,
                    List.of("{title}", "&7Guild: &6{guild} &8│ &7Rank: &f{group}", "&7Coins: &e{coins} &8│ &7Realm: &b{server}"),
                    List.of("&eAdventurer: &f{tabname} &8• &7Ping: &a{ping}ms"));
            case 33 -> applyPreset(player, "&b&lKrumpy Realms", false,
                    List.of("{title}", "&7Players: &f{online}/{max} &8• &7Server: &b{server}"),
                    List.of("&7Welcome, &f{tabname}&7!"));
            case 49 -> player.closeInventory();
            default -> { }
        }
    }

    private void applyPreset(Player player, String title, boolean dividers, List<String> header, List<String> footer) {
        plugin.getConfig().set("tablist.enabled", true);
        plugin.getConfig().set("tablist.title", title);
        plugin.getConfig().set("tablist.show-dividers", dividers);
        plugin.getConfig().set("tablist.header", header);
        plugin.getConfig().set("tablist.footer", footer);
        plugin.saveConfig();
        persist("tablist_enabled", "true");
        persist("tablist_title", title);
        persist("tablist_dividers", String.valueOf(dividers));
        persist("tablist_header", String.join("\n", header));
        persist("tablist_footer", String.join("\n", footer));
        groupManager.TabManager();
        player.sendMessage("§aApplied Tablist preset!");
        openMenu(player);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingPrompt prompt = PENDING.remove(player.getUniqueId());
        if (prompt == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("cancel".equalsIgnoreCase(msg)) {
                player.sendMessage("§eCancelled.");
                if (prompt.after != null) prompt.after.run();
                return;
            }
            switch (prompt.type) {
                case TITLE -> {
                    plugin.getConfig().set("tablist.title", msg);
                    plugin.saveConfig();
                    persist("tablist_title", msg);
                    groupManager.TabManager();
                    player.sendMessage("§aUpdated Tablist Title!");
                }
                case HEADER -> {
                    List<String> lines = splitLines(msg);
                    plugin.getConfig().set("tablist.header", lines);
                    plugin.saveConfig();
                    persist("tablist_header", String.join("\n", lines));
                    groupManager.TabManager();
                    player.sendMessage("§aUpdated Tablist Header (" + lines.size() + " lines)!");
                }
                case FOOTER -> {
                    List<String> lines = splitLines(msg);
                    plugin.getConfig().set("tablist.footer", lines);
                    plugin.saveConfig();
                    persist("tablist_footer", String.join("\n", lines));
                    groupManager.TabManager();
                    player.sendMessage("§aUpdated Tablist Footer (" + lines.size() + " lines)!");
                }
                case SELF_NAME -> applyCustomName(player, player, msg);
                case ADMIN_PLAYER_NAME -> {
                    Player target = Bukkit.getPlayerExact(prompt.targetName);
                    if (target == null) player.sendMessage("§cPlayer is no longer online.");
                    else applyCustomName(player, target, msg);
                }
            }
            if (prompt.after != null) prompt.after.run();
        });
    }

    private void applyCustomName(Player actor, Player target, String raw) {
        if ("clear".equalsIgnoreCase(raw) || "reset".equalsIgnoreCase(raw) || "off".equalsIgnoreCase(raw)) {
            groupManager.setCustomTabName(target, "");
            actor.sendMessage("§aCleared custom tablist name for §f" + target.getName() + "§a.");
            VerboseLogger.log("TAB", actor.getName() + " cleared custom tab name for " + target.getName());
            return;
        }
        String clean = raw.length() > 48 ? raw.substring(0, 48) : raw;
        groupManager.setCustomTabName(target, clean);
        actor.sendMessage("§aSet custom tablist name for §f" + target.getName() + " §ato §r" + TextUtil.toLegacySection(clean));
        VerboseLogger.log("TAB", actor.getName() + " set custom tab name for " + target.getName() + " -> " + clean);
    }

    private static List<String> splitLines(String raw) {
        String[] parts = raw.split("\\|");
        List<String> out = new ArrayList<>();
        for (String p : parts) out.add(p.trim());
        return out.isEmpty() ? List.of(raw) : out;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PENDING.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            if ("tablist".equalsIgnoreCase(command.getName()) && args.length >= 1 && "reload".equalsIgnoreCase(args[0])) {
                groupManager.TabManager();
                sender.sendMessage("§aRefreshed tablist.");
            } else {
                sender.sendMessage("§cOnly players can use this command.");
            }
            return true;
        }

        if ("tabname".equalsIgnoreCase(command.getName())) {
            if (!canUseCustomTabName(player)) {
                player.sendMessage("§cCustom tablist names are restricted to higher ranks/staff.");
                return true;
            }
            if (args.length == 0) {
                promptSelfTabName(player, null);
                return true;
            }
            applyCustomName(player, player, String.join(" ", args));
            return true;
        }

        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.tablist")
                && !groupManager.isAdminOrHigher(player)) {
            player.sendMessage("§cAdmin rank required to manage tablist.");
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("reload".equals(sub) || "refresh".equals(sub)) {
                groupManager.TabManager();
                player.sendMessage("§aRefreshed tablist for all online players.");
                return true;
            }
            if ("title".equals(sub) && args.length >= 2) {
                String t = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                plugin.getConfig().set("tablist.title", t);
                plugin.saveConfig();
                persist("tablist_title", t);
                groupManager.TabManager();
                player.sendMessage("§aUpdated Tablist Title!");
                return true;
            }
            if ("setname".equals(sub) && args.length >= 3) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    player.sendMessage("§cPlayer '" + args[1] + "' is not online.");
                    return true;
                }
                applyCustomName(player, target, String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
                return true;
            }
        }

        MenuNavigation.reset(player);
        openMenu(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if ("tabname".equalsIgnoreCase(command.getName())) {
            return args.length == 1 ? List.of("clear") : Collections.emptyList();
        }
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("reload", "title", "setname")) {
                if (s.startsWith(p)) out.add(s);
            }
            return out;
        }
        if (args.length == 2 && "setname".equalsIgnoreCase(args[0])) {
            String p = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player on : Bukkit.getOnlinePlayers()) {
                if (on.getName().toLowerCase(Locale.ROOT).startsWith(p)) out.add(on.getName());
            }
            return out;
        }
        return Collections.emptyList();
    }

    private enum PromptType { TITLE, HEADER, FOOTER, SELF_NAME, ADMIN_PLAYER_NAME }
    private record PendingPrompt(PromptType type, String targetName, Runnable after) {}

    private static final class TablistHolder implements InventoryHolder {
        final String mode;
        TablistHolder(String mode) { this.mode = mode; }
        @Override public Inventory getInventory() { return null; }
    }
}
