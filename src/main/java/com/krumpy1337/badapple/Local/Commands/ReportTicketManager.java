package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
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
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cross-server /report, /helpop, and /tickets Staff Ticket Queue GUI.
 */
public final class ReportTicketManager implements CommandExecutor, Listener, TabCompleter {
    private static final long COOLDOWN_MS = 20_000L;

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final PlayerProfileMenu profileMenu;
    private final PunishMenuCommand punishMenu;
    private final NamespacedKey ticketIdKey;
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> pendingResolveNote = new ConcurrentHashMap<>();

    public ReportTicketManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager,
                               PlayerProfileMenu profileMenu, PunishMenuCommand punishMenu) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.profileMenu = profileMenu;
        this.punishMenu = punishMenu;
        this.ticketIdKey = new NamespacedKey(plugin, "ticket_id");
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingResolveNote.containsKey(player.getUniqueId());
    }

    public boolean hasTicketAccess(CommandSender sender) {
        if (VanillaOpManager.isEffectiveOp(sender) || sender.hasPermission("badapple.tickets")) return true;
        return sender instanceof Player p && groupManager.isStaff(p);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pendingResolveNote.remove(id);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onResolveChat(AsyncPlayerChatEvent event) {
        Player staff = event.getPlayer();
        Long ticketId = pendingResolveNote.remove(staff.getUniqueId());
        if (ticketId == null) return;
        event.setCancelled(true);
        String note = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(note)) {
            Bukkit.getScheduler().runTask(plugin, () -> { if (staff.isOnline()) openTicketDetail(staff, ticketId); });
            return;
        }
        resolveTicket(staff, ticketId, note);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }

        String name = command.getName().toLowerCase(Locale.ROOT);
        if ("tickets".equals(name)) {
            if (!hasTicketAccess(player)) {
                player.sendMessage("§cStaff only: you do not have permission to view tickets.");
                return true;
            }
            MenuNavigation.reset(player);
            openQueue(player, false, 0);
            return true;
        }

        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cTicket system requires SQL storage to be enabled.");
            return true;
        }

        long now = System.currentTimeMillis();
        Long prev = cooldowns.get(player.getUniqueId());
        if (prev != null && (now - prev) < COOLDOWN_MS && !hasTicketAccess(player)) {
            long wait = Math.max(1L, (COOLDOWN_MS - (now - prev)) / 1000L);
            player.sendMessage("§cPlease wait " + wait + "s before submitting another ticket.");
            return true;
        }

        if ("report".equals(name)) {
            if (args.length < 2) {
                player.sendMessage("§cUsage: /report <player> <reason>");
                return true;
            }
            String targetName = args[0];
            String reason = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
            submitTicket(player, "REPORT", targetName, reason);
            return true;
        }

        if ("helpop".equals(name)) {
            if (args.length < 1) {
                player.sendMessage("§cUsage: /helpop <question or issue>");
                return true;
            }
            String reason = String.join(" ", args);
            submitTicket(player, "HELPOP", "", reason);
            return true;
        }
        return false;
    }

    private void submitTicket(Player reporter, String kind, String targetName, String reason) {
        cooldowns.put(reporter.getUniqueId(), System.currentTimeMillis());
        String server = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            long id = sqlStorage.createTicket(kind, reporter.getUniqueId(), reporter.getName(), targetName, server, reason);
            if (id <= 0L) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (reporter.isOnline()) reporter.sendMessage("§cCould not submit ticket.");
                });
                return;
            }
            String relayPayload = "OPEN|" + id + "|" + kind + "|" + reporter.getName() + "|" + targetName + "|" + server + "|" + reason;
            if (sqlStorage.isPostgres()) {
                sqlStorage.publishChat(server, "ticket", "", reporter.getUniqueId().toString(), reporter.getName(),
                        "", "", "", relayPayload);
            }
            var discord = com.krumpy1337.badapple.Local.Management.DiscordBridge.getInstance();
            if (discord != null) {
                discord.sendTicketCreated(kind, id, reporter.getName(), targetName, server, reason);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (reporter.isOnline()) {
                    reporter.sendMessage("§a✔ Ticket #" + id + " submitted! Online staff have been notified.");
                }
                notifyLocalStaff(id, kind, reporter.getName(), targetName, server, reason);
            });
        });
    }

    public void handleRelay(SqlStorage.ChatRecord rec) {
        if (rec == null || rec.message() == null) return;
        String[] parts = rec.message().split("\\|", 7);
        if (parts.length < 2) return;
        String op = parts[0];
        if ("OPEN".equals(op) && parts.length >= 7) {
            long id = parseLong(parts[1], 0L);
            Bukkit.getScheduler().runTask(plugin, () ->
                    notifyLocalStaff(id, parts[2], parts[3], parts[4], parts[5], parts[6]));
        } else if ("RESOLVE".equals(op) && parts.length >= 5) {
            long id = parseLong(parts[1], 0L);
            String targetReporter = parts[2];
            String actor = parts[3];
            String note = parts[4];
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player reporter = Bukkit.getPlayerExact(targetReporter);
                if (reporter != null) {
                    reporter.sendMessage(Component.text("[Tickets] ", NamedTextColor.AQUA)
                            .append(Component.text("Ticket #" + id + " was resolved by " + actor + ": ", NamedTextColor.GREEN))
                            .append(Component.text(note, NamedTextColor.WHITE)));
                }
            });
        }
    }

    private void notifyLocalStaff(long id, String kind, String reporter, String target, String server, String reason) {
        Component msg = Component.text("[" + kind + " #" + id + "] ", "REPORT".equals(kind) ? NamedTextColor.RED : NamedTextColor.AQUA, TextDecoration.BOLD)
                .append(Component.text(reporter, NamedTextColor.YELLOW))
                .append(Component.text(" (" + server + ")", NamedTextColor.GRAY));
        if (target != null && !target.isBlank()) {
            msg = msg.append(Component.text(" -> ", NamedTextColor.GRAY)).append(Component.text(target, NamedTextColor.RED));
        }
        msg = msg.append(Component.text(": " + reason + " ", NamedTextColor.WHITE))
                .append(Component.text("[Open Queue]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/tickets"))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to open /tickets", NamedTextColor.GRAY))));

        for (Player p : Bukkit.getOnlinePlayers()) {
            if (hasTicketAccess(p)) {
                p.sendMessage(msg);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.4f);
            }
        }
    }

    public void openQueue(Player staff, boolean includeResolved, int page) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            staff.sendMessage("§cTicket queue requires SQL storage.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.TicketRecord> tickets = sqlStorage.loadTickets(includeResolved, 100);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!staff.isOnline()) return;
                int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
                int totalPages = Math.max(1, (int) Math.ceil((double) tickets.size() / perPage));
                int current = Math.max(0, Math.min(page, totalPages - 1));

                Inventory inv = Bukkit.createInventory(new TicketHolder("QUEUE", 0L, includeResolved, current),
                        54, "§8Staff Ticket Queue (" + tickets.size() + ")");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                if (tickets.isEmpty()) {
                    inv.setItem(22, GuiItemFactory.createItem(Material.LIME_DYE, "§aNo Active Tickets",
                            Collections.singletonList("§7All player reports & helpop requests are clear!")));
                } else {
                    SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm");
                    int start = current * perPage;
                    int end = Math.min(tickets.size(), start + perPage);
                    for (int i = start; i < end; i++) {
                        SqlStorage.TicketRecord t = tickets.get(i);
                        Material mat = switch (t.status()) {
                            case "RESOLVED" -> Material.LIME_CONCRETE;
                            case "CLAIMED" -> Material.YELLOW_CONCRETE;
                            default -> "REPORT".equals(t.kind()) ? Material.RED_CONCRETE : Material.LIGHT_BLUE_CONCRETE;
                        };
                        List<String> lore = new ArrayList<>();
                        lore.add("§7Type: §f" + t.kind() + " §8| §7Status: §e" + t.status());
                        lore.add("§7From: §e" + t.reporterName() + " §8(" + t.serverName() + ")");
                        if (!t.targetName().isEmpty()) lore.add("§7Target: §c" + t.targetName());
                        lore.add("§7Reason: §f" + t.reason());
                        if (!t.claimedBy().isEmpty()) lore.add("§7Claimed by: §a" + t.claimedBy());
                        if (!t.resolution().isEmpty()) lore.add("§7Note: §f" + t.resolution());
                        lore.add("§7When: §8" + fmt.format(new Date(t.createdAt())));
                        lore.add("§eClick to manage ticket.");

                        ItemStack item = GuiItemFactory.createItem(mat, "§bTicket #" + t.id() + " §7- " + t.reporterName(), lore);
                        ItemMeta meta = item.getItemMeta();
                        if (meta != null) {
                            meta.getPersistentDataContainer().set(ticketIdKey, PersistentDataType.LONG, t.id());
                            item.setItemMeta(meta);
                        }
                        inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], item);
                    }
                }

                inv.setItem(45, GuiItemFactory.createItem(includeResolved ? Material.LIME_DYE : Material.GRAY_DYE,
                        includeResolved ? "§aShowing Resolved: §aON" : "§7Showing Resolved: §cOFF",
                        Collections.singletonList("§eClick to toggle resolved tickets.")));
                if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
                MenuNavigation.placeBackButton(inv, 48, staff);
                inv.setItem(49, GuiItemFactory.createCloseButton());
                if (current + 1 < totalPages) inv.setItem(53, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                staff.openInventory(inv);
            });
        });
    }

    private void openTicketDetail(Player staff, long ticketId) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.TicketRecord t = sqlStorage.getTicket(ticketId);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!staff.isOnline()) return;
                if (t == null) {
                    staff.sendMessage("§cTicket #" + ticketId + " not found.");
                    openQueue(staff, false, 0);
                    return;
                }
                Inventory inv = Bukkit.createInventory(new TicketHolder("DETAIL", ticketId, false, 0),
                        27, "§8Ticket #" + ticketId);
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                List<String> info = new ArrayList<>();
                info.add("§7Type: §f" + t.kind() + " §8| §7Status: §e" + t.status());
                info.add("§7Reporter: §e" + t.reporterName() + " §8(" + t.serverName() + ")");
                if (!t.targetName().isEmpty()) info.add("§7Target: §c" + t.targetName());
                info.add("§7Reason: §f" + t.reason());
                if (!t.claimedBy().isEmpty()) info.add("§7Claimed by: §a" + t.claimedBy());
                if (!t.resolution().isEmpty()) info.add("§7Resolution: §f" + t.resolution());
                inv.setItem(4, GuiItemFactory.createItem(Material.PAPER, "§bTicket #" + t.id(), info));

                inv.setItem(10, GuiItemFactory.createItem(Material.NAME_TAG, "§eClaim Ticket",
                        Collections.singletonList("§7Mark this ticket as claimed by you.")));

                String localServer = ChatListener.resolveServerLabel(plugin);
                boolean sameServer = localServer.equalsIgnoreCase(t.serverName());
                inv.setItem(11, GuiItemFactory.createItem(Material.ENDER_PEARL,
                        sameServer ? "§aTeleport to Reporter" : "§bJump to " + t.serverName(),
                        Collections.singletonList(sameServer
                                ? "§7Teleport to §f" + t.reporterName()
                                : "§7Connect via Velocity to §f" + t.serverName())));

                if (!t.targetName().isEmpty()) {
                    inv.setItem(13, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§bInspect " + t.targetName(),
                            Collections.singletonList("§7Open target's staff /profile.")));
                    inv.setItem(14, GuiItemFactory.createItem(Material.IRON_AXE, "§cPunish " + t.targetName(),
                            Collections.singletonList("§7Open target's /punishmenu.")));
                }

                inv.setItem(16, GuiItemFactory.createItem(Material.LIME_CONCRETE, "§aResolve Ticket",
                        List.of("§7Left-click: Quick resolve", "§eRight-click: Resolve with chat note")));

                inv.setItem(22, GuiItemFactory.createBackButton("§7Return to ticket queue."));
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                staff.openInventory(inv);
            });
        });
    }

    private void resolveTicket(Player staff, long ticketId, String note) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.TicketRecord t = sqlStorage.getTicket(ticketId);
            if (t == null) return;
            sqlStorage.updateTicket(ticketId, "RESOLVED",
                    t.claimedBy().isEmpty() ? staff.getName() : t.claimedBy(), note);
            if (sqlStorage.isPostgres()) {
                sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "ticket", t.reporterName(),
                        staff.getUniqueId().toString(), staff.getName(), "", "", "",
                        "RESOLVE|" + ticketId + "|" + t.reporterName() + "|" + staff.getName() + "|" + note);
            }
            var discord = com.krumpy1337.badapple.Local.Management.DiscordBridge.getInstance();
            if (discord != null) {
                discord.sendTicketResolved(ticketId, staff.getName(), t.reporterName(), note);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (staff.isOnline()) {
                    staff.sendMessage("§a✔ Resolved Ticket #" + ticketId + ".");
                    openQueue(staff, false, 0);
                }
                Player localRep = Bukkit.getPlayerExact(t.reporterName());
                if (localRep != null) {
                    localRep.sendMessage(Component.text("[Tickets] ", NamedTextColor.AQUA)
                            .append(Component.text("Ticket #" + ticketId + " was resolved by " + staff.getName() + ": ", NamedTextColor.GREEN))
                            .append(Component.text(note, NamedTextColor.WHITE)));
                }
            });
        });
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player staff)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof TicketHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR || !clicked.hasItemMeta()) return;
        if (MenuNavigation.handleBackClick(staff, clicked)) return;

        int slot = event.getSlot();
        if ("QUEUE".equals(holder.view)) {
            if (slot == 49) staff.closeInventory();
            else if (slot == 45) openQueue(staff, !holder.includeResolved, 0);
            else if (slot == 47 && holder.page > 0) openQueue(staff, holder.includeResolved, holder.page - 1);
            else if (slot == 53) openQueue(staff, holder.includeResolved, holder.page + 1);
            else {
                Long id = clicked.getItemMeta().getPersistentDataContainer().get(ticketIdKey, PersistentDataType.LONG);
                if (id != null && id > 0L) openTicketDetail(staff, id);
            }
            return;
        }

        if ("DETAIL".equals(holder.view)) {
            if (slot == 22) {
                openQueue(staff, false, 0);
                return;
            }
            long id = holder.ticketId;
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                SqlStorage.TicketRecord t = sqlStorage.getTicket(id);
                if (t == null) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!staff.isOnline()) return;
                    switch (slot) {
                        case 10 -> {
                            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                                sqlStorage.updateTicket(id, "CLAIMED", staff.getName(), t.resolution());
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    staff.sendMessage("§eClaimed Ticket #" + id + ".");
                                    openTicketDetail(staff, id);
                                });
                            });
                        }
                        case 11 -> {
                            String localServer = ChatListener.resolveServerLabel(plugin);
                            if (localServer.equalsIgnoreCase(t.serverName())) {
                                Player rep = Bukkit.getPlayerExact(t.reporterName());
                                if (rep != null) {
                                    staff.teleport(rep.getLocation());
                                    staff.sendMessage("§aTeleported to §f" + rep.getName() + "§a.");
                                    staff.closeInventory();
                                } else {
                                    staff.sendMessage("§cReporter is not online on this server.");
                                }
                            } else if (plugin.isVelocityProxy() && !t.serverName().isEmpty()) {
                                staff.closeInventory();
                                try {
                                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                                    DataOutputStream out = new DataOutputStream(b);
                                    out.writeUTF("Connect");
                                    out.writeUTF(t.serverName().toLowerCase(Locale.ROOT));
                                    staff.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
                                } catch (Exception ignored) { }
                            }
                        }
                        case 13 -> {
                            if (!t.targetName().isEmpty()) {
                                MenuNavigation.navigate(staff, "Ticket #" + id,
                                        () -> openTicketDetail(staff, id),
                                        () -> profileMenu.openProfileByName(staff, t.targetName()));
                            }
                        }
                        case 14 -> {
                            if (!t.targetName().isEmpty()) {
                                MenuNavigation.navigate(staff, "Ticket #" + id,
                                        () -> openTicketDetail(staff, id),
                                        () -> punishMenu.openActionMenuExternal(staff, t.targetName()));
                            }
                        }
                        case 16 -> {
                            if (event.getClick().isRightClick()) {
                                pendingResolveNote.put(staff.getUniqueId(), id);
                                staff.closeInventory();
                                staff.sendMessage("§eType resolution note for Ticket #" + id + " (or §ccancel§e):");
                            } else {
                                resolveTicket(staff, id, "Handled by " + staff.getName());
                            }
                        }
                        default -> { }
                    }
                });
            });
        }
    }

    private static long parseLong(String s, long fallback) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return fallback; }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if ("report".equalsIgnoreCase(command.getName()) && args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(p.getName());
            }
            return out;
        }
        return Collections.emptyList();
    }

    private static final class TicketHolder implements InventoryHolder {
        private final String view;
        private final long ticketId;
        private final boolean includeResolved;
        private final int page;

        private TicketHolder(String view, long ticketId, boolean includeResolved, int page) {
            this.view = view;
            this.ticketId = ticketId;
            this.includeResolved = includeResolved;
            this.page = page;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
