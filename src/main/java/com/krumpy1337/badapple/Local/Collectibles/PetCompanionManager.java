package com.krumpy1337.badapple.Local.Collectibles;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.TextUtil;
import com.krumpy1337.badapple.Local.NPC.SetupModeManager;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Fox;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Spawns and animates custom Lobby Pet / Companion entities that follow their owners smoothly.
 */
public final class PetCompanionManager implements Listener {
    public record PetType(String id, String displayName, Material icon, EntityType entityType,
                          int price, Particle particle, double scale, boolean baby) {}

    public static final List<PetType> PET_TYPES = List.of(
            new PetType("wolf_pup", "Wolf Pup", Material.BONE, EntityType.WOLF, 1200, Particle.HEART, 0.85, true),
            new PetType("allay_sprite", "Allay Sprite", Material.AMETHYST_SHARD, EntityType.ALLAY, 2000, Particle.END_ROD, 1.0, false),
            new PetType("arctic_fox", "Arctic Fox", Material.SNOWBALL, EntityType.FOX, 1800, Particle.SNOWFLAKE, 0.85, true),
            new PetType("mini_golem", "Mini Iron Golem", Material.IRON_BLOCK, EntityType.IRON_GOLEM, 3000, Particle.CRIT, 0.38, false),
            new PetType("breeze_wisp", "Breeze Wisp", Material.WIND_CHARGE, EntityType.BREEZE, 3500, Particle.CLOUD, 0.65, false),
            new PetType("axolotl_pal", "Axolotl Buddy", Material.TROPICAL_FISH_BUCKET, EntityType.AXOLOTL, 1600, Particle.BUBBLE_POP, 0.95, true),
            new PetType("panda_cub", "Panda Cub", Material.BAMBOO, EntityType.PANDA, 2200, Particle.HAPPY_VILLAGER, 0.8, true),
            new PetType("parrot_mate", "Tropical Parrot", Material.FEATHER, EntityType.PARROT, 1500, Particle.NOTE, 1.0, false)
    );

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final NamespacedKey ownerKey;
    private final Map<UUID, UUID> activePetEntities = new ConcurrentHashMap<>();
    private final Map<UUID, PetType> activePetTypes = new ConcurrentHashMap<>();
    private Consumer<Player> onPetInteract;
    private BukkitTask followTask;
    private long tickCounter = 0L;

    public PetCompanionManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.ownerKey = new NamespacedKey(plugin, "badapple_pet_owner");
    }

    public void setOnPetInteract(Consumer<Player> onPetInteract) {
        this.onPetInteract = onPetInteract;
    }

    public PetType findPet(String id) {
        if (id == null || id.isBlank()) return null;
        for (PetType pt : PET_TYPES) {
            if (pt.id().equalsIgnoreCase(id.trim())) return pt;
        }
        return null;
    }

    public boolean isLobbyMode() {
        return plugin.isVelocityProxy()
                && "lobby".equalsIgnoreCase(plugin.getConfig().getString("server.mode", ""));
    }

    public void start() {
        cleanupOrphanPets();
        if (followTask != null) followTask.cancel();
        followTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickPets, 4L, 4L);
    }

    public void shutdown() {
        if (followTask != null) {
            followTask.cancel();
            followTask = null;
        }
        for (UUID owner : List.copyOf(activePetEntities.keySet())) {
            despawn(owner);
        }
        cleanupOrphanPets();
    }

    private void cleanupOrphanPets() {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (e.getPersistentDataContainer().has(ownerKey, PersistentDataType.STRING)) {
                    e.remove();
                }
            }
        }
    }

    public void syncPlayerPet(Player player) {
        if (player == null || !player.isOnline()) return;
        if (!isLobbyMode() || VanishManager.isVanished(player) || SetupModeManager.isInAnySpecialMode(player)) {
            despawn(player.getUniqueId());
            return;
        }
        String petId = groupManager.getActivePet(player);
        PetType type = findPet(petId);
        if (type == null || !groupManager.hasCollectible(player, "pet:" + type.id())) {
            despawn(player.getUniqueId());
            return;
        }
        spawnOrUpdate(player, type);
    }

    public void spawnOrUpdate(Player player, PetType type) {
        if (player == null || !player.isOnline() || type == null) return;
        if (!isLobbyMode() || VanishManager.isVanished(player) || SetupModeManager.isInAnySpecialMode(player)) return;

        despawn(player.getUniqueId());
        Location spawnLoc = computeFollowSpot(player);
        Entity entity = spawnLoc.getWorld().spawnEntity(spawnLoc, type.entityType());
        entity.setPersistent(false);
        entity.setInvulnerable(true);
        entity.setSilent(true);
        entity.setCustomNameVisible(true);
        updateEntityNameplate(player, entity, type);
        entity.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, player.getUniqueId().toString());

        if (entity instanceof LivingEntity living) {
            living.setRemoveWhenFarAway(false);
            living.setCollidable(false);
            living.setAI(true);
            Attribute scaleAttr = Registry.ATTRIBUTE.get(NamespacedKey.minecraft("scale"));
            if (scaleAttr != null) {
                AttributeInstance inst = living.getAttribute(scaleAttr);
                if (inst != null) inst.setBaseValue(type.scale());
            }
        }
        if (entity instanceof Mob mob) {
            mob.setAware(false);
            mob.setTarget(null);
        }
        if (entity instanceof Ageable ageable && type.baby()) {
            ageable.setBaby();
            ageable.setAgeLock(true);
        }
        if (entity instanceof Fox fox && "arctic_fox".equals(type.id())) {
            fox.setFoxType(Fox.Type.SNOW);
        }

        activePetEntities.put(player.getUniqueId(), entity.getUniqueId());
        activePetTypes.put(player.getUniqueId(), type);

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player) && groupManager.isPlayersHidden(viewer)) {
                viewer.hideEntity(plugin, entity);
            }
        }
    }

    public Entity getActivePetEntity(UUID ownerUuid) {
        if (ownerUuid == null) return null;
        UUID entId = activePetEntities.get(ownerUuid);
        if (entId == null) return null;
        Entity ent = Bukkit.getEntity(entId);
        return (ent != null && ent.isValid()) ? ent : null;
    }

    public void updateNameplate(Player player) {
        if (player == null) return;
        UUID entId = activePetEntities.get(player.getUniqueId());
        PetType type = activePetTypes.get(player.getUniqueId());
        if (entId == null || type == null) return;
        Entity ent = Bukkit.getEntity(entId);
        if (ent != null && ent.isValid()) {
            updateEntityNameplate(player, ent, type);
        }
    }

    private void updateEntityNameplate(Player owner, Entity entity, PetType type) {
        String custom = groupManager.getPetCustomName(owner);
        boolean sitting = groupManager.isPetSitting(owner);
        String label = (custom == null || custom.isBlank()) ? type.displayName() : custom;
        String suffix = sitting ? " &7[Sitting]" : "";
        entity.customName(TextUtil.parse("&d" + owner.getName() + "'s &f" + label + suffix));
    }

    public void despawn(UUID ownerUuid) {
        if (ownerUuid == null) return;
        UUID entId = activePetEntities.remove(ownerUuid);
        activePetTypes.remove(ownerUuid);
        if (entId != null) {
            Entity ent = Bukkit.getEntity(entId);
            if (ent != null) ent.remove();
        }
    }

    private Location computeFollowSpot(Player player) {
        Location base = player.getLocation().clone();
        Vector dir = base.getDirection().clone().setY(0);
        if (dir.lengthSquared() < 0.001) dir = new Vector(0, 0, 1);
        dir.normalize();
        Vector side = new Vector(-dir.getZ(), 0, dir.getX()).normalize();
        Location spot = base.clone().subtract(dir.multiply(1.4)).add(side.multiply(1.2));
        spot.setY(base.getY() + 0.1);
        spot.setYaw(base.getYaw());
        spot.setPitch(0f);
        return spot;
    }

    private void tickPets() {
        tickCounter++;
        boolean lobby = isLobbyMode();
        for (UUID ownerId : List.copyOf(activePetEntities.keySet())) {
            Player owner = Bukkit.getPlayer(ownerId);
            UUID entId = activePetEntities.get(ownerId);
            Entity ent = entId == null ? null : Bukkit.getEntity(entId);

            if (!lobby || owner == null || !owner.isOnline()
                    || VanishManager.isVanished(owner) || SetupModeManager.isInAnySpecialMode(owner)) {
                despawn(ownerId);
                continue;
            }
            if (ent == null || !ent.isValid()) {
                PetType pt = activePetTypes.get(ownerId);
                if (pt != null) spawnOrUpdate(owner, pt);
                else despawn(ownerId);
                continue;
            }

            PetType type = activePetTypes.get(ownerId);
            if (tickCounter % 4 == 0 && type != null && !groupManager.isCosmeticsHidden(owner)) {
                ent.getWorld().spawnParticle(type.particle(), ent.getLocation().add(0, 0.7, 0), 2, 0.25, 0.2, 0.25, 0.01);
            }

            if (groupManager.isPetSitting(owner)) {
                ent.setVelocity(new Vector(0, 0, 0));
                continue;
            }

            Location target = computeFollowSpot(owner);
            if (!ent.getWorld().equals(target.getWorld())) {
                ent.teleport(target);
                continue;
            }

            double distSq = ent.getLocation().distanceSquared(target);
            if (distSq > 196.0) {
                ent.teleport(target);
            } else if (distSq > 2.25) {
                Vector delta = target.toVector().subtract(ent.getLocation().toVector());
                double dist = delta.length();
                double step = Math.min(0.45, dist * 0.32);
                Location next = ent.getLocation().clone().add(delta.normalize().multiply(step));
                next.setYaw((float) Math.toDegrees(Math.atan2(-delta.getX(), delta.getZ())));
                next.setPitch(0f);
                ent.teleport(next);
            }
        }
    }

    public boolean isCompanionEntity(Entity entity) {
        return entity != null && entity.getPersistentDataContainer().has(ownerKey, PersistentDataType.STRING);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (isCompanionEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamageBy(EntityDamageByEntityEvent event) {
        if (isCompanionEntity(event.getEntity()) || isCompanionEntity(event.getDamager())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onTarget(EntityTargetEvent event) {
        if (isCompanionEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEntityEvent event) {
        Entity target = event.getRightClicked();
        if (!isCompanionEntity(target)) return;
        event.setCancelled(true);
        String ownerRaw = target.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (ownerRaw != null && ownerRaw.equals(event.getPlayer().getUniqueId().toString())) {
            if (onPetInteract != null) {
                onPetInteract.accept(event.getPlayer());
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        despawn(event.getPlayer().getUniqueId());
    }
}
