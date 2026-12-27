package com.krumpy1337.badapple.Local.NPC;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Commands.SpawnCommand;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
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
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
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
 * Manages /worldsetup world-builder mode (Admin, Architect & Developer) with crash-safe inventory stashing and hotbar tools.
 */
public final class SetupModeManager implements CommandExecutor, Listener, TabCompleter {
    private static final Map<UUID, StashedState> ACTIVE_SETUP = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final NamespacedKey toolKey;
    private final File stashFolder;
    private final Map<UUID, NpcDefinition.NpcRole> wandRoles = new ConcurrentHashMap<>();
    private final Map<UUID, String> selectedNpcs = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> cycleIndex = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastInteractAt = new ConcurrentHashMap<>();

    private PlayerJoinListener playerJoinListener;
    private NpcManager npcManager;
    private NpcStudioCommand npcStudio;
    private RegionProtectionManager regionManager;
    private com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager collectiblesManager;
    private com.krumpy1337.badapple.Local.Commands.StudioModeManager studioModeManager;
    private com.krumpy1337.badapple.Local.Commands.ModModeManager modModeManager;
    private com.krumpy1337.badapple.Local.Minigames.MinigameManager minigameManager;

    public SetupModeManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.toolKey = new NamespacedKey(plugin, "badapple_setup_tool");
        this.stashFolder = new File(plugin.getDataFolder(), "setup-stash");
        if (!stashFolder.exists()) stashFolder.mkdirs();
    }

    public void setCollectiblesManager(com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager collectiblesManager) {
        this.collectiblesManager = collectiblesManager;
    }

    public void setHooks(PlayerJoinListener playerJoinListener, NpcManager npcManager, NpcStudioCommand npcStudio) {
        this.playerJoinListener = playerJoinListener;
        this.npcManager = npcManager;
        this.npcStudio = npcStudio;
    }

    public void setRegionManager(RegionProtectionManager regionManager) {
        this.regionManager = regionManager;
    }

    public void setModePeers(com.krumpy1337.badapple.Local.Commands.StudioModeManager studioModeManager,
                             com.krumpy1337.badapple.Local.Commands.ModModeManager modModeManager,
                             com.krumpy1337.badapple.Local.Minigames.MinigameManager minigameManager) {
        this.studioModeManager = studioModeManager;
        this.modModeManager = modModeManager;
        this.minigameManager = minigameManager;
    }

    public static boolean isInSetup(Player player) {
        return player != null && ACTIVE_SETUP.containsKey(player.getUniqueId());
    }

    public static boolean isInAnySpecialMode(Player player) {
        return isInSetup(player)
                || com.krumpy1337.badapple.Local.Commands.StudioModeManager.isInStudio(player)
                || com.krumpy1337.badapple.Local.Commands.ModModeManager.isInModMode(player);
    }

    public static boolean requireSetupMode(Player player, String actionLabel) {
        if (isInSetup(player) || com.krumpy1337.badapple.Local.Commands.StudioModeManager.isInStudio(player)) return true;
        Component msg = Component.text("⚠ Enable /worldsetup or /studio mode first to " + actionLabel + ". ", NamedTextColor.RED)
                .append(Component.text("[Click to Enable /worldsetup]", NamedTextColor.AQUA, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/worldsetup on"))
                        .hoverEvent(HoverEvent.showText(Component.text("Stash inventory & equip Builder Hotbar", NamedTextColor.GRAY))));
        player.sendMessage(msg);
        return false;
    }

    public boolean hasPermission(CommandSender sender) {
        if (VanillaOpManager.isEffectiveOp(sender) || sender.hasPermission("badapple.worldsetup")) return true;
        return sender instanceof Player p && (groupManager.isServerOwner(p) || groupManager.isAdminOrHigher(p));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can toggle /worldsetup mode.");
            return true;
        }
        if (!hasPermission(player)) {
            player.sendMessage("§cAdmin, Architect, or Developer rank required to use /worldsetup.");
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("on".equals(sub) || "enable".equals(sub)) {
                if (isInSetup(player)) {
                    giveBuilderHotbar(player);
                    player.sendMessage("§aYou are already in §e/worldsetup §amode (hotbar refreshed).");
                } else {
                    enterSetup(player);
                }
                return true;
            }
            if ("off".equals(sub) || "disable".equals(sub) || "exit".equals(sub)) {
                if (!isInSetup(player)) {
                    player.sendMessage("§7You are not in /worldsetup mode.");
                } else {
                    exitSetup(player);
                }
                return true;
            }
        }

        if (isInSetup(player)) exitSetup(player);
        else enterSetup(player);
        return true;
    }

    public void enterSetup(Player player) {
        if (isInSetup(player)) return;
        if (minigameManager != null && minigameManager.isInMatch(player)) {
            player.sendMessage("§cLeave your current minigame (/minigame leave) before entering /worldsetup.");
            return;
        }
        if (com.krumpy1337.badapple.Local.Commands.StudioModeManager.isInStudio(player) && studioModeManager != null) {
            studioModeManager.exitStudio(player);
        }
        if (com.krumpy1337.badapple.Local.Commands.ModModeManager.isInModMode(player) && modModeManager != null) {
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
        ACTIVE_SETUP.put(uuid, stash);
        wandRoles.putIfAbsent(uuid, NpcDefinition.NpcRole.SHOPKEEPER);

        inv.clear();
        inv.setArmorContents(new ItemStack[4]);
        inv.setItemInOffHand(null);
        giveBuilderHotbar(player);
        inv.setHeldItemSlot(0);
        if (player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR) {
            player.setAllowFlight(true);
        }
        player.sendMessage("§a§lWORLD SETUP MODE ON §7— Your inventory is safely stashed. Use your hotbar tools or §e/npc§7.");
        VerboseLogger.log("NPC", player.getName() + " enabled /worldsetup mode");
    }

    public void exitSetup(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        StashedState stash = ACTIVE_SETUP.remove(uuid);
        if (stash == null) {
            stash = loadStashFile(uuid);
        }
        selectedNpcs.remove(uuid);
        wandRoles.remove(uuid);
        cycleIndex.remove(uuid);

        if (stash != null) {
            restoreStash(player, stash);
            deleteStashFile(uuid);
        }
        if (playerJoinListener != null) {
            playerJoinListener.applyServerMode(player);
        }
        player.sendMessage("§e§lWORLD SETUP MODE OFF §7— Your previous inventory has been restored.");
        VerboseLogger.log("NPC", player.getName() + " exited /worldsetup mode");
    }

    public void shutdownAll() {
        for (UUID uuid : new ArrayList<>(ACTIVE_SETUP.keySet())) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && p.isOnline()) {
                exitSetup(p);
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

    public void giveBuilderHotbar(Player player) {
        var inv = player.getInventory();
        NpcDefinition.NpcRole role = wandRoles.getOrDefault(player.getUniqueId(), NpcDefinition.NpcRole.SHOPKEEPER);

        inv.setItem(0, makeTool(Material.BLAZE_ROD, true, "place",
                "§a✦ Place NPC Wand §7(" + formatRole(role) + "§7)",
                List.of("§7Right-click block: §fSpawn & edit NPC here",
                        "§7Left-click: §eCycle default role",
                        "§8Role: " + role.name())));
        inv.setItem(1, makeTool(Material.BREEZE_ROD, true, "edit",
                "§b✎ Edit / Inspect NPC",
                List.of("§7Right-click an NPC: §fOpen Visual Editor",
                        "§7Shift+Right-click NPC: §cDelete NPC")));
        inv.setItem(2, makeTool(Material.AMETHYST_SHARD, true, "move",
                "§d✥ Move & Rotate NPC",
                List.of("§7Left-click NPC: §fSelect NPC",
                        "§7Right-click block: §fMove selected NPC here",
                        "§7Shift+Right-click: §eSnap NPC look direction")));
        inv.setItem(4, makeTool(Material.ENCHANTED_BOOK, false, "studio",
                "§e📖 NPC, Shop & Quest Studio",
                List.of("§7Right-click: §fOpen /npc Studio GUI")));
        inv.setItem(5, makeTool(Material.GOLDEN_AXE, true, "region_wand",
                "§d⚐ Region Protection Wand",
                List.of("§7Left-click block: §fSet Pos1",
                        "§7Right-click block: §fSet Pos2",
                        "§7Shift+Right-click: §eOpen /regions GUI")));
        inv.setItem(6, makeTool(Material.BEACON, false, "setspawn",
                "§b⚑ Set Server Spawn",
                List.of("§7Right-click: §fSet server spawn at your feet")));
        inv.setItem(7, makeTool(Material.SPYGLASS, false, "cycle",
                "§6⌖ Cycle Teleport to NPCs",
                List.of("§7Right-click: §fTeleport to next placed NPC")));
        inv.setItem(8, makeTool(Material.BARRIER, false, "exit",
                "§c✖ Exit /worldsetup Mode",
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

    public boolean isSetupTool(ItemStack item) {
        return !readToolId(item).isEmpty();
    }

    public void selectNpc(Player player, String npcId) {
        selectedNpcs.put(player.getUniqueId(), npcId);
        player.sendMessage("§dSelected NPC §f'" + npcId + "'§d. Right-click a block with Move tool to relocate.");
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        if (!isInSetup(player)) return;

        String tool = readToolId(event.getItem());
        if (tool.isEmpty()) return;

        event.setCancelled(true);
        long now = System.currentTimeMillis();
        long prev = lastInteractAt.getOrDefault(player.getUniqueId(), 0L);
        if (now - prev < 250L) return;
        lastInteractAt.put(player.getUniqueId(), now);

        Action action = event.getAction();
        boolean isRight = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean isLeft = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;

        switch (tool) {
            case "place" -> {
                if (isLeft) {
                    NpcDefinition.NpcRole[] roles = NpcDefinition.NpcRole.values();
                    NpcDefinition.NpcRole cur = wandRoles.getOrDefault(player.getUniqueId(), NpcDefinition.NpcRole.SHOPKEEPER);
                    NpcDefinition.NpcRole next = roles[(cur.ordinal() + 1) % roles.length];
                    wandRoles.put(player.getUniqueId(), next);
                    giveBuilderHotbar(player);
                    player.sendActionBar(Component.text("NPC Wand Role: ", NamedTextColor.GRAY)
                            .append(Component.text(next.name(), NamedTextColor.AQUA)));
                } else if (isRight && npcManager != null) {
                    Location spawnLoc;
                    if (action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
                        spawnLoc = event.getClickedBlock().getRelative(event.getBlockFace()).getLocation().add(0.5, 0.0, 0.5);
                        float yawToPlayer = computeFaceYaw(spawnLoc, player.getLocation());
                        spawnLoc.setYaw(yawToPlayer);
                        spawnLoc.setPitch(0f);
                    } else {
                        spawnLoc = player.getLocation().clone();
                    }
                    NpcDefinition.NpcRole role = wandRoles.getOrDefault(player.getUniqueId(), NpcDefinition.NpcRole.SHOPKEEPER);
                    NpcDefinition created = npcManager.createNpcAt(spawnLoc, role);
                    selectedNpcs.put(player.getUniqueId(), created.getId());
                    player.sendMessage("§aSpawned NPC §f'" + created.getId() + "' §7(" + role.name() + ")§a.");
                    if (npcStudio != null) npcStudio.openNpcEditor(player, created);
                }
            }
            case "move" -> {
                if (!isRight || npcManager == null) return;
                String selId = selectedNpcs.get(player.getUniqueId());
                if (selId == null || npcManager.getNpc(selId) == null) {
                    player.sendMessage("§cLeft-click an NPC with the Move tool first to select it.");
                    return;
                }
                NpcDefinition def = npcManager.getNpc(selId);
                if (player.isSneaking()) {
                    npcManager.rotateNpc(def, player.getLocation().getYaw(), player.getLocation().getPitch());
                    player.sendMessage("§dRotated NPC §f'" + def.getId() + "' §dto match your look direction.");
                } else if (action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
                    Location target = event.getClickedBlock().getRelative(event.getBlockFace()).getLocation().add(0.5, 0.0, 0.5);
                    target.setYaw(computeFaceYaw(target, player.getLocation()));
                    target.setPitch(0f);
                    npcManager.moveNpc(def, target);
                    player.sendMessage("§dMoved NPC §f'" + def.getId() + "' §dto clicked block.");
                }
            }
            case "studio" -> {
                if (isRight && npcStudio != null) npcStudio.openStudioHub(player);
            }
            case "region_wand" -> {
                if (regionManager == null) return;
                if (isRight && player.isSneaking()) {
                    regionManager.openRegionsGui(player);
                } else if (action == Action.LEFT_CLICK_BLOCK && event.getClickedBlock() != null) {
                    regionManager.setPos1(player, event.getClickedBlock().getLocation());
                } else if (action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
                    regionManager.setPos2(player, event.getClickedBlock().getLocation());
                } else if (isRight) {
                    regionManager.openRegionsGui(player);
                }
            }
            case "setspawn" -> {
                if (isRight) SpawnCommand.setSpawnLocation(plugin, player);
            }
            case "cycle" -> {
                if (!isRight || npcManager == null) return;
                List<NpcDefinition> inWorld = npcManager.getNpcsInWorld(player.getWorld().getName());
                if (inWorld.isEmpty()) {
                    player.sendMessage("§eNo NPCs placed in §f" + player.getWorld().getName() + "§e.");
                    return;
                }
                int idx = cycleIndex.getOrDefault(player.getUniqueId(), 0) % inWorld.size();
                NpcDefinition target = inWorld.get(idx);
                cycleIndex.put(player.getUniqueId(), (idx + 1) % inWorld.size());
                Location dest = new Location(player.getWorld(), target.getX(), target.getY(), target.getZ(), target.getYaw(), target.getPitch());
                player.teleport(dest);
                selectedNpcs.put(player.getUniqueId(), target.getId());
                player.sendMessage("§6Teleported to NPC §f'" + target.getId() + "' §7(" + (idx + 1) + "/" + inWorld.size() + ")§6.");
            }
            case "exit" -> {
                if (isRight) exitSetup(player);
            }
            default -> { }
        }
    }

    private static float computeFaceYaw(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static String formatRole(NpcDefinition.NpcRole role) {
        return switch (role) {
            case SHOPKEEPER -> "§aShopkeeper";
            case QUEST_STORY -> "§eStory/Quest";
            case TELEPORTER -> "§bTeleporter";
            case ACTION -> "§dAction";
        };
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (isInSetup(event.getPlayer()) && isSetupTool(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isInSetup(event.getPlayer()) && isSetupTool(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (isInSetup(event.getPlayer())
                && (isSetupTool(event.getMainHandItem()) || isSetupTool(event.getOffHandItem()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!isInSetup(player)) return;
        if (event.getClickedInventory() == player.getInventory()) {
            if (isSetupTool(event.getCurrentItem()) || isSetupTool(event.getCursor())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoinRecover(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        if (ACTIVE_SETUP.containsKey(uuid)) {
            exitSetup(player);
            return;
        }
        StashedState disk = loadStashFile(uuid);
        if (disk != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    restoreStash(player, disk);
                    deleteStashFile(uuid);
                    if (playerJoinListener != null) playerJoinListener.applyServerMode(player);
                    player.sendMessage("§eRestored your inventory from an interrupted /worldsetup session.");
                }
            }, 2L);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (isInSetup(player)) {
            exitSetup(player);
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
            for (String s : List.of("on", "off")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private record StashedState(ItemStack[] storage, ItemStack[] armor, ItemStack offHand,
                                int heldSlot, GameMode gameMode, boolean allowFlight, boolean flying) {}
}
