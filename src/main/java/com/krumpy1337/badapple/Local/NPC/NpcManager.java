package com.krumpy1337.badapple.Local.NPC;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages placed NPCs (Mannequin, Villager, Mob + TextDisplay holograms), chunk lifecycle, head-tracking, and interactions.
 */
public final class NpcManager implements Listener {
    private final BadApple plugin;
    private final ShopManager shopManager;
    private final QuestManager questManager;
    private final SetupModeManager setupModeManager;
    private final NamespacedKey npcIdKey;
    private final File file;

    private final Map<String, NpcDefinition> npcs = new ConcurrentHashMap<>();
    private final Map<String, UUID> spawnedBodyUuids = new ConcurrentHashMap<>();
    private final Map<String, UUID> spawnedHoloUuids = new ConcurrentHashMap<>();
    private final Map<UUID, Long> interactDebounce = new ConcurrentHashMap<>();
    private static final Map<String, Collection<ProfileProperty>> SKIN_PROPERTIES_CACHE = new ConcurrentHashMap<>();
    private NpcStudioCommand studioCommand;
    private int headTrackTaskId = -1;

    public static String syntheticProfileName(String npcId) {
        String safe = (npcId == null ? "npc" : npcId).replaceAll("[^a-zA-Z0-9_]", "");
        if (safe.isEmpty()) safe = "npc";
        String hex = Integer.toHexString(safe.hashCode());
        String out = "_ba_" + hex;
        return out.length() > 16 ? out.substring(0, 16) : out;
    }

    public static ResolvableProfile buildIsolatedNpcProfile(String npcId, Collection<ProfileProperty> properties) {
        UUID npcUuid = UUID.nameUUIDFromBytes(("badapple-npc:" + (npcId == null ? "npc" : npcId)).getBytes(StandardCharsets.UTF_8));
        var builder = ResolvableProfile.resolvableProfile()
                .uuid(npcUuid)
                .name(syntheticProfileName(npcId));
        if (properties != null && !properties.isEmpty()) {
            builder.addProperties(properties);
        }
        return builder.build();
    }

    public boolean isNpcEntity(Entity entity) {
        return readNpcId(entity) != null;
    }

    public void ensureVisibleTo(Player viewer) {
        if (viewer == null || !viewer.isOnline()) return;
        for (UUID id : spawnedBodyUuids.values()) {
            Entity e = getLiveEntity(id);
            if (e != null) viewer.showEntity(plugin, e);
        }
        for (UUID id : spawnedHoloUuids.values()) {
            Entity e = getLiveEntity(id);
            if (e != null) viewer.showEntity(plugin, e);
        }
    }

    public NpcManager(BadApple plugin, ShopManager shopManager, QuestManager questManager, SetupModeManager setupModeManager) {
        this.plugin = plugin;
        this.shopManager = shopManager;
        this.questManager = questManager;
        this.setupModeManager = setupModeManager;
        this.npcIdKey = new NamespacedKey(plugin, "badapple_npc_id");
        this.file = new File(plugin.getDataFolder(), "npcs.yml");
    }

    public void setStudioCommand(NpcStudioCommand studioCommand) {
        this.studioCommand = studioCommand;
    }

    public void loadAndSpawnAll() {
        npcs.clear();
        if (file.isFile()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection root = yaml.getConfigurationSection("npcs");
            if (root != null) {
                for (String id : root.getKeys(false)) {
                    ConfigurationSection sec = root.getConfigurationSection(id);
                    if (sec == null) continue;
                    NpcDefinition def = readNpcSection(id, sec);
                    npcs.put(def.getId(), def);
                }
            }
        }

        for (NpcDefinition def : npcs.values()) {
            spawnNpc(def);
        }

        if (headTrackTaskId == -1) {
            headTrackTaskId = Bukkit.getScheduler().runTaskTimer(plugin, this::tickHeadTracking, 10L, 4L).getTaskId();
        }
    }

    public void shutdown() {
        if (headTrackTaskId != -1) {
            Bukkit.getScheduler().cancelTask(headTrackTaskId);
            headTrackTaskId = -1;
        }
        for (String id : new ArrayList<>(npcs.keySet())) {
            despawnNpc(id);
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (NpcDefinition def : npcs.values()) {
            ConfigurationSection sec = yaml.createSection("npcs." + def.getId());
            sec.set("displayName", def.getDisplayName());
            sec.set("subtitle", def.getSubtitle());
            sec.set("world", def.getWorldName());
            sec.set("x", def.getX());
            sec.set("y", def.getY());
            sec.set("z", def.getZ());
            sec.set("yaw", def.getYaw());
            sec.set("pitch", def.getPitch());
            sec.set("visualType", def.getVisualType().name());
            sec.set("skinName", def.getSkinName());
            sec.set("villagerProfession", def.getVillagerProfession());
            sec.set("villagerBiome", def.getVillagerBiome());
            sec.set("mobType", def.getMobType());
            sec.set("lookAtPlayer", def.isLookAtPlayer());
            sec.set("equipment.mainHand", def.getMainHand());
            sec.set("equipment.offHand", def.getOffHand());
            sec.set("equipment.helmet", def.getHelmet());
            sec.set("equipment.chestplate", def.getChestplate());
            sec.set("equipment.leggings", def.getLeggings());
            sec.set("equipment.boots", def.getBoots());
            sec.set("role", def.getRole().name());
            sec.set("shopId", def.getShopId());
            sec.set("questId", def.getQuestId());
            sec.set("greetingLines", def.getGreetingLines());
            ConfigurationSection chSec = sec.createSection("choices");
            for (int i = 0; i < def.getChoices().size(); i++) {
                NpcDefinition.DialogueChoice ch = def.getChoices().get(i);
                ConfigurationSection cs = chSec.createSection(String.valueOf(i));
                cs.set("label", ch.label());
                cs.set("responseText", ch.responseText());
                cs.set("actionType", ch.actionType());
                cs.set("actionTarget", ch.actionTarget());
            }
            sec.set("targetServer", def.getTargetServer());
            sec.set("warp.world", def.getWarpWorld());
            sec.set("warp.x", def.getWarpX());
            sec.set("warp.y", def.getWarpY());
            sec.set("warp.z", def.getWarpZ());
            sec.set("warp.yaw", def.getWarpYaw());
            sec.set("warp.pitch", def.getWarpPitch());
            sec.set("actionType", def.getActionType());
            sec.set("actionValue", def.getActionValue());
        }
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ignored) { }
    }

    private NpcDefinition readNpcSection(String id, ConfigurationSection sec) {
        NpcDefinition def = new NpcDefinition(id);
        def.setDisplayName(sec.getString("displayName", "&a" + id));
        def.setSubtitle(sec.getString("subtitle", "&7Right-click to interact"));
        def.setWorldName(sec.getString("world", "world"));
        def.setX(sec.getDouble("x"));
        def.setY(sec.getDouble("y"));
        def.setZ(sec.getDouble("z"));
        def.setYaw((float) sec.getDouble("yaw"));
        def.setPitch((float) sec.getDouble("pitch"));
        try {
            def.setVisualType(NpcDefinition.VisualType.valueOf(sec.getString("visualType", "PLAYER").toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ignored) { }
        def.setSkinName(sec.getString("skinName", "MHF_Villager"));
        def.setVillagerProfession(sec.getString("villagerProfession", "LIBRARIAN"));
        def.setVillagerBiome(sec.getString("villagerBiome", "PLAINS"));
        def.setMobType(sec.getString("mobType", "ALLAY"));
        def.setLookAtPlayer(sec.getBoolean("lookAtPlayer", true));
        def.setMainHand(sec.getItemStack("equipment.mainHand"));
        def.setOffHand(sec.getItemStack("equipment.offHand"));
        def.setHelmet(sec.getItemStack("equipment.helmet"));
        def.setChestplate(sec.getItemStack("equipment.chestplate"));
        def.setLeggings(sec.getItemStack("equipment.leggings"));
        def.setBoots(sec.getItemStack("equipment.boots"));
        try {
            def.setRole(NpcDefinition.NpcRole.valueOf(sec.getString("role", "SHOPKEEPER").toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ignored) { }
        def.setShopId(sec.getString("shopId", "general_store"));
        def.setQuestId(sec.getString("questId", ""));
        def.setGreetingLines(sec.getStringList("greetingLines"));
        ConfigurationSection chSec = sec.getConfigurationSection("choices");
        if (chSec != null) {
            List<NpcDefinition.DialogueChoice> choices = new ArrayList<>();
            for (String k : chSec.getKeys(false)) {
                ConfigurationSection cs = chSec.getConfigurationSection(k);
                if (cs == null) continue;
                choices.add(new NpcDefinition.DialogueChoice(
                        cs.getString("label", "Continue"),
                        cs.getString("responseText", ""),
                        cs.getString("actionType", "NONE"),
                        cs.getString("actionTarget", "")));
            }
            def.setChoices(choices);
        }
        def.setTargetServer(sec.getString("targetServer", ""));
        def.setWarpWorld(sec.getString("warp.world", ""));
        def.setWarpX(sec.getDouble("warp.x"));
        def.setWarpY(sec.getDouble("warp.y"));
        def.setWarpZ(sec.getDouble("warp.z"));
        def.setWarpYaw((float) sec.getDouble("warp.yaw"));
        def.setWarpPitch((float) sec.getDouble("warp.pitch"));
        def.setActionType(sec.getString("actionType", "OPEN_MENU"));
        def.setActionValue(sec.getString("actionValue", ""));
        return def;
    }

    public List<NpcDefinition> getAllNpcs() {
        List<NpcDefinition> list = new ArrayList<>(npcs.values());
        list.sort((a, b) -> a.getId().compareToIgnoreCase(b.getId()));
        return list;
    }

    public List<NpcDefinition> getNpcsInWorld(String worldName) {
        List<NpcDefinition> list = new ArrayList<>();
        for (NpcDefinition def : getAllNpcs()) {
            if (worldName.equalsIgnoreCase(def.getWorldName())) list.add(def);
        }
        return list;
    }

    public NpcDefinition getNpc(String id) {
        return id == null ? null : npcs.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public NpcDefinition createNpcAt(Location loc, NpcDefinition.NpcRole role) {
        String base = switch (role) {
            case SHOPKEEPER -> "shop";
            case QUEST_STORY -> "story";
            case TELEPORTER -> "warp";
            case ACTION -> "npc";
        };
        int idx = 1;
        while (npcs.containsKey(base + "_" + idx)) idx++;
        return createNpcAt(base + "_" + idx, loc, role);
    }

    public NpcDefinition createNpcAt(String requestedId, Location loc, NpcDefinition.NpcRole role) {
        String clean = requestedId.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (clean.isEmpty()) clean = "npc_" + (npcs.size() + 1);
        NpcDefinition def = new NpcDefinition(clean);
        def.setWorldName(loc.getWorld().getName());
        def.setX(loc.getX());
        def.setY(loc.getY());
        def.setZ(loc.getZ());
        def.setYaw(loc.getYaw());
        def.setPitch(loc.getPitch());
        def.setRole(role);
        switch (role) {
            case SHOPKEEPER -> {
                def.setDisplayName("&6&lMerchant");
                def.setSubtitle("&eClick to open Shop");
                def.setShopId("general_store");
            }
            case QUEST_STORY -> {
                def.setDisplayName("&b&lStory Guide");
                def.setSubtitle("&eClick to talk");
                def.setQuestId("welcome_guide");
            }
            case TELEPORTER -> {
                def.setDisplayName("&a&lServer Guide");
                def.setSubtitle("&eClick to travel");
                def.setTargetServer("smp");
            }
            case ACTION -> {
                def.setDisplayName("&d&lCosmetics Helper");
                def.setSubtitle("&eClick to interact");
                def.setActionType("OPEN_MENU");
                def.setActionValue("cosmetics");
            }
        }
        npcs.put(def.getId(), def);
        save();
        spawnNpc(def);
        return def;
    }

    public void moveNpc(NpcDefinition def, Location loc) {
        def.setWorldName(loc.getWorld().getName());
        def.setX(loc.getX());
        def.setY(loc.getY());
        def.setZ(loc.getZ());
        def.setYaw(loc.getYaw());
        def.setPitch(loc.getPitch());
        save();
        spawnNpc(def);
    }

    public void rotateNpc(NpcDefinition def, float yaw, float pitch) {
        def.setYaw(yaw);
        def.setPitch(pitch);
        save();
        Entity body = getLiveEntity(spawnedBodyUuids.get(def.getId()));
        if (body != null) body.setRotation(yaw, pitch);
    }

    public boolean deleteNpc(String id) {
        if (id == null) return false;
        String clean = id.trim().toLowerCase(Locale.ROOT);
        despawnNpc(clean);
        NpcDefinition removed = npcs.remove(clean);
        if (removed != null) {
            save();
            return true;
        }
        return false;
    }

    public void despawnNpc(String id) {
        Entity body = getLiveEntity(spawnedBodyUuids.remove(id));
        if (body != null) body.remove();
        Entity holo = getLiveEntity(spawnedHoloUuids.remove(id));
        if (holo != null) holo.remove();
    }

    public void spawnNpc(NpcDefinition def) {
        despawnNpc(def.getId());
        if (def.getWorldName() == null || def.getWorldName().isBlank()) return;
        World world = Bukkit.getWorld(def.getWorldName());
        if (world == null) return;
        int cx = (int) Math.floor(def.getX()) >> 4;
        int cz = (int) Math.floor(def.getZ()) >> 4;
        if (!world.isChunkLoaded(cx, cz)) return;

        // Clean any orphaned PDC-tagged entities for this id in the chunk
        for (Entity e : world.getChunkAt(cx, cz).getEntities()) {
            String tag = e.getPersistentDataContainer().get(npcIdKey, PersistentDataType.STRING);
            if (def.getId().equals(tag)) e.remove();
        }

        Location loc = new Location(world, def.getX(), def.getY(), def.getZ(), def.getYaw(), def.getPitch());
        LivingEntity body;
        switch (def.getVisualType()) {
            case PLAYER -> {
                Mannequin m = world.spawn(loc, Mannequin.class, ent -> {
                    ent.setImmovable(true);
                    ent.setInvulnerable(true);
                    ent.setSilent(true);
                    ent.setGravity(false);
                    ent.setAI(false);
                    ent.setInvisible(false);
                    ent.clearActivePotionEffects();
                    ent.setRemoveWhenFarAway(false);
                    ent.setPersistent(false);
                    ent.setCustomNameVisible(false);
                    ent.setDescription(null);
                    ent.getPersistentDataContainer().set(npcIdKey, PersistentDataType.STRING, def.getId());
                    String skinKey = def.getSkinName() == null ? "" : def.getSkinName().trim().toLowerCase(Locale.ROOT);
                    Collection<ProfileProperty> cached = skinKey.isEmpty() ? null : SKIN_PROPERTIES_CACHE.get(skinKey);
                    if (cached != null) {
                        ent.setProfile(buildIsolatedNpcProfile(def.getId(), cached));
                    }
                    applyEquipment(ent.getEquipment(), def);
                });
                resolveSkinAsync(m.getUniqueId(), def.getId(), def.getSkinName());
                body = m;
            }
            case VILLAGER -> body = world.spawn(loc, Villager.class, v -> {
                v.setAI(false);
                v.setInvulnerable(true);
                v.setSilent(true);
                v.setGravity(false);
                v.setInvisible(false);
                v.clearActivePotionEffects();
                v.setCollidable(false);
                v.setRemoveWhenFarAway(false);
                v.setPersistent(false);
                v.setCustomNameVisible(false);
                v.getPersistentDataContainer().set(npcIdKey, PersistentDataType.STRING, def.getId());
                var prof = Registry.VILLAGER_PROFESSION.get(NamespacedKey.minecraft(def.getVillagerProfession().toLowerCase(Locale.ROOT)));
                if (prof != null) v.setProfession(prof);
                var biome = Registry.VILLAGER_TYPE.get(NamespacedKey.minecraft(def.getVillagerBiome().toLowerCase(Locale.ROOT)));
                if (biome != null) v.setVillagerType(biome);
            });
            case MOB -> {
                EntityType et = EntityType.ALLAY;
                try {
                    EntityType parsed = EntityType.valueOf(def.getMobType().toUpperCase(Locale.ROOT));
                    if (parsed.getEntityClass() != null && LivingEntity.class.isAssignableFrom(parsed.getEntityClass())) {
                        et = parsed;
                    }
                } catch (IllegalArgumentException ignored) { }
                @SuppressWarnings("unchecked")
                Class<? extends LivingEntity> clazz = (Class<? extends LivingEntity>) et.getEntityClass();
                body = world.spawn(loc, clazz, mob -> {
                    mob.setAI(false);
                    mob.setInvulnerable(true);
                    mob.setSilent(true);
                    mob.setGravity(false);
                    mob.setInvisible(false);
                    mob.clearActivePotionEffects();
                    mob.setCollidable(false);
                    mob.setRemoveWhenFarAway(false);
                    mob.setPersistent(false);
                    mob.setCustomNameVisible(false);
                    mob.getPersistentDataContainer().set(npcIdKey, PersistentDataType.STRING, def.getId());
                    applyEquipment(mob.getEquipment(), def);
                });
            }
            default -> { return; }
        }

        spawnedBodyUuids.put(def.getId(), body.getUniqueId());

        Location holoLoc = loc.clone().add(0.0, body.getHeight() + 0.35, 0.0);
        TextDisplay holo = world.spawn(holoLoc, TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setSeeThrough(false);
            td.setTextOpacity((byte) -1);
            td.setPersistent(false);
            td.getPersistentDataContainer().set(npcIdKey, PersistentDataType.STRING, def.getId());
            Component title = TextUtil.parse(def.getDisplayName());
            if (def.getSubtitle() != null && !def.getSubtitle().isBlank()) {
                title = title.append(Component.newline()).append(TextUtil.parse(def.getSubtitle()));
            }
            td.text(title);
        });
        spawnedHoloUuids.put(def.getId(), holo.getUniqueId());
    }

    private void resolveSkinAsync(UUID entityUuid, String npcId, String skinName) {
        if (skinName == null || skinName.isBlank()) return;
        String skinKey = skinName.trim().toLowerCase(Locale.ROOT);
        if (SKIN_PROPERTIES_CACHE.containsKey(skinKey)) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                PlayerProfile profile = Bukkit.createProfile(skinName);
                profile.complete(true);
                if (!profile.hasTextures()) return;
                List<ProfileProperty> props = new ArrayList<>(profile.getProperties());
                SKIN_PROPERTIES_CACHE.put(skinKey, props);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Entity ent = Bukkit.getEntity(entityUuid);
                    if (ent instanceof Mannequin m && m.isValid()) {
                        m.setProfile(buildIsolatedNpcProfile(npcId, props));
                    }
                });
            } catch (Exception ignored) { }
        });
    }

    private void applyEquipment(EntityEquipment eq, NpcDefinition def) {
        if (eq == null) return;
        eq.setItemInMainHand(def.getMainHand());
        eq.setItemInOffHand(def.getOffHand());
        eq.setHelmet(def.getHelmet());
        eq.setChestplate(def.getChestplate());
        eq.setLeggings(def.getLeggings());
        eq.setBoots(def.getBoots());
    }

    private Entity getLiveEntity(UUID uuid) {
        if (uuid == null) return null;
        Entity e = Bukkit.getEntity(uuid);
        return (e != null && e.isValid()) ? e : null;
    }

    private void tickHeadTracking() {
        for (NpcDefinition def : npcs.values()) {
            if (!def.isLookAtPlayer()) continue;
            Entity body = getLiveEntity(spawnedBodyUuids.get(def.getId()));
            if (body == null) continue;
            Location bLoc = body.getLocation();
            Player nearest = null;
            double bestDistSq = 49.0; // 7 blocks
            for (Player p : bLoc.getWorld().getPlayers()) {
                if (VanishManager.isVanished(p)) continue;
                double d2 = p.getLocation().distanceSquared(bLoc);
                if (d2 < bestDistSq) {
                    bestDistSq = d2;
                    nearest = p;
                }
            }
            if (nearest != null) {
                Location target = nearest.getEyeLocation();
                Location from = body instanceof LivingEntity le ? le.getEyeLocation() : bLoc;
                double dx = target.getX() - from.getX();
                double dy = target.getY() - from.getY();
                double dz = target.getZ() - from.getZ();
                double horiz = Math.sqrt(dx * dx + dz * dz);
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.01, horiz)));
                body.setRotation(yaw, Math.max(-45f, Math.min(45f, pitch)));
            }
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        String worldName = event.getWorld().getName();
        int cx = event.getChunk().getX();
        int cz = event.getChunk().getZ();
        for (NpcDefinition def : npcs.values()) {
            if (!worldName.equalsIgnoreCase(def.getWorldName())) continue;
            if (((int) Math.floor(def.getX()) >> 4) == cx && ((int) Math.floor(def.getZ()) >> 4) == cz) {
                if (getLiveEntity(spawnedBodyUuids.get(def.getId())) == null) {
                    spawnNpc(def);
                }
            }
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        String worldName = event.getWorld().getName();
        int cx = event.getChunk().getX();
        int cz = event.getChunk().getZ();
        for (NpcDefinition def : npcs.values()) {
            if (!worldName.equalsIgnoreCase(def.getWorldName())) continue;
            if (((int) Math.floor(def.getX()) >> 4) == cx && ((int) Math.floor(def.getZ()) >> 4) == cz) {
                despawnNpc(def.getId());
            }
        }
    }

    private String readNpcId(Entity entity) {
        if (entity == null) return null;
        return entity.getPersistentDataContainer().get(npcIdKey, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (readNpcId(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCombust(EntityCombustEvent event) {
        if (readNpcId(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTarget(EntityTargetEvent event) {
        if (readNpcId(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        String id = readNpcId(event.getEntity());
        if (id == null) return;
        event.setCancelled(true);
        if (event.getDamager() instanceof Player player) {
            NpcDefinition def = getNpc(id);
            if (def != null) handleClick(player, def, true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        String id = readNpcId(event.getRightClicked());
        if (id == null) return;
        event.setCancelled(true);
        NpcDefinition def = getNpc(id);
        if (def != null) handleClick(event.getPlayer(), def, false);
    }

    private void handleClick(Player player, NpcDefinition def, boolean leftClick) {
        long now = System.currentTimeMillis();
        long prev = interactDebounce.getOrDefault(player.getUniqueId(), 0L);
        if (now - prev < 250L) return;
        interactDebounce.put(player.getUniqueId(), now);

        if (SetupModeManager.isInSetup(player)) {
            String tool = setupModeManager.readToolId(player.getInventory().getItemInMainHand());
            if ("move".equals(tool) && leftClick) {
                setupModeManager.selectNpc(player, def.getId());
                return;
            }
            if ("edit".equals(tool)) {
                if (!leftClick && player.isSneaking()) {
                    deleteNpc(def.getId());
                    player.sendMessage("§cDeleted NPC §f'" + def.getId() + "'§c.");
                    return;
                }
                if (studioCommand != null) {
                    studioCommand.openNpcEditor(player, def);
                }
                return;
            }
        }

        switch (def.getRole()) {
            case SHOPKEEPER -> shopManager.openShop(player, def.getShopId());
            case QUEST_STORY -> questManager.interactWithNpc(player, def);
            case TELEPORTER -> {
                if (def.getTargetServer() != null && !def.getTargetServer().isBlank()) {
                    sendToVelocityServer(plugin, player, def.getTargetServer());
                } else if (def.getWarpWorld() != null && !def.getWarpWorld().isBlank()) {
                    World w = Bukkit.getWorld(def.getWarpWorld());
                    if (w != null) {
                        player.teleport(new Location(w, def.getWarpX(), def.getWarpY(), def.getWarpZ(), def.getWarpYaw(), def.getWarpPitch()));
                    } else {
                        player.sendMessage("§cDestination world '" + def.getWarpWorld() + "' is not loaded.");
                    }
                } else {
                    player.sendMessage("§eThis Teleporter NPC has no destination set yet.");
                }
            }
            case ACTION -> executeNpcAction(player, def);
        }
    }

    private void executeNpcAction(Player player, NpcDefinition def) {
        String type = def.getActionType();
        String val = def.getActionValue() == null ? "" : def.getActionValue().replace("{player}", player.getName());
        if (val.isBlank()) {
            player.sendMessage("§eThis NPC has no action configured yet.");
            return;
        }
        switch (type) {
            case "PLAYER_COMMAND" -> player.performCommand(val.startsWith("/") ? val.substring(1) : val);
            case "CONSOLE_COMMAND" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), val.startsWith("/") ? val.substring(1) : val);
            case "SEND_TITLE" -> player.showTitle(Title.title(
                    TextUtil.parse(val),
                    Component.empty(),
                    Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2), Duration.ofMillis(500))));
            default -> {
                String cmd = switch (val.toLowerCase(Locale.ROOT)) {
                    case "cosmetics" -> "cosmetics";
                    case "compass" -> "compass";
                    case "quests" -> "quests";
                    case "baltop" -> "baltop";
                    default -> val.startsWith("/") ? val.substring(1) : val;
                };
                player.performCommand(cmd);
            }
        }
    }

    public static void sendToVelocityServer(BadApple plugin, Player player, String serverName) {
        if (serverName == null || serverName.isBlank()) return;
        plugin.enableVelocityIntegration();
        try (ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(b)) {
            out.writeUTF("Connect");
            out.writeUTF(serverName.trim());
            player.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
            player.sendMessage("§aConnecting you to §e" + serverName + "§a...");
        } catch (IOException e) {
            player.sendMessage("§cFailed to connect to " + serverName + ".");
        }
    }
}
