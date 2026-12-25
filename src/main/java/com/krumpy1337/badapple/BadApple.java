package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.EssentialsCommandBridge;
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
import com.krumpy1337.badapple.Local.Commands.FlyCommand;
import com.krumpy1337.badapple.Local.Commands.GamemodeCommand;
import com.krumpy1337.badapple.Local.Commands.GroupMenuCommand;
import com.krumpy1337.badapple.Local.Commands.HelpCommand;
import com.krumpy1337.badapple.Local.Commands.NicknameCommand;
import com.krumpy1337.badapple.Local.Commands.PingCommand;
import com.krumpy1337.badapple.Local.Commands.PlayerPreferencesMenu;
import com.krumpy1337.badapple.Local.Commands.PlayerProfileMenu;
import com.krumpy1337.badapple.Local.Commands.PluginsMenuCommand;
import com.krumpy1337.badapple.Local.Commands.PrivateMessageCommand;
import com.krumpy1337.badapple.Local.Commands.PunishMenuCommand;
import com.krumpy1337.badapple.Local.Commands.SpawnCommand;
import com.krumpy1337.badapple.Local.Commands.StaffChatCommand;
import com.krumpy1337.badapple.Local.Commands.TpCommand;
import com.krumpy1337.badapple.Local.Commands.UnbanCommand;
import com.krumpy1337.badapple.Local.Commands.VanishCommand;
import com.krumpy1337.badapple.Local.Cosmetics.CosmeticEffectManager;
import com.krumpy1337.badapple.Local.Folders.SetupFolders;
import com.krumpy1337.badapple.Local.GUI.ServerSelector;
import com.krumpy1337.badapple.Local.Hooks.PlaceholderApiHook;
import com.krumpy1337.badapple.Local.Hooks.VaultHook;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.Management.ProtocolPluginManager;
import com.krumpy1337.badapple.Local.Management.ServerApi;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkMenuCommand;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkPreGenerationManager;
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
    private long serverStartedAt;
    private boolean velocityProxy = false;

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
        if (sqlStorage.isPostgres()) {
            long intervalTicks = Math.max(5L, getConfig().getLong("storage.sync-interval-seconds", 10L)) * 20L;
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                boolean groupsChanged = GroupConfig.syncFromStorage();
                boolean playersChanged = groupManager.syncOnlinePlayersFromStorage();
                if (groupsChanged || playersChanged) {
                    Bukkit.getScheduler().runTask(this, groupManager::refreshOnlineMembers);
                }
                String remoteCrossChat = sqlStorage.getSetting("cross_server_chat");
                if (remoteCrossChat != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteCrossChat);
                    if (remoteVal != getConfig().getBoolean("chat.cross-server", false)) {
                        Bukkit.getScheduler().runTask(this, () -> {
                            getConfig().set("chat.cross-server", remoteVal);
                            saveConfig();
                        });
                    }
                }
                String remoteMaint = sqlStorage.getSetting("maintenance_enabled");
                if (remoteMaint != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteMaint);
                    if (remoteVal != getConfig().getBoolean("maintenance.enabled", false)) {
                        Bukkit.getScheduler().runTask(this, () -> {
                            getConfig().set("maintenance.enabled", remoteVal);
                            saveConfig();
                        });
                    }
                }
                String remoteChatMuted = sqlStorage.getSetting("chat_muted");
                if (remoteChatMuted != null) {
                    boolean remoteVal = Boolean.parseBoolean(remoteChatMuted);
                    if (remoteVal != getConfig().getBoolean("chat.muted", false)) {
                        Bukkit.getScheduler().runTask(this, () -> {
                            getConfig().set("chat.muted", remoteVal);
                            saveConfig();
                        });
                    }
                }
                String remoteSlowmode = sqlStorage.getSetting("chat_slowmode_seconds");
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
            }, intervalTicks, intervalTicks);
        }

        if (sqlStorage.isEnabled()) {
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                String sName = ChatListener.resolveServerLabel(this);
                String sMode = getConfig().getString("server.mode", "smp");
                double[] tps = Bukkit.getTPS();
                double currentTps = tps.length > 0 ? Math.min(20.0, Math.round(tps[0] * 100.0) / 100.0) : 20.0;
                sqlStorage.upsertServerHeartbeat(sName, sMode, Bukkit.getOnlinePlayers().size(), Bukkit.getMaxPlayers(), currentTps);
                for (SqlStorage.ServerStatusRecord rec : sqlStorage.loadAllServerStatuses()) {
                    SERVER_HEARTBEATS.put(rec.serverName().toLowerCase(java.util.Locale.ROOT), rec);
                }
            }, 20L, 100L);
        }

        chunkPreGenerationManager = new ChunkPreGenerationManager(this);
        chunkPreGenerationManager.resumePersistedTask();

        serverApi = new ServerApi(this, groupManager, chunkPreGenerationManager, sqlStorage);
        serverApi.start();

        registerBadApplePermissions();

        CosmeticsCommand cosmeticsCommand = new CosmeticsCommand(groupManager);
        GroupMenuCommand groupMenuCommand = new GroupMenuCommand(groupManager, cosmeticsCommand);
        PunishMenuCommand punishMenuCommand = new PunishMenuCommand(groupManager, groupMenuCommand);
        TpCommand tpCommand = new TpCommand();
        ChunkMenuCommand chunkMenuCommand = new ChunkMenuCommand(this, chunkPreGenerationManager);
        ProtocolPluginManager protocolManager = new ProtocolPluginManager(this);
        AdminPortalCommand adminPortalCommand = new AdminPortalCommand(
                this, groupManager, serverApi, sqlStorage, protocolManager,
                groupMenuCommand, punishMenuCommand, chunkMenuCommand, tpCommand, cosmeticsCommand);
        PluginsMenuCommand pluginsMenuCommand = new PluginsMenuCommand(this, groupManager, adminPortalCommand);
        DevMenuCommand devMenuCommand = new DevMenuCommand(
                this, groupManager, sqlStorage, serverApi, adminPortalCommand, pluginsMenuCommand);
        PlayerPreferencesMenu preferencesMenu = new PlayerPreferencesMenu(this, groupManager);
        PlayerJoinListener playerJoinListener = new PlayerJoinListener(groupManager, cosmeticsCommand, preferencesMenu, sqlStorage);
        ChatListener chatListener = new ChatListener(this, sqlStorage);
        ChatMenuCommand chatMenuCommand = new ChatMenuCommand(this, groupManager, sqlStorage, chatListener, adminPortalCommand);
        adminPortalCommand.setSubMenus(pluginsMenuCommand, devMenuCommand, playerJoinListener, chatMenuCommand);
        PlayerProfileMenu playerProfileMenu = new PlayerProfileMenu(groupManager, groupMenuCommand, punishMenuCommand);
        PingCommand pingCommand = new PingCommand(groupManager);
        StaffChatCommand staffChatCommand = new StaffChatCommand(this, sqlStorage, groupManager);
        PrivateMessageCommand pmCommand = new PrivateMessageCommand(this, sqlStorage, groupManager);
        EconomyCommand economyCommand = new EconomyCommand(this, sqlStorage, groupManager);
        SpawnCommand spawnCommand = new SpawnCommand(this);

        HelpCommand helpCommand = new HelpCommand(this);
        registerCommand("group", new BadAppleCommand());
        registerCommand("groupmenu", groupMenuCommand);
        registerCommand("punishmenu", punishMenuCommand);
        registerCommand("vanish", new VanishCommand());
        registerCommand("broadcast", new BroadcastCommand(this, sqlStorage));
        registerCommand("fly", new FlyCommand(groupManager));
        registerCommand("gamemode", new GamemodeCommand());
        registerCommand("nickname", new NicknameCommand());
        registerCommand("badapplehelp", helpCommand);
        registerCommand("chunkmenu", chunkMenuCommand);
        registerCommand("chunkpregeneration", chunkMenuCommand);
        registerCommand("api", new ApiCommand(this, serverApi));
        registerCommand("cosmetics", cosmeticsCommand);
        registerCommand("tp", tpCommand);
        registerCommand("tpa", tpCommand);
        registerCommand("tpaccept", tpCommand);
        registerCommand("tpdeny", tpCommand);
        registerCommand("admin", adminPortalCommand);
        registerCommand("badapple", new BadAppleAdminCommand(this, groupManager, adminPortalCommand));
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
        registerCommand("chatmenu", chatMenuCommand);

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
        pm.registerEvents(staffChatCommand, this);
        pm.registerEvents(pmCommand, this);
        pm.registerEvents(chatMenuCommand, this);
        pm.registerEvents(chatListener, this);
        chatListener.startCrossServerPoller();
        pm.registerEvents(new EssentialsCommandBridge(), this);
        BedrockLoginListener.logStartupStatus(this);

        new CosmeticEffectManager(this, groupManager).start();

        // Optional soft-hooks (never required)
        try { VaultHook.registerIfPresent(this, groupManager); } catch (Throwable ignored) { }
        try { PlaceholderApiHook.registerIfPresent(this, groupManager); } catch (Throwable ignored) { }
    }

    @Override
    public void onDisable() {
        if (chunkPreGenerationManager != null) chunkPreGenerationManager.shutdown();
        if (serverApi != null) serverApi.stop();
        GroupManager.shutdown();
        if (sqlStorage != null) sqlStorage.close();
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
