package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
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
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-game Scoreboard & BossBar HUD Studio (/hud, /scoreboard, /bossbar) with Postgres sync and rank-team preservation.
 */
public final class HudStudioCommand implements CommandExecutor, Listener, TabCompleter {
    private static final Map<UUID, Scoreboard> ACTIVE_BOARDS = new ConcurrentHashMap<>();
    private static final Map<UUID, BossBar> ACTIVE_BARS = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final Map<UUID, PromptMode> pendingPrompts = new ConcurrentHashMap<>();
    private BukkitTask refreshTask;

    public HudStudioCommand(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
    }

    public static boolean hasActiveHudBoard(Player player) {
        return player != null && ACTIVE_BOARDS.containsKey(player.getUniqueId());
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingPrompts.containsKey(player.getUniqueId());
    }

    public void start() {
        if (refreshTask != null) refreshTask.cancel();
        refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                refreshPlayerHud(p);
            }
        }, 20L, 40L);
    }

    public void shutdown() {
        if (refreshTask != null) {
            refreshTask.cancel();
            refreshTask = null;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            removePlayerHud(p);
        }
        ACTIVE_BOARDS.clear();
        ACTIVE_BARS.clear();
    }

    public void syncFromSql(Map<String, String> settings) {
        if (settings == null || settings.isEmpty()) return;
        boolean changed = false;
        if (settings.containsKey("hud_sb_enabled")) {
            boolean v = Boolean.parseBoolean(settings.get("hud_sb_enabled"));
            if (v != plugin.getConfig().getBoolean("hud.scoreboard.enabled", true)) {
                plugin.getConfig().set("hud.scoreboard.enabled", v);
                changed = true;
            }
        }
        if (settings.containsKey("hud_sb_title")) {
            String v = settings.get("hud_sb_title");
            if (!v.equals(plugin.getConfig().getString("hud.scoreboard.title", ""))) {
                plugin.getConfig().set("hud.scoreboard.title", v);
                changed = true;
            }
        }
        if (settings.containsKey("hud_sb_lines")) {
            List<String> list = Arrays.asList(settings.get("hud_sb_lines").split("\\n"));
            if (!list.equals(plugin.getConfig().getStringList("hud.scoreboard.lines"))) {
                plugin.getConfig().set("hud.scoreboard.lines", list);
                changed = true;
            }
        }
        if (settings.containsKey("hud_bb_enabled")) {
            boolean v = Boolean.parseBoolean(settings.get("hud_bb_enabled"));
            if (v != plugin.getConfig().getBoolean("hud.bossbar.enabled", true)) {
                plugin.getConfig().set("hud.bossbar.enabled", v);
                changed = true;
            }
        }
        if (settings.containsKey("hud_bb_text")) {
            String v = settings.get("hud_bb_text");
            if (!v.equals(plugin.getConfig().getString("hud.bossbar.text", ""))) {
                plugin.getConfig().set("hud.bossbar.text", v);
                changed = true;
            }
        }
        if (settings.containsKey("hud_bb_color")) {
            String v = settings.get("hud_bb_color");
            if (!v.equals(plugin.getConfig().getString("hud.bossbar.color", "RED"))) {
                plugin.getConfig().set("hud.bossbar.color", v);
                changed = true;
            }
        }
        if (changed) {
            Bukkit.getScheduler().runTask(plugin, plugin::saveConfig);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (event.getPlayer().isOnline()) refreshPlayerHud(event.getPlayer());
        }, 10L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingPrompts.remove(event.getPlayer().getUniqueId());
        removePlayerHud(event.getPlayer());
    }

    public void removePlayerHud(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        ACTIVE_BOARDS.remove(id);
        BossBar bar = ACTIVE_BARS.remove(id);
        if (bar != null) {
            try { player.hideBossBar(bar); } catch (Throwable ignored) { }
        }
        var sm = Bukkit.getScoreboardManager();
        if (sm != null && player.getScoreboard() != sm.getMainScoreboard()) {
            player.setScoreboard(sm.getMainScoreboard());
        }
    }

    public void refreshPlayerHud(Player player) {
        if (player == null || !player.isOnline()) return;
        if (!groupManager.isHudEnabled(player)) {
            removePlayerHud(player);
            return;
        }

        boolean sbOn = plugin.getConfig().getBoolean("hud.scoreboard.enabled", true);
        boolean bbOn = plugin.getConfig().getBoolean("hud.bossbar.enabled", true);

        if (sbOn) {
            updateScoreboard(player);
        } else if (ACTIVE_BOARDS.containsKey(player.getUniqueId())) {
            ACTIVE_BOARDS.remove(player.getUniqueId());
            var sm = Bukkit.getScoreboardManager();
            if (sm != null) player.setScoreboard(sm.getMainScoreboard());
        }

        if (bbOn) {
            updateBossBar(player);
        } else {
            BossBar old = ACTIVE_BARS.remove(player.getUniqueId());
            if (old != null) player.hideBossBar(old);
        }
    }

    private void updateScoreboard(Player player) {
        var sm = Bukkit.getScoreboardManager();
        if (sm == null) return;

        Scoreboard board = ACTIVE_BOARDS.computeIfAbsent(player.getUniqueId(), id -> sm.getNewScoreboard());
        String rawTitle = plugin.getConfig().getString("hud.scoreboard.title",
                "<gradient:#ff2e55:#ff9a3c><bold>✦ KRUMPY REALMS ✦</bold></gradient>");
        Component titleComp = TextUtil.parse(replacePlaceholders(player, rawTitle));

        Objective obj = board.getObjective("badapple_hud");
        if (obj == null) {
            obj = board.registerNewObjective("badapple_hud", Criteria.DUMMY, titleComp);
            obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        } else {
            obj.displayName(titleComp);
        }

        List<String> lines = plugin.getConfig().getStringList("hud.scoreboard.lines");
        if (lines.isEmpty()) {
            lines = List.of(
                    "&8&m----------------",
                    "&7Realm: &b{server}",
                    "&7Rank: &f{group}",
                    "&7Coins: &e{coins}",
                    "&7Ping: &a{ping}ms",
                    "&7Online: &f{network_online}",
                    "&8&m----------------",
                    "&ekrumpy.xyz"
            );
        }

        for (String oldEntry : new ArrayList<>(board.getEntries())) {
            if (obj.getScore(oldEntry).isScoreSet()) {
                board.resetScores(oldEntry);
            }
        }

        int maxLines = Math.min(15, lines.size());
        String[] uniqueColors = {"§0", "§1", "§2", "§3", "§4", "§5", "§6", "§7", "§8", "§9", "§a", "§b", "§c", "§d", "§e"};
        for (int i = 0; i < maxLines; i++) {
            String rendered = TextUtil.toLegacySection(replacePlaceholders(player, lines.get(i)));
            String entry = rendered + uniqueColors[i % uniqueColors.length] + "§r";
            if (entry.length() > 40) entry = entry.substring(0, 40);
            obj.getScore(entry).setScore(maxLines - i);
        }

        String testingGroup = groupManager.getTestingGroup(player);
        String suffix = groupManager.getUserSuffix(player);
        String formattedSuffix = suffix.trim().isEmpty() ? "" : ChatColor.translateAlternateColorCodes('&', suffix.trim());
        GroupManager.copyTeamsToScoreboard(sm.getMainScoreboard(), board, player.getName(),
                (testingGroup != null && !testingGroup.isBlank()) ? testingGroup : null, formattedSuffix);

        if (player.getScoreboard() != board) {
            player.setScoreboard(board);
        }
    }

    private void updateBossBar(Player player) {
        String rawText = plugin.getConfig().getString("hud.bossbar.text",
                "&c🍎 &fWelcome to &eKrumpy Realms &8│ &7Realm: &b{server} &8│ &7Coins: &e{coins}");
        Component comp = TextUtil.parse(replacePlaceholders(player, rawText));
        BossBar.Color color = parseColor(plugin.getConfig().getString("hud.bossbar.color", "RED"));
        BossBar bar = ACTIVE_BARS.computeIfAbsent(player.getUniqueId(), id ->
                BossBar.bossBar(comp, 1.0f, color, BossBar.Overlay.PROGRESS));
        bar.name(comp);
        bar.color(color);
        player.showBossBar(bar);
    }

    private String replacePlaceholders(Player player, String raw) {
        if (raw == null) return "";
        String server = ChatListener.resolveServerLabel(plugin);
        String rank = groupManager.isTesting(player)
                ? "(testing) " + groupManager.getGroup(player)
                : groupManager.getRealGroup(player);
        double[] tps = Bukkit.getTPS();
        String tpsStr = String.format(Locale.US, "%.1f", tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0);
        return raw.replace("{server}", server)
                .replace("{player}", player.getName())
                .replace("{group}", rank)
                .replace("{coins}", String.valueOf(groupManager.getCoins(player)))
                .replace("{ping}", String.valueOf(Math.max(0, player.getPing())))
                .replace("{network_online}", String.valueOf(BadApple.getNetworkOnlinePlayers()))
                .replace("{online}", String.valueOf(Bukkit.getOnlinePlayers().size()))
                .replace("{tps}", tpsStr);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PromptMode mode = pendingPrompts.remove(player.getUniqueId());
        if (mode == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(msg)) {
            Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openStudio(player); });
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (mode == PromptMode.SCOREBOARD_TITLE) {
                plugin.getConfig().set("hud.scoreboard.title", msg);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_sb_title", msg);
                player.sendMessage("§a✔ Updated Scoreboard title!");
            } else if (mode == PromptMode.SCOREBOARD_LINES) {
                List<String> lines = Arrays.asList(msg.split("\\|"));
                plugin.getConfig().set("hud.scoreboard.lines", lines);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_sb_lines", String.join("\n", lines));
                player.sendMessage("§a✔ Updated Scoreboard lines (" + lines.size() + " lines)!");
            } else if (mode == PromptMode.BOSSBAR_TEXT) {
                plugin.getConfig().set("hud.bossbar.text", msg);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_bb_text", msg);
                player.sendMessage("§a✔ Updated BossBar text!");
            }
            for (Player on : Bukkit.getOnlinePlayers()) refreshPlayerHud(on);
            if (player.isOnline()) openStudio(player);
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open the HUD Studio.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.hud")
                && !groupManager.isAdminOrHigher(player)) {
            player.sendMessage("§cAdmin rank required to customize server HUD.");
            return true;
        }
        MenuNavigation.reset(player);
        openStudio(player);
        return true;
    }

    public void openStudio(Player player) {
        Inventory inv = Bukkit.createInventory(new HudHolder(), 27, "§8HUD Studio (Scoreboard & BossBar)");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        boolean sbOn = plugin.getConfig().getBoolean("hud.scoreboard.enabled", true);
        boolean bbOn = plugin.getConfig().getBoolean("hud.bossbar.enabled", true);
        String bbColor = plugin.getConfig().getString("hud.bossbar.color", "RED");

        inv.setItem(10, GuiItemFactory.createItem(sbOn ? Material.LIME_DYE : Material.GRAY_DYE,
                sbOn ? "§aSidebar Scoreboard: §aON" : "§7Sidebar Scoreboard: §cOFF",
                Collections.singletonList("§eClick to toggle global scoreboard.")));
        inv.setItem(11, GuiItemFactory.createItem(Material.NAME_TAG, "§eEdit Scoreboard Title",
                List.of("§7Current: §r" + TextUtil.toLegacySection(plugin.getConfig().getString("hud.scoreboard.title", "")),
                        "§eClick to set in chat.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§bEdit Scoreboard Lines",
                List.of("§7Separate lines with §f| §7in chat.",
                        "§7Placeholders: {server}, {group}, {coins}, {ping}, {tps}, {network_online}",
                        "§eClick to edit lines.")));

        inv.setItem(14, GuiItemFactory.createItem(bbOn ? Material.DRAGON_BREATH : Material.BARRIER,
                bbOn ? "§dTop BossBar: §aON" : "§7Top BossBar: §cOFF",
                Collections.singletonList("§eClick to toggle global BossBar.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.PAPER, "§6Edit BossBar Text",
                List.of("§7Current: §r" + TextUtil.toLegacySection(plugin.getConfig().getString("hud.bossbar.text", "")),
                        "§eClick to set in chat.")));
        inv.setItem(16, GuiItemFactory.createItem(Material.MAGENTA_DYE, "§bBossBar Color: §e" + bbColor,
                Collections.singletonList("§eClick to cycle BossBar color.")));

        MenuNavigation.placeBackButton(inv, 21, player);
        inv.setItem(22, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof HudHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        switch (slot) {
            case 10 -> {
                boolean next = !plugin.getConfig().getBoolean("hud.scoreboard.enabled", true);
                plugin.getConfig().set("hud.scoreboard.enabled", next);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_sb_enabled", String.valueOf(next));
                for (Player on : Bukkit.getOnlinePlayers()) refreshPlayerHud(on);
                openStudio(player);
            }
            case 11 -> {
                pendingPrompts.put(player.getUniqueId(), PromptMode.SCOREBOARD_TITLE);
                player.closeInventory();
                player.sendMessage("§eType the new Scoreboard title in chat (supports MiniMessage & &, or §ccancel§e):");
            }
            case 12 -> {
                pendingPrompts.put(player.getUniqueId(), PromptMode.SCOREBOARD_LINES);
                player.closeInventory();
                player.sendMessage("§eType Scoreboard lines separated by §f| §e(e.g. §f&7Realm: &b{server}|&7Coins: &e{coins}§e):");
            }
            case 14 -> {
                boolean next = !plugin.getConfig().getBoolean("hud.bossbar.enabled", true);
                plugin.getConfig().set("hud.bossbar.enabled", next);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_bb_enabled", String.valueOf(next));
                for (Player on : Bukkit.getOnlinePlayers()) refreshPlayerHud(on);
                openStudio(player);
            }
            case 15 -> {
                pendingPrompts.put(player.getUniqueId(), PromptMode.BOSSBAR_TEXT);
                player.closeInventory();
                player.sendMessage("§eType the new BossBar text in chat (or §ccancel§e):");
            }
            case 16 -> {
                List<String> colors = List.of("RED", "PINK", "BLUE", "GREEN", "YELLOW", "PURPLE", "WHITE");
                String cur = plugin.getConfig().getString("hud.bossbar.color", "RED").toUpperCase(Locale.ROOT);
                String next = colors.get((Math.max(0, colors.indexOf(cur)) + 1) % colors.size());
                plugin.getConfig().set("hud.bossbar.color", next);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) sqlStorage.setSetting("hud_bb_color", next);
                for (Player on : Bukkit.getOnlinePlayers()) refreshPlayerHud(on);
                openStudio(player);
            }
            case 22 -> player.closeInventory();
            default -> { }
        }
    }

    private static BossBar.Color parseColor(String raw) {
        try { return BossBar.Color.valueOf(raw.trim().toUpperCase(Locale.ROOT)); }
        catch (Exception e) { return BossBar.Color.RED; }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private enum PromptMode { SCOREBOARD_TITLE, SCOREBOARD_LINES, BOSSBAR_TEXT }

    private static final class HudHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
