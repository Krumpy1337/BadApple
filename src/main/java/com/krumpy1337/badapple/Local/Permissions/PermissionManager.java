package com.krumpy1337.badapple.Local.Permissions;

import com.krumpy1337.badapple.BadApple;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Manages runtime permission attachments for players using a single batched group Permission node.
 */
public class PermissionManager {
    private static final Map<UUID, PermissionAttachment> ATTACHMENTS = new HashMap<>();

    public static PermissionAttachment fetchPlayer(UUID uuid) {
        Plugin plugin = BadApple.getPlugin(BadApple.class);
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) {
            return null;
        }

        PermissionAttachment attachment = ATTACHMENTS.get(uuid);
        if (attachment == null) {
            attachment = player.addAttachment(plugin);
            ATTACHMENTS.put(uuid, attachment);
        }
        return attachment;
    }

    public static void addPermission(UUID uuid, String permission) {
        PermissionAttachment permissionAttachment = fetchPlayer(uuid);
        if (permissionAttachment != null) {
            permissionAttachment.setPermission(permission, true);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.recalculatePermissions();
            }
        }
    }

    public static void removePermission(UUID uuid, String permission) {
        PermissionAttachment permissionAttachment = fetchPlayer(uuid);
        if (permissionAttachment != null) {
            permissionAttachment.unsetPermission(permission);
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.recalculatePermissions();
            }
        }
    }

    public static void clearPermissions(Player player) {
        PermissionAttachment attachment = ATTACHMENTS.remove(player.getUniqueId());
        if (attachment != null) {
            player.removeAttachment(attachment);
            player.recalculatePermissions();
        }
    }

    public static void applyGroupPermissions(Player player) {
        PermissionAttachment old = ATTACHMENTS.remove(player.getUniqueId());
        if (old != null) {
            player.removeAttachment(old);
        }

        GroupManager groupManager = new GroupManager();
        String groupName = groupManager.getGroup(player);
        PermissionAttachment attachment = fetchPlayer(player.getUniqueId());
        if (attachment == null) {
            return;
        }

        String groupKey = (groupName == null || groupName.isBlank())
                ? "default"
                : groupName.trim().toLowerCase(Locale.ROOT);
        String groupNode = "badapple.group." + groupKey;

        Map<String, Boolean> children = new LinkedHashMap<>();
        boolean hasWildcard = false;
        for (String permission : groupManager.getPermissions(groupName)) {
            if (permission == null || permission.trim().isEmpty()) continue;
            String trimmed = permission.trim();
            children.put(trimmed, Boolean.TRUE);
            if ("*".equals(trimmed) || "badapple.*".equalsIgnoreCase(trimmed)) {
                hasWildcard = true;
            }
        }
        if (groupName != null && groupName.equalsIgnoreCase("Diamond")) {
            children.put("badapple.nickname", Boolean.TRUE);
        }
        if (hasWildcard) {
            for (String node : GroupConfig.ALL_BADAPPLE_PERMISSIONS) {
                children.put(node, Boolean.TRUE);
            }
        }

        var pm = Bukkit.getPluginManager();
        Permission existingPerm = pm.getPermission(groupNode);
        if (existingPerm != null) {
            existingPerm.getChildren().clear();
            existingPerm.getChildren().putAll(children);
            existingPerm.recalculatePermissibles();
        } else {
            pm.addPermission(new Permission(groupNode, PermissionDefault.FALSE, children));
        }

        attachment.setPermission(groupNode, true);

        boolean userWildcard = false;
        for (String permission : groupManager.getUserPermissions(player)) {
            if (permission == null || permission.trim().isEmpty()) continue;
            String trimmed = permission.trim();
            attachment.setPermission(trimmed, true);
            if ("*".equals(trimmed) || "badapple.*".equalsIgnoreCase(trimmed)) {
                userWildcard = true;
            }
        }
        if (userWildcard) {
            for (String node : GroupConfig.ALL_BADAPPLE_PERMISSIONS) {
                attachment.setPermission(node, true);
            }
        }

        player.recalculatePermissions();
    }
}
