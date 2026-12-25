package com.krumpy1337.badapple.Local.Hooks;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;

import java.util.Collections;
import java.util.List;

/**
 * Optional Vault Economy provider backed by BadApple coins. Loaded only if Vault is installed.
 */
public final class VaultHook {
    private VaultHook() {}

    public static void registerIfPresent(BadApple plugin, GroupManager groups) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) return;
        Bukkit.getServicesManager().register(Economy.class, new BadAppleEconomy(groups), plugin, ServicePriority.Normal);
        plugin.getLogger().info("Hooked into Vault Economy.");
    }

    private static final class BadAppleEconomy implements Economy {
        private final GroupManager groups;

        private BadAppleEconomy(GroupManager groups) {
            this.groups = groups;
        }

        @Override public boolean isEnabled() { return true; }
        @Override public String getName() { return "BadApple"; }
        @Override public boolean hasBankSupport() { return false; }
        @Override public int fractionalDigits() { return 0; }
        @Override public String format(double amount) { return ((int) amount) + " Coins"; }
        @Override public String currencyNamePlural() { return "Coins"; }
        @Override public String currencyNameSingular() { return "Coin"; }

        @Override public boolean hasAccount(String playerName) { return true; }
        @Override public boolean hasAccount(OfflinePlayer player) { return true; }
        @Override public boolean hasAccount(String playerName, String worldName) { return true; }
        @Override public boolean hasAccount(OfflinePlayer player, String worldName) { return true; }

        @Override public double getBalance(String playerName) { return getBalance(Bukkit.getOfflinePlayer(playerName)); }
        @Override public double getBalance(OfflinePlayer player) {
            Player online = player.getPlayer();
            return online != null ? groups.getCoins(online) : 0;
        }
        @Override public double getBalance(String playerName, String world) { return getBalance(playerName); }
        @Override public double getBalance(OfflinePlayer player, String world) { return getBalance(player); }

        @Override public boolean has(String playerName, double amount) { return getBalance(playerName) >= amount; }
        @Override public boolean has(OfflinePlayer player, double amount) { return getBalance(player) >= amount; }
        @Override public boolean has(String playerName, String worldName, double amount) { return has(playerName, amount); }
        @Override public boolean has(OfflinePlayer player, String worldName, double amount) { return has(player, amount); }

        @Override public EconomyResponse withdrawPlayer(String playerName, double amount) { return withdrawPlayer(Bukkit.getOfflinePlayer(playerName), amount); }
        @Override public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
            if (amount < 0) return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "Negative amount");
            Player online = player.getPlayer();
            if (online == null) return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "Player offline");
            int bal = groups.getCoins(online);
            int sub = (int) Math.floor(amount);
            if (bal < sub) return new EconomyResponse(0, bal, EconomyResponse.ResponseType.FAILURE, "Insufficient coins");
            groups.setCoins(online, bal - sub);
            return new EconomyResponse(sub, bal - sub, EconomyResponse.ResponseType.SUCCESS, null);
        }
        @Override public EconomyResponse withdrawPlayer(String playerName, String worldName, double amount) { return withdrawPlayer(playerName, amount); }
        @Override public EconomyResponse withdrawPlayer(OfflinePlayer player, String worldName, double amount) { return withdrawPlayer(player, amount); }

        @Override public EconomyResponse depositPlayer(String playerName, double amount) { return depositPlayer(Bukkit.getOfflinePlayer(playerName), amount); }
        @Override public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
            if (amount < 0) return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "Negative amount");
            Player online = player.getPlayer();
            if (online == null) return new EconomyResponse(0, 0, EconomyResponse.ResponseType.FAILURE, "Player offline");
            int add = (int) Math.floor(amount);
            groups.addCoins(online, add);
            return new EconomyResponse(add, groups.getCoins(online), EconomyResponse.ResponseType.SUCCESS, null);
        }
        @Override public EconomyResponse depositPlayer(String playerName, String worldName, double amount) { return depositPlayer(playerName, amount); }
        @Override public EconomyResponse depositPlayer(OfflinePlayer player, String worldName, double amount) { return depositPlayer(player, amount); }

        @Override public EconomyResponse createBank(String name, String player) { return notSupported(); }
        @Override public EconomyResponse createBank(String name, OfflinePlayer player) { return notSupported(); }
        @Override public EconomyResponse deleteBank(String name) { return notSupported(); }
        @Override public EconomyResponse bankBalance(String name) { return notSupported(); }
        @Override public EconomyResponse bankHas(String name, double amount) { return notSupported(); }
        @Override public EconomyResponse bankWithdraw(String name, double amount) { return notSupported(); }
        @Override public EconomyResponse bankDeposit(String name, double amount) { return notSupported(); }
        @Override public EconomyResponse isBankOwner(String name, String playerName) { return notSupported(); }
        @Override public EconomyResponse isBankOwner(String name, OfflinePlayer player) { return notSupported(); }
        @Override public EconomyResponse isBankMember(String name, String playerName) { return notSupported(); }
        @Override public EconomyResponse isBankMember(String name, OfflinePlayer player) { return notSupported(); }
        @Override public List<String> getBanks() { return Collections.emptyList(); }
        @Override public boolean createPlayerAccount(String playerName) { return true; }
        @Override public boolean createPlayerAccount(OfflinePlayer player) { return true; }
        @Override public boolean createPlayerAccount(String playerName, String worldName) { return true; }
        @Override public boolean createPlayerAccount(OfflinePlayer player, String worldName) { return true; }

        private EconomyResponse notSupported() {
            return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Banks not supported");
        }
    }
}
