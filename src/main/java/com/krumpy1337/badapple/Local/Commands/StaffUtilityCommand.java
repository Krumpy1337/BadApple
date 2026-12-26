package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staff and world utility commands replacing EssentialsX:
 * /invsee, /seen, /whois, /socialspy, /god, /speed, /day, /night, /sun, /rain.
 */
public final class StaffUtilityCommand implements CommandExecutor, TabCompleter, Listener {
    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;
    private final Set<UUID> godPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> socialSpyPlayers = ConcurrentHashMap.newKeySet();

    public StaffUtilityCommand(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
        PrivateMessageCommand.setSpySink(this::onPrivateMessageSpy);
    }

    private boolean hasPerm(CommandSender sender, String perm) {
        return VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission(perm)
                || sender.hasPermission("badapple.admin");
    }

    public void onPrivateMessageSpy(String server, String senderName, String targetName, String message) {
        if (socialSpyPlayers.isEmpty()) return;
        String prefix = (server == null || server.isBlank()) ? "[Spy] " : "[Spy | " + server + "] ";
        Component line = Component.text(prefix + senderName + " -> " + targetName + ": ", NamedTextColor.GRAY)
                .append(Component.text(message, NamedTextColor.WHITE));
        Runnable sendTask = () -> {
            for (UUID spyId : socialSpyPlayers) {
                Player spy = Bukkit.getPlayer(spyId);
                if (spy != null && !spy.getName().equalsIgnoreCase(senderName) && !spy.getName().equalsIgnoreCase(targetName)) {
                    spy.sendMessage(line);
                }
            }
        };
        if (Bukkit.isPrimaryThread()) {
            sendTask.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, sendTask);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && godPlayers.contains(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        godPlayers.remove(id);
        socialSpyPlayers.remove(id);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        switch (name) {
            case "invsee" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.invsee")) {
                    player.sendMessage("§cYou do not have permission to use /invsee.");
                    return true;
                }
                if (args.length < 1) {
                    player.sendMessage("§cUsage: /invsee <player>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null) {
                    player.sendMessage("§cPlayer '" + args[0] + "' is not online.");
                    return true;
                }
                player.openInventory(target.getInventory());
                return true;
            }
            case "seen" -> {
                if (!hasPerm(sender, "badapple.seen")) {
                    sender.sendMessage("§cYou do not have permission to use /seen.");
                    return true;
                }
                if (args.length < 1) {
                    sender.sendMessage("§cUsage: /seen <player>");
                    return true;
                }
                handleSeen(sender, args[0]);
                return true;
            }
            case "whois" -> {
                if (!hasPerm(sender, "badapple.whois")) {
                    sender.sendMessage("§cYou do not have permission to use /whois.");
                    return true;
                }
                if (args.length < 1) {
                    sender.sendMessage("§cUsage: /whois <player>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null) {
                    sender.sendMessage("§cPlayer '" + args[0] + "' is not online. Try /seen " + args[0] + ".");
                    return true;
                }
                sender.sendMessage("§6§lWhois: §f" + target.getName());
                sender.sendMessage("§7UUID: §f" + target.getUniqueId());
                sender.sendMessage("§7Group: §f" + groupManager.getRealGroup(target)
                        + " §7| Coins: §e" + groupManager.getCoins(target));
                sender.sendMessage("§7Mode: §f" + target.getGameMode().name()
                        + " §7| Fly: §f" + (target.getAllowFlight() ? "ON" : "OFF")
                        + " §7| God: §f" + (godPlayers.contains(target.getUniqueId()) ? "ON" : "OFF")
                        + " §7| Vanish: §f" + (VanishManager.isVanished(target) ? "ON" : "OFF"));
                sender.sendMessage(String.format(Locale.US, "§7Location: §f%s (%.1f, %.1f, %.1f) §7| Ping: §f%dms",
                        target.getWorld().getName(), target.getLocation().getX(), target.getLocation().getY(),
                        target.getLocation().getZ(), target.getPing()));
                if (target.getAddress() != null && target.getAddress().getAddress() != null) {
                    sender.sendMessage("§7IP: §f" + target.getAddress().getAddress().getHostAddress());
                }
                return true;
            }
            case "socialspy" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.socialspy")) {
                    player.sendMessage("§cYou do not have permission to use /socialspy.");
                    return true;
                }
                UUID id = player.getUniqueId();
                boolean enabled = socialSpyPlayers.contains(id) ? !socialSpyPlayers.remove(id) : socialSpyPlayers.add(id);
                player.sendMessage(enabled ? "§aSocialSpy §lENABLED§a." : "§cSocialSpy §lDISABLED§c.");
                return true;
            }
            case "god" -> {
                if (!hasPerm(sender, "badapple.god")) {
                    sender.sendMessage("§cYou do not have permission to use /god.");
                    return true;
                }
                Player target;
                if (args.length >= 1) {
                    if (!hasPerm(sender, "badapple.god.other")) {
                        sender.sendMessage("§cYou do not have permission to toggle god mode on others.");
                        return true;
                    }
                    target = Bukkit.getPlayerExact(args[0]);
                    if (target == null) {
                        sender.sendMessage("§cPlayer '" + args[0] + "' is not online.");
                        return true;
                    }
                } else if (sender instanceof Player p) {
                    target = p;
                } else {
                    sender.sendMessage("§cUsage: /god <player>");
                    return true;
                }
                UUID id = target.getUniqueId();
                boolean enabled = godPlayers.contains(id) ? !godPlayers.remove(id) : godPlayers.add(id);
                target.sendMessage(enabled ? "§aGod mode §lENABLED§a." : "§cGod mode §lDISABLED§c.");
                if (!target.equals(sender)) {
                    sender.sendMessage("§aGod mode " + (enabled ? "enabled" : "disabled") + " for §f" + target.getName() + "§a.");
                }
                return true;
            }
            case "speed" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.speed")) {
                    player.sendMessage("§cYou do not have permission to use /speed.");
                    return true;
                }
                if (args.length < 1) {
                    player.sendMessage("§cUsage: /speed <1-10|reset> [walk|fly]");
                    return true;
                }
                if ("reset".equalsIgnoreCase(args[0])) {
                    player.setWalkSpeed(0.2f);
                    player.setFlySpeed(0.1f);
                    player.sendMessage("§aWalk and fly speeds reset to default.");
                    return true;
                }
                float val;
                try {
                    val = Float.parseFloat(args[0]);
                } catch (NumberFormatException ex) {
                    player.sendMessage("§cSpeed must be a number between 0 and 10 (or 'reset').");
                    return true;
                }
                val = Math.max(0f, Math.min(10f, val));
                String mode = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : (player.isFlying() ? "fly" : "walk");
                if ("fly".equals(mode)) {
                    player.setFlySpeed(Math.min(1.0f, val * 0.1f));
                    player.sendMessage("§aFly speed set to §f" + val + "§a.");
                } else {
                    player.setWalkSpeed(Math.min(1.0f, val == 1f ? 0.2f : val * 0.1f));
                    player.sendMessage("§aWalk speed set to §f" + val + "§a.");
                }
                return true;
            }
            case "day", "night" -> {
                if (!hasPerm(sender, "badapple.time")) {
                    sender.sendMessage("§cYou do not have permission to change world time.");
                    return true;
                }
                World world = sender instanceof Player p ? p.getWorld() : Bukkit.getWorlds().get(0);
                long ticks = "day".equals(name) ? 1000L : 13000L;
                world.setTime(ticks);
                sender.sendMessage("§aSet time in §f" + world.getName() + " §ato §f" + name + "§a.");
                return true;
            }
            case "sun", "rain" -> {
                if (!hasPerm(sender, "badapple.weather")) {
                    sender.sendMessage("§cYou do not have permission to change weather.");
                    return true;
                }
                World world = sender instanceof Player p ? p.getWorld() : Bukkit.getWorlds().get(0);
                boolean storm = "rain".equals(name);
                world.setStorm(storm);
                world.setThundering(false);
                sender.sendMessage("§aSet weather in §f" + world.getName() + " §ato §f" + name + "§a.");
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private void handleSeen(CommandSender sender, String targetName) {
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null && (!VanishManager.isVanished(online) || hasPerm(sender, "badapple.vanish"))) {
            String ip = (online.getAddress() != null && online.getAddress().getAddress() != null)
                    ? online.getAddress().getAddress().getHostAddress() : "unknown";
            sender.sendMessage("§a" + online.getName() + " §7is currently §aONLINE §7here (IP: §f" + ip + "§7).");
            return;
        }
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                var entry = sqlStorage.findPlayerUuidByName(targetName);
                SqlStorage.PresenceRecord rec = entry != null ? sqlStorage.getPresence(entry.getKey()) : null;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (rec != null) {
                        String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(rec.updatedAt()));
                        String state = rec.online() && (System.currentTimeMillis() - rec.updatedAt()) <= 90_000L
                                ? "§aONLINE on §f" + rec.serverName()
                                : "§cOFFLINE §7(last on §f" + rec.serverName() + " §7at §f" + when + "§7)";
                        sender.sendMessage("§f" + entry.getValue() + " §7is " + state);
                    } else {
                        reportOfflineSeen(sender, targetName);
                    }
                });
            });
            return;
        }
        reportOfflineSeen(sender, targetName);
    }

    private static void reportOfflineSeen(CommandSender sender, String targetName) {
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(targetName);
        if (cached == null || cached.getLastSeen() <= 0L) {
            sender.sendMessage("§cNo seen history found for '" + targetName + "'.");
            return;
        }
        String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(cached.getLastSeen()));
        sender.sendMessage("§f" + (cached.getName() != null ? cached.getName() : targetName)
                + " §7was last seen on §f" + when + "§7.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            if ("speed".equals(name)) {
                return Arrays.asList("1", "2", "3", "5", "10", "reset");
            }
            if ("invsee".equals(name) || "seen".equals(name) || "whois".equals(name) || "god".equals(name)) {
                String prefix = args[0].toLowerCase(Locale.ROOT);
                List<String> out = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(p.getName());
                }
                return out;
            }
        }
        if (args.length == 2 && "speed".equals(name)) {
            return Arrays.asList("walk", "fly");
        }
        return Collections.emptyList();
    }
}
