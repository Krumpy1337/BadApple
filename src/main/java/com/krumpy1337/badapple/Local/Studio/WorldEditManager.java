package com.krumpy1337.badapple.Local.Studio;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Minigames.MinigameArena;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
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
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Native TPS-safe WorldEdit engine (//wand, //set, //replace, //walls, //cyl, //sphere, //copy, //paste, //undo, //redo)
 * and compressed .bablueprint schematics + Minigame arena auto-regeneration.
 */
public final class WorldEditManager implements CommandExecutor, TabCompleter, Listener {
    private static final int BLOCKS_PER_TICK = 4000;
    private static final int MAX_UNDO = 15;

    public record BlockChange(int x, int y, int z, String oldData, String newData) {}

    public record Clipboard(int width, int height, int length, String[] palette, int[] indices) {}

    private record Selection(Location pos1, Location pos2) {
        boolean ready() {
            return pos1 != null && pos2 != null && pos1.getWorld() != null
                    && pos1.getWorld().equals(pos2.getWorld());
        }

        int minX() { return Math.min(pos1.getBlockX(), pos2.getBlockX()); }
        int minY() { return Math.min(pos1.getBlockY(), pos2.getBlockY()); }
        int minZ() { return Math.min(pos1.getBlockZ(), pos2.getBlockZ()); }
        int maxX() { return Math.max(pos1.getBlockX(), pos2.getBlockX()); }
        int maxY() { return Math.max(pos1.getBlockY(), pos2.getBlockY()); }
        int maxZ() { return Math.max(pos1.getBlockZ(), pos2.getBlockZ()); }
        long volume() {
            if (!ready()) return 0L;
            return (long) (maxX() - minX() + 1) * (maxY() - minY() + 1) * (maxZ() - minZ() + 1);
        }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final NamespacedKey wandKey;
    private final File blueprintsDir;
    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();
    private final Map<UUID, Clipboard> clipboards = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<List<BlockChange>>> undoStacks = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<List<BlockChange>>> redoStacks = new ConcurrentHashMap<>();

    public WorldEditManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.wandKey = new NamespacedKey(plugin, "badapple_we_wand");
        this.blueprintsDir = new File(plugin.getDataFolder(), "blueprints");
        if (!blueprintsDir.exists()) blueprintsDir.mkdirs();
    }

    private boolean isExternalWorldEditPresent() {
        var pm = Bukkit.getPluginManager();
        return pm.getPlugin("WorldEdit") != null || pm.getPlugin("FastAsyncWorldEdit") != null;
    }

    public boolean hasPermission(CommandSender sender) {
        return VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission("badapple.worldedit")
                || sender.hasPermission("badapple.studio")
                || sender.hasPermission("badapple.admin")
                || (sender instanceof Player p && (groupManager.isServerOwner(p) || groupManager.isAdminOrHigher(p)));
    }

    private int maxBlocks() {
        return Math.max(1000, plugin.getConfig().getInt("worldedit.max-blocks", 200_000));
    }

    public void giveWand(Player player) {
        ItemStack wand = GuiItemFactory.createGlowingItem(Material.WOODEN_AXE, "§d✦ BadApple WorldEdit Wand",
                List.of("§7Left-click block: §fSet Pos1",
                        "§7Right-click block: §fSet Pos2",
                        "§7Commands: §e//set //replace //walls //cyl //sphere",
                        "§7Blueprints: §e//copy //paste //rotate //schem"));
        ItemMeta meta = wand.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(wandKey, PersistentDataType.BYTE, (byte) 1);
            wand.setItemMeta(meta);
        }
        player.getInventory().addItem(wand);
        player.sendMessage("§d✔ Given §fWorldEdit Wand§d (Left=Pos1, Right=Pos2).");
    }

    public void setPos1(Player player, Location loc) {
        Selection prev = selections.get(player.getUniqueId());
        Selection next = new Selection(loc.clone(), prev != null ? prev.pos2() : null);
        selections.put(player.getUniqueId(), next);
        player.sendMessage("§d[WE] §fPos1 §7set to §e" + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ()
                + (next.ready() ? " §8(§b" + next.volume() + " blocks§8)" : ""));
    }

    public void setPos2(Player player, Location loc) {
        Selection prev = selections.get(player.getUniqueId());
        Selection next = new Selection(prev != null ? prev.pos1() : null, loc.clone());
        selections.put(player.getUniqueId(), next);
        player.sendMessage("§d[WE] §fPos2 §7set to §e" + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ()
                + (next.ready() ? " §8(§b" + next.volume() + " blocks§8)" : ""));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID u = event.getPlayer().getUniqueId();
        selections.remove(u);
        clipboards.remove(u);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onWandInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.WOODEN_AXE || !item.hasItemMeta()) return;
        if (!item.getItemMeta().getPersistentDataContainer().has(wandKey, PersistentDataType.BYTE)) return;
        Player p = event.getPlayer();
        if (!hasPermission(p) || event.getClickedBlock() == null) return;
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            event.setCancelled(true);
            setPos1(p, event.getClickedBlock().getLocation());
        } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            event.setCancelled(true);
            setPos2(p, event.getClickedBlock().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDoubleSlash(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        if (!raw.startsWith("//") || isExternalWorldEditPresent()) return;
        String[] parts = raw.substring(2).trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return;
        String cmd = parts[0].toLowerCase(Locale.ROOT);
        if (!isSupportedCommand(cmd)) return;

        event.setCancelled(true);
        Player p = event.getPlayer();
        if (!hasPermission(p)) {
            p.sendMessage("§cBuilder or Admin permission required (badapple.worldedit).");
            return;
        }
        if (StaffTwoFactorManager.isLocked(p)) {
            p.sendMessage("§cVerify your 2FA PIN first.");
            return;
        }
        String[] args = Arrays.copyOfRange(parts, 1, parts.length);
        handleWeCommand(p, cmd, args);
    }

    private static boolean isSupportedCommand(String cmd) {
        return switch (cmd) {
            case "wand", "pos1", "pos2", "size", "set", "replace", "walls", "cyl", "hcyl",
                 "sphere", "hsphere", "copy", "paste", "rotate", "undo", "redo", "schem", "blueprint" -> true;
            default -> false;
        };
    }

    private void handleWeCommand(Player p, String cmd, String[] args) {
        switch (cmd) {
            case "wand" -> giveWand(p);
            case "pos1" -> setPos1(p, p.getLocation());
            case "pos2" -> setPos2(p, p.getLocation());
            case "size" -> {
                Selection sel = selections.get(p.getUniqueId());
                if (sel == null || !sel.ready()) p.sendMessage("§cSelect Pos1 and Pos2 first.");
                else p.sendMessage("§d[WE] §7Selection volume: §f" + sel.volume() + " blocks.");
            }
            case "set" -> {
                if (args.length < 1) { p.sendMessage("§cUsage: //set <material>"); return; }
                runSet(p, args[0], false);
            }
            case "walls" -> {
                if (args.length < 1) { p.sendMessage("§cUsage: //walls <material>"); return; }
                runSet(p, args[0], true);
            }
            case "replace" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: //replace <from> <to>"); return; }
                runReplace(p, args[0], args[1]);
            }
            case "cyl", "hcyl" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: //" + cmd + " <material> <radius> [height]"); return; }
                runCylinder(p, args[0], args[1], args.length >= 3 ? args[2] : "1", "hcyl".equals(cmd));
            }
            case "sphere", "hsphere" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: //" + cmd + " <material> <radius>"); return; }
                runSphere(p, args[0], args[1], "hsphere".equals(cmd));
            }
            case "copy" -> runCopy(p);
            case "paste" -> runPaste(p);
            case "rotate" -> {
                if (args.length < 1) { p.sendMessage("§cUsage: //rotate <90|180|270>"); return; }
                runRotate(p, args[0]);
            }
            case "undo" -> runUndoRedo(p, true);
            case "redo" -> runUndoRedo(p, false);
            case "schem", "blueprint" -> handleSchem(p, args);
            default -> { }
        }
    }

    private void runSet(Player p, String matName, boolean wallsOnly) {
        Selection sel = selections.get(p.getUniqueId());
        if (sel == null || !sel.ready()) { p.sendMessage("§cSelect Pos1 and Pos2 first."); return; }
        if (sel.volume() > maxBlocks()) { p.sendMessage("§cSelection exceeds limit (" + maxBlocks() + " blocks)."); return; }
        Material mat = Material.matchMaterial(matName);
        if (mat == null || !mat.isBlock()) { p.sendMessage("§cInvalid block material: " + matName); return; }
        String dataStr = mat.createBlockData().getAsString();
        World w = sel.pos1().getWorld();
        int minX = sel.minX(), minY = sel.minY(), minZ = sel.minZ();
        int maxX = sel.maxX(), maxY = sel.maxY(), maxZ = sel.maxZ();

        List<BlockChange> changes = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (wallsOnly && x != minX && x != maxX && z != minZ && z != maxZ) continue;
                    Block b = w.getBlockAt(x, y, z);
                    changes.add(new BlockChange(x, y, z, b.getBlockData().getAsString(), dataStr));
                }
            }
        }
        applyChangesBatched(p, w, changes, true, (wallsOnly ? "Walls" : "Set") + " " + mat.name());
    }

    private void runReplace(Player p, String fromName, String toName) {
        Selection sel = selections.get(p.getUniqueId());
        if (sel == null || !sel.ready()) { p.sendMessage("§cSelect Pos1 and Pos2 first."); return; }
        if (sel.volume() > maxBlocks()) { p.sendMessage("§cSelection exceeds limit (" + maxBlocks() + ")."); return; }
        Material from = Material.matchMaterial(fromName);
        Material to = Material.matchMaterial(toName);
        if (from == null || to == null || !to.isBlock()) { p.sendMessage("§cInvalid material name."); return; }
        String toData = to.createBlockData().getAsString();
        World w = sel.pos1().getWorld();

        List<BlockChange> changes = new ArrayList<>();
        for (int x = sel.minX(); x <= sel.maxX(); x++) {
            for (int y = sel.minY(); y <= sel.maxY(); y++) {
                for (int z = sel.minZ(); z <= sel.maxZ(); z++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (b.getType() == from) {
                        changes.add(new BlockChange(x, y, z, b.getBlockData().getAsString(), toData));
                    }
                }
            }
        }
        applyChangesBatched(p, w, changes, true, "Replaced " + from.name() + " → " + to.name());
    }

    private void runCylinder(Player p, String matName, String radStr, String heightStr, boolean hollow) {
        Material mat = Material.matchMaterial(matName);
        if (mat == null || !mat.isBlock()) { p.sendMessage("§cInvalid block material: " + matName); return; }
        int radius, height;
        try {
            radius = Math.max(1, Math.min(80, Integer.parseInt(radStr)));
            height = Math.max(1, Math.min(128, Integer.parseInt(heightStr)));
        } catch (NumberFormatException e) {
            p.sendMessage("§cInvalid radius or height.");
            return;
        }
        List<int[]> offsets = computeCylinderOffsets(radius, height, hollow);
        if (offsets.size() > maxBlocks()) { p.sendMessage("§cShape exceeds block limit."); return; }
        Location c = p.getLocation();
        World w = c.getWorld();
        String dataStr = mat.createBlockData().getAsString();
        List<BlockChange> changes = new ArrayList<>(offsets.size());
        for (int[] off : offsets) {
            int x = c.getBlockX() + off[0];
            int y = c.getBlockY() + off[1];
            int z = c.getBlockZ() + off[2];
            if (y < w.getMinHeight() || y >= w.getMaxHeight()) continue;
            changes.add(new BlockChange(x, y, z, w.getBlockAt(x, y, z).getBlockData().getAsString(), dataStr));
        }
        applyChangesBatched(p, w, changes, true, (hollow ? "Hollow Cyl " : "Cyl ") + mat.name());
    }

    private void runSphere(Player p, String matName, String radStr, boolean hollow) {
        Material mat = Material.matchMaterial(matName);
        if (mat == null || !mat.isBlock()) { p.sendMessage("§cInvalid block material: " + matName); return; }
        int radius;
        try {
            radius = Math.max(1, Math.min(60, Integer.parseInt(radStr)));
        } catch (NumberFormatException e) {
            p.sendMessage("§cInvalid radius.");
            return;
        }
        List<int[]> offsets = computeSphereOffsets(radius, hollow);
        if (offsets.size() > maxBlocks()) { p.sendMessage("§cSphere exceeds block limit."); return; }
        Location c = p.getLocation();
        World w = c.getWorld();
        String dataStr = mat.createBlockData().getAsString();
        List<BlockChange> changes = new ArrayList<>(offsets.size());
        for (int[] off : offsets) {
            int x = c.getBlockX() + off[0];
            int y = c.getBlockY() + off[1];
            int z = c.getBlockZ() + off[2];
            if (y < w.getMinHeight() || y >= w.getMaxHeight()) continue;
            changes.add(new BlockChange(x, y, z, w.getBlockAt(x, y, z).getBlockData().getAsString(), dataStr));
        }
        applyChangesBatched(p, w, changes, true, (hollow ? "Hollow Sphere " : "Sphere ") + mat.name());
    }

    public static List<int[]> computeCylinderOffsets(int radius, int height, boolean hollow) {
        List<int[]> out = new ArrayList<>();
        double r2 = (radius + 0.5) * (radius + 0.5);
        double inner2 = Math.max(0.0, (radius - 0.5) * (radius - 0.5));
        for (int dy = 0; dy < height; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    double d2 = dx * dx + dz * dz;
                    if (d2 <= r2 && (!hollow || d2 >= inner2)) {
                        out.add(new int[]{dx, dy, dz});
                    }
                }
            }
        }
        return out;
    }

    public static List<int[]> computeSphereOffsets(int radius, boolean hollow) {
        List<int[]> out = new ArrayList<>();
        double r2 = (radius + 0.5) * (radius + 0.5);
        double inner2 = Math.max(0.0, (radius - 0.5) * (radius - 0.5));
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    double d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 <= r2 && (!hollow || d2 >= inner2)) {
                        out.add(new int[]{dx, dy, dz});
                    }
                }
            }
        }
        return out;
    }

    private void runCopy(Player p) {
        Selection sel = selections.get(p.getUniqueId());
        if (sel == null || !sel.ready()) { p.sendMessage("§cSelect Pos1 and Pos2 first."); return; }
        if (sel.volume() > maxBlocks()) { p.sendMessage("§cSelection too large to copy."); return; }
        Clipboard clip = captureRegion(sel.pos1(), sel.pos2());
        clipboards.put(p.getUniqueId(), clip);
        p.sendMessage("§d[WE] §aCopied §f" + (clip.width() * clip.height() * clip.length())
                + " §ablocks (§7" + clip.width() + "x" + clip.height() + "x" + clip.length() + "§a).");
    }

    private void runPaste(Player p) {
        Clipboard clip = clipboards.get(p.getUniqueId());
        if (clip == null) { p.sendMessage("§cClipboard empty. Run //copy or //schem load <name> first."); return; }
        Location origin = p.getLocation();
        pasteClipboard(p, clip, origin, true);
    }

    private void runRotate(Player p, String degStr) {
        Clipboard clip = clipboards.get(p.getUniqueId());
        if (clip == null) { p.sendMessage("§cClipboard empty."); return; }
        int deg;
        try { deg = Integer.parseInt(degStr); } catch (NumberFormatException e) { p.sendMessage("§cUse 90, 180, or 270."); return; }
        Clipboard rotated = rotateClipboard(clip, deg);
        clipboards.put(p.getUniqueId(), rotated);
        p.sendMessage("§d[WE] §aRotated clipboard by §f" + deg + "° §7(" + rotated.width() + "x" + rotated.height() + "x" + rotated.length() + ").");
    }

    public static Clipboard rotateClipboard(Clipboard clip, int degrees) {
        int turns = ((degrees / 90) % 4 + 4) % 4;
        Clipboard cur = clip;
        for (int t = 0; t < turns; t++) {
            int nw = cur.length();
            int nh = cur.height();
            int nl = cur.width();
            int[] next = new int[nw * nh * nl];
            for (int x = 0; x < cur.width(); x++) {
                for (int y = 0; y < cur.height(); y++) {
                    for (int z = 0; z < cur.length(); z++) {
                        int nx = cur.length() - 1 - z;
                        int nz = x;
                        int oldIdx = (y * cur.length() + z) * cur.width() + x;
                        int newIdx = (y * nl + nz) * nw + nx;
                        next[newIdx] = cur.indices()[oldIdx];
                    }
                }
            }
            cur = new Clipboard(nw, nh, nl, cur.palette(), next);
        }
        return cur;
    }

    private void runUndoRedo(Player p, boolean undo) {
        Deque<List<BlockChange>> src = (undo ? undoStacks : redoStacks).get(p.getUniqueId());
        if (src == null || src.isEmpty()) {
            p.sendMessage("§7Nothing to " + (undo ? "undo." : "redo."));
            return;
        }
        List<BlockChange> ops = src.pop();
        List<BlockChange> inverse = new ArrayList<>(ops.size());
        for (int i = ops.size() - 1; i >= 0; i--) {
            BlockChange c = ops.get(i);
            inverse.add(new BlockChange(c.x(), c.y(), c.z(), c.newData(), undo ? c.oldData() : c.newData()));
        }
        if (undo) {
            redoStacks.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>()).push(ops);
        } else {
            undoStacks.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>()).push(ops);
        }
        applyChangesBatched(p, p.getWorld(), inverse, false, undo ? "Undo" : "Redo");
    }

    private void handleSchem(Player p, String[] args) {
        if (args.length == 0) {
            openBlueprintsGui(p);
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> {
                List<String> names = listBlueprints();
                p.sendMessage("§d[Blueprints] §f" + (names.isEmpty() ? "none" : String.join(", ", names)));
            }
            case "save" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: //schem save <name>"); return; }
                Clipboard clip = clipboards.get(p.getUniqueId());
                if (clip == null) {
                    Selection sel = selections.get(p.getUniqueId());
                    if (sel == null || !sel.ready()) { p.sendMessage("§cCopy or select Pos1/Pos2 first."); return; }
                    clip = captureRegion(sel.pos1(), sel.pos2());
                }
                try {
                    saveBlueprint(args[1], clip);
                    p.sendMessage("§a✔ Saved blueprint §f" + sanitize(args[1]) + ".bablueprint§a.");
                } catch (IOException e) {
                    p.sendMessage("§cFailed to save blueprint: " + e.getMessage());
                }
            }
            case "load", "paste" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: //schem " + sub + " <name>"); return; }
                try {
                    Clipboard clip = loadBlueprint(args[1]);
                    if (clip == null) { p.sendMessage("§cBlueprint not found: " + args[1]); return; }
                    clipboards.put(p.getUniqueId(), clip);
                    p.sendMessage("§aLoaded blueprint §f" + sanitize(args[1]) + "§a.");
                    if ("paste".equals(sub)) pasteClipboard(p, clip, p.getLocation(), true);
                } catch (IOException e) {
                    p.sendMessage("§cFailed to load blueprint: " + e.getMessage());
                }
            }
            case "delete" -> {
                if (args.length < 2) { p.sendMessage("§cUsage: //schem delete <name>"); return; }
                File f = blueprintFile(args[1]);
                p.sendMessage(f.isFile() && f.delete() ? "§eDeleted blueprint." : "§cBlueprint not found.");
            }
            default -> openBlueprintsGui(p);
        }
    }

    public Clipboard captureRegion(Location a, Location b) {
        World w = a.getWorld();
        int minX = Math.min(a.getBlockX(), b.getBlockX()), maxX = Math.max(a.getBlockX(), b.getBlockX());
        int minY = Math.min(a.getBlockY(), b.getBlockY()), maxY = Math.max(a.getBlockY(), b.getBlockY());
        int minZ = Math.min(a.getBlockZ(), b.getBlockZ()), maxZ = Math.max(a.getBlockZ(), b.getBlockZ());
        int width = maxX - minX + 1, height = maxY - minY + 1, length = maxZ - minZ + 1;
        Map<String, Integer> paletteMap = new LinkedHashMap<>();
        int[] indices = new int[width * height * length];
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    String data = w.getBlockAt(minX + x, minY + y, minZ + z).getBlockData().getAsString();
                    int idx = paletteMap.computeIfAbsent(data, k -> paletteMap.size());
                    indices[(y * length + z) * width + x] = idx;
                }
            }
        }
        String[] palette = paletteMap.keySet().toArray(new String[0]);
        return new Clipboard(width, height, length, palette, indices);
    }

    public void pasteClipboard(Player p, Clipboard clip, Location origin, boolean recordUndo) {
        World w = origin.getWorld();
        int ox = origin.getBlockX(), oy = origin.getBlockY(), oz = origin.getBlockZ();
        List<BlockChange> changes = new ArrayList<>(clip.indices().length);
        for (int y = 0; y < clip.height(); y++) {
            for (int z = 0; z < clip.length(); z++) {
                for (int x = 0; x < clip.width(); x++) {
                    int wy = oy + y;
                    if (wy < w.getMinHeight() || wy >= w.getMaxHeight()) continue;
                    String targetData = clip.palette()[clip.indices()[(y * clip.length() + z) * clip.width() + x]];
                    String oldData = w.getBlockAt(ox + x, wy, oz + z).getBlockData().getAsString();
                    if (!oldData.equals(targetData)) {
                        changes.add(new BlockChange(ox + x, wy, oz + z, oldData, targetData));
                    }
                }
            }
        }
        applyChangesBatched(p, w, changes, recordUndo, "Pasted blueprint");
    }

    public boolean saveArenaBlueprint(MinigameArena arena) {
        if (arena == null || arena.getPos1() == null || arena.getPos2() == null) return false;
        Clipboard clip = captureRegion(arena.getPos1(), arena.getPos2());
        try {
            saveBlueprint("arena_" + arena.getId(), clip);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public boolean restoreArenaBlueprint(MinigameArena arena) {
        if (arena == null || arena.getPos1() == null || arena.getPos2() == null) return false;
        try {
            Clipboard clip = loadBlueprint("arena_" + arena.getId());
            if (clip == null) return false;
            Location min = new Location(arena.getPos1().getWorld(),
                    Math.min(arena.getPos1().getBlockX(), arena.getPos2().getBlockX()),
                    Math.min(arena.getPos1().getBlockY(), arena.getPos2().getBlockY()),
                    Math.min(arena.getPos1().getBlockZ(), arena.getPos2().getBlockZ()));
            pasteClipboard(null, clip, min, false);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public void saveBlueprint(String name, Clipboard clip) throws IOException {
        saveBlueprintToFile(blueprintFile(name), clip);
    }

    public Clipboard loadBlueprint(String name) throws IOException {
        File f = blueprintFile(name);
        return f.isFile() ? loadBlueprintFromFile(f) : null;
    }

    public static void saveBlueprintToFile(File file, Clipboard clip) throws IOException {
        if (file.getParentFile() != null && !file.getParentFile().exists()) file.getParentFile().mkdirs();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(file)))) {
            out.writeInt(0x42414250); // "BABP"
            out.writeInt(clip.width());
            out.writeInt(clip.height());
            out.writeInt(clip.length());
            out.writeInt(clip.palette().length);
            for (String p : clip.palette()) out.writeUTF(p);
            out.writeInt(clip.indices().length);
            for (int idx : clip.indices()) out.writeInt(idx);
        }
    }

    public static Clipboard loadBlueprintFromFile(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new FileInputStream(file)))) {
            int magic = in.readInt();
            if (magic != 0x42414250) throw new IOException("Invalid .bablueprint header");
            int w = in.readInt(), h = in.readInt(), l = in.readInt();
            int plen = in.readInt();
            String[] palette = new String[plen];
            for (int i = 0; i < plen; i++) palette[i] = in.readUTF();
            int ilen = in.readInt();
            int[] indices = new int[ilen];
            for (int i = 0; i < ilen; i++) indices[i] = in.readInt();
            return new Clipboard(w, h, l, palette, indices);
        }
    }

    public List<String> listBlueprints() {
        File[] files = blueprintsDir.listFiles((d, n) -> n.endsWith(".bablueprint"));
        if (files == null) return List.of();
        List<String> out = new ArrayList<>();
        for (File f : files) out.add(f.getName().replace(".bablueprint", ""));
        Collections.sort(out);
        return out;
    }

    private File blueprintFile(String name) {
        return new File(blueprintsDir, sanitize(name) + ".bablueprint");
    }

    private static String sanitize(String raw) {
        return raw == null ? "unnamed" : raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }

    private void applyChangesBatched(Player actor, World world, List<BlockChange> changes, boolean recordUndo, String label) {
        if (changes.isEmpty()) {
            if (actor != null) actor.sendMessage("§7[WE] 0 blocks changed.");
            return;
        }
        if (recordUndo && actor != null) {
            Deque<List<BlockChange>> stack = undoStacks.computeIfAbsent(actor.getUniqueId(), k -> new ArrayDeque<>());
            stack.push(changes);
            while (stack.size() > MAX_UNDO) stack.removeLast();
            Deque<List<BlockChange>> redo = redoStacks.get(actor.getUniqueId());
            if (redo != null) redo.clear();
        }

        final int[] index = {0};
        final int total = changes.size();
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            int done = 0;
            while (index[0] < total && done < BLOCKS_PER_TICK) {
                BlockChange c = changes.get(index[0]++);
                done++;
                try {
                    BlockData bd = Bukkit.createBlockData(c.newData());
                    world.getBlockAt(c.x(), c.y(), c.z()).setBlockData(bd, false);
                } catch (Exception ignored) { }
            }
            if (actor != null && actor.isOnline()) {
                actor.sendActionBar(Component.text("§d[WE] §f" + label + " §7(" + index[0] + "/" + total + ")"));
            }
            if (index[0] >= total) {
                task.cancel();
                if (actor != null && actor.isOnline()) {
                    actor.sendMessage("§d[WE] §a✔ " + label + " complete (§f" + total + " blocks§a).");
                }
            }
        }, 1L, 1L);
    }

    public void openBlueprintsGui(Player player) {
        Inventory inv = Bukkit.createInventory(new BlueprintGuiHolder(), 54, "§8WorldEdit & Blueprints Studio");
        GuiItemFactory.fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE);
        inv.setItem(4, GuiItemFactory.createGlowingItem(Material.WOODEN_AXE, "§dGive WorldEdit Wand",
                List.of("§7Click to receive //wand", "§7Supports //set, //replace, //cyl, //sphere, //copy, //paste")));

        int[] slots = {10,11,12,13,14,15,16, 19,20,21,22,23,24,25, 28,29,30,31,32,33,34};
        List<String> names = listBlueprints();
        for (int i = 0; i < Math.min(names.size(), slots.length); i++) {
            String n = names.get(i);
            inv.setItem(slots[i], GuiItemFactory.createItem(Material.MAP, "§b" + n + ".bablueprint",
                    List.of("§7Click: §aLoad & Paste at your feet",
                            "§7Shift+Click: §cDelete blueprint")));
        }

        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof BlueprintGuiHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        if (event.getSlot() == 4) {
            giveWand(player);
            player.closeInventory();
            return;
        }
        if (event.getSlot() == 49) {
            player.closeInventory();
            return;
        }
        if (clicked.getType() == Material.MAP && clicked.hasItemMeta()) {
            String title = clicked.getItemMeta().getDisplayName().replace("§b", "").replace(".bablueprint", "");
            if (event.isShiftClick()) {
                File f = blueprintFile(title);
                if (f.isFile() && f.delete()) player.sendMessage("§eDeleted blueprint §f" + title + "§e.");
                openBlueprintsGui(player);
            } else {
                player.closeInventory();
                handleSchem(player, new String[]{"paste", title});
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly players can use WorldEdit & blueprints.");
            return true;
        }
        if (!hasPermission(p)) {
            p.sendMessage("§cBuilder or Admin rank required.");
            return true;
        }
        if ("wand".equalsIgnoreCase(command.getName())) {
            giveWand(p);
        } else {
            if (args.length == 0) {
                MenuNavigation.reset(p);
                openBlueprintsGui(p);
            } else {
                handleSchem(p, args);
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if ("blueprint".equalsIgnoreCase(command.getName())) {
            if (args.length == 1) return List.of("list", "save", "load", "paste", "delete");
            if (args.length == 2 && !"save".equalsIgnoreCase(args[0])) return listBlueprints();
        }
        return Collections.emptyList();
    }

    private static final class BlueprintGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
