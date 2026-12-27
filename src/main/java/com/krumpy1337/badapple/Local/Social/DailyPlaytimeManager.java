package com.krumpy1337.badapple.Local.Social;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Economy.CrateManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Daily 7-Day Login Streak Calendar (/daily) and Playtime Tracker & Milestone Rewards (/playtime).
 */
public final class DailyPlaytimeManager implements CommandExecutor, Listener, TabCompleter {
    private static final int[] DAILY_REWARDS = {150, 250, 400, 600, 850, 1100, 1500};
    private static final long[] MILESTONE_SECONDS = {3600L, 18000L, 36000L, 90000L, 180000L, 360000L};
    private static final String[] MILESTONE_LABELS = {"1h", "5h", "10h", "25h", "50h", "100h"};
    private static final int[] MILESTONE_COINS = {250, 750, 1500, 3000, 6000, 12000};

    private final BadApple plugin;
    private final GroupManager groupManager;
    private BukkitTask playtimeTask;
    private CrateManager crateManager;

    public DailyPlaytimeManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
    }

    public void setCrateManager(CrateManager crateManager) {
        this.crateManager = crateManager;
    }

    public void start() {
        if (playtimeTask != null) playtimeTask.cancel();
        playtimeTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                groupManager.addPlaytimeSeconds(p, 60L);
                long total = groupManager.getPlaytimeSeconds(p);
                for (int i = 0; i < MILESTONE_SECONDS.length; i++) {
                    String id = "pt_" + MILESTONE_LABELS[i];
                    if (total >= MILESTONE_SECONDS[i] && !groupManager.hasPlaytimeMilestone(p, id)) {
                        groupManager.markPlaytimeMilestone(p, id);
                        int awarded = groupManager.addCoinsWithBooster(p, MILESTONE_COINS[i]);
                        p.sendMessage("§6§lPLAYTIME MILESTONE! §aYou reached §e" + MILESTONE_LABELS[i]
                                + " §aplayed and earned §e+" + awarded + " Coins§a!");
                        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
                    }
                }
            }
        }, 1200L, 1200L);
    }

    public void shutdown() {
        if (playtimeTask != null) {
            playtimeTask.cancel();
            playtimeTask = null;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("playtime".equals(cmd)) {
            Player target = args.length >= 1 ? Bukkit.getPlayerExact(args[0]) : (sender instanceof Player p ? p : null);
            if (target == null) {
                sender.sendMessage("§cPlayer not found or not online.");
                return true;
            }
            long sec = groupManager.getPlaytimeSeconds(target);
            sender.sendMessage("§b" + target.getName() + "§7's Total Playtime: §e" + formatDuration(sec));
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can claim daily rewards.");
            return true;
        }
        MenuNavigation.reset(player);
        openDailyGui(player);
        return true;
    }

    public void openDailyGui(Player player) {
        long today = LocalDate.now(ZoneOffset.UTC).toEpochDay();
        long lastClaim = groupManager.getLastDailyClaimEpochDay(player);
        int streak = groupManager.getDailyStreak(player);
        boolean claimedToday = lastClaim == today;
        int effectiveStreak = (lastClaim == 0L || (today - lastClaim) > 1L) ? 0 : streak;
        int nextDayIndex = claimedToday ? ((Math.max(1, effectiveStreak) - 1) % 7) : (effectiveStreak % 7);

        Inventory inv = Bukkit.createInventory(new DailyHolder(), 27, "§8Daily Login Streak");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        for (int day = 0; day < 7; day++) {
            int slot = 10 + day;
            int reward = DAILY_REWARDS[day];
            boolean past = day < nextDayIndex || (claimedToday && day == nextDayIndex);
            boolean canClaim = !claimedToday && day == nextDayIndex;

            if (canClaim) {
                inv.setItem(slot, GuiItemFactory.createGlowingItem(Material.CHEST_MINECART,
                        "§a§lDay " + (day + 1) + " Reward (READY!)",
                        List.of("§7Reward: §e" + reward + " Coins",
                                "§7Active Streak: §b" + effectiveStreak + " days",
                                "§aClick to claim now!")));
            } else if (past) {
                inv.setItem(slot, GuiItemFactory.createItem(Material.LIME_DYE,
                        "§aDay " + (day + 1) + " §7(Claimed)",
                        List.of("§7Reward: §e" + reward + " Coins", "§a✔ Already collected.")));
            } else {
                inv.setItem(slot, GuiItemFactory.createItem(Material.MINECART,
                        "§7Day " + (day + 1) + " §8(Locked)",
                        List.of("§7Reward: §e" + reward + " Coins", "§8Keep logging in daily!")));
            }
        }

        MenuNavigation.placeBackButton(inv, 21, player);
        inv.setItem(22, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof DailyHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;
        if (event.getSlot() == 22) { player.closeInventory(); return; }

        long today = LocalDate.now(ZoneOffset.UTC).toEpochDay();
        long lastClaim = groupManager.getLastDailyClaimEpochDay(player);
        if (lastClaim == today) {
            player.sendMessage("§eYou already claimed today's daily reward! Come back tomorrow.");
            return;
        }
        int prevStreak = (lastClaim == 0L || (today - lastClaim) > 1L) ? 0 : groupManager.getDailyStreak(player);
        int dayIdx = prevStreak % 7;
        if (event.getSlot() != (10 + dayIdx)) return;

        int newStreak = prevStreak + 1;
        int awarded = groupManager.addCoinsWithBooster(player, DAILY_REWARDS[dayIdx]);
        groupManager.recordDailyClaim(player, today, newStreak);
        if (crateManager != null) {
            crateManager.addKeys(player.getUniqueId(), CrateManager.CrateTier.DAILY, 1);
        }
        groupManager.TabManager();
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.3f);
        player.sendMessage("§a§lDAILY CLAIMED! §7Day §e" + (dayIdx + 1) + " §7(Streak: §b" + newStreak
                + "§7) — §e+" + awarded + " Coins" + (crateManager != null ? " §d+ 1 Daily Crate Key" : "") + "§a!");
        openDailyGui(player);
    }

    public static String formatDuration(long totalSeconds) {
        long h = totalSeconds / 3600L;
        long m = (totalSeconds % 3600L) / 60L;
        return h + "h " + m + "m";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private static final class DailyHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
