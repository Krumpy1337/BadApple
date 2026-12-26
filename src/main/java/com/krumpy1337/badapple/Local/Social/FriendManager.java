package com.krumpy1337.badapple.Local.Social;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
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
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cross-server Friends system (/friend, /f) with GUI, online server presence, and server-jump support.
 */
public final class FriendManager implements CommandExecutor, Listener, TabCompleter {
    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final AchievementManager achievementManager;
    private final NamespacedKey friendUuidKey;
    private final NamespacedKey friendServerKey;
    private final Map<UUID, Boolean> pendingAddPrompt = new ConcurrentHashMap<>();
    private final Map<UUID, Runnable> backCallbacks = new ConcurrentHashMap<>();

    public FriendManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager, AchievementManager achievementManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.achievementManager = achievementManager;
        this.friendUuidKey = new NamespacedKey(plugin, "friend_uuid");
        this.friendServerKey = new NamespacedKey(plugin, "friend_server");
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingAddPrompt.containsKey(player.getUniqueId());
    }

    public void notifyPresence(Player player, boolean joining) {
        if (player == null || sqlStorage == null || !sqlStorage.isEnabled()) return;
        String server = ChatListener.resolveServerLabel(plugin);
        sqlStorage.upsertPresence(player.getUniqueId(), player.getName(), server, joining);
        if (sqlStorage.isPostgres()) {
            sqlStorage.publishChat(server, "social", "", player.getUniqueId().toString(), player.getName(),
                    "", "", "", "FRIEND_PRESENCE|" + player.getUniqueId() + "|" + player.getName() + "|" + (joining ? "JOIN" : "QUIT") + "|" + server);
        }
        // Also notify local friends on same server
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.FriendRecord> list = sqlStorage.getFriendsFor(player.getUniqueId());
            if (list.isEmpty()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (SqlStorage.FriendRecord rec : list) {
                    if (!"ACCEPTED".equalsIgnoreCase(rec.status())) continue;
                    Player f = Bukkit.getPlayer(rec.friendUuid());
                    if (f != null && f.isOnline()) {
                        f.sendMessage(Component.text("Friends » ", NamedTextColor.GREEN)
                                .append(Component.text(player.getName(), NamedTextColor.AQUA))
                                .append(Component.text(joining ? " joined " + server + "." : " went offline.", NamedTextColor.GRAY)));
                    }
                }
            });
        });
    }

    public void handleSocialRelay(SqlStorage.ChatRecord rec) {
        if (rec == null || rec.message() == null) return;
        String[] parts = rec.message().split("\\|", 5);
        if (parts.length < 3) return;
        switch (parts[0]) {
            case "FRIEND_REQ" -> {
                UUID targetId = safeUuid(parts[1]);
                Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
                if (target != null && target.isOnline()) {
                    Bukkit.getScheduler().runTask(plugin, () -> sendFriendRequestPrompt(target, parts[2]));
                }
            }
            case "FRIEND_ACC" -> {
                UUID targetId = safeUuid(parts[1]);
                Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
                if (target != null && target.isOnline()) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        target.sendMessage("§aFriends » §b" + parts[2] + " §aaccepted your friend request!");
                        achievementManager.award(target, "first_friend");
                    });
                }
            }
            case "FRIEND_PRESENCE" -> {
                if (parts.length < 5) return;
                UUID actorId = safeUuid(parts[1]);
                String actorName = parts[2];
                boolean joining = "JOIN".equals(parts[3]);
                String srv = parts[4];
                if (actorId == null) return;
                List<SqlStorage.FriendRecord> list = sqlStorage.getFriendsFor(actorId);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    for (SqlStorage.FriendRecord fr : list) {
                        if (!"ACCEPTED".equalsIgnoreCase(fr.status())) continue;
                        Player online = Bukkit.getPlayer(fr.friendUuid());
                        if (online != null && online.isOnline()) {
                            online.sendMessage(Component.text("Friends » ", NamedTextColor.GREEN)
                                    .append(Component.text(actorName, NamedTextColor.AQUA))
                                    .append(Component.text(joining ? " joined " + srv + "." : " went offline.", NamedTextColor.GRAY)));
                        }
                    }
                });
            }
            default -> { }
        }
    }

    private void sendFriendRequestPrompt(Player target, String fromName) {
        Component msg = Component.text("Friends » ", NamedTextColor.GREEN)
                .append(Component.text(fromName, NamedTextColor.AQUA))
                .append(Component.text(" sent you a friend request! ", NamedTextColor.GRAY))
                .append(Component.text("[✔ Accept]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/f accept " + fromName))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to accept", NamedTextColor.GREEN))))
                .append(Component.text(" "))
                .append(Component.text("[✖ Deny]", NamedTextColor.RED, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/f deny " + fromName))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to decline", NamedTextColor.RED))));
        target.sendMessage(msg);
        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
    }

    public void openFriendsGui(Player player, boolean pendingView, Runnable onBack) {
        if (onBack != null) backCallbacks.put(player.getUniqueId(), onBack);
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cFriends require SQL storage to be enabled.");
            return;
        }

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.FriendRecord> all = sqlStorage.getFriendsFor(player.getUniqueId());
            List<FriendView> accepted = new ArrayList<>();
            List<FriendView> incoming = new ArrayList<>();
            for (SqlStorage.FriendRecord r : all) {
                SqlStorage.PresenceRecord pres = sqlStorage.getPresence(r.friendUuid());
                boolean online = pres != null && pres.online() && (System.currentTimeMillis() - pres.updatedAt() < 600_000L);
                String srv = pres != null ? pres.serverName() : "";
                String name = (r.friendName() == null || r.friendName().isBlank())
                        ? (pres != null ? pres.name() : r.friendUuid().toString().substring(0, 8))
                        : r.friendName();
                FriendView fv = new FriendView(r.friendUuid(), name, online, srv, r.requesterUuid());
                if ("ACCEPTED".equalsIgnoreCase(r.status())) {
                    accepted.add(fv);
                } else if (!r.requesterUuid().equals(player.getUniqueId())) {
                    incoming.add(fv);
                }
            }
            accepted.sort(Comparator.comparing(FriendView::online).reversed().thenComparing(FriendView::name, String.CASE_INSENSITIVE_ORDER));

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new FriendHolder(pendingView), 54,
                        pendingView ? "§8Friends §7» §ePending Requests" : "§8Friends List §7(" + accepted.size() + ")");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                List<FriendView> source = pendingView ? incoming : accepted;
                int[] slots = GuiItemFactory.CONTENT_SLOTS_54;
                if (source.isEmpty()) {
                    inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER,
                            pendingView ? "§7No Pending Requests" : "§7No Friends Yet",
                            List.of(pendingView ? "§7You're all caught up!" : "§eUse /f add <player> or click Add Friend below.")));
                } else {
                    for (int i = 0; i < source.size() && i < slots.length; i++) {
                        FriendView fv = source.get(i);
                        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                        if (head.getItemMeta() instanceof SkullMeta sm) {
                            OfflinePlayer off = Bukkit.getOfflinePlayer(fv.uuid());
                            sm.setOwningPlayer(off);
                            if (pendingView) {
                                sm.setDisplayName("§e" + fv.name());
                                sm.setLore(List.of("§7Sent you a friend request.", "", "§aLeft-click: Accept", "§cRight-click: Decline"));
                            } else {
                                sm.setDisplayName((fv.online() ? "§a● " : "§7● ") + fv.name());
                                List<String> lore = new ArrayList<>();
                                lore.add(fv.online() ? "§aOnline §7on §b" + (fv.server().isBlank() ? "Network" : fv.server()) : "§7Offline");
                                lore.add("");
                                if (fv.online() && plugin.isVelocityProxy() && !fv.server().isBlank()) {
                                    lore.add("§eLeft-click: §fJump to " + fv.server());
                                }
                                lore.add("§cShift-Right-click: §fRemove Friend");
                                sm.setLore(lore);
                            }
                            sm.getPersistentDataContainer().set(friendUuidKey, PersistentDataType.STRING, fv.uuid().toString());
                            if (!fv.server().isBlank()) {
                                sm.getPersistentDataContainer().set(friendServerKey, PersistentDataType.STRING, fv.server());
                            }
                            head.setItemMeta(sm);
                        }
                        inv.setItem(slots[i], head);
                    }
                }

                inv.setItem(46, GuiItemFactory.createItem(Material.EMERALD, "§aAdd Friend",
                        List.of("§7Click to type a player's name in chat.")));
                inv.setItem(47, pendingView
                        ? GuiItemFactory.createItem(Material.PLAYER_HEAD, "§bView Friends List (" + accepted.size() + ")",
                        List.of("§7Return to your accepted friends."))
                        : GuiItemFactory.createItem(incoming.isEmpty() ? Material.PAPER : Material.BELL,
                        "§ePending Requests §7(" + incoming.size() + ")",
                        List.of("§7Click to view incoming friend requests.")));
                if (backCallbacks.containsKey(player.getUniqueId())) {
                    inv.setItem(48, GuiItemFactory.createBackButton("§7Return to My Profile"));
                } else {
                    MenuNavigation.placeBackButton(inv, 48, player);
                }
                inv.setItem(49, GuiItemFactory.createCloseButton());
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                player.openInventory(inv);
            });
        });
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof FriendHolder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        if (slot == 46) {
            pendingAddPrompt.put(player.getUniqueId(), Boolean.TRUE);
            player.closeInventory();
            player.sendMessage("§aFriends » §eType the player's name to send a friend request (or 'cancel'):");
            return;
        }
        if (slot == 47) {
            openFriendsGui(player, !holder.pendingView, null);
            return;
        }
        if (slot == 48) {
            Runnable back = backCallbacks.remove(player.getUniqueId());
            if (back != null) back.run();
            return;
        }
        if (slot == 49) {
            player.closeInventory();
            return;
        }

        ItemStack item = event.getCurrentItem();
        if (item == null || !item.hasItemMeta()) return;
        String uuidRaw = item.getItemMeta().getPersistentDataContainer().get(friendUuidKey, PersistentDataType.STRING);
        UUID targetUuid = safeUuid(uuidRaw);
        if (targetUuid == null) return;

        if (holder.pendingView) {
            if (event.getClick().isRightClick()) {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    sqlStorage.removeFriend(player.getUniqueId(), targetUuid);
                    Bukkit.getScheduler().runTask(plugin, () -> openFriendsGui(player, true, null));
                });
            } else {
                acceptByUuid(player, targetUuid, () -> openFriendsGui(player, true, null));
            }
            return;
        }

        if (event.isShiftClick() && event.getClick().isRightClick()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                sqlStorage.removeFriend(player.getUniqueId(), targetUuid);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.sendMessage("§eFriends » Removed friend.");
                    openFriendsGui(player, false, null);
                });
            });
            return;
        }

        String srv = item.getItemMeta().getPersistentDataContainer().get(friendServerKey, PersistentDataType.STRING);
        if (srv != null && !srv.isBlank() && plugin.isVelocityProxy()) {
            player.closeInventory();
            connectVelocity(player, srv);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (pendingAddPrompt.remove(player.getUniqueId()) == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("cancel".equalsIgnoreCase(msg)) {
                openFriendsGui(player, false, null);
            } else {
                sendFriendRequest(player, msg);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingAddPrompt.remove(event.getPlayer().getUniqueId());
        backCallbacks.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use /friend.");
            return true;
        }
        MenuNavigation.reset(player);
        if (args.length == 0) {
            openFriendsGui(player, false, null);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "add", "invite" -> {
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /f add <player>");
                    return true;
                }
                sendFriendRequest(player, args[1]);
            }
            case "accept" -> {
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /f accept <player>");
                    return true;
                }
                handleAcceptName(player, args[1]);
            }
            case "deny", "decline", "remove", "del" -> {
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /f " + sub + " <player>");
                    return true;
                }
                handleRemoveName(player, args[1]);
            }
            case "list" -> openFriendsGui(player, false, null);
            case "requests" -> openFriendsGui(player, true, null);
            case "jump" -> {
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /f jump <player>");
                    return true;
                }
                handleJump(player, args[1]);
            }
            default -> sendFriendRequest(player, args[0]);
        }
        return true;
    }

    public void sendFriendRequest(Player player, String targetName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cFriends require SQL storage.");
            return;
        }
        if (targetName.equalsIgnoreCase(player.getName())) {
            player.sendMessage("§cYou cannot add yourself as a friend.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Player onlineTarget = Bukkit.getPlayerExact(targetName);
            UUID targetUuid = onlineTarget != null ? onlineTarget.getUniqueId() : null;
            String resolvedName = onlineTarget != null ? onlineTarget.getName() : targetName;
            if (targetUuid == null) {
                var found = sqlStorage.findPlayerUuidByName(targetName);
                if (found != null) {
                    targetUuid = found.getKey();
                    resolvedName = found.getValue();
                }
            }
            if (targetUuid == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cPlayer '" + targetName + "' not found on the network."));
                return;
            }
            for (SqlStorage.FriendRecord fr : sqlStorage.getFriendsFor(player.getUniqueId())) {
                if (fr.friendUuid().equals(targetUuid)) {
                    if ("ACCEPTED".equalsIgnoreCase(fr.status())) {
                        String finalName = resolvedName;
                        Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§eYou are already friends with §b" + finalName + "§e."));
                        return;
                    }
                    if (!fr.requesterUuid().equals(player.getUniqueId())) {
                        acceptByUuid(player, targetUuid, null);
                        return;
                    }
                }
            }
            sqlStorage.upsertFriendRequest(player.getUniqueId(), player.getName(), targetUuid, resolvedName);
            String finalName = resolvedName;
            UUID finalUuid = targetUuid;
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§aFriends » Sent a friend request to §b" + finalName + "§a!");
                Player local = Bukkit.getPlayer(finalUuid);
                if (local != null && local.isOnline()) {
                    sendFriendRequestPrompt(local, player.getName());
                } else if (sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "social", "",
                            player.getUniqueId().toString(), player.getName(), "", "", "",
                            "FRIEND_REQ|" + finalUuid + "|" + player.getName());
                }
            });
        });
    }

    private void handleAcceptName(Player player, String targetName) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            var found = sqlStorage.findPlayerUuidByName(targetName);
            if (found == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cPlayer '" + targetName + "' not found."));
                return;
            }
            acceptByUuid(player, found.getKey(), null);
        });
    }

    private void acceptByUuid(Player player, UUID otherUuid, Runnable after) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            boolean ok = sqlStorage.acceptFriendRequest(player.getUniqueId(), otherUuid);
            long acceptedCount = sqlStorage.getFriendsFor(player.getUniqueId()).stream()
                    .filter(r -> "ACCEPTED".equalsIgnoreCase(r.status())).count();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (ok) {
                    player.sendMessage("§aFriends » Friend request accepted!");
                    achievementManager.award(player, "first_friend");
                    if (acceptedCount >= 5) achievementManager.award(player, "popular_pal");
                    Player local = Bukkit.getPlayer(otherUuid);
                    if (local != null && local.isOnline()) {
                        local.sendMessage("§aFriends » §b" + player.getName() + " §aaccepted your friend request!");
                        achievementManager.award(local, "first_friend");
                    } else if (sqlStorage.isPostgres()) {
                        sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "social", "",
                                player.getUniqueId().toString(), player.getName(), "", "", "",
                                "FRIEND_ACC|" + otherUuid + "|" + player.getName());
                    }
                } else {
                    player.sendMessage("§cNo pending friend request found.");
                }
                if (after != null) after.run();
            });
        });
    }

    private void handleRemoveName(Player player, String targetName) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            var found = sqlStorage.findPlayerUuidByName(targetName);
            if (found == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cPlayer '" + targetName + "' not found."));
                return;
            }
            boolean removed = sqlStorage.removeFriend(player.getUniqueId(), found.getKey());
            Bukkit.getScheduler().runTask(plugin, () ->
                    player.sendMessage(removed ? "§eFriends » Removed §b" + found.getValue() + "§e." : "§cNo friend entry found."));
        });
    }

    private void handleJump(Player player, String targetName) {
        if (!plugin.isVelocityProxy()) {
            player.sendMessage("§cVelocity proxy is not enabled on this server.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            var found = sqlStorage.findPlayerUuidByName(targetName);
            if (found == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cFriend not found."));
                return;
            }
            SqlStorage.PresenceRecord pres = sqlStorage.getPresence(found.getKey());
            if (pres == null || !pres.online() || pres.serverName().isBlank()) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§c" + found.getValue() + " is not currently online."));
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> connectVelocity(player, pres.serverName()));
        });
    }

    private void connectVelocity(Player player, String server) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF("Connect");
            out.writeUTF(server.toLowerCase(Locale.ROOT));
            player.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
        } catch (Exception e) {
            player.performCommand("server " + server.toLowerCase(Locale.ROOT));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("add", "accept", "deny", "remove", "list", "requests", "jump")) {
                if (s.startsWith(p)) out.add(s);
            }
            return out;
        }
        if (args.length == 2) {
            String p = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player on : Bukkit.getOnlinePlayers()) {
                if (on.getName().toLowerCase(Locale.ROOT).startsWith(p)) out.add(on.getName());
            }
            return out;
        }
        return Collections.emptyList();
    }

    private static UUID safeUuid(String raw) {
        try {
            return raw == null || raw.isBlank() ? null : UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private record FriendView(UUID uuid, String name, boolean online, String server, UUID requesterUuid) {}

    private static final class FriendHolder implements InventoryHolder {
        final boolean pendingView;
        FriendHolder(boolean pendingView) { this.pendingView = pendingView; }
        @Override public Inventory getInventory() { return null; }
    }
}
