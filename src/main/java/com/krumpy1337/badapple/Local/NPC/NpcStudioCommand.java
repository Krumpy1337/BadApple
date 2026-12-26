package com.krumpy1337.badapple.Local.NPC;

import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Master /npc command, RPG dialogue callback handler (/npc talk), and Visual Studio GUIs for NPCs, Shops, and Quests.
 */
public final class NpcStudioCommand implements CommandExecutor, Listener, TabCompleter {
    private static final List<String> PROFESSIONS = List.of("LIBRARIAN", "ARMORER", "CLERIC", "FARMER", "NITWIT", "WEAPONSMITH", "NONE");
    private static final List<String> MOBS = List.of("ALLAY", "IRON_GOLEM", "WANDERING_TRADER", "BREEZE", "WITCH", "SKELETON", "ZOMBIE");
    private static final List<String> ACTION_TYPES = List.of("OPEN_MENU", "PLAYER_COMMAND", "CONSOLE_COMMAND", "SEND_TITLE");
    private static final long[] COOLDOWN_PRESETS = {-1L, 0L, 3600L, 86400L};

    private static final Map<UUID, PendingPrompt> PENDING_PROMPTS = new ConcurrentHashMap<>();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final NpcManager npcManager;
    private final ShopManager shopManager;
    private final QuestManager questManager;
    private final SetupModeManager setupModeManager;

    public NpcStudioCommand(BadApple plugin, GroupManager groupManager, NpcManager npcManager,
                            ShopManager shopManager, QuestManager questManager, SetupModeManager setupModeManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.npcManager = npcManager;
        this.shopManager = shopManager;
        this.questManager = questManager;
        this.setupModeManager = setupModeManager;
    }

    public static boolean hasPendingInput(Player player) {
        return player != null && PENDING_PROMPTS.containsKey(player.getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use /npc.");
            return true;
        }

        // Public dialogue callback: /npc talk <npcId> <token>
        if (args.length >= 3 && "talk".equalsIgnoreCase(args[0])) {
            NpcDefinition npc = npcManager.getNpc(args[1]);
            if (npc == null) return true;
            if (!player.getWorld().getName().equalsIgnoreCase(npc.getWorldName())) return true;
            Location nLoc = new Location(player.getWorld(), npc.getX(), npc.getY(), npc.getZ());
            if (player.getLocation().distanceSquared(nLoc) > 100.0) {
                player.sendMessage(Component.text("Move closer to the NPC to continue talking.", NamedTextColor.RED));
                return true;
            }
            questManager.handleTalkAction(player, npc, args[2]);
            return true;
        }

        if (!groupManager.isAdminOrHigher(player) && !VanillaOpManager.isEffectiveOp(player) && !player.hasPermission("badapple.npc")) {
            player.sendMessage("§cAdmin or Developer rank required to manage NPCs.");
            return true;
        }

        if (args.length == 0) {
            MenuNavigation.reset(player);
            openStudioHub(player);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> openNpcList(player, 0);
            case "shops" -> openShopList(player, 0);
            case "quests" -> openQuestList(player, 0);
            case "edit" -> {
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /npc edit <id>");
                    return true;
                }
                NpcDefinition def = npcManager.getNpc(args[1]);
                if (def == null) {
                    player.sendMessage("§cNPC '" + args[1] + "' not found.");
                    return true;
                }
                openNpcEditor(player, def);
            }
            case "create", "place" -> {
                if (!SetupModeManager.requireSetupMode(player, "create & place NPCs")) return true;
                NpcDefinition.NpcRole role = NpcDefinition.NpcRole.SHOPKEEPER;
                if (args.length >= 3) {
                    try {
                        role = NpcDefinition.NpcRole.valueOf(args[2].toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException ignored) { }
                }
                NpcDefinition created = args.length >= 2
                        ? npcManager.createNpcAt(args[1], player.getLocation(), role)
                        : npcManager.createNpcAt(player.getLocation(), role);
                player.sendMessage("§aCreated NPC §f'" + created.getId() + "' §7(" + role.name() + ")§a.");
                openNpcEditor(player, created);
            }
            case "movehere" -> {
                if (!SetupModeManager.requireSetupMode(player, "move NPCs")) return true;
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /npc movehere <id>");
                    return true;
                }
                NpcDefinition def = npcManager.getNpc(args[1]);
                if (def == null) {
                    player.sendMessage("§cNPC '" + args[1] + "' not found.");
                    return true;
                }
                npcManager.moveNpc(def, player.getLocation());
                player.sendMessage("§aMoved NPC §f'" + def.getId() + "' §ato your location.");
            }
            case "rotate" -> {
                if (!SetupModeManager.requireSetupMode(player, "rotate NPCs")) return true;
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /npc rotate <id>");
                    return true;
                }
                NpcDefinition def = npcManager.getNpc(args[1]);
                if (def == null) {
                    player.sendMessage("§cNPC '" + args[1] + "' not found.");
                    return true;
                }
                npcManager.rotateNpc(def, player.getLocation().getYaw(), player.getLocation().getPitch());
                player.sendMessage("§aRotated NPC §f'" + def.getId() + "' §ato match your view.");
            }
            case "delete", "remove" -> {
                if (!SetupModeManager.requireSetupMode(player, "delete NPCs")) return true;
                if (args.length < 2) {
                    player.sendMessage("§cUsage: /npc delete <id>");
                    return true;
                }
                if (npcManager.deleteNpc(args[1])) {
                    player.sendMessage("§cDeleted NPC §f'" + args[1] + "'§c.");
                } else {
                    player.sendMessage("§cNPC '" + args[1] + "' not found.");
                }
            }
            default -> openStudioHub(player);
        }
        return true;
    }

    public void openStudioHub(Player player) {
        Inventory inv = Bukkit.createInventory(new StudioHolder("HUB", "", 0), 27, "§8BadApple NPC Studio");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(11, GuiItemFactory.createItem(Material.PLAYER_HEAD,
                "§aPlaced NPCs (§f" + npcManager.getAllNpcs().size() + "§a)",
                List.of("§7Browse, teleport to, create,", "§7and edit NPCs in this world.", "§eClick to open.")));

        inv.setItem(13, GuiItemFactory.createItem(Material.EMERALD,
                "§6Shop Templates (§f" + shopManager.getAllShops().size() + "§6)",
                List.of("§7Create & edit Coin shops,", "§7buy/sell prices, and items.", "§eClick to open.")));

        inv.setItem(15, GuiItemFactory.createItem(Material.WRITABLE_BOOK,
                "§bStory & Quests (§f" + questManager.getAllQuests().size() + "§b)",
                List.of("§7Create & edit story dialogue,", "§7objectives, and rewards.", "§eClick to open.")));

        boolean inSetup = SetupModeManager.isInSetup(player);
        inv.setItem(22, inSetup
                ? GuiItemFactory.createGlowingItem(Material.BLAZE_ROD, "§a/worldsetup Builder Mode: §lON",
                        List.of("§7Hotbar tools active.", "§eClick to exit /worldsetup."))
                : GuiItemFactory.createItem(Material.STICK, "§e/worldsetup Builder Mode: §cOFF",
                        List.of("§7Enable to place/move/delete NPCs", "§7with hotbar builder tools.", "§eClick to enable.")));

        MenuNavigation.placeBackButton(inv, 18, player);
        inv.setItem(26, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openNpcList(Player player, int page) {
        List<NpcDefinition> all = npcManager.getAllNpcs();
        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil(all.size() / (double) perPage));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new StudioHolder("NPC_LIST", "", safePage), 54,
                "§8Placed NPCs (" + (safePage + 1) + "/" + totalPages + ")");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = safePage * perPage;
        for (int i = 0; i < perPage && start + i < all.size(); i++) {
            NpcDefinition def = all.get(start + i);
            Material mat = switch (def.getRole()) {
                case SHOPKEEPER -> Material.EMERALD;
                case QUEST_STORY -> Material.WRITABLE_BOOK;
                case TELEPORTER -> Material.ENDER_PEARL;
                case ACTION -> Material.COMMAND_BLOCK;
            };
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(mat,
                    TextUtil.toLegacySection(def.getDisplayName()) + " §8(" + def.getId() + ")",
                    List.of("§7Role: §e" + def.getRole().name(),
                            "§7Visual: §b" + def.getVisualType().name(),
                            String.format(Locale.US, "§7Loc: §f%s %.1f, %.1f, %.1f", def.getWorldName(), def.getX(), def.getY(), def.getZ()),
                            "§eLeft-click: §fOpen Editor",
                            "§bRight-click: §fTeleport to NPC")));
        }

        if (safePage > 0) inv.setItem(45, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to NPC Studio."));
        inv.setItem(53, GuiItemFactory.createItem(Material.NETHER_STAR, "§a+ Spawn New NPC Here",
                List.of("§7Requires /worldsetup mode.", "§eClick to spawn at your feet.")));
        if (safePage + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));

        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openNpcEditor(Player player, NpcDefinition def) {
        Inventory inv = Bukkit.createInventory(new StudioHolder("NPC_EDIT", def.getId(), 0), 54,
                "§8Edit NPC: " + def.getId());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createItem(Material.NAME_TAG,
                TextUtil.toLegacySection(def.getDisplayName()),
                List.of("§7ID: §f" + def.getId(),
                        "§7Subtitle: §r" + TextUtil.toLegacySection(def.getSubtitle()),
                        "§7Visual: §b" + def.getVisualType().name() + " §7| Role: §e" + def.getRole().name())));

        inv.setItem(10, GuiItemFactory.createItem(Material.OAK_SIGN, "§eEdit Display Name",
                List.of("§7Current: §r" + TextUtil.toLegacySection(def.getDisplayName()), "§eClick to type in chat.")));

        inv.setItem(11, GuiItemFactory.createItem(Material.PAPER, "§eEdit Subtitle / Tagline",
                List.of("§7Current: §r" + TextUtil.toLegacySection(def.getSubtitle()), "§eClick to type in chat.")));

        inv.setItem(12, GuiItemFactory.createItem(Material.ARMOR_STAND, "§bVisual Type: §f" + def.getVisualType().name(),
                List.of("§7Cycles: PLAYER (Mannequin) /", "§7VILLAGER / MOB.", "§eClick to cycle.")));

        String skinLabel = switch (def.getVisualType()) {
            case PLAYER -> "Skin: §f" + def.getSkinName() + " §e(Click to type username)";
            case VILLAGER -> "Profession: §f" + def.getVillagerProfession() + " §e(Click to cycle)";
            case MOB -> "Mob Type: §f" + def.getMobType() + " §e(Click to cycle)";
        };
        inv.setItem(13, GuiItemFactory.createItem(Material.PLAYER_HEAD, "§dAppearance Settings", List.of(skinLabel)));

        inv.setItem(14, GuiItemFactory.createItem(def.isLookAtPlayer() ? Material.ENDER_EYE : Material.GRAY_DYE,
                "§aHead Tracking: " + (def.isLookAtPlayer() ? "§aON" : "§cOFF"),
                List.of("§7NPC looks at nearby players.", "§eClick to toggle.")));

        inv.setItem(15, GuiItemFactory.createItem(Material.IRON_CHESTPLATE, "§6Equipment & Held Items",
                List.of("§7Equip armor, mainhand, & offhand", "§7on Mannequin / Mob NPCs.", "§eClick to open.")));

        inv.setItem(20, GuiItemFactory.createItem(Material.COMPARATOR, "§6NPC Role: §e" + def.getRole().name(),
                List.of("§7Cycles: SHOPKEEPER / QUEST_STORY /", "§7TELEPORTER / ACTION.", "§eClick to cycle.")));

        List<String> targetLore = switch (def.getRole()) {
            case SHOPKEEPER -> List.of("§7Assigned Shop: §a" + def.getShopId(), "§eClick to pick Shop.");
            case QUEST_STORY -> List.of("§7Assigned Quest: §b" + (def.getQuestId().isBlank() ? "(none)" : def.getQuestId()),
                    "§7Greeting lines: §f" + def.getGreetingLines().size(),
                    "§eLeft-click: Pick Quest", "§bRight-click: Set Greeting Line");
            case TELEPORTER -> List.of("§7Velocity Server: §a" + (def.getTargetServer().isBlank() ? "(none)" : def.getTargetServer()),
                    "§7World Warp: §f" + (def.getWarpWorld().isBlank() ? "(none)" : def.getWarpWorld()),
                    "§eLeft-click: Set Velocity Server", "§bRight-click: Set Warp to Here");
            case ACTION -> List.of("§7Action Type: §d" + def.getActionType(),
                    "§7Value: §f" + def.getActionValue(),
                    "§eLeft-click: Set Command/Menu Value", "§bRight-click: Cycle Action Type");
        };
        inv.setItem(22, GuiItemFactory.createItem(Material.ANVIL, "§eConfigure Role Target", targetLore));

        inv.setItem(24, GuiItemFactory.createItem(Material.ENDER_PEARL, "§dMove NPC to My Feet",
                List.of("§7Requires /worldsetup mode.", "§eClick to move here.")));

        inv.setItem(25, GuiItemFactory.createItem(Material.COMPASS, "§bSnap Look Direction",
                List.of("§7Requires /worldsetup mode.", "§eClick to match your yaw/pitch.")));

        inv.setItem(31, GuiItemFactory.createItem(Material.TNT, "§cDelete This NPC",
                List.of("§7Requires /worldsetup mode.", "§cClick to permanently delete.")));

        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to NPC List."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openEquipEditor(Player player, NpcDefinition def) {
        Inventory inv = Bukkit.createInventory(new StudioHolder("NPC_EQUIP", def.getId(), 0), 27,
                "§8Equip NPC: " + def.getId());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);
        inv.setItem(10, equipSlot(def.getMainHand(), "§eMain Hand"));
        inv.setItem(11, equipSlot(def.getOffHand(), "§eOff Hand"));
        inv.setItem(13, equipSlot(def.getHelmet(), "§bHelmet"));
        inv.setItem(14, equipSlot(def.getChestplate(), "§bChestplate"));
        inv.setItem(15, equipSlot(def.getLeggings(), "§bLeggings"));
        inv.setItem(16, equipSlot(def.getBoots(), "§bBoots"));
        inv.setItem(22, GuiItemFactory.createBackButton("§7Click item in your inventory or slot to equip/clear."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private ItemStack equipSlot(ItemStack current, String label) {
        if (current != null && current.getType() != Material.AIR) return current.clone();
        return GuiItemFactory.createItem(Material.LIGHT_GRAY_STAINED_GLASS_PANE, label + " §8(Empty)",
                List.of("§7Click slot to clear,", "§7or click an item in your inventory", "§7while holding this menu."));
    }

    private void openShopPicker(Player player, NpcDefinition def) {
        List<ShopManager.ShopDefinition> shops = shopManager.getAllShops();
        Inventory inv = Bukkit.createInventory(new StudioHolder("PICK_SHOP", def.getId(), 0), 54,
                "§8Select Shop for " + def.getId());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < shops.size() && i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
            var s = shops.get(i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(Material.EMERALD,
                    "§a" + s.getId(), List.of("§7Title: §r" + TextUtil.toLegacySection(s.getTitle()),
                            "§7Items: §f" + s.getEntries().size(), "§eClick to assign.")));
        }
        inv.setItem(49, GuiItemFactory.createBackButton("§7Back to NPC Editor."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openQuestPicker(Player player, NpcDefinition def) {
        List<QuestManager.QuestDefinition> quests = questManager.getAllQuests();
        Inventory inv = Bukkit.createInventory(new StudioHolder("PICK_QUEST", def.getId(), 0), 54,
                "§8Select Quest for " + def.getId());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < quests.size() && i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
            var q = quests.get(i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(Material.WRITABLE_BOOK,
                    "§b" + q.getId(), List.of("§7Title: §f" + q.getTitle(),
                            "§7Objective: §e" + q.getObjectiveType().name(), "§eClick to assign.")));
        }
        inv.setItem(49, GuiItemFactory.createBackButton("§7Back to NPC Editor."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openShopList(Player player, int page) {
        List<ShopManager.ShopDefinition> all = shopManager.getAllShops();
        Inventory inv = Bukkit.createInventory(new StudioHolder("SHOP_LIST", "", page), 54, "§8Shop Templates");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);
        int start = page * GuiItemFactory.CONTENT_SLOTS_54.length;
        for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length && start + i < all.size(); i++) {
            var s = all.get(start + i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(Material.CHEST,
                    "§6" + s.getId(), List.of("§7Title: §r" + TextUtil.toLegacySection(s.getTitle()),
                            "§7Entries: §f" + s.getEntries().size(), "§eClick to edit shop.")));
        }
        inv.setItem(49, GuiItemFactory.createBackButton("§7Back to NPC Studio."));
        inv.setItem(53, GuiItemFactory.createItem(Material.EMERALD, "§a+ Create New Shop",
                List.of("§eClick to type new shop ID in chat.")));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openShopEditor(Player player, ShopManager.ShopDefinition shop) {
        Inventory inv = Bukkit.createInventory(new StudioHolder("SHOP_EDIT", shop.getId(), 0), 54,
                "§8Edit Shop: " + shop.getId());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);
        inv.setItem(4, GuiItemFactory.createItem(Material.OAK_SIGN, "§6" + shop.getId(),
                List.of("§7Title: §r" + TextUtil.toLegacySection(shop.getTitle()),
                        "§aClick any item in YOUR inventory below", "§ato add it to this shop!")));

        for (int i = 0; i < shop.getEntries().size() && i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
            var e = shop.getEntries().get(i);
            ItemStack item = e.item().clone();
            var meta = item.getItemMeta();
            if (meta != null) {
                meta.setLore(List.of("§aBuy: §e" + e.buyPrice() + " Coins",
                        "§bSell: §e" + e.sellPrice() + " Coins",
                        "§cRight-click to remove item."));
                item.setItemMeta(meta);
            }
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], item);
        }

        inv.setItem(48, GuiItemFactory.createItem(Material.ENDER_CHEST, "§bSync Shop to Network (SQL)",
                List.of("§7Publishes this shop template", "§7to Postgres for other servers.")));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to Shop Templates."));
        inv.setItem(50, GuiItemFactory.createItem(Material.NAME_TAG, "§eRename Shop Title",
                List.of("§eClick to type new title in chat.")));
        inv.setItem(51, GuiItemFactory.createItem(Material.EMERALD, "§aPreview Shop GUI",
                List.of("§7Opens the live player shop view.")));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openQuestList(Player player, int page) {
        List<QuestManager.QuestDefinition> all = questManager.getAllQuests();
        Inventory inv = Bukkit.createInventory(new StudioHolder("QUEST_LIST", "", page), 54, "§8Story & Quests");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);
        int start = page * GuiItemFactory.CONTENT_SLOTS_54.length;
        for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length && start + i < all.size(); i++) {
            var q = all.get(start + i);
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(Material.WRITABLE_BOOK,
                    "§b" + q.getId(), List.of("§7Title: §f" + q.getTitle(),
                            "§7Type: §e" + q.getObjectiveType().name() + " §7| Reward: §6" + q.getRewardCoins() + "c",
                            "§eClick to edit quest.")));
        }
        inv.setItem(49, GuiItemFactory.createBackButton("§7Back to NPC Studio."));
        inv.setItem(53, GuiItemFactory.createItem(Material.EMERALD, "§a+ Create New Quest",
                List.of("§eClick to type new quest ID in chat.")));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openQuestEditor(Player player, QuestManager.QuestDefinition q) {
        Inventory inv = Bukkit.createInventory(new StudioHolder("QUEST_EDIT", q.getId(), 0), 54,
                "§8Edit Quest: " + q.getId());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createItem(Material.BOOK, "§b" + q.getTitle(),
                List.of("§7ID: §f" + q.getId(), "§7" + q.getDescription())));
        inv.setItem(10, GuiItemFactory.createItem(Material.NAME_TAG, "§eEdit Title", List.of("§7Current: §f" + q.getTitle())));
        inv.setItem(11, GuiItemFactory.createItem(Material.PAPER, "§eEdit Intro Story Line",
                List.of("§7Lines: §f" + q.getIntroDialogue().size(), "§eClick to replace intro dialogue in chat.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.COMPASS, "§6Objective: §e" + q.getObjectiveType().name(),
                List.of("§eClick to cycle type.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.IRON_SWORD, "§bTarget & Amount",
                List.of("§7Target: §f" + q.getTarget(), "§7Amount: §e" + q.getRequiredAmount(),
                        "§eLeft-click: Set Target", "§bRight-click: Set Amount")));
        inv.setItem(14, GuiItemFactory.createItem(Material.GOLD_INGOT, "§6Coin Reward: §e" + q.getRewardCoins(),
                List.of("§eClick to set coin reward in chat.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.CHEST, "§aItem Rewards (§f" + q.getRewardItems().size() + "§a)",
                List.of("§aClick any item in YOUR inventory", "§abelow to add as reward!", "§cRight-click here to clear items.")));
        String cdLabel = q.getCooldownSeconds() < 0 ? "One-Time Only"
                : q.getCooldownSeconds() == 0 ? "Repeatable (No Cooldown)"
                : (q.getCooldownSeconds() / 3600) + "h Cooldown";
        inv.setItem(16, GuiItemFactory.createItem(Material.CLOCK, "§dCooldown: §f" + cdLabel, List.of("§eClick to cycle.")));

        inv.setItem(48, GuiItemFactory.createItem(Material.ENDER_CHEST, "§bSync Quest to Network (SQL)",
                List.of("§7Publishes this quest template", "§7to Postgres for other servers.")));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to Quests."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof StudioHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() == top && MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;
        int slot = event.getSlot();
        boolean right = event.getClick() == ClickType.RIGHT || event.getClick() == ClickType.SHIFT_RIGHT;

        // Bottom inventory clicks for adding items to Shop or Quest
        if (event.getClickedInventory() != top) {
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;
            if ("SHOP_EDIT".equals(holder.mode)) {
                prompt(player, new PendingPrompt(PromptType.SHOP_ADD_PRICE, holder.targetId, clicked.clone()),
                        "§eEnter buy & sell price separated by space (e.g. §f100 25§e, or 'cancel'):");
            } else if ("QUEST_EDIT".equals(holder.mode)) {
                QuestManager.QuestDefinition q = questManager.getQuest(holder.targetId);
                if (q != null) {
                    q.getRewardItems().add(clicked.clone());
                    questManager.save();
                    player.sendMessage("§aAdded §f" + clicked.getAmount() + "x " + clicked.getType().name() + " §ato quest rewards.");
                    openQuestEditor(player, q);
                }
            } else if ("NPC_EQUIP".equals(holder.mode)) {
                NpcDefinition def = npcManager.getNpc(holder.targetId);
                if (def != null) {
                    Material t = clicked.getType();
                    String name = t.name();
                    if (name.endsWith("_HELMET") || name.equals("CARVED_PUMPKIN") || name.equals("PLAYER_HEAD")) def.setHelmet(clicked.clone());
                    else if (name.endsWith("_CHESTPLATE") || name.equals("ELYTRA")) def.setChestplate(clicked.clone());
                    else if (name.endsWith("_LEGGINGS")) def.setLeggings(clicked.clone());
                    else if (name.endsWith("_BOOTS")) def.setBoots(clicked.clone());
                    else if (name.equals("SHIELD") || name.equals("TOTEM_OF_UNDYING")) def.setOffHand(clicked.clone());
                    else def.setMainHand(clicked.clone());
                    npcManager.save();
                    npcManager.spawnNpc(def);
                    openEquipEditor(player, def);
                }
            }
            return;
        }

        switch (holder.mode) {
            case "HUB" -> {
                switch (slot) {
                    case 11 -> openNpcList(player, 0);
                    case 13 -> openShopList(player, 0);
                    case 15 -> openQuestList(player, 0);
                    case 22 -> {
                        if (SetupModeManager.isInSetup(player)) setupModeManager.exitSetup(player);
                        else setupModeManager.enterSetup(player);
                        openStudioHub(player);
                    }
                    case 26 -> player.closeInventory();
                    default -> { }
                }
            }
            case "NPC_LIST" -> {
                if (slot == 49) { openStudioHub(player); return; }
                if (slot == 45 && holder.page > 0) { openNpcList(player, holder.page - 1); return; }
                if (slot == 51) { openNpcList(player, holder.page + 1); return; }
                if (slot == 53) {
                    if (!SetupModeManager.requireSetupMode(player, "spawn a new NPC")) return;
                    NpcDefinition created = npcManager.createNpcAt(player.getLocation(), NpcDefinition.NpcRole.SHOPKEEPER);
                    openNpcEditor(player, created);
                    return;
                }
                List<NpcDefinition> all = npcManager.getAllNpcs();
                for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
                    if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot) {
                        int idx = holder.page * GuiItemFactory.CONTENT_SLOTS_54.length + i;
                        if (idx >= 0 && idx < all.size()) {
                            NpcDefinition def = all.get(idx);
                            if (right) {
                                var w = Bukkit.getWorld(def.getWorldName());
                                if (w != null) player.teleport(new Location(w, def.getX(), def.getY(), def.getZ(), def.getYaw(), def.getPitch()));
                            } else {
                                openNpcEditor(player, def);
                            }
                        }
                        return;
                    }
                }
            }
            case "NPC_EDIT" -> {
                NpcDefinition def = npcManager.getNpc(holder.targetId);
                if (def == null) { openNpcList(player, 0); return; }
                switch (slot) {
                    case 10 -> prompt(player, new PendingPrompt(PromptType.NPC_NAME, def.getId(), null),
                            "§eType new NPC Display Name (supports & and MiniMessage, or 'cancel'):");
                    case 11 -> prompt(player, new PendingPrompt(PromptType.NPC_SUBTITLE, def.getId(), null),
                            "§eType new NPC Subtitle/Tagline (or 'none', 'cancel'):");
                    case 12 -> {
                        var vals = NpcDefinition.VisualType.values();
                        def.setVisualType(vals[(def.getVisualType().ordinal() + 1) % vals.length]);
                        npcManager.save();
                        npcManager.spawnNpc(def);
                        openNpcEditor(player, def);
                    }
                    case 13 -> {
                        switch (def.getVisualType()) {
                            case PLAYER -> prompt(player, new PendingPrompt(PromptType.NPC_SKIN, def.getId(), null),
                                    "§eType Minecraft username for NPC skin (e.g. §f9cx_§e, or 'cancel'):");
                            case VILLAGER -> {
                                int i = PROFESSIONS.indexOf(def.getVillagerProfession());
                                def.setVillagerProfession(PROFESSIONS.get((i + 1) % PROFESSIONS.size()));
                                npcManager.save();
                                npcManager.spawnNpc(def);
                                openNpcEditor(player, def);
                            }
                            case MOB -> {
                                int i = MOBS.indexOf(def.getMobType());
                                def.setMobType(MOBS.get((i + 1) % MOBS.size()));
                                npcManager.save();
                                npcManager.spawnNpc(def);
                                openNpcEditor(player, def);
                            }
                        }
                    }
                    case 14 -> {
                        def.setLookAtPlayer(!def.isLookAtPlayer());
                        npcManager.save();
                        openNpcEditor(player, def);
                    }
                    case 15 -> openEquipEditor(player, def);
                    case 20 -> {
                        var vals = NpcDefinition.NpcRole.values();
                        def.setRole(vals[(def.getRole().ordinal() + 1) % vals.length]);
                        npcManager.save();
                        openNpcEditor(player, def);
                    }
                    case 22 -> {
                        switch (def.getRole()) {
                            case SHOPKEEPER -> openShopPicker(player, def);
                            case QUEST_STORY -> {
                                if (right) prompt(player, new PendingPrompt(PromptType.NPC_GREETING, def.getId(), null),
                                        "§eType greeting dialogue line for this Story/Quest NPC (or 'cancel'):");
                                else openQuestPicker(player, def);
                            }
                            case TELEPORTER -> {
                                if (right) {
                                    Location l = player.getLocation();
                                    def.setTargetServer("");
                                    def.setWarpWorld(l.getWorld().getName());
                                    def.setWarpX(l.getX());
                                    def.setWarpY(l.getY());
                                    def.setWarpZ(l.getZ());
                                    def.setWarpYaw(l.getYaw());
                                    def.setWarpPitch(l.getPitch());
                                    npcManager.save();
                                    player.sendMessage("§aSet NPC warp destination to your current location.");
                                    openNpcEditor(player, def);
                                } else {
                                    prompt(player, new PendingPrompt(PromptType.NPC_SERVER, def.getId(), null),
                                            "§eType target Velocity server name (e.g. §fsmp§e or §flobby§e, or 'cancel'):");
                                }
                            }
                            case ACTION -> {
                                if (right) {
                                    int i = ACTION_TYPES.indexOf(def.getActionType());
                                    def.setActionType(ACTION_TYPES.get((i + 1) % ACTION_TYPES.size()));
                                    npcManager.save();
                                    openNpcEditor(player, def);
                                } else {
                                    prompt(player, new PendingPrompt(PromptType.NPC_ACTION_VALUE, def.getId(), null),
                                            "§eType action value (menu name like §fcosmetics§e or command without /, or 'cancel'):");
                                }
                            }
                        }
                    }
                    case 24 -> {
                        if (!SetupModeManager.requireSetupMode(player, "move NPCs")) return;
                        npcManager.moveNpc(def, player.getLocation());
                        player.sendMessage("§aMoved NPC §f'" + def.getId() + "' §ato your feet.");
                        openNpcEditor(player, def);
                    }
                    case 25 -> {
                        if (!SetupModeManager.requireSetupMode(player, "rotate NPCs")) return;
                        npcManager.rotateNpc(def, player.getLocation().getYaw(), player.getLocation().getPitch());
                        player.sendMessage("§aSnapped NPC §f'" + def.getId() + "' §alook direction.");
                    }
                    case 31 -> {
                        if (!SetupModeManager.requireSetupMode(player, "delete NPCs")) return;
                        npcManager.deleteNpc(def.getId());
                        player.sendMessage("§cDeleted NPC §f'" + def.getId() + "'§c.");
                        openNpcList(player, 0);
                    }
                    case 49 -> openNpcList(player, 0);
                    default -> { }
                }
            }
            case "NPC_EQUIP" -> {
                NpcDefinition def = npcManager.getNpc(holder.targetId);
                if (def == null) { openNpcList(player, 0); return; }
                if (slot == 22) { openNpcEditor(player, def); return; }
                switch (slot) {
                    case 10 -> def.setMainHand(null);
                    case 11 -> def.setOffHand(null);
                    case 13 -> def.setHelmet(null);
                    case 14 -> def.setChestplate(null);
                    case 15 -> def.setLeggings(null);
                    case 16 -> def.setBoots(null);
                    default -> { return; }
                }
                npcManager.save();
                npcManager.spawnNpc(def);
                openEquipEditor(player, def);
            }
            case "PICK_SHOP" -> {
                NpcDefinition def = npcManager.getNpc(holder.targetId);
                if (def == null) { openNpcList(player, 0); return; }
                if (slot == 49) { openNpcEditor(player, def); return; }
                List<ShopManager.ShopDefinition> shops = shopManager.getAllShops();
                for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
                    if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot && i < shops.size()) {
                        def.setShopId(shops.get(i).getId());
                        npcManager.save();
                        player.sendMessage("§aAssigned Shop §f'" + def.getShopId() + "' §ato NPC.");
                        openNpcEditor(player, def);
                        return;
                    }
                }
            }
            case "PICK_QUEST" -> {
                NpcDefinition def = npcManager.getNpc(holder.targetId);
                if (def == null) { openNpcList(player, 0); return; }
                if (slot == 49) { openNpcEditor(player, def); return; }
                List<QuestManager.QuestDefinition> qs = questManager.getAllQuests();
                for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
                    if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot && i < qs.size()) {
                        def.setQuestId(qs.get(i).getId());
                        npcManager.save();
                        player.sendMessage("§aAssigned Quest §f'" + def.getQuestId() + "' §ato NPC.");
                        openNpcEditor(player, def);
                        return;
                    }
                }
            }
            case "SHOP_LIST" -> {
                if (slot == 49) { openStudioHub(player); return; }
                if (slot == 53) {
                    prompt(player, new PendingPrompt(PromptType.SHOP_CREATE, "", null),
                            "§eType new Shop ID (lowercase, e.g. §farmor_shop§e, or 'cancel'):");
                    return;
                }
                List<ShopManager.ShopDefinition> all = shopManager.getAllShops();
                for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
                    if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot) {
                        int idx = holder.page * GuiItemFactory.CONTENT_SLOTS_54.length + i;
                        if (idx >= 0 && idx < all.size()) openShopEditor(player, all.get(idx));
                        return;
                    }
                }
            }
            case "SHOP_EDIT" -> {
                ShopManager.ShopDefinition s = shopManager.getShop(holder.targetId);
                if (s == null) { openShopList(player, 0); return; }
                if (slot == 49) { openShopList(player, 0); return; }
                if (slot == 48) {
                    shopManager.syncTemplateToSql(s);
                    player.sendMessage("§bSynced Shop §f'" + s.getId() + "' §bto network SQL.");
                    return;
                }
                if (slot == 50) {
                    prompt(player, new PendingPrompt(PromptType.SHOP_TITLE, s.getId(), null),
                            "§eType new Shop GUI Title (or 'cancel'):");
                    return;
                }
                if (slot == 51) {
                    MenuNavigation.navigate(player, "Edit Shop: " + s.getId(),
                            () -> openShopEditor(player, s), () -> shopManager.openShop(player, s.getId()));
                    return;
                }
                if (right) {
                    for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
                        if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot && i < s.getEntries().size()) {
                            s.getEntries().remove(i);
                            shopManager.save();
                            openShopEditor(player, s);
                            return;
                        }
                    }
                }
            }
            case "QUEST_LIST" -> {
                if (slot == 49) { openStudioHub(player); return; }
                if (slot == 53) {
                    prompt(player, new PendingPrompt(PromptType.QUEST_CREATE, "", null),
                            "§eType new Quest ID (lowercase, e.g. §fdragon_slayer§e, or 'cancel'):");
                    return;
                }
                List<QuestManager.QuestDefinition> all = questManager.getAllQuests();
                for (int i = 0; i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
                    if (GuiItemFactory.CONTENT_SLOTS_54[i] == slot) {
                        int idx = holder.page * GuiItemFactory.CONTENT_SLOTS_54.length + i;
                        if (idx >= 0 && idx < all.size()) openQuestEditor(player, all.get(idx));
                        return;
                    }
                }
            }
            case "QUEST_EDIT" -> {
                QuestManager.QuestDefinition q = questManager.getQuest(holder.targetId);
                if (q == null) { openQuestList(player, 0); return; }
                switch (slot) {
                    case 10 -> prompt(player, new PendingPrompt(PromptType.QUEST_TITLE, q.getId(), null),
                            "§eType new Quest Title (or 'cancel'):");
                    case 11 -> prompt(player, new PendingPrompt(PromptType.QUEST_INTRO, q.getId(), null),
                            "§eType intro story dialogue line (or 'cancel'):");
                    case 12 -> {
                        var vals = QuestManager.ObjectiveType.values();
                        q.setObjectiveType(vals[(q.getObjectiveType().ordinal() + 1) % vals.length]);
                        questManager.save();
                        openQuestEditor(player, q);
                    }
                    case 13 -> {
                        if (right) prompt(player, new PendingPrompt(PromptType.QUEST_AMOUNT, q.getId(), null),
                                "§eType required amount (integer >= 1, or 'cancel'):");
                        else prompt(player, new PendingPrompt(PromptType.QUEST_TARGET, q.getId(), null),
                                "§eType objective target (e.g. §fZOMBIE§e, §fDIAMOND§e, or §fworld:x:y:z:5§e):");
                    }
                    case 14 -> prompt(player, new PendingPrompt(PromptType.QUEST_COINS, q.getId(), null),
                            "§eType Coin reward amount (integer >= 0, or 'cancel'):");
                    case 15 -> {
                        if (right) {
                            q.getRewardItems().clear();
                            questManager.save();
                            openQuestEditor(player, q);
                        }
                    }
                    case 16 -> {
                        long cur = q.getCooldownSeconds();
                        long next = COOLDOWN_PRESETS[0];
                        for (int i = 0; i < COOLDOWN_PRESETS.length; i++) {
                            if (COOLDOWN_PRESETS[i] == cur) {
                                next = COOLDOWN_PRESETS[(i + 1) % COOLDOWN_PRESETS.length];
                                break;
                            }
                        }
                        q.setCooldownSeconds(next);
                        questManager.save();
                        openQuestEditor(player, q);
                    }
                    case 48 -> {
                        questManager.syncTemplateToSql(q);
                        player.sendMessage("§bSynced Quest §f'" + q.getId() + "' §bto network SQL.");
                    }
                    case 49 -> openQuestList(player, 0);
                    default -> { }
                }
            }
            default -> { }
        }
    }

    private void prompt(Player player, PendingPrompt p, String message) {
        PENDING_PROMPTS.put(player.getUniqueId(), p);
        player.closeInventory();
        player.sendMessage(message);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        PendingPrompt p = PENDING_PROMPTS.remove(player.getUniqueId());
        if (p == null) return;
        event.setCancelled(true);

        String trimmed = event.getMessage().trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if ("cancel".equalsIgnoreCase(trimmed)) {
                player.sendMessage("§eCancelled.");
                reopenAfterPrompt(player, p);
                return;
            }
            switch (p.type) {
                case NPC_NAME -> {
                    NpcDefinition def = npcManager.getNpc(p.targetId);
                    if (def != null) { def.setDisplayName(trimmed); npcManager.save(); npcManager.spawnNpc(def); openNpcEditor(player, def); }
                }
                case NPC_SUBTITLE -> {
                    NpcDefinition def = npcManager.getNpc(p.targetId);
                    if (def != null) { def.setSubtitle("none".equalsIgnoreCase(trimmed) ? "" : trimmed); npcManager.save(); npcManager.spawnNpc(def); openNpcEditor(player, def); }
                }
                case NPC_SKIN -> {
                    NpcDefinition def = npcManager.getNpc(p.targetId);
                    if (def != null) { def.setSkinName(trimmed); npcManager.save(); npcManager.spawnNpc(def); openNpcEditor(player, def); }
                }
                case NPC_GREETING -> {
                    NpcDefinition def = npcManager.getNpc(p.targetId);
                    if (def != null) { def.setGreetingLines(List.of(trimmed)); npcManager.save(); openNpcEditor(player, def); }
                }
                case NPC_SERVER -> {
                    NpcDefinition def = npcManager.getNpc(p.targetId);
                    if (def != null) { def.setTargetServer(trimmed); npcManager.save(); openNpcEditor(player, def); }
                }
                case NPC_ACTION_VALUE -> {
                    NpcDefinition def = npcManager.getNpc(p.targetId);
                    if (def != null) { def.setActionValue(trimmed); npcManager.save(); openNpcEditor(player, def); }
                }
                case SHOP_CREATE -> {
                    var s = shopManager.createShop(trimmed);
                    openShopEditor(player, s);
                }
                case SHOP_TITLE -> {
                    var s = shopManager.getShop(p.targetId);
                    if (s != null) { s.setTitle(trimmed); shopManager.save(); openShopEditor(player, s); }
                }
                case SHOP_ADD_PRICE -> {
                    var s = shopManager.getShop(p.targetId);
                    if (s != null && p.item != null) {
                        String[] parts = trimmed.split("\\s+");
                        try {
                            int buy = Integer.parseInt(parts[0]);
                            int sell = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
                            s.getEntries().add(new ShopManager.ShopEntry(p.item, Math.max(0, buy), Math.max(0, sell)));
                            shopManager.save();
                        } catch (NumberFormatException e) {
                            player.sendMessage("§cInvalid prices. Enter e.g. '100 25'.");
                        }
                        openShopEditor(player, s);
                    }
                }
                case QUEST_CREATE -> {
                    var q = questManager.createQuest(trimmed);
                    openQuestEditor(player, q);
                }
                case QUEST_TITLE -> {
                    var q = questManager.getQuest(p.targetId);
                    if (q != null) { q.setTitle(trimmed); questManager.save(); openQuestEditor(player, q); }
                }
                case QUEST_INTRO -> {
                    var q = questManager.getQuest(p.targetId);
                    if (q != null) { q.setIntroDialogue(List.of(trimmed)); questManager.save(); openQuestEditor(player, q); }
                }
                case QUEST_TARGET -> {
                    var q = questManager.getQuest(p.targetId);
                    if (q != null) { q.setTarget(trimmed); questManager.save(); openQuestEditor(player, q); }
                }
                case QUEST_AMOUNT -> {
                    var q = questManager.getQuest(p.targetId);
                    if (q != null) {
                        try { q.setRequiredAmount(Integer.parseInt(trimmed)); questManager.save(); }
                        catch (NumberFormatException e) { player.sendMessage("§cInvalid integer."); }
                        openQuestEditor(player, q);
                    }
                }
                case QUEST_COINS -> {
                    var q = questManager.getQuest(p.targetId);
                    if (q != null) {
                        try { q.setRewardCoins(Integer.parseInt(trimmed)); questManager.save(); }
                        catch (NumberFormatException e) { player.sendMessage("§cInvalid integer."); }
                        openQuestEditor(player, q);
                    }
                }
            }
        });
    }

    private void reopenAfterPrompt(Player player, PendingPrompt p) {
        switch (p.type) {
            case NPC_NAME, NPC_SUBTITLE, NPC_SKIN, NPC_GREETING, NPC_SERVER, NPC_ACTION_VALUE -> {
                var def = npcManager.getNpc(p.targetId);
                if (def != null) openNpcEditor(player, def);
            }
            case SHOP_CREATE -> openShopList(player, 0);
            case SHOP_TITLE, SHOP_ADD_PRICE -> {
                var s = shopManager.getShop(p.targetId);
                if (s != null) openShopEditor(player, s);
            }
            case QUEST_CREATE -> openQuestList(player, 0);
            case QUEST_TITLE, QUEST_INTRO, QUEST_TARGET, QUEST_AMOUNT, QUEST_COINS -> {
                var q = questManager.getQuest(p.targetId);
                if (q != null) openQuestEditor(player, q);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PENDING_PROMPTS.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!groupManager.isAdminOrHigher(sender instanceof Player p ? p : null)
                && !VanillaOpManager.isEffectiveOp(sender) && !sender.hasPermission("badapple.npc")) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("create", "place", "edit", "list", "movehere", "rotate", "delete", "shops", "quests")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        if (args.length == 2 && List.of("edit", "movehere", "rotate", "delete", "remove").contains(args[0].toLowerCase(Locale.ROOT))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (NpcDefinition def : npcManager.getAllNpcs()) {
                if (def.getId().startsWith(prefix)) out.add(def.getId());
            }
            return out;
        }
        return Collections.emptyList();
    }

    private enum PromptType {
        NPC_NAME, NPC_SUBTITLE, NPC_SKIN, NPC_GREETING, NPC_SERVER, NPC_ACTION_VALUE,
        SHOP_CREATE, SHOP_TITLE, SHOP_ADD_PRICE,
        QUEST_CREATE, QUEST_TITLE, QUEST_INTRO, QUEST_TARGET, QUEST_AMOUNT, QUEST_COINS
    }

    private record PendingPrompt(PromptType type, String targetId, ItemStack item) {}

    private static final class StudioHolder implements InventoryHolder {
        private final String mode;
        private final String targetId;
        private final int page;

        private StudioHolder(String mode, String targetId, int page) {
            this.mode = mode;
            this.targetId = targetId;
            this.page = page;
        }

        @Override public Inventory getInventory() { return null; }
    }
}
