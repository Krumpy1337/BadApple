package com.krumpy1337.badapple.Local.Commands;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Management.BadAppleUpdater;
import com.krumpy1337.badapple.Local.Permissions.GroupConfig;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Interactive /plugins & /pl GUI with Modrinth search/browse/install, config editor, and safe JAR removal.
 */
public final class PluginsMenuCommand implements CommandExecutor, Listener, TabCompleter {
    private static final String USER_AGENT = "BadApple/1.0 (https://github.com/Krumpy1337/BadApple)";
    private static final String MODRINTH_FACETS = "[[\"project_type:plugin\"],[\"categories:paper\",\"categories:spigot\",\"categories:bukkit\",\"categories:purpur\"]]";
    private static final int MODRINTH_PAGE_SIZE = 28;

    private static final Map<UUID, PendingConfigEdit> PENDING_EDIT = new ConcurrentHashMap<>();
    private static final Set<UUID> PENDING_SEARCH = ConcurrentHashMap.newKeySet();

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final AdminPortalCommand adminPortal;
    private final NamespacedKey valueKey;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private BadAppleUpdater updater;

    public void setUpdater(BadAppleUpdater updater) {
        this.updater = updater;
    }

    public PluginsMenuCommand(BadApple plugin, GroupManager groupManager, AdminPortalCommand adminPortal) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.adminPortal = adminPortal;
        this.valueKey = new NamespacedKey(plugin, "plugin_menu_val");
    }

    public static boolean hasPendingInput(Player player) {
        return player != null
                && (PENDING_EDIT.containsKey(player.getUniqueId()) || PENDING_SEARCH.contains(player.getUniqueId()));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can open the plugins GUI.");
            return true;
        }
        if (!groupManager.isAdminOrHigher(player) && !player.hasPermission("badapple.admin")) {
            player.sendMessage("§cAdmin rank or higher required.");
            return true;
        }
        MenuNavigation.reset(player);
        dispatchArgs(player, args);
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPluginsCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        String matched = null;
        for (String prefix : List.of("/plugins", "/pl", "/bukkit:plugins", "/bukkit:pl")) {
            if (lower.equals(prefix) || lower.startsWith(prefix + " ")) {
                matched = prefix;
                break;
            }
        }
        if (matched == null) return;
        if (!groupManager.isAdminOrHigher(player) && !player.hasPermission("badapple.admin")) {
            return;
        }
        event.setCancelled(true);
        String rest = raw.substring(matched.length()).trim();
        String[] args = rest.isEmpty() ? new String[0] : rest.split("\\s+");
        MenuNavigation.reset(player);
        dispatchArgs(player, args);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        PENDING_EDIT.remove(id);
        PENDING_SEARCH.remove(id);
    }

    private void dispatchArgs(Player player, String[] args) {
        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("browse".equals(sub)) {
                searchModrinth(player, "", 0);
                return;
            }
            if ("search".equals(sub)) {
                if (args.length >= 2) {
                    String query = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                    searchModrinth(player, query, 0);
                } else {
                    promptModrinthSearch(player);
                }
                return;
            }
        }
        openDirectory(player, 0);
    }

    private void promptModrinthSearch(Player player) {
        PENDING_EDIT.remove(player.getUniqueId());
        PENDING_SEARCH.add(player.getUniqueId());
        player.closeInventory();
        player.sendMessage("§b[Modrinth] §eType a plugin name to search in chat (or §ccancel§e):");
    }

    public void openDirectory(Player player, int page) {
        List<Plugin> plugins = new ArrayList<>(Arrays.asList(Bukkit.getPluginManager().getPlugins()));
        plugins.sort(Comparator.comparing(Plugin::getName, String.CASE_INSENSITIVE_ORDER));

        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) plugins.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new PluginHolder("DIR", "", current, 0), 54,
                "§8Plugins (" + plugins.size() + ")");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        int start = current * perPage;
        int end = Math.min(plugins.size(), start + perPage);
        for (int i = start; i < end; i++) {
            Plugin target = plugins.get(i);
            boolean enabled = target.isEnabled();
            boolean hasConfig = hasConfigMenu(target);
            String authors = String.join(", ", target.getPluginMeta().getAuthors());
            List<String> lore = new ArrayList<>();
            lore.add("§7Version: §f" + target.getPluginMeta().getVersion());
            lore.add("§7Status: " + (enabled ? "§aEnabled" : "§cDisabled"));
            if (!authors.isEmpty()) lore.add("§7Author: §f" + authors);
            lore.add("§7Menu/Config: " + (hasConfig ? "§aAvailable" : "§8None"));
            lore.add("§eClick to manage.");

            Material mat = enabled ? (hasConfig ? Material.ENCHANTED_BOOK : Material.BOOK) : Material.BARRIER;
            inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], tag(
                    GuiItemFactory.createItem(mat, (enabled ? "§a" : "§c") + target.getName(), lore), target.getName()));
        }

        inv.setItem(45, GuiItemFactory.createItem(Material.SPYGLASS, "§a+ Search Modrinth",
                List.of("§7Search Modrinth plugins via chat", "§eClick and type a plugin name.")));
        inv.setItem(46, GuiItemFactory.createItem(Material.NETHER_STAR, "§dBrowse Popular",
                List.of("§7View top downloaded Paper/Spigot", "§7plugins on Modrinth.")));
        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void searchModrinth(Player player, String query, int page) {
        String cleanQuery = query == null ? "" : query.trim();
        int targetPage = Math.max(0, page);
        player.sendMessage(cleanQuery.isEmpty()
                ? "§b[Modrinth] §7Loading popular plugins..."
                : "§b[Modrinth] §7Searching for §f" + cleanQuery + "§7...");

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                StringBuilder url = new StringBuilder("https://api.modrinth.com/v2/search?facets=")
                        .append(URLEncoder.encode(MODRINTH_FACETS, StandardCharsets.UTF_8))
                        .append("&limit=").append(MODRINTH_PAGE_SIZE)
                        .append("&offset=").append(targetPage * MODRINTH_PAGE_SIZE);
                if (cleanQuery.isEmpty()) {
                    url.append("&index=downloads");
                } else {
                    url.append("&query=").append(URLEncoder.encode(cleanQuery, StandardCharsets.UTF_8))
                            .append("&index=relevance");
                }

                HttpRequest req = HttpRequest.newBuilder(URI.create(url.toString()))
                        .header("User-Agent", USER_AGENT)
                        .timeout(Duration.ofSeconds(15))
                        .GET().build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() != 200) {
                    throw new IllegalStateException("HTTP " + res.statusCode());
                }

                JsonObject root = JsonParser.parseString(res.body()).getAsJsonObject();
                int totalHits = root.has("total_hits") ? root.get("total_hits").getAsInt() : 0;
                JsonArray hitsArr = root.getAsJsonArray("hits");
                List<ModrinthHit> hits = new ArrayList<>();
                if (hitsArr != null) {
                    for (JsonElement el : hitsArr) {
                        JsonObject obj = el.getAsJsonObject();
                        String slug = obj.has("slug") ? obj.get("slug").getAsString() : "";
                        String title = obj.has("title") ? obj.get("title").getAsString() : slug;
                        String author = obj.has("author") ? obj.get("author").getAsString() : "Unknown";
                        String desc = obj.has("description") ? obj.get("description").getAsString() : "";
                        long downloads = obj.has("downloads") ? obj.get("downloads").getAsLong() : 0L;
                        if (!slug.isEmpty()) {
                            hits.add(new ModrinthHit(slug, title, author, desc, downloads));
                        }
                    }
                }

                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) return;
                    if (targetPage == 0 && !cleanQuery.isEmpty()) {
                        String qNorm = cleanQuery.toLowerCase(Locale.ROOT).replace(" ", "");
                        if (qNorm.length() >= 3
                                && ("badapple".contains(qNorm) || qNorm.contains("badapple"))
                                && hits.stream().noneMatch(h -> "badapple-krumpy1337".equalsIgnoreCase(h.slug()))) {
                            hits.add(0, new ModrinthHit(
                                    "badapple-krumpy1337",
                                    "BadApple",
                                    "Krumpy1337",
                                    "All-in-one permissions, moderation, cosmetics, studio & fleet management plugin.",
                                    0L
                            ));
                        }
                    }
                    openModrinthBrowser(player, cleanQuery, targetPage, Math.max(totalHits, hits.size()), hits);
                });
            } catch (Exception e) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        player.sendMessage("§c[Modrinth] Search failed: " + e.getMessage());
                    }
                });
            }
        });
    }

    private void openModrinthBrowser(Player player, String query, int page, int totalHits, List<ModrinthHit> hits) {
        String title = query.isEmpty()
                ? "§8Modrinth: Popular (p" + (page + 1) + ")"
                : "§8Modrinth: " + truncate(query, 18);
        Inventory inv = Bukkit.createInventory(new PluginHolder("MODRINTH", query, page, totalHits), 54, title);
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        if (hits.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cNo plugins found",
                    List.of("§7Try a different search query", "§7using §eNew Search§7 below.")));
        } else {
            Plugin[] installedPlugins = Bukkit.getPluginManager().getPlugins();
            int count = Math.min(hits.size(), GuiItemFactory.CONTENT_SLOTS_54.length);
            for (int i = 0; i < count; i++) {
                ModrinthHit hit = hits.get(i);
                boolean installed = isInstalled(installedPlugins, hit);
                List<String> lore = new ArrayList<>();
                lore.add("§7Author: §f" + hit.author());
                lore.add("§7Downloads: §f" + formatDownloads(hit.downloads()));
                for (String line : wrapText(hit.description(), 42, 2)) {
                    lore.add("§7" + line);
                }
                lore.add(installed ? "§aAlready installed (click to update)" : "§eClick to install from Modrinth");

                Material mat = installed ? Material.EMERALD : Material.CHEST_MINECART;
                inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i], tag(
                        GuiItemFactory.createItem(mat, (installed ? "§a" : "§b") + hit.title(), lore),
                        hit.slug() + "|" + hit.title()));
            }
        }

        inv.setItem(45, GuiItemFactory.createItem(Material.SPYGLASS, "§aNew Search",
                List.of("§7Search Modrinth via chat.")));
        inv.setItem(46, GuiItemFactory.createItem(Material.NETHER_STAR, "§dBrowse Popular",
                List.of("§7Top downloaded plugins.")));
        if (page > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to installed plugins."));
        if ((page + 1) * MODRINTH_PAGE_SIZE < totalHits) {
            inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        }
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openDetail(Player player, Plugin target) {
        boolean isBadApple = "BadApple".equalsIgnoreCase(target.getName());
        boolean hasConfig = hasConfigMenu(target);
        boolean enabled = target.isEnabled();

        Inventory inv = Bukkit.createInventory(new PluginHolder("DETAIL", target.getName(), 0, 0), 27,
                "§8Plugin: " + target.getName());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        String desc = target.getPluginMeta().getDescription();
        inv.setItem(4, GuiItemFactory.createItem(Material.BOOK, "§b" + target.getName(), List.of(
                "§7Version: §f" + target.getPluginMeta().getVersion(),
                "§7Status: " + (enabled ? "§aEnabled" : "§cDisabled"),
                "§7API: §f" + (target.getPluginMeta().getAPIVersion() != null ? target.getPluginMeta().getAPIVersion() : "legacy"),
                desc != null && !desc.isBlank() ? "§7" + desc : "§8No description"
        )));

        if (hasConfig) {
            inv.setItem(10, GuiItemFactory.createItem(Material.WRITABLE_BOOK,
                    isBadApple ? "§bOpen Admin Portal" : "§aOpen Config Menu",
                    Collections.singletonList(isBadApple
                            ? "§eOpen BadApple's /admin portal."
                            : "§eEdit " + target.getName() + "/config.yml in-game.")));
        }

        if (isBadApple) {
            inv.setItem(11, GuiItemFactory.createItem(Material.RECOVERY_COMPASS, "§bServer Fleet & /setup",
                    List.of("§7Open Nodeyard Fleet Manager,", "§7plugin sync & server setup.")));
        } else {
            inv.setItem(11, GuiItemFactory.createItem(Material.ENDER_PEARL, "§dUpdate from Modrinth",
                    List.of("§7Search Modrinth for the latest", "§7Paper/Spigot build of " + target.getName() + ".")));
        }

        inv.setItem(13, GuiItemFactory.createItem(Material.CLOCK, "§eReload Config",
                Collections.singletonList("§eReload " + target.getName() + "'s configuration.")));

        if (!isBadApple) {
            inv.setItem(15, GuiItemFactory.createItem(enabled ? Material.RED_WOOL : Material.LIME_WOOL,
                    enabled ? "§cDisable Plugin" : "§aEnable Plugin",
                    Collections.singletonList(enabled ? "§cDisable " + target.getName() : "§aEnable " + target.getName())));
            inv.setItem(16, GuiItemFactory.createItem(Material.TNT, "§4Delete Plugin JAR",
                    List.of("§cDisable and permanently delete", "§cthe plugin JAR from plugins/.")));
        } else if (updater != null) {
            var info = updater.getCachedInfo();
            List<String> upLore = new ArrayList<>();
            if (info != null && info.updateAvailable()) {
                upLore.add("§aNew version available: §fv" + info.latestVersion());
                upLore.add("§7Source: §b" + info.source());
            } else {
                upLore.add("§7Current: §fv" + target.getPluginMeta().getVersion());
            }
            upLore.add("§eLeft-click: Check & stage on this server");
            upLore.add("§bRight-click: Stage across entire network");
            inv.setItem(15, GuiItemFactory.createGlowingItem(Material.NETHER_STAR, "§a1-Click Update BadApple", upLore));
        }

        inv.setItem(22, GuiItemFactory.createBackButton("§7Return to plugins list."));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openConfirmDelete(Player player, Plugin target) {
        if ("BadApple".equalsIgnoreCase(target.getName())) return;
        File jar = resolvePluginJar(target);
        String jarName = jar != null ? jar.getName() : (target.getName() + ".jar");

        Inventory inv = Bukkit.createInventory(new PluginHolder("CONFIRM_DELETE", target.getName(), 0, 0), 27,
                "§cDelete " + target.getName() + "?");
        GuiItemFactory.fillBorder(inv, Material.RED_STAINED_GLASS_PANE);

        inv.setItem(11, GuiItemFactory.createItem(Material.RED_CONCRETE, "§cConfirm Delete",
                List.of("§7Permanently deletes §f" + jarName, "§eServer restart recommended after.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.BOOK, "§e" + target.getName(),
                List.of("§7File: §fplugins/" + jarName, "§7This action cannot be undone.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.GRAY_CONCRETE, "§7Cancel",
                List.of("§7Return to plugin details.")));

        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openConfigEditor(Player player, Plugin target, int page) {
        File cfgFile = new File(target.getDataFolder(), "config.yml");
        if (!cfgFile.isFile()) {
            player.sendMessage("§cNo config.yml found for " + target.getName() + ".");
            openDetail(player, target);
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(cfgFile);
        List<String> keys = new ArrayList<>();
        for (String key : yaml.getKeys(true)) {
            if (!yaml.isConfigurationSection(key)) keys.add(key);
        }

        int perPage = GuiItemFactory.CONTENT_SLOTS_54.length;
        int totalPages = Math.max(1, (int) Math.ceil((double) keys.size() / perPage));
        int current = Math.max(0, Math.min(page, totalPages - 1));

        Inventory inv = Bukkit.createInventory(new PluginHolder("CONFIG", target.getName(), current, 0), 54,
                "§8Config: " + target.getName());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        if (keys.isEmpty()) {
            inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§7Empty config.yml", Collections.emptyList()));
        } else {
            int start = current * perPage;
            int end = Math.min(keys.size(), start + perPage);
            for (int i = start; i < end; i++) {
                String k = keys.get(i);
                Object val = yaml.get(k);
                Material mat;
                String actionHint;
                if (val instanceof Boolean b) {
                    mat = b ? Material.LIME_DYE : Material.GRAY_DYE;
                    actionHint = "§eClick to toggle.";
                } else if (val instanceof Number) {
                    mat = Material.GOLD_NUGGET;
                    actionHint = "§eClick to enter a number in chat.";
                } else if (val instanceof List<?>) {
                    mat = Material.PAPER;
                    actionHint = "§8List (edit in config.yml)";
                } else {
                    mat = Material.NAME_TAG;
                    actionHint = "§eClick to enter a new value in chat.";
                }
                inv.setItem(GuiItemFactory.CONTENT_SLOTS_54[i - start], tag(
                        GuiItemFactory.createItem(mat, "§b" + k, List.of(
                                "§7Value: §f" + String.valueOf(val),
                                actionHint
                        )), k));
            }
        }

        if (current > 0) inv.setItem(47, GuiItemFactory.createItem(Material.ARROW, "§ePrevious Page", Collections.emptyList()));
        inv.setItem(49, GuiItemFactory.createBackButton("§7Return to " + target.getName() + "."));
        if (current + 1 < totalPages) inv.setItem(51, GuiItemFactory.createItem(Material.ARROW, "§eNext Page", Collections.emptyList()));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private boolean hasConfigMenu(Plugin target) {
        if ("BadApple".equalsIgnoreCase(target.getName())) return true;
        return new File(target.getDataFolder(), "config.yml").isFile();
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof PluginHolder holder)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;

        ItemStack item = event.getCurrentItem();
        if (item == null || item.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, item)) return;

        int slot = event.getSlot();
        String val = readTag(item);

        switch (holder.mode) {
            case "DIR" -> {
                if (slot == 45) promptModrinthSearch(player);
                else if (slot == 46) searchModrinth(player, "", 0);
                else if (slot == 47 && holder.page > 0) openDirectory(player, holder.page - 1);
                else if (slot == 49) player.closeInventory();
                else if (slot == 51) openDirectory(player, holder.page + 1);
                else if (!val.isEmpty()) {
                    Plugin target = Bukkit.getPluginManager().getPlugin(val);
                    if (target != null) openDetail(player, target);
                }
            }
            case "MODRINTH" -> {
                if (slot == 45) promptModrinthSearch(player);
                else if (slot == 46) searchModrinth(player, "", 0);
                else if (slot == 47 && holder.page > 0) searchModrinth(player, holder.pluginName, holder.page - 1);
                else if (slot == 49) openDirectory(player, 0);
                else if (slot == 51 && (holder.page + 1) * MODRINTH_PAGE_SIZE < holder.totalHits) {
                    searchModrinth(player, holder.pluginName, holder.page + 1);
                } else if (!val.isEmpty()) {
                    int sep = val.indexOf('|');
                    String slug = sep >= 0 ? val.substring(0, sep) : val;
                    String display = sep >= 0 ? val.substring(sep + 1) : val;
                    player.closeInventory();
                    installFromModrinth(player, slug, display);
                }
            }
            case "DETAIL" -> {
                Plugin target = Bukkit.getPluginManager().getPlugin(holder.pluginName);
                if (slot == 22 || target == null) { openDirectory(player, 0); return; }
                switch (slot) {
                    case 10 -> {
                        if ("BadApple".equalsIgnoreCase(target.getName())) {
                            MenuNavigation.navigate(player, "Plugin: BadApple", () -> openDetail(player, target), () -> adminPortal.openPortal(player));
                        } else {
                            openConfigEditor(player, target, 0);
                        }
                    }
                    case 11 -> {
                        if ("BadApple".equalsIgnoreCase(target.getName())) {
                            player.closeInventory();
                            player.performCommand("setup");
                        } else {
                            updateFromModrinth(player, target);
                        }
                    }
                    case 13 -> {
                        target.reloadConfig();
                        if ("BadApple".equalsIgnoreCase(target.getName())) {
                            GroupConfig.reload();
                            groupManager.refreshOnlineMembers();
                        }
                        player.sendMessage("§aReloaded config for §f" + target.getName() + "§a.");
                        openDetail(player, target);
                    }
                    case 15 -> {
                        if ("BadApple".equalsIgnoreCase(target.getName())) {
                            if (updater != null) {
                                player.closeInventory();
                                player.sendMessage("§b[Updater] §7Checking Modrinth & GitHub Releases...");
                                if (event.getClick().isRightClick()) updater.stageUpdateAcrossNetwork(player);
                                else updater.stageUpdateAsync(player);
                            }
                            return;
                        }
                        if (target.isEnabled()) {
                            Bukkit.getPluginManager().disablePlugin(target);
                            player.sendMessage("§cDisabled §f" + target.getName() + "§c.");
                        } else {
                            Bukkit.getPluginManager().enablePlugin(target);
                            player.sendMessage("§aEnabled §f" + target.getName() + "§a.");
                        }
                        openDetail(player, target);
                    }
                    case 16 -> {
                        if (!"BadApple".equalsIgnoreCase(target.getName())) {
                            openConfirmDelete(player, target);
                        }
                    }
                    default -> { }
                }
            }
            case "CONFIRM_DELETE" -> {
                Plugin target = Bukkit.getPluginManager().getPlugin(holder.pluginName);
                if (target == null) { openDirectory(player, 0); return; }
                if (slot == 15) {
                    openDetail(player, target);
                    return;
                }
                if (slot == 11) {
                    if ("BadApple".equalsIgnoreCase(target.getName())) return;
                    deletePluginJar(player, target);
                    openDirectory(player, 0);
                }
            }
            case "CONFIG" -> {
                Plugin target = Bukkit.getPluginManager().getPlugin(holder.pluginName);
                if (target == null) { openDirectory(player, 0); return; }
                if (slot == 47 && holder.page > 0) { openConfigEditor(player, target, holder.page - 1); return; }
                if (slot == 49) { openDetail(player, target); return; }
                if (slot == 51) { openConfigEditor(player, target, holder.page + 1); return; }
                if (val.isEmpty()) return;

                File cfgFile = new File(target.getDataFolder(), "config.yml");
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(cfgFile);
                Object cur = yaml.get(val);
                if (cur instanceof Boolean b) {
                    yaml.set(val, !b);
                    try {
                        yaml.save(cfgFile);
                        target.reloadConfig();
                        player.sendMessage("§aSet §f" + val + " §ato §e" + (!b));
                    } catch (Exception e) {
                        player.sendMessage("§cFailed to save config.yml: " + e.getMessage());
                    }
                    openConfigEditor(player, target, holder.page);
                } else if (!(cur instanceof List<?>)) {
                    PENDING_EDIT.put(player.getUniqueId(), new PendingConfigEdit(target.getName(), val, holder.page));
                    player.closeInventory();
                    player.sendMessage("§eType the new value for §f" + val + " §e(current: §7" + cur + "§e, or 'cancel'):");
                }
            }
            default -> { }
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (PENDING_SEARCH.remove(player.getUniqueId())) {
            event.setCancelled(true);
            String query = event.getMessage().trim();
            if ("cancel".equalsIgnoreCase(query) || query.isEmpty()) {
                player.sendMessage("§eModrinth search cancelled.");
                Bukkit.getScheduler().runTask(plugin, () -> openDirectory(player, 0));
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> searchModrinth(player, query, 0));
            return;
        }

        PendingConfigEdit edit = PENDING_EDIT.remove(player.getUniqueId());
        if (edit == null) return;
        event.setCancelled(true);

        String input = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(input)) {
            player.sendMessage("§eCancelled.");
            return;
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            Plugin target = Bukkit.getPluginManager().getPlugin(edit.pluginName);
            if (target == null) return;
            File cfgFile = new File(target.getDataFolder(), "config.yml");
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(cfgFile);
            Object old = yaml.get(edit.key);
            Object parsed = parseScalar(input, old);
            yaml.set(edit.key, parsed);
            try {
                yaml.save(cfgFile);
                target.reloadConfig();
                player.sendMessage("§aUpdated §f" + edit.key + " §ato §e" + parsed);
            } catch (Exception e) {
                player.sendMessage("§cFailed to save config.yml: " + e.getMessage());
            }
            openConfigEditor(player, target, edit.page);
        });
    }

    private void deletePluginJar(Player player, Plugin target) {
        File jar = resolvePluginJar(target);
        if (target.isEnabled()) {
            Bukkit.getPluginManager().disablePlugin(target);
        }
        if (jar == null || !jar.isFile()) {
            player.sendMessage("§eDisabled §f" + target.getName() + "§e, but its JAR file could not be located.");
            return;
        }
        try {
            Files.deleteIfExists(jar.toPath());
            player.sendMessage("§aDeleted §f" + jar.getName() + "§a. §eRestart the server to complete removal.");
        } catch (Exception e) {
            player.sendMessage("§cDisabled §f" + target.getName() + "§c, but failed to delete JAR: " + e.getMessage());
        }
    }

    private File resolvePluginJar(Plugin target) {
        File pluginsDir = plugin.getDataFolder().getParentFile();
        try {
            File canonicalPlugins = pluginsDir.getCanonicalFile();
            var src = target.getClass().getProtectionDomain().getCodeSource();
            if (src != null && src.getLocation() != null) {
                File candidate = new File(src.getLocation().toURI()).getCanonicalFile();
                if (candidate.isFile()
                        && candidate.getName().toLowerCase(Locale.ROOT).endsWith(".jar")
                        && !"badapple.jar".equalsIgnoreCase(candidate.getName())
                        && candidate.getParentFile() != null
                        && candidate.getParentFile().equals(canonicalPlugins)) {
                    return candidate;
                }
            }
        } catch (Exception ignored) { }

        File fallback = new File(pluginsDir, target.getName() + ".jar");
        if (fallback.isFile() && !"badapple.jar".equalsIgnoreCase(fallback.getName())) {
            return fallback;
        }
        return null;
    }

    private void installFromModrinth(Player player, String slug, String displayName) {
        if (slug != null && ("badapple-krumpy1337".equalsIgnoreCase(slug)
                || "wbjuxeva".equalsIgnoreCase(slug)
                || "badapple".equalsIgnoreCase(slug)) && updater != null) {
            player.sendMessage("§b[Updater] §7Checking Modrinth & GitHub Releases for §fBadApple§7...");
            updater.stageUpdateAsync(player);
            return;
        }
        player.sendMessage("§b[Modrinth] §7Finding compatible build for §f" + displayName + "§7...");
        String mcVer = Bukkit.getMinecraftVersion();
        String[] parts = mcVer.split("\\.");
        String minorPrefix = parts.length >= 2 ? (parts[0] + "." + parts[1]) : mcVer;

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String verUrl = "https://api.modrinth.com/v2/project/" + URLEncoder.encode(slug, StandardCharsets.UTF_8)
                        + "/version?loaders=%5B%22paper%22,%22purpur%22,%22spigot%22,%22bukkit%22%5D";
                HttpRequest verReq = HttpRequest.newBuilder(URI.create(verUrl))
                        .header("User-Agent", USER_AGENT)
                        .timeout(Duration.ofSeconds(15))
                        .GET().build();
                HttpResponse<String> verRes = http.send(verReq, HttpResponse.BodyHandlers.ofString());
                if (verRes.statusCode() != 200) throw new IllegalStateException("Modrinth version HTTP " + verRes.statusCode());

                JsonArray versions = JsonParser.parseString(verRes.body()).getAsJsonArray();
                if (versions == null || versions.isEmpty()) {
                    throw new IllegalStateException("No Paper/Purpur/Spigot releases found for " + slug);
                }

                JsonObject chosen = pickCompatibleVersion(versions, mcVer, minorPrefix);
                String versionNumber = chosen.get("version_number").getAsString();
                JsonArray files = chosen.getAsJsonArray("files");
                if (files == null || files.isEmpty()) throw new IllegalStateException("No JAR file attached.");

                JsonObject primary = files.get(0).getAsJsonObject();
                for (JsonElement el : files) {
                    JsonObject f = el.getAsJsonObject();
                    if (f.has("primary") && f.get("primary").getAsBoolean()) {
                        primary = f;
                        break;
                    }
                }
                String dlUrl = primary.get("url").getAsString();
                String rawName = primary.has("filename") ? primary.get("filename").getAsString() : (slug + ".jar");
                String fileName = new File(rawName).getName();
                if (!fileName.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    fileName = slug + ".jar";
                }

                File pluginsDir = plugin.getDataFolder().getParentFile();
                File targetJar = new File(pluginsDir, fileName);
                File tmp = new File(pluginsDir, fileName + ".tmp");

                HttpRequest dlReq = HttpRequest.newBuilder(URI.create(dlUrl))
                        .header("User-Agent", USER_AGENT)
                        .timeout(Duration.ofSeconds(45))
                        .GET().build();
                HttpResponse<InputStream> dlRes = http.send(dlReq, HttpResponse.BodyHandlers.ofInputStream());
                if (dlRes.statusCode() != 200) throw new IllegalStateException("Download HTTP " + dlRes.statusCode());
                try (InputStream in = dlRes.body()) {
                    Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(tmp.toPath(), targetJar.toPath(), StandardCopyOption.REPLACE_EXISTING);

                String finalFileName = fileName;
                Bukkit.getScheduler().runTask(plugin, () ->
                        player.sendMessage("§a[Modrinth] Installed §f" + displayName + " v" + versionNumber
                                + " §7(" + finalFileName + ")§a. §eRestart the server to load it."));
            } catch (Exception e) {
                Bukkit.getScheduler().runTask(plugin, () ->
                        player.sendMessage("§c[Modrinth] Could not install " + displayName + ": " + e.getMessage()));
            }
        });
    }

    private JsonObject pickCompatibleVersion(JsonArray versions, String mcVer, String minorPrefix) {
        JsonObject minorMatch = null;
        for (JsonElement el : versions) {
            JsonObject v = el.getAsJsonObject();
            JsonArray gameVers = v.getAsJsonArray("game_versions");
            if (gameVers == null) continue;
            for (JsonElement gvEl : gameVers) {
                String gv = gvEl.getAsString();
                if (gv.equals(mcVer)) {
                    return v;
                }
                if (minorMatch == null && gv.startsWith(minorPrefix)) {
                    minorMatch = v;
                }
            }
        }
        return minorMatch != null ? minorMatch : versions.get(0).getAsJsonObject();
    }

    private void updateFromModrinth(Player player, Plugin target) {
        String name = target.getName();
        if ("BadApple".equalsIgnoreCase(name) && updater != null) {
            player.sendMessage("§b[Updater] §7Checking Modrinth & GitHub Releases for §fBadApple§7...");
            updater.stageUpdateAsync(player);
            return;
        }
        player.sendMessage("§b[Modrinth] §7Searching for §f" + name + "§7...");

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String q = URLEncoder.encode(name, StandardCharsets.UTF_8);
                String searchUrl = "https://api.modrinth.com/v2/search?query=" + q
                        + "&facets=%5B%5B%22project_type:plugin%22%5D%5D&limit=5";
                HttpRequest searchReq = HttpRequest.newBuilder(URI.create(searchUrl))
                        .header("User-Agent", USER_AGENT)
                        .timeout(Duration.ofSeconds(15))
                        .GET().build();
                HttpResponse<String> searchRes = http.send(searchReq, HttpResponse.BodyHandlers.ofString());
                if (searchRes.statusCode() != 200) throw new IllegalStateException("Modrinth search HTTP " + searchRes.statusCode());

                JsonArray hits = JsonParser.parseString(searchRes.body()).getAsJsonObject().getAsJsonArray("hits");
                if (hits == null || hits.isEmpty()) throw new IllegalStateException("No matching plugin found on Modrinth.");

                JsonObject best = hits.get(0).getAsJsonObject();
                for (JsonElement el : hits) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.get("title").getAsString().equalsIgnoreCase(name)
                            || obj.get("slug").getAsString().equalsIgnoreCase(name)) {
                        best = obj;
                        break;
                    }
                }
                String slug = best.get("slug").getAsString();
                String title = best.get("title").getAsString();
                Bukkit.getScheduler().runTask(plugin, () -> installFromModrinth(player, slug, title));
            } catch (Exception e) {
                Bukkit.getScheduler().runTask(plugin, () ->
                        player.sendMessage("§cCould not update " + name + ": " + e.getMessage()));
            }
        });
    }

    private Object parseScalar(String input, Object old) {
        if (old instanceof Integer) {
            try { return Integer.parseInt(input); } catch (NumberFormatException ignored) { }
        } else if (old instanceof Long) {
            try { return Long.parseLong(input); } catch (NumberFormatException ignored) { }
        } else if (old instanceof Double || old instanceof Float) {
            try { return Double.parseDouble(input); } catch (NumberFormatException ignored) { }
        } else if (old instanceof Boolean) {
            return Boolean.parseBoolean(input);
        }
        return input;
    }

    private static boolean isInstalled(Plugin[] installedPlugins, ModrinthHit hit) {
        String slugNorm = hit.slug().replace("-", "").replace("_", "");
        String titleNorm = hit.title().replace(" ", "").replace("-", "").replace("_", "");
        for (Plugin p : installedPlugins) {
            String pNorm = p.getName().replace("-", "").replace("_", "");
            if (p.getName().equalsIgnoreCase(hit.title())
                    || p.getName().equalsIgnoreCase(hit.slug())
                    || pNorm.equalsIgnoreCase(slugNorm)
                    || pNorm.equalsIgnoreCase(titleNorm)) {
                return true;
            }
        }
        return false;
    }

    private static String formatDownloads(long downloads) {
        if (downloads >= 1_000_000L) return String.format(Locale.US, "%.1fM", downloads / 1_000_000.0);
        if (downloads >= 1_000L) return String.format(Locale.US, "%.1fk", downloads / 1_000.0);
        return String.valueOf(downloads);
    }

    private static String truncate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, Math.max(0, max - 3)) + "...";
    }

    private static List<String> wrapText(String text, int maxChars, int maxLines) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isBlank()) return lines;
        String[] words = text.trim().split("\\s+");
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            if (cur.length() > 0 && cur.length() + 1 + w.length() > maxChars) {
                lines.add(cur.toString());
                cur.setLength(0);
                if (lines.size() >= maxLines) break;
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(w);
        }
        if (lines.size() < maxLines && cur.length() > 0) {
            lines.add(cur.toString());
        }
        return lines;
    }

    private ItemStack tag(ItemStack item, String value) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(valueKey, PersistentDataType.STRING, value);
            item.setItemMeta(meta);
        }
        return item;
    }

    private String readTag(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return "";
        String val = item.getItemMeta().getPersistentDataContainer().get(valueKey, PersistentDataType.STRING);
        return val == null ? "" : val;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("search", "browse")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private record PendingConfigEdit(String pluginName, String key, int page) {}

    private record ModrinthHit(String slug, String title, String author, String description, long downloads) {}

    private static final class PluginHolder implements InventoryHolder {
        private final String mode;
        private final String pluginName;
        private final int page;
        private final int totalHits;

        private PluginHolder(String mode, String pluginName, int page, int totalHits) {
            this.mode = mode;
            this.pluginName = pluginName;
            this.page = page;
            this.totalHits = totalHits;
        }

        @Override
        public Inventory getInventory() { return null; }
    }
}
