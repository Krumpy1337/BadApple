package com.krumpy1337.badapple.Local.Folders;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Creates and verifies the plugin's YAML storage layout. */
public final class SetupFolders {
    private final BadApple plugin;

    public SetupFolders(BadApple plugin) {
        if (plugin == null) {
            throw new IllegalArgumentException("plugin cannot be null");
        }
        this.plugin = plugin;
    }

    public int CreateMainFolder() { return ensureFolder(plugin.getDataFolder()) ? 0 : 1; }

    public int CreateConfigFolder() {
        File folder = new File(plugin.getDataFolder(), "config");
        ensureFolder(folder);
        copyDefaultConfig(folder);
        copyPluginManifest(folder);
        return 0;
    }

    public int CreatePlayersFolder() { ensureFolder(new File(plugin.getDataFolder(), "players")); return 0; }

    public int CreateGroupsFolder() { ensureFolder(new File(plugin.getDataFolder(), "groups")); return 0; }

    public void CreateDefaultGroups() {
        createDefaultGroups();
        createDefaultTracks();
    }

    private boolean ensureFolder(File folder) {
        if (folder.exists()) return true;
        if (folder.mkdirs()) {
            plugin.getLogger().info("Created folder: " + folder.getPath());
            return true;
        }
        plugin.getLogger().warning("Could not create folder: " + folder.getPath());
        return false;
    }

    private void copyDefaultConfig(File folder) {
        File mainConfig = new File(plugin.getDataFolder(), "config.yml");
        File userConfig = new File(folder, "config.yml");
        if (mainConfig.exists() && !userConfig.exists()) {
            try { java.nio.file.Files.copy(mainConfig.toPath(), userConfig.toPath()); }
            catch (IOException exception) { throw new IllegalStateException("Failed to create user-editable config copy", exception); }
        }
    }

    private void copyPluginManifest(File folder) {
        File manifest = new File(folder, "plugin.yml");
        if (manifest.exists()) return;
        try (java.io.InputStream input = plugin.getResource("plugin.yml");
             java.io.OutputStream output = java.nio.file.Files.newOutputStream(manifest.toPath())) {
            if (input == null) throw new IOException("plugin.yml resource was not found");
            input.transferTo(output);
        } catch (IOException exception) { throw new IllegalStateException("Failed to create plugin.yml copy", exception); }
    }

    private void createDefaultGroups() {
        File folder = new File(plugin.getDataFolder(), "groups");
        ensureFolder(folder);
        for (var spec : GroupConfig.DEFAULT_GROUPS.values()) {
            File file = new File(folder, spec.name() + ".yml");
            if (file.exists()) continue;
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("prefix", spec.prefix());
            yaml.set("inherits", spec.inherits());
            yaml.set("weight", spec.weight());
            yaml.set("permissions", new java.util.ArrayList<>(spec.permissions()));
            yaml.set("cosmetics", new java.util.ArrayList<>(spec.cosmetics()));
            save(yaml, file, "default group " + spec.name());
        }
    }

    private void createDefaultTracks() {
        File folder = new File(plugin.getDataFolder(), "tracks");
        ensureFolder(folder);
        for (var entry : GroupConfig.DEFAULT_TRACKS.entrySet()) {
            createTrack(folder, entry.getKey() + ".yml", entry.getValue());
        }
    }

    private void createTrack(File folder, String fileName, List<String> groups) {
        File file = new File(folder, fileName);
        if (file.exists()) return;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("groups", groups);
        save(yaml, file, "default track " + fileName);
    }

    private void save(YamlConfiguration yaml, File file, String description) {
        try { yaml.save(file); }
        catch (IOException exception) { throw new IllegalStateException("Failed to create " + description, exception); }
    }

    private List<String> parsePermissions(String rawPermissions) {
        if (rawPermissions == null || rawPermissions.isBlank()) return Collections.emptyList();
        return Arrays.stream(rawPermissions.split(",")).map(String::trim).filter(value -> !value.isEmpty()).toList();
    }
}
