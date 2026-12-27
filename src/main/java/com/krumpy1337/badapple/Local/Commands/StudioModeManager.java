package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager;
import com.krumpy1337.badapple.Local.Economy.CrateManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Minigames.MinigameManager;
import com.krumpy1337.badapple.Local.Minigames.MinigameStudioCommand;
import com.krumpy1337.badapple.Local.NPC.NpcStudioCommand;
import com.krumpy1337.badapple.Local.NPC.RegionProtectionManager;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkMenuCommand;
import com.krumpy1337.badapple.Local.Studio.HologramManager;
import com.krumpy1337.badapple.Local.Studio.WorldEditManager;
import com.krumpy1337.badapple.Local.Worlds.WorldManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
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
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages /studio server-builder hotbar mode with crash-safe inventory stashing and quick access to every studio GUI.
 */
public final class StudioModeManager implements CommandExecutor, Listener, TabCompleter {
    private static final Map<UUID, StashedState> ACTIVE_STUDIO = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final NamespacedKey toolKey;
    private final File stashFolder;
    private final Map<UUID, Long> lastInteractAt = new ConcurrentHashMap<>();

    private SetupModeManager setupModeManager;
    private ModModeManager modModeManager;
    private PlayerJoinListener playerJoinListener;
    private CollectiblesManager collectiblesManager;
    private NpcStudioCommand npcStudio;
    private MinigameManager minigameManager;
    private MinigameStudioCommand minigameStudio;
    private KitManager kitManager;
    private RegionProtectionManager regionManager;
    private HudStudioCommand hudStudio;
    private ChatMenuCommand chatMenu;
    private TablistMenuCommand tablistMenu;
    private ServerBioCommand serverBio;
    private ChunkMenuCommand chunkMenu;
    private SetupCommand setupCommand;
    private AdminPortalCommand adminPortal;
    private WorldEditManager worldEditManager;
    private HologramManager hologramManager;
    private WorldManager worldManager;
    private CrateManager crateManager;

    public void setV26Studios(WorldEditManager worldEditManager, HologramManager hologramManager,
                              WorldManager worldManager, CrateManager crateManager) {
        this.worldEditManager = worldEditManager;
        this.hologramManager = hologramManager;
        this.worldManager = worldManager;
        this.crateManager = crateManager;
    }

    public StudioModeManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.toolKey = new NamespacedKey(plugin, "badapple_studio_tool");
        this.stashFolder = new File(plugin.getDataFolder(), "studio-stash");
        if (!stashFolder.exists()) stashFolder.mkdirs();
    }

    public void setStudios(SetupModeManager setupModeManager, ModModeManager modModeManager,
                           PlayerJoinListener playerJoinListener, CollectiblesManager collectiblesManager,
                           NpcStudioCommand npcStudio, MinigameManager minigameManager,
                           MinigameStudioCommand minigameStudio, KitManager kitManager,
                           RegionProtectionManager regionManager, HudStudioCommand hudStudio,
                           ChatMenuCommand chatMenu, TablistMenuCommand tablistMenu,
                           ServerBioCommand serverBio, ChunkMenuCommand chunkMenu,
                           SetupCommand setupCommand, AdminPortalCommand adminPortal) {
        this.setupModeManager = setupModeManager;
        this.modModeManager = modModeManager;
        this.playerJoinListener = playerJoinListener;
        this.collectiblesManager = collectiblesManager;
        this.npcStudio = npcStudio;
        this.minigameManager = minigameManager;
        this.minigameStudio = minigameStudio;
        this.kitManager = kitManager;
        this.regionManager = regionManager;
        this.hudStudio = hudStudio;
        this.chatMenu = chatMenu;
        this.tablistMenu = tablistMenu;
        this.serverBio = serverBio;
        this.chunkMenu = chunkMenu;
        this.setupCommand = setupCommand;
        this.adminPortal = adminPortal;
    }

    public static boolean isInStudio(Player player) {
        return player != null && ACTIVE_STUDIO.containsKey(player.getUniqueId());
    }

    public boolean hasPermission(CommandSender sender) {
        if (VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission("badapple.studio")
                || sender.hasPermission("badapple.admin")) {
            return true;
        }
        return sender instanceof Player p && (groupManager.isServerOwner(p) || groupManager.isAdminOrHigher(p));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can toggle /studio mode.");
            return true;
        }
        if (!hasPermission(player)) {
            player.sendMessage("§cBuilder, Admin, or Developer rank required to use /studio.");
            return true;
        }
        if (StaffTwoFactorManager.isLocked(player)) {
            player.sendMessage("§cVerify your 2FA PIN in chat first before using /studio.");
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("hub".equals(sub)) {
                MenuNavigation.reset(player);
                openStudioHubGui(player);
                return true;
            }
            if ("on".equals(sub) || "enable".equals(sub)) {
                if (isInStudio(player)) {
                    giveStudioHotbar(player);
                    player.sendMessage("§dYou are already in §e/studio §dmode (hotbar refreshed).");
                } else {
                    enterStudio(player);
                }
                return true;
            }
            if ("off".equals(sub) || "disable".equals(sub) || "exit".equals(sub)) {
                if (!isInStudio(player)) {
                    player.sendMessage("§7You are not in /studio mode.");
                } else {
                    exitStudio(player);
                }
                return true;
            }
        }

        if (isInStudio(player)) exitStudio(player);
        else enterStudio(player);
        return true;
    }

    public void enterStudio(Player player) {
        if (player == null || isInStudio(player)) return;
        if (minigameManager != null && minigameManager.isInMatch(player)) {
            player.sendMessage("§cLeave your current minigame (/minigame leave) before entering /studio.");
            return;
        }
        if (SetupModeManager.isInSetup(player) && setupModeManager != null) {
            setupModeManager.exitSetup(player);
        }
        if (ModModeManager.isInModMode(player) && modModeManager != null) {
            modModeManager.exitModMode(player);
        }
        if (collectiblesManager != null) {
            collectiblesManager.stripLobbyAppearance(player);
        }

        UUID uuid = player.getUniqueId();
        var inv = player.getInventory();
        StashedState stash = new StashedState(
                Arrays.copyOf(inv.getStorageContents(), inv.getStorageContents().length),
                Arrays.copyOf(inv.getArmorContents(), inv.getArmorContents().length),
                inv.getItemInOffHand(),
                inv.getHeldItemSlot(),
                player.getGameMode(),
                player.getAllowFlight(),
                player.isFlying()
        );
        saveStashFile(uuid, stash);
        ACTIVE_STUDIO.put(uuid, stash);

        inv.clear();
        inv.setArmorContents(new ItemStack[4]);
        inv.setItemInOffHand(null);
        giveStudioHotbar(player);
        inv.setHeldItemSlot(0);
        player.setGameMode(GameMode.CREATIVE);
        player.setAllowFlight(true);
        player.sendMessage("§d§lSTUDIO MODE ON §7— Your inventory is safely stashed. Use your hotbar to build & configure the server.");
        VerboseLogger.log("STUDIO", player.getName() + " entered /studio mode");
    }

    public void exitStudio(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        StashedState stash = ACTIVE_STUDIO.remove(uuid);
        if (stash == null) {
            stash = loadStashFile(uuid);
        }
        if (stash != null) {
            restoreStash(player, stash);
            deleteStashFile(uuid);
        }
        if (playerJoinListener != null) {
            playerJoinListener.applyServerMode(player);
        }
        player.sendMessage("§e§lSTUDIO MODE OFF §7— Your previous inventory has been restored.");
        VerboseLogger.log("STUDIO", player.getName() + " exited /studio mode");
    }

    public void shutdownAll() {
        for (UUID uuid : new ArrayList<>(ACTIVE_STUDIO.keySet())) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) {
                exitStudio(p);
            }
        }
    }

    private void restoreStash(Player player, StashedState stash) {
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

    public void giveStudioHotbar(Player player) {
        var inv = player.getInventory();
        inv.setItem(0, makeTool(Material.NETHER_STAR, true, "hub",
                "§d✦ Server Studio Hub",
                List.of("§7Right-click: §fOpen all 12 Server Studios")));
        inv.setItem(1, makeTool(Material.ENCHANTED_BOOK, false, "npc",
                "§e📖 NPC, Shop & Quest Studio",
                List.of("§7Right-click: §fOpen /npc Studio",
                        "§7Shift+Right-click: §eSwitch to NPC Placement Wands")));
        inv.setItem(2, makeTool(Material.IRON_SWORD, false, "minigame",
                "§c⚔ Minigame Arena Studio",
                List.of("§7Right-click: §fOpen /minigame Studio")));
        inv.setItem(3, makeTool(Material.GOLDEN_AXE, true, "regions",
                "§d⚐ Region & Spawn Wand",
                List.of("§7Left-click block: §fSet Pos1",
                        "§7Right-click block: §fSet Pos2",
                        "§7Right-click air / Shift+Right: §eOpen /regions GUI")));
        inv.setItem(4, makeTool(Material.CRAFTING_TABLE, false, "kits",
                "§6🧰 Visual Kit Studio",
                List.of("§7Right-click: §fOpen /kit studio")));
        inv.setItem(5, makeTool(Material.PAINTING, false, "hud",
                "§b🖥 HUD, Tablist & Chat",
                List.of("§7Right-click: §fHUD Studio",
                        "§7Shift+Right-click: §eTablist Studio",
                        "§7Left-click: §aChat Management")));
        inv.setItem(6, makeTool(Material.BEACON, false, "world",
                "§a⚑ Spawn & World Controls",
                List.of("§7Right-click: §fSpawn, Time, Weather & Chunks")));
        inv.setItem(7, makeTool(Material.COMPASS, false, "fleet",
                "§9☁ Fleet, MOTD & Admin Portal",
                List.of("§7Right-click: §fAdmin Portal (/admin)",
                        "§7Shift+Right-click: §eServer Fleet (/setup)",
                        "§7Left-click: §bServer Bio & MOTD")));
        inv.setItem(8, makeTool(Material.BARRIER, false, "exit",
                "§c✖ Exit /studio Mode",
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

    public boolean isStudioTool(ItemStack item) {
        return !readToolId(item).isEmpty();
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        if (!isInStudio(player)) return;

        String tool = readToolId(event.getItem());
        if (tool.isEmpty()) return;

        event.setCancelled(true);
        long now = System.currentTimeMillis();
        long prev = lastInteractAt.getOrDefault(player.getUniqueId(), 0L);
        if (now - prev < 200L) return;
        lastInteractAt.put(player.getUniqueId(), now);

        Action action = event.getAction();
        boolean isRight = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean isLeft = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;

        switch (tool) {
            case "hub" -> {
                if (isRight) {
                    MenuNavigation.reset(player);
                    openStudioHubGui(player);
                }
            }
            case "npc" -> {
                if (!isRight) return;
                if (player.isSneaking() && setupModeManager != null) {
                    exitStudio(player);
                    setupModeManager.enterSetup(player);
                } else if (npcStudio != null) {
                    MenuNavigation.reset(player);
                    npcStudio.openStudioHub(player);
                }
            }
            case "minigame" -> {
                if (isRight && minigameStudio != null) {
                    MenuNavigation.reset(player);
                    minigameStudio.openStudio(player);
                }
            }
            case "regions" -> {
                if (regionManager == null) return;
                if (isRight && player.isSneaking()) {
                    MenuNavigation.reset(player);
                    regionManager.openRegionsGui(player);
                } else if (action == Action.LEFT_CLICK_BLOCK && event.getClickedBlock() != null) {
                    regionManager.setPos1(player, event.getClickedBlock().getLocation());
                } else if (action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
                    regionManager.setPos2(player, event.getClickedBlock().getLocation());
                } else if (isRight) {
                    MenuNavigation.reset(player);
                    regionManager.openRegionsGui(player);
                }
            }
            case "kits" -> {
                if (isRight && kitManager != null) {
                    MenuNavigation.reset(player);
                    kitManager.openStudioList(player);
                }
            }
            case "hud" -> {
                if (isRight && player.isSneaking() && tablistMenu != null) {
                    MenuNavigation.reset(player);
                    tablistMenu.openMenu(player);
                } else if (isRight && hudStudio != null) {
                    MenuNavigation.reset(player);
                    hudStudio.openStudio(player);
                } else if (isLeft && chatMenu != null) {
                    MenuNavigation.reset(player);
                    chatMenu.openMenu(player);
                }
            }
            case "world" -> {
                if (isRight) {
                    MenuNavigation.reset(player);
                    openWorldControlsGui(player);
                }
            }
            case "fleet" -> {
                if (isRight && player.isSneaking() && setupCommand != null) {
                    MenuNavigation.reset(player);
                    setupCommand.openMainHub(player);
                } else if (isRight && adminPortal != null) {
                    MenuNavigation.reset(player);
                    adminPortal.openPortal(player);
                } else if (isLeft && serverBio != null) {
                    MenuNavigation.reset(player);
                    serverBio.openMenu(player);
                }
            }
            case "exit" -> {
                if (isRight) exitStudio(player);
            }
            default -> { }
        }
    }

    public void openStudioHubGui(Player player) {
        Inventory inv = Bukkit.createInventory(new StudioHubHolder(), 54, "§8BadApple Server Studio Hub");
        GuiItemFactory.fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.ENCHANTED_BOOK, "§eNPC, Shop & Quest Studio",
                List.of("§7Manage NPCs, shops & dialogue quests")));
        inv.setItem(11, GuiItemFactory.createItem(Material.BLAZE_ROD, "§aSwitch to /worldsetup Wands",
                List.of("§7Equip NPC placement, move & edit wands")));
        inv.setItem(12, GuiItemFactory.createItem(Material.IRON_SWORD, "§cMinigame Arena Studio",
                List.of("§7Build FFA, LMS, KOTH, Spleef & Parkour")));
        inv.setItem(13, GuiItemFactory.createItem(Material.CRAFTING_TABLE, "§6Visual Kit Studio",
                List.of("§7Drag-and-drop kit editor & cooldowns")));
        inv.setItem(14, GuiItemFactory.createItem(Material.GOLDEN_AXE, "§dRegion Protection (/regions)",
                List.of("§7Manage spawn & region protection flags")));
        inv.setItem(15, GuiItemFactory.createItem(Material.BEACON, "§aSpawn & World Controls",
                List.of("§7Set spawn, time, weather & chunk pre-gen")));

        inv.setItem(20, GuiItemFactory.createItem(Material.PAINTING, "§bScoreboard & BossBar HUD",
                List.of("§7Customize live HUD (/hud)")));
        inv.setItem(21, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§aChat Styling & Moderation",
                List.of("§7Format chat, slowmode & filters (/chatmenu)")));
        inv.setItem(22, GuiItemFactory.createItem(Material.NAME_TAG, "§eTablist Studio (/tablist)",
                List.of("§7Header, footer & custom tab names")));
        inv.setItem(23, GuiItemFactory.createItem(Material.OAK_SIGN, "§dServer Bio & MOTD (/serverbio)",
                List.of("§7MOTD lines & max player slots")));
        inv.setItem(24, GuiItemFactory.createItem(Material.FILLED_MAP, "§6Chunk Pre-Generator",
                List.of("§7Async world pre-generation (/chunkmenu)")));

        inv.setItem(30, GuiItemFactory.createItem(Material.COMPASS, "§9Server Fleet & Deploy (/setup)",
                List.of("§7Nodeyard cloud deploy, power & linking")));
        inv.setItem(31, GuiItemFactory.createItem(Material.WOODEN_AXE, "§dWorldEdit & Blueprints",
                List.of("§7TPS-safe //set, //cyl, //copy & .bablueprint")));
        inv.setItem(32, GuiItemFactory.createItem(Material.COMMAND_BLOCK, "§cAdmin Portal (/admin)",
                List.of("§7Server mode, OP lock, bridges & toggles")));
        inv.setItem(33, GuiItemFactory.createItem(Material.END_CRYSTAL, "§b3D Holograms & Leaderboards",
                List.of("§7TextDisplay holograms & Top-10 boards")));
        inv.setItem(34, GuiItemFactory.createItem(Material.GRASS_BLOCK, "§aMulti-World Manager (/worlds)",
                List.of("§7Void worlds, resource worlds & world TP")));
        inv.setItem(29, GuiItemFactory.createItem(Material.ENDER_CHEST, "§dReward Crates (/crates)",
                List.of("§7Virtual & physical lobby crate blocks")));

        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    public void openWorldControlsGui(Player player) {
        Inventory inv = Bukkit.createInventory(new WorldControlsHolder(), 27, "§8World & Environment Studio");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.BEACON, "§aSet Server Spawn Here",
                List.of("§7Saves spawn.world/coords to config.yml")));
        inv.setItem(11, GuiItemFactory.createItem(Material.ENDER_PEARL, "§bTeleport to Spawn",
                List.of("§7Test your configured server spawn")));
        inv.setItem(12, GuiItemFactory.createItem(Material.SUNFLOWER, "§eTime: Day (1000)",
                List.of("§7Set current world time to morning")));
        inv.setItem(13, GuiItemFactory.createItem(Material.CLOCK, "§6Time: Noon (6000)",
                List.of("§7Set current world time to midday")));
        inv.setItem(14, GuiItemFactory.createItem(Material.ENDER_EYE, "§9Time: Night (13000)",
                List.of("§7Set current world time to night")));
        inv.setItem(15, GuiItemFactory.createItem(Material.BUCKET, "§aWeather: Clear",
                List.of("§7Clear storm & thunder in this world")));
        inv.setItem(16, GuiItemFactory.createItem(Material.WATER_BUCKET, "§3Weather: Rain",
                List.of("§7Start rain in this world")));

        inv.setItem(20, GuiItemFactory.createItem(Material.FILLED_MAP, "§6Open Chunk Pre-Generator",
                List.of("§7Configure & run async chunk pre-gen")));
        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 22, player);
        else inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof StudioHubHolder) {
            event.setCancelled(true);
            if (event.getClickedInventory() != top) return;
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;
            if (MenuNavigation.handleBackClick(player, clicked)) return;
            Runnable backToHub = () -> openStudioHubGui(player);
            switch (event.getSlot()) {
                case 10 -> { if (npcStudio != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> npcStudio.openStudioHub(player)); }
                case 11 -> {
                    player.closeInventory();
                    if (setupModeManager != null) {
                        exitStudio(player);
                        setupModeManager.enterSetup(player);
                    }
                }
                case 12 -> { if (minigameStudio != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> minigameStudio.openStudio(player)); }
                case 13 -> { if (kitManager != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> kitManager.openStudioList(player)); }
                case 14 -> { if (regionManager != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> regionManager.openRegionsGui(player)); }
                case 15 -> MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> openWorldControlsGui(player));
                case 20 -> { if (hudStudio != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> hudStudio.openStudio(player)); }
                case 21 -> { if (chatMenu != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> chatMenu.openMenu(player)); }
                case 22 -> { if (tablistMenu != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> tablistMenu.openMenu(player)); }
                case 23 -> { if (serverBio != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> serverBio.openMenu(player)); }
                case 24 -> { if (chunkMenu != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> chunkMenu.openMenu(player)); }
                case 29 -> { if (crateManager != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> crateManager.openCratesGui(player)); }
                case 30 -> { if (setupCommand != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> setupCommand.openMainHub(player)); }
                case 31 -> { if (worldEditManager != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> worldEditManager.openBlueprintsGui(player)); }
                case 32 -> { if (adminPortal != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> adminPortal.openPortal(player)); }
                case 33 -> { if (hologramManager != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> hologramManager.openHoloStudio(player)); }
                case 34 -> { if (worldManager != null) MenuNavigation.navigate(player, "Studio Hub", backToHub, () -> worldManager.openWorldsGui(player)); }
                case 49 -> player.closeInventory();
                default -> { }
            }
            return;
        }
        if (holder instanceof WorldControlsHolder) {
            event.setCancelled(true);
            if (event.getClickedInventory() != top) return;
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;
            if (MenuNavigation.handleBackClick(player, clicked)) return;
            World w = player.getWorld();
            switch (event.getSlot()) {
                case 10 -> SpawnCommand.setSpawnLocation(plugin, player);
                case 11 -> {
                    player.teleport(SpawnCommand.getSpawnLocation(plugin, w));
                    player.sendMessage("§aTeleported to spawn.");
                }
                case 12 -> { w.setTime(1000L); player.sendMessage("§aSet time to Day."); }
                case 13 -> { w.setTime(6000L); player.sendMessage("§aSet time to Noon."); }
                case 14 -> { w.setTime(13000L); player.sendMessage("§aSet time to Night."); }
                case 15 -> { w.setStorm(false); w.setThundering(false); player.sendMessage("§aWeather cleared."); }
                case 16 -> { w.setStorm(true); w.setThundering(false); player.sendMessage("§aWeather set to Rain."); }
                case 20 -> {
                    if (chunkMenu != null) {
                        MenuNavigation.navigate(player, "World Controls", () -> openWorldControlsGui(player), () -> chunkMenu.openMenu(player));
                    }
                }
                case 22 -> player.closeInventory();
                default -> { }
            }
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (isInStudio(event.getPlayer()) && isStudioTool(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isInStudio(event.getPlayer()) && isStudioTool(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (isInStudio(event.getPlayer())
                && (isStudioTool(event.getMainHandItem()) || isStudioTool(event.getOffHandItem()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!isInStudio(player)) return;
        if (event.getClickedInventory() == player.getInventory()) {
            if (isStudioTool(event.getCurrentItem()) || isStudioTool(event.getCursor())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoinRecover(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        if (ACTIVE_STUDIO.containsKey(uuid)) {
            exitStudio(player);
            return;
        }
        StashedState disk = loadStashFile(uuid);
        if (disk != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    restoreStash(player, disk);
                    deleteStashFile(uuid);
                    if (playerJoinListener != null) playerJoinListener.applyServerMode(player);
                    player.sendMessage("§eRestored your inventory from an interrupted /studio session.");
                }
            }, 2L);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (isInStudio(player)) {
            exitStudio(player);
        }
    }

    private void saveStashFile(UUID uuid, StashedState state) {
        File file = new File(stashFolder, uuid + ".yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("storage", Arrays.asList(state.storage()));
        yaml.set("armor", Arrays.asList(state.armor()));
        yaml.set("offhand", state.offHand());
        yaml.set("heldSlot", state.heldSlot());
        yaml.set("gameMode", state.gameMode().name());
        yaml.set("allowFlight", state.allowFlight());
        yaml.set("flying", state.flying());
        try {
            yaml.save(file);
        } catch (IOException ignored) { }
    }

    private StashedState loadStashFile(UUID uuid) {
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
        return new StashedState(storage, armor, offHand, held, gm,
                yaml.getBoolean("allowFlight", false), yaml.getBoolean("flying", false));
    }

    private void deleteStashFile(UUID uuid) {
        File file = new File(stashFolder, uuid + ".yml");
        if (file.exists()) file.delete();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && hasPermission(sender)) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("on", "off", "hub")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private record StashedState(ItemStack[] storage, ItemStack[] armor, ItemStack offHand,
                                int heldSlot, GameMode gameMode, boolean allowFlight, boolean flying) {}

    private static final class StudioHubHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    private static final class WorldControlsHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }
}
