package com.krumpy1337.badapple.Local.Permissions;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages runtime permission attachments for players using a single batched group Permission node.
 */
public class PermissionManager {
    private static final Map<UUID, PermissionAttachment> ATTACHMENTS = new HashMap<>();
    private static final Set<String> SIDE_EFFECT_PERMS = Set.of(
            "essentials.silentjoin.vanish", "essentials.silentjoin", "vanish.silentjoin", "vanish.joinvanished"
    );
    private static final Set<String> VANILLA_OP_PERMS = Set.of(
            "minecraft.command.op", "minecraft.command.deop",
            "bukkit.command.op", "bukkit.command.op.give", "bukkit.command.op.take"
    );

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
        boolean locked2fa = StaffTwoFactorManager.isLocked(player);
        boolean testing = !locked2fa && groupManager.isTesting(player);
        boolean ghostOwner = !locked2fa && !testing && groupManager.isServerOwner(player);
        String groupName = locked2fa ? "Copper" : groupManager.getGroup(player);

        List<String> effectivePerms = groupManager.getPermissions(groupName);
        boolean targetHasWildcard = ghostOwner;
        if (!targetHasWildcard) {
            for (String perm : effectivePerms) {
                if (perm != null && "*".equals(perm.trim())) {
                    targetHasWildcard = true;
                    break;
                }
            }
        }
        OpStateManager.syncOpState(player, locked2fa || (testing && !targetHasWildcard));

        PermissionAttachment attachment = fetchPlayer(player.getUniqueId());
        if (attachment == null) {
            return;
        }

        if (locked2fa) {
            attachment.setPermission("badapple.cosmetics", true);
            attachment.setPermission("badapple.2fa", true);
            player.recalculatePermissions();
            try { player.updateCommands(); } catch (Throwable ignored) { }
            VerboseLogger.log("PERM", "Applied 2FA-locked minimal permissions to " + player.getName());
            return;
        }

        String groupKey = (groupName == null || groupName.isBlank())
                ? "default"
                : groupName.trim().toLowerCase(Locale.ROOT);
        String groupNode = "badapple.group." + groupKey;

        Map<String, Boolean> children = new LinkedHashMap<>();
        expandPermissionsInto(effectivePerms, children);
        if (groupName != null && groupName.equalsIgnoreCase("Diamond")) {
            children.put("badapple.nickname", Boolean.TRUE);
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
        if (testing) {
            attachment.setPermission("badapple.testing", true);
        } else {
            Map<String, Boolean> expandedUserPerms = new LinkedHashMap<>();
            expandPermissionsInto(groupManager.getUserPermissions(player), expandedUserPerms);
            if (ghostOwner) {
                expandPermissionsInto(List.of("*", "badapple.*"), expandedUserPerms);
            }
            for (var entry : expandedUserPerms.entrySet()) {
                attachment.setPermission(entry.getKey(), entry.getValue());
            }
        }

        player.recalculatePermissions();
        try { player.updateCommands(); } catch (Throwable ignored) { }
        VerboseLogger.log("PERM", "Applied permissions for " + player.getName()
                + " (group=" + groupName + ", testing=" + testing + ", ghostOwner=" + ghostOwner + ", nodes=" + children.size() + ")");
    }

    private static void expandPermissionsInto(Collection<String> configuredNodes, Map<String, Boolean> out) {
        if (configuredNodes == null || configuredNodes.isEmpty()) return;
        boolean globalWildcard = false;
        boolean badappleWildcard = false;
        List<String> wildcardPrefixes = new ArrayList<>();

        for (String permission : configuredNodes) {
            if (permission == null || permission.trim().isEmpty()) continue;
            String trimmed = permission.trim();
            out.put(trimmed, Boolean.TRUE);
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if ("*".equals(lower)) {
                globalWildcard = true;
            } else if ("badapple.*".equals(lower)) {
                badappleWildcard = true;
                wildcardPrefixes.add("badapple.");
            } else if (lower.endsWith(".*") && lower.length() > 2) {
                wildcardPrefixes.add(lower.substring(0, lower.length() - 1));
            }
        }

        if (globalWildcard || badappleWildcard) {
            for (String node : GroupConfig.ALL_BADAPPLE_PERMISSIONS) {
                out.put(node, Boolean.TRUE);
            }
        }

        if ((globalWildcard || !wildcardPrefixes.isEmpty()) && Bukkit.getPluginManager() != null) {
            boolean allowOpPerms = VanillaOpManager.isVanillaOpAllowed();
            for (Permission reg : Bukkit.getPluginManager().getPermissions()) {
                String name = reg.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith("badapple.group.")) continue;
                if (SIDE_EFFECT_PERMS.contains(lower)) continue;
                if (!allowOpPerms && VANILLA_OP_PERMS.contains(lower)) continue;
                if (globalWildcard) {
                    out.put(name, Boolean.TRUE);
                } else {
                    for (String pfx : wildcardPrefixes) {
                        if (lower.startsWith(pfx)) {
                            out.put(name, Boolean.TRUE);
                            break;
                        }
                    }
                }
            }
        }
    }
}
