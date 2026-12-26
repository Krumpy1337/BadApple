package com.krumpy1337.badapple.Local.Minigames;

/**
 * Built-in minigame modes supported by the BadApple Minigames Builder.
 */
public enum MinigameMode {
    FFA("Free For All", "First or highest kills wins; instant arena respawn."),
    LMS("Last Man Standing", "Last surviving player in the arena wins."),
    KOTH("King of the Hill", "Hold the hill zone to reach 30 points first."),
    SPLEEF("Spleef", "Break blocks beneath opponents; arenas auto-reset."),
    PARKOUR("Parkour", "Race from spawn to the goal point first.");

    private final String displayName;
    private final String description;

    MinigameMode(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() { return displayName; }
    public String getDescription() { return description; }

    public MinigameMode next() {
        MinigameMode[] vals = values();
        return vals[(ordinal() + 1) % vals.length];
    }
}
