package com.krumpy1337.badapple.Local.Social;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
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
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cross-server Party system (/party, /p, /pc) with GUI, leader warp, and Velocity server-pull.
 */
public final class PartyManager implements CommandExecutor, Listener, TabCompleter {
    private static final long INVITE_TTL_MS = 180_000L;

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final AchievementManager achievementManager;
    private final NamespacedKey memberUuidKey;
    private final Map<UUID, PromptMode> pendingPrompts = new ConcurrentHashMap<>();
    private final Map<UUID, Runnable> backCallbacks = new ConcurrentHashMap<>();

    public PartyManager(BadApple plugin, SqlStorage sqlStorage, AchievementManager achievementManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.achievementManager = achievementManager;
        this.memberUuidKey = new NamespacedKey(plugin, "party_member_uuid");
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingPrompts.containsKey(player.getUniqueId());
    }

    public void onServerJoin(Player player) {
        if (player == null || sqlStorage == null || !sqlStorage.isEnabled()) return;
        String currentServer = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(player.getUniqueId());
            if (party != null && party.leaderUuid().equals(player.getUniqueId())) {
                if (!currentServer.equalsIgnoreCase(party.serverName())) {
                    sqlStorage.updatePartyServer(player.getUniqueId(), currentServer);
                    if (sqlStorage.isPostgres() && plugin.isVelocityProxy()) {
                        sqlStorage.publishChat(currentServer, "social", "", player.getUniqueId().toString(),
                                player.getName(), "", "", "", "PARTY_WARP|" + player.getUniqueId() + "|" + currentServer);
                    }
                }
            }
        });
    }

    public void handleSocialRelay(SqlStorage.ChatRecord rec) {
        if (rec == null || rec.message() == null) return;
        String[] parts = rec.message().split("\\|", 4);
        if (parts.length < 3) return;
        switch (parts[0]) {
            case "PARTY_INV" -> {
                UUID targetId = safeUuid(parts[1]);
                Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
                if (target != null && target.isOnline()) {
                    Bukkit.getScheduler().runTask(plugin, () -> sendInviteMessage(target, parts[2]));
                }
            }
            case "PARTY_CHAT" -> {
                if (parts.length < 4) return;
                UUID leaderId = safeUuid(parts[1]);
                if (leaderId == null) return;
                List<SqlStorage.PartyMemberRecord> members = sqlStorage.getPartyMembers(leaderId);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    for (SqlStorage.PartyMemberRecord m : members) {
                        Player p = Bukkit.getPlayer(m.memberUuid());
                        if (p != null && p.isOnline()) {
                            p.sendMessage("§d[Party] §f" + parts[2] + "§7: §f" + parts[3]);
                        }
                    }
                });
            }
            case "PARTY_WARP" -> {
                UUID leaderId = safeUuid(parts[1]);
                String targetServer = parts[2];
                if (leaderId == null || targetServer.isBlank()) return;
                List<SqlStorage.PartyMemberRecord> members = sqlStorage.getPartyMembers(leaderId);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    for (SqlStorage.PartyMemberRecord m : members) {
                        if (m.memberUuid().equals(leaderId)) continue;
                        Player p = Bukkit.getPlayer(m.memberUuid());
                        if (p != null && p.isOnline()) {
                            p.sendMessage("§d[Party] §eWarping to Party Leader on §b" + targetServer + "§e...");
                            connectVelocity(p, targetServer);
                        }
                    }
                });
            }
            default -> { }
        }
    }

    private void sendInviteMessage(Player target, String leaderName) {
        Component msg = Component.text("Party » ", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(leaderName, NamedTextColor.AQUA))
                .append(Component.text(" invited you to a Party! ", NamedTextColor.GRAY))
                .append(Component.text("[✔ Join Party]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/p accept " + leaderName))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to join", NamedTextColor.GREEN))));
        target.sendMessage(msg);
        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
    }

    public void openPartyGui(Player player, Runnable onBack) {
        if (onBack != null) backCallbacks.put(player.getUniqueId(), onBack);
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cParties require SQL storage.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(player.getUniqueId());
            List<SqlStorage.PartyMemberRecord> members = party == null ? Collections.emptyList()
                    : sqlStorage.getPartyMembers(party.leaderUuid());
            List<SqlStorage.PartyInviteRecord> invites = sqlStorage.getPartyInvites(player.getUniqueId());

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new PartyHolder(party != null), 54,
                        party == null ? "§8Party Manager §7(No Party)" : "§8Party §7(" + members.size() + " Members)");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                if (party == null) {
                    inv.setItem(20, GuiItemFactory.createItem(Material.FIREWORK_ROCKET, "§dCreate a Party",
                            List.of("§7Start a party and invite friends", "§7across Lobby & SMP!", "§eClick to create.")));
                    inv.setItem(24, GuiItemFactory.createItem(invites.isEmpty() ? Material.PAPER : Material.BELL,
                            "§ePending Party Invites §7(" + invites.size() + ")",
                            invites.isEmpty() ? List.of("§7No active party invites.")
                                    : List.of("§7Latest from: §b" + invites.get(0).leaderName(), "§aClick to join!")));
                } else {
                    boolean isLeader = party.leaderUuid().equals(player.getUniqueId());
                    int[] slots = GuiItemFactory.CONTENT_SLOTS_54;
                    for (int i = 0; i < members.size() && i < slots.length; i++) {
                        SqlStorage.PartyMemberRecord m = members.get(i);
                        boolean leader = m.memberUuid().equals(party.leaderUuid());
                        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                        if (head.getItemMeta() instanceof SkullMeta sm) {
                            sm.setOwningPlayer(Bukkit.getOfflinePlayer(m.memberUuid()));
                            sm.setDisplayName((leader ? "§6★ " : "§d• ") + m.memberName());
                            List<String> lore = new ArrayList<>();
                            lore.add(leader ? "§6Party Leader" : "§7Party Member");
                            if (isLeader && !leader) {
                                lore.add("");
                                lore.add("§eLeft-click: Promote to Leader");
                                lore.add("§cRight-click: Kick from Party");
                            }
                            sm.setLore(lore);
                            sm.getPersistentDataContainer().set(memberUuidKey, PersistentDataType.STRING, m.memberUuid().toString());
                            head.setItemMeta(sm);
                        }
                        inv.setItem(slots[i], head);
                    }
                    if (isLeader) {
                        inv.setItem(38, GuiItemFactory.createItem(Material.EMERALD, "§aInvite Player",
                                List.of("§7Type a player's name in chat.")));
                        inv.setItem(39, GuiItemFactory.createItem(Material.ENDER_PEARL, "§bWarp Party Here",
                                List.of("§7Pull all party members to", "§7your current server!", "§eClick to warp.")));
                        inv.setItem(42, GuiItemFactory.createItem(Material.TNT, "§cDisband Party",
                                List.of("§7Disband the party for everyone.")));
                    } else {
                        inv.setItem(42, GuiItemFactory.createItem(Material.RED_BED, "§cLeave Party",
                                List.of("§7Leave this party.")));
                    }
                    inv.setItem(40, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§dSend Party Chat",
                            List.of("§7Or use §f/pc <message>§7!", "§eClick to type a message.")));
                }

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
        if (!(top.getHolder() instanceof PartyHolder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        if (slot == 48) {
            Runnable back = backCallbacks.remove(player.getUniqueId());
            if (back != null) back.run();
            return;
        }
        if (slot == 49) {
            player.closeInventory();
            return;
        }

        if (!holder.inParty) {
            if (slot == 20) {
                createParty(player, () -> openPartyGui(player, null));
            } else if (slot == 24) {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    List<SqlStorage.PartyInviteRecord> invs = sqlStorage.getPartyInvites(player.getUniqueId());
                    if (invs.isEmpty()) {
                        Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cNo active party invites."));
                    } else {
                        acceptInvite(player, invs.get(0).leaderName());
                    }
                });
            }
            return;
        }

        switch (slot) {
            case 38 -> {
                pendingPrompts.put(player.getUniqueId(), PromptMode.INVITE);
                player.closeInventory();
                player.sendMessage("§dParty » §eType the player's name to invite (or 'cancel'):");
            }
            case 39 -> {
                player.closeInventory();
                warpParty(player);
            }
            case 40 -> {
                pendingPrompts.put(player.getUniqueId(), PromptMode.CHAT);
                player.closeInventory();
                player.sendMessage("§dParty » §eType your party chat message (or 'cancel'):");
            }
            case 42 -> {
                leaveOrDisband(player);
                player.closeInventory();
            }
            default -> {
                ItemStack clicked = event.getCurrentItem();
                if (clicked == null || !clicked.hasItemMeta()) return;
                String raw = clicked.getItemMeta().getPersistentDataContainer().get(memberUuidKey, PersistentDataType.STRING);
                UUID targetId = safeUuid(raw);
                if (targetId == null || targetId.equals(player.getUniqueId())) return;
                if (event.getClick().isRightClick()) {
                    kickMember(player, targetId);
                } else {
                    promoteMember(player, targetId);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PromptMode mode = pendingPrompts.remove(player.getUniqueId());
        if (mode == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("cancel".equalsIgnoreCase(msg)) {
                openPartyGui(player, null);
                return;
            }
            if (mode == PromptMode.INVITE) invitePlayer(player, msg);
            else sendPartyChat(player, msg);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingPrompts.remove(event.getPlayer().getUniqueId());
        backCallbacks.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use party commands.");
            return true;
        }
        if ("pc".equalsIgnoreCase(label) || "partychat".equalsIgnoreCase(label)) {
            if (args.length == 0) {
                player.sendMessage("§cUsage: /pc <message>");
                return true;
            }
            sendPartyChat(player, String.join(" ", args));
            return true;
        }
        if (args.length == 0) {
            MenuNavigation.reset(player);
            openPartyGui(player, null);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create" -> createParty(player, () -> openPartyGui(player, null));
            case "invite" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /p invite <player>");
                else invitePlayer(player, args[1]);
            }
            case "accept", "join" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /p accept <leader>");
                else acceptInvite(player, args[1]);
            }
            case "leave", "disband" -> leaveOrDisband(player);
            case "warp" -> warpParty(player);
            case "chat" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /p chat <message>");
                else sendPartyChat(player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            }
            case "kick" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /p kick <player>");
                else kickByName(player, args[1]);
            }
            case "promote" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /p promote <player>");
                else promoteByName(player, args[1]);
            }
            default -> invitePlayer(player, args[0]);
        }
        return true;
    }

    private void createParty(Player player, Runnable onDone) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        String srv = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            if (sqlStorage.getPartyForMember(player.getUniqueId()) != null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cYou are already in a party."));
                return;
            }
            sqlStorage.createParty(player.getUniqueId(), player.getName(), srv);
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§dParty » Created a new Party! Invite players with §f/p invite <player>§d.");
                achievementManager.award(player, "party_time");
                if (onDone != null) onDone.run();
            });
        });
    }

    private void invitePlayer(Player player, String targetName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        if (targetName.equalsIgnoreCase(player.getName())) {
            player.sendMessage("§cYou cannot invite yourself.");
            return;
        }
        String srv = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(player.getUniqueId());
            if (party == null) {
                sqlStorage.createParty(player.getUniqueId(), player.getName(), srv);
                party = sqlStorage.getPartyForMember(player.getUniqueId());
            }
            if (party == null || !party.leaderUuid().equals(player.getUniqueId())) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cOnly the Party Leader can invite players."));
                return;
            }
            var found = sqlStorage.findPlayerUuidByName(targetName);
            Player online = Bukkit.getPlayerExact(targetName);
            UUID targetUuid = online != null ? online.getUniqueId() : (found != null ? found.getKey() : null);
            String resolvedName = online != null ? online.getName() : (found != null ? found.getValue() : targetName);
            if (targetUuid == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cPlayer '" + targetName + "' not found."));
                return;
            }
            sqlStorage.upsertPartyInvite(targetUuid, party.leaderUuid(), player.getName(), INVITE_TTL_MS);
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§dParty » Invited §b" + resolvedName + " §dto your party!");
                achievementManager.award(player, "party_time");
                Player local = Bukkit.getPlayer(targetUuid);
                if (local != null && local.isOnline()) {
                    sendInviteMessage(local, player.getName());
                } else if (sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(srv, "social", "", player.getUniqueId().toString(), player.getName(),
                            "", "", "", "PARTY_INV|" + targetUuid + "|" + player.getName());
                }
            });
        });
    }

    private void acceptInvite(Player player, String leaderName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.PartyInviteRecord> invs = sqlStorage.getPartyInvites(player.getUniqueId());
            SqlStorage.PartyInviteRecord match = null;
            for (SqlStorage.PartyInviteRecord inv : invs) {
                if (inv.leaderName().equalsIgnoreCase(leaderName)) {
                    match = inv;
                    break;
                }
            }
            if (match == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cNo active party invite from '" + leaderName + "'."));
                return;
            }
            sqlStorage.deletePartyInvite(player.getUniqueId(), match.leaderUuid());
            sqlStorage.removePartyMember(player.getUniqueId());
            sqlStorage.addPartyMember(player.getUniqueId(), player.getName(), match.leaderUuid());
            String lName = match.leaderName();
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§dParty » Joined §b" + lName + "§d's party!");
                achievementManager.award(player, "party_time");
            });
        });
    }

    private void leaveOrDisband(Player player) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(player.getUniqueId());
            if (party == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cYou are not in a party."));
                return;
            }
            if (party.leaderUuid().equals(player.getUniqueId())) {
                sqlStorage.disbandParty(party.leaderUuid());
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§eParty » Party disbanded."));
            } else {
                sqlStorage.removePartyMember(player.getUniqueId());
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§eParty » Left the party."));
            }
        });
    }

    private void warpParty(Player leader) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        String srv = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(leader.getUniqueId());
            if (party == null || !party.leaderUuid().equals(leader.getUniqueId())) {
                Bukkit.getScheduler().runTask(plugin, () -> leader.sendMessage("§cOnly the Party Leader can warp the party."));
                return;
            }
            sqlStorage.updatePartyServer(leader.getUniqueId(), srv);
            if (sqlStorage.isPostgres()) {
                sqlStorage.publishChat(srv, "social", "", leader.getUniqueId().toString(), leader.getName(),
                        "", "", "", "PARTY_WARP|" + leader.getUniqueId() + "|" + srv);
            }
            Bukkit.getScheduler().runTask(plugin, () -> leader.sendMessage("§dParty » Warping party members to §b" + srv + "§d!"));
        });
    }

    private void sendPartyChat(Player player, String message) {
        if (sqlStorage == null || !sqlStorage.isEnabled() || message.isBlank()) return;
        String srv = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(player.getUniqueId());
            if (party == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cYou are not in a party."));
                return;
            }
            List<SqlStorage.PartyMemberRecord> members = sqlStorage.getPartyMembers(party.leaderUuid());
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (SqlStorage.PartyMemberRecord m : members) {
                    Player p = Bukkit.getPlayer(m.memberUuid());
                    if (p != null && p.isOnline()) {
                        p.sendMessage("§d[Party] §f" + player.getName() + "§7: §f" + message);
                    }
                }
            });
            if (sqlStorage.isPostgres()) {
                sqlStorage.publishChat(srv, "social", "", player.getUniqueId().toString(), player.getName(),
                        "", "", "", "PARTY_CHAT|" + party.leaderUuid() + "|" + player.getName() + "|" + message);
            }
        });
    }

    private void kickByName(Player leader, String targetName) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            var found = sqlStorage.findPlayerUuidByName(targetName);
            if (found != null) kickMember(leader, found.getKey());
        });
    }

    private void kickMember(Player leader, UUID targetUuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(leader.getUniqueId());
            if (party == null || !party.leaderUuid().equals(leader.getUniqueId())) return;
            sqlStorage.removePartyMember(targetUuid);
            Bukkit.getScheduler().runTask(plugin, () -> openPartyGui(leader, null));
        });
    }

    private void promoteByName(Player leader, String targetName) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            var found = sqlStorage.findPlayerUuidByName(targetName);
            if (found != null) promoteMember(leader, found.getKey());
        });
    }

    private void promoteMember(Player leader, UUID targetUuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.PartyRecord party = sqlStorage.getPartyForMember(leader.getUniqueId());
            if (party == null || !party.leaderUuid().equals(leader.getUniqueId())) return;
            String newName = "";
            for (SqlStorage.PartyMemberRecord m : sqlStorage.getPartyMembers(leader.getUniqueId())) {
                if (m.memberUuid().equals(targetUuid)) {
                    newName = m.memberName();
                    break;
                }
            }
            if (!newName.isBlank()) {
                sqlStorage.promotePartyLeader(leader.getUniqueId(), targetUuid, newName);
                String finalName = newName;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    leader.sendMessage("§dParty » Promoted §b" + finalName + " §dto Party Leader.");
                    openPartyGui(leader, null);
                });
            }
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
        if (args.length == 1 && !"pc".equalsIgnoreCase(alias)) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("create", "invite", "accept", "leave", "warp", "chat", "kick", "promote", "disband")) {
                if (s.startsWith(p)) out.add(s);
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

    private enum PromptMode { INVITE, CHAT }

    private static final class PartyHolder implements InventoryHolder {
        final boolean inParty;
        PartyHolder(boolean inParty) { this.inParty = inParty; }
        @Override public Inventory getInventory() { return null; }
    }
}
