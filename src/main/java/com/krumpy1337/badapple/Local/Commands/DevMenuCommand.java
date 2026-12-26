package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Management.ServerApi;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Developer-only (/dev) console GUI for SQL pool/table management, cache flushing, API controls, and JVM/world diagnostics.
 */
public final class DevMenuCommand implements CommandExecutor, Listener, TabCompleter {
    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final ServerApi serverApi;
    private final AdminPortalCommand adminPortal;
    private final PluginsMenuCommand pluginsMenu;

    public DevMenuCommand(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage,
                          ServerApi serverApi, AdminPortalCommand adminPortal, PluginsMenuCommand pluginsMenu) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.serverApi = serverApi;
        this.adminPortal = adminPortal;
        this.pluginsMenu = pluginsMenu;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open the /dev menu.");
            return true;
        }
        if (!groupManager.isDeveloper(player)) {
            player.sendMessage("§cDeveloper rank required.");
            return true;
        }
        if (args.length >= 1 && "debug".equalsIgnoreCase(args[0])) {
            String sub = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "toggle";
            switch (sub) {
                case "on", "enable" -> {
                    VerboseLogger.setEnabled(plugin, true);
                    player.sendMessage("§aVerbose Debug Mode enabled (§fverbose-log.txt§a).");
                }
                case "off", "disable" -> {
                    VerboseLogger.setEnabled(plugin, false);
                    player.sendMessage("§eVerbose Debug Mode disabled.");
                }
                case "tail" -> sendVerboseTail(player);
                case "clear" -> {
                    VerboseLogger.clearLog();
                    player.sendMessage("§eCleared §fplugins/BadApple/verbose-log.txt§e.");
                }
                default -> {
                    boolean next = !VerboseLogger.isEnabled();
                    VerboseLogger.setEnabled(plugin, next);
                    player.sendMessage("§7Verbose Debug Mode: " + (next ? "§aON" : "§cOFF"));
                }
            }
            return true;
        }
        MenuNavigation.reset(player);
        openDevMenu(player);
        return true;
    }

    private void sendVerboseTail(Player player) {
        List<String> lines = VerboseLogger.tailLines(10);
        if (lines.isEmpty()) {
            player.sendMessage("§7verbose-log.txt is empty.");
            return;
        }
        player.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        player.sendMessage("§d§lVerbose Log (Last " + lines.size() + " lines)");
        for (String line : lines) {
            player.sendMessage("§7" + line);
        }
        player.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
    }

    public void openDevMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new DevHolder("MAIN"), 54, "§8BadApple Developer Console");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        // Runtime & JVM card (slot 4)
        double[] tps = Bukkit.getTPS();
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        long allocMb = rt.totalMemory() / (1024 * 1024);
        long maxMb = rt.maxMemory() / (1024 * 1024);
        int chunks = 0;
        int entities = 0;
        for (World w : Bukkit.getWorlds()) {
            chunks += w.getLoadedChunks().length;
            entities += w.getEntities().size();
        }
        inv.setItem(4, GuiItemFactory.createItem(Material.REDSTONE_TORCH, "§dJVM & Server Runtime", List.of(
                "§7Java: §f" + System.getProperty("java.version") + " §7| Threads: §f" + Thread.activeCount(),
                String.format(Locale.US, "§7TPS: §a%.2f §7/ %.2f / %.2f",
                        tps.length > 0 ? tps[0] : 20.0, tps.length > 1 ? tps[1] : 20.0, tps.length > 2 ? tps[2] : 20.0),
                "§7Heap: §f" + usedMb + " MB used / " + allocMb + " MB alloc / " + maxMb + " MB max",
                "§7Loaded: §f" + chunks + " chunks §7| §f" + entities + " entities"
        )));

        // Row 1: SQL & Caches
        var pool = sqlStorage.getPoolStats();
        Map<String, Long> counts = sqlStorage.getTableCounts();
        List<String> sqlLore = new ArrayList<>();
        sqlLore.add("§7Backend: §e" + pool.type());
        sqlLore.add("§7Pool: §a" + pool.active() + " active §7/ §f" + pool.idle() + " idle §7/ §f" + pool.total() + " total (wait " + pool.waiting() + ")");
        for (var e : counts.entrySet()) {
            sqlLore.add("§7" + e.getKey() + ": §f" + e.getValue() + " rows");
        }
        sqlLore.add("§eClick to refresh stats.");
        inv.setItem(10, GuiItemFactory.createItem(Material.ENDER_CHEST, "§bSQL Pool & Tables", sqlLore));

        inv.setItem(11, GuiItemFactory.createItem(Material.HOPPER, "§aSync SQL -> Cache",
                List.of("§7Pull latest groups, tracks & online", "§7players from SQL into memory.", "§eClick to sync now.")));

        inv.setItem(12, GuiItemFactory.createItem(Material.ANVIL, "§6Optimize Database",
                List.of("§7Run " + (sqlStorage.isPostgres() ? "ANALYZE" : "VACUUM") + " asynchronously", "§7on the active SQL backend.", "§eClick to optimize.")));

        inv.setItem(13, GuiItemFactory.createItem(Material.COMMAND_BLOCK, "§cFlush & Reload Caches",
                List.of("§7Reload config.yml, GroupConfig,", "§7clear player cache & refresh perms.", "§eClick to flush.")));

        boolean verboseOn = VerboseLogger.isEnabled();
        inv.setItem(14, verboseOn
                ? GuiItemFactory.createGlowingItem(Material.REPEATER, "§dVerbose Debug Mode: §aON",
                List.of("§7File: §fplugins/BadApple/verbose-log.txt",
                        "§7Size: §f" + VerboseLogger.getLogFileSizeKb() + " KB §7| Events: §f" + VerboseLogger.getLoggedCount(),
                        "§eLeft-click: Disable", "§bRight-click: Tail last 10 lines", "§cShift+Right: Clear log file"))
                : GuiItemFactory.createItem(Material.COMPARATOR, "§dVerbose Debug Mode: §cOFF",
                List.of("§7Logs commands, GUIs, chat, 2FA, & SQL", "§7to §fverbose-log.txt §7+ Dev chat.",
                        "§7File size: §f" + VerboseLogger.getLogFileSizeKb() + " KB",
                        "§eLeft-click: Enable", "§bRight-click: Tail last 10 lines", "§cShift+Right: Clear log file")));

        // HTTP API controls
        inv.setItem(15, serverApi.isEnabled()
                ? GuiItemFactory.createGlowingItem(Material.LIME_DYE, "§aHTTP API v1: §aON",
                List.of("§7Bind: §f" + serverApi.getAddress(), "§7Key: " + (serverApi.hasKey() ? "§aConfigured" : "§cNone"), "§eClick to stop API."))
                : GuiItemFactory.createItem(Material.GRAY_DYE, "§cHTTP API v1: §cOFF",
                List.of("§7Bind: §f" + serverApi.getAddress(), "§eClick to start API.")));

        inv.setItem(16, GuiItemFactory.createItem(Material.TRIPWIRE_HOOK, "§eRotate API Key",
                List.of("§7Generate a new Bearer ba_... key", "§7and send a click-to-copy link.", "§cInvalidates old key!")));

        // Row 2: Diagnostics & Navigation
        inv.setItem(19, GuiItemFactory.createItem(Material.GRASS_BLOCK, "§aWorld & Entity Diagnostics",
                List.of("§7Inspect loaded worlds, entities,", "§7and clear dropped items.", "§eClick to open.")));

        boolean twoFaOn = StaffTwoFactorManager.isFeatureEnabled();
        inv.setItem(20, twoFaOn
                ? GuiItemFactory.createGlowingItem(Material.TRIPWIRE_HOOK, "§eStaff 2FA Verification: §aON",
                List.of("§7Requires PIN in chat once per login.", "§eClick to disable."))
                : GuiItemFactory.createItem(Material.LEVER, "§eStaff 2FA Verification: §cOFF",
                List.of("§7Optional PIN unlock for staff.", "§eClick to enable.")));

        inv.setItem(21, GuiItemFactory.createItem(Material.MAGMA_CREAM, "§6Trigger JVM GC",
                Collections.singletonList("§eRun System.gc() and report freed MB.")));

        boolean opAllowed = VanillaOpManager.isVanillaOpAllowed();
        inv.setItem(22, opAllowed
                ? GuiItemFactory.createGlowingItem(Material.GOLDEN_APPLE, "§cVanilla Minecraft OP: §aON",
                List.of("§7Operators: §f" + Bukkit.getOperators().size(), "§eClick to disable & strip OPs."))
                : GuiItemFactory.createItem(Material.SHIELD, "§aVanilla Minecraft OP: §cOFF",
                List.of("§7Group permissions only.", "§eClick to enable OP override.")));

        inv.setItem(23, GuiItemFactory.createItem(Material.BOOKSHELF, "§bPlugins Manager",
                Collections.singletonList("§eOpen interactive /plugins GUI.")));

        inv.setItem(25, GuiItemFactory.createItem(Material.NETHER_STAR, "§cAdmin Portal",
                Collections.singletonList("§eOpen /admin portal.")));

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openWorldsMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new DevHolder("WORLDS"), 27, "§8World Diagnostics");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int idx = 0;
        for (World w : Bukkit.getWorlds()) {
            if (idx >= 7) break;
            int dropped = w.getEntitiesByClass(Item.class).size();
            inv.setItem(10 + idx, GuiItemFactory.createItem(
                    w.getEnvironment() == World.Environment.NETHER ? Material.NETHERRACK
                            : w.getEnvironment() == World.Environment.THE_END ? Material.END_STONE : Material.GRASS_BLOCK,
                    "§a" + w.getName(),
                    List.of(
                            "§7Players: §f" + w.getPlayers().size(),
                            "§7Chunks: §f" + w.getLoadedChunks().length,
                            "§7Entities: §f" + w.getEntities().size() + " §7(Dropped: §e" + dropped + "§7)",
                            "§eClick to clear dropped items."
                    )));
            idx++;
        }

        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to Developer Console."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof DevHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        if ("WORLDS".equals(holder.mode)) {
            if (slot == 22) { openDevMenu(player); return; }
            int idx = slot - 10;
            List<World> worlds = Bukkit.getWorlds();
            if (idx >= 0 && idx < worlds.size()) {
                World w = worlds.get(idx);
                int removed = 0;
                for (Item dropped : w.getEntitiesByClass(Item.class)) {
                    dropped.remove();
                    removed++;
                }
                player.sendMessage("§aCleared §f" + removed + " §adropped items in §f" + w.getName() + "§a.");
                openWorldsMenu(player);
            }
            return;
        }

        switch (slot) {
            case 10 -> openDevMenu(player);
            case 11 -> {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    GroupConfig.syncFromStorage();
                    groupManager.syncOnlinePlayersFromStorage();
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        groupManager.refreshOnlineMembers();
                        player.sendMessage("§aSynced SQL storage into memory caches.");
                        openDevMenu(player);
                    });
                });
            }
            case 12 -> {
                player.sendMessage("§7Running database optimization...");
                sqlStorage.optimizeDatabaseAsync(
                        () -> Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§aDatabase optimization completed.")),
                        err -> Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cOptimization failed: " + err)));
            }
            case 13 -> {
                plugin.reloadConfig();
                groupManager.clearPlayerCache();
                GroupConfig.reload();
                groupManager.refreshOnlineMembers();
                player.sendMessage("§aFlushed all caches and reloaded configuration.");
                openDevMenu(player);
            }
            case 14 -> {
                if (event.getClick().isShiftClick() && event.getClick().isRightClick()) {
                    VerboseLogger.clearLog();
                    player.sendMessage("§eCleared §fplugins/BadApple/verbose-log.txt§e.");
                    openDevMenu(player);
                } else if (event.getClick().isRightClick()) {
                    player.closeInventory();
                    sendVerboseTail(player);
                } else {
                    boolean next = !VerboseLogger.isEnabled();
                    VerboseLogger.setEnabled(plugin, next);
                    player.sendMessage("§7Verbose Debug Mode set to " + (next ? "§aON" : "§cOFF") + "§7.");
                    openDevMenu(player);
                }
            }
            case 15 -> {
                if (serverApi.isEnabled()) {
                    serverApi.stop();
                    player.sendMessage("§eStopped BadApple HTTP API v1.");
                } else {
                    serverApi.start();
                    player.sendMessage("§aStarted BadApple HTTP API v1 on §f" + serverApi.getAddress());
                }
                openDevMenu(player);
            }
            case 16 -> {
                String key = serverApi.generateKey();
                player.closeInventory();
                TextComponent copy = new TextComponent("§aNew API key: §e" + key + " §a[Click to copy]");
                copy.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, key));
                copy.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text("Click to copy API key")));
                player.spigot().sendMessage(copy);
            }
            case 19 -> openWorldsMenu(player);
            case 20 -> {
                boolean next = !StaffTwoFactorManager.isFeatureEnabled();
                StaffTwoFactorManager.setFeatureEnabled(next);
                player.sendMessage("§7Staff 2FA set to " + (next ? "§aON" : "§cOFF") + "§7.");
                openDevMenu(player);
            }
            case 21 -> {
                Runtime rt = Runtime.getRuntime();
                long before = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
                System.gc();
                long after = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
                player.sendMessage("§aGC triggered: §f" + before + " MB §7-> §a" + after + " MB §7(freed " + Math.max(0, before - after) + " MB).");
                openDevMenu(player);
            }
            case 22 -> {
                boolean next = !VanillaOpManager.isVanillaOpAllowed();
                int stripped = VanillaOpManager.setVanillaOpAllowed(next);
                player.sendMessage(next
                        ? "§eVanilla Minecraft OP override §aENABLED."
                        : "§aVanilla Minecraft OP §cDISABLED §7(stripped " + stripped + " OP(s)).");
                openDevMenu(player);
            }
            case 23 -> MenuNavigation.navigate(player, "Developer Console", () -> openDevMenu(player), () -> pluginsMenu.openDirectory(player, 0));
            case 25 -> MenuNavigation.navigate(player, "Developer Console", () -> openDevMenu(player), () -> adminPortal.openPortal(player));
            case 49 -> player.closeInventory();
            default -> { }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && "debug".startsWith(args[0].toLowerCase(Locale.ROOT))) {
            return List.of("debug");
        }
        if (args.length == 2 && "debug".equalsIgnoreCase(args[0])) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("on", "off", "tail", "clear")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private static final class DevHolder implements InventoryHolder {
        private final String mode;

        private DevHolder(String mode) {
            this.mode = mode;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
