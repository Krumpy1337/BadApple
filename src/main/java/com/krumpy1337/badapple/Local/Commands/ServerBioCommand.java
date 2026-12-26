package com.krumpy1337.badapple.Local.Commands;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Signature Server List Bio (MOTD) & Max Player Slots customizer (/serverbio) and PaperServerListPingEvent handler.
 */
public final class ServerBioCommand implements CommandExecutor, Listener, TabCompleter {
    private static final int HALF_MOTD_PX = 127;
    public static final int[] PLAYER_SLOT_PRESETS = {20, 50, 100, 250, 500, 1000, 5000, 200000};
    private static final Map<UUID, PromptType> PENDING_PROMPTS = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final AdminPortalCommand adminPortal;

    public ServerBioCommand(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage, AdminPortalCommand adminPortal) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.adminPortal = adminPortal;
    }

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING_PROMPTS.containsKey(player.getUniqueId());
    }

    public void applyConfiguredMaxPlayersOnStartup() {
        int configured = plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers());
        int clamped = Math.max(1, Math.min(999_999, configured));
        if (Bukkit.getMaxPlayers() != clamped) {
            Bukkit.setMaxPlayers(clamped);
        }
    }

    public void setMaxPlayers(int count) {
        int clamped = Math.max(1, Math.min(999_999, count));
        plugin.getConfig().set("server-bio.max-players", clamped);
        plugin.saveConfig();
        Bukkit.setMaxPlayers(clamped);
        persistSetting("bio_max_players", String.valueOf(clamped));
        VerboseLogger.log("BIO", "Updated max-players to " + clamped);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            File props = new File("server.properties");
            if (!props.isFile()) return;
            try {
                List<String> lines = Files.readAllLines(props.toPath(), StandardCharsets.UTF_8);
                List<String> out = new ArrayList<>(lines.size() + 1);
                boolean updated = false;
                for (String line : lines) {
                    if (line.startsWith("max-players=")) {
                        out.add("max-players=" + clamped);
                        updated = true;
                    } else {
                        out.add(line);
                    }
                }
                if (!updated) out.add("max-players=" + clamped);
                Files.write(props.toPath(), out, StandardCharsets.UTF_8);
            } catch (Exception ignored) { }
        });
    }

    public void syncFromSql() {
        if (sqlStorage == null || !sqlStorage.isPostgres()) return;
        boolean changed = false;

        String enabled = sqlStorage.getSetting("bio_enabled");
        if (enabled != null) {
            boolean val = Boolean.parseBoolean(enabled);
            if (val != plugin.getConfig().getBoolean("server-bio.enabled", true)) {
                plugin.getConfig().set("server-bio.enabled", val);
                changed = true;
            }
        }
        String center = sqlStorage.getSetting("bio_center_lines");
        if (center != null) {
            boolean val = Boolean.parseBoolean(center);
            if (val != plugin.getConfig().getBoolean("server-bio.center-lines", true)) {
                plugin.getConfig().set("server-bio.center-lines", val);
                changed = true;
            }
        }
        String l1 = sqlStorage.getSetting("bio_line1");
        if (l1 != null && !l1.equals(plugin.getConfig().getString("server-bio.line1", ""))) {
            plugin.getConfig().set("server-bio.line1", l1);
            changed = true;
        }
        String l2 = sqlStorage.getSetting("bio_line2");
        if (l2 != null && !l2.equals(plugin.getConfig().getString("server-bio.line2", ""))) {
            plugin.getConfig().set("server-bio.line2", l2);
            changed = true;
        }
        String ml1 = sqlStorage.getSetting("bio_maint_line1");
        if (ml1 != null && !ml1.equals(plugin.getConfig().getString("server-bio.maintenance-line1", ""))) {
            plugin.getConfig().set("server-bio.maintenance-line1", ml1);
            changed = true;
        }
        String ml2 = sqlStorage.getSetting("bio_maint_line2");
        if (ml2 != null && !ml2.equals(plugin.getConfig().getString("server-bio.maintenance-line2", ""))) {
            plugin.getConfig().set("server-bio.maintenance-line2", ml2);
            changed = true;
        }
        String netCount = sqlStorage.getSetting("bio_use_network_count");
        if (netCount != null) {
            boolean val = Boolean.parseBoolean(netCount);
            if (val != plugin.getConfig().getBoolean("server-bio.use-network-online-count", true)) {
                plugin.getConfig().set("server-bio.use-network-online-count", val);
                changed = true;
            }
        }
        String maxP = sqlStorage.getSetting("bio_max_players");
        if (maxP != null) {
            try {
                int val = Math.max(1, Math.min(999_999, Integer.parseInt(maxP.trim())));
                if (val != plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers())) {
                    plugin.getConfig().set("server-bio.max-players", val);
                    Bukkit.getScheduler().runTask(plugin, () -> Bukkit.setMaxPlayers(val));
                    changed = true;
                }
            } catch (NumberFormatException ignored) { }
        }
        if (changed) {
            Bukkit.getScheduler().runTask(plugin, plugin::saveConfig);
        }
    }

    private void persistSetting(String key, String value) {
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.setSetting(key, value);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onServerListPing(PaperServerListPingEvent event) {
        int maxPlayers = Math.max(1, plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers()));
        event.setMaxPlayers(maxPlayers);

        event.getListedPlayers().removeIf(info -> {
            Player p = Bukkit.getPlayer(info.id());
            return p != null && VanishManager.isVanished(p);
        });

        int online = plugin.getConfig().getBoolean("server-bio.use-network-online-count", true)
                ? BadApple.getNetworkOnlinePlayers()
                : countLocalVisiblePlayers();
        event.setNumPlayers(online);

        if (!plugin.getConfig().getBoolean("server-bio.enabled", true)) return;

        boolean maint = plugin.getConfig().getBoolean("maintenance.enabled", false);
        String raw1 = plugin.getConfig().getString(maint ? "server-bio.maintenance-line1" : "server-bio.line1",
                "<gradient:#ff2e55:#ff9a3c><bold>✦ KRUMPY REALMS ✦</bold></gradient> &8⟨&b26.4&8⟩");
        String raw2 = plugin.getConfig().getString(maint ? "server-bio.maintenance-line2" : "server-bio.line2",
                "&7» &aSMP &8• &dQuests &8• &6Guilds &8• &bPets & Collectibles &7«");

        String l1 = replacePlaceholders(raw1, online, maxPlayers);
        String l2 = replacePlaceholders(raw2, online, maxPlayers);
        if (plugin.getConfig().getBoolean("server-bio.center-lines", true)) {
            l1 = centerMotdLine(l1);
            l2 = centerMotdLine(l2);
        }
        event.motd(TextUtil.parse(l1).append(Component.newline()).append(TextUtil.parse(l2)));
    }

    private int countLocalVisiblePlayers() {
        int count = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!VanishManager.isVanished(p)) count++;
        }
        return count;
    }

    private String replacePlaceholders(String raw, int online, int max) {
        if (raw == null) return "";
        return raw.replace("{online}", String.valueOf(online))
                .replace("{max}", String.valueOf(max))
                .replace("{server}", ChatListener.resolveServerLabel(plugin));
    }

    public static String centerMotdLine(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        int totalPx = measureMotdPixelWidth(raw);
        int toCompensate = HALF_MOTD_PX - (totalPx / 2);
        int spaces = Math.max(0, toCompensate / 4);
        return spaces == 0 ? raw : (" ".repeat(spaces) + raw);
    }

    private static int measureMotdPixelWidth(String s) {
        int px = 0;
        boolean bold = false;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < len) {
                char code = Character.toLowerCase(s.charAt(i + 1));
                if (code == 'x' && i + 13 < len) {
                    bold = false;
                    i += 13;
                    continue;
                }
                if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f') || code == 'r') {
                    bold = false;
                    i++;
                    continue;
                }
                if (code == 'l') {
                    bold = true;
                    i++;
                    continue;
                }
                if (code >= 'k' && code <= 'o') {
                    i++;
                    continue;
                }
            }
            if (c == '<') {
                int close = s.indexOf('>', i + 1);
                if (close > i) {
                    String tag = s.substring(i + 1, close).toLowerCase(Locale.ROOT).trim();
                    if ("bold".equals(tag) || "b".equals(tag)) bold = true;
                    else if ("/bold".equals(tag) || "/b".equals(tag) || "reset".equals(tag)) bold = false;
                    i = close;
                    continue;
                }
            }
            px += charWidthPx(c, bold) + 1;
        }
        return px;
    }

    private static int charWidthPx(char c, boolean bold) {
        int base = switch (c) {
            case 'i', '!', '.', ',', ':', ';', '|', '\'' -> 1;
            case 'l', '`' -> 2;
            case ' ', 't', 'I', '[', ']', '"', '*' -> 3;
            case 'f', 'k', '<', '>', '(', ')', '{', '}' -> 4;
            case '@', '~' -> 6;
            default -> 5;
        };
        return (bold && c != ' ') ? base + 1 : base;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!VanillaOpManager.isEffectiveOp(sender) && !sender.hasPermission("badapple.admin")
                && (!(sender instanceof Player p) || !groupManager.isAdminOrHigher(p))) {
            sender.sendMessage(Component.text("Admin rank required to customize server bio.", NamedTextColor.RED));
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "preview" -> {
                    sendBioPreview(sender, false);
                    return true;
                }
                case "center" -> {
                    boolean next = !plugin.getConfig().getBoolean("server-bio.center-lines", true);
                    plugin.getConfig().set("server-bio.center-lines", next);
                    plugin.saveConfig();
                    persistSetting("bio_center_lines", String.valueOf(next));
                    sender.sendMessage("§7MOTD line centering set to " + (next ? "§aON (Pixel-Centered)" : "§cOFF"));
                    return true;
                }
                case "maxplayers" -> {
                    if (args.length < 2) {
                        sender.sendMessage("§cUsage: /serverbio maxplayers <count>");
                        return true;
                    }
                    try {
                        int val = Integer.parseInt(args[1]);
                        setMaxPlayers(val);
                        sender.sendMessage("§aMax player slots set to §e" + Bukkit.getMaxPlayers() + "§a.");
                    } catch (NumberFormatException e) {
                        sender.sendMessage("§cInvalid player count.");
                    }
                    return true;
                }
                case "line1" -> {
                    if (args.length < 2) {
                        sender.sendMessage("§cUsage: /serverbio line1 <text>");
                        return true;
                    }
                    String text = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                    plugin.getConfig().set("server-bio.line1", text);
                    plugin.saveConfig();
                    persistSetting("bio_line1", text);
                    sendBioPreview(sender, false);
                    return true;
                }
                case "line2" -> {
                    if (args.length < 2) {
                        sender.sendMessage("§cUsage: /serverbio line2 <text>");
                        return true;
                    }
                    String text = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                    plugin.getConfig().set("server-bio.line2", text);
                    plugin.saveConfig();
                    persistSetting("bio_line2", text);
                    sendBioPreview(sender, false);
                    return true;
                }
                default -> { }
            }
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cConsole usage: /serverbio <preview|maxplayers <n>|line1 <text>|line2 <text>|center>");
            return true;
        }
        MenuNavigation.reset(player);
        openMenu(player);
        return true;
    }

    public void openMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new BioHolder(), 54, "§8Server Bio & Player Slots");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        boolean enabled = plugin.getConfig().getBoolean("server-bio.enabled", true);
        boolean centered = plugin.getConfig().getBoolean("server-bio.center-lines", true);
        boolean netCount = plugin.getConfig().getBoolean("server-bio.use-network-online-count", true);
        int maxPlayers = Math.max(1, plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers()));
        String l1 = plugin.getConfig().getString("server-bio.line1", "");
        String l2 = plugin.getConfig().getString("server-bio.line2", "");
        String ml1 = plugin.getConfig().getString("server-bio.maintenance-line1", "");
        String ml2 = plugin.getConfig().getString("server-bio.maintenance-line2", "");

        inv.setItem(4, GuiItemFactory.createItem(Material.PAINTING, "§6Server List Bio Overview", List.of(
                "§7Line 1: §r" + TextUtil.toLegacySection(l1),
                "§7Line 2: §r" + TextUtil.toLegacySection(l2),
                "§7Centered: " + (centered ? "§aPixel-Centered" : "§eLeft-Aligned") + " §7| Max Slots: §b" + maxPlayers,
                "§eClick to send live preview to chat.")));

        inv.setItem(10, GuiItemFactory.createItem(Material.NAME_TAG, "§eEdit Bio Line 1", List.of(
                "§7Current: §r" + TextUtil.toLegacySection(l1),
                "§7Placeholders: §f{online} {max} {server}",
                "§eClick to type in chat.")));

        inv.setItem(11, GuiItemFactory.createItem(Material.OAK_SIGN, "§eEdit Bio Line 2", List.of(
                "§7Current: §r" + TextUtil.toLegacySection(l2),
                "§7Supports §f& codes §7& §f<gradient:...>§7.",
                "§eClick to type in chat.")));

        inv.setItem(12, centered
                ? GuiItemFactory.createGlowingItem(Material.COMPASS, "§bAuto-Center Lines: §aON",
                List.of("§7Krumpy pixel-centered MOTD lines.", "§eClick to toggle left-aligned."))
                : GuiItemFactory.createItem(Material.COMPASS, "§bAuto-Center Lines: §cOFF",
                List.of("§7Left-aligned MOTD lines.", "§eClick to enable centering.")));

        inv.setItem(13, enabled
                ? GuiItemFactory.createGlowingItem(Material.LIME_DYE, "§aCustom Server Bio: §aON",
                List.of("§7Overrides server.properties/Velocity MOTD.", "§eClick to disable."))
                : GuiItemFactory.createItem(Material.GRAY_DYE, "§cCustom Server Bio: §cOFF",
                List.of("§7Using proxy default MOTD.", "§eClick to enable.")));

        inv.setItem(14, GuiItemFactory.createItem(Material.REDSTONE_TORCH, "§cMaintenance Line 1", List.of(
                "§7Current: §r" + TextUtil.toLegacySection(ml1),
                "§eClick to edit in chat.")));

        inv.setItem(15, GuiItemFactory.createItem(Material.IRON_BARS, "§cMaintenance Line 2", List.of(
                "§7Current: §r" + TextUtil.toLegacySection(ml2),
                "§eClick to edit in chat.")));

        inv.setItem(16, GuiItemFactory.createItem(Material.SPYGLASS, "§dPreview Maintenance Bio",
                List.of("§7Preview how the server list looks", "§7when maintenance mode is ON.", "§eClick to preview.")));

        // Row 2: Player Count Controls
        inv.setItem(19, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§bMax Player Slots: §e" + maxPlayers, List.of(
                "§7Left-click: §fType exact number in chat",
                "§7Right-click: §fCycle preset (20 -> 200,000)")));

        inv.setItem(20, GuiItemFactory.createItem(Material.RED_STAINED_GLASS_PANE, "§c-10 Player Slots",
                List.of("§7Left-click: §c-10", "§7Shift-click: §c-100")));

        inv.setItem(21, GuiItemFactory.createItem(Material.LIME_STAINED_GLASS_PANE, "§a+10 Player Slots",
                List.of("§7Left-click: §a+10", "§7Shift-click: §a+100")));

        inv.setItem(22, netCount
                ? GuiItemFactory.createGlowingItem(Material.BEACON, "§aNetwork Player Count: §aON",
                List.of("§7Shows total players across all", "§7connected Postgres servers.", "§eClick to show local server only."))
                : GuiItemFactory.createItem(Material.BEACON, "§eNetwork Player Count: §cOFF",
                List.of("§7Shows local server player count only.", "§eClick to enable network sum.")));

        // Row 3: 5 Signature Krumpy / BadApple Presets
        inv.setItem(29, GuiItemFactory.createItem(Material.NETHER_STAR, "§cPreset: Krumpy Realms Signature",
                List.of("§7Line 1: §c✦ KRUMPY REALMS ✦ §8⟨§b26.4§8⟩", "§7Line 2: §7» §aSMP §8• §dQuests §8• §6Guilds §8• §bPets §7«", "§eClick to apply.")));
        inv.setItem(30, GuiItemFactory.createItem(Material.APPLE, "§4Preset: BadApple Crimson Pulse",
                List.of("§7Line 1: §c🍎 BADAPPLE §8│ §fKRUMPY.XYZ §8[§71.8–26.4§8]", "§7Line 2: §c✦ §fCustom NPCs §8• §eStory Quests §8• §dCompanions", "§eClick to apply.")));
        inv.setItem(31, GuiItemFactory.createItem(Material.PRISMARINE_CRYSTALS, "§bPreset: Aurora Guilds & Quests",
                List.of("§7Cyan-emerald gradient banner + live player counter.", "§eClick to apply.")));
        inv.setItem(32, GuiItemFactory.createItem(Material.FIREWORK_ROCKET, "§6Preset: Golden Festival Event",
                List.of("§7Gold-amber event banner with 2x Coins & Party showcase.", "§eClick to apply.")));
        inv.setItem(33, GuiItemFactory.createItem(Material.PAPER, "§fPreset: Minimal Left-Aligned",
                List.of("§7Clean left-aligned Krumpy Realms banner.", "§eClick to apply.")));

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void sendBioPreview(CommandSender target, boolean maintenance) {
        int maxPlayers = Math.max(1, plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers()));
        int online = plugin.getConfig().getBoolean("server-bio.use-network-online-count", true)
                ? BadApple.getNetworkOnlinePlayers()
                : countLocalVisiblePlayers();
        String raw1 = plugin.getConfig().getString(maintenance ? "server-bio.maintenance-line1" : "server-bio.line1", "");
        String raw2 = plugin.getConfig().getString(maintenance ? "server-bio.maintenance-line2" : "server-bio.line2", "");
        String l1 = replacePlaceholders(raw1, online, maxPlayers);
        String l2 = replacePlaceholders(raw2, online, maxPlayers);
        if (plugin.getConfig().getBoolean("server-bio.center-lines", true)) {
            l1 = centerMotdLine(l1);
            l2 = centerMotdLine(l2);
        }
        target.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        target.sendMessage("§6§lServer List Preview §7(" + online + "/" + maxPlayers + (maintenance ? ", Maintenance" : "") + ")");
        target.sendMessage(TextUtil.parse(l1));
        target.sendMessage(TextUtil.parse(l2));
        target.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof BioHolder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        int curMax = Math.max(1, plugin.getConfig().getInt("server-bio.max-players", Bukkit.getMaxPlayers()));
        switch (slot) {
            case 4 -> {
                player.closeInventory();
                sendBioPreview(player, false);
            }
            case 10 -> prompt(player, PromptType.LINE1, "§eType new Server Bio Line 1 in chat (supports & codes & MiniMessage, or 'cancel'):");
            case 11 -> prompt(player, PromptType.LINE2, "§eType new Server Bio Line 2 in chat (supports & codes & MiniMessage, or 'cancel'):");
            case 12 -> {
                boolean next = !plugin.getConfig().getBoolean("server-bio.center-lines", true);
                plugin.getConfig().set("server-bio.center-lines", next);
                plugin.saveConfig();
                persistSetting("bio_center_lines", String.valueOf(next));
                openMenu(player);
            }
            case 13 -> {
                boolean next = !plugin.getConfig().getBoolean("server-bio.enabled", true);
                plugin.getConfig().set("server-bio.enabled", next);
                plugin.saveConfig();
                persistSetting("bio_enabled", String.valueOf(next));
                openMenu(player);
            }
            case 14 -> prompt(player, PromptType.MAINT1, "§eType new Maintenance Bio Line 1 in chat (or 'cancel'):");
            case 15 -> prompt(player, PromptType.MAINT2, "§eType new Maintenance Bio Line 2 in chat (or 'cancel'):");
            case 16 -> {
                player.closeInventory();
                sendBioPreview(player, true);
            }
            case 19 -> {
                if (event.getClick().isRightClick()) {
                    int next = nextSlotPreset(curMax);
                    setMaxPlayers(next);
                    player.sendMessage("§aMax player slots set to §e" + next + "§a.");
                    openMenu(player);
                } else {
                    prompt(player, PromptType.MAX_PLAYERS, "§eType exact Max Player Slots (e.g. §f1000§e or §f200000§e, or 'cancel'):");
                }
            }
            case 20 -> {
                int delta = event.getClick().isShiftClick() ? -100 : -10;
                setMaxPlayers(curMax + delta);
                openMenu(player);
            }
            case 21 -> {
                int delta = event.getClick().isShiftClick() ? 100 : 10;
                setMaxPlayers(curMax + delta);
                openMenu(player);
            }
            case 22 -> {
                boolean next = !plugin.getConfig().getBoolean("server-bio.use-network-online-count", true);
                plugin.getConfig().set("server-bio.use-network-online-count", next);
                plugin.saveConfig();
                persistSetting("bio_use_network_count", String.valueOf(next));
                openMenu(player);
            }
            case 29 -> applyPreset(player, true, "<gradient:#ff2e55:#ff9a3c><bold>✦ KRUMPY REALMS ✦</bold></gradient> &8⟨&b26.4&8⟩", "&7» &aSMP &8• &dQuests &8• &6Guilds &8• &bPets & Collectibles &7«");
            case 30 -> applyPreset(player, true, "<gradient:#ff1e42:#ff6b6b><bold>🍎 BADAPPLE</bold></gradient> &8│ &fKRUMPY.XYZ &8[&71.8–26.4&8]", "&c✦ &fCustom NPCs &8• &eStory Quests &8• &dCompanions &c✦");
            case 31 -> applyPreset(player, true, "<gradient:#33ccff:#55ff99><bold>⚡ KRUMPY NETWORK ⚡</bold></gradient>", "&bClans &8│ &aSurvival Worlds &8│ &6Live Events &8(&f{online}&7/&f{max}&8)");
            case 32 -> applyPreset(player, true, "<gradient:#ffcc00:#ff6600><bold>★ KRUMPY FESTIVAL ★</bold></gradient> &8⟨&e2x COINS&8⟩", "&6» &eLimited Collectibles &8• &fLobby Pets &8• &aParty Rewards &6«");
            case 33 -> applyPreset(player, false, "&c✦ &f&lKrumpy &8— &7Realms & Survival &8(&a{online}&7/&7{max}&8)", "&8▸ &bkrumpy.xyz &8│ &7SMP, Quests, Guilds & Friends");
            case 48 -> { if (adminPortal != null) adminPortal.openPortal(player); }
            case 49 -> player.closeInventory();
            default -> { }
        }
    }

    public static int nextSlotPreset(int current) {
        for (int preset : PLAYER_SLOT_PRESETS) {
            if (preset > current) return preset;
        }
        return PLAYER_SLOT_PRESETS[0];
    }

    private void applyPreset(Player player, boolean center, String l1, String l2) {
        plugin.getConfig().set("server-bio.enabled", true);
        plugin.getConfig().set("server-bio.center-lines", center);
        plugin.getConfig().set("server-bio.line1", l1);
        plugin.getConfig().set("server-bio.line2", l2);
        plugin.saveConfig();
        persistSetting("bio_enabled", "true");
        persistSetting("bio_center_lines", String.valueOf(center));
        persistSetting("bio_line1", l1);
        persistSetting("bio_line2", l2);
        player.sendMessage("§aApplied Server Bio preset!");
        sendBioPreview(player, false);
        openMenu(player);
    }

    private void prompt(Player player, PromptType type, String msg) {
        PENDING_PROMPTS.put(player.getUniqueId(), type);
        player.closeInventory();
        player.sendMessage(msg);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PromptType type = PENDING_PROMPTS.remove(player.getUniqueId());
        if (type == null) return;
        event.setCancelled(true);

        String trimmed = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("cancel".equalsIgnoreCase(trimmed)) {
                player.sendMessage("§eCancelled.");
                openMenu(player);
                return;
            }
            switch (type) {
                case LINE1 -> {
                    plugin.getConfig().set("server-bio.line1", trimmed);
                    plugin.saveConfig();
                    persistSetting("bio_line1", trimmed);
                }
                case LINE2 -> {
                    plugin.getConfig().set("server-bio.line2", trimmed);
                    plugin.saveConfig();
                    persistSetting("bio_line2", trimmed);
                }
                case MAINT1 -> {
                    plugin.getConfig().set("server-bio.maintenance-line1", trimmed);
                    plugin.saveConfig();
                    persistSetting("bio_maint_line1", trimmed);
                }
                case MAINT2 -> {
                    plugin.getConfig().set("server-bio.maintenance-line2", trimmed);
                    plugin.saveConfig();
                    persistSetting("bio_maint_line2", trimmed);
                }
                case MAX_PLAYERS -> {
                    try {
                        int val = Integer.parseInt(trimmed);
                        setMaxPlayers(val);
                        player.sendMessage("§aMax player slots updated to §e" + Bukkit.getMaxPlayers() + "§a.");
                    } catch (NumberFormatException e) {
                        player.sendMessage("§cInvalid integer. Example: 1000");
                    }
                }
            }
            openMenu(player);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PENDING_PROMPTS.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("preview", "maxplayers", "line1", "line2", "center")) {
                if (s.startsWith(p)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private enum PromptType {
        LINE1, LINE2, MAINT1, MAINT2, MAX_PLAYERS
    }

    private static final class BioHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }
}
