package com.krumpy1337.badapple.Local.Social;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Global.TextUtil;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cross-server Guild / Clan system (/guild, /clan, /g, /gc) with persistent bank, tags, roles, and GUI.
 */
public final class GuildManager implements CommandExecutor, Listener, TabCompleter {
    private static final long INVITE_TTL_MS = 300_000L;
    private static final List<String> TAG_COLORS = List.of("&6", "&a", "&b", "&d", "&c", "&e", "&9", "&f");
    private static final ConcurrentHashMap<UUID, String> GUILD_TAG_CACHE = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final AchievementManager achievementManager;
    private final NamespacedKey memberUuidKey;
    private final Map<UUID, PendingPrompt> pendingPrompts = new ConcurrentHashMap<>();
    private final Map<UUID, Runnable> backCallbacks = new ConcurrentHashMap<>();

    public GuildManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager, AchievementManager achievementManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        this.achievementManager = achievementManager;
        this.memberUuidKey = new NamespacedKey(plugin, "guild_member_uuid");
    }

    public static String getCachedChatTag(UUID uuid) {
        if (uuid == null) return "";
        return GUILD_TAG_CACHE.getOrDefault(uuid, "");
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingPrompts.containsKey(player.getUniqueId());
    }

    public boolean isSameGuild(UUID a, UUID b) {
        if (a == null || b == null || sqlStorage == null || !sqlStorage.isEnabled()) return false;
        SqlStorage.GuildMemberRecord ga = sqlStorage.getGuildForPlayer(a);
        SqlStorage.GuildMemberRecord gb = sqlStorage.getGuildForPlayer(b);
        return ga != null && gb != null && ga.guildId().equals(gb.guildId());
    }

    public void refreshPlayerBadgeAsync(UUID uuid) {
        if (uuid == null || sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(uuid);
            if (gm == null || !gm.showTag()) {
                GUILD_TAG_CACHE.put(uuid, "");
                return;
            }
            SqlStorage.GuildRecord g = sqlStorage.getGuildById(gm.guildId());
            if (g == null) {
                GUILD_TAG_CACHE.put(uuid, "");
            } else {
                GUILD_TAG_CACHE.put(uuid, "&8[" + g.tagColor() + g.tag() + "&8] ");
            }
        });
    }

    public void handleSocialRelay(SqlStorage.ChatRecord rec) {
        if (rec == null || rec.message() == null) return;
        String[] parts = rec.message().split("\\|", 5);
        if (parts.length < 3) return;
        switch (parts[0]) {
            case "GUILD_INV" -> {
                if (parts.length < 5) return;
                UUID targetId = safeUuid(parts[1]);
                Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
                if (target != null && target.isOnline()) {
                    Bukkit.getScheduler().runTask(plugin, () -> sendInvitePrompt(target, parts[2], parts[3], parts[4]));
                }
            }
            case "GUILD_CHAT" -> {
                if (parts.length < 5) return;
                List<SqlStorage.GuildMemberRecord> members = sqlStorage.getGuildMembers(parts[1]);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    for (SqlStorage.GuildMemberRecord m : members) {
                        Player p = Bukkit.getPlayer(m.uuid());
                        if (p != null && p.isOnline()) {
                            p.sendMessage("§2[Guild] §a[" + parts[3] + "] §f" + parts[2] + "§7: §f" + parts[4]);
                        }
                    }
                });
            }
            default -> { }
        }
    }

    private void sendInvitePrompt(Player target, String guildName, String tag, String inviter) {
        Component msg = Component.text("Guild » ", NamedTextColor.DARK_GREEN)
                .append(Component.text(inviter, NamedTextColor.AQUA))
                .append(Component.text(" invited you to ", NamedTextColor.GRAY))
                .append(Component.text(guildName + " [" + tag + "] ", NamedTextColor.GOLD))
                .append(Component.text("[✔ Join Guild]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/g join " + guildName))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to join", NamedTextColor.GREEN))));
        target.sendMessage(msg);
        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.15f);
    }

    public void openGuildGui(Player player, Runnable onBack) {
        if (onBack != null) backCallbacks.put(player.getUniqueId(), onBack);
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            player.sendMessage("§cGuilds require SQL storage.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord myMem = sqlStorage.getGuildForPlayer(player.getUniqueId());
            SqlStorage.GuildRecord guild = myMem == null ? null : sqlStorage.getGuildById(myMem.guildId());
            List<SqlStorage.GuildMemberRecord> members = guild == null ? Collections.emptyList()
                    : sqlStorage.getGuildMembers(guild.id());
            List<SqlStorage.GuildInviteRecord> invites = sqlStorage.getGuildInvites(player.getUniqueId());
            List<SqlStorage.GuildRecord> topGuilds = guild == null ? sqlStorage.listTopGuilds(8) : Collections.emptyList();

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new GuildHolder(guild != null), 54,
                        guild == null ? "§8Guild / Clan Hub" : "§8Guild §7» §6" + guild.name() + " §8[" + guild.tag() + "]");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                if (guild == null) {
                    inv.setItem(20, GuiItemFactory.createItem(Material.SHIELD, "§aCreate a Guild / Clan",
                            List.of("§7Found your own Guild with a custom", "§7Tag, MOTD, Bank & Roster!", "§eClick to start.")));
                    inv.setItem(24, GuiItemFactory.createItem(invites.isEmpty() ? Material.PAPER : Material.BELL,
                            "§ePending Guild Invites §7(" + invites.size() + ")",
                            invites.isEmpty() ? List.of("§7No active guild invites.")
                                    : List.of("§7Invited by: §b" + invites.get(0).inviterName(), "§aClick to join!")));
                    if (!topGuilds.isEmpty()) {
                        List<String> lb = new ArrayList<>();
                        int rank = 1;
                        for (SqlStorage.GuildRecord tg : topGuilds) {
                            lb.add("§e#" + rank++ + " §f" + tg.name() + " §8[" + TextUtil.toLegacySection(tg.tagColor()) + tg.tag() + "§8] §7- §6" + tg.coins() + " Coins");
                        }
                        inv.setItem(31, GuiItemFactory.createItem(Material.GOLD_BLOCK, "§6Top Network Guilds", lb));
                    }
                } else {
                    boolean isLeader = "LEADER".equalsIgnoreCase(myMem.role());
                    boolean isOfficer = isLeader || "OFFICER".equalsIgnoreCase(myMem.role());
                    inv.setItem(4, GuiItemFactory.createGlowingItem(Material.SHIELD,
                            "§6" + guild.name() + " §8[" + TextUtil.toLegacySection(guild.tagColor()) + guild.tag() + "§8]",
                            List.of("§7MOTD: §f" + guild.motd(),
                                    "§7Bank: §e" + guild.coins() + " Coins",
                                    "§7Members: §a" + members.size(),
                                    "§7Your Role: §b" + myMem.role())));

                    int[] slots = GuiItemFactory.CONTENT_SLOTS_54;
                    for (int i = 0; i < members.size() && i < slots.length; i++) {
                        SqlStorage.GuildMemberRecord gm = members.get(i);
                        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                        if (head.getItemMeta() instanceof SkullMeta sm) {
                            sm.setOwningPlayer(Bukkit.getOfflinePlayer(gm.uuid()));
                            sm.setDisplayName(("LEADER".equals(gm.role()) ? "§6★ " : ("OFFICER".equals(gm.role()) ? "§a✦ " : "§7• ")) + gm.playerName());
                            List<String> lore = new ArrayList<>();
                            lore.add("§7Role: §e" + gm.role());
                            if (isLeader && !gm.uuid().equals(player.getUniqueId())) {
                                lore.add("§aLeft-click: Promote / Demote");
                            }
                            if (isOfficer && !gm.uuid().equals(player.getUniqueId()) && !"LEADER".equals(gm.role())) {
                                lore.add("§cRight-click: Kick Member");
                            }
                            sm.setLore(lore);
                            sm.getPersistentDataContainer().set(memberUuidKey, PersistentDataType.STRING, gm.uuid().toString());
                            head.setItemMeta(sm);
                        }
                        inv.setItem(slots[i], head);
                    }

                    if (isOfficer) {
                        inv.setItem(37, GuiItemFactory.createItem(Material.EMERALD, "§aInvite Player",
                                List.of("§7Type a player's name in chat.")));
                        inv.setItem(38, GuiItemFactory.createItem(Material.OAK_SIGN, "§eEdit Guild MOTD",
                                List.of("§7Current: §f" + guild.motd(), "§eClick to edit in chat.")));
                    }
                    if (isLeader) {
                        inv.setItem(39, GuiItemFactory.createItem(Material.MAGENTA_DYE, "§dCycle Tag Color",
                                List.of("§7Current: " + TextUtil.toLegacySection(guild.tagColor()) + "[" + guild.tag() + "]", "§eClick to cycle color.")));
                    }
                    inv.setItem(40, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§2Send Guild Chat",
                            List.of("§7Or use §f/gc <message>§7!", "§eClick to type a message.")));
                    inv.setItem(41, GuiItemFactory.createItem(Material.GOLD_INGOT, "§6Deposit 500 Coins",
                            List.of("§7Donate 500 Coins to the Guild Bank.", "§7Bank: §e" + guild.coins() + " Coins")));
                    inv.setItem(42, GuiItemFactory.createItem(myMem.showTag() ? Material.NAME_TAG : Material.GRAY_DYE,
                            "§bChat [TAG]: " + (myMem.showTag() ? "§aON" : "§cOFF"),
                            List.of("§7Toggle displaying your Guild tag", "§7in network chat.")));
                    inv.setItem(43, GuiItemFactory.createItem(isLeader ? Material.TNT : Material.RED_BED,
                            isLeader ? "§cDisband Guild" : "§cLeave Guild",
                            List.of(isLeader ? "§cPermanently delete this guild." : "§7Leave this guild.")));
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
        if (!(top.getHolder() instanceof GuildHolder holder)) return;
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

        if (!holder.inGuild) {
            if (slot == 20) {
                pendingPrompts.put(player.getUniqueId(), new PendingPrompt(PromptType.CREATE_NAME, ""));
                player.closeInventory();
                player.sendMessage("§2Guild » §eStep 1/2: Type your new Guild Name in chat (3-24 chars, or 'cancel'):");
            } else if (slot == 24) {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    List<SqlStorage.GuildInviteRecord> invs = sqlStorage.getGuildInvites(player.getUniqueId());
                    if (invs.isEmpty()) {
                        Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cNo pending guild invites."));
                    } else {
                        SqlStorage.GuildRecord g = sqlStorage.getGuildById(invs.get(0).guildId());
                        if (g != null) joinGuild(player, g.name());
                    }
                });
            }
            return;
        }

        switch (slot) {
            case 37 -> {
                pendingPrompts.put(player.getUniqueId(), new PendingPrompt(PromptType.INVITE, ""));
                player.closeInventory();
                player.sendMessage("§2Guild » §eType the player's name to invite (or 'cancel'):");
            }
            case 38 -> {
                pendingPrompts.put(player.getUniqueId(), new PendingPrompt(PromptType.MOTD, ""));
                player.closeInventory();
                player.sendMessage("§2Guild » §eType the new Guild MOTD in chat (or 'cancel'):");
            }
            case 39 -> cycleTagColor(player);
            case 40 -> {
                pendingPrompts.put(player.getUniqueId(), new PendingPrompt(PromptType.CHAT, ""));
                player.closeInventory();
                player.sendMessage("§2Guild » §eType your Guild chat message (or 'cancel'):");
            }
            case 41 -> depositCoins(player, 500, () -> openGuildGui(player, null));
            case 42 -> toggleShowTag(player, () -> openGuildGui(player, null));
            case 43 -> {
                leaveOrDisband(player);
                player.closeInventory();
            }
            default -> {
                ItemStack clicked = event.getCurrentItem();
                if (clicked == null || !clicked.hasItemMeta()) return;
                UUID targetId = safeUuid(clicked.getItemMeta().getPersistentDataContainer().get(memberUuidKey, PersistentDataType.STRING));
                if (targetId == null || targetId.equals(player.getUniqueId())) return;
                if (event.getClick().isRightClick()) kickMemberByUuid(player, targetId);
                else toggleOfficerRole(player, targetId);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingPrompt prompt = pendingPrompts.remove(player.getUniqueId());
        if (prompt == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("cancel".equalsIgnoreCase(msg)) {
                openGuildGui(player, null);
                return;
            }
            switch (prompt.type) {
                case CREATE_NAME -> {
                    if (msg.length() < 3 || msg.length() > 24) {
                        player.sendMessage("§cGuild name must be 3-24 characters.");
                        openGuildGui(player, null);
                        return;
                    }
                    pendingPrompts.put(player.getUniqueId(), new PendingPrompt(PromptType.CREATE_TAG, msg));
                    player.sendMessage("§2Guild » §eStep 2/2: Type a 2-5 letter Guild TAG (e.g. §fVALK§e):");
                }
                case CREATE_TAG -> createGuild(player, prompt.context, msg);
                case INVITE -> invitePlayer(player, msg);
                case MOTD -> updateMotd(player, msg);
                case CHAT -> sendGuildChat(player, msg);
            }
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
            sender.sendMessage("§cOnly players can use guild commands.");
            return true;
        }
        if ("gc".equalsIgnoreCase(label) || "guildchat".equalsIgnoreCase(label) || "cc".equalsIgnoreCase(label)) {
            if (args.length == 0) {
                player.sendMessage("§cUsage: /gc <message>");
                return true;
            }
            sendGuildChat(player, String.join(" ", args));
            return true;
        }
        if (args.length == 0) {
            MenuNavigation.reset(player);
            openGuildGui(player, null);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create" -> {
                if (args.length < 3) player.sendMessage("§cUsage: /g create <name> <tag>");
                else createGuild(player, args[1], args[2]);
            }
            case "invite" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /g invite <player>");
                else invitePlayer(player, args[1]);
            }
            case "join", "accept" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /g join <name|tag>");
                else joinGuild(player, args[1]);
            }
            case "leave", "disband" -> leaveOrDisband(player);
            case "motd" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /g motd <text>");
                else updateMotd(player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            }
            case "deposit" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /g deposit <amount>");
                else {
                    try {
                        depositCoins(player, Integer.parseInt(args[1]), null);
                    } catch (NumberFormatException e) {
                        player.sendMessage("§cInvalid coin amount.");
                    }
                }
            }
            case "toggletag" -> toggleShowTag(player, null);
            case "chat" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /g chat <message>");
                else sendGuildChat(player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            }
            default -> openGuildGui(player, null);
        }
        return true;
    }

    private void createGuild(Player player, String rawName, String rawTag) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        String name = rawName.trim();
        String tag = rawTag.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        if (tag.length() < 2 || tag.length() > 5) {
            player.sendMessage("§cGuild tag must be 2-5 alphanumeric characters.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            if (sqlStorage.getGuildForPlayer(player.getUniqueId()) != null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cYou are already in a guild."));
                return;
            }
            if (sqlStorage.findGuildByNameOrTag(name) != null || sqlStorage.findGuildByNameOrTag(tag) != null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cA guild with that name or tag already exists."));
                return;
            }
            String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            boolean ok = sqlStorage.createGuild(id, name, tag, player.getUniqueId(), player.getName());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (ok) {
                    refreshPlayerBadgeAsync(player.getUniqueId());
                    player.sendMessage("§2Guild » §aCreated Guild §6" + name + " §8[§6" + tag + "§8]§a!");
                    achievementManager.award(player, "guild_initiate");
                    openGuildGui(player, null);
                } else {
                    player.sendMessage("§cFailed to create guild.");
                }
            });
        });
    }

    private void invitePlayer(Player player, String targetName) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(player.getUniqueId());
            if (gm == null || "MEMBER".equalsIgnoreCase(gm.role())) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cGuild Leader or Officer required to invite."));
                return;
            }
            SqlStorage.GuildRecord g = sqlStorage.getGuildById(gm.guildId());
            if (g == null) return;
            var found = sqlStorage.findPlayerUuidByName(targetName);
            Player online = Bukkit.getPlayerExact(targetName);
            UUID targetUuid = online != null ? online.getUniqueId() : (found != null ? found.getKey() : null);
            String resolvedName = online != null ? online.getName() : (found != null ? found.getValue() : targetName);
            if (targetUuid == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cPlayer '" + targetName + "' not found."));
                return;
            }
            sqlStorage.upsertGuildInvite(targetUuid, g.id(), player.getName(), INVITE_TTL_MS);
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§2Guild » Invited §b" + resolvedName + " §2to §6" + g.name() + "§2!");
                Player local = Bukkit.getPlayer(targetUuid);
                if (local != null && local.isOnline()) {
                    sendInvitePrompt(local, g.name(), g.tag(), player.getName());
                } else if (sqlStorage.isPostgres()) {
                    sqlStorage.publishChat(ChatListener.resolveServerLabel(plugin), "social", "",
                            player.getUniqueId().toString(), player.getName(), "", "", "",
                            "GUILD_INV|" + targetUuid + "|" + g.name() + "|" + g.tag() + "|" + player.getName());
                }
            });
        });
    }

    private void joinGuild(Player player, String nameOrTag) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            if (sqlStorage.getGuildForPlayer(player.getUniqueId()) != null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cLeave your current guild before joining another."));
                return;
            }
            SqlStorage.GuildRecord g = sqlStorage.findGuildByNameOrTag(nameOrTag);
            if (g == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cGuild '" + nameOrTag + "' not found."));
                return;
            }
            boolean invited = sqlStorage.getGuildInvites(player.getUniqueId()).stream()
                    .anyMatch(i -> i.guildId().equals(g.id()));
            if (!invited) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cYou do not have an invite to §6" + g.name() + "§c."));
                return;
            }
            sqlStorage.deleteGuildInvite(player.getUniqueId(), g.id());
            sqlStorage.upsertGuildMember(player.getUniqueId(), player.getName(), g.id(), "MEMBER", true);
            Bukkit.getScheduler().runTask(plugin, () -> {
                refreshPlayerBadgeAsync(player.getUniqueId());
                player.sendMessage("§2Guild » §aWelcome to §6" + g.name() + " §8[" + g.tag() + "]§a!");
                achievementManager.award(player, "guild_initiate");
            });
        });
    }

    private void leaveOrDisband(Player player) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(player.getUniqueId());
            if (gm == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cYou are not in a guild."));
                return;
            }
            if ("LEADER".equalsIgnoreCase(gm.role())) {
                sqlStorage.deleteGuild(gm.guildId());
                GUILD_TAG_CACHE.clear();
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cGuild » Disbanded your guild."));
            } else {
                sqlStorage.removeGuildMember(player.getUniqueId());
                GUILD_TAG_CACHE.put(player.getUniqueId(), "");
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§eGuild » Left the guild."));
            }
        });
    }

    private void updateMotd(Player player, String motd) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(player.getUniqueId());
            if (gm == null || "MEMBER".equalsIgnoreCase(gm.role())) return;
            String clean = motd.length() > 140 ? motd.substring(0, 140) : motd;
            sqlStorage.updateGuildField(gm.guildId(), clean, null, null, null);
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§2Guild » Updated MOTD to: §f" + clean);
                openGuildGui(player, null);
            });
        });
    }

    private void cycleTagColor(Player player) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(player.getUniqueId());
            if (gm == null || !"LEADER".equalsIgnoreCase(gm.role())) return;
            SqlStorage.GuildRecord g = sqlStorage.getGuildById(gm.guildId());
            if (g == null) return;
            int idx = TAG_COLORS.indexOf(g.tagColor());
            String next = TAG_COLORS.get((idx + 1) % TAG_COLORS.size());
            sqlStorage.updateGuildField(g.id(), null, null, next, null);
            for (SqlStorage.GuildMemberRecord m : sqlStorage.getGuildMembers(g.id())) {
                refreshPlayerBadgeAsync(m.uuid());
            }
            Bukkit.getScheduler().runTask(plugin, () -> openGuildGui(player, null));
        });
    }

    private void depositCoins(Player player, int amount, Runnable after) {
        if (amount <= 0) {
            player.sendMessage("§cAmount must be positive.");
            return;
        }
        int cur = groupManager.getCoins(player);
        if (cur < amount) {
            player.sendMessage("§cYou need §e" + amount + " Coins §cto deposit.");
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(player.getUniqueId());
            if (gm == null) return;
            SqlStorage.GuildRecord g = sqlStorage.getGuildById(gm.guildId());
            if (g == null) return;
            groupManager.setCoins(player, cur - amount);
            sqlStorage.updateGuildField(g.id(), null, g.coins() + amount, null, null);
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§2Guild » §aDeposited §e" + amount + " Coins §ainto the Guild Bank!");
                if (after != null) after.run();
            });
        });
    }

    private void toggleShowTag(Player player, Runnable after) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(player.getUniqueId());
            if (gm == null) return;
            boolean next = !gm.showTag();
            sqlStorage.upsertGuildMember(gm.uuid(), gm.playerName(), gm.guildId(), gm.role(), next);
            refreshPlayerBadgeAsync(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                player.sendMessage("§2Guild » Chat [TAG] display " + (next ? "§aENABLED" : "§cDISABLED") + "§2.");
                if (after != null) after.run();
            });
        });
    }

    private void toggleOfficerRole(Player leader, UUID targetUuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord my = sqlStorage.getGuildForPlayer(leader.getUniqueId());
            SqlStorage.GuildMemberRecord target = sqlStorage.getGuildForPlayer(targetUuid);
            if (my == null || target == null || !"LEADER".equalsIgnoreCase(my.role()) || !my.guildId().equals(target.guildId())) return;
            String nextRole = "OFFICER".equalsIgnoreCase(target.role()) ? "MEMBER" : "OFFICER";
            sqlStorage.upsertGuildMember(target.uuid(), target.playerName(), target.guildId(), nextRole, target.showTag());
            Bukkit.getScheduler().runTask(plugin, () -> openGuildGui(leader, null));
        });
    }

    private void kickMemberByUuid(Player actor, UUID targetUuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord my = sqlStorage.getGuildForPlayer(actor.getUniqueId());
            SqlStorage.GuildMemberRecord target = sqlStorage.getGuildForPlayer(targetUuid);
            if (my == null || target == null || "MEMBER".equalsIgnoreCase(my.role())
                    || !my.guildId().equals(target.guildId()) || "LEADER".equalsIgnoreCase(target.role())) return;
            sqlStorage.removeGuildMember(targetUuid);
            GUILD_TAG_CACHE.put(targetUuid, "");
            Bukkit.getScheduler().runTask(plugin, () -> openGuildGui(actor, null));
        });
    }

    private void sendGuildChat(Player player, String message) {
        if (sqlStorage == null || !sqlStorage.isEnabled() || message.isBlank()) return;
        String srv = ChatListener.resolveServerLabel(plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            SqlStorage.GuildMemberRecord gm = sqlStorage.getGuildForPlayer(player.getUniqueId());
            if (gm == null) {
                Bukkit.getScheduler().runTask(plugin, () -> player.sendMessage("§cYou are not in a guild."));
                return;
            }
            List<SqlStorage.GuildMemberRecord> members = sqlStorage.getGuildMembers(gm.guildId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (SqlStorage.GuildMemberRecord m : members) {
                    Player p = Bukkit.getPlayer(m.uuid());
                    if (p != null && p.isOnline()) {
                        p.sendMessage("§2[Guild] §a[" + gm.role() + "] §f" + player.getName() + "§7: §f" + message);
                    }
                }
            });
            if (sqlStorage.isPostgres()) {
                sqlStorage.publishChat(srv, "social", "", player.getUniqueId().toString(), player.getName(),
                        "", "", "", "GUILD_CHAT|" + gm.guildId() + "|" + player.getName() + "|" + gm.role() + "|" + message);
            }
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && !"gc".equalsIgnoreCase(alias)) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("create", "invite", "join", "leave", "motd", "deposit", "toggletag", "chat", "disband")) {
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

    private enum PromptType { CREATE_NAME, CREATE_TAG, INVITE, MOTD, CHAT }
    private record PendingPrompt(PromptType type, String context) {}

    private static final class GuildHolder implements InventoryHolder {
        final boolean inGuild;
        GuildHolder(boolean inGuild) { this.inGuild = inGuild; }
        @Override public Inventory getInventory() { return null; }
    }
}
