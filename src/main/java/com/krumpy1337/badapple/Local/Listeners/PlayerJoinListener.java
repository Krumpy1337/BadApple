package com.krumpy1337.badapple.Local.Listeners;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager;
import com.krumpy1337.badapple.Local.Commands.CosmeticsCommand;
import com.krumpy1337.badapple.Local.Commands.MyProfileCommand;
import com.krumpy1337.badapple.Local.Commands.PlayerPreferencesMenu;
import com.krumpy1337.badapple.Local.Commands.RankStoreMenu;
import com.krumpy1337.badapple.Local.Commands.SetupCommand;
import com.krumpy1337.badapple.Local.Commands.SpawnCommand;
import com.krumpy1337.badapple.Local.Commands.TestingCommand;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.GUI.ServerSelector;
import com.krumpy1337.badapple.Local.Management.BadAppleUpdater;
import com.krumpy1337.badapple.Local.Minigames.MinigameManager;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.OpStateManager;
import com.krumpy1337.badapple.Local.Permissions.PermissionManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import com.krumpy1337.badapple.Local.Social.AchievementManager;
import com.krumpy1337.badapple.Local.Social.FriendManager;
import com.krumpy1337.badapple.Local.Social.GuildManager;
import com.krumpy1337.badapple.Local.Social.LocaleManager;
import com.krumpy1337.badapple.Local.Social.PartyManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.Collections;
import java.util.Locale;

/**
 * Handles player logins (maintenance), joins, server-mode hotbars/gamemodes, double-jump, and quits.
 */
public class PlayerJoinListener implements Listener {
    private static final String ITEM_COSMETICS = "§dCosmetics";
    private static final String ITEM_SELECTOR = "§aServer Selector";
    private static final String ITEM_PREFS = "§bPreferences";

    private final GroupManager groupManager;
    private final CosmeticsCommand cosmeticsCommand;
    private final PlayerPreferencesMenu preferencesMenu;
    private final SqlStorage sqlStorage;
    private CollectiblesManager collectiblesManager;
    private MyProfileCommand myProfileCommand;
    private RankStoreMenu rankStoreMenu;
    private FriendManager friendManager;
    private PartyManager partyManager;
    private GuildManager guildManager;
    private AchievementManager achievementManager;
    private SetupCommand setupCommand;
    private BadAppleUpdater badAppleUpdater;
    private MinigameManager minigameManager;

    public void setSetupCommand(SetupCommand setupCommand) {
        this.setupCommand = setupCommand;
    }

    public void setUpdater(BadAppleUpdater badAppleUpdater) {
        this.badAppleUpdater = badAppleUpdater;
    }

    public void setMinigameManager(MinigameManager minigameManager) {
        this.minigameManager = minigameManager;
    }

    public PlayerJoinListener(GroupManager groupManager, CosmeticsCommand cosmeticsCommand,
                              PlayerPreferencesMenu preferencesMenu, SqlStorage sqlStorage) {
        this.groupManager = groupManager;
        this.cosmeticsCommand = cosmeticsCommand;
        this.preferencesMenu = preferencesMenu;
        this.sqlStorage = sqlStorage;
    }

    public void setSocialHooks(CollectiblesManager collectiblesManager, MyProfileCommand myProfileCommand,
                               RankStoreMenu rankStoreMenu, FriendManager friendManager,
                               PartyManager partyManager, GuildManager guildManager,
                               AchievementManager achievementManager) {
        this.collectiblesManager = collectiblesManager;
        this.myProfileCommand = myProfileCommand;
        this.rankStoreMenu = rankStoreMenu;
        this.friendManager = friendManager;
        this.partyManager = partyManager;
        this.guildManager = guildManager;
        this.achievementManager = achievementManager;
    }

    private static NamespacedKey lobbyItemKey(BadApple plugin) {
        return new NamespacedKey(plugin, "badapple_lobby_item");
    }

    public boolean isLobbyMode(BadApple plugin) {
        return plugin.isVelocityProxy()
                && "lobby".equalsIgnoreCase(plugin.getConfig().getString("server.mode", ""));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAsyncPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            SqlStorage.PunishmentRecord ban = sqlStorage.getActiveBan(event.getUniqueId(), event.getName());
            if (ban != null) {
                String dur = ban.expiresAt() <= 0L
                        ? "Permanent"
                        : "Expires in " + formatRemaining(ban.expiresAt() - System.currentTimeMillis());
                Component msg = Component.text("You are banned from this network.\n\n", NamedTextColor.RED)
                        .append(Component.text("Reason: ", NamedTextColor.GRAY))
                        .append(Component.text(ban.reason().isBlank() ? "Banned by staff" : ban.reason(), NamedTextColor.WHITE))
                        .append(Component.text("\nDuration: ", NamedTextColor.GRAY))
                        .append(Component.text(dur, NamedTextColor.YELLOW))
                        .append(Component.text("\nBy: ", NamedTextColor.GRAY))
                        .append(Component.text(ban.actorName(), NamedTextColor.AQUA));
                event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, msg);
                return;
            }
        }
        groupManager.preloadPlayerAsync(event.getUniqueId(), event.getName());
    }

    private static String formatRemaining(long ms) {
        if (ms <= 0L) return "soon";
        long sec = ms / 1000L;
        long d = sec / 86400L;
        long h = (sec % 86400L) / 3600L;
        long m = (sec % 3600L) / 60L;
        if (d > 0) return d + "d " + h + "h";
        if (h > 0) return h + "h " + m + "m";
        return Math.max(1L, m) + "m";
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerLogin(PlayerLoginEvent event) {
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (!plugin.getConfig().getBoolean("maintenance.enabled", false)) return;
        Player player = event.getPlayer();
        String realGrp = groupManager.getRealGroup(player);
        if (groupManager.isServerOwner(player)
                || VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.maintenance.bypass")
                || player.hasPermission("badapple.admin")
                || player.hasPermission("badapple.bypass")
                || "Beta".equalsIgnoreCase(realGrp)
                || groupManager.isRealStaff(player)) {
            return;
        }
        String kickMsg = plugin.getConfig().getString("messages.maintenance-kick",
                "<red>Server is currently in maintenance mode. Please try again later.</red>");
        event.disallow(PlayerLoginEvent.Result.KICK_WHITELIST, TextUtil.parse(kickMsg));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerJoin(PlayerJoinEvent playerJoinEvent) {
        Player player = playerJoinEvent.getPlayer();
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (plugin.getConfig().getBoolean("messages.show-join-quit", true)) {
            String tpl = plugin.getConfig().getString("messages.join", "&8[&a+&8] &f{player}");
            playerJoinEvent.joinMessage(TextUtil.parse(tpl.replace("{player}", player.getName())));
        } else {
            playerJoinEvent.joinMessage(null);
        }

        if (groupManager.getGroup(player) == null || groupManager.getGroup(player).trim().isEmpty()) {
            groupManager.setGroup(player, "Copper");
        }
        OpStateManager.recoverOnJoin(player);
        PermissionManager.applyGroupPermissions(player);
        VanishManager.refreshForJoin(player);
        groupManager.TabManager();
        StaffTwoFactorManager.handleJoin(player);

        applyServerMode(player);
        preferencesMenu.refreshVisibilityOnJoin(player);
        if (isLobbyMode(plugin) && SpawnCommand.hasConfiguredSpawn(plugin)) {
            player.teleport(SpawnCommand.getSpawnLocation(plugin, player.getWorld()));
        }

        if (friendManager != null) friendManager.notifyPresence(player, true);
        if (guildManager != null) guildManager.refreshPlayerBadgeAsync(player.getUniqueId());
        if (partyManager != null) partyManager.onServerJoin(player);
        if (achievementManager != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    achievementManager.award(player, "first_steps");
                    achievementManager.checkBalanceMilestones(player);
                }
            }, 25L);
        }

        if (plugin.isVelocityProxy()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) ServerSelector.requestServerList(plugin, player);
            }, 10L);
        }

        if (setupCommand != null && setupCommand.shouldPromptOnJoin(player)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && setupCommand.shouldPromptOnJoin(player)) {
                    setupCommand.sendFirstTimeJoinPrompt(player);
                }
            }, 35L);
        }

        if (badAppleUpdater != null && (groupManager.isServerOwner(player)
                || groupManager.isAdminOrHigher(player)
                || VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.admin"))) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    badAppleUpdater.sendLoginUpdatePrompt(player);
                }
            }, 50L);
        }

        if (minigameManager != null && sqlStorage != null && sqlStorage.isEnabled()) {
            Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, () -> {
                String pending = sqlStorage.getSetting("mg_join:" + player.getUniqueId());
                if (pending == null || !pending.contains(":")) return;
                String[] parts = pending.split(":", 2);
                String self = com.krumpy1337.badapple.Global.ChatListener.resolveServerLabel(plugin);
                if (!parts[0].equalsIgnoreCase(self)) return;
                sqlStorage.setSetting("mg_join:" + player.getUniqueId(), "");
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) minigameManager.joinArena(player, parts[1]);
                });
            }, 20L);
        }
    }

    public void applyServerMode(Player player) {
        if (player == null || !player.isOnline()) return;
        if (SetupModeManager.isInAnySpecialMode(player)) return;
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        String mode = plugin.getConfig().getString("server.mode", "smp").trim().toLowerCase(Locale.ROOT);

        if ("lobby".equals(mode) && plugin.isVelocityProxy()) {
            if (!VanishManager.isVanished(player)) {
                player.setGameMode(GameMode.ADVENTURE);
            }
            giveLobbyItems(player);
            player.setAllowFlight(groupManager.isDoubleJumpEnabled(player));
            if (groupManager.isLobbySpeedEnabled(player)) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, Integer.MAX_VALUE, 1, false, false, false));
            } else {
                player.removePotionEffect(PotionEffectType.SPEED);
            }
            preferencesMenu.applyPlayerVisibility(player);
            if (collectiblesManager != null) {
                collectiblesManager.refreshLobbyLoadout(player);
            }
            return;
        }

        removeLobbyItems(player);
        if (collectiblesManager != null) {
            collectiblesManager.stripLobbyAppearance(player);
        }
        player.removePotionEffect(PotionEffectType.SPEED);
        if ("creative".equals(mode)) {
            player.setGameMode(GameMode.CREATIVE);
            player.setAllowFlight(true);
        } else if ("minigame".equals(mode)) {
            player.setGameMode(GameMode.ADVENTURE);
            applyPersistedFlight(player);
        } else {
            // default: smp
            if (!VanishManager.isVanished(player) && player.getGameMode() == GameMode.ADVENTURE) {
                player.setGameMode(GameMode.SURVIVAL);
            }
            applyPersistedFlight(player);
        }
    }

    private void applyPersistedFlight(Player player) {
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            player.setAllowFlight(true);
            return;
        }
        boolean hasFlyPerm = VanillaOpManager.isEffectiveOp(player) || player.hasPermission("badapple.fly");
        if (hasFlyPerm && groupManager.isFlyEnabled(player)) {
            player.setAllowFlight(true);
            if (!player.isOnGround()) {
                player.setFlying(true);
            }
        } else {
            player.setAllowFlight(false);
        }
    }

    private void giveLobbyItems(Player player) {
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        String lang = groupManager.getLanguage(player);

        // Slot 0: Collectibles & Companions Vault
        player.getInventory().setItem(0, makeLobbyItem(plugin, "collectibles", Material.ENDER_CHEST,
                LocaleManager.tr(lang, "hotbar.collectibles"),
                LocaleManager.tr(lang, "hotbar.collectibles.lore")));

        // Slot 1: My Profile Skull
        ItemStack profileSkull = makeLobbyItem(plugin, "myprofile", Material.PLAYER_HEAD,
                LocaleManager.tr(lang, "hotbar.myprofile"),
                LocaleManager.tr(lang, "hotbar.myprofile.lore"));
        if (profileSkull.getItemMeta() instanceof SkullMeta sm) {
            sm.setOwningPlayer(player);
            profileSkull.setItemMeta(sm);
        }
        player.getInventory().setItem(1, profileSkull);

        // Slot 4: Server Selector Compass
        player.getInventory().setItem(4, makeLobbyItem(plugin, "selector", Material.COMPASS,
                LocaleManager.tr(lang, "hotbar.selector"),
                LocaleManager.tr(lang, "hotbar.selector.lore")));

        // Slot 7: Rank Store & Perks
        player.getInventory().setItem(7, makeLobbyItem(plugin, "store", Material.EMERALD,
                LocaleManager.tr(lang, "hotbar.store"),
                LocaleManager.tr(lang, "hotbar.store.lore")));

        // Slot 8: User Preferences Cog
        player.getInventory().setItem(8, makeLobbyItem(plugin, "prefs", Material.COMPARATOR,
                LocaleManager.tr(lang, "hotbar.prefs"),
                LocaleManager.tr(lang, "hotbar.prefs.lore")));
    }

    private void removeLobbyItems(Player player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (isLobbyItem(item)) inv.setItem(i, null);
        }
    }

    private ItemStack makeLobbyItem(BadApple plugin, String tag, Material mat, String name, String loreLine) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(Collections.singletonList(loreLine));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(lobbyItemKey(plugin), PersistentDataType.STRING, tag);
            item.setItemMeta(meta);
        }
        return item;
    }

    private String getLobbyItemTag(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        String tag = item.getItemMeta().getPersistentDataContainer().get(lobbyItemKey(plugin), PersistentDataType.STRING);
        if (tag != null) return tag;
        if (hasDisplayName(item, ITEM_COSMETICS)) return "collectibles";
        if (hasDisplayName(item, ITEM_SELECTOR)) return "selector";
        if (hasDisplayName(item, ITEM_PREFS)) return "prefs";
        return null;
    }

    private boolean isLobbyItem(ItemStack item) {
        if (getLobbyItemTag(item) != null) return true;
        return collectiblesManager != null && (collectiblesManager.isLobbyArmor(item) || collectiblesManager.getGadgetId(item) != null);
    }

    private boolean hasDisplayName(ItemStack item, String name) {
        return item != null && item.hasItemMeta() && item.getItemMeta().hasDisplayName()
                && name.equals(item.getItemMeta().getDisplayName());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent playerQuitEvent) {
        Player player = playerQuitEvent.getPlayer();
        if (collectiblesManager != null) collectiblesManager.stripLobbyAppearance(player);
        if (friendManager != null) friendManager.notifyPresence(player, false);
        GameMode mode = player.getGameMode();
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (!isLobbyMode(plugin) && (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE)) {
            groupManager.setFlyEnabled(player, player.getAllowFlight());
        }
        TestingCommand.exitTestingStatic(player);
        StaffTwoFactorManager.handleQuit(player);
        OpStateManager.restoreOnQuit(player);
        groupManager.flushPlayerSync(player);
        PermissionManager.clearPermissions(player);
        groupManager.evictPlayer(player.getUniqueId());
        if (plugin.getConfig().getBoolean("messages.show-join-quit", true)) {
            String tpl = plugin.getConfig().getString("messages.quit", "&8[&c-&8] &f{player}");
            playerQuitEvent.quitMessage(TextUtil.parse(tpl.replace("{player}", player.getName())));
        } else {
            playerQuitEvent.quitMessage(null);
        }
    }

    @EventHandler
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        if (isLobbyItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null || item.getType() == Material.AIR) {
            item = player.getInventory().getItemInMainHand();
        }
        if (item == null || item.getType() == Material.AIR) return;

        BadApple plugin = BadApple.getPlugin(BadApple.class);
        String tag = getLobbyItemTag(item);
        if (tag == null) return;
        event.setCancelled(true);
        MenuNavigation.reset(player);
        switch (tag) {
            case "collectibles" -> {
                if (collectiblesManager != null) collectiblesManager.openMain(player, null);
                else cosmeticsCommand.openMenu(player);
            }
            case "myprofile" -> {
                if (myProfileCommand != null) myProfileCommand.openSelfProfile(player);
            }
            case "store" -> {
                if (rankStoreMenu != null) rankStoreMenu.openStore(player, null);
            }
            case "prefs" -> preferencesMenu.openMenu(player);
            case "selector" -> {
                if (plugin.isVelocityProxy()) ServerSelector.openSelector(player);
            }
            default -> { }
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        if (event.getClickedInventory() != null && event.getClickedInventory().equals(player.getInventory())) {
            if (isLobbyItem(event.getCurrentItem())) {
                event.setCancelled(true);
                return;
            }
        }

        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof ServerSelector.ServerSelectorHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        BadApple plugin = BadApple.getPlugin(BadApple.class);
        String targetServer = clicked.getItemMeta().getPersistentDataContainer()
                .get(ServerSelector.serverKey(plugin), PersistentDataType.STRING);
        if (targetServer != null && !targetServer.isBlank()) {
            connectServer(player, targetServer);
            return;
        }

        String name = clicked.getItemMeta().hasDisplayName() ? clicked.getItemMeta().getDisplayName() : "";
        if (name.contains("Close")) {
            player.closeInventory();
        } else if (name.contains("Cosmetics")) {
            MenuNavigation.navigate(player, "Server Selector",
                    () -> ServerSelector.openSelector(player),
                    () -> cosmeticsCommand.openMenu(player));
        }
    }

    private void connectServer(Player player, String targetServer) {
        player.closeInventory();
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (plugin.isVelocityProxy() && sendConnect(plugin, player, targetServer)) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> player.performCommand("server " + targetServer));
    }

    @EventHandler
    public void onPlayerToggleFlight(PlayerToggleFlightEvent event) {
        Player p = event.getPlayer();
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (!isLobbyMode(plugin) || p.getGameMode() != GameMode.ADVENTURE) return;
        if (!groupManager.isDoubleJumpEnabled(p)) return;
        if (!event.isFlying()) return;

        event.setCancelled(true);
        p.setFlying(false);
        Vector dir = p.getLocation().getDirection().clone();
        dir.setY(0);
        if (dir.lengthSquared() == 0) dir = p.getLocation().getDirection().clone();
        dir.normalize();
        Vector launch = dir.multiply(1.6).setY(0.5);
        p.setVelocity(launch);
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        applyServerMode(event.getPlayer());
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (!isLobbyMode(plugin)) return;
        Player p = event.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE && (VanillaOpManager.isEffectiveOp(p) || p.hasPermission("badapple.admin"))) return;
        event.setCancelled(true);
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (!isLobbyMode(plugin)) return;
        Player p = event.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE && (VanillaOpManager.isEffectiveOp(p) || p.hasPermission("badapple.admin"))) return;
        event.setCancelled(true);
    }

    @EventHandler
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (!isLobbyMode(plugin)) return;
        event.setCancelled(true);
        if (event.getEntity() instanceof Player p) {
            p.setFoodLevel(20);
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (!isLobbyMode(plugin)) return;
        event.setCancelled(true);
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID || player.getLocation().getY() < 0.0) {
            player.teleport(SpawnCommand.getSpawnLocation(plugin, player.getWorld()));
        }
    }

    @EventHandler
    public void onWeatherChange(WeatherChangeEvent event) {
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        if (isLobbyMode(plugin) && event.toWeatherState()) {
            event.setCancelled(true);
        }
    }

    private boolean sendConnect(BadApple plugin, Player player, String serverName) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF("Connect");
            out.writeUTF(serverName);
            player.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
