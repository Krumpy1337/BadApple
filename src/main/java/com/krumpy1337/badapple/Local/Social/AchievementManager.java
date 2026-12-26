package com.krumpy1337.badapple.Local.Social;

import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks network-wide player achievements, awards Coin bonuses, and renders the Achievements GUI.
 */
public final class AchievementManager implements Listener {
    public record AchievementDef(String id, String name, String category, String description,
                                 Material icon, int rewardCoins) {}

    public static final List<AchievementDef> ALL_ACHIEVEMENTS = List.of(
            new AchievementDef("first_steps", "Welcome to Krumpy Realms", "Explorer", "Join the network for the first time.", Material.COMPASS, 100),
            new AchievementDef("polyglot", "World Traveler", "Profile", "Select your preferred language in My Profile.", Material.BOOK, 50),
            new AchievementDef("connected", "Social Butterfly", "Profile", "Link a social media handle to your profile.", Material.NAME_TAG, 150),
            new AchievementDef("first_friend", "Better Together", "Social", "Make your first friend on the network.", Material.EMERALD, 150),
            new AchievementDef("popular_pal", "Circle of Allies", "Social", "Have 5 accepted friends on your friends list.", Material.TOTEM_OF_UNDYING, 400),
            new AchievementDef("party_time", "Squad Up", "Social", "Create or join a cross-server Party.", Material.FIREWORK_ROCKET, 100),
            new AchievementDef("guild_initiate", "Banner Bearer", "Social", "Create or join a Guild / Clan.", Material.SHIELD, 250),
            new AchievementDef("fashionista", "Lobby Fashionista", "Collectibles", "Equip a Collectible Hat or Lobby Outfit.", Material.GOLDEN_HELMET, 150),
            new AchievementDef("gadgeteer", "Gadgeteer", "Collectibles", "Activate a Lobby Fun Gadget.", Material.BLAZE_ROD, 100),
            new AchievementDef("best_friend", "Loyal Companion", "Collectibles", "Summon a custom Pet / Companion in the Lobby.", Material.BONE, 200),
            new AchievementDef("pet_namer", "Christened Companion", "Collectibles", "Give your Lobby Pet a custom name.", Material.ANVIL, 100),
            new AchievementDef("quest_novice", "Adventurer's Oath", "Quests", "Complete your first Story or NPC Quest.", Material.WRITABLE_BOOK, 250),
            new AchievementDef("coin_saver", "Merchant's Pouch", "Economy", "Hold at least 1,000 Coins in your balance.", Material.GOLD_INGOT, 200),
            new AchievementDef("high_roller", "Vault Tycoon", "Economy", "Hold at least 10,000 Coins in your balance.", Material.DIAMOND_BLOCK, 750)
    );

    private final GroupManager groupManager;
    private final Map<UUID, Runnable> backCallbacks = new ConcurrentHashMap<>();

    public AchievementManager(GroupManager groupManager) {
        this.groupManager = groupManager;
    }

    public boolean award(Player player, String achievementId) {
        if (player == null || achievementId == null) return false;
        AchievementDef def = find(achievementId);
        if (def == null) return false;
        if (!groupManager.unlockAchievement(player, def.id())) return false;

        if (def.rewardCoins() > 0) {
            groupManager.addCoins(player, def.rewardCoins());
        }
        player.sendMessage(Component.text("★ Achievement Unlocked: ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(def.name(), NamedTextColor.YELLOW))
                .append(Component.text(" (+" + def.rewardCoins() + " Coins)", NamedTextColor.GREEN)));
        player.showTitle(Title.title(
                Component.text("★ Achievement Unlocked!", NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text(def.name() + " • +" + def.rewardCoins() + " Coins", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(2200), Duration.ofMillis(400))
        ));
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.1f);
        return true;
    }

    public void checkBalanceMilestones(Player player) {
        if (player == null) return;
        int coins = groupManager.getCoins(player);
        if (coins >= 1000) award(player, "coin_saver");
        if (coins >= 10000) award(player, "high_roller");
    }

    public AchievementDef find(String id) {
        if (id == null) return null;
        for (AchievementDef d : ALL_ACHIEVEMENTS) {
            if (d.id().equalsIgnoreCase(id)) return d;
        }
        return null;
    }

    public void openMenu(Player viewer, UUID targetUuid, String targetName, Runnable onBack) {
        if (onBack != null) backCallbacks.put(viewer.getUniqueId(), onBack);
        else backCallbacks.remove(viewer.getUniqueId());

        List<String> unlocked = groupManager.getAchievements(targetUuid, targetName);
        int count = unlocked.size();
        int total = ALL_ACHIEVEMENTS.size();
        int pct = total == 0 ? 0 : (int) Math.round((count * 100.0) / total);

        Inventory inv = Bukkit.createInventory(new AchievementsHolder(), 54,
                "§8Achievements §7(" + targetName + ")");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createGlowingItem(Material.NETHER_STAR,
                "§6" + targetName + "'s Achievements",
                List.of("§7Unlocked: §a" + count + " §7/ §e" + total + " §8(" + pct + "%)",
                        "§7Complete milestones to earn bonus Coins!")));

        int[] slots = GuiItemFactory.CONTENT_SLOTS_54;
        for (int i = 0; i < ALL_ACHIEVEMENTS.size() && i < slots.length; i++) {
            AchievementDef def = ALL_ACHIEVEMENTS.get(i);
            boolean has = unlocked.contains(def.id());
            List<String> lore = new ArrayList<>();
            lore.add("§8Category: §f" + def.category());
            lore.add("§7" + def.description());
            lore.add("");
            lore.add("§7Reward: §e+" + def.rewardCoins() + " Coins");
            lore.add(has ? "§a✔ UNLOCKED" : "§c✖ LOCKED");
            ItemStack item = has
                    ? GuiItemFactory.createGlowingItem(def.icon(), "§a✔ " + def.name(), lore)
                    : GuiItemFactory.createItem(Material.GRAY_DYE, "§7" + def.name(), lore);
            inv.setItem(slots[i], item);
        }

        if (onBack != null) inv.setItem(48, GuiItemFactory.createBackButton("§7Return to Profile"));
        else MenuNavigation.placeBackButton(inv, 48, viewer);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        viewer.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof AchievementsHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        if (slot == 48) {
            Runnable back = backCallbacks.remove(player.getUniqueId());
            if (back != null) back.run();
        } else if (slot == 49) {
            player.closeInventory();
        }
    }

    private static final class AchievementsHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }
}
