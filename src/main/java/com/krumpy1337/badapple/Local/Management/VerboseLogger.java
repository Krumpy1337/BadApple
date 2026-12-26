package com.krumpy1337.badapple.Local.Management;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Asynchronous verbose debug logger that streams to online real Developers and writes to verbose-log.txt.
 */
public final class VerboseLogger implements Listener {
    private static final long MAX_LOG_BYTES = 10L * 1024L * 1024L;
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final BlockingQueue<String> WRITE_QUEUE = new LinkedBlockingQueue<>(4096);
    private static final AtomicLong LOGGED_COUNT = new AtomicLong(0L);

    private static volatile boolean enabled = false;
    private static volatile BadApple pluginRef;
    private static volatile File logFile;
    private static volatile Thread writerThread;
    private static volatile boolean running = false;

    public static void init(BadApple plugin) {
        pluginRef = plugin;
        if (plugin != null) {
            File folder = plugin.getDataFolder();
            if (!folder.exists()) folder.mkdirs();
            logFile = new File(folder, "verbose-log.txt");
            enabled = plugin.getConfig().getBoolean("debug.verbose", false);
        }
        startWriter();
        if (enabled) {
            log("DEBUG", "Verbose debug logging initialized (debug.verbose=true).");
        }
    }

    public static void initForTest(File customLogFile) {
        pluginRef = null;
        logFile = customLogFile;
        if (customLogFile != null && customLogFile.getParentFile() != null && !customLogFile.getParentFile().exists()) {
            customLogFile.getParentFile().mkdirs();
        }
        LOGGED_COUNT.set(0L);
        enabled = true;
        startWriter();
    }

    private static synchronized void startWriter() {
        if (running && writerThread != null && writerThread.isAlive()) return;
        running = true;
        writerThread = new Thread(() -> {
            while (running || !WRITE_QUEUE.isEmpty()) {
                try {
                    String line = WRITE_QUEUE.poll(250, TimeUnit.MILLISECONDS);
                    if (line == null) continue;
                    writeLineToDisk(line);
                } catch (InterruptedException ignored) {
                    if (!running) break;
                }
            }
        }, "BadApple-Verbose-Logger");
        writerThread.setDaemon(true);
        writerThread.start();
    }

    public static synchronized void shutdown() {
        enabled = false;
        running = false;
        if (writerThread != null) {
            writerThread.interrupt();
            try {
                writerThread.join(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            writerThread = null;
        }
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(BadApple plugin, boolean on) {
        enabled = on;
        if (plugin != null) {
            pluginRef = plugin;
            plugin.getConfig().set("debug.verbose", on);
            plugin.saveConfig();
        }
        if (on) {
            startWriter();
            log("DEBUG", "Verbose debug mode ENABLED.");
        } else {
            offerFileLine("DEBUG", "Verbose debug mode DISABLED.");
        }
    }

    public static long getLoggedCount() {
        return LOGGED_COUNT.get();
    }

    public static long getLogFileSizeKb() {
        File f = logFile;
        if (f == null || !f.isFile()) return 0L;
        return Math.max(1L, f.length() / 1024L);
    }

    public static void log(String category, String message) {
        if (!enabled || message == null) return;
        String cat = (category == null || category.isBlank()) ? "INFO" : category.trim().toUpperCase(Locale.ROOT);
        String plain = stripFormatting(message);
        offerFileLine(cat, plain);
        broadcastToDevelopers(cat, plain);
    }

    private static void offerFileLine(String cat, String plain) {
        LOGGED_COUNT.incrementAndGet();
        String line = "[" + LocalDateTime.now().format(TS_FMT) + "] [" + cat + "] " + plain;
        WRITE_QUEUE.offer(line);
    }

    private static synchronized void writeLineToDisk(String line) {
        File f = logFile;
        if (f == null) return;
        try {
            if (f.exists() && f.length() >= MAX_LOG_BYTES) {
                File rotated = new File(f.getParentFile(), f.getName() + ".1");
                Files.move(f.toPath(), rotated.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            try (BufferedWriter bw = new BufferedWriter(new FileWriter(f, StandardCharsets.UTF_8, true))) {
                bw.write(line);
                bw.newLine();
            }
        } catch (IOException ignored) { }
    }

    private static void broadcastToDevelopers(String cat, String plain) {
        if (pluginRef == null || Bukkit.getServer() == null) return;
        String chatMsg = "§8[§dBA-Debug§8] §b[" + cat + "] §7" + plain;
        Runnable task = () -> {
            GroupManager gm = new GroupManager();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (gm.isRealDeveloper(p)) {
                    p.sendMessage(chatMsg);
                }
            }
        };
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            try {
                Bukkit.getScheduler().runTask(pluginRef, task);
            } catch (Exception ignored) { }
        }
    }

    public static List<String> tailLines(int count) {
        File f = logFile;
        if (f == null || !f.isFile() || count <= 0) return Collections.emptyList();
        try {
            List<String> all = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            int start = Math.max(0, all.size() - count);
            return new ArrayList<>(all.subList(start, all.size()));
        } catch (IOException e) {
            return Collections.emptyList();
        }
    }

    public static synchronized void clearLog() {
        WRITE_QUEUE.clear();
        File f = logFile;
        if (f != null && f.exists()) {
            try {
                Files.writeString(f.toPath(), "", StandardCharsets.UTF_8);
            } catch (IOException ignored) { }
        }
    }

    public static String redactCommand(String rawCmd) {
        if (rawCmd == null) return "";
        String trimmed = rawCmd.trim();
        if (trimmed.isEmpty()) return "";
        String withoutSlash = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
        String[] parts = withoutSlash.split("\\s+", 2);
        String root = parts[0].toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0 && colon + 1 < root.length()) {
            root = root.substring(colon + 1);
        }
        if ("2fa".equals(root) || "twofa".equals(root) || "staff2fa".equals(root)) {
            return "/" + parts[0] + (parts.length > 1 ? " <REDACTED>" : "");
        }
        return trimmed;
    }

    private static String stripFormatting(String s) {
        return s.replaceAll("§[0-9a-fk-orx]", "");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!enabled) return;
        Player p = event.getPlayer();
        log("CMD", p.getName() + " executed '" + redactCommand(event.getMessage()) + "' (cancelled=" + event.isCancelled() + ")");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!enabled) return;
        InventoryHolder holder = event.getInventory().getHolder();
        if (holder != null && holder.getClass().getName().startsWith("com.krumpy1337.badapple.")) {
            log("GUI", event.getPlayer().getName() + " opened " + holder.getClass().getSimpleName());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!enabled) return;
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (holder != null && holder.getClass().getName().startsWith("com.krumpy1337.badapple.")) {
            log("GUI", event.getWhoClicked().getName() + " clicked slot " + event.getSlot()
                    + " (" + event.getClick().name() + ") in " + holder.getClass().getSimpleName());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!enabled) return;
        Player p = event.getPlayer();
        String ip = p.getAddress() != null && p.getAddress().getAddress() != null
                ? p.getAddress().getAddress().getHostAddress() : "unknown";
        log("JOIN", p.getName() + " (" + p.getUniqueId() + ") joined from " + ip);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        if (!enabled) return;
        log("QUIT", event.getPlayer().getName() + " disconnected");
    }
}
