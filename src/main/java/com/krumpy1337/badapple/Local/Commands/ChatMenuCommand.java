package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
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
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Interactive /chatmenu GUI and subcommands for chat moderation, slowmode, word filtering, and MiniMessage styling.
 */
public final class ChatMenuCommand implements CommandExecutor, Listener, TabCompleter {
    private static final int[] SLOWMODE_STEPS = {0, 2, 3, 5, 10, 30};
    private static final List<String> SEPARATOR_PRESETS = List.of(" &a>> ", " &8» ", " &7: ", " &b→ ");
    private static final Map<UUID, PendingPrompt> PENDING_PROMPTS = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final ChatListener chatListener;
    private final AdminPortalCommand adminPortal;

    public ChatMenuCommand(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage,
                           ChatListener chatListener, AdminPortalCommand adminPortal) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.chatListener = chatListener;
        this.adminPortal = adminPortal;
    }

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING_PROMPTS.containsKey(player.getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!VanillaOpManager.isEffectiveOp(sender) && !sender.hasPermission("badapple.chat")
                && (!(sender instanceof Player p) || !groupManager.isAdminOrHigher(p))) {
            sender.sendMessage(Component.text("You do not have permission to manage chat.", NamedTextColor.RED));
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "clear" -> {
                    clearServerChat(sender.getName());
                    return true;
                }
                case "mute", "lock" -> {
                    boolean next = !plugin.getConfig().getBoolean("chat.muted", false);
                    setChatMuted(next, sender.getName());
                    return true;
                }
                case "slow", "slowmode" -> {
                    if (args.length < 2) {
                        sender.sendMessage(Component.text("Usage: /chatmenu slow <seconds|off>", NamedTextColor.RED));
                        return true;
                    }
                    int seconds;
                    if ("off".equalsIgnoreCase(args[1])) {
                        seconds = 0;
                    } else {
                        try {
                            seconds = Integer.parseInt(args[1]);
                        } catch (NumberFormatException e) {
                            sender.sendMessage(Component.text("Slowmode must be a number between 0 and 300.", NamedTextColor.RED));
                            return true;
                        }
                    }
                    if (seconds < 0 || seconds > 300) {
                        sender.sendMessage(Component.text("Slowmode must be between 0 and 300 seconds.", NamedTextColor.RED));
                        return true;
                    }
                    setSlowmode(seconds, sender.getName());
                    return true;
                }
                case "preview" -> {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("§cOnly players can preview chat formatting.");
                        return true;
                    }
                    player.sendMessage(Component.text("Preview: ", NamedTextColor.GRAY)
                            .append(chatListener.buildPreviewComponent(player)));
                    return true;
                }
                default -> { }
            }
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cConsole usage: /chatmenu <clear|mute|slow <seconds|off>>");
            return true;
        }
        MenuNavigation.reset(player);
        openMenu(player);
        return true;
    }

    public void openMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new ChatHolder("MAIN", 0), 54, "§8Chat Management & Styling");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        boolean muted = plugin.getConfig().getBoolean("chat.muted", false);
        int slow = plugin.getConfig().getInt("chat.slowmode-seconds", 0);
        boolean antiSpam = plugin.getConfig().getBoolean("chat.anti-spam", true);
        boolean mentions = plugin.getConfig().getBoolean("chat.mentions", true);
        boolean joinQuit = plugin.getConfig().getBoolean("messages.show-join-quit", true);
        boolean crossChat = plugin.getConfig().getBoolean("chat.cross-server", false);
        boolean allowColors = plugin.getConfig().getBoolean("chat.allow-player-colors", false);
        boolean showNicks = plugin.getConfig().getBoolean("chat.show-nicknames", true);
        List<String> blocked = plugin.getConfig().getStringList("chat.blocked-words");
        String tagFmt = plugin.getConfig().getString("chat.server-tag-format", "&8[&b{server}&8] ");
        String separator = plugin.getConfig().getString("chat.separator", " &a>> ");
        String nameColor = plugin.getConfig().getString("chat.name-color", "&f");
        String msgColor = plugin.getConfig().getString("chat.message-color", "&f");
        String joinTpl = plugin.getConfig().getString("messages.join", "&8[&a+&8] &f{player}");
        String quitTpl = plugin.getConfig().getString("messages.quit", "&8[&c-&8] &f{player}");

        // Slot 4: Overview & Live Preview
        inv.setItem(4, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§bChat Overview & Live Preview", List.of(
                "§7Server Tag: §f" + tagFmt,
                "§7Name Color: §f" + nameColor + " §7| Separator: §f" + separator,
                "§7Message Color: §f" + msgColor,
                "§7Slowmode: §e" + (slow <= 0 ? "OFF" : slow + "s") + " §7| Muted: " + (muted ? "§cYES" : "§aNO"),
                "§eClick to send a live preview to chat."
        )));

        // Row 1: Moderation & Protection
        inv.setItem(10, GuiItemFactory.createItem(Material.FEATHER, "§eClear Server Chat", List.of(
                "§7Clears chat for all online",
                "§7non-staff players.",
                "§eClick to clear chat now."
        )));

        inv.setItem(11, muted
                ? GuiItemFactory.createGlowingItem(Material.REDSTONE_BLOCK, "§cGlobal Chat Lock: §aON", List.of(
                        "§7Non-staff players cannot chat.",
                        "§7Synced via Postgres when enabled.",
                        "§eClick to unlock chat."))
                : GuiItemFactory.createItem(Material.LIME_DYE, "§aGlobal Chat Lock: §cOFF", List.of(
                        "§7Players can chat normally.",
                        "§eClick to lock global chat.")));

        inv.setItem(12, GuiItemFactory.createItem(Material.CLOCK,
                "§eSlowmode: " + (slow <= 0 ? "§cOFF" : "§a" + slow + "s"), List.of(
                        "§7Cooldown between messages for",
                        "§7non-staff players.",
                        "§eLeft-click to cycle (0/2/3/5/10/30s).",
                        "§bRight-click to enter custom seconds.")));

        inv.setItem(13, GuiItemFactory.createItem(Material.SHIELD,
                "§bAnti-Spam & Flood Guard: " + (antiSpam ? "§aON" : "§cOFF"), List.of(
                        "§7Blocks rapid flooding (<750ms) and",
                        "§7duplicate messages within 10s.",
                        "§eClick to toggle.")));

        inv.setItem(14, GuiItemFactory.createItem(Material.BARRIER,
                "§cBlocked Words Filter (§f" + blocked.size() + "§c)", List.of(
                        "§7Masks configured words/phrases",
                        "§7with asterisks automatically.",
                        "§eClick to manage blocked words.")));

        inv.setItem(15, GuiItemFactory.createItem(Material.BELL,
                "§e@Mentions & Ping Sound: " + (mentions ? "§aON" : "§cOFF"), List.of(
                        "§7Plays a subtle chime when a",
                        "§7player is mentioned with @Name.",
                        "§eClick to toggle.")));

        inv.setItem(16, GuiItemFactory.createItem(joinQuit ? Material.OAK_SIGN : Material.DARK_OAK_SIGN,
                "§aJoin/Quit Announcements: " + (joinQuit ? "§aON" : "§cOFF"), List.of(
                        "§7Controls server join & quit",
                        "§7broadcast messages.",
                        "§eClick to toggle.")));

        // Row 2: Styling & Formatting
        inv.setItem(19, GuiItemFactory.createItem(crossChat ? Material.ECHO_SHARD : Material.GRAY_DYE,
                "§bCross-Server Chat: " + (crossChat ? "§aON" : "§cOFF"), List.of(
                        "§7Relays global chat across all",
                        "§7Postgres-linked servers.",
                        "§eClick to toggle.")));

        inv.setItem(20, GuiItemFactory.createItem(Material.NAME_TAG, "§bServer Tag Format", List.of(
                "§7Current: §f" + tagFmt,
                "§7Supports & codes, MiniMessage,",
                "§7and {server} placeholder.",
                "§eLeft-click to edit in chat.",
                "§bRight-click to reset to default.")));

        inv.setItem(21, GuiItemFactory.createItem(Material.COMPARATOR, "§aChat Separator", List.of(
                "§7Current: §f\"" + separator + "§f\"",
                "§eLeft-click to cycle presets.",
                "§bRight-click to enter custom text.")));

        inv.setItem(22, GuiItemFactory.createItem(Material.CYAN_DYE, "§dName & Message Colors", List.of(
                "§7Name Color: §f" + nameColor,
                "§7Message Color: §f" + msgColor,
                "§eLeft-click to set Name Color.",
                "§bRight-click to set Message Color.")));

        inv.setItem(23, GuiItemFactory.createItem(Material.GLOW_INK_SAC,
                "§dAllow All Player Colors: " + (allowColors ? "§aON" : "§cOFF"), List.of(
                        "§7Lets all players use & colors",
                        "§7and safe <gradient> tags.",
                        "§7(badapple.chat.color always allows.)",
                        "§eClick to toggle.")));

        inv.setItem(24, GuiItemFactory.createItem(Material.BOOK,
                "§eShow Nicknames in Chat: " + (showNicks ? "§aON" : "§cOFF"), List.of(
                        "§7Uses player display nicknames",
                        "§7instead of raw usernames.",
                        "§eClick to toggle.")));

        inv.setItem(25, GuiItemFactory.createItem(Material.PAPER, "§aJoin & Quit Templates", List.of(
                "§7Join: §f" + joinTpl,
                "§7Quit: §f" + quitTpl,
                "§eLeft-click to edit Join message.",
                "§bRight-click to edit Quit message.")));

        // Row 3: One-Click Style Presets
        inv.setItem(29, GuiItemFactory.createItem(Material.APPLE, "§aPreset: BadApple Classic", List.of(
                "§7Tag: §8[&b{server}&8] §7| Sep: §a>>",
                "§eClick to apply.")));

        inv.setItem(30, GuiItemFactory.createItem(Material.QUARTZ, "§fPreset: Modern Minimal", List.of(
                "§7Tag: §8(&7{server}&8) §7| Sep: §8» §7(gray text)",
                "§eClick to apply.")));

        inv.setItem(31, GuiItemFactory.createItem(Material.AMETHYST_SHARD, "§dPreset: Neon Gradient", List.of(
                "§7MiniMessage cyan-violet server tag",
                "§7with aqua §b» §7separator.",
                "§eClick to apply.")));

        inv.setItem(32, GuiItemFactory.createItem(Material.WRITTEN_BOOK, "§ePreset: Clean Colon", List.of(
                "§7Tag: §7[{server}] §7| Name: §e&e §7| Sep: §7:",
                "§eClick to apply.")));

        inv.setItem(33, GuiItemFactory.createItem(Material.SPONGE, "§cReset Styling to Defaults", List.of(
                "§7Restores default server tag, separator,",
                "§7colors, and join/quit templates.",
                "§eClick to reset.")));

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());

        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openWordsMenu(Player player, int page) {
        List<String> words = new ArrayList<>(plugin.getConfig().getStringList("chat.blocked-words"));
        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil(words.size() / (double) perPage));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new ChatHolder("WORDS", safePage), 54,
                "§8Blocked Words Filter (" + (safePage + 1) + "/" + totalPages + ")");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = safePage * perPage;
        for (int i = 0; i < perPage && start + i < words.size(); i++) {
            String w = words.get(start + i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(
                    Material.PAPER, "§c" + w, List.of("§7Click to remove from filter.")));
        }

        if (safePage > 0) {
            inv.setItem(45, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        }
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to Chat Menu."));
        inv.setItem(53, GuiItemFactory.createItem(Material.EMERALD, "§a+ Add Blocked Word",
                List.of("§7Type a word or phrase in chat", "§7to add to the filter.")));
        if (safePage + 1 < totalPages) {
            inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        }

        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof ChatHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        int slot = event.getSlot();
        if ("WORDS".equals(holder.mode)) {
            if (slot == 49) { openMenu(player); return; }
            if (slot == 45 && holder.page > 0) { openWordsMenu(player, holder.page - 1); return; }
            if (slot == 51) { openWordsMenu(player, holder.page + 1); return; }
            if (slot == 53) {
                prompt(player, PromptType.ADD_WORD, "§eType the word or phrase to block in chat (or 'cancel'):");
                return;
            }
            for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
                if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot) {
                    int idx = holder.page * GuiItemFactory.CONTENT_SLOTS_54.length + i;
                    List<String> words = new ArrayList<>(plugin.getConfig().getStringList("chat.blocked-words"));
                    if (idx >= 0 && idx < words.size()) {
                        String removed = words.remove(idx);
                        plugin.getConfig().set("chat.blocked-words", words);
                        plugin.saveConfig();
                        player.sendMessage("§aRemoved §f" + removed + " §afrom blocked words.");
                        openWordsMenu(player, holder.page);
                    }
                    return;
                }
            }
            return;
        }

        boolean right = event.getClick() == ClickType.RIGHT || event.getClick() == ClickType.SHIFT_RIGHT;
        switch (slot) {
            case 4 -> {
                player.sendMessage(Component.text("Chat Preview: ", NamedTextColor.GRAY)
                        .append(chatListener.buildPreviewComponent(player)));
            }
            case 10 -> {
                clearServerChat(player.getName());
                openMenu(player);
            }
            case 11 -> {
                boolean next = !plugin.getConfig().getBoolean("chat.muted", false);
                setChatMuted(next, player.getName());
                openMenu(player);
            }
            case 12 -> {
                if (right) {
                    prompt(player, PromptType.SLOWMODE, "§eEnter slowmode seconds (0-300, or 'cancel'):");
                } else {
                    int cur = plugin.getConfig().getInt("chat.slowmode-seconds", 0);
                    int next = SLOWMODE_STEPS[0];
                    for (int i = 0; i < SLOWMODE_STEPS.length; i++) {
                        if (SLOWMODE_STEPS[i] > cur) {
                            next = SLOWMODE_STEPS[i];
                            break;
                        }
                    }
                    setSlowmode(next, player.getName());
                    openMenu(player);
                }
            }
            case 13 -> {
                boolean next = !plugin.getConfig().getBoolean("chat.anti-spam", true);
                plugin.getConfig().set("chat.anti-spam", next);
                plugin.saveConfig();
                player.sendMessage("§7Anti-spam guard set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 14 -> openWordsMenu(player, 0);
            case 15 -> {
                boolean next = !plugin.getConfig().getBoolean("chat.mentions", true);
                plugin.getConfig().set("chat.mentions", next);
                plugin.saveConfig();
                player.sendMessage("§7@Mentions sound set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 16 -> {
                boolean next = !plugin.getConfig().getBoolean("messages.show-join-quit", true);
                plugin.getConfig().set("messages.show-join-quit", next);
                plugin.saveConfig();
                player.sendMessage("§7Join/Quit announcements set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 19 -> {
                boolean next = !plugin.getConfig().getBoolean("chat.cross-server", false);
                plugin.getConfig().set("chat.cross-server", next);
                plugin.saveConfig();
                if (sqlStorage != null && sqlStorage.isPostgres()) {
                    sqlStorage.setSetting("cross_server_chat", String.valueOf(next));
                }
                player.sendMessage("§7Cross-server chat set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 20 -> {
                if (right) {
                    plugin.getConfig().set("chat.server-tag-format", "&8[&b{server}&8] ");
                    plugin.saveConfig();
                    player.sendMessage("§aReset server tag format to default.");
                    openMenu(player);
                } else {
                    prompt(player, PromptType.SERVER_TAG,
                            "§eEnter new server tag format using §f{server} §e(supports & and MiniMessage, or 'cancel'):");
                }
            }
            case 21 -> {
                if (right) {
                    prompt(player, PromptType.SEPARATOR,
                            "§eEnter new chat separator (supports & and MiniMessage, or 'cancel'):");
                } else {
                    String cur = plugin.getConfig().getString("chat.separator", " &a>> ");
                    int idx = SEPARATOR_PRESETS.indexOf(cur);
                    String next = SEPARATOR_PRESETS.get((idx + 1) % SEPARATOR_PRESETS.size());
                    plugin.getConfig().set("chat.separator", next);
                    plugin.saveConfig();
                    player.sendMessage(Component.text("Chat separator set to: ", NamedTextColor.GREEN)
                            .append(TextUtil.parse(next)));
                    openMenu(player);
                }
            }
            case 22 -> {
                if (right) {
                    prompt(player, PromptType.MESSAGE_COLOR,
                            "§eEnter default message color (e.g. §f&f§e, §f&7§e, §f<gray>§e, or 'cancel'):");
                } else {
                    prompt(player, PromptType.NAME_COLOR,
                            "§eEnter default name color (e.g. §f&f§e, §f&e§e, §f<aqua>§e, or 'cancel'):");
                }
            }
            case 23 -> {
                boolean next = !plugin.getConfig().getBoolean("chat.allow-player-colors", false);
                plugin.getConfig().set("chat.allow-player-colors", next);
                plugin.saveConfig();
                player.sendMessage("§7Allow all player colors set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 24 -> {
                boolean next = !plugin.getConfig().getBoolean("chat.show-nicknames", true);
                plugin.getConfig().set("chat.show-nicknames", next);
                plugin.saveConfig();
                player.sendMessage("§7Show nicknames in chat set to " + (next ? "§aON" : "§cOFF"));
                openMenu(player);
            }
            case 25 -> {
                if (right) {
                    prompt(player, PromptType.QUIT_TEMPLATE,
                            "§eEnter Quit template using §f{player} §e(or 'cancel'):");
                } else {
                    prompt(player, PromptType.JOIN_TEMPLATE,
                            "§eEnter Join template using §f{player} §e(or 'cancel'):");
                }
            }
            case 29 -> applyPreset(player, "BadApple Classic", "&8[&b{server}&8] ", "&f", " &a>> ", "&f");
            case 30 -> applyPreset(player, "Modern Minimal", "&8(&7{server}&8) ", "&f", " &8» ", "&7");
            case 31 -> applyPreset(player, "Neon Gradient",
                    "<dark_gray>[<gradient:#00e5ff:#7c4dff>{server}</gradient>]</dark_gray> ",
                    "&f", " <aqua>»</aqua> ", "&f");
            case 32 -> applyPreset(player, "Clean Colon", "&7[{server}] ", "&e", "&7: ", "&f");
            case 33 -> {
                plugin.getConfig().set("chat.server-tag-format", "&8[&b{server}&8] ");
                plugin.getConfig().set("chat.name-color", "&f");
                plugin.getConfig().set("chat.separator", " &a>> ");
                plugin.getConfig().set("chat.message-color", "&f");
                plugin.getConfig().set("messages.join", "&8[&a+&8] &f{player}");
                plugin.getConfig().set("messages.quit", "&8[&c-&8] &f{player}");
                plugin.saveConfig();
                player.sendMessage("§aReset all chat & join/quit styling to defaults.");
                openMenu(player);
            }
            case 48 -> {
                if (adminPortal != null && groupManager.isAdminOrHigher(player)) {
                    adminPortal.openPortal(player);
                }
            }
            case 49 -> player.closeInventory();
            default -> { }
        }
    }

    private void applyPreset(Player player, String name, String tagFmt, String nameColor, String separator, String msgColor) {
        plugin.getConfig().set("chat.server-tag-format", tagFmt);
        plugin.getConfig().set("chat.name-color", nameColor);
        plugin.getConfig().set("chat.separator", separator);
        plugin.getConfig().set("chat.message-color", msgColor);
        plugin.saveConfig();
        player.sendMessage("§aApplied chat preset: §e" + name);
        player.sendMessage(Component.text("Preview: ", NamedTextColor.GRAY)
                .append(chatListener.buildPreviewComponent(player)));
        openMenu(player);
    }

    private void prompt(Player player, PromptType type, String message) {
        PENDING_PROMPTS.put(player.getUniqueId(), new PendingPrompt(type));
        player.closeInventory();
        player.sendMessage(message);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingPrompt prompt = PENDING_PROMPTS.remove(player.getUniqueId());
        if (prompt == null) return;
        event.setCancelled(true);

        String raw = event.getMessage();
        String trimmed = raw.trim();
        if ("cancel".equalsIgnoreCase(trimmed)) {
            player.sendMessage("§eCancelled.");
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (prompt.type == PromptType.ADD_WORD) openWordsMenu(player, 0);
                else openMenu(player);
            });
            return;
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            switch (prompt.type) {
                case SLOWMODE -> {
                    try {
                        int sec = Integer.parseInt(trimmed);
                        if (sec < 0 || sec > 300) {
                            player.sendMessage("§cSlowmode must be between 0 and 300 seconds.");
                        } else {
                            setSlowmode(sec, player.getName());
                        }
                    } catch (NumberFormatException e) {
                        player.sendMessage("§cInvalid number.");
                    }
                    openMenu(player);
                }
                case ADD_WORD -> {
                    if (!trimmed.isEmpty()) {
                        List<String> words = new ArrayList<>(plugin.getConfig().getStringList("chat.blocked-words"));
                        String normalized = trimmed.toLowerCase(Locale.ROOT);
                        if (!words.contains(normalized)) {
                            words.add(normalized);
                            plugin.getConfig().set("chat.blocked-words", words);
                            plugin.saveConfig();
                            player.sendMessage("§aAdded §f" + normalized + " §ato blocked words.");
                        } else {
                            player.sendMessage("§eThat word is already blocked.");
                        }
                    }
                    openWordsMenu(player, 0);
                }
                case SERVER_TAG -> {
                    plugin.getConfig().set("chat.server-tag-format", raw);
                    plugin.saveConfig();
                    player.sendMessage(Component.text("Updated server tag format: ", NamedTextColor.GREEN)
                            .append(TextUtil.parse(raw.replace("{server}", chatListener.resolveDisplayServerName()))));
                    openMenu(player);
                }
                case SEPARATOR -> {
                    String sep = raw.contains(" ") ? raw : (" " + raw + " ");
                    plugin.getConfig().set("chat.separator", sep);
                    plugin.saveConfig();
                    player.sendMessage(Component.text("Updated chat separator: ", NamedTextColor.GREEN)
                            .append(TextUtil.parse(sep)));
                    openMenu(player);
                }
                case NAME_COLOR -> {
                    plugin.getConfig().set("chat.name-color", trimmed);
                    plugin.saveConfig();
                    player.sendMessage("§aUpdated name color to §f" + trimmed);
                    openMenu(player);
                }
                case MESSAGE_COLOR -> {
                    plugin.getConfig().set("chat.message-color", trimmed);
                    plugin.saveConfig();
                    player.sendMessage("§aUpdated message color to §f" + trimmed);
                    openMenu(player);
                }
                case JOIN_TEMPLATE -> {
                    plugin.getConfig().set("messages.join", raw);
                    plugin.saveConfig();
                    player.sendMessage(Component.text("Updated join template: ", NamedTextColor.GREEN)
                            .append(TextUtil.parse(raw.replace("{player}", player.getName()))));
                    openMenu(player);
                }
                case QUIT_TEMPLATE -> {
                    plugin.getConfig().set("messages.quit", raw);
                    plugin.saveConfig();
                    player.sendMessage(Component.text("Updated quit template: ", NamedTextColor.GREEN)
                            .append(TextUtil.parse(raw.replace("{player}", player.getName()))));
                    openMenu(player);
                }
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PENDING_PROMPTS.remove(event.getPlayer().getUniqueId());
    }

    private void clearServerChat(String actorName) {
        Component blank = Component.empty();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (groupManager.isStaff(online) || online.hasPermission("badapple.bypass")) continue;
            for (int i = 0; i < 100; i++) {
                online.sendMessage(blank);
            }
        }
        Bukkit.broadcast(Component.text("Chat was cleared by ", NamedTextColor.YELLOW)
                .append(Component.text(actorName, NamedTextColor.WHITE))
                .append(Component.text(".", NamedTextColor.YELLOW)));
    }

    private void setChatMuted(boolean muted, String actorName) {
        plugin.getConfig().set("chat.muted", muted);
        plugin.saveConfig();
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.setSetting("chat_muted", String.valueOf(muted));
        }
        Bukkit.broadcast(muted
                ? Component.text("Global chat has been locked by " + actorName + ".", NamedTextColor.RED)
                : Component.text("Global chat has been unlocked by " + actorName + ".", NamedTextColor.GREEN));
    }

    private void setSlowmode(int seconds, String actorName) {
        plugin.getConfig().set("chat.slowmode-seconds", seconds);
        plugin.saveConfig();
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.setSetting("chat_slowmode_seconds", String.valueOf(seconds));
        }
        Bukkit.broadcast(seconds <= 0
                ? Component.text("Chat slowmode has been disabled by " + actorName + ".", NamedTextColor.GREEN)
                : Component.text("Chat slowmode set to " + seconds + "s by " + actorName + ".", NamedTextColor.YELLOW));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("clear", "mute", "slow", "preview")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        if (args.length == 2 && ("slow".equalsIgnoreCase(args[0]) || "slowmode".equalsIgnoreCase(args[0]))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("off", "2", "3", "5", "10", "30")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private enum PromptType {
        SLOWMODE,
        ADD_WORD,
        SERVER_TAG,
        SEPARATOR,
        NAME_COLOR,
        MESSAGE_COLOR,
        JOIN_TEMPLATE,
        QUIT_TEMPLATE
    }

    private record PendingPrompt(PromptType type) {}

    private static final class ChatHolder implements InventoryHolder {
        private final String mode;
        private final int page;

        private ChatHolder(String mode, int page) {
            this.mode = mode;
            this.page = page;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
