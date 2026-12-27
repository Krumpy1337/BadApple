package com.krumpy1337.badapple.Local.NPC;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.Economy.CrateManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages Story/Quest definitions (quests.yml + SQL templates), player progress (SQL/YAML), RPG dialogue, and /quests.
 */
public final class QuestManager implements CommandExecutor, Listener, TabCompleter {
    public enum ObjectiveType {
        STORY_ONLY,
        KILL_MOB,
        DELIVER_ITEM,
        TALK_NPC,
        VISIT_LOCATION
    }

    public static final class QuestDefinition {
        private final String id;
        private String title;
        private String description;
        private List<String> introDialogue = new ArrayList<>();
        private String inProgressDialogue = "&7Come back once you have completed the task!";
        private String completeDialogue = "&aWell done! Here is your reward.";
        private ObjectiveType objectiveType = ObjectiveType.KILL_MOB;
        private String target = "ZOMBIE";
        private int requiredAmount = 5;
        private int rewardCoins = 250;
        private List<ItemStack> rewardItems = new ArrayList<>();
        private String rewardPermission = "";
        private String rewardCommand = "";
        private long cooldownSeconds = -1L; // -1 = one-time, 0 = repeatable, >0 = cooldown

        public QuestDefinition(String id) {
            this.id = id.trim().toLowerCase(Locale.ROOT);
            this.title = id;
            this.description = "Complete this quest for rewards.";
        }

        public String getId() { return id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title == null ? id : title; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description == null ? "" : description; }
        public List<String> getIntroDialogue() { return introDialogue; }
        public void setIntroDialogue(List<String> introDialogue) { this.introDialogue = introDialogue == null ? new ArrayList<>() : new ArrayList<>(introDialogue); }
        public String getInProgressDialogue() { return inProgressDialogue; }
        public void setInProgressDialogue(String s) { this.inProgressDialogue = s == null ? "" : s; }
        public String getCompleteDialogue() { return completeDialogue; }
        public void setCompleteDialogue(String s) { this.completeDialogue = s == null ? "" : s; }
        public ObjectiveType getObjectiveType() { return objectiveType; }
        public void setObjectiveType(ObjectiveType t) { this.objectiveType = t == null ? ObjectiveType.STORY_ONLY : t; }
        public String getTarget() { return target; }
        public void setTarget(String target) { this.target = target == null ? "" : target.trim(); }
        public int getRequiredAmount() { return requiredAmount; }
        public void setRequiredAmount(int n) { this.requiredAmount = Math.max(1, n); }
        public int getRewardCoins() { return rewardCoins; }
        public void setRewardCoins(int c) { this.rewardCoins = Math.max(0, c); }
        public List<ItemStack> getRewardItems() { return rewardItems; }
        public void setRewardItems(List<ItemStack> items) { this.rewardItems = items == null ? new ArrayList<>() : new ArrayList<>(items); }
        public String getRewardPermission() { return rewardPermission; }
        public void setRewardPermission(String p) { this.rewardPermission = p == null ? "" : p.trim(); }
        public String getRewardCommand() { return rewardCommand; }
        public void setRewardCommand(String cmd) { this.rewardCommand = cmd == null ? "" : cmd.trim(); }
        public long getCooldownSeconds() { return cooldownSeconds; }
        public void setCooldownSeconds(long s) { this.cooldownSeconds = s; }
    }

    public static final class PlayerQuestState {
        public String status = "ACTIVE"; // ACTIVE, COMPLETED
        public int progress = 0;
        public int completedCount = 0;
        public long completedAt = 0L;
        public long updatedAt = System.currentTimeMillis();
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final File file;
    private final Map<String, QuestDefinition> quests = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, PlayerQuestState>> progressCache = new ConcurrentHashMap<>();
    private ShopManager shopManager;
    private com.krumpy1337.badapple.Local.Social.AchievementManager achievementManager;

    public QuestManager(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.file = new File(plugin.getDataFolder(), "quests.yml");
        load();
    }

    public void setShopManager(ShopManager shopManager) {
        this.shopManager = shopManager;
    }

    public void setAchievementManager(com.krumpy1337.badapple.Local.Social.AchievementManager achievementManager) {
        this.achievementManager = achievementManager;
    }

    public PlayerQuestState getPlayerQuestState(UUID uuid, String questId) {
        if (uuid == null || questId == null) return null;
        return getPlayerMap(uuid).get(questId.trim().toLowerCase(Locale.ROOT));
    }

    public Map<String, PlayerQuestState> getPlayerQuestMap(UUID uuid) {
        if (uuid == null) return Collections.emptyMap();
        return getPlayerMap(uuid);
    }

    public void load() {
        quests.clear();
        if (!file.isFile()) {
            seedDefaults();
            save();
        } else {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection root = yaml.getConfigurationSection("quests");
            if (root != null) {
                for (String id : root.getKeys(false)) {
                    ConfigurationSection sec = root.getConfigurationSection(id);
                    if (sec != null) {
                        QuestDefinition q = parseQuestSection(id, sec);
                        quests.put(q.getId(), q);
                    }
                }
            }
        }
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            Map<String, String> remote = sqlStorage.loadSharedTemplates("quest");
            for (var entry : remote.entrySet()) {
                if (entry.getValue() == null || entry.getValue().isBlank()) continue;
                YamlConfiguration y = YamlConfiguration.loadConfiguration(new StringReader(entry.getValue()));
                QuestDefinition q = parseQuestSection(entry.getKey(), y);
                quests.put(q.getId(), q);
            }
        }
    }

    private QuestDefinition parseQuestSection(String id, ConfigurationSection sec) {
        QuestDefinition q = new QuestDefinition(id);
        q.setTitle(sec.getString("title", id));
        q.setDescription(sec.getString("description", ""));
        q.setIntroDialogue(sec.getStringList("introDialogue"));
        q.setInProgressDialogue(sec.getString("inProgressDialogue", "&7Keep working on your objective!"));
        q.setCompleteDialogue(sec.getString("completeDialogue", "&aWell done! Here is your reward."));
        try {
            q.setObjectiveType(ObjectiveType.valueOf(sec.getString("objectiveType", "STORY_ONLY").toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ignored) { }
        q.setTarget(sec.getString("target", ""));
        q.setRequiredAmount(sec.getInt("requiredAmount", 1));
        q.setRewardCoins(sec.getInt("rewardCoins", 0));
        q.setRewardPermission(sec.getString("rewardPermission", ""));
        q.setRewardCommand(sec.getString("rewardCommand", ""));
        q.setCooldownSeconds(sec.getLong("cooldownSeconds", -1L));
        List<?> rawItems = sec.getList("rewardItems", Collections.emptyList());
        List<ItemStack> items = new ArrayList<>();
        for (Object o : rawItems) {
            if (o instanceof ItemStack is && is.getType() != Material.AIR) items.add(is);
        }
        q.setRewardItems(items);
        return q;
    }

    private void seedDefaults() {
        QuestDefinition welcome = new QuestDefinition("welcome_guide");
        welcome.setTitle("Welcome to the Network");
        welcome.setDescription("Speak with the Guide to receive your starter Coins.");
        welcome.setIntroDialogue(List.of(
                "&eWelcome traveler! Glad you made it here safely.",
                "&7Take these starter Coins to gear up at the General Store!"
        ));
        welcome.setCompleteDialogue("&aEnjoy your &e250 Coins&a! Check &b/quests &aanytime.");
        welcome.setObjectiveType(ObjectiveType.STORY_ONLY);
        welcome.setRequiredAmount(1);
        welcome.setRewardCoins(250);
        welcome.setCooldownSeconds(-1L);
        quests.put(welcome.getId(), welcome);

        QuestDefinition slayer = new QuestDefinition("zombie_slayer");
        slayer.setTitle("Zombie Hunter");
        slayer.setDescription("Slay 10 Zombies anywhere in the world.");
        slayer.setIntroDialogue(List.of(
                "&cZombies have been prowling outside the walls.",
                "&7Slay &e10 Zombies &7and return to me for &6500 Coins&7!"
        ));
        slayer.setInProgressDialogue("&7Keep hunting! Check &e/quests &7for your zombie kill count.");
        slayer.setCompleteDialogue("&aHeroic work! &e+500 Coins &aadded to your balance.");
        slayer.setObjectiveType(ObjectiveType.KILL_MOB);
        slayer.setTarget("ZOMBIE");
        slayer.setRequiredAmount(10);
        slayer.setRewardCoins(500);
        slayer.setCooldownSeconds(86400L);
        quests.put(slayer.getId(), slayer);

        QuestDefinition iron = new QuestDefinition("iron_delivery");
        iron.setTitle("Blacksmith Supply");
        iron.setDescription("Deliver 16 Iron Ingots to the NPC.");
        iron.setIntroDialogue(List.of(
                "&6My forge is running low on metal!",
                "&7Bring me &f16x Iron Ingots &7for &e750 Coins&7."
        ));
        iron.setInProgressDialogue("&7Bring &f16x Iron Ingots &7in your inventory and talk to me again.");
        iron.setCompleteDialogue("&aTop quality iron! &e+750 Coins &afor your trouble.");
        iron.setObjectiveType(ObjectiveType.DELIVER_ITEM);
        iron.setTarget("IRON_INGOT");
        iron.setRequiredAmount(16);
        iron.setRewardCoins(750);
        iron.setCooldownSeconds(3600L);
        quests.put(iron.getId(), iron);
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (QuestDefinition q : quests.values()) {
            ConfigurationSection sec = yaml.createSection("quests." + q.getId());
            writeQuestSection(q, sec);
        }
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ignored) { }
    }

    public void syncTemplateToSql(QuestDefinition q) {
        if (sqlStorage == null || !sqlStorage.isEnabled() || q == null) return;
        YamlConfiguration yaml = new YamlConfiguration();
        writeQuestSection(q, yaml);
        sqlStorage.saveSharedTemplate("quest", q.getId(), yaml.saveToString());
    }

    private void writeQuestSection(QuestDefinition q, ConfigurationSection sec) {
        sec.set("title", q.getTitle());
        sec.set("description", q.getDescription());
        sec.set("introDialogue", q.getIntroDialogue());
        sec.set("inProgressDialogue", q.getInProgressDialogue());
        sec.set("completeDialogue", q.getCompleteDialogue());
        sec.set("objectiveType", q.getObjectiveType().name());
        sec.set("target", q.getTarget());
        sec.set("requiredAmount", q.getRequiredAmount());
        sec.set("rewardCoins", q.getRewardCoins());
        sec.set("rewardItems", q.getRewardItems());
        sec.set("rewardPermission", q.getRewardPermission());
        sec.set("rewardCommand", q.getRewardCommand());
        sec.set("cooldownSeconds", q.getCooldownSeconds());
    }

    public List<QuestDefinition> getAllQuests() {
        List<QuestDefinition> list = new ArrayList<>(quests.values());
        list.sort((a, b) -> a.getId().compareToIgnoreCase(b.getId()));
        return list;
    }

    public QuestDefinition getQuest(String id) {
        if (id == null) return null;
        return quests.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public QuestDefinition createQuest(String id) {
        String clean = id.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (clean.isEmpty()) clean = "quest_" + (quests.size() + 1);
        QuestDefinition q = new QuestDefinition(clean);
        quests.put(clean, q);
        save();
        syncTemplateToSql(q);
        return q;
    }

    public boolean deleteQuest(String id) {
        if (id == null) return false;
        String clean = id.trim().toLowerCase(Locale.ROOT);
        QuestDefinition removed = quests.remove(clean);
        if (removed != null) {
            save();
            if (sqlStorage != null && sqlStorage.isEnabled()) {
                sqlStorage.deleteSharedTemplate("quest", clean);
            }
            return true;
        }
        return false;
    }

    public void reloadFromSql() {
        if (sqlStorage == null || !sqlStorage.isEnabled()) return;
        Map<String, String> remote = sqlStorage.loadSharedTemplates("quest");
        for (var entry : remote.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isBlank()) continue;
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new StringReader(entry.getValue()));
            QuestDefinition q = parseQuestSection(entry.getKey(), y);
            quests.put(q.getId(), q);
        }
    }

    private Map<String, PlayerQuestState> getPlayerMap(UUID uuid) {
        return progressCache.computeIfAbsent(uuid, id -> {
            Map<String, PlayerQuestState> map = new ConcurrentHashMap<>();
            if (sqlStorage != null && sqlStorage.isEnabled()) {
                for (SqlStorage.QuestProgressRecord rec : sqlStorage.loadPlayerQuests(id)) {
                    PlayerQuestState st = new PlayerQuestState();
                    st.status = rec.status();
                    st.progress = rec.progress();
                    st.completedCount = rec.completedCount();
                    st.completedAt = rec.completedAt();
                    st.updatedAt = rec.updatedAt();
                    map.put(rec.questId().toLowerCase(Locale.ROOT), st);
                }
            }
            return map;
        });
    }

    private void savePlayerQuestState(UUID uuid, String questId, PlayerQuestState st) {
        st.updatedAt = System.currentTimeMillis();
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            sqlStorage.saveQuestProgress(new SqlStorage.QuestProgressRecord(
                    uuid.toString(), questId, st.status, st.progress, st.completedCount, st.completedAt, st.updatedAt));
        }
    }

    public void interactWithNpc(Player player, NpcDefinition npc) {
        String npcName = npc.getDisplayName();
        player.sendMessage(Component.text("── ", NamedTextColor.DARK_GRAY)
                .append(TextUtil.parse(npcName))
                .append(Component.text(" ──", NamedTextColor.DARK_GRAY)));

        for (String line : npc.getGreetingLines()) {
            player.sendMessage(TextUtil.parse(line.replace("{player}", player.getName())));
        }

        QuestDefinition q = (npc.getQuestId() != null && !npc.getQuestId().isBlank()) ? getQuest(npc.getQuestId()) : null;
        if (q != null) {
            Map<String, PlayerQuestState> pMap = getPlayerMap(player.getUniqueId());
            PlayerQuestState st = pMap.get(q.getId());

            if (st != null && "COMPLETED".equals(st.status)) {
                long cd = q.getCooldownSeconds();
                if (cd < 0) {
                    player.sendMessage(Component.text("✓ You have already completed this story/quest.", NamedTextColor.GRAY));
                } else if (cd > 0 && (System.currentTimeMillis() - st.completedAt) < cd * 1000L) {
                    long remSec = Math.max(1L, ((cd * 1000L) - (System.currentTimeMillis() - st.completedAt)) / 1000L);
                    player.sendMessage(Component.text("⏳ Available again in " + formatDuration(remSec) + ".", NamedTextColor.YELLOW));
                } else {
                    showQuestOffer(player, npc, q);
                }
            } else if (st != null && "ACTIVE".equals(st.status)) {
                if (isReadyToComplete(player, q, st)) {
                    completeQuest(player, q, st);
                } else {
                    player.sendMessage(TextUtil.parse(q.getInProgressDialogue()));
                    player.sendMessage(Component.text("Progress: " + st.progress + "/" + q.getRequiredAmount(), NamedTextColor.AQUA));
                }
            } else {
                showQuestOffer(player, npc, q);
            }
        }

        // Custom branching choices
        List<NpcDefinition.DialogueChoice> choices = npc.getChoices();
        for (int i = 0; i < choices.size(); i++) {
            NpcDefinition.DialogueChoice ch = choices.get(i);
            Component btn = Component.text("  [» " + ch.label() + "]", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .clickEvent(ClickEvent.runCommand("/npc talk " + npc.getId() + " choice:" + i))
                    .hoverEvent(HoverEvent.showText(Component.text("Click to select", NamedTextColor.GRAY)));
            player.sendMessage(btn);
        }
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_AMBIENT, 0.7f, 1.05f);
    }

    private void showQuestOffer(Player player, NpcDefinition npc, QuestDefinition q) {
        for (String line : q.getIntroDialogue()) {
            player.sendMessage(TextUtil.parse(line.replace("{player}", player.getName())));
        }

        if (q.getObjectiveType() == ObjectiveType.STORY_ONLY || q.getObjectiveType() == ObjectiveType.TALK_NPC) {
            Component btn = Component.text("  [» Continue & Claim Reward]", NamedTextColor.GREEN, TextDecoration.BOLD)
                    .clickEvent(ClickEvent.runCommand("/npc talk " + npc.getId() + " quest:" + q.getId()))
                    .hoverEvent(HoverEvent.showText(Component.text(q.getTitle(), NamedTextColor.AQUA)));
            player.sendMessage(btn);
        } else {
            Component btn = Component.text("  [✔ Accept Quest: " + q.getTitle() + "]", NamedTextColor.GREEN, TextDecoration.BOLD)
                    .clickEvent(ClickEvent.runCommand("/npc talk " + npc.getId() + " quest:" + q.getId()))
                    .hoverEvent(HoverEvent.showText(Component.text(q.getDescription(), NamedTextColor.GRAY)));
            player.sendMessage(btn);
        }
    }

    public void handleTalkAction(Player player, NpcDefinition npc, String token) {
        if (token.startsWith("quest:")) {
            String qId = token.substring("quest:".length());
            QuestDefinition q = getQuest(qId);
            if (q == null) return;
            Map<String, PlayerQuestState> pMap = getPlayerMap(player.getUniqueId());
            PlayerQuestState st = pMap.get(q.getId());
            if (st != null && "COMPLETED".equals(st.status)) {
                long cd = q.getCooldownSeconds();
                if (cd < 0 || (cd > 0 && (System.currentTimeMillis() - st.completedAt) < cd * 1000L)) {
                    player.sendMessage(Component.text("This quest is currently on cooldown or already completed.", NamedTextColor.YELLOW));
                    return;
                }
            }
            if (q.getObjectiveType() == ObjectiveType.STORY_ONLY || q.getObjectiveType() == ObjectiveType.TALK_NPC) {
                PlayerQuestState next = st != null ? st : new PlayerQuestState();
                completeQuest(player, q, next);
                return;
            }
            if (st == null || !"ACTIVE".equals(st.status)) {
                PlayerQuestState active = st != null ? st : new PlayerQuestState();
                active.status = "ACTIVE";
                active.progress = 0;
                pMap.put(q.getId(), active);
                savePlayerQuestState(player.getUniqueId(), q.getId(), active);
                player.sendMessage(Component.text("✔ Quest Started: ", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .append(Component.text(q.getTitle(), NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)));
                player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1.0f, 1.1f);
            }
            return;
        }

        if (token.startsWith("choice:")) {
            try {
                int idx = Integer.parseInt(token.substring("choice:".length()));
                if (idx < 0 || idx >= npc.getChoices().size()) return;
                NpcDefinition.DialogueChoice ch = npc.getChoices().get(idx);
                if (ch.responseText() != null && !ch.responseText().isBlank()) {
                    player.sendMessage(TextUtil.parse(ch.responseText().replace("{player}", player.getName())));
                }
                String act = ch.actionType() == null ? "NONE" : ch.actionType().toUpperCase(Locale.ROOT);
                String target = ch.actionTarget() == null ? "" : ch.actionTarget();
                switch (act) {
                    case "START_QUEST" -> handleTalkAction(player, npc, "quest:" + target);
                    case "OPEN_SHOP" -> { if (shopManager != null) shopManager.openShop(player, target); }
                    case "TELEPORT_SERVER" -> NpcManager.sendToVelocityServer(plugin, player, target);
                    case "RUN_COMMAND" -> { if (!target.isBlank()) player.performCommand(target.startsWith("/") ? target.substring(1) : target); }
                    default -> { }
                }
            } catch (NumberFormatException ignored) { }
        }
    }

    private boolean isReadyToComplete(Player player, QuestDefinition q, PlayerQuestState st) {
        return switch (q.getObjectiveType()) {
            case STORY_ONLY, TALK_NPC -> true;
            case KILL_MOB, VISIT_LOCATION -> st.progress >= q.getRequiredAmount();
            case DELIVER_ITEM -> {
                Material mat = Material.matchMaterial(q.getTarget().toUpperCase(Locale.ROOT));
                yield mat != null && countMaterial(player, mat) >= q.getRequiredAmount();
            }
        };
    }

    private void completeQuest(Player player, QuestDefinition q, PlayerQuestState st) {
        if (q.getObjectiveType() == ObjectiveType.DELIVER_ITEM) {
            Material mat = Material.matchMaterial(q.getTarget().toUpperCase(Locale.ROOT));
            if (mat == null || !consumeMaterial(player, mat, q.getRequiredAmount())) {
                player.sendMessage(Component.text("Missing required items to turn in!", NamedTextColor.RED));
                return;
            }
        }
        st.status = "COMPLETED";
        st.progress = q.getRequiredAmount();
        st.completedCount += 1;
        st.completedAt = System.currentTimeMillis();
        getPlayerMap(player.getUniqueId()).put(q.getId(), st);
        savePlayerQuestState(player.getUniqueId(), q.getId(), st);

        if (q.getRewardCoins() > 0) {
            groupManager.addCoins(player, q.getRewardCoins());
        }
        for (ItemStack reward : q.getRewardItems()) {
            if (reward == null || reward.getType() == Material.AIR) continue;
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(reward.clone());
            for (ItemStack drop : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }
        var crateMgr = plugin.getCrateManager();
        if (crateMgr != null) {
            crateMgr.addKeys(player.getUniqueId(), CrateManager.CrateTier.QUEST, 1);
            player.sendMessage("§b✔ Bonus: §f+1 Quest Crate Key §7(open with §e/crates§7)!");
        }
        if (q.getRewardPermission() != null && !q.getRewardPermission().isBlank()) {
            groupManager.addUserPermission(player, q.getRewardPermission());
        }
        if (q.getRewardCommand() != null && !q.getRewardCommand().isBlank()) {
            String cmd = q.getRewardCommand().replace("{player}", player.getName());
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.startsWith("/") ? cmd.substring(1) : cmd);
        }

        player.sendMessage(TextUtil.parse(q.getCompleteDialogue()));
        player.showTitle(Title.title(
                Component.text("Quest Complete!", NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text(q.getTitle() + (q.getRewardCoins() > 0 ? " (+" + q.getRewardCoins() + " Coins)" : ""), NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2), Duration.ofMillis(500))));
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.1f);
        if (achievementManager != null) {
            achievementManager.award(player, "quest_novice");
            achievementManager.checkBalanceMilestones(player);
        }
    }

    private int countMaterial(Player player, Material mat) {
        int count = 0;
        for (ItemStack is : player.getInventory().getStorageContents()) {
            if (is != null && is.getType() == mat) count += is.getAmount();
        }
        return count;
    }

    private boolean consumeMaterial(Player player, Material mat, int amount) {
        if (countMaterial(player, mat) < amount) return false;
        int rem = amount;
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && rem > 0; i++) {
            ItemStack is = contents[i];
            if (is != null && is.getType() == mat) {
                int take = Math.min(rem, is.getAmount());
                is.setAmount(is.getAmount() - take);
                if (is.getAmount() <= 0) contents[i] = null;
                rem -= take;
            }
        }
        player.getInventory().setStorageContents(contents);
        return true;
    }

    @EventHandler
    public void onMobKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        String mobName = event.getEntityType().name();
        Map<String, PlayerQuestState> pMap = getPlayerMap(killer.getUniqueId());
        for (var entry : pMap.entrySet()) {
            PlayerQuestState st = entry.getValue();
            if (!"ACTIVE".equals(st.status)) continue;
            QuestDefinition q = getQuest(entry.getKey());
            if (q == null || q.getObjectiveType() != ObjectiveType.KILL_MOB) continue;
            if (!mobName.equalsIgnoreCase(q.getTarget())) continue;
            if (st.progress < q.getRequiredAmount()) {
                st.progress += 1;
                savePlayerQuestState(killer.getUniqueId(), q.getId(), st);
                killer.sendActionBar(Component.text("⚔ " + q.getTitle() + ": " + st.progress + "/" + q.getRequiredAmount(),
                        st.progress >= q.getRequiredAmount() ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            }
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ())) {
            return;
        }
        Player player = event.getPlayer();
        Map<String, PlayerQuestState> pMap = getPlayerMap(player.getUniqueId());
        for (var entry : pMap.entrySet()) {
            PlayerQuestState st = entry.getValue();
            if (!"ACTIVE".equals(st.status) || st.progress >= 1) continue;
            QuestDefinition q = getQuest(entry.getKey());
            if (q == null || q.getObjectiveType() != ObjectiveType.VISIT_LOCATION) continue;
            String[] parts = q.getTarget().split(":");
            if (parts.length < 4) continue;
            if (!to.getWorld().getName().equalsIgnoreCase(parts[0])) continue;
            try {
                double tx = Double.parseDouble(parts[1]);
                double ty = Double.parseDouble(parts[2]);
                double tz = Double.parseDouble(parts[3]);
                double rad = parts.length >= 5 ? Double.parseDouble(parts[4]) : 5.0;
                if (to.distanceSquared(new Location(to.getWorld(), tx, ty, tz)) <= rad * rad) {
                    st.progress = q.getRequiredAmount();
                    savePlayerQuestState(player.getUniqueId(), q.getId(), st);
                    player.sendActionBar(Component.text("✔ Arrived at " + q.getTitle() + " destination! Return to NPC.", NamedTextColor.GREEN));
                }
            } catch (NumberFormatException ignored) { }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        progressCache.remove(event.getPlayer().getUniqueId());
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> getPlayerMap(event.getPlayer().getUniqueId()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        progressCache.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open /quests.");
            return true;
        }
        MenuNavigation.reset(player);
        openQuestsGui(player);
        return true;
    }

    public void openQuestsGui(Player player) {
        Inventory inv = Bukkit.createInventory(new QuestsHolder(), 54, "§8Quests & Story Log");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        Map<String, PlayerQuestState> pMap = getPlayerMap(player.getUniqueId());
        List<QuestDefinition> all = getAllQuests();
        inv.setItem(4, GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§bYour Quest Journal",
                List.of("§7Total Quests: §f" + all.size(), "§7Talk to Story/Quest NPCs to begin!")));

        for (int i = 0; i < all.size() && i < GuiItemFactory.CONTENT_SLOTS_54.length; i++) {
            QuestDefinition q = all.get(i);
            PlayerQuestState st = pMap.get(q.getId());
            Material mat;
            String stateLabel;
            if (st != null && "ACTIVE".equals(st.status)) {
                mat = Material.CLOCK;
                stateLabel = "§eIn Progress (" + st.progress + "/" + q.getRequiredAmount() + ")";
            } else if (st != null && "COMPLETED".equals(st.status)) {
                mat = Material.EMERALD;
                stateLabel = "§aCompleted (" + st.completedCount + "x)";
            } else {
                mat = Material.BOOK;
                stateLabel = "§bAvailable";
            }

            List<String> lore = new ArrayList<>();
            lore.add("§7" + q.getDescription());
            lore.add("§8──────────────────");
            lore.add("§7Status: " + stateLabel);
            lore.add("§7Objective: §f" + q.getObjectiveType().name() + (q.getTarget().isBlank() ? "" : " (" + q.getTarget() + ")"));
            if (q.getRewardCoins() > 0) lore.add("§7Reward: §e+" + q.getRewardCoins() + " Coins");
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], GuiItemFactory.createItem(mat, "§a" + q.getTitle(), lore));
        }

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onQuestsClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof QuestsHolder)) return;
        event.setCancelled(true);
        if (MenuNavigation.handleBackClick(player, event.getCurrentItem())) return;
        if (event.getSlot() == 49) player.closeInventory();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }

    private static String formatDuration(long sec) {
        if (sec >= 3600) return (sec / 3600) + "h " + ((sec % 3600) / 60) + "m";
        if (sec >= 60) return (sec / 60) + "m " + (sec % 60) + "s";
        return sec + "s";
    }

    private static final class QuestsHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }
}
