package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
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
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Kit management and GUI (/kit, /kits, /createkit, /delkit) with Postgres cross-server sync.
 */
public final class KitManager implements CommandExecutor, TabCompleter, Listener {
    private static final String GUI_TITLE = "§8Server Kits";

    private record KitDefinition(String name, long cooldownSeconds, Material icon, List<ItemStack> items) {}

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final File kitsFile;
    private final Map<String, KitDefinition> kits = new LinkedHashMap<>();

    public KitManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.kitsFile = new File(plugin.getDataFolder(), "kits.yml");
        reloadKits();
    }

    public void reloadKits() {
        kits.clear();
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            Map<String, String> remote = sqlStorage.loadSharedTemplates("kit");
            for (var entry : remote.entrySet()) {
                YamlConfiguration yml = YamlConfiguration.loadConfiguration(new StringReader(entry.getValue()));
                KitDefinition def = readKitSection(entry.getKey(), yml);
                if (def != null) kits.put(def.name().toLowerCase(Locale.ROOT), def);
            }
        }
        if (kits.isEmpty() && kitsFile.exists()) {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(kitsFile);
            var sec = yml.getConfigurationSection("kits");
            if (sec != null) {
                for (String key : sec.getKeys(false)) {
                    var sub = sec.getConfigurationSection(key);
                    if (sub == null) continue;
                    YamlConfiguration single = new YamlConfiguration();
                    single.set("cooldown", sub.getLong("cooldown", 0L));
                    single.set("icon", sub.getString("icon", "CHEST"));
                    single.set("items", sub.getList("items", Collections.emptyList()));
                    KitDefinition def = readKitSection(key, single);
                    if (def != null) kits.put(def.name().toLowerCase(Locale.ROOT), def);
                }
            }
        }
    }

    public void reloadKitsAsync() {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            if (sqlStorage == null || !sqlStorage.isPostgres()) return;
            Map<String, String> remote = sqlStorage.loadSharedTemplates("kit");
            Map<String, KitDefinition> loaded = new LinkedHashMap<>();
            for (var entry : remote.entrySet()) {
                YamlConfiguration yml = YamlConfiguration.loadConfiguration(new StringReader(entry.getValue()));
                KitDefinition def = readKitSection(entry.getKey(), yml);
                if (def != null) loaded.put(def.name().toLowerCase(Locale.ROOT), def);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                kits.clear();
                kits.putAll(loaded);
            });
        });
    }

    private static KitDefinition readKitSection(String name, YamlConfiguration yml) {
        long cooldown = Math.max(0L, yml.getLong("cooldown", 0L));
        Material icon = Material.matchMaterial(yml.getString("icon", "CHEST"));
        if (icon == null || !icon.isItem()) icon = Material.CHEST;
        List<?> raw = yml.getList("items", Collections.emptyList());
        List<ItemStack> items = new ArrayList<>();
        if (raw != null) {
            for (Object o : raw) {
                if (o instanceof ItemStack stack && stack.getType() != Material.AIR) {
                    items.add(stack.clone());
                }
            }
        }
        return new KitDefinition(name, cooldown, icon, items);
    }

    private void persistKit(KitDefinition def) {
        YamlConfiguration single = new YamlConfiguration();
        single.set("cooldown", def.cooldownSeconds());
        single.set("icon", def.icon().name());
        single.set("items", def.items());

        YamlConfiguration fileCfg = kitsFile.exists()
                ? YamlConfiguration.loadConfiguration(kitsFile)
                : new YamlConfiguration();
        String path = "kits." + def.name().toLowerCase(Locale.ROOT);
        fileCfg.set(path + ".cooldown", def.cooldownSeconds());
        fileCfg.set(path + ".icon", def.icon().name());
        fileCfg.set(path + ".items", def.items());
        try {
            if (!kitsFile.getParentFile().exists()) kitsFile.getParentFile().mkdirs();
            fileCfg.save(kitsFile);
        } catch (IOException ignored) { }

        if (sqlStorage != null && sqlStorage.isPostgres()) {
            String payload = single.saveToString();
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () ->
                    sqlStorage.saveSharedTemplate("kit", def.name().toLowerCase(Locale.ROOT), payload));
        }
    }

    private void deletePersistedKit(String key) {
        if (kitsFile.exists()) {
            YamlConfiguration fileCfg = YamlConfiguration.loadConfiguration(kitsFile);
            fileCfg.set("kits." + key, null);
            try {
                fileCfg.save(kitsFile);
            } catch (IOException ignored) { }
        }
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () ->
                    sqlStorage.deleteSharedTemplate("kit", key));
        }
    }

    private boolean canClaimKit(Player player, KitDefinition def) {
        return VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.admin")
                || player.hasPermission("badapple.kit.*")
                || player.hasPermission("badapple.kit." + def.name().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "kits" -> {
                if (sender instanceof Player player) {
                    if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.kit")) {
                        player.sendMessage("§cYou do not have permission to view kits.");
                        return true;
                    }
                    MenuNavigation.reset(player);
                    openKitsMenu(player);
                } else {
                    sender.sendMessage("Kits (" + kits.size() + "): " + String.join(", ", kits.keySet()));
                }
                return true;
            }
            case "createkit" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cOnly players can create kits from their inventory.");
                    return true;
                }
                if (!VanillaOpManager.isEffectiveOp(player)
                        && !player.hasPermission("badapple.createkit")
                        && !player.hasPermission("badapple.admin")) {
                    player.sendMessage("§cYou do not have permission to create kits.");
                    return true;
                }
                if (args.length < 1) {
                    player.sendMessage("§cUsage: /createkit <name> [cooldownSeconds]");
                    return true;
                }
                String kitName = args[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
                if (kitName.isEmpty()) {
                    player.sendMessage("§cInvalid kit name.");
                    return true;
                }
                long cooldown = 86400L;
                if (args.length >= 2) {
                    try {
                        cooldown = Math.max(0L, Long.parseLong(args[1]));
                    } catch (NumberFormatException ex) {
                        player.sendMessage("§cCooldown must be a number of seconds.");
                        return true;
                    }
                }
                List<ItemStack> items = new ArrayList<>();
                Material icon = Material.CHEST;
                for (ItemStack item : player.getInventory().getStorageContents()) {
                    if (item != null && item.getType() != Material.AIR) {
                        if (items.isEmpty()) icon = item.getType();
                        items.add(item.clone());
                    }
                }
                if (items.isEmpty()) {
                    player.sendMessage("§cYour inventory is empty.");
                    return true;
                }
                KitDefinition def = new KitDefinition(kitName, cooldown, icon, items);
                kits.put(kitName, def);
                persistKit(def);
                player.sendMessage("§aSaved kit §f" + kitName + " §a(" + items.size() + " items, cooldown " + cooldown + "s).");
                return true;
            }
            case "delkit" -> {
                if (!VanillaOpManager.isEffectiveOp(sender)
                        && !sender.hasPermission("badapple.delkit")
                        && !sender.hasPermission("badapple.admin")) {
                    sender.sendMessage("§cYou do not have permission to delete kits.");
                    return true;
                }
                if (args.length < 1) {
                    sender.sendMessage("§cUsage: /delkit <name>");
                    return true;
                }
                String key = args[0].toLowerCase(Locale.ROOT);
                if (kits.remove(key) == null) {
                    sender.sendMessage("§cKit '" + args[0] + "' does not exist.");
                    return true;
                }
                deletePersistedKit(key);
                sender.sendMessage("§aDeleted kit §f" + key + "§a.");
                return true;
            }
            case "kit" -> {
                if (args.length == 0) {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("Kits (" + kits.size() + "): " + String.join(", ", kits.keySet()));
                        return true;
                    }
                    if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.kit")) {
                        player.sendMessage("§cYou do not have permission to use kits.");
                        return true;
                    }
                    MenuNavigation.reset(player);
                    openKitsMenu(player);
                    return true;
                }
                String key = args[0].toLowerCase(Locale.ROOT);
                KitDefinition def = kits.get(key);
                if (def == null) {
                    sender.sendMessage("§cKit '" + args[0] + "' not found.");
                    return true;
                }
                if (args.length >= 2) {
                    if (!VanillaOpManager.isEffectiveOp(sender)
                            && !sender.hasPermission("badapple.kit.other")
                            && !sender.hasPermission("badapple.admin")) {
                        sender.sendMessage("§cYou do not have permission to give kits to other players.");
                        return true;
                    }
                    Player target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        sender.sendMessage("§cPlayer '" + args[1] + "' is not online.");
                        return true;
                    }
                    giveKitItems(target, def);
                    target.sendMessage("§aReceived kit §f" + def.name() + "§a.");
                    sender.sendMessage("§aGave kit §f" + def.name() + " §ato §f" + target.getName() + "§a.");
                    return true;
                }
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cUsage: /kit <name> <player>");
                    return true;
                }
                claimKit(player, def);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private void claimKit(Player player, KitDefinition def) {
        if (!canClaimKit(player, def)) {
            player.sendMessage("§cYou do not have permission to claim kit §f" + def.name() + "§c.");
            return;
        }
        long now = System.currentTimeMillis();
        long readyAt = groupManager.getKitReadyAt(player, def.name());
        if (readyAt > now && !VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.admin")) {
            player.sendMessage("§cKit §f" + def.name() + " §cis on cooldown for §f" + formatDuration((readyAt - now) / 1000L) + "§c.");
            return;
        }
        giveKitItems(player, def);
        if (def.cooldownSeconds() > 0L) {
            groupManager.setKitReadyAt(player, def.name(), now + def.cooldownSeconds() * 1000L);
        }
        player.sendMessage("§aClaimed kit §f" + def.name() + "§a!");
    }

    private static void giveKitItems(Player target, KitDefinition def) {
        for (ItemStack item : def.items()) {
            var overflow = target.getInventory().addItem(item.clone());
            overflow.values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
        }
    }

    public void openKitsMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new KitHolder(), 54, GUI_TITLE);
        ItemStack filler = GuiItemFactory.createGlassPane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < 54; i++) inv.setItem(i, filler);

        if (kits.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Kits Configured",
                    List.of("§7Admins can create one with", "§f/createkit <name> [cooldownSec]")));
        } else {
            int slot = 10;
            long now = System.currentTimeMillis();
            for (KitDefinition def : kits.values()) {
                if (slot >= 44) break;
                if (slot % 9 == 8) slot += 2;
                boolean allowed = canClaimKit(player, def);
                long readyAt = groupManager.getKitReadyAt(player, def.name());
                List<String> lore = new ArrayList<>();
                lore.add("§7Items: §f" + def.items().size());
                lore.add("§7Cooldown: §f" + (def.cooldownSeconds() <= 0 ? "None" : formatDuration(def.cooldownSeconds())));
                if (!allowed) {
                    lore.add("§cLocked (missing permission)");
                } else if (readyAt > now && !VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.admin")) {
                    lore.add("§eReady in: §f" + formatDuration((readyAt - now) / 1000L));
                } else {
                    lore.add("§aClick to claim!");
                }
                inv.setItem(slot++, GuiItemFactory.createItem(def.icon(), "§b" + def.name(), lore));
            }
        }
        if (MenuNavigation.hasBack(player)) {
            MenuNavigation.placeBackButton(inv, 49, player);
        } else {
            inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        }
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof KitHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, item)) return;
        if (event.getSlot() == 49) {
            player.closeInventory();
            return;
        }
        @SuppressWarnings("deprecation")
        String name = ChatColor.stripColor(item.getItemMeta().getDisplayName());
        if (name == null) return;
        KitDefinition def = kits.get(name.toLowerCase(Locale.ROOT));
        if (def != null) {
            claimKit(player, def);
            player.closeInventory();
        }
    }

    private static String formatDuration(long seconds) {
        if (seconds < 60) return seconds + "s";
        long mins = seconds / 60;
        long hrs = mins / 60;
        if (hrs > 0) return hrs + "h " + (mins % 60) + "m";
        return mins + "m " + (seconds % 60) + "s";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (args.length == 1 && ("kit".equals(cmd) || "delkit".equals(cmd))) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String key : kits.keySet()) {
                if (key.startsWith(prefix)) out.add(key);
            }
            return out;
        }
        if (args.length == 2 && "kit".equals(cmd)) {
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            return out;
        }
        return Collections.emptyList();
    }

    private static final class KitHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
