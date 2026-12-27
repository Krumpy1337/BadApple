package com.krumpy1337.badapple.Local.Collectibles;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Commands.CosmeticsCommand;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Social.AchievementManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unified Collectibles, Lobby Appearance (Hats, Outfits, Gadgets), & Custom Pets Vault (/collectibles).
 */
public final class CollectiblesManager implements CommandExecutor, Listener, TabCompleter {
    public record HatDef(String id, String name, Material material, int price, boolean glow, String lore) {}
    public record OutfitDef(String id, String name, Color color, int price, boolean chroma, String lore) {}
    public record GadgetDef(String id, String name, Material material, int price, int cooldownSec, String lore) {}

    public static final List<HatDef> HATS = List.of(
            new HatDef("astronaut_glass", "Astronaut Helmet", Material.TINTED_GLASS, 600, false, "Space-age tinted visor."),
            new HatDef("monarch_crown", "Monarch Crown", Material.GOLDEN_HELMET, 1500, true, "Radiant royal crown."),
            new HatDef("dragon_visage", "Dragon Visage", Material.DRAGON_HEAD, 3500, false, "Fearsome Ender Dragon trophy."),
            new HatDef("blossom_wreath", "Blossom Wreath", Material.CHERRY_LEAVES, 900, false, "Spring cherry-petal crown."),
            new HatDef("amethyst_diadem", "Amethyst Diadem", Material.AMETHYST_CLUSTER, 1200, true, "Crystalline shard circlet."),
            new HatDef("sculk_visor", "Sculk Visor", Material.SCULK_SENSOR, 1400, false, "Deep-dark acoustic helm."),
            new HatDef("lantern_helm", "Soul Jack o'Lantern", Material.CARVED_PUMPKIN, 800, false, "Spooky festival mask."),
            new HatDef("valkyrie_crest", "Valkyrie Crest", Material.NETHERITE_HELMET, 2200, true, "Forged dark-metal helm.")
    );

    public static final List<OutfitDef> OUTFITS = List.of(
            new OutfitDef("chroma_prism", "Chroma Prism Suit", Color.fromRGB(255, 60, 120), 4000, true, "Live animated RGB shifting armor!"),
            new OutfitDef("crimson_valkyrie", "Crimson Valkyrie", Color.fromRGB(210, 30, 55), 1400, false, "Bold BadApple crimson armor."),
            new OutfitDef("emerald_envoy", "Emerald Envoy", Color.fromRGB(35, 200, 100), 1600, false, "Vibrant emerald explorer suit."),
            new OutfitDef("void_walker", "Void Walker", Color.fromRGB(55, 20, 95), 1800, false, "Deep amethyst shadow weave."),
            new OutfitDef("solar_monarch", "Solar Monarch", Color.fromRGB(255, 190, 35), 1600, false, "Sunlit golden ceremonial garb."),
            new OutfitDef("frost_guardian", "Frost Guardian", Color.fromRGB(80, 210, 255), 1500, false, "Glacial cyan armor set.")
    );

    public static final List<GadgetDef> GADGETS = List.of(
            new GadgetDef("grappling_boost", "Skyline Grappler", Material.FISHING_ROD, 1000, 3, "Propel forward across the Lobby!"),
            new GadgetDef("firework_blaster", "Celebration Blaster", Material.FIREWORK_ROCKET, 1200, 4, "Launch a dazzling firework burst!"),
            new GadgetDef("ender_leap", "Ender Leap Pearl", Material.ENDER_PEARL, 1400, 4, "Dash through the air with void energy!"),
            new GadgetDef("confetti_popper", "Confetti Popper", Material.GOLD_NUGGET, 800, 3, "Shower nearby players in party sparks!"),
            new GadgetDef("frost_wand", "Frost Nova Wand", Material.BLAZE_ROD, 1500, 4, "Cast a harmless swirling snowflake nova!")
    );

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final CosmeticsCommand cosmeticsCommand;
    private final PetCompanionManager petManager;
    private final AchievementManager achievementManager;

    private final NamespacedKey armorKey;
    private final NamespacedKey gadgetKey;
    private final NamespacedKey collectibleItemKey;
    private final Map<UUID, Long> gadgetCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> pendingPetRename = new ConcurrentHashMap<>();
    private final Map<UUID, Runnable> backCallbacks = new ConcurrentHashMap<>();
    private BukkitTask chromaTask;
    private float chromaHue = 0f;

    public CollectiblesManager(BadApple plugin, GroupManager groupManager, CosmeticsCommand cosmeticsCommand,
                               PetCompanionManager petManager, AchievementManager achievementManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.cosmeticsCommand = cosmeticsCommand;
        this.petManager = petManager;
        this.achievementManager = achievementManager;
        this.armorKey = new NamespacedKey(plugin, "badapple_lobby_armor");
        this.gadgetKey = new NamespacedKey(plugin, "badapple_lobby_gadget");
        this.collectibleItemKey = new NamespacedKey(plugin, "collectible_item_id");
        this.petManager.setOnPetInteract(p -> openCategory(p, Category.PETS, null));
    }

    public boolean hasPendingInput(Player player) {
        return player != null && pendingPetRename.containsKey(player.getUniqueId());
    }

    public void start() {
        if (chromaTask != null) chromaTask.cancel();
        chromaTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickChromaOutfits, 5L, 5L);
    }

    public void shutdown() {
        if (chromaTask != null) {
            chromaTask.cancel();
            chromaTask = null;
        }
    }

    private void tickChromaOutfits() {
        if (!petManager.isLobbyMode()) return;
        chromaHue = (chromaHue + 0.03f) % 1.0f;
        java.awt.Color awt = java.awt.Color.getHSBColor(chromaHue, 0.9f, 1.0f);
        Color c = Color.fromRGB(awt.getRed(), awt.getGreen(), awt.getBlue());
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (SetupModeManager.isInAnySpecialMode(p)) continue;
            if (!"chroma_prism".equalsIgnoreCase(groupManager.getEquippedOutfit(p))) continue;
            applyOutfitColor(p, c);
        }
    }

    private void applyOutfitColor(Player p, Color c) {
        var inv = p.getInventory();
        for (ItemStack armor : new ItemStack[]{inv.getChestplate(), inv.getLeggings(), inv.getBoots()}) {
            if (isLobbyArmor(armor) && armor.getItemMeta() instanceof LeatherArmorMeta meta) {
                meta.setColor(c);
                armor.setItemMeta(meta);
            }
        }
    }

    public boolean isLobbyArmor(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(armorKey, PersistentDataType.STRING);
    }

    public String getGadgetId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(gadgetKey, PersistentDataType.STRING);
    }

    public void refreshLobbyLoadout(Player player) {
        if (player == null || !player.isOnline()) return;
        if (!petManager.isLobbyMode() || SetupModeManager.isInAnySpecialMode(player)) {
            stripLobbyAppearance(player);
            return;
        }
        stripLobbyArmorOnly(player);

        String hatId = groupManager.getEquippedHat(player);
        HatDef hat = findHat(hatId);
        if (hat != null && groupManager.hasCollectible(player, "hat:" + hat.id())) {
            ItemStack helm = new ItemStack(hat.material());
            ItemMeta meta = helm.getItemMeta();
            if (meta != null) {
                meta.setDisplayName("§6" + hat.name());
                meta.setUnbreakable(true);
                if (hat.glow()) meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ATTRIBUTES);
                meta.getPersistentDataContainer().set(armorKey, PersistentDataType.STRING, "hat:" + hat.id());
                helm.setItemMeta(meta);
            }
            player.getInventory().setHelmet(helm);
        }

        String outfitId = groupManager.getEquippedOutfit(player);
        OutfitDef outfit = findOutfit(outfitId);
        if (outfit != null && groupManager.hasCollectible(player, "outfit:" + outfit.id())) {
            player.getInventory().setChestplate(makeOutfitPiece(Material.LEATHER_CHESTPLATE, outfit));
            player.getInventory().setLeggings(makeOutfitPiece(Material.LEATHER_LEGGINGS, outfit));
            player.getInventory().setBoots(makeOutfitPiece(Material.LEATHER_BOOTS, outfit));
        }

        String gadgetId = groupManager.getEquippedGadget(player);
        GadgetDef gadget = findGadget(gadgetId);
        if (gadget != null && groupManager.hasCollectible(player, "gadget:" + gadget.id())) {
            ItemStack item = new ItemStack(gadget.material());
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName("§e" + gadget.name() + " §7(Right-Click)");
                meta.setLore(List.of("§7" + gadget.lore(), "§8Lobby Fun Gadget"));
                meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
                meta.getPersistentDataContainer().set(gadgetKey, PersistentDataType.STRING, gadget.id());
                item.setItemMeta(meta);
            }
            player.getInventory().setItem(3, item);
        } else if (getGadgetId(player.getInventory().getItem(3)) != null) {
            player.getInventory().setItem(3, null);
        }

        petManager.syncPlayerPet(player);
    }

    public void stripLobbyAppearance(Player player) {
        if (player == null) return;
        stripLobbyArmorOnly(player);
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (getGadgetId(inv.getItem(i)) != null) {
                inv.setItem(i, null);
            }
        }
        petManager.despawn(player.getUniqueId());
    }

    private void stripLobbyArmorOnly(Player player) {
        var inv = player.getInventory();
        if (isLobbyArmor(inv.getHelmet())) inv.setHelmet(null);
        if (isLobbyArmor(inv.getChestplate())) inv.setChestplate(null);
        if (isLobbyArmor(inv.getLeggings())) inv.setLeggings(null);
        if (isLobbyArmor(inv.getBoots())) inv.setBoots(null);
    }

    private ItemStack makeOutfitPiece(Material mat, OutfitDef outfit) {
        ItemStack piece = new ItemStack(mat);
        if (piece.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setDisplayName("§d" + outfit.name());
            meta.setColor(outfit.color());
            meta.setUnbreakable(true);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_DYE, ItemFlag.HIDE_UNBREAKABLE);
            meta.getPersistentDataContainer().set(armorKey, PersistentDataType.STRING, "outfit:" + outfit.id());
            piece.setItemMeta(meta);
        }
        return piece;
    }

    public void openMain(Player player, Runnable onBack) {
        openCategory(player, Category.OVERVIEW, onBack);
    }

    public void openCategory(Player player, Category cat, Runnable onBack) {
        if (onBack != null) backCallbacks.put(player.getUniqueId(), onBack);
        else if (cat == Category.OVERVIEW) backCallbacks.remove(player.getUniqueId());

        Inventory inv = Bukkit.createInventory(new CollectiblesHolder(cat), 54,
                "§8Collectibles §7» §d" + cat.title);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(2, tabItem(cat == Category.PETS, Material.BONE, "§dPets & Companions",
                List.of("§7Summon adorable Lobby companions!", "§eActive: §f" + prettyOrNone(groupManager.getActivePet(player)))));
        inv.setItem(3, tabItem(cat == Category.HATS, Material.GOLDEN_HELMET, "§6Hats & Headwear",
                List.of("§7Wear custom headgear in Lobby.", "§eEquipped: §f" + prettyOrNone(groupManager.getEquippedHat(player)))));
        inv.setItem(4, tabItem(cat == Category.OUTFITS, Material.LEATHER_CHESTPLATE, "§bLobby Outfits",
                List.of("§7Equip themed & animated RGB suits.", "§eEquipped: §f" + prettyOrNone(groupManager.getEquippedOutfit(player)))));
        inv.setItem(5, tabItem(cat == Category.GADGETS, Material.BLAZE_ROD, "§eLobby Gadgets",
                List.of("§7Fun interactive toys for Hotbar Slot 3.", "§eEquipped: §f" + prettyOrNone(groupManager.getEquippedGadget(player)))));
        inv.setItem(6, GuiItemFactory.createItem(Material.FIREWORK_ROCKET, "§aTrails, Particles & Wings",
                List.of("§7Open particle trails, bursts & wings.", "§eClick to browse!")));
        inv.setItem(8, GuiItemFactory.createItem(Material.MILK_BUCKET, "§cClear All Appearance",
                List.of("§7Unequip Hat, Outfit, Gadget & Pet.")));

        int coins = groupManager.getCoins(player);
        int[] slots = GuiItemFactory.CONTENT_SLOTS_54;

        switch (cat) {
            case OVERVIEW -> {
                inv.setItem(20, GuiItemFactory.createItem(Material.BONE, "§dCustom Lobby Pets (8)",
                        List.of("§7Wolf Pup, Allay, Arctic Fox, Mini Golem,", "§7Breeze Wisp, Axolotl, Panda & Parrot!", "§eClick to browse.")));
                inv.setItem(21, GuiItemFactory.createItem(Material.DRAGON_HEAD, "§6Collectible Hats (8)",
                        List.of("§7From Astronaut Glass to Dragon Visage!", "§eClick to browse.")));
                inv.setItem(22, GuiItemFactory.createItem(Material.LEATHER_CHESTPLATE, "§bLobby Outfits (6)",
                        List.of("§7Includes live RGB Chroma Prism suit!", "§eClick to browse.")));
                inv.setItem(23, GuiItemFactory.createItem(Material.ENDER_PEARL, "§eLobby Fun Gadgets (5)",
                        List.of("§7Grappler, Firework Blaster, Ender Leap & more!", "§eClick to browse.")));
                inv.setItem(24, GuiItemFactory.createItem(Material.PHANTOM_MEMBRANE, "§aTrails, Particles & Wings",
                        List.of("§7Classic particle trails, rings & wings.", "§eClick to open.")));
                inv.setItem(31, GuiItemFactory.createItem(Material.GOLD_INGOT, "§6Your Balance: §e" + coins + " Coins",
                        List.of("§7Earn Coins from Quests, Achievements & Events!")));
            }
            case PETS -> {
                String activePet = groupManager.getActivePet(player);
                for (int i = 0; i < PetCompanionManager.PET_TYPES.size() && i < slots.length; i++) {
                    PetCompanionManager.PetType pt = PetCompanionManager.PET_TYPES.get(i);
                    boolean owned = groupManager.hasCollectible(player, "pet:" + pt.id());
                    boolean active = pt.id().equalsIgnoreCase(activePet);
                    List<String> lore = new ArrayList<>();
                    lore.add("§7Companions follow you across the Lobby.");
                    lore.add(owned ? (active ? "§a✔ Currently Summoned" : "§aUnlocked • Click to Summon")
                            : "§7Price: §e" + pt.price() + " Coins " + (coins >= pt.price() ? "§a(Click to Buy!)" : "§c(Need more Coins)"));
                    ItemStack item = active
                            ? GuiItemFactory.createGlowingItem(pt.icon(), "§a✔ " + pt.displayName(), lore)
                            : GuiItemFactory.createItem(owned ? pt.icon() : Material.GRAY_DYE, (owned ? "§f" : "§7🔒 ") + pt.displayName(), lore);
                    tagId(item, pt.id());
                    inv.setItem(slots[i], item);
                }
                boolean sitting = groupManager.isPetSitting(player);
                String customName = groupManager.getPetCustomName(player);
                inv.setItem(39, GuiItemFactory.createItem(sitting ? Material.SADDLE : Material.LEAD,
                        sitting ? "§ePet Mode: §cSitting" : "§ePet Mode: §aFollowing",
                        List.of("§7Toggle whether your companion", "§7follows you or stays seated.", "§eClick to toggle.")));
                inv.setItem(40, GuiItemFactory.createItem(Material.NAME_TAG, "§bRename Active Pet",
                        List.of("§7Current Name: §f" + (customName.isBlank() ? "Default" : customName),
                                "§eClick to type a new name in chat.")));
                inv.setItem(41, GuiItemFactory.createItem(Material.BARRIER, "§cDespawn Pet",
                        List.of("§7Dismiss your current Lobby companion.")));
            }
            case HATS -> {
                String eq = groupManager.getEquippedHat(player);
                for (int i = 0; i < HATS.size() && i < slots.length; i++) {
                    HatDef h = HATS.get(i);
                    boolean owned = groupManager.hasCollectible(player, "hat:" + h.id());
                    boolean active = h.id().equalsIgnoreCase(eq);
                    List<String> lore = List.of("§7" + h.lore(), "",
                            owned ? (active ? "§a✔ Equipped • Click to remove" : "§aUnlocked • Click to equip")
                                    : "§7Price: §e" + h.price() + " Coins " + (coins >= h.price() ? "§a(Click to Buy!)" : "§c(Not enough Coins)"));
                    ItemStack item = active
                            ? GuiItemFactory.createGlowingItem(h.material(), "§a✔ " + h.name(), lore)
                            : GuiItemFactory.createItem(owned ? h.material() : Material.GRAY_DYE, (owned ? "§f" : "§7🔒 ") + h.name(), lore);
                    tagId(item, h.id());
                    inv.setItem(slots[i], item);
                }
            }
            case OUTFITS -> {
                String eq = groupManager.getEquippedOutfit(player);
                for (int i = 0; i < OUTFITS.size() && i < slots.length; i++) {
                    OutfitDef o = OUTFITS.get(i);
                    boolean owned = groupManager.hasCollectible(player, "outfit:" + o.id());
                    boolean active = o.id().equalsIgnoreCase(eq);
                    ItemStack item = new ItemStack(owned ? Material.LEATHER_CHESTPLATE : Material.GRAY_DYE);
                    if (item.getItemMeta() instanceof LeatherArmorMeta lm) {
                        lm.setColor(o.color());
                        lm.addItemFlags(ItemFlag.HIDE_DYE, ItemFlag.HIDE_ATTRIBUTES);
                        item.setItemMeta(lm);
                    }
                    ItemMeta meta = item.getItemMeta();
                    if (meta != null) {
                        meta.setDisplayName((active ? "§a✔ " : (owned ? "§f" : "§7🔒 ")) + o.name());
                        meta.setLore(List.of("§7" + o.lore(), "",
                                owned ? (active ? "§a✔ Equipped • Click to remove" : "§aUnlocked • Click to equip")
                                        : "§7Price: §e" + o.price() + " Coins " + (coins >= o.price() ? "§a(Click to Buy!)" : "§c(Not enough Coins)")));
                        if (active) {
                            meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
                            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
                        }
                        item.setItemMeta(meta);
                    }
                    tagId(item, o.id());
                    inv.setItem(slots[i], item);
                }
            }
            case GADGETS -> {
                String eq = groupManager.getEquippedGadget(player);
                for (int i = 0; i < GADGETS.size() && i < slots.length; i++) {
                    GadgetDef g = GADGETS.get(i);
                    boolean owned = groupManager.hasCollectible(player, "gadget:" + g.id());
                    boolean active = g.id().equalsIgnoreCase(eq);
                    List<String> lore = List.of("§7" + g.lore(), "§7Cooldown: §b" + g.cooldownSec() + "s", "",
                            owned ? (active ? "§a✔ Equipped in Slot 3 • Click to remove" : "§aUnlocked • Click to equip")
                                    : "§7Price: §e" + g.price() + " Coins " + (coins >= g.price() ? "§a(Click to Buy!)" : "§c(Not enough Coins)"));
                    ItemStack item = active
                            ? GuiItemFactory.createGlowingItem(g.material(), "§a✔ " + g.name(), lore)
                            : GuiItemFactory.createItem(owned ? g.material() : Material.GRAY_DYE, (owned ? "§f" : "§7🔒 ") + g.name(), lore);
                    tagId(item, g.id());
                    inv.setItem(slots[i], item);
                }
            }
        }

        if (cat == Category.OVERVIEW) {
            MenuNavigation.placeBackButton(inv, 48, player);
        } else {
            inv.setItem(48, GuiItemFactory.createBackButton("§7Return to Collectibles Overview"));
        }
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private ItemStack tabItem(boolean selected, Material mat, String name, List<String> lore) {
        return selected ? GuiItemFactory.createGlowingItem(mat, name, lore) : GuiItemFactory.createItem(mat, name, lore);
    }

    private void tagId(ItemStack item, String id) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(collectibleItemKey, PersistentDataType.STRING, id);
            item.setItemMeta(meta);
        }
    }

    private String prettyOrNone(String raw) {
        if (raw == null || raw.isBlank()) return "None";
        return raw.replace('_', ' ');
    }

    private HatDef findHat(String id) {
        if (id == null || id.isBlank()) return null;
        for (HatDef h : HATS) if (h.id().equalsIgnoreCase(id)) return h;
        return null;
    }

    private OutfitDef findOutfit(String id) {
        if (id == null || id.isBlank()) return null;
        for (OutfitDef o : OUTFITS) if (o.id().equalsIgnoreCase(id)) return o;
        return null;
    }

    private GadgetDef findGadget(String id) {
        if (id == null || id.isBlank()) return null;
        for (GadgetDef g : GADGETS) if (g.id().equalsIgnoreCase(id)) return g;
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        if (isLobbyArmor(event.getCurrentItem()) || isLobbyArmor(event.getCursor())
                || getGadgetId(event.getCurrentItem()) != null) {
            event.setCancelled(true);
        }

        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof CollectiblesHolder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;

        int slot = event.getSlot();
        switch (slot) {
            case 2 -> { openCategory(player, Category.PETS, null); return; }
            case 3 -> { openCategory(player, Category.HATS, null); return; }
            case 4 -> { openCategory(player, Category.OUTFITS, null); return; }
            case 5 -> { openCategory(player, Category.GADGETS, null); return; }
            case 6 -> { MenuNavigation.navigate(player, "Collectibles", () -> openCategory(player, holder.category, null), () -> cosmeticsCommand.openMenu(player)); return; }
            case 8 -> {
                groupManager.setEquippedHat(player, "");
                groupManager.setEquippedOutfit(player, "");
                groupManager.setEquippedGadget(player, "");
                groupManager.setActivePet(player, "");
                refreshLobbyLoadout(player);
                player.sendMessage("§eCleared your equipped Lobby appearance & pet.");
                openCategory(player, holder.category, null);
                return;
            }
            case 48 -> {
                if (holder.category != Category.OVERVIEW) {
                    openMain(player, null);
                } else {
                    Runnable back = backCallbacks.remove(player.getUniqueId());
                    if (back != null) back.run();
                }
                return;
            }
            case 49 -> { player.closeInventory(); return; }
            default -> { }
        }

        if (holder.category == Category.OVERVIEW) {
            if (slot == 20) openCategory(player, Category.PETS, null);
            else if (slot == 21) openCategory(player, Category.HATS, null);
            else if (slot == 22) openCategory(player, Category.OUTFITS, null);
            else if (slot == 23) openCategory(player, Category.GADGETS, null);
            else if (slot == 24) MenuNavigation.navigate(player, "Collectibles", () -> openMain(player, null), () -> cosmeticsCommand.openMenu(player));
            return;
        }

        if (holder.category == Category.PETS) {
            if (slot == 39) {
                groupManager.setPetSitting(player, !groupManager.isPetSitting(player));
                petManager.updateNameplate(player);
                openCategory(player, Category.PETS, null);
                return;
            }
            if (slot == 40) {
                pendingPetRename.put(player.getUniqueId(), Boolean.TRUE);
                player.closeInventory();
                player.sendMessage("§eType your custom Pet name in chat (supports & colors, or 'reset' / 'cancel'):");
                return;
            }
            if (slot == 41) {
                groupManager.setActivePet(player, "");
                petManager.despawn(player.getUniqueId());
                player.sendMessage("§eDismissed your Lobby companion.");
                openCategory(player, Category.PETS, null);
                return;
            }
        }

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        String id = clicked.getItemMeta().getPersistentDataContainer().get(collectibleItemKey, PersistentDataType.STRING);
        if (id == null || id.isBlank()) return;

        switch (holder.category) {
            case PETS -> handlePetSelect(player, id);
            case HATS -> handleHatSelect(player, id);
            case OUTFITS -> handleOutfitSelect(player, id);
            case GADGETS -> handleGadgetSelect(player, id);
            default -> { }
        }
    }

    private void handlePetSelect(Player player, String id) {
        PetCompanionManager.PetType pt = petManager.findPet(id);
        if (pt == null) return;
        if (!tryUnlock(player, "pet:" + pt.id(), pt.displayName(), pt.price())) return;

        if (pt.id().equalsIgnoreCase(groupManager.getActivePet(player))) {
            groupManager.setActivePet(player, "");
            petManager.despawn(player.getUniqueId());
            player.sendMessage("§eDismissed §f" + pt.displayName() + "§e.");
        } else {
            groupManager.setActivePet(player, pt.id());
            petManager.syncPlayerPet(player);
            player.sendMessage("§aSummoned §d" + pt.displayName() + "§a!" + (petManager.isLobbyMode() ? "" : " §7(Visible in Lobby)"));
            achievementManager.award(player, "best_friend");
        }
        openCategory(player, Category.PETS, null);
    }

    private void handleHatSelect(Player player, String id) {
        HatDef h = findHat(id);
        if (h == null) return;
        if (!tryUnlock(player, "hat:" + h.id(), h.name(), h.price())) return;

        if (h.id().equalsIgnoreCase(groupManager.getEquippedHat(player))) {
            groupManager.setEquippedHat(player, "");
        } else {
            groupManager.setEquippedHat(player, h.id());
            achievementManager.award(player, "fashionista");
        }
        refreshLobbyLoadout(player);
        openCategory(player, Category.HATS, null);
    }

    private void handleOutfitSelect(Player player, String id) {
        OutfitDef o = findOutfit(id);
        if (o == null) return;
        if (!tryUnlock(player, "outfit:" + o.id(), o.name(), o.price())) return;

        if (o.id().equalsIgnoreCase(groupManager.getEquippedOutfit(player))) {
            groupManager.setEquippedOutfit(player, "");
        } else {
            groupManager.setEquippedOutfit(player, o.id());
            achievementManager.award(player, "fashionista");
        }
        refreshLobbyLoadout(player);
        openCategory(player, Category.OUTFITS, null);
    }

    private void handleGadgetSelect(Player player, String id) {
        GadgetDef g = findGadget(id);
        if (g == null) return;
        if (!tryUnlock(player, "gadget:" + g.id(), g.name(), g.price())) return;

        if (g.id().equalsIgnoreCase(groupManager.getEquippedGadget(player))) {
            groupManager.setEquippedGadget(player, "");
        } else {
            groupManager.setEquippedGadget(player, g.id());
        }
        refreshLobbyLoadout(player);
        openCategory(player, Category.GADGETS, null);
    }

    private boolean tryUnlock(Player player, String key, String displayName, int price) {
        if (groupManager.hasCollectible(player, key)) return true;
        int coins = groupManager.getCoins(player);
        if (coins < price) {
            player.sendMessage("§cYou need §e" + price + " Coins §cto unlock §f" + displayName + "§c.");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            return false;
        }
        groupManager.setCoins(player, coins - price);
        groupManager.unlockCollectible(player, key);
        player.sendMessage("§aUnlocked §d" + displayName + " §afor §e" + price + " Coins§a!");
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.3f);
        return true;
    }

    @EventHandler
    public void onGadgetUse(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        String gadgetId = getGadgetId(item);
        if (gadgetId == null) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!petManager.isLobbyMode()) return;

        GadgetDef def = findGadget(gadgetId);
        if (def == null) return;

        long now = System.currentTimeMillis();
        long readyAt = gadgetCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < readyAt) {
            double rem = (readyAt - now) / 1000.0;
            player.sendActionBar(Component.text(String.format(Locale.US, "⏳ Cooldown: %.1fs", rem), NamedTextColor.YELLOW));
            return;
        }
        gadgetCooldowns.put(player.getUniqueId(), now + (def.cooldownSec() * 1000L));
        achievementManager.award(player, "gadgeteer");

        Location loc = player.getLocation();
        switch (def.id()) {
            case "grappling_boost" -> {
                Vector v = loc.getDirection().clone().normalize().multiply(1.55).setY(0.75);
                player.setVelocity(v);
                player.playSound(loc, Sound.ENTITY_FISHING_BOBBER_THROW, 1.0f, 1.2f);
                loc.getWorld().spawnParticle(Particle.CLOUD, loc, 14, 0.3, 0.2, 0.3, 0.05);
            }
            case "firework_blaster" -> {
                Firework fw = loc.getWorld().spawn(loc.clone().add(0, 1.6, 0), Firework.class);
                FireworkMeta fm = fw.getFireworkMeta();
                fm.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.STAR)
                        .withColor(Color.RED, Color.ORANGE, Color.AQUA).withFade(Color.WHITE).trail(true).build());
                fm.setPower(1);
                fw.setFireworkMeta(fm);
            }
            case "ender_leap" -> {
                Vector v = loc.getDirection().clone().normalize().multiply(1.9).setY(0.55);
                player.setVelocity(v);
                player.playSound(loc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.9f, 1.2f);
                loc.getWorld().spawnParticle(Particle.PORTAL, loc.add(0, 1, 0), 25, 0.4, 0.5, 0.4, 0.15);
            }
            case "confetti_popper" -> {
                player.playSound(loc, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.6f);
                loc.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, loc.add(0, 1.4, 0), 30, 0.8, 0.6, 0.8, 0.2);
                loc.getWorld().spawnParticle(Particle.NOTE, loc, 12, 0.9, 0.5, 0.9, 0.1);
            }
            case "frost_wand" -> {
                player.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.4f);
                loc.getWorld().spawnParticle(Particle.SNOWFLAKE, loc.add(0, 1.2, 0), 35, 1.0, 0.6, 1.0, 0.05);
            }
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (pendingPetRename.remove(player.getUniqueId()) == null) return;
        event.setCancelled(true);
        String msg = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("cancel".equalsIgnoreCase(msg)) {
                player.sendMessage("§eCancelled pet rename.");
            } else if ("reset".equalsIgnoreCase(msg)) {
                groupManager.setPetCustomName(player, "");
                petManager.updateNameplate(player);
                player.sendMessage("§aReset your Pet name to default.");
            } else {
                String clean = msg.length() > 24 ? msg.substring(0, 24) : msg;
                groupManager.setPetCustomName(player, clean);
                petManager.updateNameplate(player);
                player.sendMessage("§aPet renamed to §f" + clean + "§a!");
                achievementManager.award(player, "pet_namer");
            }
            openCategory(player, Category.PETS, null);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pendingPetRename.remove(id);
        gadgetCooldowns.remove(id);
        backCallbacks.remove(id);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open Collectibles.");
            return true;
        }
        MenuNavigation.reset(player);
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "pets", "pet" -> openCategory(player, Category.PETS, null);
            case "hats", "hat" -> openCategory(player, Category.HATS, null);
            case "outfits", "suits" -> openCategory(player, Category.OUTFITS, null);
            case "gadgets", "gadget" -> openCategory(player, Category.GADGETS, null);
            default -> openMain(player, null);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("pets", "hats", "outfits", "gadgets")) {
                if (s.startsWith(p)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    public enum Category {
        OVERVIEW("Overview"),
        PETS("Pets & Companions"),
        HATS("Hats & Headwear"),
        OUTFITS("Lobby Outfits"),
        GADGETS("Lobby Gadgets");

        final String title;
        Category(String title) { this.title = title; }
    }

    private static final class CollectiblesHolder implements InventoryHolder {
        final Category category;
        CollectiblesHolder(Category category) { this.category = category; }
        @Override public Inventory getInventory() { return null; }
    }
}
