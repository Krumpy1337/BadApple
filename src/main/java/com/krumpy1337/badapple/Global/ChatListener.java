package com.krumpy1337.badapple.Global;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Collectibles.CollectiblesManager;
import com.krumpy1337.badapple.Local.Commands.BroadcastCommand;
import com.krumpy1337.badapple.Local.Commands.ChatMenuCommand;
import com.krumpy1337.badapple.Local.Commands.GroupMenuCommand;
import com.krumpy1337.badapple.Local.Commands.MyProfileCommand;
import com.krumpy1337.badapple.Local.Commands.PluginsMenuCommand;
import com.krumpy1337.badapple.Local.Commands.PrivateMessageCommand;
import com.krumpy1337.badapple.Local.Commands.ReportTicketManager;
import com.krumpy1337.badapple.Local.Commands.ServerBioCommand;
import com.krumpy1337.badapple.Local.Commands.StaffChatCommand;
import com.krumpy1337.badapple.Local.Commands.TablistMenuCommand;
import com.krumpy1337.badapple.Local.Management.BadAppleUpdater;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.NPC.NpcStudioCommand;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import com.krumpy1337.badapple.Local.PreGeneration.ChunkMenuCommand;
import com.krumpy1337.badapple.Local.Social.AuctionHouseManager;
import com.krumpy1337.badapple.Local.Social.FriendManager;
import com.krumpy1337.badapple.Local.Social.GuildManager;
import com.krumpy1337.badapple.Local.Social.PartyManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Formats and broadcasts chat messages with single Group hover, moderation guards, styling, mentions, and Postgres relay.
 */
public class ChatListener implements Listener {
    private static final long ANTI_SPAM_MIN_INTERVAL_MS = 750L;
    private static final long ANTI_SPAM_DUPLICATE_WINDOW_MS = 10_000L;

    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager = new GroupManager();
    private final AtomicLong lastSeenChatId = new AtomicLong(0L);
    private final AtomicBoolean pollScheduled = new AtomicBoolean(false);
    private final Map<UUID, Long> lastChatAt = new ConcurrentHashMap<>();
    private final Map<UUID, LastMessageRecord> lastMessages = new ConcurrentHashMap<>();
    private CollectiblesManager collectiblesManager;
    private MyProfileCommand myProfileCommand;
    private FriendManager friendManager;
    private PartyManager partyManager;
    private GuildManager guildManager;
    private ReportTicketManager reportTicketManager;
    private BadAppleUpdater badAppleUpdater;
    private AuctionHouseManager auctionHouseManager;

    public ChatListener(BadApple plugin, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
    }

    public void setSocialHooks(CollectiblesManager collectiblesManager, MyProfileCommand myProfileCommand,
                               FriendManager friendManager, PartyManager partyManager, GuildManager guildManager) {
        this.collectiblesManager = collectiblesManager;
        this.myProfileCommand = myProfileCommand;
        this.friendManager = friendManager;
        this.partyManager = partyManager;
        this.guildManager = guildManager;
    }

    public void setSystemHooks(ReportTicketManager reportTicketManager, BadAppleUpdater badAppleUpdater,
                               AuctionHouseManager auctionHouseManager) {
        this.reportTicketManager = reportTicketManager;
        this.badAppleUpdater = badAppleUpdater;
        this.auctionHouseManager = auctionHouseManager;
    }

    public boolean isCrossServerChatEnabled() {
        return plugin != null && plugin.getConfig().getBoolean("chat.cross-server", false);
    }

    public String resolveDisplayServerName() {
        return resolveServerLabel(plugin);
    }

    public static String resolveServerLabel(BadApple plugin) {
        if (plugin == null) return "Server";
        String raw = plugin.getConfig().getString("server.name", "");
        if (raw == null || raw.isBlank()) {
            raw = plugin.getConfig().getString("server.mode", "Server");
        }
        String trimmed = raw == null ? "Server" : raw.trim();
        if (trimmed.isEmpty()) return "Server";
        if ("smp".equalsIgnoreCase(trimmed)) return "SMP";
        if ("lobby".equalsIgnoreCase(trimmed)) return "Lobby";
        return Character.toUpperCase(trimmed.charAt(0)) + trimmed.substring(1);
    }

    public void startCrossServerPoller() {
        if (plugin == null || sqlStorage == null || !sqlStorage.isPostgres()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            lastSeenChatId.set(sqlStorage.getLatestChatId());
            Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::pollIncomingBatch, 20L, 40L);
        });
    }

    public void pollIncomingNow() {
        if (plugin == null || sqlStorage == null || !sqlStorage.isPostgres()) return;
        if (!pollScheduled.compareAndSet(false, true)) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                pollIncomingBatch();
            } finally {
                pollScheduled.set(false);
            }
        });
    }

    private void pollIncomingBatch() {
        String localServer = resolveDisplayServerName();
        List<SqlStorage.ChatRecord> incoming = sqlStorage.fetchChatSince(lastSeenChatId.get(), localServer, 25);
        for (SqlStorage.ChatRecord rec : incoming) {
            lastSeenChatId.accumulateAndGet(rec.id(), Math::max);
            String channel = rec.channel() == null ? "global" : rec.channel();
            switch (channel) {
                case "staff" -> StaffChatCommand.broadcastLocal(groupManager, rec.serverName(), rec.senderName(), rec.message());
                case "pm" -> {
                    Player target = Bukkit.getPlayerExact(rec.targetName());
                    if (target != null && groupManager.isPrivateMessagesEnabled(target)) {
                        UUID senderUuid = null;
                        try {
                            if (rec.senderUuid() != null && !rec.senderUuid().isBlank()) {
                                senderUuid = UUID.fromString(rec.senderUuid());
                            }
                        } catch (IllegalArgumentException ignored) { }
                        if (senderUuid != null && groupManager.isIgnoring(target, senderUuid)) {
                            break;
                        }
                        PrivateMessageCommand.deliverIncoming(target, rec.serverName(), rec.senderName(),
                                rec.groupName(), rec.prefix(), rec.message());
                        PrivateMessageCommand.notifySpy(rec.serverName(), rec.senderName(), rec.targetName(), rec.message());
                    }
                }
                case "broadcast" -> Bukkit.getScheduler().runTask(plugin, () ->
                        BroadcastCommand.displayBroadcastLocal(rec.message()));
                case "moderation" -> handleModerationRelay(rec);
                case "ticket" -> {
                    if (reportTicketManager != null) reportTicketManager.handleRelay(rec);
                }
                case "system" -> {
                    if ("UPDATE_BADAPPLE".equals(rec.message()) && badAppleUpdater != null) {
                        badAppleUpdater.stageUpdateAsync(null);
                    }
                }
                case "social" -> {
                    if (friendManager != null) friendManager.handleSocialRelay(rec);
                    if (partyManager != null) partyManager.handleSocialRelay(rec);
                    if (guildManager != null) guildManager.handleSocialRelay(rec);
                    if (auctionHouseManager != null) auctionHouseManager.handleRelay(rec);
                }
                default -> {
                    if (isCrossServerChatEnabled()) {
                        broadcastFormatted(rec.serverName(), rec.senderName(), rec.senderName(),
                                rec.groupName(), rec.prefix(), rec.suffix(), rec.message(), true);
                    }
                }
            }
        }
    }

    private void handleModerationRelay(SqlStorage.ChatRecord rec) {
        if (rec.targetName() == null || rec.targetName().isBlank() || rec.message() == null) return;
        String[] parts = rec.message().split("\\|", 2);
        String action = parts[0].toUpperCase(Locale.ROOT);
        String detail = parts.length > 1 ? parts[1] : "";
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player target = Bukkit.getPlayerExact(rec.targetName());
            if (target == null) return;
            switch (action) {
                case "KICK" -> target.kick(Component.text(detail.isEmpty() ? "Kicked by " + rec.senderName() : detail, NamedTextColor.RED));
                case "BAN" -> target.kick(Component.text("Banned: " + (detail.isEmpty() ? "Banned by staff" : detail) + "\nBy: " + rec.senderName(), NamedTextColor.RED));
                case "MUTE" -> target.sendMessage(Component.text("You have been muted by " + rec.senderName() + (detail.isEmpty() ? "" : ": " + detail), NamedTextColor.RED));
                case "UNMUTE" -> target.sendMessage(Component.text("You have been unmuted by " + rec.senderName() + ".", NamedTextColor.GREEN));
                default -> { }
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void chat(AsyncPlayerChatEvent chatEvent) {
        Player player = chatEvent.getPlayer();
        if (chatEvent.isCancelled() || PendingInputRegistry.shouldSuppressChatOrDm(player)) {
            chatEvent.setCancelled(true);
            return;
        }
        if (GroupMenuCommand.hasPendingInput(player)
                || ChunkMenuCommand.hasPendingInput(player)
                || PluginsMenuCommand.hasPendingInput(player)
                || ChatMenuCommand.hasPendingInput(player)
                || NpcStudioCommand.hasPendingInput(player)
                || ServerBioCommand.hasPendingInput(player)
                || (collectiblesManager != null && collectiblesManager.hasPendingInput(player))
                || (myProfileCommand != null && myProfileCommand.hasPendingInput(player))
                || (friendManager != null && friendManager.hasPendingInput(player))
                || (partyManager != null && partyManager.hasPendingInput(player))
                || (guildManager != null && guildManager.hasPendingInput(player))
                || com.krumpy1337.badapple.Local.Commands.KitManager.hasPendingInput(player)
                || com.krumpy1337.badapple.Local.Minigames.MinigameStudioCommand.hasPendingInput(player)
                || TablistMenuCommand.hasPendingInput(player)) {
            chatEvent.setCancelled(true);
            return;
        }

        if (StaffChatCommand.isStaffChatToggled(player)) {
            chatEvent.setCancelled(true);
            StaffChatCommand.sendStaffMessage(plugin, sqlStorage, groupManager, player, chatEvent.getMessage());
            return;
        }

        if (groupManager.isMuted(player) || player.hasMetadata("muted")) {
            chatEvent.setCancelled(true);
            player.sendMessage(Component.text("You are muted and cannot speak.", NamedTextColor.RED));
            return;
        }

        boolean bypasses = groupManager.isStaff(player) || player.hasPermission("badapple.bypass");
        String msg = chatEvent.getMessage();
        long now = System.currentTimeMillis();

        if (!bypasses) {
            if (plugin.getConfig().getBoolean("chat.muted", false)) {
                chatEvent.setCancelled(true);
                player.sendMessage(Component.text("Global chat is currently muted by staff.", NamedTextColor.RED));
                return;
            }

            int slowSeconds = plugin.getConfig().getInt("chat.slowmode-seconds", 0);
            if (slowSeconds > 0) {
                Long prev = lastChatAt.get(player.getUniqueId());
                if (prev != null) {
                    long elapsed = now - prev;
                    long required = slowSeconds * 1000L;
                    if (elapsed < required) {
                        chatEvent.setCancelled(true);
                        double rem = (required - elapsed) / 1000.0;
                        player.sendMessage(Component.text(
                                String.format(Locale.US, "Chat slowmode is active. Please wait %.1fs.", rem),
                                NamedTextColor.RED));
                        return;
                    }
                }
            }

            if (plugin.getConfig().getBoolean("chat.anti-spam", true)) {
                Long prev = lastChatAt.get(player.getUniqueId());
                if (prev != null && (now - prev) < ANTI_SPAM_MIN_INTERVAL_MS) {
                    chatEvent.setCancelled(true);
                    player.sendMessage(Component.text("You are sending messages too quickly.", NamedTextColor.RED));
                    return;
                }
                LastMessageRecord lastRec = lastMessages.get(player.getUniqueId());
                if (lastRec != null
                        && (now - lastRec.timestamp()) < ANTI_SPAM_DUPLICATE_WINDOW_MS
                        && lastRec.normalizedMessage().equals(msg.trim().toLowerCase(Locale.ROOT))) {
                    chatEvent.setCancelled(true);
                    player.sendMessage(Component.text("Please do not repeat the same message.", NamedTextColor.RED));
                    return;
                }
            }

            msg = TextUtil.filterBlockedWords(msg, plugin.getConfig().getStringList("chat.blocked-words"));
        }

        lastChatAt.put(player.getUniqueId(), now);
        lastMessages.put(player.getUniqueId(), new LastMessageRecord(msg.trim().toLowerCase(Locale.ROOT), now));
        chatEvent.setCancelled(true);

        boolean isTesting = groupManager.isTesting(player);
        String realGroup = groupManager.getRealGroup(player);
        String realRankName = (realGroup == null || realGroup.isEmpty()) ? "Player" : realGroup;
        String realPrefixText = groupManager.groupPrefix(realGroup);
        String suffixText = groupManager.getUserSuffix(player);
        String displayName = player.getDisplayName();
        boolean canUseColors = plugin.getConfig().getBoolean("chat.allow-player-colors", false)
                || player.hasPermission("badapple.chat.color")
                || bypasses;

        boolean crossServer = isCrossServerChatEnabled();
        String serverTag = crossServer ? resolveDisplayServerName() : null;
        if (isTesting) {
            String testGroup = groupManager.getGroup(player);
            String testRank = (testGroup == null || testGroup.isEmpty()) ? "Player" : testGroup;
            String testPrefix = groupManager.formatTestingPrefix(testRank);
            Component localTestingMsg = buildMessageComponent(
                    serverTag, player.getName(), displayName, testRank, testPrefix, suffixText, msg, false, canUseColors);
            player.sendMessage(localTestingMsg);
            broadcastFormattedExcluding(player.getUniqueId(), serverTag, player.getName(), displayName,
                    realRankName, realPrefixText, suffixText, msg, canUseColors);
        } else {
            broadcastFormatted(serverTag, player.getName(), displayName, realRankName, realPrefixText, suffixText, msg, canUseColors);
        }
        VerboseLogger.log("CHAT", player.getName() + " [" + (isTesting ? "testing:" + groupManager.getGroup(player) : realRankName) + "]: " + msg);
        notifyMentions(player, msg, bypasses);
        var discord = com.krumpy1337.badapple.Local.Management.DiscordBridge.getInstance();
        if (discord != null) {
            discord.sendChat(resolveDisplayServerName(), realRankName, player.getName(), msg);
        }

        if (crossServer && sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.publishChat(
                    resolveDisplayServerName(),
                    "global",
                    "",
                    player.getUniqueId().toString(),
                    player.getName(),
                    realRankName,
                    realPrefixText,
                    suffixText == null ? "" : suffixText.trim(),
                    msg
            );
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        lastChatAt.remove(uuid);
        lastMessages.remove(uuid);
    }

    public Component buildPreviewComponent(Player viewer) {
        String groupName = groupManager.getGroup(viewer);
        String rankName = (groupName == null || groupName.isEmpty()) ? "Player" : groupName;
        String prefixText = groupManager.isTesting(viewer)
                ? groupManager.formatTestingPrefix(rankName)
                : groupManager.groupPrefix(groupName);
        String suffixText = groupManager.getUserSuffix(viewer);
        String serverTag = isCrossServerChatEnabled() ? resolveDisplayServerName() : null;
        return buildMessageComponent(serverTag, viewer.getName(), viewer.getDisplayName(), rankName,
                prefixText, suffixText, "Hello from BadApple chat!", false, true);
    }

    private void notifyMentions(Player sender, String message, boolean senderIsStaff) {
        if (!plugin.getConfig().getBoolean("chat.mentions", true)) return;
        String lower = message.toLowerCase(Locale.ROOT);
        if (!lower.contains("@")) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Player recipient : Bukkit.getOnlinePlayers()) {
                if (recipient.getUniqueId().equals(sender.getUniqueId())) continue;
                if (VanishManager.isVanished(recipient) && !senderIsStaff) continue;
                if (!groupManager.isPrivateMessagesEnabled(recipient)) continue;
                if (lower.contains("@" + recipient.getName().toLowerCase(Locale.ROOT))) {
                    recipient.playSound(recipient.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f);
                }
            }
        });
    }

    private void broadcastFormatted(String serverTagOrNull, String senderName, String displayName, String groupName,
                                    String prefixText, String suffixText, String message, boolean canUseColors) {
        broadcastFormattedExcluding(null, serverTagOrNull, senderName, displayName, groupName, prefixText, suffixText, message, canUseColors);
    }

    private void broadcastFormattedExcluding(UUID excludeUuid, String serverTagOrNull, String senderName, String displayName, String groupName,
                                             String prefixText, String suffixText, String message, boolean canUseColors) {
        Component playerMessage = buildMessageComponent(
                serverTagOrNull, senderName, displayName, groupName, prefixText, suffixText, message, false, canUseColors);
        Component staffMessage = buildMessageComponent(
                serverTagOrNull, senderName, displayName, groupName, prefixText, suffixText, message, true, canUseColors);

        Player onlineSender = Bukkit.getPlayerExact(senderName);
        boolean senderIsStaff = onlineSender != null && groupManager.isStaff(onlineSender);
        for (Player recipient : Bukkit.getOnlinePlayers()) {
            if (excludeUuid != null && excludeUuid.equals(recipient.getUniqueId())) continue;
            if (onlineSender != null && !senderIsStaff && groupManager.isIgnoring(recipient, onlineSender.getUniqueId())) continue;
            recipient.sendMessage(groupManager.isStaff(recipient) ? staffMessage : playerMessage);
        }
        Bukkit.getConsoleSender().sendMessage(playerMessage);
    }

    private Component buildMessageComponent(String serverTagOrNull, String senderName, String displayName, String groupName,
                                            String prefixText, String suffixText, String message,
                                            boolean staffView, boolean canUseColors) {
        String groupDisplay = (groupName == null || groupName.isEmpty()) ? "Player" : groupName;

        Component serverComp = Component.empty();
        if (serverTagOrNull != null && !serverTagOrNull.isBlank()) {
            String tagFormat = plugin.getConfig().getString("chat.server-tag-format", "&8[&b{server}&8] ");
            serverComp = TextUtil.parse(tagFormat.replace("{server}", serverTagOrNull));
        }

        Component prefixComp = (prefixText == null || prefixText.isEmpty())
                ? Component.empty()
                : TextUtil.parse(prefixText)
                .hoverEvent(HoverEvent.showText(Component.text("Group: " + groupDisplay)));

        Player onlineSender = Bukkit.getPlayerExact(senderName);
        String guildTag = onlineSender == null ? "" : GuildManager.getCachedChatTag(onlineSender.getUniqueId());
        Component guildComp = guildTag.isEmpty() ? Component.empty() : TextUtil.parse(guildTag);

        boolean showNicks = plugin.getConfig().getBoolean("chat.show-nicknames", true);
        String nameColor = plugin.getConfig().getString("chat.name-color", "&f");
        Component baseNameComp;
        if (showNicks && displayName != null && !displayName.isBlank() && !displayName.equals(senderName)) {
            baseNameComp = TextUtil.parse(displayName);
        } else {
            baseNameComp = TextUtil.parse(nameColor + senderName);
        }
        if (suffixText != null && !suffixText.trim().isEmpty()) {
            baseNameComp = baseNameComp.append(Component.space()).append(TextUtil.parse(suffixText.trim()));
        }

        String sepTpl = plugin.getConfig().getString("chat.separator", " &a>> ");
        Component separator = TextUtil.parse(sepTpl);

        String msgColor = plugin.getConfig().getString("chat.message-color", "&f");
        Component messageComp = canUseColors
                ? TextUtil.parseSafePlayerText(msgColor + message)
                : TextUtil.formatLiteralWithPrefixStyle(msgColor, message);

        Component interactiveName = staffView
                ? baseNameComp
                .hoverEvent(HoverEvent.showText(Component.text(
                        "Group: " + groupDisplay + "\nClick to open Staff Profile")))
                .clickEvent(ClickEvent.runCommand("/profile " + senderName))
                : baseNameComp
                .hoverEvent(HoverEvent.showText(Component.text(
                        "Group: " + groupDisplay + "\nClick to message @" + senderName)))
                .clickEvent(ClickEvent.suggestCommand("/msg " + senderName + " "));

        return serverComp.append(guildComp).append(prefixComp).append(interactiveName).append(separator).append(messageComp);
    }

    private record LastMessageRecord(String normalizedMessage, long timestamp) {}
}
