package com.krumpy1337.badapple.Local.Minigames;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.Commands.KitManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minigames Builder Studio (/minigame) and Player Arena Browser (/play).
 */
public final class MinigameStudioCommand implements CommandExecutor, TabCompleter, Listener {
    private static final Set<UUID> PENDING_CREATE = ConcurrentHashMap.newKeySet();

    private final BadApple plugin;
    private final MinigameManager manager;
    private final KitManager kitManager;
    private final NamespacedKey wandArenaKey;

    public MinigameStudioCommand(BadApple plugin, MinigameManager manager, KitManager kitManager) {
        this.plugin = plugin;
        this.manager = manager;
        this.kitManager = kitManager;
        this.wandArenaKey = new NamespacedKey(plugin, "mg_wand_arena");
    }

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING_CREATE.contains(player.getUniqueId());
    }

    private boolean isAdmin(CommandSender sender) {
        return VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission("badapple.minigame.admin")
                || sender.hasPermission("badapple.admin");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PENDING_CREATE.remove(event.getPlayer().getUniqueId());
    }

    @SuppressWarnings("deprecation")
    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player p = event.getPlayer();
        if (!PENDING_CREATE.remove(p.getUniqueId())) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(msg)) {
            Bukkit.getScheduler().runTask(plugin, () -> openStudio(p));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            MinigameArena arena = manager.createArena(msg, MinigameMode.FFA);
            if (arena == null) {
                p.sendMessage("§cCould not create arena '" + msg + "' (invalid or already exists).");
                openStudio(p);
            } else {
                p.sendMessage("§aCreated arena §f" + arena.getId() + "§a!");
                openArenaBuilder(p, arena.getId());
            }
        });
    }

    @EventHandler
    public void onWandInteract(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        ItemStack hand = event.getItem();
        if (hand == null || hand.getType() != Material.BLAZE_ROD || !hand.hasItemMeta()) return;
        String arenaId = hand.getItemMeta().getPersistentDataContainer().get(wandArenaKey, PersistentDataType.STRING);
        if (arenaId == null || !isAdmin(p) || event.getClickedBlock() == null) return;
        MinigameArena arena = manager.getArena(arenaId);
        if (arena == null) return;
        event.setCancelled(true);
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            arena.setPos1(event.getClickedBlock().getLocation());
            manager.save();
            p.sendMessage("§b[Minigame:" + arena.getId() + "] §aSet Pos1 to §f"
                    + event.getClickedBlock().getX() + ", " + event.getClickedBlock().getY() + ", " + event.getClickedBlock().getZ());
        } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            arena.setPos2(event.getClickedBlock().getLocation());
            manager.save();
            p.sendMessage("§b[Minigame:" + arena.getId() + "] §aSet Pos2 to §f"
                    + event.getClickedBlock().getX() + ", " + event.getClickedBlock().getY() + ", " + event.getClickedBlock().getZ());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use minigame commands.");
            return true;
        }
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("play".equals(cmd)) {
            if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.minigame.play")) {
                player.sendMessage("§cYou do not have permission to play minigames.");
                return true;
            }
            if (args.length >= 1) {
                manager.joinArena(player, args[0]);
                return true;
            }
            MenuNavigation.reset(player);
            openPlayMenu(player);
            return true;
        }

        if (args.length == 0) {
            MenuNavigation.reset(player);
            if (isAdmin(player)) openStudio(player);
            else openPlayMenu(player);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "leave" -> manager.leaveArena(player, true);
            case "join" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /minigame join <arena>");
                else manager.joinArena(player, args[1]);
            }
            case "studio" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                MenuNavigation.reset(player);
                openStudio(player);
            }
            case "create" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) { player.sendMessage("§cUsage: /minigame create <id> [FFA|LMS|KOTH|SPLEEF|PARKOUR]"); return true; }
                MinigameMode mode = MinigameMode.FFA;
                if (args.length >= 3) {
                    try { mode = MinigameMode.valueOf(args[2].toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException ignored) { }
                }
                MinigameArena created = manager.createArena(args[1], mode);
                if (created == null) player.sendMessage("§cArena already exists or invalid name.");
                else {
                    player.sendMessage("§aCreated arena §f" + created.getId() + " §7(" + created.getMode().name() + ").");
                    openArenaBuilder(player, created.getId());
                }
            }
            case "edit" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) player.sendMessage("§cUsage: /minigame edit <arena>");
                else openArenaBuilder(player, args[1]);
            }
            case "delete" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) player.sendMessage("§cUsage: /minigame delete <arena>");
                else player.sendMessage(manager.deleteArena(args[1]) ? "§aDeleted arena." : "§cArena not found.");
            }
            case "wand" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) player.sendMessage("§cUsage: /minigame wand <arena>");
                else giveWand(player, args[1]);
            }
            case "addspawn", "setlobby", "setspec", "setgoal" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) { player.sendMessage("§cUsage: /minigame " + sub + " <arena>"); return true; }
                MinigameArena a = manager.getArena(args[1]);
                if (a == null) { player.sendMessage("§cArena not found."); return true; }
                switch (sub) {
                    case "addspawn" -> {
                        a.getSpawnPoints().add(player.getLocation().clone());
                        if (a.getWorldName().isBlank()) a.setWorldName(player.getWorld().getName());
                        player.sendMessage("§aAdded spawn #" + a.getSpawnPoints().size() + " to §f" + a.getId());
                    }
                    case "setlobby" -> { a.setWaitingLobby(player.getLocation().clone()); player.sendMessage("§aSet waiting lobby."); }
                    case "setspec" -> { a.setSpectatorSpawn(player.getLocation().clone()); player.sendMessage("§aSet spectator spawn."); }
                    case "setgoal" -> { a.setGoalLocation(player.getLocation().clone()); player.sendMessage("§aSet goal/hill location."); }
                }
                manager.save();
            }
            case "forcestart" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) player.sendMessage("§cUsage: /minigame forcestart <arena>");
                else player.sendMessage(manager.forceStart(args[1]) ? "§aForce-started match." : "§cCannot start match.");
            }
            case "stop" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) player.sendMessage("§cUsage: /minigame stop <arena>");
                else player.sendMessage(manager.forceStop(args[1]) ? "§eStopped match." : "§cNo active match.");
            }
            case "snapshot" -> {
                if (!isAdmin(player)) { player.sendMessage("§cNo permission."); return true; }
                if (args.length < 2) player.sendMessage("§cUsage: /minigame snapshot <arena>");
                else player.sendMessage(manager.saveArenaSnapshot(args[1])
                        ? "§a✔ Saved .bablueprint snapshot for §f" + args[1] + "§a (auto-restores after matches)."
                        : "§cFailed: set arena Pos1 & Pos2 with /minigame wand first.");
            }
            default -> openPlayMenu(player);
        }
        return true;
    }

    private void giveWand(Player player, String arenaId) {
        MinigameArena a = manager.getArena(arenaId);
        if (a == null) { player.sendMessage("§cArena not found."); return; }
        ItemStack wand = GuiItemFactory.createItem(Material.BLAZE_ROD, "§bMinigame Bounds Wand (" + a.getId() + ")",
                List.of("§7Left-click block: Set Pos1", "§7Right-click block: Set Pos2"));
        ItemMeta meta = wand.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(wandArenaKey, PersistentDataType.STRING, a.getId());
            wand.setItemMeta(meta);
        }
        player.getInventory().addItem(wand);
        player.sendMessage("§aGiven bounds wand for §f" + a.getId() + "§a.");
    }

    public void openPlayMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new PlayHolder(), 54, "§8Play Minigames");
        GuiItemFactory.fillWithGlass(inv, Material.GRAY_STAINED_GLASS_PANE);
        int idx = 0;
        for (MinigameArena arena : manager.getArenas()) {
            if (!arena.isEnabled() || !arena.isReady()) continue;
            if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
            var match = manager.getMatch(arena.getId());
            int count = match != null ? match.participants.size() : 0;
            String state = match != null ? match.state.name() : "IDLE";
            Material mat = switch (arena.getMode()) {
                case FFA -> Material.IRON_SWORD;
                case LMS -> Material.SHIELD;
                case KOTH -> Material.BEACON;
                case SPLEEF -> Material.DIAMOND_SHOVEL;
                case PARKOUR -> Material.FEATHER;
            };
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], GuiItemFactory.createItem(mat, "§b" + arena.getId(),
                    List.of("§7Mode: §f" + arena.getMode().getDisplayName(),
                            "§7Players: §e" + count + "§7/§e" + arena.getMaxPlayers(),
                            "§7State: §f" + state,
                            "§7Reward: §e" + arena.getRewardCoins() + " Coins",
                            "§aClick to join!")));
        }
        String selfServer = ChatListener.resolveServerLabel(plugin);
        SqlStorage sql = manager.getSqlStorage();
        if (sql != null && sql.isEnabled()) {
            Gson gson = new Gson();
            long cutoff = System.currentTimeMillis() - 60_000L;
            for (var entry : sql.loadAllSettings().entrySet()) {
                if (!entry.getKey().startsWith("mg_catalog:")) continue;
                String remoteServer = entry.getKey().substring("mg_catalog:".length());
                if (remoteServer.equalsIgnoreCase(selfServer)) continue;
                try {
                    List<Map<String, Object>> rows = gson.fromJson(entry.getValue(), new TypeToken<List<Map<String, Object>>>() {}.getType());
                    if (rows == null) continue;
                    for (Map<String, Object> r : rows) {
                        if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
                        long upd = r.get("updatedAt") instanceof Number n ? n.longValue() : 0L;
                        if (upd < cutoff) continue;
                        String id = String.valueOf(r.get("id"));
                        String mode = String.valueOf(r.get("mode"));
                        String state = String.valueOf(r.get("state"));
                        int pCount = r.get("players") instanceof Number n ? n.intValue() : 0;
                        int maxP = r.get("maxPlayers") instanceof Number n ? n.intValue() : 16;
                        int reward = r.get("rewardCoins") instanceof Number n ? n.intValue() : 0;
                        inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], GuiItemFactory.createItem(
                                Material.ENDER_PEARL,
                                "§d[" + remoteServer + "] §b" + id,
                                List.of("§7Mode: §f" + mode,
                                        "§7Players: §e" + pCount + "§7/§e" + maxP,
                                        "§7State: §f" + state,
                                        "§7Reward: §e" + reward + " Coins",
                                        "§aClick to warp to §b" + remoteServer + " §a& join!")));
                    }
                } catch (Exception ignored) { }
            }
        }
        if (idx == 0) {
            inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Minigames Ready",
                    List.of("§7Admins can build arenas with §f/minigame")));
        }
        if (manager.isInMatch(player)) {
            inv.setItem(45, GuiItemFactory.createItem(Material.RED_BED, "§cLeave Current Match", List.of("§7Click to leave")));
        }
        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    public void openStudio(Player player) {
        Inventory inv = Bukkit.createInventory(new StudioHolder(), 54, "§8Minigame Studio");
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        int idx = 0;
        for (MinigameArena arena : manager.getArenas()) {
            if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], GuiItemFactory.createItem(
                    arena.isEnabled() ? Material.LIME_CONCRETE : Material.ORANGE_CONCRETE,
                    "§b" + arena.getId(),
                    List.of("§7Mode: §f" + arena.getMode().name(),
                            "§7Enabled: " + (arena.isEnabled() ? "§aON" : "§cOFF"),
                            "§7Ready: " + (arena.isReady() ? "§aYES" : "§cNO (needs spawns/goal)"),
                            "§7Spawns: §f" + arena.getSpawnPoints().size(),
                            "§eClick to open Arena Builder")));
        }
        inv.setItem(45, GuiItemFactory.createItem(Material.EMERALD, "§a+ Create New Arena",
                List.of("§7Prompts for an arena ID in chat")));
        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    public void openArenaBuilder(Player player, String arenaId) {
        MinigameArena a = manager.getArena(arenaId);
        if (a == null) { openStudio(player); return; }
        Inventory inv = Bukkit.createInventory(new BuilderHolder(a.getId()), 54, "§8Arena Builder: " + a.getId());
        GuiItemFactory.fillWithGlass(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(a.isEnabled() ? Material.LIME_DYE : Material.GRAY_DYE,
                "§eEnabled: " + (a.isEnabled() ? "§aON" : "§cOFF"), List.of("§7Click to toggle")));
        inv.setItem(11, GuiItemFactory.createItem(Material.COMPASS, "§bMode: §f" + a.getMode().name(),
                List.of("§7" + a.getMode().getDescription(), "§eClick to cycle mode")));
        inv.setItem(12, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§ePlayers: §f" + a.getMinPlayers() + " - " + a.getMaxPlayers(),
                List.of("§7Left-click: Min +1 (wraps)", "§7Right-click: Max +2 (wraps)")));
        inv.setItem(13, GuiItemFactory.createItem(Material.CLOCK, "§eDuration: §f" + a.getDurationSeconds() + "s",
                List.of("§7Click to cycle 60/120/180/300/600s")));
        inv.setItem(14, GuiItemFactory.createItem(Material.GOLD_INGOT, "§eReward: §f" + a.getRewardCoins() + " Coins",
                List.of("§7Click to cycle 0/25/50/100/250/500")));
        inv.setItem(15, GuiItemFactory.createItem(Material.CHEST, "§bKit: §f" + (a.getKitName().isBlank() ? "Built-in Default" : a.getKitName()),
                List.of("§7Click to cycle configured kits")));

        inv.setItem(28, GuiItemFactory.createItem(Material.OAK_DOOR, "§aSet Waiting Lobby",
                List.of("§7Set to your current position", a.getWaitingLobby() != null ? "§aConfigured" : "§eNot set")));
        inv.setItem(29, GuiItemFactory.createItem(Material.ENDER_EYE, "§aSet Spectator Spawn",
                List.of("§7Set to your current position", a.getSpectatorSpawn() != null ? "§aConfigured" : "§eNot set")));
        inv.setItem(30, GuiItemFactory.createItem(Material.BEACON, "§aAdd Spawn Point (§f" + a.getSpawnPoints().size() + "§a)",
                List.of("§7Left-click: Add your location", "§cRight-click: Clear all spawns")));
        inv.setItem(31, GuiItemFactory.createItem(Material.GOLD_BLOCK, "§aSet Hill / Finish Goal",
                List.of("§7Used by KOTH and PARKOUR", a.getGoalLocation() != null ? "§aConfigured" : "§eNot set")));
        inv.setItem(32, GuiItemFactory.createItem(Material.BLAZE_ROD, "§bGet Bounds Wand",
                List.of("§7Pos1: " + (a.getPos1() != null ? "§aSet" : "§eUnset"),
                        "§7Pos2: " + (a.getPos2() != null ? "§aSet" : "§eUnset"))));
        inv.setItem(33, GuiItemFactory.createItem(Material.MAP, "§dSave Blueprint Snapshot",
                List.of("§7Snapshots Pos1..Pos2 into .bablueprint",
                        "§7Auto-regenerates arena after each match")));

        inv.setItem(46, GuiItemFactory.createItem(Material.LIME_CONCRETE, "§aForce Start Match", List.of("§7Start waiting match now")));
        inv.setItem(47, GuiItemFactory.createItem(Material.ORANGE_CONCRETE, "§eStop Match", List.of("§7Stop active match")));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to Minigame Studio"));
        inv.setItem(52, GuiItemFactory.createItem(Material.TNT, "§cDelete Arena", List.of("§7Shift-click to delete")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (!(holder instanceof PlayHolder || holder instanceof StudioHolder || holder instanceof BuilderHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, item)) return;

        int slot = event.getSlot();
        if (holder instanceof PlayHolder) {
            if (slot == 49) { player.closeInventory(); return; }
            if (slot == 45 && manager.isInMatch(player)) { manager.leaveArena(player, true); player.closeInventory(); return; }
            @SuppressWarnings("deprecation")
            String name = ChatColor.stripColor(item.getItemMeta().getDisplayName());
            if (name != null && name.startsWith("[") && name.contains("] ")) {
                int end = name.indexOf("] ");
                String remoteServer = name.substring(1, end).trim();
                String arenaId = name.substring(end + 2).trim();
                player.closeInventory();
                SqlStorage sql = manager.getSqlStorage();
                if (sql != null && sql.isEnabled()) {
                    sql.setSetting("mg_join:" + player.getUniqueId(), remoteServer + ":" + arenaId);
                }
                connectToVelocityServer(player, remoteServer);
                return;
            }
            if (name != null && manager.getArena(name) != null) {
                player.closeInventory();
                manager.joinArena(player, name);
            }
            return;
        }

        if (holder instanceof StudioHolder) {
            if (slot == 49) { player.closeInventory(); return; }
            if (slot == 45) {
                PENDING_CREATE.add(player.getUniqueId());
                player.closeInventory();
                player.sendMessage("§eType the new arena ID in chat (or §ccancel§e):");
                return;
            }
            @SuppressWarnings("deprecation")
            String name = ChatColor.stripColor(item.getItemMeta().getDisplayName());
            if (name != null && manager.getArena(name) != null) {
                MenuNavigation.navigate(player, "Minigame Studio", () -> openStudio(player), () -> openArenaBuilder(player, name));
            }
            return;
        }

        BuilderHolder bh = (BuilderHolder) holder;
        MinigameArena a = manager.getArena(bh.arenaId);
        if (a == null) { openStudio(player); return; }
        switch (slot) {
            case 10 -> a.setEnabled(!a.isEnabled());
            case 11 -> a.setMode(a.getMode().next());
            case 12 -> {
                if (event.getClick().isRightClick()) {
                    int nextMax = a.getMaxPlayers() >= 24 ? Math.max(a.getMinPlayers(), 4) : a.getMaxPlayers() + 2;
                    a.setMaxPlayers(nextMax);
                } else {
                    int nextMin = a.getMinPlayers() >= Math.min(8, a.getMaxPlayers()) ? 1 : a.getMinPlayers() + 1;
                    a.setMinPlayers(nextMin);
                }
            }
            case 13 -> {
                int[] durs = {60, 120, 180, 300, 600};
                int next = durs[0];
                for (int i = 0; i < durs.length; i++) {
                    if (durs[i] == a.getDurationSeconds()) { next = durs[(i + 1) % durs.length]; break; }
                }
                a.setDurationSeconds(next);
            }
            case 14 -> {
                int[] coins = {0, 25, 50, 100, 250, 500};
                int next = coins[0];
                for (int i = 0; i < coins.length; i++) {
                    if (coins[i] == a.getRewardCoins()) { next = coins[(i + 1) % coins.length]; break; }
                }
                a.setRewardCoins(next);
            }
            case 15 -> {
                List<String> opts = new ArrayList<>();
                opts.add("");
                if (kitManager != null) opts.addAll(kitManager.getKitNames());
                int idx = opts.indexOf(a.getKitName());
                a.setKitName(opts.get((idx + 1) % opts.size()));
            }
            case 28 -> a.setWaitingLobby(player.getLocation().clone());
            case 29 -> a.setSpectatorSpawn(player.getLocation().clone());
            case 30 -> {
                if (event.getClick().isRightClick()) a.getSpawnPoints().clear();
                else {
                    a.getSpawnPoints().add(player.getLocation().clone());
                    if (a.getWorldName().isBlank()) a.setWorldName(player.getWorld().getName());
                }
            }
            case 31 -> a.setGoalLocation(player.getLocation().clone());
            case 32 -> { giveWand(player, a.getId()); return; }
            case 33 -> {
                player.sendMessage(manager.saveArenaSnapshot(a.getId())
                        ? "§a✔ Saved .bablueprint snapshot for §f" + a.getId() + "§a!"
                        : "§cSet Pos1 & Pos2 with the Bounds Wand first.");
                return;
            }
            case 46 -> { player.sendMessage(manager.forceStart(a.getId()) ? "§aForce-started." : "§cNeed waiting players."); return; }
            case 47 -> { player.sendMessage(manager.forceStop(a.getId()) ? "§eStopped match." : "§cNot running."); return; }
            case 49 -> { openStudio(player); return; }
            case 52 -> {
                if (event.isShiftClick()) {
                    manager.deleteArena(a.getId());
                    player.sendMessage("§cDeleted arena §f" + a.getId() + "§c.");
                    openStudio(player);
                }
                return;
            }
            default -> { return; }
        }
        manager.save();
        openArenaBuilder(player, a.getId());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("play".equals(cmd) && args.length == 1) {
            return manager.getArenas().stream().filter(MinigameArena::isEnabled).map(MinigameArena::getId).toList();
        }
        if ("minigame".equals(cmd) && args.length == 1) {
            return isAdmin(sender)
                    ? Arrays.asList("studio", "create", "edit", "delete", "wand", "addspawn", "setlobby", "setspec", "setgoal", "join", "leave", "forcestart", "stop")
                    : Arrays.asList("join", "leave");
        }
        if ("minigame".equals(cmd) && args.length == 2) {
            return manager.getArenas().stream().map(MinigameArena::getId).toList();
        }
        return Collections.emptyList();
    }

    private void connectToVelocityServer(Player player, String targetServer) {
        if (!plugin.isVelocityProxy()) {
            player.sendMessage("§cVelocity proxy integration is not enabled on this server.");
            return;
        }
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(baos)) {
            out.writeUTF("Connect");
            out.writeUTF(targetServer);
            player.sendPluginMessage(plugin, "BungeeCord", baos.toByteArray());
            player.sendMessage("§d[Minigames] §7Connecting to §b" + targetServer + "§7...");
        } catch (Exception e) {
            player.sendMessage("§cFailed to connect to " + targetServer + ": " + e.getMessage());
        }
    }

    private static final class PlayHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    private static final class StudioHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    private record BuilderHolder(String arenaId) implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }
}
