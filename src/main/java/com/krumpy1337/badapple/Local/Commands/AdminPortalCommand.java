package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.Management.ProtocolPluginManager;
import com.krumpy1337.badapple.Local.Management.ServerApi;
import com.krumpy1337.badapple.Local.NPC.NpcStudioCommand;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkMenuCommand;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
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

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Unified /admin server portal GUI for runtime toggles, cross-version bridges, storage/API status, and staff shortcuts.
 */
public final class AdminPortalCommand implements CommandExecutor, Listener, TabCompleter {
    private final BadApple plugin;
    private final GroupManager groupManager;
    private final ServerApi serverApi;
    private final SqlStorage sqlStorage;
    private final ProtocolPluginManager protocolManager;
    private final GroupMenuCommand groupMenuCommand;
    private final PunishMenuCommand punishMenuCommand;
    private final ChunkMenuCommand chunkMenuCommand;
    private final TpCommand tpCommand;
    private final CosmeticsCommand cosmeticsCommand;
    private PluginsMenuCommand pluginsMenu;
    private DevMenuCommand devMenu;
    private PlayerJoinListener playerJoinListener;
    private ChatMenuCommand chatMenu;
    private NpcStudioCommand npcStudio;
    private SetupModeManager setupModeManager;
    private ServerBioCommand serverBioMenu;
    private TablistMenuCommand tablistMenu;
    private SetupCommand setupCommand;
    private HudStudioCommand hudStudio;
    private ReportTicketManager ticketManager;

    public void setSetupCommand(SetupCommand setupCommand) {
        this.setupCommand = setupCommand;
    }

    public void setExtraMenus(HudStudioCommand hudStudio, ReportTicketManager ticketManager) {
        this.hudStudio = hudStudio;
        this.ticketManager = ticketManager;
    }

    public AdminPortalCommand(BadApple plugin, GroupManager groupManager, ServerApi serverApi, SqlStorage sqlStorage,
                              ProtocolPluginManager protocolManager, GroupMenuCommand groupMenuCommand,
                              PunishMenuCommand punishMenuCommand, ChunkMenuCommand chunkMenuCommand,
                              TpCommand tpCommand, CosmeticsCommand cosmeticsCommand) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.serverApi = serverApi;
        this.sqlStorage = sqlStorage;
        this.protocolManager = protocolManager;
        this.groupMenuCommand = groupMenuCommand;
        this.punishMenuCommand = punishMenuCommand;
        this.chunkMenuCommand = chunkMenuCommand;
        this.tpCommand = tpCommand;
        this.cosmeticsCommand = cosmeticsCommand;
    }

    public void setSubMenus(PluginsMenuCommand pluginsMenu, DevMenuCommand devMenu,
                            PlayerJoinListener playerJoinListener, ChatMenuCommand chatMenu,
                            NpcStudioCommand npcStudio, SetupModeManager setupModeManager,
                            ServerBioCommand serverBioMenu, TablistMenuCommand tablistMenu) {
        this.pluginsMenu = pluginsMenu;
        this.devMenu = devMenu;
        this.playerJoinListener = playerJoinListener;
        this.chatMenu = chatMenu;
        this.npcStudio = npcStudio;
        this.setupModeManager = setupModeManager;
        this.serverBioMenu = serverBioMenu;
        this.tablistMenu = tablistMenu;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open the /admin portal GUI.");
            return true;
        }
        if (!groupManager.isAdminOrHigher(player)) {
            player.sendMessage("§cAdmin rank or higher required.");
            return true;
        }
        MenuNavigation.reset(player);
        openPortal(player);
        return true;
    }

    public void openPortal(Player player) {
        Inventory inv = Bukkit.createInventory(new AdminHolder("PORTAL"), 54, "§8BadApple Admin Portal");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        // Top info card (slot 4)
        double[] tps = Bukkit.getTPS();
        long usedMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024);
        long maxMb = Runtime.getRuntime().maxMemory() / (1024 * 1024);
        inv.setItem(4, GuiItemFactory.createItem(Material.NETHER_STAR, "§bServer Overview", List.of(
                String.format(Locale.US, "§7TPS: §a%.2f §7| Online: §f%d/%d",
                        tps.length > 0 ? tps[0] : 20.0, Bukkit.getOnlinePlayers().size(), Bukkit.getMaxPlayers()),
                "§7Memory: §f" + usedMb + " MB / " + maxMb + " MB",
                "§7Storage: §e" + (sqlStorage != null ? sqlStorage.getType() : "yaml"),
                "§7HTTP API: " + (serverApi.isEnabled() ? "§a" + serverApi.getAddress() : "§cdisabled")
        )));

        // Row 1: Server toggles
        boolean maintenance = plugin.getConfig().getBoolean("maintenance.enabled", false);
        inv.setItem(10, maintenance
                ? GuiItemFactory.createGlowingItem(Material.REDSTONE_BLOCK, "§cMaintenance: §aON",
                List.of("§7Non-staff players are blocked.", "§eClick to disable."))
                : GuiItemFactory.createItem(Material.EMERALD_BLOCK, "§aMaintenance: §cOFF",
                List.of("§7Server is open to players.", "§eClick to enable.")));

        World world = player.getWorld();
        boolean pvp = world.getPVP();
        inv.setItem(11, GuiItemFactory.createItem(pvp ? Material.DIAMOND_SWORD : Material.WOODEN_SWORD,
                pvp ? "§cPvP (" + world.getName() + "): §aON" : "§aPvP (" + world.getName() + "): §cOFF",
                Collections.singletonList("§eClick to toggle PvP in this world.")));

        boolean whitelist = Bukkit.hasWhitelist();
        inv.setItem(12, GuiItemFactory.createItem(whitelist ? Material.PAPER : Material.MAP,
                whitelist ? "§eWhitelist: §aON" : "§7Whitelist: §cOFF",
                Collections.singletonList("§eClick to toggle server whitelist.")));

        Difficulty diff = world.getDifficulty();
        inv.setItem(13, GuiItemFactory.createItem(Material.IRON_CHESTPLATE, "§6Difficulty: §f" + diff.name(),
                Collections.singletonList("§eClick to cycle difficulty.")));

        inv.setItem(14, GuiItemFactory.createItem(Material.SUNFLOWER, "§eSet Day & Clear Weather",
                Collections.singletonList("§eClick to set sunny daytime in " + world.getName() + ".")));

        inv.setItem(15, GuiItemFactory.createItem(Material.CLOCK, "§9Set Night",
                Collections.singletonList("§eClick to set nighttime in " + world.getName() + ".")));

        boolean cosmeticsOn = plugin.getConfig().getBoolean("cosmetics.enabled", true);
        inv.setItem(16, GuiItemFactory.createItem(cosmeticsOn ? Material.FIREWORK_ROCKET : Material.BARRIER,
                cosmeticsOn ? "§dGlobal Cosmetics: §aON" : "§dGlobal Cosmetics: §cOFF",
                Collections.singletonList("§eClick to toggle cosmetic effects.")));

        // Row 2: Join/Quit toggle, Cross-version bridges, Reload
        boolean joinQuit = plugin.getConfig().getBoolean("messages.show-join-quit", true);
        inv.setItem(19, GuiItemFactory.createItem(joinQuit ? Material.OAK_SIGN : Material.DARK_OAK_SIGN,
                joinQuit ? "§aJoin/Quit Messages: §aON" : "§7Join/Quit Messages: §cOFF",
                Collections.singletonList("§eClick to toggle join/quit announcements.")));

        String mode = plugin.getConfig().getString("server.mode", "smp").toUpperCase(Locale.ROOT);
        inv.setItem(20, GuiItemFactory.createItem(Material.BEACON, "§bServer Mode: §e" + mode,
                List.of("§7Velocity: " + (plugin.isVelocityProxy() ? "§aEnabled" : "§cDisabled"),
                        "§eClick to switch Lobby / SMP / Creative / Minigame.")));

        boolean crossChat = plugin.getConfig().getBoolean("chat.cross-server", false);
        inv.setItem(21, GuiItemFactory.createItem(crossChat ? Material.ECHO_SHARD : Material.GRAY_DYE,
                crossChat ? "§bCross-Server Chat: §aON" : "§7Cross-Server Chat: §cOFF",
                crossChat
                        ? List.of("§7Format: §8[§bServer§8] §f[Group] Player",
                                "§7Relaying chat across Postgres servers.",
                                "§eClick to disable.")
                        : List.of("§7Format: §f[Group] Player (local only)",
                                "§eClick to enable cross-server chat.")));

        inv.setItem(22, GuiItemFactory.createItem(Material.ENDER_PEARL, "§bCross-Version & Bridges",
                List.of("§7Manage ViaVersion, ViaBackwards,", "§7ViaRewind & Geyser from Modrinth.", "§eClick to open.")));

        if (chatMenu != null) {
            inv.setItem(23, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§bChat Manager & Styling",
                    List.of("§7Mute/clear chat, slowmode, word filter,", "§7MiniMessage styling & presets.", "§eClick to open /chatmenu.")));
        }

        if (npcStudio != null && setupModeManager != null) {
            boolean inSetup = SetupModeManager.isInSetup(player);
            inv.setItem(24, GuiItemFactory.createItem(Material.TOTEM_OF_UNDYING, "§6NPCs, Shops, Quests & /worldsetup",
                    List.of("§7World Setup Mode: " + (inSetup ? "§aON" : "§cOFF"),
                            "§eLeft-click: Open /npc Studio",
                            "§bRight-click: Toggle /worldsetup Mode")));
        }

        inv.setItem(25, GuiItemFactory.createItem(Material.COMMAND_BLOCK, "§aReload BadApple",
                List.of("§7Reload config.yml, groups, tracks,", "§7and refresh online permissions.", "§eClick to reload.")));

        // Row 3: Quick tool shortcuts
        inv.setItem(29, GuiItemFactory.createItem(Material.NAME_TAG, "§aGroups & Ranks",
                Collections.singletonList("§eOpen Group Manager.")));
        inv.setItem(30, GuiItemFactory.createItem(Material.IRON_AXE, "§cPunish Menu",
                Collections.singletonList("§eOpen Moderation GUI.")));
        inv.setItem(31, GuiItemFactory.createItem(Material.COMPASS, "§bChunk Pre-Generator",
                Collections.singletonList("§eOpen Async Spiral Pregen.")));
        inv.setItem(32, GuiItemFactory.createItem(Material.ENDER_EYE, "§dTeleport Players",
                Collections.singletonList("§eOpen Staff Teleport GUI.")));
        inv.setItem(33, GuiItemFactory.createItem(Material.CHEST, "§6Cosmetics Menu",
                Collections.singletonList("§eOpen Cosmetics GUI.")));
        if (pluginsMenu != null) {
            inv.setItem(34, GuiItemFactory.createItem(Material.BOOKSHELF, "§bPlugins Manager",
                    Collections.singletonList("§eOpen interactive /plugins GUI.")));
        }
        if (devMenu != null && groupManager.isDeveloper(player)) {
            inv.setItem(28, GuiItemFactory.createItem(Material.REDSTONE_TORCH, "§dDeveloper Console",
                    Collections.singletonList("§eOpen /dev SQL & JVM console.")));
        }

        boolean twoFaOn = StaffTwoFactorManager.isFeatureEnabled();
        inv.setItem(37, twoFaOn
                ? GuiItemFactory.createGlowingItem(Material.TRIPWIRE_HOOK, "§eStaff 2FA Verification: §aON",
                List.of("§7Staff must enter their PIN in chat", "§7once per login to unlock commands.", "§eClick to disable."))
                : GuiItemFactory.createItem(Material.LEVER, "§eStaff 2FA Verification: §cOFF",
                List.of("§7Optional PIN unlock for staff.", "§eClick to enable.")));

        boolean opAllowed = VanillaOpManager.isVanillaOpAllowed();
        int opCount = Bukkit.getOperators().size();
        inv.setItem(38, opAllowed
                ? GuiItemFactory.createGlowingItem(Material.GOLDEN_APPLE, "§cVanilla Minecraft OP: §aON (Override)",
                List.of("§7Operators in ops.json: §f" + opCount,
                        "§7Vanilla /op & /deop are allowed.",
                        "§cClick to disable & strip all OPs (recommended)."))
                : GuiItemFactory.createItem(Material.SHIELD, "§aVanilla Minecraft OP: §cOFF (Secure)",
                List.of("§7Permissions are managed 100% by BadApple.",
                        "§7Vanilla /op & /deop are blocked (ops.json: " + opCount + ").",
                        "§eClick to enable OP override.")));

        if (serverBioMenu != null) {
            boolean centered = plugin.getConfig().getBoolean("server-bio.center-lines", true);
            inv.setItem(39, GuiItemFactory.createItem(Material.PAINTING, "§6Server Bio & MOTD Customizer",
                    List.of("§7Hypixel-style 2-line server list MOTD",
                            "§7Centering: " + (centered ? "§aON" : "§eOFF"),
                            "§eClick to open /serverbio customizer.")));

            int maxSlots = Math.max(1, plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers()));
            inv.setItem(40, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§bMax Player Slots: §e" + maxSlots,
                    List.of("§7Left-click: Open Bio & Slot Editor",
                            "§7Right-click: Cycle preset (" + maxSlots + " -> " + ServerBioCommand.nextSlotPreset(maxSlots) + ")")));
        }

        if (tablistMenu != null) {
            boolean tabOn = plugin.getConfig().getBoolean("tablist.enabled", true);
            inv.setItem(41, GuiItemFactory.createItem(Material.ITEM_FRAME, "§dTablist Manager & Names",
                    List.of("§7Status: " + (tabOn ? "§aON" : "§cOFF"),
                            "§7Customize header, footer, presets",
                            "§7& player custom tablist names.",
                            "§eClick to open /tablist.")));
        }

        if (setupCommand != null) {
            boolean linked = setupCommand.isNodeyardLinked();
            inv.setItem(42, GuiItemFactory.createItem(Material.RECOVERY_COMPASS, "§aServer Fleet & /setup",
                    List.of("§7Nodeyard Cloud: " + (linked ? "§aLinked" : "§7Standalone"),
                            "§7View deployed servers, deploy new",
                            "§7realms & run the Setup Wizard.",
                            "§eClick to open /setup.")));
        }
        if (hudStudio != null) {
            inv.setItem(43, GuiItemFactory.createItem(Material.FILLED_MAP, "§bHUD Studio (Scoreboard/BossBar)",
                    List.of("§7Customize sidebar Scoreboard", "§7and top BossBar across realms.", "§eClick to open /hud.")));
        }
        if (ticketManager != null) {
            inv.setItem(44, GuiItemFactory.createItem(Material.BELL, "§eStaff Ticket Queue (/tickets)",
                    List.of("§7View player /report & /helpop", "§7tickets across all servers.", "§eClick to open /tickets.")));
        }

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openBridgesMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new AdminHolder("BRIDGES"), 27, "§8Cross-Version & Bridges");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int[] slots = {10, 12, 14, 16};
        for (int i = 0; i < ProtocolPluginManager.BRIDGES.size() && i < slots.length; i++) {
            var spec = ProtocolPluginManager.BRIDGES.get(i);
            String installedVer = protocolManager.getInstalledVersion(spec.pluginName());
            boolean pending = protocolManager.isPendingJarPresent(spec.pluginName());
            boolean busy = protocolManager.isDownloading(spec.pluginName());

            Material mat = installedVer != null ? Material.LIME_DYE
                    : pending ? Material.YELLOW_DYE : Material.GRAY_DYE;
            String status = busy ? "§eDownloading..."
                    : installedVer != null ? "§aInstalled (v" + installedVer + ")"
                    : pending ? "§eDownloaded (Restart pending)"
                    : "§cNot Installed";

            inv.setItem(slots[i], GuiItemFactory.createItem(mat, "§b" + spec.pluginName(), List.of(
                    "§7" + spec.description(),
                    "§7Status: " + status,
                    installedVer != null ? "§eClick to update from Modrinth." : "§aClick to install from Modrinth."
            )));
        }

        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to Admin Portal."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openServerModeMenu(Player player) {
        String current = plugin.getConfig().getString("server.mode", "smp").toLowerCase(Locale.ROOT);
        boolean vel = plugin.isVelocityProxy();

        Inventory inv = Bukkit.createInventory(new AdminHolder("MODE"), 27, "§8Server Mode Selector");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, "lobby".equals(current)
                ? GuiItemFactory.createGlowingItem(Material.BEACON, "§bLobby Mode §a(Active)",
                List.of("§7Adventure mode, double-jump,", "§7Cosmetics + Compass + Prefs hotbar.",
                        vel ? "§aVelocity proxy detected." : "§cRequires Velocity proxy!"))
                : GuiItemFactory.createItem(Material.BEACON, "§bLobby Mode",
                List.of("§7Adventure mode, double-jump,", "§7Cosmetics + Compass + Prefs hotbar.",
                        vel ? "§eClick to activate Lobby mode." : "§cRequires Velocity proxy (click to enable).")));

        inv.setItem(12, "smp".equals(current)
                ? GuiItemFactory.createGlowingItem(Material.GRASS_BLOCK, "§aSMP Mode §a(Active)",
                Collections.singletonList("§7Survival mode, PvP ON."))
                : GuiItemFactory.createItem(Material.GRASS_BLOCK, "§aSMP Mode",
                Collections.singletonList("§eClick to activate SMP mode.")));

        inv.setItem(14, "creative".equals(current)
                ? GuiItemFactory.createGlowingItem(Material.BRICKS, "§6Creative Mode §a(Active)",
                Collections.singletonList("§7Creative mode, PvP OFF."))
                : GuiItemFactory.createItem(Material.BRICKS, "§6Creative Mode",
                Collections.singletonList("§eClick to activate Creative mode.")));

        inv.setItem(16, "minigame".equals(current)
                ? GuiItemFactory.createGlowingItem(Material.DIAMOND_SWORD, "§cMinigame Mode §a(Active)",
                Collections.singletonList("§7Adventure mode, PvP ON."))
                : GuiItemFactory.createItem(Material.DIAMOND_SWORD, "§cMinigame Mode",
                Collections.singletonList("§eClick to activate Minigame mode.")));

        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to Admin Portal."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof AdminHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (StaffTwoFactorManager.isLocked(player)) {
            player.closeInventory();
            return;
        }

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, item)) return;

        int slot = event.getSlot();
        if ("BRIDGES".equals(holder.mode)) {
            if (slot == 22) { openPortal(player); return; }
            int idx = switch (slot) {
                case 10 -> 0;
                case 12 -> 1;
                case 14 -> 2;
                case 16 -> 3;
                default -> -1;
            };
            if (idx >= 0 && idx < ProtocolPluginManager.BRIDGES.size()) {
                var spec = ProtocolPluginManager.BRIDGES.get(idx);
                protocolManager.installOrUpdateAsync(player, spec, () -> {
                    if (player.isOnline()) openBridgesMenu(player);
                });
            }
            return;
        }

        if ("MODE".equals(holder.mode)) {
            if (slot == 22) { openPortal(player); return; }
            switch (slot) {
                case 10 -> {
                    if (!plugin.isVelocityProxy()) {
                        plugin.getConfig().set("proxy.type", "velocity");
                        plugin.saveConfig();
                        plugin.enableVelocityIntegration();
                        player.sendMessage("§eEnabled Velocity proxy integration in config.yml.");
                    }
                    applyMode(player, "lobby", GameMode.ADVENTURE, false);
                }
                case 12 -> applyMode(player, "smp", GameMode.SURVIVAL, true);
                case 14 -> applyMode(player, "creative", GameMode.CREATIVE, false);
                case 16 -> applyMode(player, "minigame", GameMode.ADVENTURE, true);
                default -> { }
            }
            return;
        }

        World world = player.getWorld();
        switch (slot) {
            case 10 -> {
                boolean next = !plugin.getConfig().getBoolean("maintenance.enabled", false);
                plugin.getConfig().set("maintenance.enabled", next);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) {
                    sqlStorage.setSetting("maintenance_enabled", String.valueOf(next));
                }
                player.sendMessage(next ? "§cMaintenance mode enabled." : "§aMaintenance mode disabled.");
                openPortal(player);
            }
            case 11 -> {
                boolean next = !world.getPVP();
                world.setPVP(next);
                player.sendMessage("§7PvP in §f" + world.getName() + " §7set to " + (next ? "§aON" : "§cOFF"));
                openPortal(player);
            }
            case 12 -> {
                boolean next = !Bukkit.hasWhitelist();
                Bukkit.setWhitelist(next);
                player.sendMessage("§7Whitelist set to " + (next ? "§aON" : "§cOFF"));
                openPortal(player);
            }
            case 13 -> {
                Difficulty[] vals = Difficulty.values();
                Difficulty next = vals[(world.getDifficulty().ordinal() + 1) % vals.length];
                world.setDifficulty(next);
                player.sendMessage("§7Difficulty set to §e" + next.name());
                openPortal(player);
            }
            case 14 -> {
                world.setTime(1000L);
                world.setStorm(false);
                world.setThundering(false);
                player.sendMessage("§aSet daytime & cleared weather in §f" + world.getName() + "§a.");
                openPortal(player);
            }
            case 15 -> {
                world.setTime(14000L);
                player.sendMessage("§9Set nighttime in §f" + world.getName() + "§9.");
                openPortal(player);
            }
            case 16 -> {
                boolean next = !plugin.getConfig().getBoolean("cosmetics.enabled", true);
                plugin.getConfig().set("cosmetics.enabled", next);
                plugin.saveConfig();
                player.sendMessage("§7Global cosmetics set to " + (next ? "§aON" : "§cOFF"));
                openPortal(player);
            }
            case 19 -> {
                boolean next = !plugin.getConfig().getBoolean("messages.show-join-quit", true);
                plugin.getConfig().set("messages.show-join-quit", next);
                plugin.saveConfig();
                player.sendMessage("§7Join/Quit messages set to " + (next ? "§aON" : "§cOFF"));
                openPortal(player);
            }
            case 20 -> openServerModeMenu(player);
            case 21 -> {
                boolean next = !plugin.getConfig().getBoolean("chat.cross-server", false);
                plugin.getConfig().set("chat.cross-server", next);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) {
                    sqlStorage.setSetting("cross_server_chat", String.valueOf(next));
                }
                player.sendMessage(next
                        ? "§aCross-Server Chat enabled (§b[Server] [Group] Player§a)."
                        : "§eCross-Server Chat disabled (§7local chat only§e).");
                openPortal(player);
            }
            case 22 -> openBridgesMenu(player);
            case 23 -> { if (chatMenu != null) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> chatMenu.openMenu(player)); }
            case 24 -> {
                if (event.getClick().isRightClick() && setupModeManager != null) {
                    if (SetupModeManager.isInSetup(player)) setupModeManager.exitSetup(player);
                    else setupModeManager.enterSetup(player);
                    openPortal(player);
                } else if (npcStudio != null) {
                    MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> npcStudio.openStudioHub(player));
                }
            }
            case 25 -> {
                plugin.reloadConfig();
                GroupConfig.reload();
                groupManager.refreshOnlineMembers();
                player.sendMessage("§aReloaded BadApple configuration, groups, and tracks.");
                openPortal(player);
            }
            case 28 -> { if (devMenu != null && groupManager.isDeveloper(player)) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> devMenu.openDevMenu(player)); }
            case 29 -> MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> groupMenuCommand.openMainMenu(player));
            case 30 -> MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> punishMenuCommand.openPlayerMenu(player));
            case 31 -> MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> chunkMenuCommand.openMenu(player));
            case 32 -> MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> tpCommand.openMenu(player));
            case 33 -> MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> cosmeticsCommand.openMenu(player));
            case 34 -> { if (pluginsMenu != null) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> pluginsMenu.openDirectory(player, 0)); }
            case 37 -> {
                boolean next = !StaffTwoFactorManager.isFeatureEnabled();
                StaffTwoFactorManager.setFeatureEnabled(next);
                player.sendMessage(next
                        ? "§aStaff 2FA verification enabled."
                        : "§eStaff 2FA verification disabled.");
                openPortal(player);
            }
            case 38 -> {
                boolean next = !VanillaOpManager.isVanillaOpAllowed();
                int stripped = VanillaOpManager.setVanillaOpAllowed(next);
                player.sendMessage(next
                        ? "§eVanilla Minecraft OP override §aENABLED §7(you may use /op if needed)."
                        : "§aVanilla Minecraft OP §cDISABLED §7(stripped " + stripped + " operator(s); BadApple groups active).");
                openPortal(player);
            }
            case 39 -> { if (serverBioMenu != null) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> serverBioMenu.openMenu(player)); }
            case 40 -> {
                if (serverBioMenu != null) {
                    if (event.getClick().isRightClick()) {
                        int cur = Math.max(1, plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers()));
                        int next = ServerBioCommand.nextSlotPreset(cur);
                        serverBioMenu.setMaxPlayers(next);
                        player.sendMessage("§aMax player slots set to §e" + next + "§a.");
                        openPortal(player);
                    } else {
                        MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> serverBioMenu.openMenu(player));
                    }
                }
            }
            case 41 -> { if (tablistMenu != null) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> tablistMenu.openMenu(player)); }
            case 42 -> { if (setupCommand != null) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> setupCommand.openMainHub(player)); }
            case 43 -> { if (hudStudio != null) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> hudStudio.openStudio(player)); }
            case 44 -> { if (ticketManager != null) MenuNavigation.navigate(player, "Admin Portal", () -> openPortal(player), () -> ticketManager.openQueue(player, false, 0)); }
            case 49 -> player.closeInventory();
            default -> { }
        }
    }

    private void applyMode(Player actor, String mode, GameMode defaultGameMode, boolean pvp) {
        plugin.getConfig().set("server.mode", mode);
        plugin.saveConfig();
        Bukkit.setDefaultGameMode(defaultGameMode);
        for (World w : Bukkit.getWorlds()) w.setPVP(pvp);
        if (playerJoinListener != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                playerJoinListener.applyServerMode(online);
            }
        }
        actor.sendMessage("§aSwitched server mode to §e" + mode.toUpperCase(Locale.ROOT) + "§a.");
        openServerModeMenu(actor);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private static final class AdminHolder implements InventoryHolder {
        private final String mode;

        private AdminHolder(String mode) {
            this.mode = mode;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
