package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.Collections;
import java.util.List;

/**
 * Unbans a player from both local Bukkit BanList and network-wide SQL punishments.
 */
public final class UnbanCommand implements CommandExecutor, TabCompleter {
    private final SqlStorage sqlStorage;

    public UnbanCommand(SqlStorage sqlStorage) {
        this.sqlStorage = sqlStorage;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!VanillaOpManager.isEffectiveOp(sender) && !sender.hasPermission("badapple.punish")) {
            sender.sendMessage("§cYou do not have permission to unban players.");
            return true;
        }
        if (args.length < 1) {
            sender.sendMessage("§cUsage: /unban <player>");
            return true;
        }

        String target = args[0].trim();
        var banList = Bukkit.getBanList(BanList.Type.NAME);
        boolean localCleared = banList.isBanned(target);
        if (localCleared) {
            banList.pardon(target);
        }

        int sqlCleared = (sqlStorage != null && sqlStorage.isEnabled()) ? sqlStorage.expireBanByName(target) : 0;
        if (localCleared || sqlCleared > 0) {
            sender.sendMessage("§aUnbanned §f" + target + " §aacross the network.");
        } else {
            sender.sendMessage("§eNo active ban found for §f" + target + "§e.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }
}
