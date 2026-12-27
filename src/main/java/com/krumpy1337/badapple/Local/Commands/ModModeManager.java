package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.Management.DiscordBridge;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Minigames.MinigameManager;
import com.krumpy1337.badapple.Local.Moderation.BlockAuditManager;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages /mod vanish moderation hotbar mode and /freeze player containment.
 */
public final class ModModeManager implements CommandExecutor, Listener, TabCompleter {
    private static final Map<UUID, ModStash> ACTIVE_MOD = new ConcurrentHashMap<>();
    private static final Set<UUID> FROZEN_PLAYERS = ConcurrentHashMap.newKeySet();
    private static volatile NamespacedKey sharedToolKey;

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final NamespacedKey toolKey;
    private final File stashFolder;
    private final Map<UUID, Integer> patrolIndex = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastInteractAt = new ConcurrentHashMap<>();
    private BukkitTask actionBarTask;

    private SetupModeManager setupModeManager;
    private StudioModeManager studioModeManager;
    private PlayerJoinListener playerJoinListener;
    private CollectiblesManager collectiblesManager;
    private MinigameManager minigameManager;
    private PlayerProfileMenu profileMenu;
    private PunishMenuCommand punishMenu;
    private ReportTicketManager ticketManager;
    private TpCommand tpCommand;
    private BlockAuditManager blockAuditManager;

    public ModModeManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.toolKey = new NamespacedKey(plugin, "badapple_mod_tool");
        sharedToolKey = this.toolKey;
        this.stashFolder = new File(plugin.getDataFolder(), "mod-stash");
        if (!stashFolder.exists()) stashFolder.mkdirs();
    }

    public void setHooks(SetupModeManager setupModeManager, StudioModeManager studioModeManager,
                         PlayerJoinListener playerJoinListener, CollectiblesManager collectiblesManager,
                         MinigameManager minigameManager, PlayerProfileMenu profileMenu,
                         PunishMenuCommand punishMenu, ReportTicketManager ticketManager, TpCommand tpCommand) {
        this.setupModeManager = setupModeManager;
        this.studioModeManager = studioModeManager;
        this.playerJoinListener = playerJoinListener;
        this.collectiblesManager = collectiblesManager;
        this.minigameManager = minigameManager;
        this.profileMenu = profileMenu;
        this.punishMenu = punishMenu;
        this.ticketManager = ticketManager;
        this.tpCommand = tpCommand;
    }

    public void setBlockAuditManager(BlockAuditManager blockAuditManager) {
        this.blockAuditManager = blockAuditManager;
    }

    public void start() {
        if (actionBarTask != null) actionBarTask.cancel();
        actionBarTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (UUID uuid : ACTIVE_MOD.keySet()) {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    String bar = "§b§lMOD MODE §8│ §7Vanish: " + (VanishManager.isVanished(p) ? "§aON" : "§cOFF")
                            + " §8│ §7StaffChat: " + (StaffChatCommand.isStaffChatToggled(p) ? "§aON" : "§cOFF")
                            + (FROZEN_PLAYERS.isEmpty() ? "" : " §8│ §bFrozen: §f" + FROZEN_PLAYERS.size());
                    p.sendActionBar(Component.text(bar));
                }
            }
            for (UUID uuid : FROZEN_PLAYERS) {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null && p.isOnline()) {
                    p.sendActionBar(Component.text("§c§l❄ YOU ARE FROZEN — Check chat & do not disconnect!"));
                }
            }
        }, 20L, 40L);
    }

    public void shutdownAll() {
        if (actionBarTask != null) {
            actionBarTask.cancel();
            actionBarTask = null;
        }
        FROZEN_PLAYERS.clear();
        for (UUID uuid : new ArrayList<>(ACTIVE_MOD.keySet())) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) {
                exitModMode(p);
            }
        }
    }

    public static boolean isInModMode(Player player) {
        return player != null && ACTIVE_MOD.containsKey(player.getUniqueId());
    }

    public static boolean isFrozen(UUID uuid) {
        return uuid != null && FROZEN_PLAYERS.contains(uuid);
    }

    public static boolean isAllowedFrozenCommand(String rawMessage) {
        if (rawMessage == null) return false;
        String lower = rawMessage.trim().toLowerCase(Locale.ROOT);
        for (String cmd : List.of("/msg", "/tell", "/w", "/pm", "/r", "/reply", "/helpop")) {
            if (lower.equals(cmd) || lower.startsWith(cmd + " ")) {
                return true;
            }
        }
        return false;
    }

    public static boolean isHoldingModTool(Player player) {
        if (player == null || sharedToolKey == null) return false;
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || !item.hasItemMeta()) return false;
        String tag = item.getItemMeta().getPersistentDataContainer().get(sharedToolKey, PersistentDataType.STRING);
        return tag != null && !tag.isEmpty();
    }

    public boolean hasModPermission(CommandSender sender) {
        if (VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission("badapple.modmode")
                || sender.hasPermission("badapple.punish")) {
            return true;
        }
        return sender instanceof Player p && groupManager.isStaff(p);
    }

    public boolean hasFreezePermission(CommandSender sender) {
        return hasModPermission(sender) || sender.hasPermission("badapple.freeze");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("freeze".equals(cmd)) {
            if (!hasFreezePermission(sender)) {
                sender.sendMessage("§cStaff only: you do not have permission to use /freeze.");
                return true;
            }
            if (sender instanceof Player p && StaffTwoFactorManager.isLocked(p)) {
                p.sendMessage("§cVerify your 2FA PIN in chat first.");
                return true;
            }
            if (args.length < 1) {
                sender.sendMessage("§cUsage: /freeze <player>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("§cPlayer '" + args[0] + "' is not online.");
                return true;
            }
            toggleFreeze(sender, target);
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can toggle /mod mode.");
            return true;
        }
        if (!hasModPermission(player)) {
            player.sendMessage("§cStaff rank required to use /mod mode.");
            return true;
        }
        if (StaffTwoFactorManager.isLocked(player)) {
            player.sendMessage("§cVerify your 2FA PIN in chat first before entering /mod mode.");
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("on".equals(sub) || "enable".equals(sub)) {
                if (isInModMode(player)) {
                    giveModHotbar(player);
                    player.sendMessage("§bYou are already in §e/mod §bmode (hotbar refreshed).");
                } else {
                    enterModMode(player);
                }
                return true;
            }
            if ("off".equals(sub) || "disable".equals(sub) || "exit".equals(sub)) {
                if (!isInModMode(player)) {
                    player.sendMessage("§7You are not in /mod mode.");
                } else {
                    exitModMode(player);
                }
                return true;
            }
        }

        if (isInModMode(player)) exitModMode(player);
        else enterModMode(player);
        return true;
    }

    public void enterModMode(Player player) {
        if (player == null || isInModMode(player)) return;
        if (minigameManager != null && minigameManager.isInMatch(player)) {
            player.sendMessage("§cLeave your current minigame (/minigame leave) before entering /mod.");
            return;
        }
        if (SetupModeManager.isInSetup(player) && setupModeManager != null) {
            setupModeManager.exitSetup(player);
        }
        if (StudioModeManager.isInStudio(player) && studioModeManager != null) {
            studioModeManager.exitStudio(player);
        }
        if (collectiblesManager != null) {
            collectiblesManager.stripLobbyAppearance(player);
        }

        UUID uuid = player.getUniqueId();
        boolean wasVanished = VanishManager.isVanished(player);
        var inv = player.getInventory();
        ModStash stash = new ModStash(
                Arrays.copyOf(inv.getStorageContents(), inv.getStorageContents().length),
                Arrays.copyOf(inv.getArmorContents(), inv.getArmorContents().length),
                inv.getItemInOffHand(),
                inv.getHeldItemSlot(),
                player.getGameMode(),
                player.getAllowFlight(),
                player.isFlying(),
                wasVanished
        );
        saveStashFile(uuid, stash);
        ACTIVE_MOD.put(uuid, stash);

        inv.clear();
        inv.setArmorContents(new ItemStack[4]);
        inv.setItemInOffHand(null);
        VanishManager.setModVanished(player, true);
        giveModHotbar(player);
        inv.setHeldItemSlot(0);
        player.sendMessage("§b§lMOD MODE ON §7— You are vanished with flight and moderation tools equipped.");
        VerboseLogger.log("MOD", player.getName() + " entered /mod mode");
    }

    public void exitModMode(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        ModStash stash = ACTIVE_MOD.remove(uuid);
        if (stash == null) {
            stash = loadStashFile(uuid);
        }
        patrolIndex.remove(uuid);
        player.setCollidable(true);

        boolean keepVanished = stash != null && stash.wasVanished();
        if (!keepVanished) {
            VanishManager.setModVanished(player, false);
        }
        if (stash != null) {
            restoreStash(player, stash);
            deleteStashFile(uuid);
        }
        if (playerJoinListener != null) {
            playerJoinListener.applyServerMode(player);
        }
        player.sendMessage("§e§lMOD MODE OFF §7— Your previous inventory has been restored.");
        VerboseLogger.log("MOD", player.getName() + " exited /mod mode");
    }

    private void restoreStash(Player player, ModStash stash) {
        var inv = player.getInventory();
        inv.clear();
        inv.setStorageContents(stash.storage());
        inv.setArmorContents(stash.armor());
        inv.setItemInOffHand(stash.offHand());
        inv.setHeldItemSlot(Math.max(0, Math.min(8, stash.heldSlot())));
        player.setGameMode(stash.gameMode());
        player.setAllowFlight(stash.allowFlight());
        if (stash.allowFlight() && stash.flying()) {
            player.setFlying(true);
        }
    }

    public void giveModHotbar(Player player) {
        var inv = player.getInventory();
        boolean vanished = VanishManager.isVanished(player);

        inv.setItem(0, makeTool(Material.COMPASS, true, "patrol",
                "§b⌖ Random Player Patrol",
                List.of("§7Right-click: §fTeleport to next player",
                        "§7Shift+Right-click: §eOpen Teleport Menu")));
        inv.setItem(1, makeTool(Material.BOOK, false, "inspect",
                "§e🔍 Inspect Player & Block History",
                List.of("§7Right-click player: §fOpen Staff /profile",
                        "§7Click block/chest: §bView block audit history",
                        "§7Right-click air: §eInspect nearest player")));
        inv.setItem(2, makeTool(Material.CHEST, false, "invsee",
                "§6📦 Inspect Inventory / EnderChest",
                List.of("§7Right-click player: §fOpen Inventory",
                        "§7Shift+Right-click player: §dOpen EnderChest")));
        inv.setItem(3, makeTool(Material.PACKED_ICE, true, "freeze",
                "§b❄ Freeze / Unfreeze Player",
                List.of("§7Right-click player: §fToggle Freeze")));
        inv.setItem(4, makeTool(Material.IRON_AXE, false, "punish",
                "§c⚔ Punish Player",
                List.of("§7Right-click player: §fOpen /punishmenu for target",
                        "§7Right-click air: §eOpen /punishmenu")));
        inv.setItem(5, makeTool(Material.PAPER, false, "tickets",
                "§a🎫 Staff Ticket Queue",
                List.of("§7Right-click: §fOpen /tickets Queue")));
        inv.setItem(6, makeTool(vanished ? Material.LIME_DYE : Material.GRAY_DYE, false, "vanish",
                vanished ? "§a👁 Mod Vanish: ON" : "§7👁 Mod Vanish: OFF",
                List.of("§7Right-click: §fToggle vanish visibility")));
        inv.setItem(7, makeTool(Material.ENDER_EYE, false, "comms",
                "§9💬 Staff Chat & SocialSpy",
                List.of("§7Right-click: §fToggle Staff Chat (/sc)",
                        "§7Shift+Right-click: §dToggle SocialSpy")));
        inv.setItem(8, makeTool(Material.BARRIER, false, "exit",
                "§c✖ Exit /mod Mode",
                List.of("§7Right-click: §fExit & restore your inventory")));
    }

    private ItemStack makeTool(Material mat, boolean glow, String toolId, String title, List<String> lore) {
        ItemStack item = glow
                ? GuiItemFactory.createGlowingItem(mat, title, lore)
                : GuiItemFactory.createItem(mat, title, lore);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(toolKey, PersistentDataType.STRING, toolId);
            item.setItemMeta(meta);
        }
        return item;
    }

    public String readToolId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return "";
        String val = item.getItemMeta().getPersistentDataContainer().get(toolKey, PersistentDataType.STRING);
        return val == null ? "" : val;
    }

    public boolean isModTool(ItemStack item) {
        return !readToolId(item).isEmpty();
    }

    public void toggleFreeze(CommandSender actor, Player target) {
        if (target == null) return;
        if (groupManager.isStaff(target) || groupManager.isServerOwner(target)) {
            actor.sendMessage("§cYou cannot freeze a staff member.");
            return;
        }
        if (FROZEN_PLAYERS.contains(target.getUniqueId())) {
            FROZEN_PLAYERS.remove(target.getUniqueId());
            target.sendMessage("§aYou have been unfrozen by staff.");
            actor.sendMessage("§aUnfroze §f" + target.getName() + "§a.");
            VerboseLogger.log("MOD", actor.getName() + " unfroze " + target.getName());
        } else {
            FROZEN_PLAYERS.add(target.getUniqueId());
            target.sendMessage("§c§l❄ YOU HAVE BEEN FROZEN BY STAFF!");
            target.sendMessage("§7Do not log out. Use chat, §f/r§7, or §f/helpop §7to respond.");
            actor.sendMessage("§bFroze §f" + target.getName() + "§b.");
            VerboseLogger.log("MOD", actor.getName() + " froze " + target.getName());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player mod = event.getPlayer();
        if (!isInModMode(mod)) return;
        if (!(event.getRightClicked() instanceof Player target) || target.hasMetadata("NPC")) return;

        String tool = readToolId(mod.getInventory().getItemInMainHand());
        if (tool.isEmpty()) return;

        event.setCancelled(true);
        long now = System.currentTimeMillis();
        long prev = lastInteractAt.getOrDefault(mod.getUniqueId(), 0L);
        if (now - prev < 200L) return;
        lastInteractAt.put(mod.getUniqueId(), now);

        switch (tool) {
            case "inspect" -> {
                if (profileMenu != null) {
                    MenuNavigation.reset(mod);
                    profileMenu.openProfile(mod, target);
                }
            }
            case "invsee" -> {
                if (mod.isSneaking()) {
                    mod.openInventory(target.getEnderChest());
                } else {
                    mod.openInventory(target.getInventory());
                }
            }
            case "freeze" -> toggleFreeze(mod, target);
            case "punish" -> {
                if (punishMenu != null) {
                    MenuNavigation.reset(mod);
                    punishMenu.openActionMenuExternal(mod, target.getName());
                }
            }
            default -> { }
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        if (isFrozen(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (!isInModMode(player)) return;

        String tool = readToolId(event.getItem());
        if (tool.isEmpty()) return;

        event.setCancelled(true);
        Action action = event.getAction();
        boolean isBlockClick = (action == Action.LEFT_CLICK_BLOCK || action == Action.RIGHT_CLICK_BLOCK) && event.getClickedBlock() != null;
        if ("inspect".equals(tool) && isBlockClick && blockAuditManager != null) {
            long now = System.currentTimeMillis();
            long prev = lastInteractAt.getOrDefault(player.getUniqueId(), 0L);
            if (now - prev >= 200L) {
                lastInteractAt.put(player.getUniqueId(), now);
                blockAuditManager.inspectBlock(player, event.getClickedBlock().getLocation());
            }
            return;
        }
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        long now = System.currentTimeMillis();
        long prev = lastInteractAt.getOrDefault(player.getUniqueId(), 0L);
        if (now - prev < 200L) return;
        lastInteractAt.put(player.getUniqueId(), now);

        switch (tool) {
            case "patrol" -> {
                if (player.isSneaking() && tpCommand != null) {
                    MenuNavigation.reset(player);
                    tpCommand.openMenu(player);
                    return;
                }
                List<Player> candidates = new ArrayList<>();
                for (Player on : Bukkit.getOnlinePlayers()) {
                    if (!on.equals(player) && !groupManager.isStaff(on)) candidates.add(on);
                }
                if (candidates.isEmpty()) {
                    player.sendMessage("§7No non-staff players online to patrol.");
                    if (tpCommand != null) {
                        MenuNavigation.reset(player);
                        tpCommand.openMenu(player);
                    }
                    return;
                }
                int idx = patrolIndex.getOrDefault(player.getUniqueId(), 0) % candidates.size();
                Player target = candidates.get(idx);
                patrolIndex.put(player.getUniqueId(), (idx + 1) % candidates.size());
                player.teleport(target.getLocation());
                player.sendMessage("§b[Patrol] §7Teleported to §f" + target.getName()
                        + " §8(§7" + groupManager.getRealGroup(target) + " §8| §f" + target.getPing() + "ms §8| §f"
                        + target.getWorld().getName() + "§8)");
            }
            case "inspect" -> {
                Player nearest = null;
                double best = 25.0;
                for (Player on : player.getWorld().getPlayers()) {
                    if (on.equals(player) || VanishManager.isVanished(on)) continue;
                    double d = on.getLocation().distanceSquared(player.getLocation());
                    if (d < best) { best = d; nearest = on; }
                }
                if (nearest != null && profileMenu != null) {
                    MenuNavigation.reset(player);
                    profileMenu.openProfile(player, nearest);
                } else if (tpCommand != null) {
                    MenuNavigation.reset(player);
                    tpCommand.openMenu(player);
                }
            }
            case "punish" -> {
                if (punishMenu != null) {
                    MenuNavigation.reset(player);
                    punishMenu.openPlayerMenu(player);
                }
            }
            case "tickets" -> {
                if (ticketManager != null) {
                    MenuNavigation.reset(player);
                    ticketManager.openQueue(player, false, 0);
                }
            }
            case "vanish" -> {
                boolean next = !VanishManager.isVanished(player);
                VanishManager.setModVanished(player, next);
                player.setAllowFlight(true);
                giveModHotbar(player);
                player.sendMessage(next ? "§a👁 Mod Vanish is now §lON§a." : "§e👁 Mod Vanish is now §cOFF§e.");
            }
            case "comms" -> {
                if (player.isSneaking()) player.performCommand("socialspy");
                else player.performCommand("sc");
            }
            case "exit" -> exitModMode(player);
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (!isFrozen(p.getUniqueId())) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
            Location locked = from.clone();
            locked.setYaw(to.getYaw());
            locked.setPitch(to.getPitch());
            event.setTo(locked);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (!isFrozen(p.getUniqueId())) return;
        if (!isAllowedFrozenCommand(event.getMessage())) {
            event.setCancelled(true);
            p.sendMessage("§cYou cannot run commands while frozen (use chat, /r, or /helpop).");
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && (isInModMode(p) || isFrozen(p.getUniqueId()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p && (isInModMode(p) || isFrozen(p.getUniqueId()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p && isInModMode(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && isInModMode(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onTarget(EntityTargetEvent event) {
        if (event.getTarget() instanceof Player p && isInModMode(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        Player p = event.getPlayer();
        if (isFrozen(p.getUniqueId()) || (isInModMode(p) && isModTool(event.getItemDrop().getItemStack()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        Player p = event.getPlayer();
        if (isFrozen(p.getUniqueId()) || (isInModMode(p) && isModTool(event.getItemInHand()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        Player p = event.getPlayer();
        if (isFrozen(p.getUniqueId()) || (isInModMode(p) && isHoldingModTool(p))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        Player p = event.getPlayer();
        if (isInModMode(p) && (isModTool(event.getMainHandItem()) || isModTool(event.getOffHandItem()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isFrozen(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (isInModMode(player) && event.getClickedInventory() == player.getInventory()) {
            if (isModTool(event.getCurrentItem()) || isModTool(event.getCursor())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoinRecover(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        if (ACTIVE_MOD.containsKey(uuid)) {
            exitModMode(player);
            return;
        }
        ModStash disk = loadStashFile(uuid);
        if (disk != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    restoreStash(player, disk);
                    deleteStashFile(uuid);
                    if (playerJoinListener != null) playerJoinListener.applyServerMode(player);
                    player.sendMessage("§eRestored your inventory from an interrupted /mod session.");
                }
            }, 2L);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (FROZEN_PLAYERS.remove(player.getUniqueId())) {
            Component alert = Component.text("⚠ " + player.getName() + " logged out while FROZEN! ", NamedTextColor.RED, TextDecoration.BOLD)
                    .append(Component.text("[Click to Punish]", NamedTextColor.YELLOW, TextDecoration.BOLD)
                            .clickEvent(ClickEvent.runCommand("/punishmenu"))
                            .hoverEvent(HoverEvent.showText(Component.text("Open /punishmenu for " + player.getName()))));
            for (Player staff : Bukkit.getOnlinePlayers()) {
                if (groupManager.isStaff(staff)) staff.sendMessage(alert);
            }
            DiscordBridge db = DiscordBridge.getInstance();
            if (db != null) {
                db.sendPunishment("FROZEN_QUIT", player.getName(), "System", "Player disconnected while frozen", 0L);
            }
        }
        if (isInModMode(player)) {
            exitModMode(player);
        }
    }

    private void saveStashFile(UUID uuid, ModStash state) {
        File file = new File(stashFolder, uuid + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("storage", Arrays.asList(state.storage()));
        yaml.set("armor", Arrays.asList(state.armor()));
        yaml.set("offhand", state.offHand());
        yaml.set("heldSlot", state.heldSlot());
        yaml.set("gameMode", state.gameMode().name());
        yaml.set("allowFlight", state.allowFlight());
        yaml.set("flying", state.flying());
        yaml.set("wasVanished", state.wasVanished());
        try {
            yaml.save(file);
        } catch (IOException ignored) { }
    }

    private ModStash loadStashFile(UUID uuid) {
        File file = new File(stashFolder, uuid + ".yml");
        if (!file.isFile()) return null;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        List<?> rawStorage = yaml.getList("storage", Collections.emptyList());
        List<?> rawArmor = yaml.getList("armor", Collections.emptyList());
        ItemStack[] storage = new ItemStack[36];
        for (int i = 0; i < Math.min(36, rawStorage.size()); i++) {
            if (rawStorage.get(i) instanceof ItemStack is) storage[i] = is;
        }
        ItemStack[] armor = new ItemStack[4];
        for (int i = 0; i < Math.min(4, rawArmor.size()); i++) {
            if (rawArmor.get(i) instanceof ItemStack is) armor[i] = is;
        }
        ItemStack offHand = yaml.getItemStack("offhand");
        int held = yaml.getInt("heldSlot", 0);
        GameMode gm = GameMode.SURVIVAL;
        try {
            gm = GameMode.valueOf(yaml.getString("gameMode", "SURVIVAL"));
        } catch (IllegalArgumentException ignored) { }
        return new ModStash(storage, armor, offHand, held, gm,
                yaml.getBoolean("allowFlight", false),
                yaml.getBoolean("flying", false),
                yaml.getBoolean("wasVanished", false));
    }

    private void deleteStashFile(UUID uuid) {
        File file = new File(stashFolder, uuid + ".yml");
        if (file.exists()) file.delete();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if ("freeze".equalsIgnoreCase(command.getName()) && args.length == 1 && hasFreezePermission(sender)) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(p.getName());
            }
            return out;
        }
        if (args.length == 1 && hasModPermission(sender)) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("on", "off")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private record ModStash(ItemStack[] storage, ItemStack[] armor, ItemStack offHand,
                            int heldSlot, GameMode gameMode, boolean allowFlight, boolean flying,
                            boolean wasVanished) {}
}
