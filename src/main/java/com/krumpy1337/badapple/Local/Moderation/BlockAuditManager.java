package com.krumpy1337.badapple.Local.Moderation;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.Storage.SqlStorage.BlockAuditRecord;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Async block & container audit logger (/inspect) with TPS-safe batched /rollback and /restore.
 */
public final class BlockAuditManager implements CommandExecutor, TabCompleter, Listener {
    private static final int MAX_PENDING = 20_000;
    private static final int BATCH_SIZE = 500;
    private static final int ROLLBACK_BLOCKS_PER_TICK = 250;

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final ConcurrentLinkedQueue<BlockAuditRecord> queue = new ConcurrentLinkedQueue<>();
    private final Set<UUID> inspecting = ConcurrentHashMap.newKeySet();
    private BukkitTask flushTask;

    public BlockAuditManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            sqlStorage.initBlockAuditTable();
        }
    }

    public void start() {
        if (flushTask != null) flushTask.cancel();
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        flushTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::flushOnce, 40L, 40L);
    }

    public void shutdown() {
        if (flushTask != null) {
            flushTask.cancel();
            flushTask = null;
        }
        flushOnce();
        inspecting.clear();
    }

    public boolean isInspecting(Player player) {
        return player != null && inspecting.contains(player.getUniqueId());
    }

    public void flushOnce() {
        if (sqlStorage == null || !sqlStorage.isEnabled() || queue.isEmpty()) return;
        List<BlockAuditRecord> batch = new ArrayList<>(BATCH_SIZE);
        while (batch.size() < BATCH_SIZE) {
            BlockAuditRecord rec = queue.poll();
            if (rec == null) break;
            batch.add(rec);
        }
        if (!batch.isEmpty()) {
            sqlStorage.insertBlockAuditBatch(batch);
        }
    }

    private void enqueue(BlockAuditRecord rec) {
        if (sqlStorage == null || !sqlStorage.isEnabled() || queue.size() >= MAX_PENDING) return;
        queue.offer(rec);
    }

    public void inspectBlock(Player player, Location loc) {
        if (player == null || loc == null || loc.getWorld() == null) return;
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cBlock audit requires SQL storage (SQLite/Postgres) enabled.");
            return;
        }
        flushOnce();
        String w = loc.getWorld().getName();
        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<BlockAuditRecord> rows = sqlStorage.queryBlockAuditAt(w, x, y, z, 8);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                player.sendMessage("§b§l[Inspect] §7" + w + " (" + x + ", " + y + ", " + z + ")");
                if (rows.isEmpty()) {
                    player.sendMessage("§7No logged block or container history here.");
                    return;
                }
                long now = System.currentTimeMillis();
                for (BlockAuditRecord r : rows) {
                    String ago = formatAgo(now - r.createdAt());
                    String rbTag = r.rolledBack() ? " §8[§mRB§8]" : "";
                    String what = switch (r.action()) {
                        case "BREAK" -> "§cbroke §f" + r.oldType();
                        case "PLACE" -> "§aplaced §f" + r.newType();
                        case "BUCKET" -> "§9used bucket (§f" + r.newType() + "§9)";
                        case "EXPLODE" -> "§4exploded §f" + r.oldType();
                        case "CHEST_TAKE" -> "§etook §f" + r.detail();
                        case "CHEST_PUT" -> "§2stored §f" + r.detail();
                        default -> r.action() + " " + r.detail();
                    };
                    player.sendMessage("§8• §7" + ago + " — §f" + r.actorName() + " " + what + rbTag);
                }
            });
        });
    }

    private boolean hasPerm(CommandSender sender, String node) {
        return VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission(node)
                || sender.hasPermission("badapple.admin")
                || (sender instanceof Player p && (groupManager.isServerOwner(p) || groupManager.isStaff(p)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("inspect".equals(cmd)) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§cOnly players can toggle block inspector mode.");
                return true;
            }
            if (!hasPerm(player, "badapple.inspect")) {
                player.sendMessage("§cStaff permission required (badapple.inspect).");
                return true;
            }
            if (StaffTwoFactorManager.isLocked(player)) {
                player.sendMessage("§cVerify your 2FA PIN first.");
                return true;
            }
            if (inspecting.remove(player.getUniqueId())) {
                player.sendMessage("§eBlock Inspector: §cOFF");
            } else {
                inspecting.add(player.getUniqueId());
                player.sendMessage("§bBlock Inspector: §aON §7— Left or right click any block/chest to view history.");
            }
            return true;
        }

        boolean restore = "restore".equals(cmd);
        if (!hasPerm(sender, "badapple.rollback")) {
            sender.sendMessage("§cStaff permission required (badapple.rollback).");
            return true;
        }
        if (sender instanceof Player p && StaffTwoFactorManager.isLocked(p)) {
            p.sendMessage("§cVerify your 2FA PIN first.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cRun /" + cmd + " in-game at the target area.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("§cUsage: /" + cmd + " <player|*> <duration e.g. 15m|2h|1d> [radius]");
            return true;
        }
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cSQL storage is disabled; rollback unavailable.");
            return true;
        }
        String actor = args[0];
        long durationMs = parseDurationMs(args[1]);
        if (durationMs <= 0L) {
            player.sendMessage("§cInvalid duration '" + args[1] + "'. Examples: 30m, 2h, 1d");
            return true;
        }
        int radius = 20;
        if (args.length >= 3) {
            try {
                radius = Math.max(1, Math.min(100, Integer.parseInt(args[2])));
            } catch (NumberFormatException e) {
                player.sendMessage("§cInvalid radius: " + args[2]);
                return true;
            }
        }
        runRollback(player, actor, System.currentTimeMillis() - durationMs, radius, restore);
        return true;
    }

    private void runRollback(Player player, String actor, long sinceMs, int radius, boolean restoreMode) {
        Location center = player.getLocation();
        String worldName = center.getWorld().getName();
        int cx = center.getBlockX();
        int cy = center.getBlockY();
        int cz = center.getBlockZ();
        flushOnce();
        player.sendMessage("§b[" + (restoreMode ? "Restore" : "Rollback") + "] §7Querying changes for §f"
                + actor + " §7within §e" + radius + "m§7...");

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<BlockAuditRecord> rows = sqlStorage.queryAuditForRollback(
                    worldName, cx, cy, cz, radius, actor, sinceMs, restoreMode);
            if (rows.isEmpty()) {
                Bukkit.getScheduler().runTask(plugin, () ->
                        player.sendMessage("§7No matching changes found to " + (restoreMode ? "restore." : "roll back.")));
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> applyRollbackBatched(player, worldName, rows, restoreMode));
        });
    }

    private void applyRollbackBatched(Player initiator, String worldName, List<BlockAuditRecord> rows, boolean restoreMode) {
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            initiator.sendMessage("§cWorld '" + worldName + "' is not loaded.");
            return;
        }
        List<Long> appliedIds = new ArrayList<>(rows.size());
        final int[] index = {0};
        final int[] changed = {0};

        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int processed = 0;
            while (index[0] < rows.size() && processed < ROLLBACK_BLOCKS_PER_TICK) {
                BlockAuditRecord r = rows.get(index[0]++);
                processed++;
                String targetData = restoreMode ? r.newData() : r.oldData();
                String targetType = restoreMode ? r.newType() : r.oldType();
                if (targetType == null || targetType.isBlank()) continue;
                Block b = world.getBlockAt(r.x(), r.y(), r.z());
                try {
                    if (targetData != null && !targetData.isBlank()) {
                        BlockData bd = Bukkit.createBlockData(targetData);
                        b.setBlockData(bd, false);
                    } else {
                        Material mat = Material.matchMaterial(targetType);
                        if (mat != null) b.setType(mat, false);
                    }
                    appliedIds.add(r.id());
                    changed[0]++;
                } catch (Exception ignored) { }
            }
            if (index[0] >= rows.size()) {
                task.cancel();
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> sqlStorage.markAuditRolledBack(appliedIds, !restoreMode));
                if (initiator.isOnline()) {
                    initiator.sendMessage("§a✔ " + (restoreMode ? "Restored" : "Rolled back")
                            + " §f" + changed[0] + " §ablocks in §b" + worldName + "§a.");
                }
            }
        }, 1L, 1L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        inspecting.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInspectClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player p = event.getPlayer();
        if (!isInspecting(p) || event.getClickedBlock() == null) return;
        if (event.getAction() != Action.LEFT_CLICK_BLOCK && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        event.setCancelled(true);
        inspectBlock(p, event.getClickedBlock().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block b = event.getBlock();
        Player p = event.getPlayer();
        enqueue(new BlockAuditRecord(0, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                p.getUniqueId().toString(), p.getName(), "BREAK",
                b.getType().name(), b.getBlockData().getAsString(), "AIR", "minecraft:air",
                "", false, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block b = event.getBlockPlaced();
        Player p = event.getPlayer();
        var oldState = event.getBlockReplacedState();
        enqueue(new BlockAuditRecord(0, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                p.getUniqueId().toString(), p.getName(), "PLACE",
                oldState.getType().name(), oldState.getBlockData().getAsString(),
                b.getType().name(), b.getBlockData().getAsString(),
                "", false, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Block b = event.getBlock();
        Player p = event.getPlayer();
        String liquid = event.getBucket() == Material.LAVA_BUCKET ? "LAVA" : "WATER";
        enqueue(new BlockAuditRecord(0, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                p.getUniqueId().toString(), p.getName(), "BUCKET",
                b.getType().name(), b.getBlockData().getAsString(),
                liquid, "minecraft:" + liquid.toLowerCase(Locale.ROOT),
                event.getBucket().name(), false, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        Block b = event.getBlock();
        Player p = event.getPlayer();
        enqueue(new BlockAuditRecord(0, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                p.getUniqueId().toString(), p.getName(), "BUCKET",
                b.getType().name(), b.getBlockData().getAsString(),
                "AIR", "minecraft:air",
                event.getBucket().name(), false, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        String source = "#" + event.getEntityType().name().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        for (Block b : event.blockList()) {
            enqueue(new BlockAuditRecord(0, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                    "ENTITY", source, "EXPLODE",
                    b.getType().name(), b.getBlockData().getAsString(), "AIR", "minecraft:air",
                    "", false, now));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        long now = System.currentTimeMillis();
        for (Block b : event.blockList()) {
            enqueue(new BlockAuditRecord(0, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                    "BLOCK", "#explosion", "EXPLODE",
                    b.getType().name(), b.getBlockData().getAsString(), "AIR", "minecraft:air",
                    "", false, now));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onContainerClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p)) return;
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (!(holder instanceof Container container)) return;
        Location loc = container.getLocation();
        if (loc.getWorld() == null) return;

        boolean topClick = event.getClickedInventory() == event.getView().getTopInventory();
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        String action = null;
        ItemStack item = null;
        if (topClick && current != null && current.getType() != Material.AIR) {
            action = "CHEST_TAKE";
            item = current;
        } else if (topClick && cursor != null && cursor.getType() != Material.AIR) {
            action = "CHEST_PUT";
            item = cursor;
        } else if (!topClick && event.isShiftClick() && current != null && current.getType() != Material.AIR) {
            action = "CHEST_PUT";
            item = current;
        }
        if (action == null || item == null) return;
        enqueue(new BlockAuditRecord(0, loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(),
                p.getUniqueId().toString(), p.getName(), action,
                container.getType().name(), "", "", "",
                item.getAmount() + "x " + item.getType().name(), false, System.currentTimeMillis()));
    }

    public static long parseDurationMs(String raw) {
        if (raw == null || raw.isBlank()) return -1L;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        char unit = s.charAt(s.length() - 1);
        long mult = switch (unit) {
            case 's' -> 1_000L;
            case 'm' -> 60_000L;
            case 'h' -> 3_600_000L;
            case 'd' -> 86_400_000L;
            default -> -1L;
        };
        if (mult < 0L) return -1L;
        try {
            long val = Long.parseLong(s.substring(0, s.length() - 1));
            return val > 0 ? val * mult : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    public static String formatAgo(long deltaMs) {
        long sec = Math.max(0L, deltaMs / 1000L);
        if (sec < 60) return sec + "s ago";
        long min = sec / 60;
        if (min < 60) return min + "m ago";
        long hr = min / 60;
        if (hr < 48) return hr + "h ago";
        return (hr / 24) + "d ago";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("rollback".equals(cmd) || "restore".equals(cmd)) {
            if (args.length == 1) return null;
            if (args.length == 2) return List.of("15m", "1h", "6h", "1d", "7d");
            if (args.length == 3) return List.of("10", "20", "40", "75");
        }
        return Collections.emptyList();
    }
}
