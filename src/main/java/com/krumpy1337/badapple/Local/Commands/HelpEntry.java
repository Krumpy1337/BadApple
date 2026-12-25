package com.krumpy1337.badapple.Local.Commands;

public record HelpEntry(
        String command,
        String usage,
        String description,
        String permissionNode,
        String category,
        boolean requiresVelocity
) {}
