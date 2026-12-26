package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Essentials-replacement player utility commands: /list, /rules, /afk, /ignore, /tpr,
 * virtual stations (/workbench, /anvil, /grindstone, /smithingtable, /stonecutter,
 * /cartographytable, /loom), /enderchest, /hat, /ptime, /pweather, /feed, /heal, /near, /dispose.
 */
public final class PlayerUtilityCommand implements CommandExecutor, TabCompleter, Listener {
    private static final List<String> DEFAULT_RULES = List.of(
            "&e1. &fBe respectful to all players and staff.",
            "&e2. &fNo griefing, stealing, or exploiting bugs.",
            "&e3. &fNo hacked clients, x-ray, or unfair automation.",
            "&e4. &fKeep chat clean and follow staff instructions."
    );

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final HomeWarpManager homeWarpManager;
    private final Set<UUID> afkPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> tprCooldowns = new ConcurrentHashMap<>();

    public PlayerUtilityCommand(BadApple plugin, GroupManager groupManager, HomeWarpManager homeWarpManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.homeWarpManager = homeWarpManager;
    }

    public boolean isAfk(UUID uuid) {
        return uuid != null && afkPlayers.contains(uuid);
    }

    private boolean hasPerm(CommandSender sender, String perm) {
        return VanillaOpManager.isEffectiveOp(sender)
                || sender.hasPermission(perm)
                || sender.hasPermission("badapple.admin");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        afkPlayers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!afkPlayers.contains(player.getUniqueId())) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        if (from.getBlockX() != to.getBlockX() || from.getBlockY() != to.getBlockY() || from.getBlockZ() != to.getBlockZ()) {
            setAfk(player, false);
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (afkPlayers.contains(player.getUniqueId())) {
            Bukkit.getScheduler().runTask(plugin, () -> setAfk(player, false));
        }
    }

    @EventHandler
    public void onDisposeClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof DisposeHolder) {
            event.getInventory().clear();
        }
    }

    private void setAfk(Player player, boolean afk) {
        UUID uuid = player.getUniqueId();
        boolean changed = afk ? afkPlayers.add(uuid) : afkPlayers.remove(uuid);
        if (!changed) return;
        String msg = afk
                ? "§7* §f" + player.getName() + " §7is now AFK."
                : "§7* §f" + player.getName() + " §7is no longer AFK.";
        if (!VanishManager.isVanished(player)) {
            Bukkit.broadcast(Component.text(msg));
        } else {
            player.sendMessage(msg);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        switch (name) {
            case "list" -> {
                if (!hasPerm(sender, "badapple.list")) {
                    sender.sendMessage("§cYou do not have permission to use /list.");
                    return true;
                }
                boolean isStaff = !(sender instanceof Player p) || groupManager.isStaff(p);
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    boolean vanished = VanishManager.isVanished(p);
                    if (vanished && !isStaff) continue;
                    String group = groupManager.getGroup(p);
                    String entry = "§f" + p.getName() + " §8(§7" + group + "§8)"
                            + (afkPlayers.contains(p.getUniqueId()) ? " §7[AFK]" : "")
                            + (vanished ? " §d[V]" : "");
                    names.add(entry);
                }
                sender.sendMessage("§8§m----------------------------------------");
                sender.sendMessage("§aOnline Players §7(" + names.size() + "/" + Bukkit.getMaxPlayers() + "): "
                        + (names.isEmpty() ? "§7None" : String.join("§7, ", names)));
                sender.sendMessage("§8§m----------------------------------------");
                return true;
            }
            case "rules" -> {
                if (!hasPerm(sender, "badapple.rules")) {
                    sender.sendMessage("§cYou do not have permission to view rules.");
                    return true;
                }
                List<String> rules = plugin.getConfig().getStringList("rules");
                if (rules == null || rules.isEmpty()) rules = DEFAULT_RULES;
                sender.sendMessage("§6§lServer Rules");
                for (String line : rules) {
                    sender.sendMessage(line.replace('&', '§'));
                }
                return true;
            }
            case "afk" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cOnly players can toggle AFK.");
                    return true;
                }
                if (!hasPerm(sender, "badapple.afk")) {
                    player.sendMessage("§cYou do not have permission to use /afk.");
                    return true;
                }
                setAfk(player, !afkPlayers.contains(player.getUniqueId()));
                return true;
            }
            case "ignore" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cOnly players can manage ignore lists.");
                    return true;
                }
                if (!hasPerm(sender, "badapple.ignore")) {
                    player.sendMessage("§cYou do not have permission to use /ignore.");
                    return true;
                }
                if (args.length == 0 || "list".equalsIgnoreCase(args[0])) {
                    List<UUID> ignored = groupManager.getIgnoredUuids(player);
                    if (ignored.isEmpty()) {
                        player.sendMessage("§7You are not ignoring any players.");
                    } else {
                        List<String> names = new ArrayList<>();
                        for (UUID id : ignored) {
                            OfflinePlayer op = Bukkit.getOfflinePlayer(id);
                            names.add(op.getName() != null ? op.getName() : id.toString().substring(0, 8));
                        }
                        player.sendMessage("§eIgnored players (" + names.size() + "): §f" + String.join(", ", names));
                    }
                    return true;
                }
                Player onlineTarget = Bukkit.getPlayerExact(args[0]);
                UUID targetUuid = onlineTarget != null ? onlineTarget.getUniqueId() : null;
                String targetName = onlineTarget != null ? onlineTarget.getName() : args[0];
                if (onlineTarget != null && groupManager.isStaff(onlineTarget)) {
                    player.sendMessage("§cYou cannot ignore staff members.");
                    return true;
                }
                if (targetUuid == null) {
                    OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(args[0]);
                    if (cached != null) {
                        targetUuid = cached.getUniqueId();
                        if (cached.getName() != null) targetName = cached.getName();
                    }
                }
                if (targetUuid == null) {
                    player.sendMessage("§cPlayer '" + args[0] + "' has not played here or is not online.");
                    return true;
                }
                if (targetUuid.equals(player.getUniqueId())) {
                    player.sendMessage("§cYou cannot ignore yourself.");
                    return true;
                }
                boolean nowIgnored = groupManager.toggleIgnore(player, targetUuid);
                player.sendMessage(nowIgnored
                        ? "§eNow ignoring §f" + targetName + "§e. Use §f/ignore " + targetName + " §eto unignore."
                        : "§aNo longer ignoring §f" + targetName + "§a.");
                return true;
            }
            case "tpr" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§cOnly players can use /tpr.");
                    return true;
                }
                if (!hasPerm(sender, "badapple.tpr")) {
                    player.sendMessage("§cYou do not have permission to use random teleport.");
                    return true;
                }
                handleRandomTeleport(player);
                return true;
            }
            case "workbench" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.workbench")) {
                    player.sendMessage("§cYou do not have permission to use /workbench.");
                    return true;
                }
                player.openWorkbench(null, true);
                return true;
            }
            case "anvil" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.anvil")) {
                    player.sendMessage("§cYou do not have permission to use /anvil.");
                    return true;
                }
                player.openAnvil(null, true);
                return true;
            }
            case "grindstone" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.grindstone")) {
                    player.sendMessage("§cYou do not have permission to use /grindstone.");
                    return true;
                }
                player.openGrindstone(null, true);
                return true;
            }
            case "smithingtable" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.smithingtable")) {
                    player.sendMessage("§cYou do not have permission to use /smithingtable.");
                    return true;
                }
                player.openSmithingTable(null, true);
                return true;
            }
            case "stonecutter" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.stonecutter")) {
                    player.sendMessage("§cYou do not have permission to use /stonecutter.");
                    return true;
                }
                player.openStonecutter(null, true);
                return true;
            }
            case "cartographytable" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.cartographytable")) {
                    player.sendMessage("§cYou do not have permission to use /cartographytable.");
                    return true;
                }
                player.openCartographyTable(null, true);
                return true;
            }
            case "loom" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.loom")) {
                    player.sendMessage("§cYou do not have permission to use /loom.");
                    return true;
                }
                player.openLoom(null, true);
                return true;
            }
            case "enderchest" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.enderchest")) {
                    player.sendMessage("§cYou do not have permission to open your ender chest.");
                    return true;
                }
                if (args.length >= 1) {
                    if (!hasPerm(player, "badapple.enderchest.other")) {
                        player.sendMessage("§cYou do not have permission to inspect another player's ender chest.");
                        return true;
                    }
                    Player target = Bukkit.getPlayerExact(args[0]);
                    if (target == null) {
                        player.sendMessage("§cPlayer '" + args[0] + "' is not online.");
                        return true;
                    }
                    player.openInventory(target.getEnderChest());
                    return true;
                }
                player.openInventory(player.getEnderChest());
                return true;
            }
            case "hat" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.hat")) {
                    player.sendMessage("§cYou do not have permission to use /hat.");
                    return true;
                }
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand.getType() == Material.AIR) {
                    player.sendMessage("§cHold an item in your main hand to wear it as a hat.");
                    return true;
                }
                ItemStack prevHelmet = player.getInventory().getHelmet();
                ItemStack newHat = hand.clone();
                newHat.setAmount(1);
                if (hand.getAmount() > 1) {
                    hand.setAmount(hand.getAmount() - 1);
                    player.getInventory().setItemInMainHand(hand);
                    if (prevHelmet != null && prevHelmet.getType() != Material.AIR) {
                        var left = player.getInventory().addItem(prevHelmet);
                        left.values().forEach(it -> player.getWorld().dropItemNaturally(player.getLocation(), it));
                    }
                } else {
                    player.getInventory().setItemInMainHand(prevHelmet);
                }
                player.getInventory().setHelmet(newHat);
                player.sendMessage("§aEnjoy your new hat!");
                return true;
            }
            case "ptime" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.ptime")) {
                    player.sendMessage("§cYou do not have permission to change personal time.");
                    return true;
                }
                if (args.length == 0) {
                    player.sendMessage("§cUsage: /ptime <day|noon|night|midnight|ticks|reset>");
                    return true;
                }
                String val = args[0].toLowerCase(Locale.ROOT);
                if ("reset".equals(val)) {
                    player.resetPlayerTime();
                    player.sendMessage("§aPersonal time reset to server time.");
                    return true;
                }
                Long ticks = switch (val) {
                    case "day", "morning" -> 1000L;
                    case "noon" -> 6000L;
                    case "sunset", "dusk" -> 12000L;
                    case "night" -> 13000L;
                    case "midnight" -> 18000L;
                    default -> {
                        try {
                            yield Long.parseLong(val);
                        } catch (NumberFormatException ex) {
                            yield null;
                        }
                    }
                };
                if (ticks == null) {
                    player.sendMessage("§cUsage: /ptime <day|noon|night|midnight|ticks|reset>");
                    return true;
                }
                player.setPlayerTime(ticks, false);
                player.sendMessage("§aPersonal time set to §f" + val + "§a.");
                return true;
            }
            case "pweather" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.pweather")) {
                    player.sendMessage("§cYou do not have permission to change personal weather.");
                    return true;
                }
                if (args.length == 0) {
                    player.sendMessage("§cUsage: /pweather <clear|sun|rain|storm|reset>");
                    return true;
                }
                String val = args[0].toLowerCase(Locale.ROOT);
                switch (val) {
                    case "reset" -> {
                        player.resetPlayerWeather();
                        player.sendMessage("§aPersonal weather reset to server weather.");
                    }
                    case "clear", "sun" -> {
                        player.setPlayerWeather(WeatherType.CLEAR);
                        player.sendMessage("§aPersonal weather set to §fclear§a.");
                    }
                    case "rain", "storm", "downfall" -> {
                        player.setPlayerWeather(WeatherType.DOWNFALL);
                        player.sendMessage("§aPersonal weather set to §frain§a.");
                    }
                    default -> player.sendMessage("§cUsage: /pweather <clear|sun|rain|storm|reset>");
                }
                return true;
            }
            case "feed" -> {
                if (!hasPerm(sender, "badapple.feed")) {
                    sender.sendMessage("§cYou do not have permission to use /feed.");
                    return true;
                }
                Player target;
                if (args.length >= 1) {
                    if (!hasPerm(sender, "badapple.feed.other")) {
                        sender.sendMessage("§cYou do not have permission to feed other players.");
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
                    sender.sendMessage("§cUsage: /feed <player>");
                    return true;
                }
                target.setFoodLevel(20);
                target.setSaturation(20f);
                target.setExhaustion(0f);
                target.sendMessage("§aYour appetite has been sated.");
                if (!target.equals(sender)) {
                    sender.sendMessage("§aFed §f" + target.getName() + "§a.");
                }
                return true;
            }
            case "heal" -> {
                if (!hasPerm(sender, "badapple.heal")) {
                    sender.sendMessage("§cYou do not have permission to use /heal.");
                    return true;
                }
                Player target;
                if (args.length >= 1) {
                    if (!hasPerm(sender, "badapple.heal.other")) {
                        sender.sendMessage("§cYou do not have permission to heal other players.");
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
                    sender.sendMessage("§cUsage: /heal <player>");
                    return true;
                }
                var attr = target.getAttribute(Attribute.MAX_HEALTH);
                double maxHealth = attr != null ? attr.getValue() : 20.0;
                target.setHealth(maxHealth);
                target.setFoodLevel(20);
                target.setSaturation(20f);
                target.setFireTicks(0);
                target.sendMessage("§aYou have been healed.");
                if (!target.equals(sender)) {
                    sender.sendMessage("§aHealed §f" + target.getName() + "§a.");
                }
                return true;
            }
            case "near" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.near")) {
                    player.sendMessage("§cYou do not have permission to use /near.");
                    return true;
                }
                double radius = 200.0;
                if (args.length >= 1) {
                    try {
                        radius = Math.max(10.0, Math.min(1000.0, Double.parseDouble(args[0])));
                    } catch (NumberFormatException ignored) { }
                }
                boolean isStaff = groupManager.isStaff(player);
                List<String> nearby = new ArrayList<>();
                for (Player other : player.getWorld().getPlayers()) {
                    if (other.equals(player)) continue;
                    if (VanishManager.isVanished(other) && !isStaff) continue;
                    double dist = other.getLocation().distance(player.getLocation());
                    if (dist <= radius) {
                        nearby.add("§f" + other.getName() + " §7(" + Math.round(dist) + "m)");
                    }
                }
                player.sendMessage(nearby.isEmpty()
                        ? "§7No players within §f" + (int) radius + "m§7."
                        : "§aPlayers within " + (int) radius + "m: " + String.join("§7, ", nearby));
                return true;
            }
            case "dispose" -> {
                if (!(sender instanceof Player player)) return true;
                if (!hasPerm(player, "badapple.dispose")) {
                    player.sendMessage("§cYou do not have permission to use /dispose.");
                    return true;
                }
                Inventory inv = Bukkit.createInventory(new DisposeHolder(), 54,
                        Component.text("Disposal (Items deleted on close)", NamedTextColor.DARK_GRAY));
                player.openInventory(inv);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private void handleRandomTeleport(Player player) {
        int cooldownSec = Math.max(0, plugin.getConfig().getInt("rtp.cooldown-seconds", 60));
        if (cooldownSec > 0 && !hasPerm(player, "badapple.bypass")) {
            long now = System.currentTimeMillis();
            Long readyAt = tprCooldowns.get(player.getUniqueId());
            if (readyAt != null && readyAt > now) {
                long rem = (readyAt - now + 999L) / 1000L;
                player.sendMessage("§cPlease wait §f" + rem + "s §cbefore using /tpr again.");
                return;
            }
        }

        World world = player.getWorld();
        if (world.getEnvironment() == World.Environment.NETHER) {
            player.sendMessage("§cRandom teleport is disabled in the Nether.");
            return;
        }
        int maxRadius = Math.max(300, plugin.getConfig().getInt("rtp.radius", 5000));
        int minRadius = Math.min(maxRadius - 50, Math.max(50, plugin.getConfig().getInt("rtp.min-radius", 250)));

        Location center = world.getSpawnLocation();
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 16; attempt++) {
            double angle = rng.nextDouble(0, Math.PI * 2);
            double dist = rng.nextDouble(minRadius, maxRadius);
            int x = center.getBlockX() + (int) Math.round(Math.cos(angle) * dist);
            int z = center.getBlockZ() + (int) Math.round(Math.sin(angle) * dist);
            int y = world.getHighestBlockYAt(x, z);
            if (y <= world.getMinHeight() + 1) continue;
            Material ground = world.getBlockAt(x, y, z).getType();
            if (!ground.isSolid()
                    || ground == Material.LAVA
                    || ground == Material.MAGMA_BLOCK
                    || ground == Material.CACTUS
                    || ground == Material.WATER) {
                continue;
            }
            Location dest = new Location(world, x + 0.5, y + 1.0, z + 0.5, player.getLocation().getYaw(), player.getLocation().getPitch());
            if (homeWarpManager != null) homeWarpManager.recordBackLocation(player, player.getLocation());
            player.teleport(dest);
            if (cooldownSec > 0) {
                tprCooldowns.put(player.getUniqueId(), System.currentTimeMillis() + cooldownSec * 1000L);
            }
            player.sendMessage(String.format(Locale.US, "§aRandomly teleported to §f%d, %d, %d§a!", x, y + 1, z));
            return;
        }
        player.sendMessage("§cCould not find a safe random location. Please try again.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            return switch (name) {
                case "ptime" -> Arrays.asList("day", "noon", "night", "midnight", "reset");
                case "pweather" -> Arrays.asList("clear", "sun", "rain", "storm", "reset");
                case "ignore", "feed", "heal", "enderchest" -> {
                    boolean isStaff = !(sender instanceof Player p) || groupManager.isStaff(p);
                    List<String> out = new ArrayList<>();
                    if ("ignore".equals(name)) out.add("list");
                    String prefix = args[0].toLowerCase(Locale.ROOT);
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (VanishManager.isVanished(p) && !isStaff) continue;
                        if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                            out.add(p.getName());
                        }
                    }
                    yield out;
                }
                default -> Collections.emptyList();
            };
        }
        return Collections.emptyList();
    }

    private static final class DisposeHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
