package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Commands.ModModeManager;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StudioAndModModeTest {

    @Test
    void studioAndModPermissionsAreRegisteredAndAssigned() {
        assertTrue(GroupConfig.ALL_BADAPPLE_PERMISSIONS.contains("badapple.studio"));
        assertTrue(GroupConfig.ALL_BADAPPLE_PERMISSIONS.contains("badapple.modmode"));
        assertTrue(GroupConfig.ALL_BADAPPLE_PERMISSIONS.contains("badapple.freeze"));

        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("JrBuilder").contains("badapple.studio"));
        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Admin").contains("badapple.studio"));
        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Trainee").contains("badapple.modmode"));
        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Trainee").contains("badapple.freeze"));
        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("JrDev").contains("badapple.modmode"));
        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("JrDev").contains("badapple.freeze"));
    }

    @Test
    void frozenPlayerAllowedCommandsAreStrictlyScoped() {
        assertTrue(ModModeManager.isAllowedFrozenCommand("/msg Staff hello"));
        assertTrue(ModModeManager.isAllowedFrozenCommand("/r sorry"));
        assertTrue(ModModeManager.isAllowedFrozenCommand("/reply ok"));
        assertTrue(ModModeManager.isAllowedFrozenCommand("/helpop stuck"));
        assertTrue(ModModeManager.isAllowedFrozenCommand("/tell Admin hi"));

        assertFalse(ModModeManager.isAllowedFrozenCommand("/spawn"));
        assertFalse(ModModeManager.isAllowedFrozenCommand("/home"));
        assertFalse(ModModeManager.isAllowedFrozenCommand("/tpa friend"));
        assertFalse(ModModeManager.isAllowedFrozenCommand("/tp 0 64 0"));
        assertFalse(ModModeManager.isAllowedFrozenCommand("/warp docks"));
        assertFalse(ModModeManager.isAllowedFrozenCommand(""));
        assertFalse(ModModeManager.isAllowedFrozenCommand(null));
    }
}
