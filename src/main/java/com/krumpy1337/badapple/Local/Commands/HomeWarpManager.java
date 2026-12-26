package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Native SQL-backed Homes (/home, /homes, /sethome, /delhome), Warps (/warp, /warps, /setwarp, /delwarp),
 * and /back with rank-scaled home limits and cross-server Velocity teleportation.
 */
public final class HomeWarpManager implements CommandExecutor, Listener, TabCompleter {
    private static final List<Material> HOME_ICONS = List.of(
            Material.RED_BED, Material.OAK_DOOR, Material.CAMPFIRE, Material.LANTERN,
            Material.CHEST, Material.BEACON, Material.NETHER_STAR, Material.GRASS_BLOCK
    );

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final NamespacedKey entryKey;
    private final Map<UUID, Location> backLocations = new ConcurrentHashMap<>();
    private final Map<String, SqlStorage.WarpRecord> warpCache = new ConcurrentHashMap<>();

    public HomeWarpManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.entryKey = new NamespacedKey(plugin, "hw_entry");
        reloadWarpsAsync();
    }

    public void reloadWarpsAsync() {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.WarpRecord> list = sqlStorage.loadWarps();
            warpCache.clear();
            for (var w : list) warpCache.put(w.warpName().toLowerCase(Locale.ROOT), w);
        });
    }

    public void recordBackLocation(Player player, Location loc) {
        if (player != null && loc != null && loc.getWorld() != null) {
            backLocations.put(player.getUniqueId(), loc.clone());
        }
    }

    public int getMaxHomes(Player player) {
        if (player == null) return 1;
        if (VanillaOpManager.isEffectiveOp(player)
                || groupManager.isAdminOrHigher(player)
                || player.hasPermission("badapple.homes.unlimited")) {
            return 50;
        }
        String rank = groupManager.getRealGroup(player);
        String key = "homes.rank-limits." + rank;
        if (plugin.getConfig().contains(key)) {
            return Math.max(1, plugin.getConfig().getInt(key, 1));
        }
        return switch (rank.toLowerCase(Locale.ROOT)) {
            case "copper" -> 1;
            case "iron" -> 2;
            case "gold" -> 4;
            case "emerald" -> 7;
            case "diamond" -> 10;
            case "beta", "champion", "twitch" -> 12;
            case "youtube" -> 15;
            case "partner", "jrbuilder", "builder", "architect", "trainee", "support", "mod", "seniormod", "jrdev", "dev", "seniordev" -> 25;
            default -> 1;
        };
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND
                || event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN) {
            recordBackLocation(event.getPlayer(), event.getFrom());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        recordBackLocation(event.getEntity(), event.getEntity().getLocation());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        backLocations.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (sqlStorage == null || !sqlStorage.isPostgres()) return;
        Player player = event.getPlayer();
        String key = "pending_tp:" + player.getUniqueId();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String val = sqlStorage.getSetting(key);
            if (val == null || val.isBlank()) return;
            String[] parts = val.split("\\|", 7);
            if (parts.length < 7) return;
            long ts = parseLong(parts[6], 0L);
            if ((System.currentTimeMillis() - ts) > 30_000L) return;
            String targetServer = parts[0];
            String localServer = ChatListener.resolveServerLabel(plugin);
            if (!localServer.equalsIgnoreCase(targetServer)) return;

            sqlStorage.setSetting(key, "");
            String worldName = parts[1];
            double x = parseDouble(parts[2], 0);
            double y = parseDouble(parts[3], 64);
            double z = parseDouble(parts[4], 0);
            float yaw = (float) parseDouble(parts[5], 0);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) return;
                World w = Bukkit.getWorld(worldName);
                if (w != null) {
                    player.teleport(new Location(w, x, y, z, yaw, 0f));
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                }
            }, 5L);
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "homes" -> {
                MenuNavigation.reset(player);
                openHomesGui(player);
                return true;
            }
            case "home" -> {
                if (args.length == 0) {
                    MenuNavigation.reset(player);
                    openHomesGui(player);
                    return true;
                }
                teleportHome(player, args[0]);
                return true;
            }
            case "sethome" -> {
                String name = args.length == 0 ? "home" : sanitizeName(args[0]);
                if (name.isEmpty()) {
                    player.sendMessage("§cInvalid home name. Use letters, numbers, or underscores.");
                    return true;
                }
                setHome(player, name);
                return true;
            }
            case "delhome" -> {
                if (args.length < 1) {
                    player.sendMessage("§cUsage: /delhome <name>");
                    return true;
                }
                deleteHome(player, sanitizeName(args[0]));
                return true;
            }
            case "warps" -> {
                MenuNavigation.reset(player);
                openWarpsGui(player);
                return true;
            }
            case "warp" -> {
                if (args.length == 0) {
                    MenuNavigation.reset(player);
                    openWarpsGui(player);
                    return true;
                }
                teleportWarp(player, args[0]);
                return true;
            }
            case "setwarp" -> {
                if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.warp.admin")
                        && !groupManager.isAdminOrHigher(player)) {
                    player.sendMessage("§cAdmin only: you do not have permission to set warps.");
                    return true;
                }
                if (args.length < 1) {
                    player.sendMessage("§cUsage: /setwarp <name>");
                    return true;
                }
                String name = sanitizeName(args[0]);
                if (name.isEmpty()) {
                    player.sendMessage("§cInvalid warp name.");
                    return true;
                }
                setWarp(player, name);
                return true;
            }
            case "delwarp" -> {
                if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.warp.admin")
                        && !groupManager.isAdminOrHigher(player)) {
                    player.sendMessage("§cAdmin only: you do not have permission to delete warps.");
                    return true;
                }
                if (args.length < 1) {
                    player.sendMessage("§cUsage: /delwarp <name>");
                    return true;
                }
                deleteWarp(player, sanitizeName(args[0]));
                return true;
            }
            case "back" -> {
                if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.back")
                        && !groupManager.isStaff(player)) {
                    player.sendMessage("§cGold rank or higher required to use /back.");
                    return true;
                }
                Location prev = backLocations.get(player.getUniqueId());
                if (prev == null || prev.getWorld() == null) {
                    player.sendMessage("§cYou have no previous location to return to.");
                    return true;
                }
                Location current = player.getLocation();
                player.teleport(prev);
                backLocations.put(player.getUniqueId(), current);
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.1f);
                player.sendMessage("§aReturned to your previous location.");
                return true;
            }
            default -> { return false; }
        }
    }

    private void setHome(Player player, String homeName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cSQL storage is required for homes.");
            return;
        }
        int max = getMaxHomes(player);
        Location loc = player.getLocation();
        String server = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.HomeRecord> existing = sqlStorage.loadHomes(player.getUniqueId());
            boolean updating = existing.stream().anyMatch(h -> h.homeName().equalsIgnoreCase(homeName));
            if (!updating && existing.size() >= max) {
                Bukkit.getScheduler().runTask(plugin, () ->
                        player.sendMessage("§cHome limit reached (§f" + existing.size() + "/" + max
                                + "§c). Upgrade your rank in §e/store §cto unlock more homes!"));
                return;
            }
            sqlStorage.saveHome(new SqlStorage.HomeRecord(
                    player.getUniqueId(), homeName, server, loc.getWorld().getName(),
                    loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch(), "RED_BED",
                    System.currentTimeMillis()));
            Bukkit.getScheduler().runTask(plugin, () ->
                    player.sendMessage("§a✔ Saved home §e" + homeName + " §7(" + server + " • "
                            + (int) loc.getX() + ", " + (int) loc.getY() + ", " + (int) loc.getZ() + ")."));
        });
    }

    private void deleteHome(Player player, String homeName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            boolean ok = sqlStorage.deleteHome(player.getUniqueId(), homeName);
            Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage(ok
                    ? "§aDeleted home §e" + homeName + "§a."
                    : "§cHome '" + homeName + "' was not found."));
        });
    }

    private void teleportHome(Player player, String rawName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        String homeName = sanitizeName(rawName);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.HomeRecord> list = sqlStorage.loadHomes(player.getUniqueId());
            SqlStorage.HomeRecord target = list.stream()
                    .filter(h -> h.homeName().equalsIgnoreCase(homeName)).findFirst().orElse(null);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                if (target == null) {
                    player.sendMessage("§cHome '" + rawName + "' not found. Use §e/homes §cto view yours.");
                    return;
                }
                teleportToTarget(player, "home '" + target.homeName() + "'",
                        target.serverName(), target.worldName(), target.x(), target.y(), target.z(), target.yaw(), target.pitch());
            });
        });
    }

    private void setWarp(Player player, String warpName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Location loc = player.getLocation();
        String server = ChatListener.resolveServerLabel(plugin);
        SqlStorage.WarpRecord rec = new SqlStorage.WarpRecord(
                warpName, server, loc.getWorld().getName(),
                loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch(),
                "ENDER_PEARL", "", "Warp set by " + player.getName(), player.getName(), System.currentTimeMillis());
        warpCache.put(warpName.toLowerCase(Locale.ROOT), rec);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            sqlStorage.saveWarp(rec);
            Bukkit.getScheduler().runTask(plugin, () ->
                    player.sendMessage("§a✔ Saved warp §b" + warpName + " §7on §f" + server + "§7."));
        });
    }

    private void deleteWarp(Player player, String warpName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        warpCache.remove(warpName.toLowerCase(Locale.ROOT));
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            boolean ok = sqlStorage.deleteWarp(warpName);
            Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage(ok
                    ? "§aDeleted warp §b" + warpName + "§a."
                    : "§cWarp '" + warpName + "' was not found."));
        });
    }

    private void teleportWarp(Player player, String rawName) {
        String key = sanitizeName(rawName);
        SqlStorage.WarpRecord rec = warpCache.get(key);
        if (rec == null && sqlStorage != null && sqlStorage.isEnabled()) {
            reloadWarpsAsync();
        }
        if (rec == null) {
            player.sendMessage("§cWarp '" + rawName + "' not found. Use §e/warps §cto view warps.");
            return;
        }
        if (!rec.permission().isEmpty() && !player.hasPermission(rec.permission()) && !VanillaOpManager.isEffectiveOp(player)) {
            player.sendMessage("§cYou do not have permission to use that warp.");
            return;
        }
        teleportToTarget(player, "warp '" + rec.warpName() + "'",
                rec.serverName(), rec.worldName(), rec.x(), rec.y(), rec.z(), rec.yaw(), rec.pitch());
    }

    private void teleportToTarget(Player player, String label, String targetServer, String worldName,
                                  double x, double y, double z, float yaw, float pitch) {
        String localServer = ChatListener.resolveServerLabel(plugin);
        if (targetServer == null || targetServer.isBlank() || localServer.equalsIgnoreCase(targetServer)) {
            World w = Bukkit.getWorld(worldName);
            if (w == null) {
                player.sendMessage("§cWorld '" + worldName + "' is not loaded on this server.");
                return;
            }
            recordBackLocation(player, player.getLocation());
            player.teleport(new Location(w, x, y, z, yaw, pitch));
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
            player.sendMessage("§aTeleported to " + label + "§a.");
            return;
        }

        if (!plugin.isVelocityProxy() || !sqlStorage.isPostgres()) {
            player.sendMessage("§cThat destination is on server §f" + targetServer + "§c.");
            return;
        }
        String payload = targetServer + "|" + worldName + "|" + x + "|" + y + "|" + z + "|" + yaw + "|" + System.currentTimeMillis();
        sqlStorage.setSetting("pending_tp:" + player.getUniqueId(), payload);
        player.sendMessage("§aSending you to §e" + targetServer + " §afor " + label + "§a...");
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF("Connect");
            out.writeUTF(targetServer.toLowerCase(Locale.ROOT));
            player.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
        } catch (Exception e) {
            player.sendMessage("§cCould not connect to " + targetServer + ".");
        }
    }

    public void openHomesGui(Player player) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cHomes require SQL storage.");
            return;
        }
        int max = getMaxHomes(player);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.HomeRecord> homes = sqlStorage.loadHomes(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new HomeWarpHolder("HOMES"), 54,
                        "§8My Homes (" + homes.size() + "/" + max + ")");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                if (homes.isEmpty()) {
                    inv.setItem(22, GuiItemFactory.createItem(Material.RED_BED, "§eNo Homes Set",
                            List.of("§7Stand where you want to save", "§7and run §f/sethome <name>§7.")));
                } else {
                    int idx = 0;
                    for (var h : homes) {
                        if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
                        Material icon = parseMat(h.icon(), Material.RED_BED);
                        ItemStack item = GuiItemFactory.createItem(icon, "§a" + h.homeName(), List.of(
                                "§7Server: §b" + h.serverName() + " §8| §7World: §f" + h.worldName(),
                                String.format(Locale.US, "§7Coords: §f%.0f, %.0f, %.0f", h.x(), h.y(), h.z()),
                                "§eLeft-click: Teleport",
                                "§bRight-click: Cycle icon",
                                "§cShift-Right-click: Delete"
                        ));
                        ItemMeta meta = item.getItemMeta();
                        if (meta != null) {
                            meta.getPersistentDataContainer().set(entryKey, PersistentDataType.STRING, h.homeName());
                            item.setItemMeta(meta);
                        }
                        inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], item);
                    }
                }

                MenuNavigation.placeBackButton(inv, 48, player);
                inv.setItem(49, GuiItemFactory.createCloseButton());
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                player.openInventory(inv);
            });
        });
    }

    public void openWarpsGui(Player player) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cWarps require SQL storage.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.WarpRecord> warps = sqlStorage.loadWarps();
            warpCache.clear();
            for (var w : warps) warpCache.put(w.warpName().toLowerCase(Locale.ROOT), w);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new HomeWarpHolder("WARPS"), 54,
                        "§8Server Warps (" + warps.size() + ")");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                if (warps.isEmpty()) {
                    inv.setItem(22, GuiItemFactory.createItem(Material.ENDER_PEARL, "§7No Warps Configured",
                            List.of("§7Admins can create warps with", "§f/setwarp <name>§7.")));
                } else {
                    boolean admin = VanillaOpManager.isEffectiveOp(player) || player.hasPermission("badapple.warp.admin")
                            || groupManager.isAdminOrHigher(player);
                    int idx = 0;
                    for (var w : warps) {
                        if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
                        List<String> lore = new ArrayList<>();
                        lore.add("§7Server: §b" + w.serverName() + " §8| §7World: §f" + w.worldName());
                        lore.add(String.format(Locale.US, "§7Coords: §f%.0f, %.0f, %.0f", w.x(), w.y(), w.z()));
                        lore.add("§eLeft-click: Teleport");
                        if (admin) lore.add("§cShift-Right-click: Delete warp");
                        ItemStack item = GuiItemFactory.createItem(parseMat(w.icon(), Material.ENDER_PEARL), "§b" + w.warpName(), lore);
                        ItemMeta meta = item.getItemMeta();
                        if (meta != null) {
                            meta.getPersistentDataContainer().set(entryKey, PersistentDataType.STRING, w.warpName());
                            item.setItemMeta(meta);
                        }
                        inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], item);
                    }
                }

                MenuNavigation.placeBackButton(inv, 48, player);
                inv.setItem(49, GuiItemFactory.createCloseButton());
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                player.openInventory(inv);
            });
        });
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof HomeWarpHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR || !clicked.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;
        if (event.getSlot() == 49) { player.closeInventory(); return; }

        String name = clicked.getItemMeta().getPersistentDataContainer().get(entryKey, PersistentDataType.STRING);
        if (name == null || name.isBlank()) return;

        if ("HOMES".equals(holder.view)) {
            if (event.isShiftClick() && event.getClick().isRightClick()) {
                deleteHome(player, name);
                Bukkit.getScheduler().runTaskLater(plugin, () -> { if (player.isOnline()) openHomesGui(player); }, 3L);
            } else if (event.getClick().isRightClick()) {
                cycleHomeIcon(player, name);
            } else {
                player.closeInventory();
                teleportHome(player, name);
            }
        } else if ("WARPS".equals(holder.view)) {
            if (event.isShiftClick() && event.getClick().isRightClick()
                    && (VanillaOpManager.isEffectiveOp(player) || player.hasPermission("badapple.warp.admin") || groupManager.isAdminOrHigher(player))) {
                deleteWarp(player, name);
                Bukkit.getScheduler().runTaskLater(plugin, () -> { if (player.isOnline()) openWarpsGui(player); }, 3L);
            } else {
                player.closeInventory();
                teleportWarp(player, name);
            }
        }
    }

    private void cycleHomeIcon(Player player, String homeName) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.HomeRecord> homes = sqlStorage.loadHomes(player.getUniqueId());
            SqlStorage.HomeRecord target = homes.stream()
                    .filter(h -> h.homeName().equalsIgnoreCase(homeName)).findFirst().orElse(null);
            if (target == null) return;
            Material cur = parseMat(target.icon(), Material.RED_BED);
            int nextIdx = (HOME_ICONS.indexOf(cur) + 1) % HOME_ICONS.size();
            Material next = HOME_ICONS.get(nextIdx);
            sqlStorage.saveHome(new SqlStorage.HomeRecord(
                    target.uuid(), target.homeName(), target.serverName(), target.worldName(),
                    target.x(), target.y(), target.z(), target.yaw(), target.pitch(),
                    next.name(), System.currentTimeMillis()));
            Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openHomesGui(player); });
        });
    }

    private static Material parseMat(String name, Material fallback) {
        if (name == null || name.isBlank()) return fallback;
        Material m = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
        return m != null ? m : fallback;
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "";
        return raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }

    private static long parseLong(String s, long fallback) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return fallback; }
    }

    private static double parseDouble(String s, double fallback) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return fallback; }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return Collections.emptyList();
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        String prefix = args[0].toLowerCase(Locale.ROOT);
        if ("warp".equals(cmd) || "delwarp".equals(cmd)) {
            List<String> out = new ArrayList<>();
            for (String w : warpCache.keySet()) {
                if (w.startsWith(prefix)) out.add(w);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private static final class HomeWarpHolder implements InventoryHolder {
        private final String view;
        private HomeWarpHolder(String view) { this.view = view; }
        @Override
        public Inventory getInventory() { return null; }
    }
}
