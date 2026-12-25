package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Handles /bal, /pay, and /baltop backed by BadApple's synced coin economy.
 */
public final class EconomyCommand implements CommandExecutor, TabCompleter {
    private final BadApple plugin;
    private final SqlStorage sqlStorage;
    private final GroupManager groupManager;

    public EconomyCommand(BadApple plugin, SqlStorage sqlStorage, GroupManager groupManager) {
        this.plugin = plugin;
        this.sqlStorage = sqlStorage;
        this.groupManager = groupManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        return switch (cmd) {
            case "bal" -> handleBal(sender, args);
            case "pay" -> handlePay(sender, args);
            case "baltop" -> handleBaltop(sender);
            default -> true;
        };
    }

    private boolean handleBal(CommandSender sender, String[] args) {
        if (args.length >= 1) {
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target != null) {
                sender.sendMessage("§e" + target.getName() + "'s Balance: §a" + groupManager.getCoins(target) + " coins");
                return true;
            }
            if (sqlStorage != null && sqlStorage.isEnabled()) {
                String name = args[0];
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    SqlStorage.StoredPlayer stored = sqlStorage.findPlayerByName(name);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (stored == null) {
                            sender.sendMessage("§cPlayer '" + name + "' not found.");
                        } else {
                            sender.sendMessage("§e" + stored.name() + "'s Balance: §a" + stored.coins() + " coins");
                        }
                    });
                });
                return true;
            }
            sender.sendMessage("§cPlayer '" + args[0] + "' is not online.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cUsage: /bal <player>");
            return true;
        }
        player.sendMessage("§eYour Balance: §a" + groupManager.getCoins(player) + " coins");
        return true;
    }

    private boolean handlePay(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can send coins.");
            return true;
        }
        if (args.length < 2) {
            player.sendMessage("§cUsage: /pay <player> <amount>");
            return true;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[1]);
        } catch (NumberFormatException ignored) {
            player.sendMessage("§cAmount must be a positive whole number.");
            return true;
        }
        if (amount <= 0) {
            player.sendMessage("§cAmount must be greater than 0.");
            return true;
        }
        int current = groupManager.getCoins(player);
        if (current < amount) {
            player.sendMessage("§cInsufficient coins (you have §e" + current + "§c).");
            return true;
        }

        String targetName = args[0];
        if (targetName.equalsIgnoreCase(player.getName())) {
            player.sendMessage("§cYou cannot pay yourself.");
            return true;
        }

        Player localTarget = Bukkit.getPlayerExact(targetName);
        if (localTarget != null) {
            groupManager.setCoins(player, current - amount);
            groupManager.addCoins(localTarget, amount);
            groupManager.TabManager();
            player.sendMessage("§aPaid §f" + localTarget.getName() + " §e" + amount + " coins§a.");
            localTarget.sendMessage("§aReceived §e" + amount + " coins §afrom §f" + player.getName() + "§a.");
            return true;
        }

        if (sqlStorage != null && sqlStorage.isEnabled()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                SqlStorage.StoredPlayer stored = sqlStorage.findPlayerByName(targetName);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) return;
                    if (stored == null) {
                        player.sendMessage("§cPlayer '" + targetName + "' not found.");
                        return;
                    }
                    int latestBal = groupManager.getCoins(player);
                    if (latestBal < amount) {
                        player.sendMessage("§cInsufficient coins.");
                        return;
                    }
                    groupManager.setCoins(player, latestBal - amount);
                    groupManager.setCoinsByUuid(stored.uuid(), stored.coins() + amount, stored.name());
                    groupManager.TabManager();
                    player.sendMessage("§aPaid §f" + stored.name() + " §e" + amount + " coins§a.");
                });
            });
            return true;
        }

        player.sendMessage("§cPlayer '" + targetName + "' is not online.");
        return true;
    }

    private boolean handleBaltop(CommandSender sender) {
        if (sqlStorage == null || !sqlStorage.isEnabled()) {
            sender.sendMessage("§eTop Balances require SQL storage.");
            return true;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<SqlStorage.BalanceEntry> top = sqlStorage.getTopBalances(10);
            Bukkit.getScheduler().runTask(plugin, () -> {
                sender.sendMessage("§8§m--------------------------------");
                sender.sendMessage("§b§lTop Coin Balances");
                if (top.isEmpty()) {
                    sender.sendMessage("§7No player balances recorded yet.");
                } else {
                    for (int i = 0; i < top.size(); i++) {
                        var e = top.get(i);
                        sender.sendMessage("§e#" + (i + 1) + " §f" + e.name() + " §7- §a" + e.coins() + " coins");
                    }
                }
                sender.sendMessage("§8§m--------------------------------");
            });
        });
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && !"baltop".equalsIgnoreCase(command.getName())) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) names.add(p.getName());
            }
            return names;
        }
        return Collections.emptyList();
    }
}
