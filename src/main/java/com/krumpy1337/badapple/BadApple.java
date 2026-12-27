package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.EssentialsCommandBridge;
import com.krumpy1337.badapple.Global.PendingInputRegistry;
import com.krumpy1337.badapple.Local.Claims.ClaimManager;
import com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager;
import com.krumpy1337.badapple.Local.Collectibles.PetCompanionManager;
import com.krumpy1337.badapple.Local.Commands.AdminPortalCommand;
import com.krumpy1337.badapple.Local.Commands.ApiCommand;
import com.krumpy1337.badapple.Local.Commands.BadAppleAdminCommand;
import com.krumpy1337.badapple.Local.Commands.BadAppleCommand;
import com.krumpy1337.badapple.Local.Commands.BroadcastCommand;
import com.krumpy1337.badapple.Local.Commands.ChatMenuCommand;
import com.krumpy1337.badapple.Local.Commands.CompassCommand;
import com.krumpy1337.badapple.Local.Commands.CosmeticsCommand;
import com.krumpy1337.badapple.Local.Commands.DevMenuCommand;
import com.krumpy1337.badapple.Local.Commands.EconomyCommand;
import com.krumpy1337.badapple.Local.Economy.CrateManager;
import com.krumpy1337.badapple.Local.Economy.JobsManager;
import com.krumpy1337.badapple.Local.Economy.PlayerWarpManager;
import com.krumpy1337.badapple.Local.Commands.FlyCommand;
import com.krumpy1337.badapple.Local.Commands.GamemodeCommand;
import com.krumpy1337.badapple.Local.Commands.KitManager;
import com.krumpy1337.badapple.Local.Commands.PlayerUtilityCommand;
import com.krumpy1337.badapple.Local.Commands.StaffUtilityCommand;
import com.krumpy1337.badapple.Local.Management.EssentialsMigrator;
import com.krumpy1337.badapple.Local.Commands.GroupMenuCommand;
import com.krumpy1337.badapple.Local.Commands.HelpCommand;
import com.krumpy1337.badapple.Local.Commands.HomeWarpManager;
import com.krumpy1337.badapple.Local.Commands.HudStudioCommand;
import com.krumpy1337.badapple.Local.Commands.MyProfileCommand;
import com.krumpy1337.badapple.Local.Commands.NicknameCommand;
import com.krumpy1337.badapple.Local.Commands.PingCommand;
import com.krumpy1337.badapple.Local.Commands.PlayerPreferencesMenu;
import com.krumpy1337.badapple.Local.Commands.PlayerProfileMenu;
import com.krumpy1337.badapple.Local.Commands.PluginsMenuCommand;
import com.krumpy1337.badapple.Local.Commands.PrivateMessageCommand;
import com.krumpy1337.badapple.Local.Commands.PunishMenuCommand;
import com.krumpy1337.badapple.Local.Commands.RankStoreMenu;
import com.krumpy1337.badapple.Local.Commands.ReportTicketManager;
import com.krumpy1337.badapple.Local.Commands.ServerBioCommand;
import com.krumpy1337.badapple.Local.Commands.SetupCommand;
import com.krumpy1337.badapple.Local.Commands.SpawnCommand;
import com.krumpy1337.badapple.Local.Commands.StaffChatCommand;
import com.krumpy1337.badapple.Local.Commands.TablistMenuCommand;
import com.krumpy1337.badapple.Local.Commands.TestingCommand;
import com.krumpy1337.badapple.Local.Commands.TpCommand;
import com.krumpy1337.badapple.Local.Commands.UnbanCommand;
import com.krumpy1337.badapple.Local.Commands.VanishCommand;
import com.krumpy1337.badapple.Local.Cosmetics.CosmeticEffectManager;
import com.krumpy1337.badapple.Local.Folders.SetupFolders;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.GUI.ServerSelector;
import com.krumpy1337.badapple.Local.Hooks.PlaceholderApiHook;
import com.krumpy1337.badapple.Local.Hooks.VaultHook;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.Management.BadAppleUpdater;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient;
import com.krumpy1337.badapple.Local.Management.ProtocolPluginManager;
import com.krumpy1337.badapple.Local.Commands.DiscordCommand;
import com.krumpy1337.badapple.Local.Commands.ModModeManager;
import com.krumpy1337.badapple.Local.Commands.StudioModeManager;
import com.krumpy1337.badapple.Local.Management.DiscordBridge;
import com.krumpy1337.badapple.Local.Minigames.MinigameManager;
import com.krumpy1337.badapple.Local.Minigames.MinigameStudioCommand;
import com.krumpy1337.badapple.Local.Management.ServerApi;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Moderation.BlockAuditManager;
import com.krumpy1337.badapple.Local.Studio.HologramManager;
import com.krumpy1337.badapple.Local.Studio.WorldEditManager;
import com.krumpy1337.badapple.Local.Worlds.WorldManager;
import com.krumpy1337.badapple.Local.NPC.NpcManager;
import com.krumpy1337.badapple.Local.NPC.NpcStudioCommand;
import com.krumpy1337.badapple.Local.NPC.QuestManager;
import com.krumpy1337.badapple.Local.NPC.RegionProtectionManager;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import com.krumpy1337.badapple.Local.NPC.ShopManager;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.OpStateManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkMenuCommand;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkPreGenerationManager;
import com.krumpy1337.badapple.Local.Social.AchievementManager;
import com.krumpy1337.badapple.Local.Social.AuctionHouseManager;
import com.krumpy1337.badapple.Local.Social.DailyPlaytimeManager;
import com.krumpy1337.badapple.Local.Social.FriendManager;
import com.krumpy1337.badapple.Local.Social.GuildManager;
import com.krumpy1337.badapple.Local.Social.PartyManager;
import com.krumpy1337.badapple.Local.Social.TradeManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.TabCompleter;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Main plugin class: registers commands, events, storage, optional hooks, and services.
 */
public final class BadApple extends JavaPlugin {
    private static final java.util.concurrent.ConcurrentHashMap<String, SqlStorage.ServerStatusRecord> SERVER_HEARTBEATS =
            new java.util.concurrent.ConcurrentHashMap<>();

    private ChunkPreGenerationManager chunkPreGenerationManager;
    private ServerApi serverApi;
    private SqlStorage sqlStorage;
    private HomeWarpManager homeWarpManager;
    private DiscordBridge discordBridge;
    private MinigameManager minigameManager;
    private StudioModeManager studioModeManager;
    private ModModeManager modModeManager;
    private SetupModeManager setupModeManager;
    private NpcManager npcManager;
    private ServerBioCommand serverBioCommand;
    private TablistMenuCommand tablistMenuCommand;
    private HudStudioCommand hudStudioCommand;
    private DailyPlaytimeManager dailyPlaytimeManager;
    private PetCompanionManager petCompanionManager;
    private CollectiblesManager collectiblesManager;
    private BlockAuditManager blockAuditManager;
    private HologramManager hologramManager;
    private CrateManager crateManager;
    private long serverStartedAt;
    private boolean velocityProxy = false;

    public CrateManager getCrateManager() {
        return crateManager;
    }

    public static SqlStorage.ServerStatusRecord getServerStatus(String name) {
        if (name == null || name.isBlank()) return null;
        return SERVER_HEARTBEATS.get(name.trim().toLowerCase(java.util.Locale.ROOT));
    }

    public static java.util.List<SqlStorage.ServerStatusRecord> getAllServerStatuses() {
        return new java.util.ArrayList<>(SERVER_HEARTBEATS.values());
    }

    public static int getNetworkOnlinePlayers() {
        if (SERVER_HEARTBEATS.isEmpty()) return Bukkit.getOnlinePlayers().size();
        long now = System.currentTimeMillis();
        int sum = 0;
        boolean anyFresh = false;
        for (SqlStorage.ServerStatusRecord rec : SERVER_HEARTBEATS.values()) {
            if (now - rec.updatedAt() <= 20_000L) {
                sum += Math.max(0, rec.onlinePlayers());
                anyFresh = true;
            }
        }
        return anyFresh ? sum : Bukkit.getOnlinePlayers().size();
    }

    public long getServerStartedAt() {
        return serverStartedAt;
    }

    public boolean isVelocityProxy() {
        return velocityProxy;
    }

    public void enableVelocityIntegration() {
        if (!velocityProxy) {
            velocityProxy = true;
        }
        var messenger = getServer().getMessenger();
        if (!messenger.isOutgoingChannelRegistered(this, "BungeeCord")) {
            messenger.registerOutgoingPluginChannel(this, "BungeeCord");
        }
        if (!messenger.isIncomingChannelRegistered(this, "BungeeCord")) {
            messenger.registerIncomingPluginChannel(this, "BungeeCord", new ServerSelector());
        }
    }

    @Override
    public void onEnable() {
        getLogger().info("Starting BadApple...");

        saveDefaultConfig();
        reloadConfig();
        VerboseLogger.init(this);
        OpStateManager.init(this);
        serverStartedAt = System.currentTimeMillis();

        String cfgProxy = getConfig().getString("proxy.type", "");
        velocityProxy = "velocity".equalsIgnoreCase(cfgProxy)
                || Bukkit.getPluginManager().getPlugin("Velocity") != null
                || Bukkit.getPluginCommand("server") != null;
        getLogger().info(velocityProxy
                ? "Proxy integration: velocity detected/enabled."
                : "Proxy integration: velocity not detected. Set proxy.type=velocity in config.yml to enable.");

        SetupFolders setupFolders = new SetupFolders(this);
        setupFolders.CreateMainFolder();
        setupFolders.CreateConfigFolder();
        setupFolders.CreatePlayersFolder();
        setupFolders.CreateGroupsFolder();
        setupFolders.CreateDefaultGroups();

        sqlStorage = new SqlStorage(this);
        if (sqlStorage.init()) {
            GroupConfig.setStorage(sqlStorage);
            GroupManager.setStorage(sqlStorage);
        }

        GroupConfig.ensureGroupsLoaded();
        GroupConfig.ensureTracksLoaded();

        GroupManager groupManager = new GroupManager();
        VanillaOpManager.init(this, sqlStorage, groupManager);
        if (sqlStorage.isPostgres()) {
            long intervalTicks = Math.max(10L, getConfig().getLong("storage.sync-interval-seconds", 20L)) * 20L;
            Runnable batchedSettingsSync = () -> {
                java.util.Map<String, String> allSettings = sqlStorage.loadAllSettings();
                String remoteTwoFa = allSettings.get("staff_2fa_enabled");
                if (remoteTwoFa != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteTwoFa);
                    if (remoteVal != getConfig().getBoolean("security.staff-2fa-enabled", false)) {
                        Bukkit.getScheduler().runTask(this, () -> StaffTwoFactorManager.setFeatureEnabled(remoteVal));
                    }
                }
                String remoteOpAllowed = allSettings.get("allow_vanilla_op");
                if (remoteOpAllowed != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteOpAllowed);
                    if (remoteVal != getConfig().getBoolean("security.allow-vanilla-op", false)) {
                        Bukkit.getScheduler().runTask(this, () -> VanillaOpManager.setVanillaOpAllowed(remoteVal));
                    }
                }
                if (serverBioCommand != null) serverBioCommand.syncFromSql();
                if (tablistMenuCommand != null) tablistMenuCommand.syncFromSql();
                if (hudStudioCommand != null) hudStudioCommand.syncFromSql(allSettings);
                String remoteCrossChat = allSettings.get("cross_server_chat");
                if (remoteCrossChat != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteCrossChat);
                    if (remoteVal != getConfig().getBoolean("chat.cross-server", false)) {
                        Bukkit.getScheduler().runTask(this, () -> {
                            getConfig().set("chat.cross-server", remoteVal);
                            saveConfig();
                        });
                    }
                }
                String remoteMaint = allSettings.get("maintenance_enabled");
                if (remoteMaint != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteMaint);
                    if (remoteVal != getConfig().getBoolean("maintenance.enabled", false)) {
                        Bukkit.getScheduler().runTask(this, () -> {
                            getConfig().set("maintenance.enabled", remoteVal);
                            saveConfig();
                        });
                    }
                }
                String remoteChatMuted = allSettings.get("chat_muted");
                if (remoteChatMuted != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteChatMuted);
                    if (remoteVal != getConfig().getBoolean("chat.muted", false)) {
                        Bukkit.getScheduler().runTask(this, () -> {
                            getConfig().set("chat.muted", remoteVal);
                            saveConfig();
                        });
                    }
                }
                String remoteSlowmode = allSettings.get("chat_slowmode_seconds");
                if (remoteSlowmode != null) {
                    try {
                        int remoteVal = Math.max(0, Math.min(300, Integer.parseInt(remoteSlowmode.trim())));
                        if (remoteVal != getConfig().getInt("chat.slowmode-seconds", 0)) {
                            Bukkit.getScheduler().runTask(this, () -> {
                                getConfig().set("chat.slowmode-seconds", remoteVal);
                                saveConfig();
                            });
                        }
                    } catch (NumberFormatException ignored) { }
                }
            };

            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                boolean groupsChanged = GroupConfig.syncFromStorage();
                boolean playersChanged = groupManager.syncOnlinePlayersFromStorage();
                if (groupsChanged || playersChanged) {
                    VerboseLogger.log("SQL", "Synced remote SQL changes (groupsChanged=" + groupsChanged + ", playersChanged=" + playersChanged + ")");
                    Bukkit.getScheduler().runTask(this, groupManager::refreshOnlineMembers);
                }
                batchedSettingsSync.run();
            }, intervalTicks, intervalTicks);
        }

        if (sqlStorage.isEnabled()) {
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                String sName = ChatListener.resolveServerLabel(this);
                String sMode = getConfig().getString("server.mode", "smp");
                double[] tps = Bukkit.getTPS();
                double currentTps = tps.length > 0 ? Math.min(20.0, Math.round(tps[0] * 100.0) / 100.0) : 20.0;
                int visibleCount = 0;
                for (org.bukkit.entity.Player online : Bukkit.getOnlinePlayers()) {
                    if (!com.krumpy1337.badapple.Local.Permissions.VanishManager.isVanished(online)) visibleCount++;
                }
                sqlStorage.upsertServerHeartbeat(sName, sMode, visibleCount, Bukkit.getMaxPlayers(), currentTps);
                for (SqlStorage.ServerStatusRecord rec : sqlStorage.loadAllServerStatuses()) {
                    SERVER_HEARTBEATS.put(rec.serverName().toLowerCase(java.util.Locale.ROOT), rec);
                }
            }, 20L, 100L);
        }

        chunkPreGenerationManager = new ChunkPreGenerationManager(this);
        chunkPreGenerationManager.resumePersistedTask();

        NodeyardWebhookClient nodeyardClient = new NodeyardWebhookClient(this, sqlStorage);
        serverApi = new ServerApi(this, groupManager, chunkPreGenerationManager, sqlStorage);
        serverApi.setNodeyardClient(nodeyardClient);
        serverApi.start();

        registerBadApplePermissions();

        CosmeticsCommand cosmeticsCommand = new CosmeticsCommand(groupManager);
        GroupMenuCommand groupMenuCommand = new GroupMenuCommand(groupManager, cosmeticsCommand);
        PunishMenuCommand punishMenuCommand = new PunishMenuCommand(this, sqlStorage, groupManager, groupMenuCommand);
        TpCommand tpCommand = new TpCommand();
        HomeWarpManager homeWarpManager = new HomeWarpManager(this, sqlStorage, groupManager);
        tpCommand.setHomeWarpManager(homeWarpManager);
        ChunkMenuCommand chunkMenuCommand = new ChunkMenuCommand(this, chunkPreGenerationManager);
        ProtocolPluginManager protocolManager = new ProtocolPluginManager(this);
        AdminPortalCommand adminPortalCommand = new AdminPortalCommand(
                this, groupManager, serverApi, sqlStorage, protocolManager,
                groupMenuCommand, punishMenuCommand, chunkMenuCommand, tpCommand, cosmeticsCommand);
        BadAppleUpdater badAppleUpdater = new BadAppleUpdater(this, sqlStorage);
        PluginsMenuCommand pluginsMenuCommand = new PluginsMenuCommand(this, groupManager, adminPortalCommand);
        pluginsMenuCommand.setUpdater(badAppleUpdater);
        badAppleUpdater.checkForUpdatesAsync(false);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> badAppleUpdater.checkForUpdatesAsync(true), 36000L, 36000L);
        DevMenuCommand devMenuCommand = new DevMenuCommand(
                this, groupManager, sqlStorage, serverApi, adminPortalCommand, pluginsMenuCommand);
        PlayerPreferencesMenu preferencesMenu = new PlayerPreferencesMenu(this, groupManager);
        PlayerJoinListener playerJoinListener = new PlayerJoinListener(groupManager, cosmeticsCommand, preferencesMenu, sqlStorage);
        ChatListener chatListener = new ChatListener(this, sqlStorage);
        ChatMenuCommand chatMenuCommand = new ChatMenuCommand(this, groupManager, sqlStorage, chatListener, adminPortalCommand);
        ShopManager shopManager = new ShopManager(this, groupManager, sqlStorage);
        QuestManager questManager = new QuestManager(this, groupManager, sqlStorage);
        questManager.setShopManager(shopManager);
        setupModeManager = new SetupModeManager(this, groupManager);
        RegionProtectionManager regionManager = new RegionProtectionManager(this, groupManager);
        setupModeManager.setRegionManager(regionManager);
        npcManager = new NpcManager(this, shopManager, questManager, setupModeManager);
        NpcStudioCommand npcStudioCommand = new NpcStudioCommand(this, groupManager, npcManager, shopManager, questManager, setupModeManager);
        npcManager.setStudioCommand(npcStudioCommand);
        setupModeManager.setHooks(playerJoinListener, npcManager, npcStudioCommand);
        serverBioCommand = new ServerBioCommand(this, groupManager, sqlStorage, adminPortalCommand);
        serverBioCommand.applyConfiguredMaxPlayersOnStartup();
        tablistMenuCommand = new TablistMenuCommand(this, groupManager, sqlStorage);
        hudStudioCommand = new HudStudioCommand(this, groupManager, sqlStorage);
        preferencesMenu.setTablistMenu(tablistMenuCommand);
        preferencesMenu.setHudStudio(hudStudioCommand);
        adminPortalCommand.setSubMenus(pluginsMenuCommand, devMenuCommand, playerJoinListener, chatMenuCommand, npcStudioCommand, setupModeManager, serverBioCommand, tablistMenuCommand);
        PlayerProfileMenu playerProfileMenu = new PlayerProfileMenu(this, sqlStorage, groupManager, groupMenuCommand, punishMenuCommand);
        ReportTicketManager reportTicketManager = new ReportTicketManager(this, sqlStorage, groupManager, playerProfileMenu, punishMenuCommand);
        adminPortalCommand.setExtraMenus(hudStudioCommand, reportTicketManager);
        PingCommand pingCommand = new PingCommand(groupManager);
        StaffChatCommand staffChatCommand = new StaffChatCommand(this, sqlStorage, groupManager);
        PrivateMessageCommand pmCommand = new PrivateMessageCommand(this, sqlStorage, groupManager);
        EconomyCommand economyCommand = new EconomyCommand(this, sqlStorage, groupManager);
        SpawnCommand spawnCommand = new SpawnCommand(this);
        this.homeWarpManager = homeWarpManager;
        spawnCommand.setHomeWarpManager(homeWarpManager);
        PlayerUtilityCommand playerUtilityCommand = new PlayerUtilityCommand(this, groupManager, homeWarpManager);
        KitManager kitManager = new KitManager(this, sqlStorage, groupManager);
        StaffUtilityCommand staffUtilityCommand = new StaffUtilityCommand(this, sqlStorage, groupManager);
        discordBridge = new DiscordBridge(this);
        DiscordCommand discordCommand = new DiscordCommand(this, discordBridge);
        minigameManager = new MinigameManager(this, groupManager, kitManager);
        minigameManager.setSqlStorage(sqlStorage);
        MinigameStudioCommand minigameCommand = new MinigameStudioCommand(this, minigameManager, kitManager);
        playerJoinListener.setMinigameManager(minigameManager);
        playerJoinListener.setUpdater(badAppleUpdater);
        studioModeManager = new StudioModeManager(this, groupManager);
        modModeManager = new ModModeManager(this, groupManager);
        setupModeManager.setModePeers(studioModeManager, modModeManager, minigameManager);
        modModeManager.setHooks(setupModeManager, studioModeManager, playerJoinListener, collectiblesManager,
                minigameManager, playerProfileMenu, punishMenuCommand, reportTicketManager, tpCommand);
        StaffTwoFactorManager twoFactorManager = new StaffTwoFactorManager(this, sqlStorage, groupManager);
        TestingCommand testingCommand = new TestingCommand(groupManager);

        AchievementManager achievementManager = new AchievementManager(groupManager);
        questManager.setAchievementManager(achievementManager);
        petCompanionManager = new PetCompanionManager(this, groupManager);
        preferencesMenu.setEntityHooks(npcManager, petCompanionManager);
        collectiblesManager = new CollectiblesManager(this, groupManager, cosmeticsCommand, petCompanionManager, achievementManager);
        setupModeManager.setCollectiblesManager(collectiblesManager);
        RankStoreMenu rankStoreMenu = new RankStoreMenu(this, groupManager, achievementManager);
        FriendManager friendManager = new FriendManager(this, sqlStorage, groupManager, achievementManager);
        PartyManager partyManager = new PartyManager(this, sqlStorage, achievementManager);
        GuildManager guildManager = new GuildManager(this, sqlStorage, groupManager, achievementManager);
        MyProfileCommand myProfileCommand = new MyProfileCommand(
                this, groupManager, sqlStorage, questManager, achievementManager,
                collectiblesManager, rankStoreMenu, friendManager, partyManager,
                guildManager, preferencesMenu, playerJoinListener);
        playerJoinListener.setSocialHooks(
                collectiblesManager, myProfileCommand, rankStoreMenu,
                friendManager, partyManager, guildManager, achievementManager);
        chatListener.setSocialHooks(collectiblesManager, myProfileCommand, friendManager, partyManager, guildManager);

        dailyPlaytimeManager = new DailyPlaytimeManager(this, groupManager);
        TradeManager tradeManager = new TradeManager(this, groupManager);
        AuctionHouseManager auctionHouseManager = new AuctionHouseManager(this, sqlStorage, groupManager);
        chatListener.setSystemHooks(reportTicketManager, badAppleUpdater, auctionHouseManager);

        PendingInputRegistry.clear();
        PendingInputRegistry.register(punishMenuCommand::hasPendingInput);
        PendingInputRegistry.register(reportTicketManager::hasPendingInput);
        PendingInputRegistry.register(regionManager::hasPendingInput);
        PendingInputRegistry.register(hudStudioCommand::hasPendingInput);

        if (sqlStorage.isEnabled()) {
            ServerSelector.reloadSharedEntries(sqlStorage);
        }
        if (sqlStorage.isPostgres()) {
            sqlStorage.setNotifyListener((eventType, payload) -> {
                switch (eventType) {
                    case "chat", "moderation", "ticket", "system" -> chatListener.pollIncomingNow();
                    case "groups" -> Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                        if (GroupConfig.syncFromStorage()) Bukkit.getScheduler().runTask(this, groupManager::refreshOnlineMembers);
                    });
                    case "player" -> Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                        if (groupManager.syncOnlinePlayersFromStorage()) Bukkit.getScheduler().runTask(this, groupManager::refreshOnlineMembers);
                    });
                    case "settings" -> Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                        if (serverBioCommand != null) serverBioCommand.syncFromSql();
                        if (tablistMenuCommand != null) tablistMenuCommand.syncFromSql();
                        if (hudStudioCommand != null) hudStudioCommand.syncFromSql(sqlStorage.loadAllSettings());
                    });
                    case "template" -> Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                        if ("shop".equalsIgnoreCase(payload)) shopManager.reloadFromSql();
                        else if ("quest".equalsIgnoreCase(payload)) questManager.reloadFromSql();
                        else if ("selector".equalsIgnoreCase(payload)) ServerSelector.reloadSharedEntries(sqlStorage);
                    });
                    case "warps" -> homeWarpManager.reloadWarpsAsync();
                    case "template:kit" -> kitManager.reloadKitsAsync();
                    default -> { }
                }
            });
        }

        Bukkit.getScheduler().runTaskTimer(this, groupManager::checkTimedExpirations, 600L, 600L);

        HelpCommand helpCommand = new HelpCommand(this);
        registerCommand("group", new BadAppleCommand());
        registerCommand("groupmenu", groupMenuCommand);
        registerCommand("punishmenu", punishMenuCommand);
        registerCommand("vanish", new VanishCommand());
        registerCommand("broadcast", new BroadcastCommand(this, sqlStorage));
        registerCommand("fly", new FlyCommand(groupManager));
        GamemodeCommand gamemodeCommand = new GamemodeCommand();
        registerCommand("gamemode", gamemodeCommand);
        registerCommand("gmc", gamemodeCommand);
        registerCommand("gms", gamemodeCommand);
        registerCommand("gma", gamemodeCommand);
        registerCommand("gmsp", gamemodeCommand);
        registerCommand("nickname", new NicknameCommand());
        registerCommand("badapplehelp", helpCommand);
        registerCommand("chunkmenu", chunkMenuCommand);
        registerCommand("chunkpregeneration", chunkMenuCommand);
        registerCommand("api", new ApiCommand(this, serverApi));
        registerCommand("cosmetics", cosmeticsCommand);
        registerCommand("tp", tpCommand);
        registerCommand("tphere", tpCommand);
        registerCommand("tpa", tpCommand);
        registerCommand("tpahere", tpCommand);
        registerCommand("tpaccept", tpCommand);
        registerCommand("tpdeny", tpCommand);
        registerCommand("home", homeWarpManager);
        registerCommand("homes", homeWarpManager);
        registerCommand("sethome", homeWarpManager);
        registerCommand("delhome", homeWarpManager);
        registerCommand("warp", homeWarpManager);
        registerCommand("warps", homeWarpManager);
        registerCommand("setwarp", homeWarpManager);
        registerCommand("delwarp", homeWarpManager);
        registerCommand("back", homeWarpManager);
        registerCommand("regions", regionManager);
        registerCommand("report", reportTicketManager);
        registerCommand("helpop", reportTicketManager);
        registerCommand("tickets", reportTicketManager);
        registerCommand("hud", hudStudioCommand);
        registerCommand("daily", dailyPlaytimeManager);
        registerCommand("playtime", dailyPlaytimeManager);
        registerCommand("trade", tradeManager);
        registerCommand("ah", auctionHouseManager);
        registerCommand("admin", adminPortalCommand);
        BadAppleAdminCommand badAppleAdminCommand = new BadAppleAdminCommand(this, groupManager, adminPortalCommand);
        badAppleAdminCommand.setUpdater(badAppleUpdater);
        registerCommand("badapple", badAppleAdminCommand);
        registerCommand("dev", devMenuCommand);
        registerCommand("profile", playerProfileMenu);
        registerCommand("pluginmenu", pluginsMenuCommand);
        registerCommand("ping", pingCommand);
        registerCommand("staffchat", staffChatCommand);
        registerCommand("msg", pmCommand);
        registerCommand("reply", pmCommand);
        registerCommand("unban", new UnbanCommand(sqlStorage));
        registerCommand("bal", economyCommand);
        registerCommand("pay", economyCommand);
        registerCommand("baltop", economyCommand);
        registerCommand("spawn", spawnCommand);
        registerCommand("setspawn", spawnCommand);
        registerCommand("list", playerUtilityCommand);
        registerCommand("rules", playerUtilityCommand);
        registerCommand("afk", playerUtilityCommand);
        registerCommand("ignore", playerUtilityCommand);
        registerCommand("tpr", playerUtilityCommand);
        registerCommand("workbench", playerUtilityCommand);
        registerCommand("anvil", playerUtilityCommand);
        registerCommand("grindstone", playerUtilityCommand);
        registerCommand("smithingtable", playerUtilityCommand);
        registerCommand("stonecutter", playerUtilityCommand);
        registerCommand("cartographytable", playerUtilityCommand);
        registerCommand("loom", playerUtilityCommand);
        registerCommand("enderchest", playerUtilityCommand);
        registerCommand("hat", playerUtilityCommand);
        registerCommand("ptime", playerUtilityCommand);
        registerCommand("pweather", playerUtilityCommand);
        registerCommand("feed", playerUtilityCommand);
        registerCommand("heal", playerUtilityCommand);
        registerCommand("near", playerUtilityCommand);
        registerCommand("dispose", playerUtilityCommand);
        registerCommand("kit", kitManager);
        registerCommand("kits", kitManager);
        registerCommand("createkit", kitManager);
        registerCommand("delkit", kitManager);
        registerCommand("invsee", staffUtilityCommand);
        registerCommand("seen", staffUtilityCommand);
        registerCommand("whois", staffUtilityCommand);
        registerCommand("socialspy", staffUtilityCommand);
        registerCommand("god", staffUtilityCommand);
        registerCommand("speed", staffUtilityCommand);
        registerCommand("day", staffUtilityCommand);
        registerCommand("night", staffUtilityCommand);
        registerCommand("sun", staffUtilityCommand);
        registerCommand("rain", staffUtilityCommand);
        registerCommand("discord", discordCommand);
        registerCommand("minigame", minigameCommand);
        registerCommand("play", minigameCommand);
        registerCommand("studio", studioModeManager);
        registerCommand("mod", modModeManager);
        registerCommand("freeze", modModeManager);

        ClaimManager claimManager = new ClaimManager(this, groupManager);
        claimManager.setHooks(dailyPlaytimeManager, guildManager);
        registerCommand("claim", claimManager);
        registerCommand("unclaim", claimManager);
        registerCommand("trust", claimManager);
        registerCommand("untrust", claimManager);

        blockAuditManager = new BlockAuditManager(this, sqlStorage, groupManager);
        modModeManager.setBlockAuditManager(blockAuditManager);
        registerCommand("inspect", blockAuditManager);
        registerCommand("rollback", blockAuditManager);
        registerCommand("restore", blockAuditManager);

        WorldEditManager worldEditManager = new WorldEditManager(this, groupManager);
        minigameManager.setWorldEditManager(worldEditManager);
        registerCommand("wand", worldEditManager);
        registerCommand("blueprint", worldEditManager);

        hologramManager = new HologramManager(this, sqlStorage, groupManager);
        PendingInputRegistry.register(hologramManager::hasPendingInput);
        registerCommand("hologram", hologramManager);

        WorldManager worldManager = new WorldManager(this, groupManager);
        registerCommand("worlds", worldManager);

        JobsManager jobsManager = new JobsManager(this, groupManager);
        registerCommand("jobs", jobsManager);

        PlayerWarpManager playerWarpManager = new PlayerWarpManager(this, groupManager);
        registerCommand("pwarp", playerWarpManager);

        crateManager = new CrateManager(this, sqlStorage, groupManager);
        crateManager.setClaimManager(claimManager);
        dailyPlaytimeManager.setCrateManager(crateManager);
        registerCommand("crates", crateManager);

        studioModeManager.setV26Studios(worldEditManager, hologramManager, worldManager, crateManager);
        registerCommand("chatmenu", chatMenuCommand);
        SetupCommand setupCommand = new SetupCommand(this, groupManager, sqlStorage, nodeyardClient, playerJoinListener);
        PendingInputRegistry.register(setupCommand::hasPendingInput);
        playerJoinListener.setSetupCommand(setupCommand);
        adminPortalCommand.setSetupCommand(setupCommand);
        studioModeManager.setStudios(setupModeManager, modModeManager, playerJoinListener, collectiblesManager,
                npcStudioCommand, minigameManager, minigameCommand, kitManager, regionManager,
                hudStudioCommand, chatMenuCommand, tablistMenuCommand, serverBioCommand,
                chunkMenuCommand, setupCommand, adminPortalCommand);
        registerCommand("worldsetup", setupModeManager);
        registerCommand("setup", setupCommand);
        registerCommand("npc", npcStudioCommand);
        registerCommand("quests", questManager);
        registerCommand("2fa", twoFactorManager);
        registerCommand("testing", testingCommand);
        registerCommand("serverbio", serverBioCommand);
        registerCommand("myprofile", myProfileCommand);
        registerCommand("collectibles", collectiblesManager);
        registerCommand("friend", friendManager);
        registerCommand("party", partyManager);
        registerCommand("partychat", partyManager);
        registerCommand("guild", guildManager);
        registerCommand("guildchat", guildManager);
        registerCommand("store", rankStoreMenu);
        registerCommand("tablist", tablistMenuCommand);
        registerCommand("tabname", tablistMenuCommand);

        if (velocityProxy) {
            enableVelocityIntegration();
            registerCommand("compass", new CompassCommand());
        } else {
            getLogger().info("/compass command not registered because velocity proxy is not detected.");
        }

        var pm = Bukkit.getPluginManager();
        pm.registerEvents(helpCommand, this);
        pm.registerEvents(groupMenuCommand, this);
        pm.registerEvents(punishMenuCommand, this);
        pm.registerEvents(cosmeticsCommand, this);
        pm.registerEvents(chunkMenuCommand, this);
        pm.registerEvents(tpCommand, this);
        pm.registerEvents(adminPortalCommand, this);
        pm.registerEvents(pluginsMenuCommand, this);
        pm.registerEvents(devMenuCommand, this);
        pm.registerEvents(playerProfileMenu, this);
        pm.registerEvents(preferencesMenu, this);
        pm.registerEvents(playerJoinListener, this);
        pm.registerEvents(spawnCommand, this);
        pm.registerEvents(playerUtilityCommand, this);
        pm.registerEvents(kitManager, this);
        pm.registerEvents(staffUtilityCommand, this);
        pm.registerEvents(staffChatCommand, this);
        pm.registerEvents(pmCommand, this);
        pm.registerEvents(chatMenuCommand, this);
        pm.registerEvents(setupModeManager, this);
        pm.registerEvents(setupCommand, this);
        pm.registerEvents(shopManager, this);
        pm.registerEvents(questManager, this);
        pm.registerEvents(npcManager, this);
        pm.registerEvents(npcStudioCommand, this);
        pm.registerEvents(chatListener, this);
        pm.registerEvents(new VerboseLogger(), this);
        pm.registerEvents(new VanillaOpManager(), this);
        pm.registerEvents(twoFactorManager, this);
        pm.registerEvents(testingCommand, this);
        pm.registerEvents(serverBioCommand, this);
        pm.registerEvents(achievementManager, this);
        pm.registerEvents(petCompanionManager, this);

        if (nodeyardClient.isFirstTimeSetupNeeded()) {
            getLogger().info("First-time setup pending: run /setup in-game to configure server topology and profile.");
        }
        if (nodeyardClient.isLinked()) {
            nodeyardClient.fetchStatusAsync();
        }
        pm.registerEvents(collectiblesManager, this);
        pm.registerEvents(rankStoreMenu, this);
        pm.registerEvents(friendManager, this);
        pm.registerEvents(partyManager, this);
        pm.registerEvents(guildManager, this);
        pm.registerEvents(myProfileCommand, this);
        pm.registerEvents(tablistMenuCommand, this);
        pm.registerEvents(homeWarpManager, this);
        pm.registerEvents(regionManager, this);
        pm.registerEvents(reportTicketManager, this);
        pm.registerEvents(hudStudioCommand, this);
        pm.registerEvents(dailyPlaytimeManager, this);
        pm.registerEvents(tradeManager, this);
        pm.registerEvents(auctionHouseManager, this);
        pm.registerEvents(minigameManager, this);
        pm.registerEvents(minigameCommand, this);
        pm.registerEvents(studioModeManager, this);
        pm.registerEvents(modModeManager, this);
        pm.registerEvents(claimManager, this);
        pm.registerEvents(blockAuditManager, this);
        pm.registerEvents(worldEditManager, this);
        pm.registerEvents(hologramManager, this);
        pm.registerEvents(worldManager, this);
        pm.registerEvents(jobsManager, this);
        pm.registerEvents(playerWarpManager, this);
        pm.registerEvents(crateManager, this);
        pm.registerEvents(new MenuNavigation(), this);
        serverApi.setExtendedManagers(reportTicketManager, auctionHouseManager, hudStudioCommand, serverBioCommand, discordBridge);
        serverApi.setV26Managers(badAppleUpdater, claimManager, blockAuditManager, worldManager, hologramManager, minigameManager);
        worldManager.loadAndMountAll();
        blockAuditManager.start();
        hologramManager.loadAndSpawnAll();
        minigameManager.start();
        modModeManager.start();
        discordBridge.sendLifecycle(true, ChatListener.resolveServerLabel(this),
                getConfig().getString("server.mode", "smp"));
        tablistMenuCommand.startRefreshTask();
        hudStudioCommand.start();
        dailyPlaytimeManager.start();
        petCompanionManager.start();
        collectiblesManager.start();
        chatListener.startCrossServerPoller();
        pm.registerEvents(new EssentialsCommandBridge(pmCommand), this);
        npcManager.loadAndSpawnAll();
        BedrockLoginListener.logStartupStatus(this);

        EssentialsMigrator.MigrationReport autoMig = runEssentialsMigration(false);
        if (!autoMig.skipped()) {
            getLogger().info(String.format(
                    "Migrated EssentialsX data -> spawn=%s, warps=%d, homes=%d, balances=%d",
                    autoMig.spawnImported(), autoMig.warpsImported(), autoMig.homesImported(), autoMig.balancesImported()));
            if (homeWarpManager != null) homeWarpManager.reloadWarpsAsync();
        }

        new CosmeticEffectManager(this, groupManager).start();

        // Optional soft-hooks (never required)
        try { VaultHook.registerIfPresent(this, groupManager); } catch (Throwable ignored) { }
        try { PlaceholderApiHook.registerIfPresent(this, groupManager); } catch (Throwable ignored) { }
    }

    public EssentialsMigrator.MigrationReport runEssentialsMigration(boolean force) {
        java.io.File essentialsDir = new java.io.File(getDataFolder().getParentFile(), "Essentials");
        EssentialsMigrator.MigrationReport report = EssentialsMigrator.migrateFromFolder(
                essentialsDir, this, sqlStorage, new GroupManager(), force);
        if (!report.skipped() && homeWarpManager != null) {
            homeWarpManager.reloadWarpsAsync();
        }
        return report;
    }

    @Override
    public void onDisable() {
        TestingCommand.shutdownAll();
        OpStateManager.restoreAllOnline();
        if (collectiblesManager != null) collectiblesManager.shutdown();
        if (tablistMenuCommand != null) tablistMenuCommand.shutdown();
        if (hudStudioCommand != null) hudStudioCommand.shutdown();
        if (dailyPlaytimeManager != null) dailyPlaytimeManager.shutdown();
        if (petCompanionManager != null) petCompanionManager.shutdown();
        if (setupModeManager != null) setupModeManager.shutdownAll();
        if (npcManager != null) npcManager.shutdown();
        if (chunkPreGenerationManager != null) chunkPreGenerationManager.shutdown();
        if (minigameManager != null) minigameManager.shutdown();
        if (hologramManager != null) hologramManager.shutdown();
        if (blockAuditManager != null) blockAuditManager.shutdown();
        if (studioModeManager != null) studioModeManager.shutdownAll();
        if (modModeManager != null) modModeManager.shutdownAll();
        if (discordBridge != null) {
            discordBridge.sendLifecycle(false, ChatListener.resolveServerLabel(this),
                    getConfig().getString("server.mode", "smp"));
            discordBridge.shutdown();
        }
        if (serverApi != null) serverApi.stop();
        GroupManager.shutdown();
        if (sqlStorage != null) sqlStorage.close();
        VerboseLogger.shutdown();
    }

    private void registerCommand(String name, CommandExecutor executor) {
        var cmd = getCommand(name);
        if (cmd == null) return;
        cmd.setExecutor(executor);
        if (executor instanceof TabCompleter tabCompleter) {
            cmd.setTabCompleter(tabCompleter);
        }
    }

    private void registerBadApplePermissions() {
        var pm = Bukkit.getPluginManager();
        java.util.Map<String, Boolean> wildcardChildren = new java.util.LinkedHashMap<>();
        for (String p : GroupConfig.ALL_BADAPPLE_PERMISSIONS) {
            wildcardChildren.put(p, Boolean.TRUE);
            if (pm.getPermission(p) == null) {
                pm.addPermission(new Permission(p, PermissionDefault.OP));
            }
        }
        if (pm.getPermission("badapple.*") == null) {
            pm.addPermission(new Permission("badapple.*", "All BadApple permissions", PermissionDefault.OP, wildcardChildren));
        }
    }
}
