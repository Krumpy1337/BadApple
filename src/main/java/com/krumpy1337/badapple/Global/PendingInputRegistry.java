package com.krumpy1337.badapple.Global;

import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * Central registry for active chat prompts and 2FA lock checks so chat/command preprocessors yield cleanly.
 */
public final class PendingInputRegistry {
    private static final List<Predicate<Player>> CHECKS = new CopyOnWriteArrayList<>();

    private PendingInputRegistry() { }

    public static void register(Predicate<Player> check) {
        if (check != null) CHECKS.add(check);
    }

    public static void clear() {
        CHECKS.clear();
    }

    public static boolean hasPendingInput(Player player) {
        if (player == null) return false;
        for (Predicate<Player> check : CHECKS) {
            try {
                if (check.test(player)) return true;
            } catch (Throwable ignored) { }
        }
        return false;
    }

    public static boolean shouldSuppressChatOrDm(Player player) {
        return player != null && (StaffTwoFactorManager.isLocked(player) || hasPendingInput(player));
    }
}
