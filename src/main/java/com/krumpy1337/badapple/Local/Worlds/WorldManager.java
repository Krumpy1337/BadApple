package com.krumpy1337.badapple.Local.Worlds;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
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
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Multi-World & Auto-Resetting Resource World Manager (/worlds).
 */
public final class WorldManager implements CommandExecutor, TabCompleter, Listener {
    public enum WorldKind { VOID, FLAT, NORMAL, NETHER, END, RESOURCE }

    public static final class ManagedWorldSpec {
        public final String name;
        public final WorldKind kind;
        public final boolean resource;

        public ManagedWorldSpec(String name, WorldKind kind, boolean resource) {
            this.name = name;
            this.kind = kind;
            this.resource = resource;
        }
    }

    public static final class VoidChunkGenerator extends ChunkGenerator {
        @Override
        public boolean shouldGenerateNoise() { return false; }
        @Override
        public boolean shouldGenerateSurface() { return false; }
        @Override
        public boolean shouldGenerateCaves() { return false; }
        @Override
        public boolean shouldGenerateDecorations() { return false; }
        @Override
        public boolean shouldGenerateMobs() { return false; }
        @Override
        public boolean shouldGenerateStructures() { return false; }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final File file;
    private final Map<String, ManagedWorldSpec> managed = new LinkedHashMap<>();

    public WorldManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.file = new File(plugin.getDataFolder(), "worlds.yml");
    }

    public void loadAndMountAll() {
        managed.clear();
        if (!file.isFile()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("worlds");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            String kindStr = root.getString(name + ".kind", "NORMAL");
            boolean resource = root.getBoolean(name + ".resource", false);
            WorldKind kind;
            try { kind = WorldKind.valueOf(kindStr.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException e) { kind = WorldKind.NORMAL; }
            ManagedWorldSpec spec = new ManagedWorldSpec(name, kind, resource);
            managed.put(name.toLowerCase(Locale.ROOT), spec);
            if (Bukkit.getWorld(name) == null) {
                createOrLoadWorld(name, kind, false);
            }
        }
    }

    public synchronized void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (ManagedWorldSpec spec : managed.values()) {
            yml.set("worlds." + spec.name + ".kind", spec.kind.name());
            yml.set("worlds." + spec.name + ".resource", spec.resource);
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yml.save(file);
        } catch (IOException ignored) { }
    }

    public World createOrLoadWorld(String rawName, WorldKind kind, boolean persist) {
        String name = sanitize(rawName);
        if (name.isEmpty()) return null;
        World existing = Bukkit.getWorld(name);
        if (existing != null) return existing;

        WorldCreator wc = new WorldCreator(name);
        switch (kind) {
            case VOID -> {
                wc.environment(World.Environment.NORMAL);
                wc.type(WorldType.FLAT);
                wc.generator(new VoidChunkGenerator());
            }
            case FLAT -> {
                wc.environment(World.Environment.NORMAL);
                wc.type(WorldType.FLAT);
            }
            case NETHER -> wc.environment(World.Environment.NETHER);
            case END -> wc.environment(World.Environment.THE_END);
            case NORMAL, RESOURCE -> wc.environment(World.Environment.NORMAL);
        }
        World w = wc.createWorld();
        if (w != null && kind == WorldKind.VOID && w.getBlockAt(0, 64, 0).getType() == Material.AIR) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    w.getBlockAt(dx, 64, dz).setType(Material.QUARTZ_BLOCK, false);
                }
            }
            w.setSpawnLocation(0, 65, 0);
        }
        if (w != null && persist) {
            managed.put(name.toLowerCase(Locale.ROOT), new ManagedWorldSpec(name, kind, kind == WorldKind.RESOURCE));
            save();
        }
        return w;
    }

    public boolean unloadWorld(String name) {
        World w = Bukkit.getWorld(name);
        if (w == null || isProtectedDefaultWorld(w.getName())) return false;
        evacuatePlayers(w);
        managed.remove(w.getName().toLowerCase(Locale.ROOT));
        save();
        return Bukkit.unloadWorld(w, true);
    }

    public boolean resetResourceWorld(String name) {
        String key = sanitize(name).toLowerCase(Locale.ROOT);
        ManagedWorldSpec spec = managed.get(key);
        if (spec == null || !spec.resource || isProtectedDefaultWorld(spec.name)) {
            return false;
        }
        World loaded = Bukkit.getWorld(spec.name);
        if (loaded != null) {
            evacuatePlayers(loaded);
            if (!Bukkit.unloadWorld(loaded, false)) {
                return false;
            }
        }
        File folder = new File(Bukkit.getWorldContainer(), spec.name);
        if (folder.isDirectory()) {
            deleteDir(folder.toPath());
        }
        return createOrLoadWorld(spec.name, WorldKind.RESOURCE, true) != null;
    }

    private void evacuatePlayers(World w) {
        Location fallback = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0).getSpawnLocation();
        for (Player p : new ArrayList<>(w.getPlayers())) {
            if (fallback != null && !fallback.getWorld().equals(w)) {
                p.teleport(fallback);
                p.sendMessage("§eEvacuated from world §f" + w.getName() + "§e.");
            }
        }
    }

    private static boolean isProtectedDefaultWorld(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return "world".equals(n) || "world_nether".equals(n) || "world_the_end".equals(n);
    }

    private static void deleteDir(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }

    private static String sanitize(String raw) {
        return raw == null ? "" : raw.trim().replaceAll("[^a-zA-Z0-9_-]", "");
    }

    public List<Map<String, Object>> getSummary() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", w.getName());
            m.put("environment", w.getEnvironment().name());
            m.put("players", w.getPlayers().size());
            m.put("loadedChunks", w.getLoadedChunks().length);
            m.put("pvp", w.getPVP());
            ManagedWorldSpec spec = managed.get(w.getName().toLowerCase(Locale.ROOT));
            m.put("resource", spec != null && spec.resource);
            out.add(m);
        }
        return out;
    }

    private boolean hasPermission(CommandSender sender) {
        return VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission("badapple.worlds")
                || sender.hasPermission("badapple.studio")
                || sender.hasPermission("badapple.admin")
                || (sender instanceof Player p && (groupManager.isServerOwner(p) || groupManager.isAdminOrHigher(p)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!hasPermission(sender)) {
            sender.sendMessage("§cAdmin or Builder permission required (badapple.worlds).");
            return true;
        }
        if (args.length == 0) {
            if (sender instanceof Player p) {
                MenuNavigation.reset(p);
                openWorldsGui(p);
            } else {
                for (World w : Bukkit.getWorlds()) {
                    sender.sendMessage("§7• §b" + w.getName() + " §8(" + w.getEnvironment().name() + ", " + w.getPlayers().size() + " players)");
                }
            }
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "create" -> {
                if (args.length < 2) {
                    sender.sendMessage("§cUsage: /worlds create <name> [VOID|FLAT|NORMAL|NETHER|END|RESOURCE]");
                    return true;
                }
                WorldKind kind = WorldKind.VOID;
                if (args.length >= 3) {
                    try { kind = WorldKind.valueOf(args[2].toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException ignored) { }
                }
                World w = createOrLoadWorld(args[1], kind, true);
                sender.sendMessage(w != null
                        ? "§a✔ Created & loaded §f" + w.getName() + " §7(" + kind.name() + ")."
                        : "§cFailed to create world.");
            }
            case "tp", "teleport" -> {
                if (!(sender instanceof Player p) || args.length < 2) {
                    sender.sendMessage("§cUsage: /worlds tp <world>");
                    return true;
                }
                World w = Bukkit.getWorld(args[1]);
                if (w == null) sender.sendMessage("§cWorld not loaded: " + args[1]);
                else {
                    p.teleport(w.getSpawnLocation());
                    p.sendMessage("§aTeleported to §b" + w.getName() + "§a.");
                }
            }
            case "unload" -> {
                if (args.length < 2) { sender.sendMessage("§cUsage: /worlds unload <world>"); return true; }
                sender.sendMessage(unloadWorld(args[1]) ? "§eUnloaded world §f" + args[1] : "§cCannot unload world.");
            }
            case "reset-resource" -> {
                String target = args.length >= 2 ? args[1] : "resource_world";
                sender.sendMessage(resetResourceWorld(target)
                        ? "§a✔ Reset resource world §f" + target + " §awith a fresh seed!"
                        : "§cWorld '" + target + "' is not a managed resource world.");
            }
            default -> {
                if (sender instanceof Player p) openWorldsGui(p);
            }
        }
        return true;
    }

    public void openWorldsGui(Player player) {
        Inventory inv = Bukkit.createInventory(new WorldsGuiHolder(), 54, "§8Multi-World Manager");
        GuiItemFactory.fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE);

        int[] slots = {10,11,12,13,14,15,16, 19,20,21,22,23,24,25};
        List<World> loaded = Bukkit.getWorlds();
        for (int i = 0; i < Math.min(loaded.size(), slots.length); i++) {
            World w = loaded.get(i);
            Material icon = switch (w.getEnvironment()) {
                case NETHER -> Material.NETHERRACK;
                case THE_END -> Material.END_STONE;
                default -> Material.GRASS_BLOCK;
            };
            ManagedWorldSpec spec = managed.get(w.getName().toLowerCase(Locale.ROOT));
            inv.setItem(slots[i], GuiItemFactory.createItem(icon, "§b" + w.getName(),
                    List.of("§7Env: §f" + w.getEnvironment().name(),
                            "§7Players: §e" + w.getPlayers().size(),
                            "§7PvP: " + (w.getPVP() ? "§aON" : "§cOFF"),
                            spec != null && spec.resource ? "§dType: Auto-Reset Resource World" : "§7Type: Standard",
                            "§aLeft-click: Teleport",
                            "§eShift+Click: Toggle PvP")));
        }

        inv.setItem(46, GuiItemFactory.createItem(Material.GLASS, "§b+ Create Void World (void_arena)",
                List.of("§7Creates empty void world with spawn pad")));
        inv.setItem(47, GuiItemFactory.createItem(Material.DIAMOND_PICKAXE, "§a+ Create/Reset Resource World",
                List.of("§7Creates or resets §fresource_world")));
        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof WorldsGuiHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        int slot = event.getSlot();
        if (slot == 49) { player.closeInventory(); return; }
        if (slot == 46) {
            String name = "void_arena_" + (Bukkit.getWorlds().size() + 1);
            World w = createOrLoadWorld(name, WorldKind.VOID, true);
            if (w != null) {
                player.teleport(w.getSpawnLocation());
                player.sendMessage("§a✔ Created Void World §f" + w.getName() + "§a!");
            }
            return;
        }
        if (slot == 47) {
            if (managed.containsKey("resource_world")) {
                resetResourceWorld("resource_world");
                player.sendMessage("§a✔ Reset §fresource_world §awith a fresh seed!");
            } else {
                createOrLoadWorld("resource_world", WorldKind.RESOURCE, true);
                player.sendMessage("§a✔ Created §fresource_world§a!");
            }
            openWorldsGui(player);
            return;
        }
        if (clicked.hasItemMeta()) {
            String wname = clicked.getItemMeta().getDisplayName().replace("§b", "");
            World w = Bukkit.getWorld(wname);
            if (w != null) {
                if (event.isShiftClick()) {
                    w.setPVP(!w.getPVP());
                    openWorldsGui(player);
                } else {
                    player.closeInventory();
                    player.teleport(w.getSpawnLocation());
                    player.sendMessage("§aTeleported to §b" + w.getName() + "§a.");
                }
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("create", "tp", "unload", "reset-resource");
        if (args.length == 2 && ("tp".equalsIgnoreCase(args[0]) || "unload".equalsIgnoreCase(args[0]))) {
            return Bukkit.getWorlds().stream().map(World::getName).toList();
        }
        if (args.length == 3 && "create".equalsIgnoreCase(args[0])) {
            return List.of("VOID", "FLAT", "NORMAL", "NETHER", "END", "RESOURCE");
        }
        return Collections.emptyList();
    }

    private static final class WorldsGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
