package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.NPC.QuestManager;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Social.AchievementManager;
import com.krumpy1337.badapple.Local.Social.FriendManager;
import com.krumpy1337.badapple.Local.Social.GuildManager;
import com.krumpy1337.badapple.Local.Social.LocaleManager;
import com.krumpy1337.badapple.Local.Social.PartyManager;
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
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player Master Hub (/myprofile, /me) covering Language, Account Standing & Punish History,
 * Quest Trees, Achievements, Collectibles, Social Media Links, Friends, Party, Guilds, & Rank Store.
 */
public final class MyProfileCommand implements CommandExecutor, Listener, TabCompleter {
    private record SocialPlatform(String key, String label, Material icon, String prefixUrl, String example) {}

    private static final List<SocialPlatform> SOCIAL_PLATFORMS = List.of(
            new SocialPlatform("discord", "Discord", Material.AMETHYST_SHARD, "", "username"),
            new SocialPlatform("youtube", "YouTube", Material.REDSTONE, "https://youtube.com/@", "@handle"),
            new SocialPlatform("twitch", "Twitch", Material.PURPLE_DYE, "https://twitch.tv/", "channel"),
            new SocialPlatform("twitter", "X / Twitter", Material.FEATHER, "https://x.com/", "@handle"),
            new SocialPlatform("tiktok", "TikTok", Material.MUSIC_DISC_CAT, "https://tiktok.com/@", "@handle"),
            new SocialPlatform("github", "GitHub", Material.IRON_INGOT, "https://github.com/", "username")
    );

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final QuestManager questManager;
    private final AchievementManager achievementManager;
    private final CollectiblesManager collectiblesManager;
    private final RankStoreMenu rankStoreMenu;
    private final FriendManager friendManager;
    private final PartyManager partyManager;
    private final GuildManager guildManager;
    private final PlayerPreferencesMenu preferencesMenu;
    private final PlayerJoinListener joinListener;
    private final NamespacedKey actionKey;
    private final Map<UUID, String> pendingSocialInput = new ConcurrentHashMap<>();

    public MyProfileCommand(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage,
                            QuestManager questManager, AchievementManager achievementManager,
                            CollectiblesManager collectiblesManager, RankStoreMenu rankStoreMenu,
                            FriendManager friendManager, PartyManager partyManager, GuildManager guildManager,
                            PlayerPreferencesMenu preferencesMenu, PlayerJoinListener joinListener) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.questManager = questManager;
        this.achievementManager = achievementManager;
        this.collectiblesManager = collectiblesManager;
        this.rankStoreMenu = rankStoreMenu;
        this.friendManager = friendManager;
        this.partyManager = partyManager;
        this.guildManager = guildManager;
        this.preferencesMenu = preferencesMenu;
        this.joinListener = joinListener;
        this.actionKey = new NamespacedKey(plugin, "myprofile_action");
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingSocialInput.containsKey(player.getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open /myprofile.");
            return true;
        }
        MenuNavigation.reset(player);
        if (args.length >= 1 && !args[0].equalsIgnoreCase(player.getName())) {
            openPublicCard(player, args[0]);
            return true;
        }
        openSelfProfile(player);
        return true;
    }

    public void openSelfProfile(Player player) {
        String lang = groupManager.getLanguage(player);
        String rank = groupManager.getRealGroup(player);
        String prefix = groupManager.groupPrefix(rank);
        int coins = groupManager.getCoins(player);
        int achCount = groupManager.getAchievements(player.getUniqueId(), player.getName()).size();
        int socialCount = groupManager.getSocialLinks(player.getUniqueId(), player.getName()).size();
        String activePet = groupManager.getActivePet(player);
        String guildBadge = GuildManager.getCachedChatTag(player.getUniqueId());
        LocaleManager.LanguageOption langOpt = LocaleManager.getOption(lang);

        Inventory inv = Bukkit.createInventory(new ProfileHolder(View.MAIN, player.getUniqueId(), player.getName()),
                54, LocaleManager.tr(lang, "menu.profile.title"));
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
        if (skull.getItemMeta() instanceof SkullMeta sm) {
            sm.setOwningPlayer(player);
            sm.setDisplayName("§b" + player.getName() + " §7(" + rank + ")");
            List<String> lore = new ArrayList<>();
            lore.add("§7Rank: " + (prefix.isEmpty() ? rank : prefix + player.getName()));
            if (!guildBadge.isEmpty()) lore.add("§7Guild: " + guildBadge.replace('&', '§'));
            lore.add("§7Coins: §e" + coins);
            lore.add("§7Achievements: §6" + achCount + " / " + AchievementManager.ALL_ACHIEVEMENTS.size());
            lore.add("§7Language: §b" + langOpt.displayName() + " [" + langOpt.badge() + "]");
            lore.add("§7Active Pet: §d" + (activePet.isBlank() ? "None" : activePet));
            lore.add("§7Social Links: §b" + socialCount + " linked");
            sm.setLore(lore);
            skull.setItemMeta(sm);
        }
        inv.setItem(4, skull);

        inv.setItem(19, GuiItemFactory.createItem(Material.WRITABLE_BOOK, LocaleManager.tr(lang, "profile.quests"),
                List.of("§7View your branching Quest Tree", "§7and story progression.", "§eClick to open.")));
        inv.setItem(20, GuiItemFactory.createItem(Material.NETHER_STAR, LocaleManager.tr(lang, "profile.achievements"),
                List.of("§7Unlocked: §a" + achCount + " §7/ §e" + AchievementManager.ALL_ACHIEVEMENTS.size(),
                        "§7Earn bonus Coins from milestones!", "§eClick to view.")));
        inv.setItem(21, GuiItemFactory.createItem(Material.ENDER_CHEST, LocaleManager.tr(lang, "profile.collectibles"),
                List.of("§7Customize Hats, Lobby Outfits,", "§7Gadgets, Trails & Custom Pets!", "§eClick to open Wardrobe.")));
        inv.setItem(22, GuiItemFactory.createItem(Material.EMERALD, LocaleManager.tr(lang, "profile.store"),
                List.of("§7Browse Ranks, Perks & Upgrades.", "§eClick to open Store.")));
        inv.setItem(23, GuiItemFactory.createItem(Material.NAME_TAG, LocaleManager.tr(lang, "profile.socials"),
                List.of("§7Link Discord, YouTube, Twitch,", "§7X, TikTok & GitHub (" + socialCount + " linked).", "§eClick to manage.")));
        inv.setItem(24, GuiItemFactory.createItem(Material.SHIELD, LocaleManager.tr(lang, "profile.standing"),
                List.of("§7Check your account health and", "§7full punishment history.", "§eClick to inspect.")));
        inv.setItem(25, GuiItemFactory.createItem(Material.GLOBE_BANNER_PATTERN, LocaleManager.tr(lang, "profile.language"),
                List.of("§7Current: §b" + langOpt.displayName(), "§7Translates Lobby items & Profile.", "§eClick to change.")));

        inv.setItem(29, GuiItemFactory.createItem(Material.PLAYER_HEAD, LocaleManager.tr(lang, "profile.friends"),
                List.of("§7Manage friends, requests & server jumps.", "§eClick to open Friends.")));
        inv.setItem(31, GuiItemFactory.createItem(Material.FIREWORK_ROCKET, LocaleManager.tr(lang, "profile.party"),
                List.of("§7Create a squad, warp servers & chat.", "§eClick to open Party.")));
        inv.setItem(33, GuiItemFactory.createItem(Material.GOLDEN_HELMET, LocaleManager.tr(lang, "profile.guild"),
                List.of("§7Manage your Guild/Clan, bank & roster.", "§eClick to open Guild Hub.")));

        inv.setItem(40, GuiItemFactory.createItem(Material.COMPARATOR, "§bPlayer Preferences",
                List.of("§7Toggle double jump, speed, PMs & tab name.", "§eClick to open.")));
        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openPublicCard(Player viewer, String targetName) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Player online = Bukkit.getPlayerExact(targetName);
            UUID uuid = online != null ? online.getUniqueId() : null;
            String resolvedName = online != null ? online.getName() : targetName;
            if (uuid == null && sqlStorage != null && sqlStorage.isEnabled()) {
                var found = sqlStorage.findPlayerUuidByName(targetName);
                if (found != null) {
                    uuid = found.getKey();
                    resolvedName = found.getValue();
                }
            }
            if (uuid == null) {
                Bukkit.getScheduler().runTask(plugin, () -> viewer.sendMessage("§cPlayer '" + targetName + "' not found."));
                return;
            }
            UUID finalUuid = uuid;
            String finalName = resolvedName;
            String grp = groupManager.getOfflineGroup(finalUuid, finalName);
            int coins = groupManager.getOfflineCoins(finalUuid, finalName);
            int ach = groupManager.getAchievements(finalUuid, finalName).size();
            Map<String, String> socials = groupManager.getSocialLinks(finalUuid, finalName);

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!viewer.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new ProfileHolder(View.PUBLIC_CARD, finalUuid, finalName),
                        36, "§8Player Profile §7» §b" + finalName);
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                if (head.getItemMeta() instanceof SkullMeta sm) {
                    sm.setOwningPlayer(Bukkit.getOfflinePlayer(finalUuid));
                    sm.setDisplayName("§b" + finalName);
                    sm.setLore(List.of("§7Rank: §f" + grp, "§7Coins: §e" + coins,
                            "§7Achievements: §6" + ach + " / " + AchievementManager.ALL_ACHIEVEMENTS.size()));
                    head.setItemMeta(sm);
                }
                inv.setItem(11, head);

                List<String> socLore = new ArrayList<>();
                for (SocialPlatform sp : SOCIAL_PLATFORMS) {
                    String val = socials.get(sp.key());
                    socLore.add("§7" + sp.label() + ": " + (val == null || val.isBlank() ? "§8Not linked" : "§b" + val));
                }
                socLore.add("");
                socLore.add("§eClick to print clickable links in chat!");
                inv.setItem(13, GuiItemFactory.createItem(Material.NAME_TAG, "§bSocial Links", socLore));
                inv.setItem(15, GuiItemFactory.createItem(Material.EMERALD, "§aAdd Friend",
                        List.of("§7Send a friend request to §b" + finalName + "§7.")));
                inv.setItem(16, GuiItemFactory.createItem(Material.FIREWORK_ROCKET, "§dInvite to Party",
                        List.of("§7Invite §b" + finalName + " §7to your Party.")));
                MenuNavigation.placeBackButton(inv, 30, viewer);
                inv.setItem(31, GuiItemFactory.createCloseButton());
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                viewer.openInventory(inv);
            });
        });
    }

    private void openQuestTree(Player player) {
        Inventory inv = Bukkit.createInventory(new ProfileHolder(View.QUEST_TREE, player.getUniqueId(), player.getName()),
                54, "§8Quest Tree & Progression");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        List<QuestManager.QuestDefinition> all = questManager.getAllQuests();
        int completedTotal = 0;
        for (QuestManager.QuestDefinition q : all) {
            QuestManager.PlayerQuestState st = questManager.getPlayerQuestState(player.getUniqueId(), q.getId());
            if (st != null && "COMPLETED".equals(st.status)) completedTotal++;
        }
        inv.setItem(4, GuiItemFactory.createGlowingItem(Material.ENCHANTED_BOOK, "§dQuest Tree Overview",
                List.of("§7Completed Quests: §a" + completedTotal + " §7/ §e" + all.size(),
                        "§7Follow each branch from §aTier I §7to §6Mastery§7!")));

        int[] treeSlots = {19, 21, 23, 25, 28, 30, 32, 34, 37, 39, 41, 43};
        int[] connectors = {20, 22, 24};
        for (int cSlot : connectors) {
            inv.setItem(cSlot, GuiItemFactory.createItem(Material.LIME_STAINED_GLASS_PANE, "§a→", Collections.emptyList()));
        }

        for (int i = 0; i < all.size() && i < treeSlots.length; i++) {
            QuestManager.QuestDefinition q = all.get(i);
            QuestManager.PlayerQuestState st = questManager.getPlayerQuestState(player.getUniqueId(), q.getId());
            boolean done = st != null && "COMPLETED".equals(st.status);
            boolean active = st != null && "ACTIVE".equals(st.status);
            Material icon = done ? Material.EMERALD : (active ? Material.CLOCK : Material.BOOK);
            String tierLabel = i == 0 ? "Tier I" : (i == 1 ? "Tier II" : (i == 2 ? "Tier III" : "Tier IV"));
            List<String> lore = new ArrayList<>();
            lore.add("§8Branch: §b" + tierLabel);
            lore.add("§7" + q.getDescription());
            lore.add("");
            if (done) {
                lore.add("§a✔ Completed (" + st.completedCount + "x)");
            } else if (active) {
                lore.add("§e⏳ Active: §f" + st.progress + " / " + q.getRequiredAmount());
            } else {
                lore.add("§b○ Available from Quest NPCs");
            }
            if (q.getRewardCoins() > 0) lore.add("§7Reward: §e+" + q.getRewardCoins() + " Coins");
            ItemStack item = done
                    ? GuiItemFactory.createGlowingItem(icon, "§a✔ " + q.getTitle(), lore)
                    : GuiItemFactory.createItem(icon, (active ? "§e" : "§b") + q.getTitle(), lore);
            inv.setItem(treeSlots[i], item);
        }

        inv.setItem(47, GuiItemFactory.createItem(Material.BOOK, "§bOpen Full Quest Journal",
                List.of("§7View all quests in detail (/quests).")));
        inv.setItem(48, GuiItemFactory.createBackButton("§7Return to My Profile"));
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openAccountStanding(Player player) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.PunishmentRecord> history = groupManager.getPlayerPunishments(player.getUniqueId(), 21);
            boolean muted = groupManager.isMuted(player);
            int recentCount = 0;
            for (SqlStorage.PunishmentRecord rec : history) {
                if ("WARN".equalsIgnoreCase(rec.action()) || "MUTE".equalsIgnoreCase(rec.action())
                        || "KICK".equalsIgnoreCase(rec.action()) || "TEMP_BAN".equalsIgnoreCase(rec.action())
                        || "BAN".equalsIgnoreCase(rec.action())) {
                    recentCount++;
                }
            }
            int finalRecent = recentCount;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                Inventory inv = Bukkit.createInventory(new ProfileHolder(View.STANDING, player.getUniqueId(), player.getName()),
                        54, "§8Account Standing & History");
                GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

                Material badgeMat = muted ? Material.GOLD_BLOCK : (finalRecent == 0 ? Material.EMERALD_BLOCK : Material.REDSTONE_BLOCK);
                String badgeTitle = muted ? "§e⚠ Active Restriction (Muted)"
                        : (finalRecent == 0 ? "§a✔ Good Standing" : "§6▲ " + finalRecent + " Recorded Infraction(s)");
                inv.setItem(4, GuiItemFactory.createGlowingItem(badgeMat, badgeTitle, List.of(
                        "§7Account: §f" + player.getName(),
                        "§7Current Mute: " + (muted ? "§cActive" : "§aNone"),
                        "§7Total History Entries: §e" + history.size())));

                SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm");
                int[] slots = GuiItemFactory.CONTENT_SLOTS_54;
                if (history.isEmpty()) {
                    inv.setItem(22, GuiItemFactory.createItem(Material.LIME_DYE, "§aClean Record!",
                            List.of("§7You have zero punishments on record.", "§7Keep up the great community spirit!")));
                } else {
                    for (int i = 0; i < history.size() && i < slots.length; i++) {
                        SqlStorage.PunishmentRecord r = history.get(i);
                        Material mat = switch (r.action().toUpperCase(Locale.ROOT)) {
                            case "BAN", "TEMP_BAN" -> Material.RED_DYE;
                            case "MUTE" -> Material.ORANGE_DYE;
                            case "WARN" -> Material.YELLOW_DYE;
                            default -> Material.PAPER;
                        };
                        inv.setItem(slots[i], GuiItemFactory.createItem(mat, "§e" + r.action() + " §8(" + df.format(new Date(r.createdAt())) + ")",
                                List.of("§7Reason: §f" + (r.reason().isBlank() ? "No reason specified" : r.reason()),
                                        "§7Staff: §b" + r.actorName(),
                                        "§7Status: " + (r.active() ? "§cActive" : "§7Expired / Resolved"))));
                    }
                }

                inv.setItem(47, GuiItemFactory.createItem(Material.BOOK, "§bOpen Full Quest Journal",
                List.of("§7View all quests in detail (/quests).")));
        inv.setItem(48, GuiItemFactory.createBackButton("§7Return to My Profile"));
                inv.setItem(49, GuiItemFactory.createCloseButton());
                GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
                player.openInventory(inv);
            });
        });
    }

    private void openSocialLinksEditor(Player player) {
        Map<String, String> links = groupManager.getSocialLinks(player.getUniqueId(), player.getName());
        Inventory inv = Bukkit.createInventory(new ProfileHolder(View.SOCIALS, player.getUniqueId(), player.getName()),
                36, "§8Social Media Links");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createItem(Material.NAME_TAG, "§bYour Social Media Links",
                List.of("§7Link handles so friends & players can", "§7connect with you via §f/myprofile " + player.getName() + "§7!")));

        int[] slots = {10, 11, 12, 14, 15, 16};
        for (int i = 0; i < SOCIAL_PLATFORMS.size() && i < slots.length; i++) {
            SocialPlatform sp = SOCIAL_PLATFORMS.get(i);
            String cur = links.getOrDefault(sp.key(), "");
            boolean linked = !cur.isBlank();
            ItemStack item = linked
                    ? GuiItemFactory.createGlowingItem(sp.icon(), "§a" + sp.label() + ": §f" + cur,
                    List.of("§eLeft-click: Update handle", "§cRight-click: Remove link"))
                    : GuiItemFactory.createItem(sp.icon(), "§7" + sp.label() + ": §8Not Linked",
                    List.of("§7Example: §f" + sp.example(), "§eClick to link in chat."));
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, sp.key());
                item.setItemMeta(meta);
            }
            inv.setItem(slots[i], item);
        }

        inv.setItem(30, GuiItemFactory.createBackButton("§7Return to My Profile"));
        inv.setItem(31, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openLanguageMenu(Player player) {
        String current = groupManager.getLanguage(player);
        Inventory inv = Bukkit.createInventory(new ProfileHolder(View.LANGUAGE, player.getUniqueId(), player.getName()),
                27, "§8Select Language / Idioma / 言語");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int[] slots = {10, 11, 12, 14, 15, 16};
        for (int i = 0; i < LocaleManager.LANGUAGES.size() && i < slots.length; i++) {
            LocaleManager.LanguageOption opt = LocaleManager.LANGUAGES.get(i);
            boolean active = opt.code().equalsIgnoreCase(current);
            ItemStack item = active
                    ? GuiItemFactory.createGlowingItem(Material.BOOK, "§a✔ " + opt.displayName() + " §8[" + opt.badge() + "]",
                    List.of("§aCurrently Active"))
                    : GuiItemFactory.createItem(Material.PAPER, "§f" + opt.displayName() + " §8[" + opt.badge() + "]",
                    List.of("§eClick to switch to " + opt.displayName()));
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, opt.code());
                item.setItemMeta(meta);
            }
            inv.setItem(slots[i], item);
        }

        inv.setItem(21, GuiItemFactory.createBackButton("§7Return to My Profile"));
        inv.setItem(22, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof ProfileHolder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        switch (holder.view) {
            case MAIN -> {
                switch (slot) {
                    case 19 -> openQuestTree(player);
                    case 20 -> MenuNavigation.navigate(player, "My Profile", () -> openSelfProfile(player),
                            () -> achievementManager.openMenu(player, player.getUniqueId(), player.getName(), null));
                    case 21 -> MenuNavigation.navigate(player, "My Profile", () -> openSelfProfile(player),
                            () -> collectiblesManager.openMain(player, null));
                    case 22 -> MenuNavigation.navigate(player, "My Profile", () -> openSelfProfile(player),
                            () -> rankStoreMenu.openStore(player, null));
                    case 23 -> openSocialLinksEditor(player);
                    case 24 -> openAccountStanding(player);
                    case 25 -> openLanguageMenu(player);
                    case 29 -> MenuNavigation.navigate(player, "My Profile", () -> openSelfProfile(player),
                            () -> friendManager.openFriendsGui(player, false, null));
                    case 31 -> MenuNavigation.navigate(player, "My Profile", () -> openSelfProfile(player),
                            () -> partyManager.openPartyGui(player, null));
                    case 33 -> MenuNavigation.navigate(player, "My Profile", () -> openSelfProfile(player),
                            () -> guildManager.openGuildGui(player, null));
                    case 40 -> MenuNavigation.navigate(player, "My Profile", () -> openSelfProfile(player),
                            () -> preferencesMenu.openMenu(player));
                    case 49 -> player.closeInventory();
                    default -> { }
                }
            }
            case PUBLIC_CARD -> {
                if (slot == 31) {
                    player.closeInventory();
                } else if (slot == 13) {
                    player.closeInventory();
                    sendPublicSocialLinksToChat(player, holder.targetUuid, holder.targetName);
                } else if (slot == 15) {
                    player.closeInventory();
                    friendManager.sendFriendRequest(player, holder.targetName);
                } else if (slot == 16) {
                    player.closeInventory();
                    player.performCommand("p invite " + holder.targetName);
                }
            }
            case QUEST_TREE -> {
                if (slot == 47) MenuNavigation.navigate(player, "Quest Tree", () -> openQuestTree(player), () -> questManager.openQuestsGui(player));
                else if (slot == 48) openSelfProfile(player);
                else if (slot == 49) player.closeInventory();
            }
            case STANDING -> {
                if (slot == 48) openSelfProfile(player);
                else if (slot == 49) player.closeInventory();
            }
            case SOCIALS -> {
                if (slot == 30) { openSelfProfile(player); return; }
                if (slot == 31) { player.closeInventory(); return; }
                ItemStack clicked = event.getCurrentItem();
                if (clicked == null || !clicked.hasItemMeta()) return;
                String platform = clicked.getItemMeta().getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
                if (platform == null) return;
                if (event.getClick().isRightClick()) {
                    groupManager.setSocialLink(player, platform, "");
                    player.sendMessage("§eRemoved your §b" + platform + " §elink.");
                    openSocialLinksEditor(player);
                } else {
                    pendingSocialInput.put(player.getUniqueId(), platform);
                    player.closeInventory();
                    player.sendMessage("§bSocials » §eType your §f" + platform + " §ehandle in chat (or 'cancel'):");
                }
            }
            case LANGUAGE -> {
                if (slot == 21) { openSelfProfile(player); return; }
                if (slot == 22) { player.closeInventory(); return; }
                ItemStack clicked = event.getCurrentItem();
                if (clicked == null || !clicked.hasItemMeta()) return;
                String code = clicked.getItemMeta().getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
                if (code == null) return;
                groupManager.setLanguage(player, code);
                LocaleManager.LanguageOption opt = LocaleManager.getOption(code);
                player.sendMessage(LocaleManager.tr(code, "msg.language_set").replace("{lang}", opt.displayName()));
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
                achievementManager.award(player, "polyglot");
                if (joinListener != null) joinListener.applyServerMode(player);
                openSelfProfile(player);
            }
        }
    }

    private void sendPublicSocialLinksToChat(Player viewer, UUID targetUuid, String targetName) {
        Map<String, String> links = groupManager.getSocialLinks(targetUuid, targetName);
        viewer.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        viewer.sendMessage("§b§l" + targetName + "'s Social Links");
        if (links.isEmpty()) {
            viewer.sendMessage("§7No social media accounts linked yet.");
        } else {
            for (SocialPlatform sp : SOCIAL_PLATFORMS) {
                String val = links.get(sp.key());
                if (val == null || val.isBlank()) continue;
                String clean = val.startsWith("@") && sp.prefixUrl().endsWith("@") ? val.substring(1) : val;
                if (!sp.prefixUrl().isEmpty()) {
                    String url = val.startsWith("http") ? val : (sp.prefixUrl() + clean);
                    viewer.sendMessage(Component.text("  • " + sp.label() + ": ", NamedTextColor.GRAY)
                            .append(Component.text(val, NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                                    .clickEvent(ClickEvent.openUrl(url))
                                    .hoverEvent(HoverEvent.showText(Component.text("Open " + url, NamedTextColor.GREEN)))));
                } else {
                    viewer.sendMessage(Component.text("  • " + sp.label() + ": ", NamedTextColor.GRAY)
                            .append(Component.text(val, NamedTextColor.LIGHT_PURPLE)
                                    .clickEvent(ClickEvent.copyToClipboard(val))
                                    .hoverEvent(HoverEvent.showText(Component.text("Click to copy", NamedTextColor.GRAY)))));
                }
            }
        }
        viewer.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        String platform = pendingSocialInput.remove(player.getUniqueId());
        if (platform == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!"cancel".equalsIgnoreCase(msg)) {
                String clean = msg.length() > 64 ? msg.substring(0, 64) : msg;
                groupManager.setSocialLink(player, platform, clean);
                player.sendMessage("§aLinked §b" + platform + " §ato §f" + clean + "§a!");
                achievementManager.award(player, "connected");
            }
            openSocialLinksEditor(player);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingSocialInput.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player on : Bukkit.getOnlinePlayers()) {
                if (on.getName().toLowerCase(Locale.ROOT).startsWith(p)) out.add(on.getName());
            }
            return out;
        }
        return Collections.emptyList();
    }

    private enum View { MAIN, PUBLIC_CARD, QUEST_TREE, STANDING, SOCIALS, LANGUAGE }

    private static final class ProfileHolder implements InventoryHolder {
        final View view;
        final UUID targetUuid;
        final String targetName;
        ProfileHolder(View view, UUID targetUuid, String targetName) {
            this.view = view;
            this.targetUuid = targetUuid;
            this.targetName = targetName;
        }
        @Override public Inventory getInventory() { return null; }
    }
}
