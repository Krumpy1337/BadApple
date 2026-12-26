package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Commands.ServerBioCommand;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.StaffTwoFactorManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class SecurityAndDebugTest {

    @Test
    void twoFactorPinFormatAndHashing() {
        assertTrue(StaffTwoFactorManager.isValidPinFormat("1234"));
        assertTrue(StaffTwoFactorManager.isValidPinFormat("AbCd9988"));
        assertFalse(StaffTwoFactorManager.isValidPinFormat("123"));
        assertFalse(StaffTwoFactorManager.isValidPinFormat("12 34"));
        assertFalse(StaffTwoFactorManager.isValidPinFormat("cancel"));
        assertFalse(StaffTwoFactorManager.isValidPinFormat(""));

        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();
        String h1 = StaffTwoFactorManager.hashPin(u1, "4321");
        String h1Again = StaffTwoFactorManager.hashPin(u1, "4321");
        String h2 = StaffTwoFactorManager.hashPin(u2, "4321");

        assertEquals(64, h1.length());
        assertEquals(h1, h1Again);
        assertNotEquals(h1, h2);
    }

    @Test
    void verboseLoggerRedactsTwoFaCommands() {
        assertEquals("/2fa <REDACTED>", VerboseLogger.redactCommand("/2fa 1234"));
        assertEquals("/twofa <REDACTED>", VerboseLogger.redactCommand("/twofa set 9999"));
        assertEquals("/badapple:2fa <REDACTED>", VerboseLogger.redactCommand("/badapple:2fa change 1111 2222"));
        assertEquals("/testing Copper", VerboseLogger.redactCommand("/testing Copper"));
    }

    @Test
    void verboseLoggerWritesAndTailsFile(@TempDir Path tempDir) throws Exception {
        File logFile = tempDir.resolve("verbose-log.txt").toFile();
        VerboseLogger.initForTest(logFile);
        try {
            VerboseLogger.log("CHAT", "Player1: §aHello");
            VerboseLogger.log("TEST", "Admin entered /testing Copper");
            Thread.sleep(450L);

            List<String> tail = VerboseLogger.tailLines(5);
            assertTrue(tail.size() >= 2);
            assertTrue(tail.stream().anyMatch(l -> l.contains("[CHAT] Player1: Hello")));
            assertTrue(tail.stream().anyMatch(l -> l.contains("[TEST] Admin entered /testing Copper")));

            VerboseLogger.clearLog();
            assertEquals(0, VerboseLogger.tailLines(5).size());
        } finally {
            VerboseLogger.shutdown();
        }
    }

    @Test
    void vanillaOpCommandDetectionAndGroupDefaults() {
        assertTrue(VanillaOpManager.isOpOrDeopCommand("/op 9cx_"));
        assertTrue(VanillaOpManager.isOpOrDeopCommand("/minecraft:op 9cx_"));
        assertTrue(VanillaOpManager.isOpOrDeopCommand("deop 9cx_"));
        assertTrue(VanillaOpManager.isOpOrDeopCommand("/bukkit:deop 9cx_"));
        assertFalse(VanillaOpManager.isOpOrDeopCommand("/open"));
        assertFalse(VanillaOpManager.isOpOrDeopCommand("/group adduser Developer 9cx_"));

        var devPerms = GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Developer");
        assertTrue(devPerms.contains("badapple.dev"));
        assertFalse(devPerms.contains("*"));

        var adminPerms = GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Admin");
        assertTrue(adminPerms.contains("badapple.admin"));
        assertTrue(adminPerms.contains("minecraft.command.gamemode"));
        assertFalse(adminPerms.contains("badapple.dev"));

        var modPerms = GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Mod");
        assertTrue(modPerms.contains("badapple.punish"));
        assertTrue(GroupConfig.DEFAULT_GROUP_PERMISSIONS.get("Support").contains("bukkit.command.tps"));
    }

    @Test
    void noSourceFilesContainUtf8Mojibake() throws Exception {
        Path srcMain = Paths.get("src", "main");
        try (Stream<Path> walk = Files.walk(srcMain)) {
            List<Path> files = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".yml"))
                    .toList();
            assertFalse(files.isEmpty());
            for (Path p : files) {
                String content = Files.readString(p, StandardCharsets.UTF_8);
                assertFalse(content.contains("\u00C2\u00A7"), "Found mojibake in " + p);
                assertFalse(content.contains("\u00C3\u0082"), "Found double-encoded mojibake in " + p);
            }
        }
    }

    @Test
    void serverBioCenteringAndSlotPresets() {
        String centered = ServerBioCommand.centerMotdLine("&aKrumpy Network &c[1.8/26.4]");
        assertTrue(centered.startsWith(" "));
        assertTrue(centered.endsWith("&aKrumpy Network &c[1.8/26.4]"));
        assertEquals(20, ServerBioCommand.nextSlotPreset(200000));
        assertEquals(1000, ServerBioCommand.nextSlotPreset(500));
    }
}
