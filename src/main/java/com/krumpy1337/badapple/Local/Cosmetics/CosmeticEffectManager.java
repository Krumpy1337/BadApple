package com.krumpy1337.badapple.Local.Cosmetics;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanishManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.Locale;

/**
 * Manages scheduled cosmetic effects (trails, particles, wings) for online players.
 */
public final class CosmeticEffectManager {
    private final BadApple plugin;
    private final GroupManager groupManager;

    public CosmeticEffectManager(BadApple plugin) {
        this(plugin, new GroupManager());
    }

    public CosmeticEffectManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.getConfig().getBoolean("cosmetics.enabled", true)) {
                return;
            }
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                        || VanishManager.isVanished(player) || groupManager.isCosmeticsHidden(player)) {
                    continue;
                }
                String active = groupManager.getActiveCosmetic(player);
                if (active == null || active.isEmpty()) {
                    continue;
                }
                int colon = active.indexOf(':');
                if (colon <= 0) continue;

                String type = active.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String style = active.substring(colon + 1).trim().toLowerCase(Locale.ROOT);
                switch (type) {
                    case "trail" -> spawnTrail(player, style);
                    case "particle" -> spawnParticle(player, style);
                    case "wing" -> spawnWings(player, style);
                    default -> { }
                }
            }
        }, 0L, 3L);
    }

    private static final double VIEW_DISTANCE_SQ = 32.0 * 32.0;

    private void spawnForNearbyViewers(Player source, Particle particle, Location loc,
                                       int count, double ox, double oy, double oz, double extra) {
        for (Player viewer : source.getWorld().getPlayers()) {
            if (groupManager.isCosmeticsHidden(viewer)) continue;
            if (viewer.getLocation().distanceSquared(loc) > VIEW_DISTANCE_SQ) continue;
            viewer.spawnParticle(particle, loc, count, ox, oy, oz, extra);
        }
    }

    private void spawnTrail(Player player, String style) {
        Location loc = player.getLocation();
        double yawRad = Math.toRadians(loc.getYaw());
        double backX = Math.sin(yawRad) * 0.35;
        double backZ = -Math.cos(yawRad) * 0.35;
        Location trailLoc = loc.clone().add(backX, 0.25, backZ);

        Particle particle = resolveParticle(style, true);
        spawnForNearbyViewers(player, particle, trailLoc, 4, 0.15, 0.06, 0.15, 0.015);
    }

    private void spawnParticle(Player player, String style) {
        if ("ring_of_fate".equals(style)) {
            spawnRingOfFate(player);
            return;
        }
        Particle particle = resolveParticle(style, false);
        Location loc = player.getLocation().clone().add(0, 0.9, 0);
        spawnForNearbyViewers(player, particle, loc, 8, 0.35, 0.45, 0.35, 0.02);
    }

    private void spawnRingOfFate(Player player) {
        Location base = player.getLocation().clone().add(0, 0.15, 0);
        double angleOffset = (System.currentTimeMillis() / 120.0) % (Math.PI * 2);
        for (int i = 0; i < 12; i++) {
            double angle = angleOffset + (i * Math.PI * 2.0 / 12.0);
            double x = Math.cos(angle) * 0.9;
            double z = Math.sin(angle) * 0.9;
            spawnForNearbyViewers(player, Particle.END_ROD, base.clone().add(x, 0, z), 1, 0, 0, 0, 0);
        }
    }

    private void spawnWings(Player player, String style) {
        Particle wingParticle = resolveWingParticle(style);
        Location loc = player.getLocation();
        double yawRad = Math.toRadians(loc.getYaw());

        // Horizontal-only basis vectors so pitch never tilts or collapses the wings
        Vector forward = new Vector(-Math.sin(yawRad), 0, Math.cos(yawRad)).normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX()).normalize();
        Location origin = loc.clone().add(0, 1.25, 0).subtract(forward.clone().multiply(0.32));

        for (int side : new int[]{-1, 1}) {
            for (int i = 0; i < 10; i++) {
                double t = i / 9.0;
                double out = 0.28 + Math.sin(t * Math.PI * 0.85) * 0.95;
                double lift = (t - 0.35) * 1.15;
                double sweep = -0.15 - (t * 0.25);

                Location point = origin.clone()
                        .add(right.clone().multiply(side * out))
                        .add(0, lift, 0)
                        .add(forward.clone().multiply(sweep));
                spawnForNearbyViewers(player, wingParticle, point, 1, 0, 0, 0, 0);
            }
        }
    }

    private Particle resolveWingParticle(String style) {
        return switch (style) {
            case "staff_wings" -> Particle.END_ROD;
            case "copper_wings" -> Particle.FLAME;
            case "iron_wings" -> Particle.CLOUD;
            case "gold_wings" -> Particle.NOTE;
            case "emerald_wings" -> Particle.HAPPY_VILLAGER;
            case "diamond_wings" -> Particle.ENCHANT;
            default -> Particle.END_ROD;
        };
    }

    private Particle resolveParticle(String style, boolean trailMode) {
        return switch (style) {
            case "staff_glow" -> trailMode ? Particle.END_ROD : Particle.ELECTRIC_SPARK;
            case "arc_prism" -> trailMode ? Particle.ENCHANT : Particle.END_ROD;
            case "ember_run" -> Particle.FLAME;
            case "mist_vapor" -> trailMode ? Particle.CAMPFIRE_COSY_SMOKE : Particle.CLOUD;
            case "gold_dust" -> Particle.NOTE;
            case "emerald_swirl", "emerald_bloom" -> Particle.HAPPY_VILLAGER;
            case "aether_aura" -> Particle.TOTEM_OF_UNDYING;
            case "starfall" -> Particle.CRIT;
            case "spark_burst", "coin_burst" -> Particle.FIREWORK;
            case "crystal_bloom" -> Particle.SCULK_SOUL;
            case "rainbow_rush" -> Particle.SOUL_FIRE_FLAME;
            default -> trailMode ? Particle.END_ROD : Particle.CRIT;
        };
    }
}
