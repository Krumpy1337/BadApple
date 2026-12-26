package com.krumpy1337.badapple.Local.Permissions;

import com.krumpy1337.badapple.BadApple;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Crash-safe temporary OP suppression for Staff 2FA locks and /testing group simulation.
 */
public final class OpStateManager {
    private static final Set<UUID> STASHED_OPS = ConcurrentHashMap.newKeySet();
    private static volatile File stashFolder;

    private OpStateManager() {}

    public static void init(BadApple plugin) {
        if (plugin == null) return;
        File folder = new File(plugin.getDataFolder(), "op-stash");
        if (!folder.exists()) folder.mkdirs();
        stashFolder = folder;
    }

    public static boolean isRealOp(Player player) {
        if (player == null || !VanillaOpManager.isVanillaOpAllowed()) return false;
        UUID uuid = player.getUniqueId();
        return player.isOp() || STASHED_OPS.contains(uuid) || hasMarker(uuid);
    }

    public static void clearAllStashes() {
        STASHED_OPS.clear();
        File folder = stashFolder;
        if (folder != null && folder.isDirectory()) {
            File[] files = folder.listFiles((dir, name) -> name.endsWith(".op"));
            if (files != null) {
                for (File f : files) f.delete();
            }
        }
    }

    public static void syncOpState(Player player, boolean suppressOp) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        if (!VanillaOpManager.isVanillaOpAllowed()) {
            STASHED_OPS.remove(uuid);
            deleteMarker(uuid);
            if (player.isOp()) player.setOp(false);
            return;
        }
        if (suppressOp) {
            if (player.isOp()) {
                STASHED_OPS.add(uuid);
                createMarker(uuid);
                player.setOp(false);
            }
        } else {
            boolean wasStashed = STASHED_OPS.remove(uuid);
            boolean hadMarker = deleteMarker(uuid);
            if ((wasStashed || hadMarker) && !player.isOp()) {
                player.setOp(true);
            }
        }
    }

    public static void recoverOnJoin(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        if (!VanillaOpManager.isVanillaOpAllowed()) {
            STASHED_OPS.remove(uuid);
            deleteMarker(uuid);
            if (player.isOp()) player.setOp(false);
            return;
        }
        if (hasMarker(uuid)) {
            STASHED_OPS.add(uuid);
            if (!player.isOp()) {
                player.setOp(true);
            }
            deleteMarker(uuid);
        }
    }

    public static void restoreOnQuit(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        if (!VanillaOpManager.isVanillaOpAllowed()) {
            STASHED_OPS.remove(uuid);
            deleteMarker(uuid);
            if (player.isOp()) player.setOp(false);
            return;
        }
        boolean wasStashed = STASHED_OPS.remove(uuid);
        boolean hadMarker = deleteMarker(uuid);
        if ((wasStashed || hadMarker) && !player.isOp()) {
            player.setOp(true);
        }
    }

    public static void restoreAllOnline() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            restoreOnQuit(p);
        }
    }

    private static File markerFile(UUID uuid) {
        if (stashFolder == null) return null;
        return new File(stashFolder, uuid + ".op");
    }

    private static boolean hasMarker(UUID uuid) {
        File f = markerFile(uuid);
        return f != null && f.isFile();
    }

    private static void createMarker(UUID uuid) {
        File f = markerFile(uuid);
        if (f == null) return;
        try {
            if (!f.exists()) Files.writeString(f.toPath(), "1");
        } catch (IOException ignored) { }
    }

    private static boolean deleteMarker(UUID uuid) {
        File f = markerFile(uuid);
        return f != null && f.exists() && f.delete();
    }
}
