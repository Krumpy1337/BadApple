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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kit management and GUI (/kit, /kits, /createkit, /delkit) with Postgres cross-server sync.
 */
public final class KitManager implements CommandExecutor, TabCompleter, Listener {
    private static final String GUI_TITLE = "§8Server Kits";
    private static final Map<UUID, String> PENDING_CHAT = new ConcurrentHashMap<>();
    private static final List<Material> ICON_CYCLE = List.of(
            Material.CHEST, Material.IRON_SWORD, Material.DIAMOND_SWORD,
            Material.GOLDEN_APPLE, Material.ENDER_CHEST, Material.NETHERITE_CHESTPLATE, Material.BOW
    );

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING_CHAT.containsKey(player.getUniqueId());
    }

    public List<ItemStack> getKitItems(String kitName) {
        if (kitName == null) return Collections.emptyList();
        KitDefinition def = kits.get(kitName.trim().toLowerCase(Locale.ROOT));
        if (def == null) return Collections.emptyList();
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack it : def.items()) out.add(it.clone());
        return out;
    }

    public Set<String> getKitNames() {
        return Collections.unmodifiableSet(kits.keySet());
    }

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
                if ("studio".equals(key)) {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("§cOnly players can open Kit Studio.");
                        return true;
                    }
                    if (!VanillaOpManager.isEffectiveOp(player)
                            && !player.hasPermission("badapple.createkit")
                            && !player.hasPermission("badapple.admin")) {
                        player.sendMessage("§cYou do not have permission to open Kit Studio.");
                        return true;
                    }
                    MenuNavigation.reset(player);
                    if (args.length >= 2 && kits.containsKey(args[1].toLowerCase(Locale.ROOT))) {
                        openKitEditor(player, args[1].toLowerCase(Locale.ROOT));
                    } else {
                        openStudioList(player);
                    }
                    return true;
                }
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
        if (VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.createkit")
                || player.hasPermission("badapple.admin")) {
            inv.setItem(53, GuiItemFactory.createItem(Material.CRAFTING_TABLE, "§d✦ Kit Studio (Admin)",
                    List.of("§7Create, edit, and configure kits visually")));
        }
        player.openInventory(inv);
    }

    public void openStudioList(Player player) {
        Inventory inv = Bukkit.createInventory(new KitStudioHolder(), 54, "§8Kit Studio");
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        int idx = 0;
        for (KitDefinition def : kits.values()) {
            if (idx >= GuiItemFactory.CONTENT_SLOTS_54.length) break;
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[idx++], GuiItemFactory.createItem(def.icon(), "§b" + def.name(),
                    List.of("§7Items: §f" + def.items().size(),
                            "§7Cooldown: §f" + (def.cooldownSeconds() <= 0 ? "None" : formatDuration(def.cooldownSeconds())),
                            "§eLeft-click: Edit in Kit Studio",
                            "§cShift-right-click: Delete")));
        }
        inv.setItem(45, GuiItemFactory.createItem(Material.EMERALD, "§a+ Create New Kit",
                List.of("§7Prompts for a kit ID in chat")));
        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 49, player);
        else inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    public void openKitEditor(Player player, String kitName) {
        KitDefinition def = kits.get(kitName.toLowerCase(Locale.ROOT));
        if (def == null) { openStudioList(player); return; }
        Inventory inv = Bukkit.createInventory(new KitEditorHolder(def.name()), 54, "§8Kit Editor: " + def.name());
        for (int i = 0; i < Math.min(36, def.items().size()); i++) {
            inv.setItem(i, def.items().get(i).clone());
        }
        ItemStack bar = GuiItemFactory.createGlassPane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 36; i < 54; i++) inv.setItem(i, bar);

        inv.setItem(45, GuiItemFactory.createItem(def.icon(), "§bKit Icon: §f" + def.icon().name(),
                List.of("§7Click with an item on cursor to set icon", "§7Or click empty-handed to cycle")));
        inv.setItem(47, GuiItemFactory.createItem(Material.CLOCK, "§eCooldown: §f"
                        + (def.cooldownSeconds() <= 0 ? "None" : formatDuration(def.cooldownSeconds())),
                List.of("§7Left-click: Cycle preset", "§7Right-click: Type custom seconds")));
        inv.setItem(49, GuiItemFactory.createItem(Material.LIME_CONCRETE, "§a✔ Save Kit",
                List.of("§7Saves slots 1-36 to kits.yml & Postgres")));
        inv.setItem(51, GuiItemFactory.createItem(Material.CHEST, "§eImport From Inventory",
                List.of("§7Copies your storage inventory into the grid")));
        inv.setItem(53, GuiItemFactory.createBackButton("§7Return to Kit Studio"));
        player.openInventory(inv);
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        PENDING_CHAT.remove(event.getPlayer().getUniqueId());
    }

    @SuppressWarnings("deprecation")
    @EventHandler
    public void onStudioChat(org.bukkit.event.player.AsyncPlayerChatEvent event) {
        Player p = event.getPlayer();
        String mode = PENDING_CHAT.remove(p.getUniqueId());
        if (mode == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(msg)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (mode.startsWith("COOLDOWN:")) openKitEditor(p, mode.substring("COOLDOWN:".length()));
                else openStudioList(p);
            });
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("CREATE".equals(mode)) {
                String clean = msg.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
                if (clean.isEmpty() || kits.containsKey(clean)) {
                    p.sendMessage("§cInvalid or existing kit name.");
                    openStudioList(p);
                    return;
                }
                KitDefinition created = new KitDefinition(clean, 86400L, Material.CHEST, new ArrayList<>());
                kits.put(clean, created);
                persistKit(created);
                openKitEditor(p, clean);
            } else if (mode.startsWith("COOLDOWN:")) {
                String kitKey = mode.substring("COOLDOWN:".length());
                KitDefinition def = kits.get(kitKey);
                if (def == null) { openStudioList(p); return; }
                try {
                    long sec = Math.max(0L, Long.parseLong(msg));
                    KitDefinition updated = new KitDefinition(def.name(), sec, def.icon(), def.items());
                    kits.put(kitKey, updated);
                    persistKit(updated);
                } catch (NumberFormatException ex) {
                    p.sendMessage("§cInvalid number of seconds.");
                }
                openKitEditor(p, kitKey);
            }
        });
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();

        if (holder instanceof KitEditorHolder eh) {
            if (event.getClickedInventory() == top && event.getSlot() >= 36) {
                event.setCancelled(true);
            } else {
                if (event.isShiftClick() && event.getClickedInventory() != top) return;
                return;
            }
            KitDefinition def = kits.get(eh.kitName.toLowerCase(Locale.ROOT));
            if (def == null) { openStudioList(player); return; }
            int slot = event.getSlot();
            switch (slot) {
                case 45 -> {
                    ItemStack cursor = event.getCursor();
                    Material nextIcon;
                    if (cursor != null && cursor.getType() != Material.AIR && cursor.getType().isItem()) {
                        nextIcon = cursor.getType();
                    } else {
                        int idx = ICON_CYCLE.indexOf(def.icon());
                        nextIcon = ICON_CYCLE.get((idx + 1) % ICON_CYCLE.size());
                    }
                    KitDefinition updated = new KitDefinition(def.name(), def.cooldownSeconds(), nextIcon, collectGridItems(top));
                    kits.put(def.name().toLowerCase(Locale.ROOT), updated);
                    persistKit(updated);
                    openKitEditor(player, def.name());
                }
                case 47 -> {
                    List<ItemStack> items = collectGridItems(top);
                    if (event.getClick().isRightClick()) {
                        KitDefinition saved = new KitDefinition(def.name(), def.cooldownSeconds(), def.icon(), items);
                        kits.put(def.name().toLowerCase(Locale.ROOT), saved);
                        persistKit(saved);
                        PENDING_CHAT.put(player.getUniqueId(), "COOLDOWN:" + def.name().toLowerCase(Locale.ROOT));
                        player.closeInventory();
                        player.sendMessage("§eType custom cooldown in seconds (or §ccancel§e):");
                    } else {
                        long[] presets = {0L, 300L, 3600L, 43200L, 86400L, 604800L};
                        long nextCd = presets[0];
                        for (int i = 0; i < presets.length; i++) {
                            if (presets[i] == def.cooldownSeconds()) { nextCd = presets[(i + 1) % presets.length]; break; }
                        }
                        KitDefinition updated = new KitDefinition(def.name(), nextCd, def.icon(), items);
                        kits.put(def.name().toLowerCase(Locale.ROOT), updated);
                        persistKit(updated);
                        openKitEditor(player, def.name());
                    }
                }
                case 49 -> {
                    List<ItemStack> items = collectGridItems(top);
                    KitDefinition updated = new KitDefinition(def.name(), def.cooldownSeconds(), def.icon(), items);
                    kits.put(def.name().toLowerCase(Locale.ROOT), updated);
                    persistKit(updated);
                    player.sendMessage("§a✔ Saved kit §f" + def.name() + " §a(" + items.size() + " items).");
                }
                case 51 -> {
                    for (int i = 0; i < 36; i++) top.setItem(i, null);
                    int s = 0;
                    for (ItemStack it : player.getInventory().getStorageContents()) {
                        if (it != null && it.getType() != Material.AIR && s < 36) {
                            top.setItem(s++, it.clone());
                        }
                    }
                    player.sendMessage("§eImported your inventory into the grid. Click §aSave Kit §eto persist.");
                }
                case 53 -> openStudioList(player);
                default -> { }
            }
            return;
        }

        if (holder instanceof KitStudioHolder) {
            event.setCancelled(true);
            if (event.getClickedInventory() != top) return;
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return;
            if (MenuNavigation.handleBackClick(player, item)) return;
            int slot = event.getSlot();
            if (slot == 49) { player.closeInventory(); return; }
            if (slot == 45) {
                PENDING_CHAT.put(player.getUniqueId(), "CREATE");
                player.closeInventory();
                player.sendMessage("§eType the new kit ID in chat (or §ccancel§e):");
                return;
            }
            @SuppressWarnings("deprecation")
            String name = ChatColor.stripColor(item.getItemMeta().getDisplayName());
            if (name == null) return;
            String key = name.toLowerCase(Locale.ROOT);
            if (!kits.containsKey(key)) return;
            if (event.getClick().isShiftClick() && event.getClick().isRightClick()) {
                kits.remove(key);
                deletePersistedKit(key);
                player.sendMessage("§cDeleted kit §f" + key + "§c.");
                openStudioList(player);
            } else {
                MenuNavigation.navigate(player, "Kit Studio", () -> openStudioList(player), () -> openKitEditor(player, key));
            }
            return;
        }

        if (!(holder instanceof KitHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, item)) return;
        if (event.getSlot() == 49) {
            player.closeInventory();
            return;
        }
        if (event.getSlot() == 53 && (VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.createkit")
                || player.hasPermission("badapple.admin"))) {
            MenuNavigation.navigate(player, "Server Kits", () -> openKitsMenu(player), () -> openStudioList(player));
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

    private static List<ItemStack> collectGridItems(Inventory top) {
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < 36; i++) {
            ItemStack it = top.getItem(i);
            if (it != null && it.getType() != Material.AIR) items.add(it.clone());
        }
        return items;
    }

    private static final class KitStudioHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    private record KitEditorHolder(String kitName) implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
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
