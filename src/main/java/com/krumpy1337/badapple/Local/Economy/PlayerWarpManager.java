package com.krumpy1337.badapple.Local.Economy;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Player-owned public warps & shop advertisements (/pwarp).
 */
public final class PlayerWarpManager implements CommandExecutor, TabCompleter, Listener {
    public static final class PlayerWarp {
        public final String name;
        public final UUID ownerUuid;
        public String ownerName;
        public String world;
        public double x, y, z;
        public float yaw, pitch;
        public String description;
        public int visits;

        public PlayerWarp(String name, UUID ownerUuid, String ownerName, Location loc, String description) {
            this.name = name.toLowerCase(Locale.ROOT);
            this.ownerUuid = ownerUuid;
            this.ownerName = ownerName;
            this.world = loc.getWorld().getName();
            this.x = loc.getX(); this.y = loc.getY(); this.z = loc.getZ();
            this.yaw = loc.getYaw(); this.pitch = loc.getPitch();
            this.description = description == null ? "" : description;
        }

        public Location toLocation() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final File file;
    private final Map<String, PlayerWarp> warps = new LinkedHashMap<>();

    public PlayerWarpManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.file = new File(plugin.getDataFolder(), "pwarps.yml");
        load();
    }

    public void load() {
        warps.clear();
        if (!file.isFile()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("warps");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(name);
            if (s == null) continue;
            try {
                UUID owner = UUID.fromString(s.getString("ownerUuid", ""));
                World w = Bukkit.getWorld(s.getString("world", "world"));
                Location loc = new Location(w != null ? w : Bukkit.getWorlds().get(0),
                        s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                        (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
                PlayerWarp pw = new PlayerWarp(name, owner, s.getString("ownerName", "Player"), loc, s.getString("description", ""));
                pw.world = s.getString("world", "world");
                pw.visits = s.getInt("visits", 0);
                warps.put(pw.name, pw);
            } catch (Exception ignored) { }
        }
    }

    public synchronized void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (PlayerWarp pw : warps.values()) {
            String p = "warps." + pw.name + ".";
            yml.set(p + "ownerUuid", pw.ownerUuid.toString());
            yml.set(p + "ownerName", pw.ownerName);
            yml.set(p + "world", pw.world);
            yml.set(p + "x", pw.x);
            yml.set(p + "y", pw.y);
            yml.set(p + "z", pw.z);
            yml.set(p + "yaw", pw.yaw);
            yml.set(p + "pitch", pw.pitch);
            yml.set(p + "description", pw.description);
            yml.set(p + "visits", pw.visits);
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yml.save(file);
        } catch (IOException ignored) { }
    }

    private int createCost() {
        return Math.max(0, plugin.getConfig().getInt("pwarp.create-cost", 250));
    }

    private static boolean isSafeLocation(Location loc) {
        if (loc == null || loc.getWorld() == null) return false;
        Block feet = loc.getBlock();
        Block below = feet.getRelative(0, -1, 0);
        if (below.getType() == Material.LAVA || below.getType() == Material.FIRE || below.getType() == Material.AIR) {
            return below.getType() == Material.AIR && feet.getRelative(0, -2, 0).getType().isSolid();
        }
        return !feet.getType().isSolid() && below.getType().isSolid();
    }

    public void teleportWarp(Player p, String name) {
        PlayerWarp pw = warps.get(name.trim().toLowerCase(Locale.ROOT));
        if (pw == null) {
            p.sendMessage("§cPlayer warp '" + name + "' does not exist.");
            return;
        }
        Location loc = pw.toLocation();
        if (loc == null) {
            p.sendMessage("§cWarp world '" + pw.world + "' is not loaded.");
            return;
        }
        pw.visits++;
        save();
        p.teleport(loc);
        p.sendMessage("§aTeleported to §b" + pw.name + " §7(by §f" + pw.ownerName + "§7).");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly players can use /pwarp.");
            return true;
        }
        if (args.length == 0) {
            MenuNavigation.reset(p);
            openBrowserGui(p);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("set".equals(sub) || "create".equals(sub)) {
            if (args.length < 2) { p.sendMessage("§cUsage: /pwarp set <name> [description]"); return true; }
            String name = args[1].trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
            if (name.isEmpty()) { p.sendMessage("§cInvalid warp name."); return true; }
            if (!isSafeLocation(p.getLocation())) {
                p.sendMessage("§cStand on a safe solid block (not lava or mid-air) to set a player warp.");
                return true;
            }
            PlayerWarp existing = warps.get(name);
            if (existing != null && !existing.ownerUuid.equals(p.getUniqueId())
                    && !p.hasPermission("badapple.warp.admin") && !VanillaOpManager.isEffectiveOp(p)) {
                p.sendMessage("§cWarp '" + name + "' is already owned by " + existing.ownerName + ".");
                return true;
            }
            int cost = existing == null ? createCost() : 0;
            int coins = groupManager.getCoins(p);
            if (cost > 0 && coins < cost) {
                p.sendMessage("§cCreating a player warp costs §e" + cost + " Coins§c.");
                return true;
            }
            if (cost > 0) groupManager.setCoins(p, coins - cost);
            String desc = args.length >= 3 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "Player shop & base";
            warps.put(name, new PlayerWarp(name, p.getUniqueId(), p.getName(), p.getLocation(), desc));
            save();
            p.sendMessage("§a✔ Player warp §f/pwarp " + name + " §aset" + (cost > 0 ? " (§e-" + cost + " Coins§a)" : "") + "!");
            return true;
        }
        if ("del".equals(sub) || "delete".equals(sub) || "remove".equals(sub)) {
            if (args.length < 2) { p.sendMessage("§cUsage: /pwarp del <name>"); return true; }
            String key = args[1].trim().toLowerCase(Locale.ROOT);
            PlayerWarp pw = warps.get(key);
            if (pw == null) { p.sendMessage("§cWarp not found."); return true; }
            if (!pw.ownerUuid.equals(p.getUniqueId()) && !p.hasPermission("badapple.warp.admin") && !VanillaOpManager.isEffectiveOp(p)) {
                p.sendMessage("§cOnly the owner or staff can delete this warp.");
                return true;
            }
            warps.remove(key);
            save();
            p.sendMessage("§eDeleted player warp §f" + key + "§e.");
            return true;
        }
        teleportWarp(p, args[0]);
        return true;
    }

    public void openBrowserGui(Player player) {
        Inventory inv = Bukkit.createInventory(new PwarpGuiHolder(), 54, "§8Player Warps & Shops");
        GuiItemFactory.fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE);

        List<PlayerWarp> sorted = new ArrayList<>(warps.values());
        sorted.sort(Comparator.comparingInt((PlayerWarp w) -> w.visits).reversed());
        for (int i = 0; i < Math.min(sorted.size(), GuiItemFactory.CONTENT_SLOTS_54.length); i++) {
            PlayerWarp pw = sorted.get(i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(Material.ENDER_PEARL,
                    "§b" + pw.name,
                    List.of("§7Owner: §f" + pw.ownerName,
                            "§7Info: §e" + pw.description,
                            "§7Visits: §a" + pw.visits,
                            "§aClick to teleport!")));
        }
        if (sorted.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.MAP, "§7No Player Warps Yet",
                    List.of("§7Create one with §e/pwarp set <name> [desc]")));
        }

        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof PwarpGuiHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        if (event.getSlot() == 49) { player.closeInventory(); return; }
        if (clicked.getType() == Material.ENDER_PEARL && clicked.hasItemMeta()) {
            String name = clicked.getItemMeta().getDisplayName().replace("§b", "");
            player.closeInventory();
            teleportWarp(player, name);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> out = new ArrayList<>(List.of("set", "del"));
            out.addAll(warps.keySet());
            return out.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && "del".equalsIgnoreCase(args[0])) return new ArrayList<>(warps.keySet());
        return Collections.emptyList();
    }

    private static final class PwarpGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
