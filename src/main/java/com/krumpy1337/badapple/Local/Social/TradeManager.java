package com.krumpy1337.badapple.Local.Social;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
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
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safe dual-confirm player-to-player /trade <player> GUI supporting items and Coins.
 */
public final class TradeManager implements CommandExecutor, Listener, TabCompleter {
    private static final int[] LEFT_SLOTS = {10, 11, 12, 19, 20, 21, 28, 29, 30, 37, 38, 39};
    private static final int[] RIGHT_SLOTS = {14, 15, 16, 23, 24, 25, 32, 33, 34, 41, 42, 43};
    private static final long REQUEST_TTL_MS = 60_000L;

    private record TradeRequest(UUID requester, long createdAt) {}

    private static final class TradeSession {
        final UUID playerA;
        final UUID playerB;
        final ItemStack[] itemsA = new ItemStack[LEFT_SLOTS.length];
        final ItemStack[] itemsB = new ItemStack[RIGHT_SLOTS.length];
        int coinsA = 0;
        int coinsB = 0;
        boolean readyA = false;
        boolean readyB = false;
        boolean completed = false;
        BukkitTask countdownTask;

        TradeSession(UUID a, UUID b) {
            this.playerA = a;
            this.playerB = b;
        }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final Map<UUID, TradeRequest> pendingRequests = new ConcurrentHashMap<>();
    private final Map<UUID, TradeSession> activeSessions = new ConcurrentHashMap<>();

    public TradeManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can trade.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.trade")) {
            player.sendMessage("§cYou do not have permission to trade.");
            return true;
        }
        if (args.length < 1) {
            player.sendMessage("§cUsage: /trade <player>");
            return true;
        }

        if ("accept".equalsIgnoreCase(args[0])) {
            TradeRequest req = pendingRequests.remove(player.getUniqueId());
            if (req == null || (System.currentTimeMillis() - req.createdAt()) > REQUEST_TTL_MS) {
                player.sendMessage("§cYou have no active trade requests.");
                return true;
            }
            Player other = Bukkit.getPlayer(req.requester());
            if (other == null || !other.isOnline()) {
                player.sendMessage("§cThat player is no longer online.");
                return true;
            }
            if (activeSessions.containsKey(player.getUniqueId()) || activeSessions.containsKey(other.getUniqueId())) {
                player.sendMessage("§cOne of you is already in a trade.");
                return true;
            }
            startSession(other, player);
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) {
            player.sendMessage("§cPlayer '" + args[0] + "' is not online on this server.");
            return true;
        }
        if (target.equals(player)) {
            player.sendMessage("§cYou cannot trade with yourself.");
            return true;
        }
        if (activeSessions.containsKey(target.getUniqueId())) {
            player.sendMessage("§c" + target.getName() + " is already in a trade.");
            return true;
        }

        pendingRequests.put(target.getUniqueId(), new TradeRequest(player.getUniqueId(), System.currentTimeMillis()));
        target.sendMessage(Component.text(player.getName(), NamedTextColor.YELLOW)
                .append(Component.text(" wants to trade with you! ", NamedTextColor.GREEN))
                .append(Component.text("[✔ Accept Trade]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/trade accept"))
                        .hoverEvent(HoverEvent.showText(Component.text("Click to open Trade GUI", NamedTextColor.GRAY)))));
        player.sendMessage("§aSent trade request to §f" + target.getName() + "§a.");
        return true;
    }

    private void startSession(Player a, Player b) {
        TradeSession s = new TradeSession(a.getUniqueId(), b.getUniqueId());
        activeSessions.put(a.getUniqueId(), s);
        activeSessions.put(b.getUniqueId(), s);
        renderBoth(s);
    }

    private void renderBoth(TradeSession s) {
        Player a = Bukkit.getPlayer(s.playerA);
        Player b = Bukkit.getPlayer(s.playerB);
        if (a != null) renderFor(a, b != null ? b.getName() : "Partner", s, true);
        if (b != null) renderFor(b, a != null ? a.getName() : "Partner", s, false);
    }

    private void renderFor(Player viewer, String partnerName, TradeSession s, boolean viewerIsA) {
        Inventory inv = viewer.getOpenInventory().getTopInventory();
        boolean reopen = !(inv.getHolder() instanceof TradeHolder);
        if (reopen) {
            inv = Bukkit.createInventory(new TradeHolder(), 54, "§8Trading with " + partnerName);
        }
        inv.clear();
        for (int r = 0; r < 6; r++) {
            inv.setItem(r * 9 + 4, GuiItemFactory.createItem(Material.GRAY_STAINED_GLASS_PANE, "§8│", Collections.emptyList()));
        }

        ItemStack[] myItems = viewerIsA ? s.itemsA : s.itemsB;
        ItemStack[] theirItems = viewerIsA ? s.itemsB : s.itemsA;
        int myCoins = viewerIsA ? s.coinsA : s.coinsB;
        int theirCoins = viewerIsA ? s.coinsB : s.coinsA;
        boolean myReady = viewerIsA ? s.readyA : s.readyB;
        boolean theirReady = viewerIsA ? s.readyB : s.readyA;

        inv.setItem(1, GuiItemFactory.createPlayerHead(viewer.getName(), "§aYour Offer", List.of("§7Coins: §e" + myCoins)));
        inv.setItem(7, GuiItemFactory.createPlayerHead(partnerName, "§b" + partnerName + "'s Offer", List.of("§7Coins: §e" + theirCoins)));

        for (int i = 0; i < LEFT_SLOTS.length; i++) {
            if (myItems[i] != null) inv.setItem(LEFT_SLOTS[i], myItems[i]);
            if (theirItems[i] != null) inv.setItem(RIGHT_SLOTS[i], theirItems[i]);
        }

        inv.setItem(45, GuiItemFactory.createItem(Material.GOLD_NUGGET, "§e+100 Coins §7(Offer: " + myCoins + ")",
                List.of("§7Left-click: +100 Coins", "§7Right-click: -100 Coins")));
        inv.setItem(46, GuiItemFactory.createItem(Material.GOLD_INGOT, "§6+1,000 Coins",
                List.of("§7Left-click: +1,000 Coins", "§7Right-click: Clear coins")));
        inv.setItem(48, GuiItemFactory.createItem(myReady ? Material.LIME_CONCRETE : Material.YELLOW_CONCRETE,
                myReady ? "§a§l✔ READY (Click to Unready)" : "§eClick to Confirm Offer",
                Collections.singletonList("§7Both players must confirm.")));
        inv.setItem(49, GuiItemFactory.createItem(Material.BARRIER, "§cCancel Trade", Collections.emptyList()));
        inv.setItem(50, GuiItemFactory.createItem(theirReady ? Material.LIME_WOOL : Material.RED_WOOL,
                theirReady ? "§a" + partnerName + " is READY" : "§7Waiting for " + partnerName,
                Collections.emptyList()));

        if (reopen) viewer.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof TradeHolder)) return;
        event.setCancelled(true);

        TradeSession s = activeSessions.get(player.getUniqueId());
        if (s == null || s.completed) { player.closeInventory(); return; }
        boolean isA = player.getUniqueId().equals(s.playerA);

        if (event.getClickedInventory() == player.getInventory()) {
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;
            ItemStack[] myItems = isA ? s.itemsA : s.itemsB;
            for (int i = 0; i < myItems.length; i++) {
                if (myItems[i] == null) {
                    myItems[i] = clicked.clone();
                    event.setCurrentItem(null);
                    resetReady(s);
                    renderBoth(s);
                    return;
                }
            }
            player.sendMessage("§cYour trade slots are full.");
            return;
        }

        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getSlot();
        for (int i = 0; i < LEFT_SLOTS.length; i++) {
            if (LEFT_SLOTS[i] == slot) {
                ItemStack[] myItems = isA ? s.itemsA : s.itemsB;
                if (myItems[i] != null) {
                    giveOrDrop(player, myItems[i]);
                    myItems[i] = null;
                    resetReady(s);
                    renderBoth(s);
                }
                return;
            }
        }

        if (slot == 45 || slot == 46) {
            int bal = groupManager.getCoins(player);
            int cur = isA ? s.coinsA : s.coinsB;
            int next = cur;
            if (slot == 45) next = event.getClick().isRightClick() ? Math.max(0, cur - 100) : Math.min(bal, cur + 100);
            else next = event.getClick().isRightClick() ? 0 : Math.min(bal, cur + 1000);
            if (isA) s.coinsA = next; else s.coinsB = next;
            resetReady(s);
            renderBoth(s);
        } else if (slot == 48) {
            if (isA) s.readyA = !s.readyA; else s.readyB = !s.readyB;
            if (s.readyA && s.readyB) {
                startCountdown(s);
            } else {
                cancelCountdown(s);
                renderBoth(s);
            }
        } else if (slot == 49) {
            cancelSession(s, "§cTrade cancelled by " + player.getName() + ".");
        }
    }

    private void resetReady(TradeSession s) {
        s.readyA = false;
        s.readyB = false;
        cancelCountdown(s);
    }

    private void cancelCountdown(TradeSession s) {
        if (s.countdownTask != null) {
            s.countdownTask.cancel();
            s.countdownTask = null;
        }
    }

    private void startCountdown(TradeSession s) {
        cancelCountdown(s);
        renderBoth(s);
        Player a = Bukkit.getPlayer(s.playerA);
        Player b = Bukkit.getPlayer(s.playerB);
        if (a != null) a.sendMessage("§aBoth players ready! Completing trade in 3 seconds...");
        if (b != null) b.sendMessage("§aBoth players ready! Completing trade in 3 seconds...");
        s.countdownTask = Bukkit.getScheduler().runTaskLater(plugin, () -> completeTrade(s), 60L);
    }

    private void completeTrade(TradeSession s) {
        if (s.completed || !s.readyA || !s.readyB) return;
        Player a = Bukkit.getPlayer(s.playerA);
        Player b = Bukkit.getPlayer(s.playerB);
        if (a == null || b == null || !a.isOnline() || !b.isOnline()) {
            cancelSession(s, "§cTrade cancelled: player disconnected.");
            return;
        }
        if (groupManager.getCoins(a) < s.coinsA || groupManager.getCoins(b) < s.coinsB) {
            cancelSession(s, "§cTrade cancelled: insufficient Coin balance.");
            return;
        }

        s.completed = true;
        activeSessions.remove(s.playerA);
        activeSessions.remove(s.playerB);

        if (s.coinsA > 0) {
            groupManager.setCoins(a, groupManager.getCoins(a) - s.coinsA);
            groupManager.addCoins(b, s.coinsA);
        }
        if (s.coinsB > 0) {
            groupManager.setCoins(b, groupManager.getCoins(b) - s.coinsB);
            groupManager.addCoins(a, s.coinsB);
        }
        for (ItemStack it : s.itemsA) if (it != null) giveOrDrop(b, it);
        for (ItemStack it : s.itemsB) if (it != null) giveOrDrop(a, it);

        a.closeInventory();
        b.closeInventory();
        a.playSound(a.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.3f);
        b.playSound(b.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.3f);
        a.sendMessage("§a✔ Trade with §f" + b.getName() + " §acompleted!");
        b.sendMessage("§a✔ Trade with §f" + a.getName() + " §acompleted!");
    }

    private void cancelSession(TradeSession s, String reason) {
        if (s == null || s.completed) return;
        s.completed = true;
        cancelCountdown(s);
        activeSessions.remove(s.playerA);
        activeSessions.remove(s.playerB);

        Player a = Bukkit.getPlayer(s.playerA);
        Player b = Bukkit.getPlayer(s.playerB);
        if (a != null) {
            for (ItemStack it : s.itemsA) if (it != null) giveOrDrop(a, it);
            if (a.getOpenInventory().getTopInventory().getHolder() instanceof TradeHolder) a.closeInventory();
            a.sendMessage(reason);
        }
        if (b != null) {
            for (ItemStack it : s.itemsB) if (it != null) giveOrDrop(b, it);
            if (b.getOpenInventory().getTopInventory().getHolder() instanceof TradeHolder) b.closeInventory();
            b.sendMessage(reason);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof TradeHolder)) return;
        TradeSession s = activeSessions.get(event.getPlayer().getUniqueId());
        if (s != null && !s.completed) {
            Bukkit.getScheduler().runTask(plugin, () -> cancelSession(s, "§cTrade cancelled."));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pendingRequests.remove(id);
        TradeSession s = activeSessions.get(id);
        if (s != null) cancelSession(s, "§cTrade cancelled: player disconnected.");
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        var left = player.getInventory().addItem(item);
        for (ItemStack drop : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), drop);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(p.getName());
            }
            return out;
        }
        return Collections.emptyList();
    }

    private static final class TradeHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
