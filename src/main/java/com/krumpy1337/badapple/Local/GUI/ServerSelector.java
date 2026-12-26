package com.krumpy1337.badapple.Local.GUI;

import com.google.common.io.ByteArrayDataInput;
import com.google.common.io.ByteStreams;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ColorUtil;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Config-driven & Velocity GetServers-aware Server Selector GUI with SQL shared shortcut sync.
 */
public final class ServerSelector implements PluginMessageListener {
    private static final String KEY_NAME = "selector_server";
    private static final CopyOnWriteArrayList<String> DISCOVERED_SERVERS = new CopyOnWriteArrayList<>();
    private static final Map<String, SharedEntry> SHARED_ENTRIES = new ConcurrentHashMap<>();

    private record SharedEntry(String server, String name, Material material, int slot, List<String> lore) {}

    public static void reloadSharedEntries(SqlStorage sqlStorage) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Map<String, String> templates = sqlStorage.loadSharedTemplates("selector");
        Map<String, SharedEntry> loaded = new LinkedHashMap<>();
        for (var e : templates.entrySet()) {
            if (e.getValue() == null || e.getValue().isBlank()) continue;
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new StringReader(e.getValue()));
            String server = y.getString("server", e.getKey());
            String name = y.getString("name", "&b" + server);
            Material mat = parseMaterial(y.getString("material", "COMPASS"), Material.COMPASS);
            int slot = y.getInt("slot", 13);
            List<String> lore = y.getStringList("lore");
            loaded.put(server.toLowerCase(Locale.ROOT), new SharedEntry(server, name, mat, slot, lore));
        }
        SHARED_ENTRIES.clear();
        SHARED_ENTRIES.putAll(loaded);
    }

    public static NamespacedKey serverKey(BadApple plugin) {
        return new NamespacedKey(plugin, KEY_NAME);
    }

    public static List<String> getDiscoveredServers() {
        return new ArrayList<>(DISCOVERED_SERVERS);
    }

    public static void requestServerList(BadApple plugin, Player player) {
        if (plugin == null || player == null || !plugin.isVelocityProxy()) return;
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF("GetServers");
            player.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
        } catch (Exception ignored) { }
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!"BungeeCord".equals(channel)) return;
        try {
            ByteArrayDataInput in = ByteStreams.newDataInput(message);
            String sub = in.readUTF();
            if (!"GetServers".equals(sub)) return;
            String raw = in.readUTF();
            if (raw == null || raw.isBlank()) return;
            List<String> parsed = new ArrayList<>();
            for (String s : raw.split(",")) {
                String trimmed = s.trim();
                if (!trimmed.isEmpty()) parsed.add(trimmed);
            }
            DISCOVERED_SERVERS.clear();
            DISCOVERED_SERVERS.addAll(parsed);
        } catch (Exception ignored) { }
    }

    public static void openSelector(Player player) {
        BadApple plugin = BadApple.getPlugin(BadApple.class);
        requestServerList(plugin, player);
        var cfg = plugin.getConfig();

        int rows = Math.max(3, Math.min(6, cfg.getInt("server-selector.rows", 3)));
        int size = rows * 9;
        String title = ColorUtil.FormatMessage(cfg.getString("server-selector.title", "&8Server Selector"));
        String currentServer = cfg.getString("server.name", "");

        Inventory inv = Bukkit.createInventory(new ServerSelectorHolder(), size, title);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        NamespacedKey key = serverKey(plugin);
        ConfigurationSection serversCfg = cfg.getConfigurationSection("server-selector.servers");

        // Build ordered union of Velocity-discovered servers and config.yml entries
        Set<String> placed = new LinkedHashSet<>();
        List<String> unplacedDynamic = new ArrayList<>();

        for (String dyn : DISCOVERED_SERVERS) {
            ConfigurationSection entry = findConfigEntry(serversCfg, dyn);
            if (entry != null) {
                placeEntry(inv, size, key, dyn, entry, currentServer);
                placed.add(dyn.toLowerCase(Locale.ROOT));
            } else {
                unplacedDynamic.add(dyn);
            }
        }

        if (serversCfg != null) {
            for (String id : serversCfg.getKeys(false)) {
                ConfigurationSection entry = serversCfg.getConfigurationSection(id);
                if (entry == null) continue;
                String target = entry.getString("server", id);
                if (placed.contains(target.toLowerCase(Locale.ROOT))) continue;
                placeEntry(inv, size, key, target, entry, currentServer);
                placed.add(target.toLowerCase(Locale.ROOT));
            }
        }

        int[] autoSlots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
        for (SharedEntry shared : SHARED_ENTRIES.values()) {
            String keyLower = shared.server().toLowerCase(Locale.ROOT);
            if (placed.contains(keyLower)) continue;
            int targetSlot = shared.slot();
            if (targetSlot < 0 || targetSlot >= size || inv.getItem(targetSlot) != null) {
                targetSlot = -1;
                for (int s : autoSlots) {
                    if (s < size && inv.getItem(s) == null) { targetSlot = s; break; }
                }
            }
            if (targetSlot >= 0) {
                placeSharedEntry(inv, key, shared, targetSlot, currentServer);
                placed.add(keyLower);
            }
        }

        for (String dyn : unplacedDynamic) {
            if (placed.contains(dyn.toLowerCase(Locale.ROOT))) continue;
            for (int s : autoSlots) {
                if (s < size && inv.getItem(s) == null) {
                    placeAutoEntry(inv, key, dyn, s, currentServer);
                    break;
                }
            }
        }

        int closeSlot = size - 5;
        MenuNavigation.placeBackButton(inv, size - 6, player);
        if (closeSlot >= 0 && inv.getItem(closeSlot) == null) {
            inv.setItem(closeSlot, GuiItemFactory.createCloseButton());
        }
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);

        player.openInventory(inv);
    }

    private static ConfigurationSection findConfigEntry(ConfigurationSection serversCfg, String serverName) {
        if (serversCfg == null) return null;
        for (String id : serversCfg.getKeys(false)) {
            ConfigurationSection entry = serversCfg.getConfigurationSection(id);
            if (entry != null && serverName.equalsIgnoreCase(entry.getString("server", id))) {
                return entry;
            }
        }
        return null;
    }

    private static void placeEntry(Inventory inv, int size, NamespacedKey key, String targetServer,
                                   ConfigurationSection entry, String currentServer) {
        int slot = entry.getInt("slot", -1);
        if (slot < 0 || slot >= size) return;
        boolean here = !currentServer.isEmpty() && currentServer.equalsIgnoreCase(targetServer);
        String name = ColorUtil.FormatMessage(entry.getString("name", "&a" + targetServer)) + (here ? " §a(Here)" : "");
        Material mat = parseMaterial(entry.getString("material", "COMPASS"), Material.COMPASS);
        List<String> lore = new ArrayList<>();
        for (String line : entry.getStringList("lore")) {
            lore.add(ColorUtil.FormatMessage(line));
        }
        if (here) lore.add("§aYou are currently connected here.");
        appendLiveStatusLore(lore, targetServer, here);

        ItemStack item = here ? GuiItemFactory.createGlowingItem(mat, name, lore) : GuiItemFactory.createItem(mat, name, lore);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, targetServer);
            item.setItemMeta(meta);
        }
        inv.setItem(slot, item);
    }

    private static void placeSharedEntry(Inventory inv, NamespacedKey key, SharedEntry entry, int slot, String currentServer) {
        boolean here = !currentServer.isEmpty() && currentServer.equalsIgnoreCase(entry.server());
        String name = ColorUtil.FormatMessage(entry.name()) + (here ? " §a(Here)" : "");
        List<String> lore = new ArrayList<>();
        for (String line : entry.lore()) lore.add(ColorUtil.FormatMessage(line));
        if (here) lore.add("§aYou are currently connected here.");
        appendLiveStatusLore(lore, entry.server(), here);
        ItemStack item = here ? GuiItemFactory.createGlowingItem(entry.material(), name, lore)
                : GuiItemFactory.createItem(entry.material(), name, lore);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, entry.server());
            item.setItemMeta(meta);
        }
        inv.setItem(slot, item);
    }

    private static void appendLiveStatusLore(List<String> lore, String targetServer, boolean here) {
        var st = BadApple.getServerStatus(targetServer);
        if (st != null && (System.currentTimeMillis() - st.updatedAt() <= 20_000L)) {
            lore.add(String.format(Locale.US, "§7Status: §a● Online §8(§f%d/%d §8• §a%.1f TPS§8)",
                    st.onlinePlayers(), st.maxPlayers(), st.tps()));
        } else if (!BadApple.getAllServerStatuses().isEmpty() && !here) {
            lore.add("§7Status: §c● Offline");
        }
    }

    private static void placeAutoEntry(Inventory inv, NamespacedKey key, String serverName, int slot, String currentServer) {
        boolean here = !currentServer.isEmpty() && currentServer.equalsIgnoreCase(serverName);
        String lower = serverName.toLowerCase(Locale.ROOT);
        Material mat = lower.contains("lobby") || lower.contains("hub") ? Material.BEACON
                : lower.contains("smp") || lower.contains("survival") ? Material.GRASS_BLOCK
                : lower.contains("creative") ? Material.BRICKS
                : lower.contains("mini") || lower.contains("game") ? Material.DIAMOND_SWORD
                : Material.ENDER_EYE;
        String display = "§b" + serverName + (here ? " §a(Here)" : "");
        List<String> lore = new ArrayList<>(List.of(
                "§7Velocity server: §f" + serverName,
                here ? "§aYou are currently connected here." : "§eClick to connect."
        ));
        appendLiveStatusLore(lore, serverName, here);
        ItemStack item = here ? GuiItemFactory.createGlowingItem(mat, display, lore) : GuiItemFactory.createItem(mat, display, lore);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, serverName);
            item.setItemMeta(meta);
        }
        inv.setItem(slot, item);
    }

    private static Material parseMaterial(String name, Material fallback) {
        if (name == null || name.isBlank()) return fallback;
        Material mat = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
        return mat != null ? mat : fallback;
    }

    public static final class ServerSelectorHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
