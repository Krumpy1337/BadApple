package com.krumpy1337.badapple.Local.PreGeneration;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ChunkMenuCommand implements CommandExecutor, Listener, TabCompleter {
    private static final String TITLE = "§8Chunk Pre-Generation";
    private static final Map<UUID, Integer> PENDING_RADIUS = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final ChunkPreGenerationManager manager;

    public ChunkMenuCommand(BadApple plugin, ChunkPreGenerationManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING_RADIUS.containsKey(player.getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }
        if (!VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.chunkpregeneration")) {
            player.sendMessage("§cYou do not have permission to manage chunk pre-generation.");
            return true;
        }
        if (args.length > 0) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "status" -> player.sendMessage(statusLine());
                case "pause" -> { manager.pause(); player.sendMessage("§eChunk pre-generation paused."); }
                case "resume" -> { manager.resume(); player.sendMessage("§aChunk pre-generation resumed."); }
                case "cancel" -> { manager.cancel(); player.sendMessage("§cChunk pre-generation cancelled."); }
                default -> player.sendMessage("§cUsage: /chunkpregeneration <status|pause|resume|cancel>");
            }
            return true;
        }
        MenuNavigation.reset(player);
        openMenu(player);
        return true;
    }

    public void openMenu(Player player) {
        int currentRadius = manager.getRadius() > 0
                ? manager.getRadius()
                : plugin.getConfig().getInt("pregeneration.default-radius", 8);

        Inventory inventory = Bukkit.createInventory(new ChunkMenuHolder(), 27, TITLE);
        GuiItemFactory.fillBorder(inventory, Material.GRAY_STAINED_GLASS_PANE);

        inventory.setItem(4, GuiItemFactory.createItem(Material.PAPER, "§bTask Status", statusLore()));

        inventory.setItem(10, GuiItemFactory.createItem(Material.RED_DYE, "§c-8 Radius",
                List.of("§7Current: §f" + currentRadius, "§eClick to decrease.")));
        inventory.setItem(11, GuiItemFactory.createItem(Material.COMPASS, "§bSet Custom Radius",
                List.of("§7Current: §f" + currentRadius, "§eClick to type any radius.")));
        inventory.setItem(12, GuiItemFactory.createItem(Material.LIME_DYE, "§a+8 Radius",
                List.of("§7Current: §f" + currentRadius, "§eClick to increase.")));

        inventory.setItem(13, GuiItemFactory.createItem(Material.EMERALD, "§aStart Spiral Here",
                List.of("§7World: §f" + player.getWorld().getName(),
                        "§7Radius: §f" + currentRadius + " chunks",
                        "§7Async + TPS-throttled", "§eClick to start.")));

        inventory.setItem(14, GuiItemFactory.createItem(manager.isRunning() ? Material.ORANGE_DYE : Material.LIME_WOOL,
                manager.isRunning() ? "§ePause" : "§aResume",
                Collections.singletonList(manager.isRunning() ? "§7Pause active task." : "§7Resume saved task.")));

        boolean viewingBar = manager.isViewingBossBar(player);
        inventory.setItem(15, GuiItemFactory.createItem(viewingBar ? Material.EXPERIENCE_BOTTLE : Material.GLASS_BOTTLE,
                viewingBar ? "§dBossBar: §aON" : "§dBossBar: §cOFF",
                Collections.singletonList("§eClick to toggle live progress bar.")));

        boolean keepLoaded = manager.isKeepLoaded();
        inventory.setItem(16, GuiItemFactory.createItem(keepLoaded ? Material.MAGMA_CREAM : Material.BUCKET,
                keepLoaded ? "§6Keep Loaded: §aON" : "§9Keep Loaded: §cOFF",
                List.of("§7Mode: §f" + (keepLoaded ? "Stay in memory" : "Unload after saving"), "§eClick to toggle.")));

        MenuNavigation.placeBackButton(inventory, 18, player);
        inventory.setItem(21, GuiItemFactory.createItem(Material.TNT, "§cCancel Task",
                Collections.singletonList("§7Stop and clear the current task.")));
        inventory.setItem(22, GuiItemFactory.createCloseButton());
        inventory.setItem(23, GuiItemFactory.createItem(Material.CLOCK, "§bRefresh",
                Collections.singletonList("§eClick to refresh stats.")));

        GuiItemFactory.fillWithGlass(inventory, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inventory);
    }

    private String statusLine() {
        if (!manager.hasTask()) return "§7No chunk pre-generation task is active.";
        return String.format(Locale.US, "§7%s §f%d/%d (§b%.2f%%§f, %.1f/s, ETA %s) %s",
                manager.getWorldName(), manager.getProgress(), manager.getTotal(),
                manager.getPercentComplete(), manager.getChunksPerSecond(), manager.getEtaFormatted(),
                manager.isThrottled() ? "§c[Throttled]" : manager.isRunning() ? "§aRunning" : "§ePaused");
    }

    private List<String> statusLore() {
        double[] tps = Bukkit.getTPS();
        String tpsStr = String.format(Locale.US, "%.1f", tps.length > 0 ? tps[0] : 20.0);
        if (!manager.hasTask()) {
            return List.of("§7No active task.", "§7Server TPS: §a" + tpsStr);
        }
        List<String> lore = new ArrayList<>();
        lore.add("§7World: §f" + manager.getWorldName());
        lore.add("§7Center: §f" + manager.getCenterX() + ", " + manager.getCenterZ() + " §7(Spiral)");
        lore.add("§7Radius: §f" + manager.getRadius());
        lore.add(String.format(Locale.US, "§7Progress: §f%d / %d (§b%.2f%%§f)",
                manager.getProgress(), manager.getTotal(), manager.getPercentComplete()));
        lore.add(String.format(Locale.US, "§7Speed: §f%.1f chunks/s §7| ETA: §f%s",
                manager.getChunksPerSecond(), manager.getEtaFormatted()));
        lore.add("§7Server TPS: §f" + tpsStr + (manager.isThrottled() ? " §c(Throttled)" : ""));
        lore.add(manager.isRunning() ? "§aRunning" : manager.isPaused() ? "§ePaused" : "§7Idle");
        return lore;
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (!PENDING_RADIUS.containsKey(player.getUniqueId())) return;
        event.setCancelled(true);
        PENDING_RADIUS.remove(player.getUniqueId());

        try {
            int radius = Integer.parseInt(event.getMessage().trim());
            int max = plugin.getConfig().getInt("pregeneration.max-radius", 2048);
            if (radius < 1 || radius > max) {
                player.sendMessage("§cRadius must be between 1 and " + max + ".");
                return;
            }
            manager.setRadius(radius);
            player.sendMessage("§aChunk radius set to §f" + radius + "§a.");
            Bukkit.getScheduler().runTask(plugin, () -> openMenu(player));
        } catch (NumberFormatException exception) {
            player.sendMessage("§cEnter a whole number for the chunk radius.");
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof ChunkMenuHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int max = plugin.getConfig().getInt("pregeneration.max-radius", 2048);
        int current = manager.getRadius() > 0 ? manager.getRadius() : plugin.getConfig().getInt("pregeneration.default-radius", 8);

        switch (event.getSlot()) {
            case 10 -> { manager.setRadius(Math.max(1, current - 8)); openMenu(player); }
            case 11 -> {
                PENDING_RADIUS.put(player.getUniqueId(), current);
                player.closeInventory();
                player.sendMessage("§eType the chunk radius in chat (1 - " + max + ").");
            }
            case 12 -> { manager.setRadius(Math.min(max, current + 8)); openMenu(player); }
            case 13 -> {
                manager.start(player.getWorld(), player.getLocation().getBlockX() >> 4, player.getLocation().getBlockZ() >> 4, current);
                player.sendMessage("§aAsync spiral chunk pre-generation started.");
                openMenu(player);
            }
            case 14 -> {
                if (manager.isRunning()) {
                    manager.pause();
                    player.sendMessage("§eChunk pre-generation paused.");
                } else {
                    manager.resume();
                    player.sendMessage("§aChunk pre-generation resumed.");
                }
                openMenu(player);
            }
            case 15 -> { manager.toggleBossBar(player); openMenu(player); }
            case 16 -> { manager.setKeepLoaded(!manager.isKeepLoaded()); openMenu(player); }
            case 21 -> { manager.cancel(); player.sendMessage("§cChunk pre-generation cancelled."); openMenu(player); }
            case 22 -> player.closeInventory();
            case 23 -> openMenu(player);
            default -> { }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("status", "pause", "resume", "cancel");
        return Collections.emptyList();
    }

    private static final class ChunkMenuHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
