package com.krumpy1337.badapple.Local.Permissions;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staff 2FA PIN verification (off by default): locks staff commands/OP until the player types their PIN in chat once per login.
 */
public final class StaffTwoFactorManager implements CommandExecutor, TabCompleter, Listener {
    private static final long CARRYOVER_WINDOW_MS = 180_000L;
    private static final int MAX_FAILURES = 5;
    private static final long COOLDOWN_MS = 5_000L;
    private static final Set<String> ALLOWED_WHEN_LOCKED = Set.of(
            "2fa", "twofa", "staff2fa",
            "help", "badapplehelp",
            "ping", "spawn", "bal", "balance", "coins", "baltop",
            "quests", "quest", "q", "compass"
    );

    private static volatile BadApple pluginRef;
    private static volatile SqlStorage sqlRef;
    private static volatile GroupManager groupManagerRef;
    private static final Map<UUID, String> VERIFIED_IP = new ConcurrentHashMap<>();
    private static final Map<UUID, FailedRecord> FAILED_ATTEMPTS = new ConcurrentHashMap<>();

    public StaffTwoFactorManager(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        pluginRef = plugin;
        sqlRef = sqlStorage;
        groupManagerRef = groupManager;
    }

    public static boolean isFeatureEnabled() {
        return pluginRef != null && pluginRef.getConfig().getBoolean("security.staff-2fa-enabled", false);
    }

    public static void setFeatureEnabled(boolean enabled) {
        if (pluginRef != null) {
            pluginRef.getConfig().set("security.staff-2fa-enabled", enabled);
            pluginRef.saveConfig();
        }
        if (sqlRef != null && sqlRef.isPostgres()) {
            sqlRef.setSetting("staff_2fa_enabled", String.valueOf(enabled));
        }
        VerboseLogger.log("2FA", "Staff 2FA verification set to " + (enabled ? "ENABLED" : "DISABLED"));
        if (Bukkit.getServer() != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (enabled) {
                    handleJoin(p);
                } else {
                    VERIFIED_IP.remove(p.getUniqueId());
                    FAILED_ATTEMPTS.remove(p.getUniqueId());
                    PermissionManager.applyGroupPermissions(p);
                    if (groupManagerRef != null) groupManagerRef.TabManager();
                }
            }
        }
    }

    public static boolean isVerified(Player player) {
        if (player == null) return false;
        return VERIFIED_IP.containsKey(player.getUniqueId());
    }

    public static boolean isLocked(Player player) {
        if (player == null || !isFeatureEnabled() || groupManagerRef == null) return false;
        if (!groupManagerRef.isRealStaff(player)) return false;
        return !isVerified(player);
    }

    public static boolean isValidPinFormat(String rawPin) {
        if (rawPin == null) return false;
        String trimmed = rawPin.trim();
        return trimmed.matches("^[A-Za-z0-9]{4,12}$") && !"cancel".equalsIgnoreCase(trimmed);
    }

    public static String hashPin(UUID uuid, String rawPin) {
        if (uuid == null || rawPin == null) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((uuid.toString() + ":badapple2fa:" + rawPin.trim()).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean hasPin(Player player) {
        if (groupManagerRef == null || player == null) return false;
        String h = groupManagerRef.getStaffPinHash(player.getUniqueId(), player.getName());
        return h != null && !h.isBlank();
    }

    private static String getPlayerIp(Player player) {
        if (player == null || player.getAddress() == null || player.getAddress().getAddress() == null) {
            return "127.0.0.1";
        }
        return player.getAddress().getAddress().getHostAddress();
    }

    public static void handleJoin(Player player) {
        if (player == null || !isFeatureEnabled() || groupManagerRef == null) return;
        if (!groupManagerRef.isRealStaff(player)) return;

        UUID uuid = player.getUniqueId();
        String ip = getPlayerIp(player);
        long now = System.currentTimeMillis();

        if (sqlRef != null && sqlRef.isPostgres()) {
            String raw = sqlRef.getSetting("2fa_session:" + uuid);
            if (raw != null && !raw.isBlank()) {
                int idx = raw.lastIndexOf(':');
                if (idx > 0) {
                    String savedIp = raw.substring(0, idx);
                    try {
                        long ts = Long.parseLong(raw.substring(idx + 1));
                        if (savedIp.equals(ip) && (now - ts) <= CARRYOVER_WINDOW_MS) {
                            VERIFIED_IP.put(uuid, ip);
                            sqlRef.setSetting("2fa_session:" + uuid, ip + ":" + now);
                            PermissionManager.applyGroupPermissions(player);
                            VerboseLogger.log("2FA", "Carried over verified 2FA session for " + player.getName());
                            return;
                        }
                    } catch (NumberFormatException ignored) { }
                }
            }
        }

        VERIFIED_IP.remove(uuid);
        PermissionManager.applyGroupPermissions(player);
        sendPinPrompt(player);
        VerboseLogger.log("2FA", "Locked staff session on join for " + player.getName());
    }

    public static void handleQuit(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        VERIFIED_IP.remove(uuid);
        FAILED_ATTEMPTS.remove(uuid);

        if (sqlRef != null && sqlRef.isPostgres() && pluginRef != null) {
            long quitTs = System.currentTimeMillis();
            Bukkit.getScheduler().runTaskLaterAsynchronously(pluginRef, () -> {
                String raw = sqlRef.getSetting("2fa_session:" + uuid);
                if (raw == null || raw.isBlank()) return;
                int idx = raw.lastIndexOf(':');
                if (idx > 0) {
                    try {
                        long ts = Long.parseLong(raw.substring(idx + 1));
                        if (ts <= quitTs) {
                            sqlRef.setSetting("2fa_session:" + uuid, "");
                        }
                    } catch (NumberFormatException ignored) {
                        sqlRef.setSetting("2fa_session:" + uuid, "");
                    }
                }
            }, 80L);
        }
    }

    private static void sendPinPrompt(Player player) {
        if (hasPin(player)) {
            player.sendMessage("§c§l[2FA] §eStaff verification required. §7Type your PIN in chat to unlock staff commands.");
        } else {
            player.sendMessage("§c§l[2FA] §eNo 2FA PIN set yet. §7Type a new 4-12 character alphanumeric PIN in chat (or §f/2fa set <pin>§7) to set & unlock.");
        }
    }

    private static void unlockPlayer(Player player) {
        UUID uuid = player.getUniqueId();
        String ip = getPlayerIp(player);
        VERIFIED_IP.put(uuid, ip);
        FAILED_ATTEMPTS.remove(uuid);

        if (sqlRef != null && sqlRef.isPostgres() && pluginRef != null) {
            long now = System.currentTimeMillis();
            Bukkit.getScheduler().runTaskAsynchronously(pluginRef, () ->
                    sqlRef.setSetting("2fa_session:" + uuid, ip + ":" + now));
        }

        Runnable apply = () -> {
            if (!player.isOnline()) return;
            PermissionManager.applyGroupPermissions(player);
            if (groupManagerRef != null) groupManagerRef.TabManager();
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f);
            player.sendMessage("§a§l[2FA] §aVerified! Staff commands & permissions unlocked for this session.");
        };
        if (Bukkit.isPrimaryThread() || pluginRef == null) {
            apply.run();
        } else {
            Bukkit.getScheduler().runTask(pluginRef, apply);
        }
        VerboseLogger.log("2FA", "Unlocked staff session for " + player.getName());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (!isLocked(player)) return;

        // Always cancel chat while locked so PINs never leak publicly
        event.setCancelled(true);

        UUID uuid = player.getUniqueId();
        FailedRecord failed = FAILED_ATTEMPTS.get(uuid);
        long now = System.currentTimeMillis();
        if (failed != null && failed.lockedUntil > now) {
            long rem = Math.max(1L, (failed.lockedUntil - now + 999L) / 1000L);
            player.sendMessage(Component.text("[2FA] Too many failed attempts. Wait " + rem + "s.", NamedTextColor.RED));
            return;
        }

        String input = event.getMessage().trim();
        if (!hasPin(player)) {
            if (!isValidPinFormat(input)) {
                player.sendMessage(Component.text("[2FA] PIN must be 4-12 alphanumeric characters with no spaces.", NamedTextColor.RED));
                return;
            }
            groupManagerRef.setStaffPinHash(uuid, player.getName(), hashPin(uuid, input));
            player.sendMessage(Component.text("[2FA] PIN saved securely.", NamedTextColor.GREEN));
            unlockPlayer(player);
            return;
        }

        String stored = groupManagerRef.getStaffPinHash(uuid, player.getName());
        byte[] attemptBytes = hashPin(uuid, input).getBytes(StandardCharsets.UTF_8);
        byte[] storedBytes = stored.getBytes(StandardCharsets.UTF_8);
        if (MessageDigest.isEqual(attemptBytes, storedBytes)) {
            unlockPlayer(player);
        } else {
            int nextCount = (failed == null ? 0 : failed.count) + 1;
            long lockUntil = nextCount >= MAX_FAILURES ? now + COOLDOWN_MS : 0L;
            FAILED_ATTEMPTS.put(uuid, new FailedRecord(nextCount >= MAX_FAILURES ? 0 : nextCount, lockUntil));
            VerboseLogger.log("2FA", "Failed PIN attempt for " + player.getName() + " (attempt " + nextCount + ")");
            player.sendMessage(Component.text(lockUntil > 0L
                    ? "[2FA] Incorrect PIN. Locked for 5s."
                    : "[2FA] Incorrect PIN. Try again in chat.", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!isLocked(player)) return;

        String raw = event.getMessage().trim();
        if (!raw.startsWith("/")) return;
        String withoutSlash = raw.substring(1).trim();
        String firstToken = withoutSlash.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        int colon = firstToken.indexOf(':');
        if (colon >= 0 && colon + 1 < firstToken.length()) {
            firstToken = firstToken.substring(colon + 1);
        }

        if (ALLOWED_WHEN_LOCKED.contains(firstToken)) return;

        event.setCancelled(true);
        sendPinPrompt(player);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            return handleConsoleCommand(sender, args);
        }
        if (groupManagerRef == null || !groupManagerRef.isRealStaff(player)) {
            player.sendMessage("§cStaff rank required.");
            return true;
        }

        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            player.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            player.sendMessage("§b§lStaff 2FA Status");
            player.sendMessage(" §7Global 2FA: " + (isFeatureEnabled() ? "§aENABLED" : "§cDISABLED"));
            player.sendMessage(" §7Your PIN: " + (hasPin(player) ? "§aConfigured" : "§eNot set"));
            player.sendMessage(" §7Session: " + (isLocked(player) ? "§cLOCKED (type PIN in chat)" : "§aUNLOCKED"));
            player.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "set" -> {
                if (hasPin(player) && isLocked(player)) {
                    player.sendMessage("§cType your current PIN in chat to unlock before changing it.");
                    return true;
                }
                if (hasPin(player)) {
                    player.sendMessage("§cYou already have a PIN. Use §e/2fa change <oldPin> <newPin>§c.");
                    return true;
                }
                if (args.length < 2 || !isValidPinFormat(args[1])) {
                    player.sendMessage("§cUsage: /2fa set <4-12 alphanumeric chars>");
                    return true;
                }
                groupManagerRef.setStaffPinHash(player.getUniqueId(), player.getName(), hashPin(player.getUniqueId(), args[1]));
                player.sendMessage("§a2FA PIN configured.");
                if (isLocked(player)) unlockPlayer(player);
            }
            case "change" -> {
                if (isLocked(player)) {
                    player.sendMessage("§cType your current PIN in chat to unlock first.");
                    return true;
                }
                if (!hasPin(player)) {
                    player.sendMessage("§cNo PIN set yet. Use §e/2fa set <pin>§c.");
                    return true;
                }
                if (args.length < 3 || !isValidPinFormat(args[2])) {
                    player.sendMessage("§cUsage: /2fa change <oldPin> <newPin>");
                    return true;
                }
                String stored = groupManagerRef.getStaffPinHash(player.getUniqueId(), player.getName());
                if (!MessageDigest.isEqual(
                        hashPin(player.getUniqueId(), args[1]).getBytes(StandardCharsets.UTF_8),
                        stored.getBytes(StandardCharsets.UTF_8))) {
                    player.sendMessage("§cOld PIN does not match.");
                    return true;
                }
                groupManagerRef.setStaffPinHash(player.getUniqueId(), player.getName(), hashPin(player.getUniqueId(), args[2]));
                player.sendMessage("§a2FA PIN updated.");
            }
            case "toggle" -> {
                if (isLocked(player) || !groupManagerRef.isRealAdminOrHigher(player)) {
                    player.sendMessage("§cUnlocked Admin or Developer rank required.");
                    return true;
                }
                boolean next = args.length >= 2
                        ? ("on".equalsIgnoreCase(args[1]) || "enable".equalsIgnoreCase(args[1]) || "true".equalsIgnoreCase(args[1]))
                        : !isFeatureEnabled();
                setFeatureEnabled(next);
                player.sendMessage("§7Staff 2FA verification is now " + (next ? "§aENABLED" : "§cDISABLED") + "§7.");
            }
            case "reset" -> {
                if (isLocked(player) || !groupManagerRef.isRealAdminOrHigher(player)) {
                    player.sendMessage("§cUnlocked Admin or Developer rank required.");
                    return true;
                }
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /2fa reset <player>");
                    return true;
                }
                resetPlayerPin(sender, args[1]);
            }
            default -> player.sendMessage("§cUsage: /2fa <status|set <pin>|change <old> <new>|toggle|reset <player>>");
        }
        return true;
    }

    private boolean handleConsoleCommand(CommandSender sender, String[] args) {
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            sender.sendMessage("Staff 2FA is " + (isFeatureEnabled() ? "ENABLED" : "DISABLED"));
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("toggle".equals(sub)) {
            boolean next = args.length >= 2
                    ? ("on".equalsIgnoreCase(args[1]) || "enable".equalsIgnoreCase(args[1]) || "true".equalsIgnoreCase(args[1]))
                    : !isFeatureEnabled();
            setFeatureEnabled(next);
            sender.sendMessage("Staff 2FA is now " + (next ? "ENABLED" : "DISABLED"));
            return true;
        }
        if ("reset".equals(sub) && args.length >= 2) {
            resetPlayerPin(sender, args[1]);
            return true;
        }
        sender.sendMessage("Usage: /2fa <status|toggle [on|off]|reset <player>>");
        return true;
    }

    private void resetPlayerPin(CommandSender actor, String targetName) {
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            groupManagerRef.setStaffPinHash(online.getUniqueId(), online.getName(), "");
            VERIFIED_IP.remove(online.getUniqueId());
            PermissionManager.applyGroupPermissions(online);
            if (isFeatureEnabled() && groupManagerRef.isRealStaff(online)) {
                sendPinPrompt(online);
            }
            actor.sendMessage("§aReset 2FA PIN for §f" + online.getName() + "§a.");
            VerboseLogger.log("2FA", actor.getName() + " reset 2FA PIN for " + online.getName());
            return;
        }
        var offline = Bukkit.getOfflinePlayerIfCached(targetName);
        if (offline == null || !offline.hasPlayedBefore()) {
            actor.sendMessage("§cPlayer '" + targetName + "' not found.");
            return;
        }
        groupManagerRef.setStaffPinHash(offline.getUniqueId(), offline.getName(), "");
        actor.sendMessage("§aReset 2FA PIN for offline player §f" + targetName + "§a.");
        VerboseLogger.log("2FA", actor.getName() + " reset 2FA PIN for " + targetName);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> opts = new ArrayList<>(List.of("status", "set", "change"));
            if (!(sender instanceof Player p) || (groupManagerRef != null && groupManagerRef.isRealAdminOrHigher(p) && !isLocked(p))) {
                opts.add("toggle");
                opts.add("reset");
            }
            List<String> out = new ArrayList<>();
            for (String s : opts) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        if (args.length == 2 && "toggle".equalsIgnoreCase(args[0])) {
            return List.of("on", "off");
        }
        if (args.length == 2 && "reset".equalsIgnoreCase(args[0])) {
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    out.add(p.getName());
                }
            }
            return out;
        }
        return Collections.emptyList();
    }

    private record FailedRecord(int count, long lockedUntil) {}
}
