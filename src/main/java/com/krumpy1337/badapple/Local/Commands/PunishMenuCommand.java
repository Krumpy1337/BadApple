package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import io.papermc.paper.ban.BanListType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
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
import org.bukkit.inventory.ItemStack;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Staff punishment GUI with local/network/offline player browser, duration & reason presets,
 * cross-server enforcement, and SQL audit history.
 */
public class PunishMenuCommand implements CommandExecutor, Listener, TabCompleter {
    public enum BrowserFilter { LOCAL, NETWORK, ALL }

    private record TargetIdentity(UUID uuid, String name, String group, boolean muted,
                                  boolean localOnline, boolean networkOnline, String serverName) {}

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final GroupMenuCommand groupMenuCommand;
    private final Map<UUID, BrowserFilter> playerFilters = new ConcurrentHashMap<>();
    private final Map<UUID, String> searchQueries = new ConcurrentHashMap<>();
    private final Set<UUID> pendingSearch = ConcurrentHashMap.newKeySet();

    public PunishMenuCommand(BadApple plugin, SqlStorage sqlStorage,
                             GroupManager groupManager, GroupMenuCommand groupMenuCommand) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.groupMenuCommand = groupMenuCommand;
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingSearch.contains(player.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pendingSearch.remove(id);
        playerFilters.remove(id);
        searchQueries.remove(id);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSearchChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (!pendingSearch.remove(player.getUniqueId())) return;
        event.setCancelled(true);
        String q = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(q)) {
            Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openPlayerMenu(player, 0); });
            return;
        }
        if ("clear".equalsIgnoreCase(q)) searchQueries.remove(player.getUniqueId());
        else {
            searchQueries.put(player.getUniqueId(), q);
            if (sqlStorage != null && sqlStorage.isEnabled()) {
                playerFilters.put(player.getUniqueId(), BrowserFilter.ALL);
            }
        }
        Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openPlayerMenu(player, 0); });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.punish")) {
            player.sendMessage("§cYou do not have permission to punish players.");
            return true;
        }
        if (args.length > 0) {
            TargetIdentity target = resolveTarget(args[0]);
            if (target == null) {
                player.sendMessage("§cPlayer '" + args[0] + "' has never been seen on this server/network.");
                return true;
            }
            MenuNavigation.reset(player);
            openActionMenu(player, target.name());
            return true;
        }
        MenuNavigation.reset(player);
        openPlayerMenu(player, 0);
        return true;
    }

    public void openPlayerMenu(Player player) {
        openPlayerMenu(player, 0);
    }

    public void openPlayerMenu(Player player, int page) {
        BrowserFilter filter = playerFilters.getOrDefault(player.getUniqueId(),
                sqlStorage != null && sqlStorage.isPostgres() ? BrowserFilter.NETWORK : BrowserFilter.LOCAL);
        String query = searchQueries.getOrDefault(player.getUniqueId(), "");

        if (filter != BrowserFilter.LOCAL && sqlStorage != null && sqlStorage.isEnabled()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                List<SqlStorage.KnownPlayerRecord> known = sqlStorage.listKnownPlayers(query, 150);
                List<TargetIdentity> items = new ArrayList<>();
                for (var rec : known) {
                    boolean local = Bukkit.getPlayer(rec.uuid()) != null;
                    boolean netOnline = local || rec.online();
                    if (filter == BrowserFilter.NETWORK && !netOnline) continue;
                    items.add(new TargetIdentity(rec.uuid(), rec.name(), rec.group(), rec.muted(),
                            local, netOnline, local ? ChatListener.resolveServerLabel(plugin) : rec.serverName()));
                }
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) renderPlayerMenu(player, page, filter, query, items);
                });
            });
            return;
        }

        List<TargetIdentity> localList = new ArrayList<>();
        String qLower = query.toLowerCase(Locale.ROOT);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!qLower.isEmpty() && !p.getName().toLowerCase(Locale.ROOT).contains(qLower)) continue;
            localList.add(new TargetIdentity(p.getUniqueId(), p.getName(), groupManager.getGroup(p),
                    groupManager.isMuted(p), true, true, ChatListener.resolveServerLabel(plugin)));
        }
        renderPlayerMenu(player, page, BrowserFilter.LOCAL, query, localList);
    }

    private void renderPlayerMenu(Player player, int page, BrowserFilter filter, String query, List<TargetIdentity> targets) {
        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) targets.size() / perPage));
        int currentPage = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inventory = Bukkit.createInventory(new PunishMenuHolder("PLAYERS", null, null, 0L, currentPage), 54, "§8Punish Menu");
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        if (targets.isEmpty()) {
            inventory.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo Matching Players",
                    List.of("§7Filter: §f" + filter.name(),
                            query.isEmpty() ? "§7Try switching filter below." : "§7Search: §f" + query)));
        } else {
            int start = currentPage * perPage;
            int end = Math.min(targets.size(), start + perPage);
            for (int i = start; i < end; i++) {
                TargetIdentity target = targets.get(i);
                String statusLine = target.localOnline()
                        ? "§a● Online Here"
                        : target.networkOnline()
                        ? "§b● Online on " + (target.serverName().isEmpty() ? "Network" : target.serverName())
                        : "§7● Offline";
                inventory.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], GuiItemFactory.createPlayerHead(
                        target.name(),
                        (target.networkOnline() ? "§a" : "§7") + target.name(),
                        List.of(
                                statusLine,
                                "§7Group: §f" + target.group(),
                                "§7Muted: " + (target.muted() ? "§cYes" : "§aNo"),
                                "§eClick to open actions."
                        )));
            }
        }

        inventory.setItem(45, GuiItemFactory.createItem(Material.HOPPER, "§bFilter: §e" + filter.name(),
                List.of("§7Cycle: LOCAL -> NETWORK -> ALL", "§eClick to switch filter.")));
        inventory.setItem(46, GuiItemFactory.createItem(Material.SPYGLASS,
                query.isEmpty() ? "§eSearch Player" : "§eSearch: §f" + query,
                List.of("§7Left-click: Search by name", "§cRight-click: Clear search")));
        if (currentPage > 0) inventory.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        MenuNavigation.placeBackButton(inventory, 48, player);
        inventory.setItem(49, GuiItemFactory.createCloseButton());
        if (currentPage + 1 < totalPages) inventory.setItem(53, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inventory);
    }

    public void openActionMenu(Player player, String targetName) {
        openActionMenu(player, targetName, false);
    }

    public void openActionMenuExternal(Player player, String targetName) {
        openActionMenu(player, targetName, true);
    }

    private void openActionMenu(Player player, String targetName, boolean external) {
        TargetIdentity target = resolveTarget(targetName);
        String display = target != null ? target.name() : targetName;
        boolean muted = target != null && target.muted();
        String status = target == null ? "§7Offline"
                : target.localOnline() ? "§aOnline Here"
                : target.networkOnline() ? "§bOnline on " + target.serverName()
                : "§7Offline";

        Inventory inventory = Bukkit.createInventory(new PunishMenuHolder("ACTION", display, null, 0L, external ? -1 : 0), 27, "§8Punish: " + display);
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        inventory.setItem(4, GuiItemFactory.createPlayerHead(display, "§b" + display,
                List.of("§7Status: " + status,
                        "§7Group: §f" + (target != null ? target.group() : "Unknown"),
                        "§7Muted: " + (muted ? "§cYes" : "§aNo"))));

        inventory.setItem(10, GuiItemFactory.createItem(Material.REDSTONE, "§cKick",
                Collections.singletonList("§7Kick this player across the network.")));
        inventory.setItem(11, GuiItemFactory.createItem(Material.IRON_AXE, "§4Ban",
                Collections.singletonList("§7Choose duration and reason (works offline).")));
        inventory.setItem(13, GuiItemFactory.createItem(muted ? Material.PAPER : Material.BOOK,
                muted ? "§aUnmute" : "§eMute",
                Collections.singletonList(muted ? "§7Allow this player to speak again." : "§7Choose duration and reason (works offline).")));
        inventory.setItem(15, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§dHistory",
                Collections.singletonList("§7View recent moderation audit log.")));
        inventory.setItem(16, GuiItemFactory.createItem(Material.NAME_TAG, "§bGroup Settings",
                Collections.singletonList("§7Open this player's group & rank tools.")));

        inventory.setItem(22, GuiItemFactory.createBackButton(
                external && MenuNavigation.hasBack(player)
                        ? "§7Return to §f" + MenuNavigation.peekLabel(player)
                        : "§7Return to player list."));
        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inventory);
    }

    private void openDurationMenu(Player player, String targetName, String action) {
        Inventory inv = Bukkit.createInventory(new PunishMenuHolder("DURATION", targetName, action, 0L, 0), 27,
                "§8" + action + " Duration: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.CLOCK, "§e15 Minutes", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(11, GuiItemFactory.createItem(Material.CLOCK, "§e1 Hour", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(12, GuiItemFactory.createItem(Material.CLOCK, "§61 Day", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(14, GuiItemFactory.createItem(Material.CLOCK, "§c7 Days", Collections.singletonList("§7Temporary " + action.toLowerCase())));
        inv.setItem(16, GuiItemFactory.createItem(Material.BEDROCK, "§4Permanent", Collections.singletonList("§cNo expiration")));
        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to player actions."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openReasonMenu(Player player, String targetName, String action, long durationMs) {
        Inventory inv = Bukkit.createInventory(new PunishMenuHolder("REASON", targetName, action, durationMs, 0), 27,
                "§8" + action + " Reason: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(10, GuiItemFactory.createItem(Material.PAPER, "§eSpam", Collections.singletonList("§7Chat flooding or advertising")));
        inv.setItem(11, GuiItemFactory.createItem(Material.PAPER, "§eToxicity", Collections.singletonList("§7Harassment or abuse")));
        inv.setItem(13, GuiItemFactory.createItem(Material.TNT, "§cGriefing", Collections.singletonList("§7Destroying player builds")));
        inv.setItem(15, GuiItemFactory.createItem(Material.DIAMOND_SWORD, "§4Cheating", Collections.singletonList("§7Unfair client modifications")));
        inv.setItem(16, GuiItemFactory.createItem(Material.BARRIER, "§cRule Violation", Collections.singletonList("§7General server rule violation")));
        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to duration picker."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openHistoryMenu(Player player, String targetName) {
        TargetIdentity target = resolveTarget(targetName);
        Inventory inv = Bukkit.createInventory(new PunishMenuHolder("HISTORY", targetName, null, 0L, 0), 54,
                "§8History: " + targetName);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        List<SqlStorage.PunishmentRecord> records = target != null
                ? groupManager.getPlayerPunishments(target.uuid(), 28)
                : Collections.emptyList();

        if (records.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.PAPER, "§7No Recorded History",
                    Collections.singletonList("§7No punishments logged in SQL storage.")));
        } else {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm");
            int max = Math.min(records.size(), GuiItemFactory.CONTENT_SLOTS_54.length);
            for (int i = 0; i < max; i++) {
                var rec = records.get(i);
                String exp = rec.expiresAt() <= 0 ? "Permanent" : fmt.format(new Date(rec.expiresAt()));
                inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(
                        "BAN".equals(rec.action()) ? Material.IRON_AXE : Material.BOOK,
                        "§e" + rec.action() + " §7(#" + rec.id() + ")",
                        List.of(
                                "§7By: §f" + rec.actorName(),
                                "§7Reason: §f" + (rec.reason().isEmpty() ? "None" : rec.reason()),
                                "§7When: §f" + fmt.format(new Date(rec.createdAt())),
                                "§7Expires: §f" + exp
                        )));
            }
        }

        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to " + targetName + "."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof PunishMenuHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack current = event.getCurrentItem();
        if (current == null || current.getType() == Material.AIR || !current.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(player, current)) return;

        int slot = event.getSlot();
        switch (holder.mode) {
            case "PLAYERS" -> {
                if (slot == 49) player.closeInventory();
                else if (slot == 45) {
                    BrowserFilter cur = playerFilters.getOrDefault(player.getUniqueId(), BrowserFilter.LOCAL);
                    BrowserFilter[] vals = BrowserFilter.values();
                    BrowserFilter next = vals[(cur.ordinal() + 1) % vals.length];
                    if (next != BrowserFilter.LOCAL && (sqlStorage == null || !sqlStorage.isEnabled())) {
                        next = BrowserFilter.LOCAL;
                    }
                    playerFilters.put(player.getUniqueId(), next);
                    openPlayerMenu(player, 0);
                } else if (slot == 46) {
                    if (event.getClick().isRightClick()) {
                        searchQueries.remove(player.getUniqueId());
                        openPlayerMenu(player, 0);
                    } else {
                        pendingSearch.add(player.getUniqueId());
                        player.closeInventory();
                        player.sendMessage("§eType a player name to search (or §fclear§e / §ccancel§e):");
                    }
                } else if (slot == 47 && holder.page > 0) openPlayerMenu(player, holder.page - 1);
                else if (slot == 53) openPlayerMenu(player, holder.page + 1);
                else if (current.getType() == Material.PLAYER_HEAD) {
                    @SuppressWarnings("deprecation")
                    String selected = ChatColor.stripColor(current.getItemMeta().getDisplayName());
                    openActionMenu(player, selected);
                }
            }
            case "ACTION" -> {
                String targetName = holder.targetName;
                if (slot == 22) {
                    if (holder.page == -1 && MenuNavigation.popBack(player)) return;
                    openPlayerMenu(player, 0);
                    return;
                }
                if (slot == 16) {
                    MenuNavigation.navigate(player, "Punish: " + targetName,
                            () -> {
                                if (holder.page == -1) openActionMenuExternal(player, targetName);
                                else openActionMenu(player, targetName);
                            },
                            () -> groupMenuCommand.openPlayerActionMenuExternal(player, targetName));
                    return;
                }
                if (slot == 15) { openHistoryMenu(player, targetName); return; }
                if (targetName == null || targetName.isEmpty()) return;

                TargetIdentity target = resolveTarget(targetName);
                if (target == null) {
                    player.sendMessage("§cPlayer '" + targetName + "' could not be resolved.");
                    return;
                }
                switch (slot) {
                    case 10 -> {
                        Player local = Bukkit.getPlayer(target.uuid());
                        if (local != null) {
                            local.kick(Component.text("You were kicked by " + player.getName(), NamedTextColor.RED));
                        } else if (sqlStorage != null && sqlStorage.isPostgres()) {
                            sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "moderation", target.name(),
                                    player.getUniqueId().toString(), player.getName(), "", "", "",
                                    "KICK|Kicked by " + player.getName());
                        } else {
                            player.sendMessage("§cPlayer is not online.");
                            return;
                        }
                        groupManager.recordPunishment(target.uuid(), target.name(), player.getName(),
                                "KICK", "Kicked by staff", 0L);
                        player.sendMessage("§aKicked §f" + target.name() + "§a.");
                        openPlayerMenu(player, 0);
                    }
                    case 11 -> openDurationMenu(player, target.name(), "BAN");
                    case 13 -> {
                        if (target.muted()) {
                            Player local = Bukkit.getPlayer(target.uuid());
                            if (local != null) {
                                groupManager.unmutePlayer(local, player.getName());
                                local.sendMessage(Component.text("You have been unmuted by " + player.getName() + ".", NamedTextColor.GREEN));
                            } else {
                                groupManager.setMutedByUuid(target.uuid(), false, 0L, target.name());
                                groupManager.recordPunishment(target.uuid(), target.name(), player.getName(), "UNMUTE", "", 0L);
                                publishModeration("UNMUTE", target.name(), player, "");
                            }
                            player.sendMessage("§aUnmuted §f" + target.name() + "§a.");
                            openActionMenu(player, target.name());
                        } else {
                            openDurationMenu(player, target.name(), "MUTE");
                        }
                    }
                    default -> { }
                }
            }
            case "DURATION" -> {
                if (slot == 22) { openActionMenu(player, holder.targetName); return; }
                long durationMs = switch (slot) {
                    case 10 -> TimeUnit.MINUTES.toMillis(15);
                    case 11 -> TimeUnit.HOURS.toMillis(1);
                    case 12 -> TimeUnit.DAYS.toMillis(1);
                    case 14 -> TimeUnit.DAYS.toMillis(7);
                    case 16 -> 0L;
                    default -> -1L;
                };
                if (durationMs >= 0L) openReasonMenu(player, holder.targetName, holder.action, durationMs);
            }
            case "REASON" -> {
                if (slot == 22) { openDurationMenu(player, holder.targetName, holder.action); return; }
                String reason = switch (slot) {
                    case 10 -> "Spam";
                    case 11 -> "Toxicity";
                    case 13 -> "Griefing";
                    case 15 -> "Cheating";
                    case 16 -> "Rule Violation";
                    default -> "";
                };
                if (reason.isEmpty()) return;
                executePunishment(player, holder.targetName, holder.action, holder.durationMs, reason);
            }
            case "HISTORY" -> {
                if (slot == 49) openActionMenu(player, holder.targetName);
            }
            default -> { }
        }
    }

    private void executePunishment(Player staff, String targetName, String action, long durationMs, String reason) {
        TargetIdentity target = resolveTarget(targetName);
        if (target == null) {
            staff.sendMessage("§cPlayer '" + targetName + "' could not be resolved.");
            openPlayerMenu(staff, 0);
            return;
        }
        String durLabel = durationMs <= 0 ? "Permanent" : formatDuration(durationMs);
        long expiresAt = durationMs > 0 ? System.currentTimeMillis() + durationMs : 0L;
        Date expiresDate = expiresAt > 0 ? new Date(expiresAt) : null;
        Player local = Bukkit.getPlayer(target.uuid());

        if ("BAN".equals(action)) {
            Bukkit.getBanList(BanListType.PROFILE).addBan(
                    Bukkit.createProfile(target.uuid(), target.name()),
                    reason + " (" + durLabel + ")", expiresDate, staff.getName());
            groupManager.recordPunishment(target.uuid(), target.name(), staff.getName(),
                    "BAN", reason, expiresAt);
            if (local != null) {
                local.kick(Component.text("Banned (" + durLabel + "): " + reason + "\nBy: " + staff.getName(), NamedTextColor.RED));
            } else {
                publishModeration("BAN", target.name(), staff, reason + " (" + durLabel + ")");
            }
            staff.sendMessage("§aBanned §f" + target.name() + " §7(" + durLabel + " - " + reason + ").");
            openPlayerMenu(staff, 0);
        } else if ("MUTE".equals(action)) {
            if (local != null) {
                groupManager.mutePlayer(local, staff.getName(), reason, durationMs);
                local.sendMessage(Component.text("You have been muted (" + durLabel + ") by " + staff.getName() + ": " + reason, NamedTextColor.RED));
            } else {
                groupManager.setMutedByUuid(target.uuid(), true, expiresAt, target.name());
                groupManager.recordPunishment(target.uuid(), target.name(), staff.getName(), "MUTE", reason, expiresAt);
                publishModeration("MUTE", target.name(), staff, reason + " (" + durLabel + ")");
            }
            staff.sendMessage("§eMuted §f" + target.name() + " §7(" + durLabel + " - " + reason + ").");
            openActionMenu(staff, target.name());
        }
    }

    private void publishModeration(String action, String targetName, Player staff, String detail) {
        if (sqlStorage == null || !sqlStorage.isPostgres()) return;
        sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "moderation", targetName,
                staff.getUniqueId().toString(), staff.getName(), "", "", "", action + "|" + detail);
    }

    private TargetIdentity resolveTarget(String name) {
        if (name == null || name.isBlank()) return null;
        Player local = Bukkit.getPlayerExact(name);
        if (local != null) {
            return new TargetIdentity(local.getUniqueId(), local.getName(), groupManager.getGroup(local),
                    groupManager.isMuted(local), true, true, ChatListener.resolveServerLabel(plugin));
        }
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            SqlStorage.StoredPlayer stored = sqlStorage.findPlayerByName(name);
            if (stored != null) {
                SqlStorage.PresenceRecord pres = sqlStorage.getPresence(stored.uuid());
                boolean netOnline = pres != null && pres.online() && (System.currentTimeMillis() - pres.updatedAt()) <= 90_000L;
                return new TargetIdentity(stored.uuid(), stored.name(), stored.group(), stored.muted(),
                        false, netOnline, pres != null ? pres.serverName() : "");
            }
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(name);
        if (offline != null) {
            String resolvedName = offline.getName() != null ? offline.getName() : name;
            return new TargetIdentity(offline.getUniqueId(), resolvedName,
                    groupManager.getGroupByUuid(offline.getUniqueId(), resolvedName),
                    false, false, false, "");
        }
        UUID offlineUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            return new TargetIdentity(offlineUuid, name, "Copper", false, false, false, "");
        }
        return null;
    }

    private String formatDuration(long ms) {
        long mins = TimeUnit.MILLISECONDS.toMinutes(ms);
        if (mins < 60) return mins + "m";
        long hours = TimeUnit.MILLISECONDS.toHours(ms);
        if (hours < 24) return hours + "h";
        return TimeUnit.MILLISECONDS.toDays(ms) + "d";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            Set<String> matches = new LinkedHashSet<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) matches.add(p.getName());
            }
            if (sqlStorage != null && sqlStorage.isEnabled()) {
                for (var rec : sqlStorage.listKnownPlayers(prefix, 25)) {
                    if (rec.name().toLowerCase(Locale.ROOT).startsWith(prefix)) matches.add(rec.name());
                }
            }
            return new ArrayList<>(matches);
        }
        return Collections.emptyList();
    }

    private static final class PunishMenuHolder implements InventoryHolder {
        private final String mode;
        private final String targetName;
        private final String action;
        private final long durationMs;
        private final int page;

        private PunishMenuHolder(String mode, String targetName, String action, long durationMs, int page) {
            this.mode = mode;
            this.targetName = targetName;
            this.action = action;
            this.durationMs = durationMs;
            this.page = page;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
