package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Global.ChatListener;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.GUI.ServerSelector;
import com.krumpy1337.badapple.Local.Listeners.PlayerJoinListener;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.DeployRequest;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.FleetSnapshot;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.QuotaSummary;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemoteModrinthProject;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemotePluginEntry;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemotePluginListResponse;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemotePluginSearchResponse;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemoteServerEntry;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.ResourceTier;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.ServerProfile;
import com.krumpy1337.badapple.Local.Management.VerboseLogger;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Storage.SqlStorage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Server Fleet Manager, Nodeyard Cloud Deployer, and First-Time Instance Setup Wizard (/setup).
 */
public final class SetupCommand implements CommandExecutor, TabCompleter, Listener {
    private static final int[] FLEET_SLOTS = {
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };
    private static final List<ServerProfile> BACKEND_PROFILES = List.of(
            ServerProfile.SMP, ServerProfile.LOBBY, ServerProfile.MINIGAME, ServerProfile.CREATIVE
    );

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final SqlStorage sqlStorage;
    private final NodeyardWebhookClient nodeyardClient;
    private final PlayerJoinListener playerJoinListener;
    private final NamespacedKey targetServerKey;
    private final NamespacedKey instanceIdKey;
    private final NamespacedKey pluginFileKey;
    private final NamespacedKey projectIdKey;

    private final Map<UUID, WizardDraft> wizardDrafts = new ConcurrentHashMap<>();
    private final Map<UUID, DeployDraft> deployDrafts = new ConcurrentHashMap<>();
    private final Map<UUID, ChatPrompt> chatPrompts = new ConcurrentHashMap<>();
    private final Map<UUID, String> promptInstanceTarget = new ConcurrentHashMap<>();
    private final Map<UUID, RemotePluginListResponse> cachedRemotePlugins = new ConcurrentHashMap<>();
    private final Map<UUID, RemotePluginSearchResponse> cachedRemoteSearch = new ConcurrentHashMap<>();
    private final Map<UUID, String> cachedSearchQuery = new ConcurrentHashMap<>();
    private final Set<UUID> deployInFlight = ConcurrentHashMap.newKeySet();
    private final AtomicInteger deployCounter = new AtomicInteger(1);

    public SetupCommand(BadApple plugin, GroupManager groupManager, SqlStorage sqlStorage,
                        NodeyardWebhookClient nodeyardClient, PlayerJoinListener playerJoinListener) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.sqlStorage = sqlStorage;
        this.nodeyardClient = nodeyardClient;
        this.playerJoinListener = playerJoinListener;
        this.targetServerKey = new NamespacedKey(plugin, "setup_target_server");
        this.instanceIdKey = new NamespacedKey(plugin, "setup_instance_id");
        this.pluginFileKey = new NamespacedKey(plugin, "setup_plugin_file");
        this.projectIdKey = new NamespacedKey(plugin, "setup_project_id");
    }

    public boolean hasPendingInput(Player player) {
        return player != null && chatPrompts.containsKey(player.getUniqueId());
    }

    public boolean isNodeyardLinked() {
        return nodeyardClient != null && nodeyardClient.isLinked();
    }

    public boolean hasPermission(CommandSender sender) {
        if (!(sender instanceof Player player)) return true;
        if (VanillaOpManager.isEffectiveOp(sender) || sender.hasPermission("badapple.setup")) return true;
        return groupManager.isServerOwner(player) || groupManager.isAdminOrHigher(player);
    }

    public boolean shouldPromptOnJoin(Player player) {
        if (player == null || nodeyardClient == null || !nodeyardClient.isFirstTimeSetupNeeded()) return false;
        return groupManager.isServerOwner(player)
                || groupManager.isRealAdminOrHigher(player)
                || VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.setup");
    }

    public void sendFirstTimeJoinPrompt(Player player) {
        if (player == null || !player.isOnline()) return;
        player.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY));
        player.sendMessage(Component.text("✦ BadApple First-Time Setup", NamedTextColor.AQUA, TextDecoration.BOLD)
                .append(Component.text(" — This server has not been configured yet.", NamedTextColor.GRAY)));
        player.sendMessage(Component.text("Choose Standalone vs Velocity Gateway, Server Profile, and Storage:", NamedTextColor.GRAY));
        player.sendMessage(Component.text("[✦ Launch /setup Wizard]", NamedTextColor.GREEN, TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand("/setup wizard"))
                .hoverEvent(HoverEvent.showText(Component.text("Open the guided /setup Wizard", NamedTextColor.GRAY)))
                .append(Component.text("   "))
                .append(Component.text("[Open Fleet Hub]", NamedTextColor.YELLOW, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/setup"))
                        .hoverEvent(HoverEvent.showText(Component.text("Open /setup Fleet & Deploy Manager", NamedTextColor.GRAY))))
                .append(Component.text("   "))
                .append(Component.text("[Dismiss]", NamedTextColor.DARK_GRAY)
                        .clickEvent(ClickEvent.runCommand("/setup dismiss"))
                        .hoverEvent(HoverEvent.showText(Component.text("Hide this reminder", NamedTextColor.GRAY)))));
        player.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!hasPermission(sender)) {
            sender.sendMessage("§cAdmin or Developer rank required to use /setup.");
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "status" -> {
                    sendStatusSummary(sender);
                    return true;
                }
                case "link" -> {
                    if (args.length < 3) {
                        sender.sendMessage("§cUsage: /setup link <webhookUrl> <token> [instanceId]");
                        return true;
                    }
                    String url = args[1];
                    String tok = args[2];
                    String instId = args.length >= 4 ? args[3] : "";
                    try {
                        nodeyardClient.saveLink(url, tok, instId);
                    } catch (IllegalArgumentException ex) {
                        sender.sendMessage("§c" + ex.getMessage());
                        return true;
                    }
                    sender.sendMessage("§aNodeyard webhook linked: §f" + nodeyardClient.getWebhookUrl() + " §7— fetching quota & servers...");
                    VerboseLogger.log("SETUP", sender.getName() + " linked Nodeyard webhook " + nodeyardClient.getWebhookUrl());
                    nodeyardClient.fetchStatusAsync().thenAccept(snap ->
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                if (!snap.reachable()) {
                                    sender.sendMessage("§eLinked, but Nodeyard could not be reached yet: §c" + snap.error());
                                    return;
                                }
                                String planStr = snap.quota() != null
                                        ? snap.quota().planName() + " (" + snap.quota().remainingInstances() + " slots free)"
                                        : "unknown plan";
                                sender.sendMessage("§aNodeyard verified! Plan: §e" + planStr
                                        + " §7| Deployed servers: §f" + snap.servers().size());
                            }));
                    return true;
                }
                case "unlink" -> {
                    nodeyardClient.clearLink();
                    sender.sendMessage("§eNodeyard webhook unlinked.");
                    return true;
                }
                case "dismiss" -> {
                    nodeyardClient.markDismissed(true);
                    sender.sendMessage("§7First-time setup prompt dismissed. Run §e/setup §7anytime.");
                    return true;
                }
                case "wizard" -> {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("§cThe /setup wizard GUI can only be opened in-game.");
                        return true;
                    }
                    MenuNavigation.reset(player);
                    openWizard(player);
                    return true;
                }
                case "deploy" -> {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("§cThe /setup deploy GUI can only be opened in-game.");
                        return true;
                    }
                    if (!nodeyardClient.isLinked()) {
                        player.sendMessage("§cNodeyard webhook is not linked yet. Connect BadApple in Nodeyard or run §e/setup link <url> <token>§c.");
                        return true;
                    }
                    MenuNavigation.reset(player);
                    openDeployBuilder(player);
                    return true;
                }
                default -> { }
            }
        }

        if (!(sender instanceof Player player)) {
            sendStatusSummary(sender);
            return true;
        }
        MenuNavigation.reset(player);
        openMainHub(player);
        return true;
    }

    private void sendStatusSummary(CommandSender sender) {
        String sName = ChatListener.resolveServerLabel(plugin);
        String sMode = plugin.getConfig().getString("server.mode", "smp").toUpperCase(Locale.ROOT);
        String topology = plugin.isVelocityProxy() ? "Velocity Network" : "Standalone";
        String storage = sqlStorage != null ? sqlStorage.getType() : plugin.getConfig().getString("storage.type", "sqlite");
        sender.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        sender.sendMessage("§b§lBadApple /setup Status");
        sender.sendMessage(" §7Setup State: " + (nodeyardClient.isSetupCompleted() ? "§aCompleted" : "§ePending First-Time Setup"));
        sender.sendMessage(" §7Server: §f" + sName + " §8(§e" + sMode + "§8) §7| Topology: §b" + topology);
        sender.sendMessage(" §7Storage: §e" + storage + " §7| Vanilla OP: "
                + (VanillaOpManager.isVanillaOpAllowed() ? "§eAllowed" : "§aLocked (Secure)"));
        if (nodeyardClient.isLinked()) {
            FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
            sender.sendMessage(" §7Nodeyard Webhook: §aLinked §8(" + nodeyardClient.getWebhookUrl() + ")");
            if (snap.quota() != null) {
                QuotaSummary q = snap.quota();
                sender.sendMessage(String.format(Locale.US,
                        " §7Plan §e%s§7: Instances §f%d/%d §8| §7vCPU §f%d/%d §8| §7RAM §f%d/%d MiB §8| §7Disk §f%d/%d GiB",
                        q.planName(), q.usedInstances(), q.maxInstances(),
                        q.usedVcpus(), q.maxVcpus(), q.usedRamMb(), q.maxRamMb(), q.usedDiskGb(), q.maxDiskGb()));
            }
        } else {
            sender.sendMessage(" §7Nodeyard Webhook: §7Not Linked");
        }
        sender.sendMessage("§8§m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
    }

    public void openMainHub(Player player) {
        if (plugin.isVelocityProxy()) {
            ServerSelector.requestServerList(plugin, player);
        }
        FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
        if (nodeyardClient.isLinked() && (System.currentTimeMillis() - snap.fetchedAt() > 10_000L)) {
            refreshFleetAndReopen(player, "HUB");
        }

        Inventory inv = Bukkit.createInventory(new SetupHolder("HUB"), 54, "§8BadApple Server Fleet & /setup");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        boolean needsSetup = nodeyardClient.isFirstTimeSetupNeeded();
        List<String> wizardLore = new ArrayList<>();
        wizardLore.add(needsSetup ? "§e✦ First-time setup is pending!" : "§a✓ Initial setup completed.");
        wizardLore.add("§7Configure Topology (Velocity vs");
        wizardLore.add("§7Standalone), Profile, SQL & Security.");
        wizardLore.add("§eClick to open Setup Wizard.");
        inv.setItem(2, needsSetup
                ? GuiItemFactory.createGlowingItem(Material.WRITABLE_BOOK, "§b✦ Setup New Instance / Wizard", wizardLore)
                : GuiItemFactory.createItem(Material.WRITABLE_BOOK, "§b✦ Instance Setup Wizard", wizardLore));

        // Slot 4: Overview + Quota
        String sName = ChatListener.resolveServerLabel(plugin);
        String sMode = plugin.getConfig().getString("server.mode", "smp").toUpperCase(Locale.ROOT);
        String topology = plugin.isVelocityProxy() ? "§aVelocity Network" : "§eStandalone";
        List<String> ovLore = new ArrayList<>();
        ovLore.add("§7This Server: §f" + sName + " §8(§e" + sMode + "§8)");
        ovLore.add("§7Topology: " + topology);
        ovLore.add("§7Storage: §b" + (sqlStorage != null ? sqlStorage.getType() : "sqlite"));
        if (nodeyardClient.isLinked()) {
            if (snap.reachable() && snap.quota() != null) {
                QuotaSummary q = snap.quota();
                ovLore.add("§8§m--------------------");
                ovLore.add("§6License: §e" + q.planName());
                ovLore.add("§7Instances: §f" + q.usedInstances() + "/" + q.maxInstances() + " §8(" + q.remainingInstances() + " free)");
                ovLore.add("§7vCPUs: §f" + q.usedVcpus() + "/" + q.maxVcpus() + " §8| §7RAM: §f" + q.usedRamMb() + "/" + q.maxRamMb() + " MiB");
                ovLore.add("§7Disk: §f" + q.usedDiskGb() + "/" + q.maxDiskGb() + " GiB");
            } else if (!snap.error().isBlank()) {
                ovLore.add("§cNodeyard: " + snap.error());
            } else {
                ovLore.add("§7Nodeyard: §eSyncing quota...");
            }
        }
        inv.setItem(4, GuiItemFactory.createItem(Material.NETHER_STAR, "§bServer & Network Overview", ovLore));

        // Slot 6: Nodeyard Cloud Deployer
        if (nodeyardClient.isLinked()) {
            List<String> depLore = new ArrayList<>();
            depLore.add("§7Deploy a new Paper/Velocity server");
            depLore.add("§7directly via your Nodeyard webhook,");
            depLore.add("§7auto-connected to your network.");
            if (snap.quota() != null) {
                QuotaSummary q = snap.quota();
                depLore.add("§7Remaining: §a" + q.remainingInstances() + " slots §8• §b"
                        + q.remainingVcpus() + " vCPU §8• §e" + (q.remainingRamMb() / 1024) + " GiB RAM");
            }
            depLore.add("§aClick to open Cloud Deployer.");
            inv.setItem(6, GuiItemFactory.createGlowingItem(Material.LODESTONE,
                    "§a§l+ Deploy Auto-Connected Server", depLore));
        } else {
            inv.setItem(6, GuiItemFactory.createItem(Material.TRIPWIRE_HOOK, "§7Nodeyard Cloud Webhook: §eNot Linked",
                    List.of("§7Link this server in your Nodeyard",
                            "§7panel (auto-pushes webhook) or run:",
                            "§f/setup link <url> <token>",
                            "§eClick for chat command hint.")));
        }

        inv.setItem(8, GuiItemFactory.createItem(Material.SUNFLOWER, "§e↻ Refresh Servers & Quota",
                List.of("§7Polls Nodeyard webhook, Velocity", "§7GetServers & SQL heartbeats.")));

        // Populate Deployed Servers Grid
        populateFleetGrid(inv, snap, sName);

        MenuNavigation.placeBackButton(inv, 48, player);
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void populateFleetGrid(Inventory inv, FleetSnapshot snap, String localServerName) {
        if (nodeyardClient.isLinked() && snap.reachable() && !snap.servers().isEmpty()) {
            String currentId = !snap.currentInstanceId().isBlank() ? snap.currentInstanceId() : nodeyardClient.getInstanceId();
            int idx = 0;
            for (RemoteServerEntry srv : snap.servers()) {
                if (idx >= FLEET_SLOTS.length) break;
                boolean isHere = (!currentId.isBlank() && currentId.equalsIgnoreCase(srv.instanceId()))
                        || (!localServerName.isBlank() && (localServerName.equalsIgnoreCase(srv.name())
                        || localServerName.equalsIgnoreCase(srv.velocityAlias())));
                Material icon = iconForServer(srv.software(), srv.profile());
                String statusBadge = srv.isRunning()
                        ? ("ready".equalsIgnoreCase(srv.bootstrapStatus()) ? "§a● Running" : "§e● Bootstrapping")
                        : "§c● " + srv.status();
                List<String> lore = new ArrayList<>();
                lore.add("§7Status: " + statusBadge);
                lore.add("§7Profile: §e" + srv.profile().toUpperCase(Locale.ROOT) + " §8(" + srv.software() + " " + srv.version() + ")");
                lore.add("§7Resources: §f" + srv.vcpus() + " vCPU §8• §f" + srv.ramMb() + " MiB §8• §f" + srv.diskGb() + " GiB");

                String hbKey = !srv.velocityAlias().isBlank() ? srv.velocityAlias() : srv.name();
                var hb = BadApple.getServerStatus(hbKey);
                if (hb != null && (System.currentTimeMillis() - hb.updatedAt() <= 20_000L)) {
                    lore.add(String.format(Locale.US, "§7Players: §a%d/%d §8• §a%.1f TPS",
                            hb.onlinePlayers(), hb.maxPlayers(), hb.tps()));
                } else if (srv.maxPlayers() > 0) {
                    lore.add("§7Players: §f" + srv.onlinePlayers() + "/" + srv.maxPlayers());
                }
                if (!srv.linkedProxyName().isBlank()) {
                    lore.add("§7Proxy: §b" + srv.linkedProxyName()
                            + (srv.velocityAlias().isBlank() ? "" : " §8(alias: §f" + srv.velocityAlias() + "§8)"));
                } else if (!srv.address().isBlank()) {
                    lore.add("§7Address: §f" + srv.address());
                }
                String connectTarget = !srv.velocityAlias().isBlank() ? srv.velocityAlias() : srv.name();
                if (isHere) {
                    lore.add("§a✔ You are currently on this server.");
                } else if (plugin.isVelocityProxy() && srv.isRunning() && !srv.isVelocity()) {
                    lore.add("§eLeft-click: Connect via Velocity");
                }
                lore.add("§bRight-click: Manage Server (Power / RCON / Delete)");

                ItemStack item = isHere
                        ? GuiItemFactory.createGlowingItem(icon, "§a" + srv.name() + " §7(This Server)", lore)
                        : GuiItemFactory.createItem(icon, "§b" + srv.name(), lore);
                if (!isHere && plugin.isVelocityProxy() && srv.isRunning() && !srv.isVelocity()) {
                    tagTargetServer(item, connectTarget);
                }
                ItemMeta im = item.getItemMeta();
                if (im != null) {
                    im.getPersistentDataContainer().set(instanceIdKey, PersistentDataType.STRING, srv.instanceId());
                    item.setItemMeta(im);
                }
                inv.setItem(FLEET_SLOTS[idx++], item);
            }
            return;
        }

        // Fallback: combine SQL heartbeats, Velocity GetServers, config server-selector, and this local server
        Map<String, LocalFleetEntry> entries = new LinkedHashMap<>();
        String localKey = localServerName.toLowerCase(Locale.ROOT);
        entries.put(localKey, new LocalFleetEntry(
                localServerName,
                plugin.getConfig().getString("server.mode", "smp"),
                Bukkit.getOnlinePlayers().size(),
                Bukkit.getMaxPlayers(),
                Bukkit.getTPS().length > 0 ? Math.min(20.0, Bukkit.getTPS()[0]) : 20.0,
                true,
                true
        ));

        long now = System.currentTimeMillis();
        for (var st : BadApple.getAllServerStatuses()) {
            String key = st.serverName().toLowerCase(Locale.ROOT);
            boolean online = (now - st.updatedAt()) <= 20_000L;
            entries.put(key, new LocalFleetEntry(
                    st.serverName(), st.serverMode(), st.onlinePlayers(), st.maxPlayers(),
                    st.tps(), online, key.equals(localKey)));
        }
        for (String dyn : ServerSelector.getDiscoveredServers()) {
            String key = dyn.toLowerCase(Locale.ROOT);
            entries.putIfAbsent(key, new LocalFleetEntry(dyn, dyn, 0, 0, 20.0, true, key.equals(localKey)));
        }
        ConfigurationSection selCfg = plugin.getConfig().getConfigurationSection("server-selector.servers");
        if (selCfg != null) {
            for (String id : selCfg.getKeys(false)) {
                ConfigurationSection s = selCfg.getConfigurationSection(id);
                if (s == null) continue;
                String target = s.getString("server", id);
                String key = target.toLowerCase(Locale.ROOT);
                entries.putIfAbsent(key, new LocalFleetEntry(target, target, 0, 0, 20.0, false, key.equals(localKey)));
            }
        }

        int idx = 0;
        for (LocalFleetEntry e : entries.values()) {
            if (idx >= FLEET_SLOTS.length) break;
            Material icon = iconForServer("paper", e.mode());
            List<String> lore = new ArrayList<>();
            lore.add("§7Status: " + (e.online() ? "§a● Online" : "§c● Offline"));
            lore.add("§7Profile: §e" + e.mode().toUpperCase(Locale.ROOT));
            if (e.maxPlayers() > 0) {
                lore.add(String.format(Locale.US, "§7Players: §f%d/%d §8• §a%.1f TPS",
                        e.onlinePlayers(), e.maxPlayers(), e.tps()));
            }
            if (e.isHere()) {
                lore.add("§a✔ You are currently on this server.");
            } else if (plugin.isVelocityProxy()) {
                lore.add("§eClick to connect via Velocity.");
            }
            ItemStack item = e.isHere()
                    ? GuiItemFactory.createGlowingItem(icon, "§a" + e.name() + " §7(This Server)", lore)
                    : GuiItemFactory.createItem(icon, "§b" + e.name(), lore);
            if (!e.isHere() && plugin.isVelocityProxy()) {
                tagTargetServer(item, e.name());
            }
            inv.setItem(FLEET_SLOTS[idx++], item);
        }
    }

    private void tagTargetServer(ItemStack item, String serverName) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(targetServerKey, PersistentDataType.STRING, serverName);
            item.setItemMeta(meta);
        }
    }

    private static Material iconForServer(String software, String profile) {
        if ("velocity".equalsIgnoreCase(software) || "velocity".equalsIgnoreCase(profile)) {
            return Material.RECOVERY_COMPASS;
        }
        String p = profile == null ? "" : profile.toLowerCase(Locale.ROOT);
        if (p.contains("lobby") || p.contains("hub")) return Material.BEACON;
        if (p.contains("creative")) return Material.BRICKS;
        if (p.contains("mini") || p.contains("game")) return Material.DIAMOND_SWORD;
        if (p.contains("smp") || p.contains("survival")) return Material.GRASS_BLOCK;
        return Material.PAPER;
    }

    public void openWizard(Player player) {
        WizardDraft draft = wizardDrafts.computeIfAbsent(player.getUniqueId(), id -> createDefaultWizardDraft());
        Inventory inv = Bukkit.createInventory(new SetupHolder("WIZARD"), 45, "§8BadApple Instance Setup Wizard");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(4, GuiItemFactory.createItem(Material.NETHER_STAR, "§b✦ Guided Server Setup",
                List.of("§7Configure how this server runs,",
                        "§7its profile, database sync,",
                        "§7and Velocity gateway.",
                        "§7Click §aApply & Complete §7when ready.")));

        inv.setItem(10, draft.velocityMode
                ? GuiItemFactory.createGlowingItem(Material.RECOVERY_COMPASS, "§bTopology: §aVelocity Multi-Server",
                List.of("§7Enables /compass server selector,",
                        "§7lobby mode & proxy forwarding.",
                        "§eClick to switch to Standalone."))
                : GuiItemFactory.createItem(Material.GRASS_BLOCK, "§bTopology: §eStandalone Server",
                List.of("§7Single standalone server (no",
                        "§7Velocity proxy integration).",
                        "§eClick to switch to Velocity Network.")));

        inv.setItem(12, GuiItemFactory.createItem(draft.profile.icon(),
                "§6Server Profile: §e" + draft.profile.displayName(),
                List.of("§7" + draft.profile.description(),
                        "§7Config mode: §f" + draft.profile.id(),
                        "§eClick to cycle profile.")));

        inv.setItem(14, GuiItemFactory.createItem(Material.NAME_TAG,
                "§aServer Name / Alias: §f" + (draft.serverName.isBlank() ? "(auto)" : draft.serverName),
                List.of("§7Used for chat tags, heartbeats,",
                        "§7and Velocity server routing.",
                        "§eClick to type name in chat.")));

        List<String> dbLore = new ArrayList<>();
        dbLore.add("§7Backend: " + (draft.postgres ? "§aPostgreSQL (Shared Network)" : "§eSQLite (Local Single-Server)"));
        if (draft.postgres) {
            String host = plugin.getConfig().getString("storage.postgres.host", "127.0.0.1");
            int port = plugin.getConfig().getInt("storage.postgres.port", 5432);
            String db = plugin.getConfig().getString("storage.postgres.database", "badapple");
            dbLore.add("§7Host: §f" + host + ":" + port + "/" + db);
            dbLore.add("§eLeft-click: Switch to SQLite");
            dbLore.add("§bRight-click: Set/Test Postgres in chat");
        } else {
            dbLore.add("§7Recommended for Standalone.");
            dbLore.add("§eLeft-click: Switch to PostgreSQL");
        }
        inv.setItem(16, GuiItemFactory.createItem(draft.postgres ? Material.ENDER_CHEST : Material.CHEST,
                "§dStorage & Sync: " + (draft.postgres ? "§aPostgreSQL" : "§eSQLite"), dbLore));

        // Slot 22: Gateway / Velocity Proxy option
        if (draft.velocityMode) {
            FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
            if (nodeyardClient.isLinked()) {
                List<RemoteServerEntry> proxies = snap.servers().stream().filter(RemoteServerEntry::isVelocity).toList();
                String actionLabel = switch (draft.proxyAction) {
                    case DEPLOY_NEW_PROXY -> "§aDeploy New Velocity Gateway (1 GiB) + Attach";
                    case ATTACH_EXISTING -> proxies.isEmpty()
                            ? "§eAttach to Existing Proxy (none found yet)"
                            : "§bAttach to Existing Proxy: §f" + selectedProxyName(proxies, draft.selectedProxyIndex);
                    case LOCAL_ONLY -> "§7Local BadApple Velocity Mode Only";
                };
                List<String> pLore = new ArrayList<>();
                pLore.add("§7Action: " + actionLabel);
                if (draft.proxyAction == WizardProxyAction.DEPLOY_NEW_PROXY && snap.quota() != null) {
                    boolean fits = snap.quota().canFit(ResourceTier.PROXY_1G);
                    pLore.add("§7Quota Check (1 vCPU, 1 GiB): " + (fits ? "§a✔ Fits License" : "§c✖ Exceeds Quota"));
                }
                pLore.add("§eLeft-click: Cycle gateway action");
                if (draft.proxyAction == WizardProxyAction.ATTACH_EXISTING && proxies.size() > 1) {
                    pLore.add("§bRight-click: Cycle target proxy");
                }
                inv.setItem(22, GuiItemFactory.createItem(Material.LODESTONE, "§bVelocity Gateway Setup", pLore));
            } else {
                boolean paperForwarding = checkPaperVelocityForwarding();
                inv.setItem(22, GuiItemFactory.createItem(Material.COMPASS, "§bExternal Velocity Check",
                        List.of("§7Paper modern forwarding: " + (paperForwarding ? "§aConfigured" : "§eNot detected"),
                                "§7Check §fconfig/paper-global.yml",
                                "§7proxies.velocity.enabled & secret.",
                                "§7(Link Nodeyard for 1-click proxy deploy.)")));
            }
        } else {
            inv.setItem(22, GuiItemFactory.createItem(Material.GRAY_DYE, "§7Velocity Gateway",
                    List.of("§7Disabled in Standalone mode.",
                            "§7Switch Topology to Velocity to configure.")));
        }

        inv.setItem(28, draft.allowVanillaOp
                ? GuiItemFactory.createItem(Material.GOLDEN_APPLE, "§eVanilla OP Override: §cALLOWED",
                List.of("§7Vanilla /op is permitted.", "§eClick to lock (BadApple Groups only)."))
                : GuiItemFactory.createItem(Material.SHIELD, "§aVanilla OP Override: §aLOCKED (Secure)",
                List.of("§7Recommended: 100% BadApple permissions.", "§eClick to allow /op override.")));

        inv.setItem(30, draft.crossServerChat
                ? GuiItemFactory.createItem(Material.ECHO_SHARD, "§bCross-Server Chat: §aON",
                List.of("§7Relays chat via PostgreSQL.", "§eClick to toggle."))
                : GuiItemFactory.createItem(Material.GRAY_DYE, "§7Cross-Server Chat: §cOFF",
                List.of("§7Local server chat only.", "§eClick to toggle.")));

        inv.setItem(34, GuiItemFactory.createGlowingItem(Material.LIME_CONCRETE, "§a§l✔ Apply & Complete Setup",
                List.of("§7Saves configuration, updates server",
                        "§7mode & marks setup complete.",
                        "§aClick to apply now.")));

        inv.setItem(36, GuiItemFactory.createBackButton("§7Return to /setup Hub."));
        inv.setItem(40, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    public void openDeployBuilder(Player player) {
        if (!nodeyardClient.isLinked()) {
            player.sendMessage("§cNodeyard webhook is not linked.");
            return;
        }
        FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
        DeployDraft draft = deployDrafts.computeIfAbsent(player.getUniqueId(), id -> {
            String suffix = String.valueOf(deployCounter.getAndIncrement());
            return new DeployDraft(ServerProfile.MINIGAME, ResourceTier.SMALL_2G, "minigame-" + suffix, true, 0, false);
        });

        Inventory inv = Bukkit.createInventory(new SetupHolder("DEPLOY"), 45, "§8Nodeyard Auto-Connected Deploy");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        List<RemoteServerEntry> proxies = snap.servers().stream().filter(RemoteServerEntry::isVelocity).toList();
        boolean deployingProxyToo = draft.profile != ServerProfile.VELOCITY
                && draft.autoConnectVelocity && proxies.isEmpty() && draft.deployNewProxyWithServer;

        List<ResourceTier> requiredTiers = new ArrayList<>();
        requiredTiers.add(draft.tier);
        if (deployingProxyToo) requiredTiers.add(ResourceTier.PROXY_1G);

        int reqInstances = requiredTiers.size();
        int reqVcpus = requiredTiers.stream().mapToInt(ResourceTier::vcpus).sum();
        int reqRam = requiredTiers.stream().mapToInt(ResourceTier::ramMb).sum();
        int reqDisk = requiredTiers.stream().mapToInt(ResourceTier::diskGb).sum();

        boolean ramValidForProfile = draft.profile == ServerProfile.VELOCITY || draft.tier.ramMb() >= 2048;
        QuotaSummary q = snap.quota();
        boolean fitsQuota = q != null && q.canFit(reqInstances, reqVcpus, reqRam, reqDisk);

        // Slot 4: License Quota Card
        List<String> qLore = new ArrayList<>();
        if (q != null) {
            qLore.add("§7Plan: §e" + q.planName());
            qLore.add("§7Need: §f" + reqInstances + " inst §8• §f" + reqVcpus + " vCPU §8• §f" + reqRam + " MiB §8• §f" + reqDisk + " GiB");
            qLore.add("§7Free: §a" + q.remainingInstances() + " inst §8• §a" + q.remainingVcpus() + " vCPU §8• §a"
                    + q.remainingRamMb() + " MiB §8• §a" + q.remainingDiskGb() + " GiB");
            if (fitsQuota) {
                qLore.add("§a✔ Sufficient license resources available.");
            } else {
                for (String reason : q.getShortfallReasons(reqInstances, reqVcpus, reqRam, reqDisk)) {
                    qLore.add("§c✖ " + reason);
                }
            }
        } else {
            qLore.add("§eFetching license quota from Nodeyard...");
        }
        inv.setItem(4, GuiItemFactory.createItem(Material.ENCHANTED_BOOK, "§6License Resource Check", qLore));

        // Slots 10..14: Profile Picker
        ServerProfile[] profiles = ServerProfile.values();
        for (int i = 0; i < profiles.length; i++) {
            ServerProfile p = profiles[i];
            boolean sel = draft.profile == p;
            List<String> pLore = new ArrayList<>();
            pLore.add("§7" + p.description());
            pLore.add("§7Software: §f" + p.defaultSoftware() + " §8| §7Default: §e" + p.defaultTier().label());
            pLore.add(sel ? "§a✔ Selected" : "§eClick to select.");
            inv.setItem(10 + i, sel
                    ? GuiItemFactory.createGlowingItem(p.icon(), "§a" + p.displayName(), pLore)
                    : GuiItemFactory.createItem(p.icon(), "§b" + p.displayName(), pLore));
        }

        // Slots 19..23: Resource Tier Picker
        ResourceTier[] tiers = ResourceTier.values();
        for (int i = 0; i < tiers.length; i++) {
            ResourceTier t = tiers[i];
            boolean sel = draft.tier == t;
            boolean tooSmall = draft.profile != ServerProfile.VELOCITY && t.ramMb() < 2048;
            boolean tierFits = q == null || q.canFit(t);
            Material mat = tooSmall ? Material.BARRIER
                    : !tierFits ? Material.RED_STAINED_GLASS_PANE
                    : sel ? Material.EMERALD_BLOCK : Material.IRON_BLOCK;
            List<String> tLore = new ArrayList<>();
            tLore.add("§7Specs: §f" + t.vcpus() + " vCPU §8• §f" + t.ramMb() + " MiB RAM §8• §f" + t.diskGb() + " GiB Disk");
            if (tooSmall) {
                tLore.add("§c✖ Paper/Purpur servers require >= 2048 MiB RAM.");
            } else if (!tierFits) {
                tLore.add("§c✖ Exceeds remaining license quota.");
            } else {
                tLore.add(sel ? "§a✔ Selected Tier" : "§eClick to select tier.");
            }
            inv.setItem(19 + i, sel && !tooSmall && tierFits
                    ? GuiItemFactory.createGlowingItem(mat, "§a" + t.label(), tLore)
                    : GuiItemFactory.createItem(mat, (tooSmall || !tierFits ? "§c" : "§b") + t.label(), tLore));
        }

        // Slot 29: Instance Name
        inv.setItem(29, GuiItemFactory.createItem(Material.NAME_TAG, "§eServer Name: §f" + draft.name,
                List.of("§7Used as VM hostname & Velocity alias.", "§eClick to type name in chat.")));

        // Slot 30: Cluster Plugin Sync
        if (draft.profile != ServerProfile.VELOCITY) {
            List<String> syncLore = List.of(
                    "§7Auto-Sync: " + (draft.syncClusterPlugins ? "§aON" : "§cOFF"),
                    "§7Copies enabled plugins (BadApple,",
                    "§7ViaVersion, ViaBackwards, etc.)",
                    "§7from your cluster before first boot.",
                    "§eClick to toggle.");
            inv.setItem(30, draft.syncClusterPlugins
                    ? GuiItemFactory.createGlowingItem(Material.ENDER_CHEST, "§dCluster Plugin Sync: §aON", syncLore)
                    : GuiItemFactory.createItem(Material.CHEST, "§dCluster Plugin Sync: §cOFF", syncLore));
        }

        // Slot 31: Auto-Connect Velocity
        if (draft.profile == ServerProfile.VELOCITY) {
            inv.setItem(31, GuiItemFactory.createItem(Material.RECOVERY_COMPASS, "§bVelocity Gateway",
                    List.of("§7This deploys a standalone Velocity", "§7gateway ready to link backends.")));
        } else {
            List<String> vLore = new ArrayList<>();
            vLore.add("§7Auto-Connect: " + (draft.autoConnectVelocity ? "§aON" : "§cOFF"));
            if (draft.autoConnectVelocity) {
                if (!proxies.isEmpty()) {
                    vLore.add("§7Target Proxy: §b" + selectedProxyName(proxies, draft.selectedProxyIndex));
                    if (proxies.size() > 1) vLore.add("§bRight-click: Cycle target proxy");
                } else {
                    vLore.add("§7No Velocity proxy deployed yet.");
                    vLore.add("§7Deploy new 1 GiB proxy too: "
                            + (draft.deployNewProxyWithServer ? "§aYES (+1 vCPU, 1 GiB)" : "§cNO"));
                    vLore.add("§bRight-click: Toggle +Deploy Proxy");
                }
            }
            vLore.add("§eLeft-click: Toggle Auto-Connect");
            inv.setItem(31, GuiItemFactory.createItem(Material.ENDER_PEARL, "§bVelocity Auto-Link", vLore));
        }

        // Slot 33: Deploy Button
        boolean busy = deployInFlight.contains(player.getUniqueId());
        boolean canDeploy = !busy && ramValidForProfile && fitsQuota && draft.name.length() >= 2;
        List<String> goLore = new ArrayList<>();
        if (busy) {
            goLore.add("§eDeployment request in flight...");
        } else if (!ramValidForProfile) {
            goLore.add("§cSelect >= 2 GiB RAM for Paper servers.");
        } else if (!fitsQuota) {
            goLore.add("§cBlocked: insufficient license resources.");
        } else {
            goLore.add("§7Profile: §e" + draft.profile.displayName());
            goLore.add("§7Tier: §f" + draft.tier.label() + (deployingProxyToo ? " §b+ 1 GiB Velocity Proxy" : ""));
            goLore.add("§aClick to deploy on Nodeyard!");
        }
        inv.setItem(33, canDeploy
                ? GuiItemFactory.createGlowingItem(Material.LIME_CONCRETE, "§a§l🚀 Deploy Auto-Connected Server", goLore)
                : GuiItemFactory.createItem(Material.RED_CONCRETE, "§c✖ Cannot Deploy Yet", goLore));

        inv.setItem(36, GuiItemFactory.createBackButton("§7Return to /setup Hub."));
        inv.setItem(40, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getInventory().getHolder() instanceof SetupHolder holder)) return;
        event.setCancelled(true);
        if (event.getRawSlot() < 0 || event.getRawSlot() >= event.getInventory().getSize()) return;
        int slot = event.getRawSlot();

        switch (holder.view) {
            case "HUB" -> handleHubClick(player, slot, event.getCurrentItem(), event.getClick().isRightClick());
            case "WIZARD" -> handleWizardClick(player, slot, event.getClick().isRightClick());
            case "DEPLOY" -> handleDeployClick(player, slot, event.getClick().isRightClick());
            case "SERVER_DETAIL" -> handleServerDetailClick(player, slot, holder.targetId,
                    event.getClick().isRightClick(), event.getClick().isShiftClick());
            case "SERVER_PLUGINS" -> handleRemotePluginsClick(player, slot, holder.targetId, event.getCurrentItem(),
                    event.getClick().isRightClick(), event.getClick().isShiftClick());
            case "SERVER_PLUGIN_SEARCH" -> handleRemotePluginSearchClick(player, slot, holder.targetId,
                    event.getCurrentItem(), event.getClick().isRightClick());
            case "CONFIRM_DELETE" -> handleConfirmDeleteClick(player, slot, holder.targetId);
            default -> { }
        }
    }

    private void openServerDetail(Player player, RemoteServerEntry srv) {
        if (srv == null) {
            openMainHub(player);
            return;
        }
        Inventory inv = Bukkit.createInventory(new SetupHolder("SERVER_DETAIL", srv.instanceId()),
                36, "§8Manage: " + srv.name());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        String statusBadge = srv.isRunning() ? "§a● Running" : "§c● " + srv.status();
        inv.setItem(4, GuiItemFactory.createItem(iconForServer(srv.software(), srv.profile()), "§b" + srv.name(), List.of(
                "§7Instance ID: §8" + srv.instanceId(),
                "§7Status: " + statusBadge + " §8(" + srv.bootstrapStatus() + ")",
                "§7Software: §e" + srv.software() + " " + srv.version() + " §8(" + srv.profile() + ")",
                "§7Resources: §f" + srv.vcpus() + " vCPU • " + srv.ramMb() + " MiB • " + srv.diskGb() + " GiB",
                srv.linkedProxyName().isBlank() ? "§7Proxy: §8None" : "§7Proxy: §b" + srv.linkedProxyName() + " (" + srv.velocityAlias() + ")"
        )));

        String connectTarget = !srv.velocityAlias().isBlank() ? srv.velocityAlias() : srv.name();
        if (plugin.isVelocityProxy() && srv.isRunning() && !srv.isVelocity()) {
            inv.setItem(10, GuiItemFactory.createItem(Material.ENDER_PEARL, "§aQuick-Join Server",
                    Collections.singletonList("§eConnect to §f" + connectTarget + " §evia Velocity.")));
        }
        inv.setItem(11, GuiItemFactory.createItem(Material.LIME_WOOL, "§aStart Server",
                Collections.singletonList("§eSend start power action via Nodeyard.")));
        inv.setItem(12, GuiItemFactory.createItem(Material.YELLOW_WOOL, "§eGraceful Shutdown",
                Collections.singletonList("§7Cleanly shut down this VM/server.")));
        inv.setItem(13, GuiItemFactory.createItem(Material.ORANGE_WOOL, "§6Reboot Server",
                Collections.singletonList("§eRestart this VM/server.")));
        inv.setItem(14, GuiItemFactory.createItem(Material.RED_WOOL, "§cForce Stop",
                Collections.singletonList("§cImmediate hard power off.")));
        inv.setItem(15, GuiItemFactory.createItem(Material.COMMAND_BLOCK, "§bSend Console Command",
                Collections.singletonList("§eRun an RCON/console command on this server.")));
        if (!srv.isVelocity()) {
            inv.setItem(16, GuiItemFactory.createItem(Material.COMPASS, "§bSync to Network /compass",
                    Collections.singletonList("§eBroadcast this server shortcut to all lobbies.")));
        }
        inv.setItem(20, GuiItemFactory.createGlowingItem(Material.BOOKSHELF, "§dManage & Install Plugins",
                List.of("§7View installed plugins, install from",
                        "§7Modrinth or 1-click presets, toggle,",
                        "§7delete, or sync cluster plugins.",
                        "§eClick to open Plugin Manager.")));
        FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
        if (!srv.instanceId().equals(snap.currentInstanceId())) {
            inv.setItem(21, GuiItemFactory.createItem(Material.ENDER_CHEST, "§bSync Cluster Plugins Here",
                    List.of("§7Copies enabled plugins (BadApple,",
                            "§7ViaVersion, ViaBackwards, etc.)",
                            "§7from this cluster peer to §f" + srv.name() + "§7.",
                            "§eLeft-click: Sync JARs",
                            "§6Right-click: Sync + Restart Service")));
        }
        inv.setItem(22, GuiItemFactory.createItem(Material.TNT, "§4Decommission / Delete Server",
                List.of("§cPermanently deletes this Nodeyard VM", "§cand frees your license quota.")));
        inv.setItem(24, GuiItemFactory.createItem(Material.REPEATER, "§6Restart Minecraft Service",
                List.of("§7Fast systemd restart (~4s) to load",
                        "§7newly installed or synced plugins.")));

        inv.setItem(30, GuiItemFactory.createBackButton("§7Return to Server Fleet."));
        inv.setItem(31, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openRemotePluginsMenu(Player player, RemoteServerEntry srv) {
        if (srv == null) {
            openMainHub(player);
            return;
        }
        RemotePluginListResponse cached = cachedRemotePlugins.get(player.getUniqueId());
        renderRemotePluginsMenu(player, srv, cached, true);
        nodeyardClient.listRemotePluginsAsync(srv.instanceId()).thenAccept(res ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) return;
                    if (res.ok()) cachedRemotePlugins.put(player.getUniqueId(), res);
                    if (player.getOpenInventory().getTopInventory().getHolder() instanceof SetupHolder h
                            && "SERVER_PLUGINS".equals(h.view) && srv.instanceId().equals(h.targetId)) {
                        renderRemotePluginsMenu(player, srv, res, false);
                    }
                }));
    }

    private void renderRemotePluginsMenu(Player player, RemoteServerEntry srv,
                                         RemotePluginListResponse res, boolean loading) {
        Inventory inv = Bukkit.createInventory(new SetupHolder("SERVER_PLUGINS", srv.instanceId()),
                54, "§8Plugins: " + srv.name());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(1, GuiItemFactory.createGlowingItem(Material.COMPASS, "§bSearch Modrinth Plugins",
                List.of("§7Search & install plugins onto §f" + srv.name(),
                        "§eLeft-click: Type search query in chat",
                        "§bRight-click: Browse popular plugins")));
        inv.setItem(2, GuiItemFactory.createItem(Material.ENDER_CHEST, "§dSync From Cluster Peer",
                List.of("§7Copies enabled plugins (incl. snapshot",
                        "§7ViaVersion/ViaBackwards/BadApple) from",
                        "§7your cluster onto §f" + srv.name() + "§7.",
                        "§eLeft-click: Sync JARs",
                        "§6Right-click: Sync + Restart Service")));
        inv.setItem(3, GuiItemFactory.createItem(Material.CLOCK, "§aQuick-Install: ViaVersion",
                List.of(srv.isVelocity()
                                ? "§7Installs ViaVersion on this proxy."
                                : "§7Installs ViaVersion + ViaBackwards",
                        "§7for multi-version client support.",
                        "§eClick to install from Modrinth.")));
        inv.setItem(4, GuiItemFactory.createItem(iconForServer(srv.software(), srv.profile()),
                "§b" + srv.name() + " §7(" + srv.software() + " " + srv.version() + ")",
                loading
                        ? List.of("§eLoading installed plugins...")
                        : (res != null && res.ok()
                        ? List.of("§7Installed JARs: §a" + res.plugins().size(), "§7Click a plugin to toggle, Shift+Right to delete.")
                        : List.of("§c" + (res != null ? res.error() : "Could not load plugins.")))));
        if (!srv.isVelocity()) {
            inv.setItem(5, GuiItemFactory.createGlowingItem(Material.APPLE, "§cQuick-Install: BadApple Latest",
                    List.of("§7Installs/updates latest BadApple JAR",
                            "§7from GitHub Release onto §f" + srv.name() + "§7.",
                            "§eClick to install.")));
        }
        inv.setItem(6, GuiItemFactory.createItem(Material.PRISMARINE_SHARD, "§3Quick-Install: Geyser + Floodgate",
                List.of("§7Allows Bedrock Edition players to join.", "§eClick to install from Modrinth.")));
        inv.setItem(7, GuiItemFactory.createItem(Material.REPEATER, "§6Restart Minecraft Service",
                List.of("§7Applies installed, toggled, or synced", "§7plugins on §f" + srv.name() + "§7.")));
        inv.setItem(8, GuiItemFactory.createItem(Material.SUNFLOWER, "§eRefresh Plugin List",
                Collections.singletonList("§7Re-scan plugins folder on " + srv.name())));

        if (res != null && res.ok()) {
            int idx = 0;
            for (RemotePluginEntry entry : res.plugins()) {
                if (idx >= FLEET_SLOTS.length) break;
                Material mat = !entry.enabled() ? Material.GRAY_DYE
                        : entry.managed() ? Material.SHIELD
                        : (entry.file().toLowerCase(Locale.ROOT).startsWith("badapple") ? Material.APPLE : Material.EMERALD);
                String title = (entry.title().isBlank() ? entry.file() : entry.title())
                        + (entry.enabled() ? "" : " §c(Disabled)");
                List<String> lore = new ArrayList<>();
                lore.add("§7File: §f" + entry.file());
                if (!entry.version().isBlank()) lore.add("§7Version: §b" + entry.version());
                lore.add("§7Size: §f" + formatBytes(entry.size()));
                if (entry.managed()) {
                    lore.add("§6Managed by Nodeyard Velocity link.");
                } else {
                    lore.add(entry.enabled() ? "§eLeft-Click: Disable plugin" : "§aLeft-Click: Enable plugin");
                    lore.add("§cShift + Right-Click: Delete JAR");
                }
                ItemStack item = GuiItemFactory.createItem(mat, (entry.enabled() ? "§a" : "§7") + title, lore);
                ItemMeta meta = item.getItemMeta();
                if (meta != null) {
                    meta.getPersistentDataContainer().set(pluginFileKey, PersistentDataType.STRING, entry.file());
                    item.setItemMeta(meta);
                }
                inv.setItem(FLEET_SLOTS[idx++], item);
            }
        }

        inv.setItem(48, GuiItemFactory.createBackButton("§7Return to Manage: " + srv.name()));
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void openRemotePluginSearch(Player player, RemoteServerEntry srv, String query) {
        if (srv == null) {
            openMainHub(player);
            return;
        }
        String cleanQuery = query == null ? "" : query.trim();
        cachedSearchQuery.put(player.getUniqueId(), cleanQuery);
        renderRemotePluginSearch(player, srv, cleanQuery, null, true);
        nodeyardClient.searchRemotePluginsAsync(srv.instanceId(), cleanQuery, 0).thenAccept(res ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) return;
                    if (res.ok()) cachedRemoteSearch.put(player.getUniqueId(), res);
                    if (player.getOpenInventory().getTopInventory().getHolder() instanceof SetupHolder h
                            && "SERVER_PLUGIN_SEARCH".equals(h.view) && srv.instanceId().equals(h.targetId)) {
                        renderRemotePluginSearch(player, srv, cleanQuery, res, false);
                    }
                }));
    }

    private void renderRemotePluginSearch(Player player, RemoteServerEntry srv, String query,
                                          RemotePluginSearchResponse res, boolean loading) {
        Inventory inv = Bukkit.createInventory(new SetupHolder("SERVER_PLUGIN_SEARCH", srv.instanceId()),
                54, "§8Modrinth: " + srv.name());
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        inv.setItem(2, GuiItemFactory.createGlowingItem(Material.COMPASS, "§bNew Search",
                Collections.singletonList("§eClick to enter a Modrinth plugin query in chat.")));
        List<String> infoLore = new ArrayList<>();
        infoLore.add("§7Query: §f" + (query.isBlank() ? "(Popular)" : query));
        infoLore.add("§7Target: §b" + srv.software() + " " + srv.version());
        if (loading) {
            infoLore.add("§eSearching Modrinth...");
        } else if (res != null && res.ok()) {
            infoLore.add("§7Results: §a" + res.projects().size() + " §8(" + res.total() + " total)");
            if (res.relaxedVersion()) {
                infoLore.add("§eUsing loader-compatible releases for " + srv.version());
            }
        } else {
            infoLore.add("§c" + (res != null ? res.error() : "Search failed."));
        }
        inv.setItem(4, GuiItemFactory.createItem(Material.BOOK, "§6Modrinth Search Results", infoLore));
        inv.setItem(6, GuiItemFactory.createItem(Material.ENDER_CHEST, "§dSync Cluster JARs Instead",
                List.of("§7For snapshot JARs not on Modrinth,", "§7click to sync from your cluster.")));

        if (res != null && res.ok()) {
            int idx = 0;
            for (RemoteModrinthProject proj : res.projects()) {
                if (idx >= FLEET_SLOTS.length) break;
                List<String> lore = new ArrayList<>();
                if (!proj.description().isBlank()) {
                    String desc = proj.description().length() > 75
                            ? proj.description().substring(0, 72) + "..." : proj.description();
                    lore.add("§7" + desc);
                }
                lore.add("§7Author: §f" + proj.author() + " §8• §7Downloads: §e" + proj.downloads());
                lore.add("§aLeft-Click: Install Plugin");
                lore.add("§6Right-Click: Install + Restart Service");
                ItemStack item = GuiItemFactory.createItem(Material.ENCHANTED_BOOK, "§b" + proj.title(), lore);
                ItemMeta meta = item.getItemMeta();
                if (meta != null) {
                    meta.getPersistentDataContainer().set(projectIdKey, PersistentDataType.STRING, proj.id());
                    item.setItemMeta(meta);
                }
                inv.setItem(FLEET_SLOTS[idx++], item);
            }
        }

        inv.setItem(48, GuiItemFactory.createBackButton("§7Return to Plugins: " + srv.name()));
        inv.setItem(49, GuiItemFactory.createCloseButton());
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KiB";
        return String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0));
    }

    private void openConfirmDelete(Player player, RemoteServerEntry srv) {
        Inventory inv = Bukkit.createInventory(new SetupHolder("CONFIRM_DELETE", srv.instanceId()),
                27, "§cDelete " + srv.name() + "?");
        GuiItemFactory.fillBorder(inv, Material.RED_STAINED_GLASS_PANE);
        inv.setItem(11, GuiItemFactory.createItem(Material.RED_CONCRETE, "§c§lConfirm Decommission",
                List.of("§cPermanently destroys §f" + srv.name(), "§cThis cannot be undone!")));
        inv.setItem(13, GuiItemFactory.createItem(Material.PAPER, "§e" + srv.name(),
                List.of("§7ID: §8" + srv.instanceId(), "§7Quota freed: §a" + srv.vcpus() + " vCPU, " + srv.ramMb() + " MiB")));
        inv.setItem(15, GuiItemFactory.createItem(Material.GRAY_CONCRETE, "§7Cancel",
                Collections.singletonList("§7Return to server controls.")));
        GuiItemFactory.fillWithGlass(inv, Material.BLACK_STAINED_GLASS_PANE);
        player.openInventory(inv);
    }

    private void handleHubClick(Player player, int slot, ItemStack clicked, boolean rightClick) {
        if (slot == 2) {
            MenuNavigation.navigate(player, "Setup Hub", () -> openMainHub(player), () -> openWizard(player));
            return;
        }
        if (slot == 6) {
            if (nodeyardClient.isLinked()) {
                MenuNavigation.navigate(player, "Setup Hub", () -> openMainHub(player), () -> openDeployBuilder(player));
            } else {
                player.closeInventory();
                player.sendMessage(Component.text("Run ", NamedTextColor.GRAY)
                        .append(Component.text("/setup link <webhookUrl> <token>", NamedTextColor.YELLOW)
                                .clickEvent(ClickEvent.suggestCommand("/setup link "))
                                .hoverEvent(HoverEvent.showText(Component.text("Click to paste /setup link", NamedTextColor.GRAY))))
                        .append(Component.text(" or connect BadApple from your Nodeyard panel.", NamedTextColor.GRAY)));
            }
            return;
        }
        if (slot == 8) {
            player.sendMessage("§eRefreshing server fleet & quota...");
            refreshFleetAndReopen(player, "HUB");
            return;
        }
        if (slot == 48) {
            MenuNavigation.popBack(player);
            return;
        }
        if (slot == 49) {
            player.closeInventory();
            return;
        }
        if (clicked != null && clicked.hasItemMeta()) {
            var pdc = clicked.getItemMeta().getPersistentDataContainer();
            String instId = pdc.get(instanceIdKey, PersistentDataType.STRING);
            String target = pdc.get(targetServerKey, PersistentDataType.STRING);
            if (instId != null && !instId.isBlank() && (rightClick || target == null || target.isBlank())) {
                RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                        .filter(s -> instId.equals(s.instanceId())).findFirst().orElse(null);
                if (srv != null) {
                    openServerDetail(player, srv);
                    return;
                }
            }
            if (target != null && !target.isBlank()) {
                player.closeInventory();
                connectToVelocityServer(player, target);
            }
        }
    }

    private void handleServerDetailClick(Player player, int slot, String instanceId,
                                         boolean rightClick, boolean shiftClick) {
        RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                .filter(s -> instanceId.equals(s.instanceId())).findFirst().orElse(null);
        if (slot == 30) { openMainHub(player); return; }
        if (slot == 31) { player.closeInventory(); return; }
        if (srv == null) { openMainHub(player); return; }

        switch (slot) {
            case 10 -> {
                String connectTarget = !srv.velocityAlias().isBlank() ? srv.velocityAlias() : srv.name();
                player.closeInventory();
                connectToVelocityServer(player, connectTarget);
            }
            case 11, 12, 13, 14 -> {
                String action = switch (slot) {
                    case 11 -> "start";
                    case 12 -> "shutdown";
                    case 13 -> "reboot";
                    default -> "stop";
                };
                player.closeInventory();
                player.sendMessage("§eSending §f" + action + " §eto §b" + srv.name() + "§e...");
                nodeyardClient.powerServerAsync(srv.instanceId(), action).thenAccept(res ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (res.ok()) {
                                player.sendMessage("§a✔ " + res.message());
                                nodeyardClient.fetchStatusAsync();
                            } else {
                                player.sendMessage("§c✖ " + res.message());
                            }
                        }));
            }
            case 15 -> {
                promptInstanceTarget.put(player.getUniqueId(), srv.instanceId());
                chatPrompts.put(player.getUniqueId(), ChatPrompt.REMOTE_COMMAND);
                player.closeInventory();
                player.sendMessage("§eType the console command to run on §b" + srv.name() + " §e(or §ccancel§e):");
            }
            case 16 -> {
                if (!srv.isVelocity()) {
                    String alias = !srv.velocityAlias().isBlank() ? srv.velocityAlias() : srv.name();
                    registerSelectorShortcut(alias, ServerProfile.fromString(srv.profile(), ServerProfile.SMP));
                    player.sendMessage("§a✔ Synced §f" + alias + " §ato network /compass!");
                }
            }
            case 20 -> openRemotePluginsMenu(player, srv);
            case 21 -> {
                boolean restart = rightClick || shiftClick;
                player.closeInventory();
                player.sendMessage("§eSyncing cluster plugins onto §b" + srv.name()
                        + (restart ? " §e(+ restart)..." : "§e..."));
                nodeyardClient.syncRemotePluginsAsync(srv.instanceId(), "", restart).thenAccept(res ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (res.ok()) player.sendMessage("§a✔ " + res.message());
                            else player.sendMessage("§c✖ " + res.message());
                        }));
            }
            case 22 -> openConfirmDelete(player, srv);
            case 24 -> {
                player.closeInventory();
                player.sendMessage("§eRestarting Minecraft service on §b" + srv.name() + "§e...");
                nodeyardClient.restartRemoteServiceAsync(srv.instanceId()).thenAccept(res ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (res.ok()) player.sendMessage("§a✔ " + res.message());
                            else player.sendMessage("§c✖ " + res.message());
                        }));
            }
            default -> { }
        }
    }

    private void handleRemotePluginsClick(Player player, int slot, String instanceId, ItemStack clicked,
                                          boolean rightClick, boolean shiftClick) {
        RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                .filter(s -> instanceId.equals(s.instanceId())).findFirst().orElse(null);
        if (slot == 48) { openServerDetail(player, srv); return; }
        if (slot == 49) { player.closeInventory(); return; }
        if (srv == null) { openMainHub(player); return; }

        switch (slot) {
            case 1 -> {
                if (rightClick) {
                    openRemotePluginSearch(player, srv, "");
                } else {
                    promptInstanceTarget.put(player.getUniqueId(), srv.instanceId());
                    chatPrompts.put(player.getUniqueId(), ChatPrompt.REMOTE_PLUGIN_SEARCH);
                    player.closeInventory();
                    player.sendMessage("§eType the Modrinth plugin name to search for §b" + srv.name() + " §e(or §ccancel§e):");
                }
            }
            case 2 -> {
                player.sendMessage("§eSyncing cluster plugins onto §b" + srv.name()
                        + (rightClick ? " §e(+ restart)..." : "§e..."));
                nodeyardClient.syncRemotePluginsAsync(srv.instanceId(), "", rightClick).thenAccept(res ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message());
                            if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() instanceof SetupHolder h
                                    && "SERVER_PLUGINS".equals(h.view)) {
                                openRemotePluginsMenu(player, srv);
                            }
                        }));
            }
            case 3 -> {
                player.sendMessage("§eInstalling ViaVersion" + (srv.isVelocity() ? "" : " + ViaBackwards")
                        + " onto §b" + srv.name() + "§e...");
                nodeyardClient.installRemotePluginAsync(srv.instanceId(), "P1OZGk5p", false).thenAccept(res -> {
                    if (!srv.isVelocity() && res.ok()) {
                        nodeyardClient.installRemotePluginAsync(srv.instanceId(), "NpvuJQoq", false).thenAccept(res2 ->
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    player.sendMessage((res2.ok() ? "§a✔ " : "§c✖ ") + res2.message());
                                    if (player.isOnline()) openRemotePluginsMenu(player, srv);
                                }));
                    } else {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message());
                            if (player.isOnline()) openRemotePluginsMenu(player, srv);
                        });
                    }
                });
            }
            case 5 -> {
                if (!srv.isVelocity()) {
                    player.sendMessage("§eInstalling latest BadApple onto §b" + srv.name() + "§e...");
                    nodeyardClient.installRemotePluginAsync(srv.instanceId(), "badapple", false).thenAccept(res ->
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message());
                                if (player.isOnline()) openRemotePluginsMenu(player, srv);
                            }));
                }
            }
            case 6 -> {
                player.sendMessage("§eInstalling Geyser + Floodgate onto §b" + srv.name() + "§e...");
                nodeyardClient.installRemotePluginAsync(srv.instanceId(), "wKkoqHrH", false).thenAccept(res ->
                        nodeyardClient.installRemotePluginAsync(srv.instanceId(), "bWrNNfkb", false).thenAccept(res2 ->
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    player.sendMessage((res.ok() ? "§a✔ Geyser ready. " : "§c✖ Geyser: " + res.message() + " ")
                                            + (res2.ok() ? "Floodgate ready." : "Floodgate: " + res2.message()));
                                    if (player.isOnline()) openRemotePluginsMenu(player, srv);
                                })));
            }
            case 7 -> {
                player.closeInventory();
                player.sendMessage("§eRestarting Minecraft service on §b" + srv.name() + "§e...");
                nodeyardClient.restartRemoteServiceAsync(srv.instanceId()).thenAccept(res ->
                        Bukkit.getScheduler().runTask(plugin, () ->
                                player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message())));
            }
            case 8 -> openRemotePluginsMenu(player, srv);
            default -> {
                if (clicked == null || !clicked.hasItemMeta()) return;
                String file = clicked.getItemMeta().getPersistentDataContainer().get(pluginFileKey, PersistentDataType.STRING);
                if (file == null || file.isBlank()) return;
                if (shiftClick && rightClick) {
                    player.sendMessage("§eDeleting §f" + file + " §efrom §b" + srv.name() + "§e...");
                    nodeyardClient.deleteRemotePluginAsync(srv.instanceId(), file).thenAccept(res ->
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message());
                                if (player.isOnline()) openRemotePluginsMenu(player, srv);
                            }));
                } else {
                    boolean currentlyEnabled = !file.endsWith(".disabled");
                    player.sendMessage("§e" + (currentlyEnabled ? "Disabling" : "Enabling") + " §f" + file + "§e...");
                    nodeyardClient.toggleRemotePluginAsync(srv.instanceId(), file, !currentlyEnabled).thenAccept(res ->
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message());
                                if (player.isOnline()) openRemotePluginsMenu(player, srv);
                            }));
                }
            }
        }
    }

    private void handleRemotePluginSearchClick(Player player, int slot, String instanceId, ItemStack clicked, boolean rightClick) {
        RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                .filter(s -> instanceId.equals(s.instanceId())).findFirst().orElse(null);
        if (slot == 48) { openRemotePluginsMenu(player, srv); return; }
        if (slot == 49) { player.closeInventory(); return; }
        if (srv == null) { openMainHub(player); return; }

        if (slot == 2) {
            promptInstanceTarget.put(player.getUniqueId(), srv.instanceId());
            chatPrompts.put(player.getUniqueId(), ChatPrompt.REMOTE_PLUGIN_SEARCH);
            player.closeInventory();
            player.sendMessage("§eType the Modrinth plugin name to search for §b" + srv.name() + " §e(or §ccancel§e):");
            return;
        }
        if (slot == 6) {
            player.closeInventory();
            player.sendMessage("§eSyncing cluster plugins onto §b" + srv.name() + "§e...");
            nodeyardClient.syncRemotePluginsAsync(srv.instanceId(), "", false).thenAccept(res ->
                    Bukkit.getScheduler().runTask(plugin, () ->
                            player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message())));
            return;
        }
        if (clicked == null || !clicked.hasItemMeta()) return;
        String projectId = clicked.getItemMeta().getPersistentDataContainer().get(projectIdKey, PersistentDataType.STRING);
        if (projectId == null || projectId.isBlank()) return;
        player.closeInventory();
        player.sendMessage("§eInstalling plugin §f" + projectId + " §eonto §b" + srv.name()
                + (rightClick ? " §e(+ restart)..." : "§e..."));
        nodeyardClient.installRemotePluginAsync(srv.instanceId(), projectId, rightClick).thenAccept(res ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.sendMessage((res.ok() ? "§a✔ " : "§c✖ ") + res.message());
                    if (res.ok() && player.isOnline()) openRemotePluginsMenu(player, srv);
                }));
    }

    private void handleConfirmDeleteClick(Player player, int slot, String instanceId) {
        RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                .filter(s -> instanceId.equals(s.instanceId())).findFirst().orElse(null);
        if (slot == 15) {
            openServerDetail(player, srv);
            return;
        }
        if (slot == 11) {
            player.closeInventory();
            player.sendMessage("§cDecommissioning §f" + (srv != null ? srv.name() : instanceId) + "§c...");
            nodeyardClient.deleteServerAsync(instanceId).thenAccept(res ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (res.ok()) {
                            player.sendMessage("§a✔ " + res.message());
                            nodeyardClient.fetchStatusAsync();
                        } else {
                            player.sendMessage("§c✖ " + res.message());
                        }
                    }));
        }
    }

    private void handleWizardClick(Player player, int slot, boolean rightClick) {
        WizardDraft draft = wizardDrafts.computeIfAbsent(player.getUniqueId(), id -> createDefaultWizardDraft());
        switch (slot) {
            case 10 -> {
                draft.velocityMode = !draft.velocityMode;
                if (draft.velocityMode) draft.postgres = true;
                openWizard(player);
            }
            case 12 -> {
                int nextIdx = (BACKEND_PROFILES.indexOf(draft.profile) + 1) % BACKEND_PROFILES.size();
                draft.profile = BACKEND_PROFILES.get(nextIdx);
                openWizard(player);
            }
            case 14 -> {
                chatPrompts.put(player.getUniqueId(), ChatPrompt.WIZARD_SERVER_NAME);
                player.closeInventory();
                player.sendMessage("§eType the new Server Name / Velocity Alias in chat (e.g. §flobby§e or §fsmp-1§e), or §ccancel§e:");
            }
            case 16 -> {
                if (rightClick && draft.postgres) {
                    chatPrompts.put(player.getUniqueId(), ChatPrompt.WIZARD_POSTGRES);
                    player.closeInventory();
                    player.sendMessage("§eType PostgreSQL connection as §fhost:port/database username password§e, or §ccancel§e:");
                } else {
                    draft.postgres = !draft.postgres;
                    openWizard(player);
                }
            }
            case 22 -> {
                if (!draft.velocityMode || !nodeyardClient.isLinked()) return;
                FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
                List<RemoteServerEntry> proxies = snap.servers().stream().filter(RemoteServerEntry::isVelocity).toList();
                if (rightClick && draft.proxyAction == WizardProxyAction.ATTACH_EXISTING && !proxies.isEmpty()) {
                    draft.selectedProxyIndex = (draft.selectedProxyIndex + 1) % proxies.size();
                } else {
                    WizardProxyAction[] vals = WizardProxyAction.values();
                    draft.proxyAction = vals[(draft.proxyAction.ordinal() + 1) % vals.length];
                }
                openWizard(player);
            }
            case 28 -> {
                draft.allowVanillaOp = !draft.allowVanillaOp;
                openWizard(player);
            }
            case 30 -> {
                draft.crossServerChat = !draft.crossServerChat;
                openWizard(player);
            }
            case 34 -> applyWizardDraft(player, draft);
            case 36 -> {
                if (!MenuNavigation.popBack(player)) openMainHub(player);
            }
            case 40 -> player.closeInventory();
            default -> { }
        }
    }

    private void handleDeployClick(Player player, int slot, boolean rightClick) {
        DeployDraft draft = deployDrafts.get(player.getUniqueId());
        if (draft == null) {
            openDeployBuilder(player);
            return;
        }
        if (slot >= 10 && slot <= 14) {
            ServerProfile[] profiles = ServerProfile.values();
            draft.profile = profiles[slot - 10];
            draft.tier = draft.profile.defaultTier();
            if (!draft.customNameSet) {
                draft.name = draft.profile.id() + "-" + deployCounter.get();
            }
            openDeployBuilder(player);
            return;
        }
        if (slot >= 19 && slot <= 23) {
            ResourceTier[] tiers = ResourceTier.values();
            ResourceTier chosen = tiers[slot - 19];
            if (draft.profile != ServerProfile.VELOCITY && chosen.ramMb() < 2048) {
                player.sendMessage("§cPaper/Purpur servers require at least 2048 MiB RAM.");
                return;
            }
            draft.tier = chosen;
            openDeployBuilder(player);
            return;
        }
        switch (slot) {
            case 29 -> {
                chatPrompts.put(player.getUniqueId(), ChatPrompt.DEPLOY_SERVER_NAME);
                player.closeInventory();
                player.sendMessage("§eType the new instance name (2-32 lowercase letters/numbers/hyphens), or §ccancel§e:");
            }
            case 30 -> {
                if (draft.profile == ServerProfile.VELOCITY) return;
                draft.syncClusterPlugins = !draft.syncClusterPlugins;
                openDeployBuilder(player);
            }
            case 31 -> {
                if (draft.profile == ServerProfile.VELOCITY) return;
                FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
                List<RemoteServerEntry> proxies = snap.servers().stream().filter(RemoteServerEntry::isVelocity).toList();
                if (rightClick && draft.autoConnectVelocity) {
                    if (!proxies.isEmpty()) {
                        draft.selectedProxyIndex = (draft.selectedProxyIndex + 1) % proxies.size();
                    } else {
                        draft.deployNewProxyWithServer = !draft.deployNewProxyWithServer;
                    }
                } else {
                    draft.autoConnectVelocity = !draft.autoConnectVelocity;
                }
                openDeployBuilder(player);
            }
            case 33 -> dispatchNodeyardDeploy(player, draft);
            case 36 -> {
                if (!MenuNavigation.popBack(player)) openMainHub(player);
            }
            case 40 -> player.closeInventory();
            default -> { }
        }
    }

    private void applyWizardDraft(Player player, WizardDraft draft) {
        if (!draft.serverName.isBlank()) {
            plugin.getConfig().set("server.name", draft.serverName);
        }
        plugin.getConfig().set("server.mode", draft.profile.id());
        plugin.getConfig().set("proxy.type", draft.velocityMode ? "velocity" : "");
        plugin.getConfig().set("chat.cross-server", draft.crossServerChat);
        if (draft.postgres) {
            plugin.getConfig().set("storage.type", "postgres");
        } else {
            plugin.getConfig().set("storage.type", "sqlite");
        }
        plugin.saveConfig();

        if (draft.velocityMode) {
            plugin.enableVelocityIntegration();
        }
        VanillaOpManager.setVanillaOpAllowed(draft.allowVanillaOp);
        if (sqlStorage != null && sqlStorage.isPostgres()) {
            sqlStorage.setSetting("cross_server_chat", String.valueOf(draft.crossServerChat));
        }

        GameMode targetGm = switch (draft.profile) {
            case LOBBY, MINIGAME -> GameMode.ADVENTURE;
            case CREATIVE -> GameMode.CREATIVE;
            default -> GameMode.SURVIVAL;
        };
        boolean pvp = draft.profile == ServerProfile.SMP || draft.profile == ServerProfile.MINIGAME;
        Bukkit.setDefaultGameMode(targetGm);
        for (World w : Bukkit.getWorlds()) w.setPVP(pvp);
        if (playerJoinListener != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                playerJoinListener.applyServerMode(online);
            }
        }

        nodeyardClient.markCompleted(player.getName());
        player.closeInventory();
        player.sendMessage("§a§l✔ Setup Applied! §7Mode: §e" + draft.profile.displayName()
                + " §7| Topology: §b" + (draft.velocityMode ? "Velocity" : "Standalone")
                + (draft.postgres ? " §7(restart to activate new PostgreSQL settings if changed)" : ""));
        VerboseLogger.log("SETUP", player.getName() + " completed /setup wizard (profile=" + draft.profile.id()
                + ", velocity=" + draft.velocityMode + ")");

        if (draft.velocityMode && nodeyardClient.isLinked() && draft.proxyAction != WizardProxyAction.LOCAL_ONLY) {
            FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
            List<RemoteServerEntry> proxies = snap.servers().stream().filter(RemoteServerEntry::isVelocity).toList();
            boolean deployNew = draft.proxyAction == WizardProxyAction.DEPLOY_NEW_PROXY;
            if (deployNew && snap.quota() != null && !snap.quota().canFit(ResourceTier.PROXY_1G)) {
                player.sendMessage("§cSkipped Velocity Gateway deploy: insufficient license quota for 1 GiB proxy.");
                return;
            }
            if (!deployNew && proxies.isEmpty()) {
                player.sendMessage("§eNo existing Velocity proxy found on Nodeyard to attach to.");
                return;
            }
            String proxyId = (!deployNew && !proxies.isEmpty())
                    ? proxies.get(draft.selectedProxyIndex % proxies.size()).instanceId()
                    : "";
            String alias = !draft.serverName.isBlank() ? draft.serverName : ChatListener.resolveServerLabel(plugin);
            String proxyName = alias + "-velocity";
            player.sendMessage("§eRequesting Nodeyard Velocity Gateway " + (deployNew ? "deploy & attach..." : "attach..."));
            nodeyardClient.attachVelocityAsync(deployNew, proxyId, proxyName, alias).thenAccept(res ->
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (res.ok()) {
                            player.sendMessage("§a✔ Nodeyard Velocity: §f" + res.message());
                            nodeyardClient.fetchStatusAsync();
                        } else {
                            player.sendMessage("§c✖ Nodeyard Velocity failed: §f" + res.message());
                        }
                    }));
        }
    }

    private void dispatchNodeyardDeploy(Player player, DeployDraft draft) {
        UUID uuid = player.getUniqueId();
        if (deployInFlight.contains(uuid)) return;
        FleetSnapshot snap = nodeyardClient.getCachedSnapshot();
        List<RemoteServerEntry> proxies = snap.servers().stream().filter(RemoteServerEntry::isVelocity).toList();
        boolean deployingProxyToo = draft.profile != ServerProfile.VELOCITY
                && draft.autoConnectVelocity && proxies.isEmpty() && draft.deployNewProxyWithServer;

        List<ResourceTier> reqTiers = new ArrayList<>();
        reqTiers.add(draft.tier);
        if (deployingProxyToo) reqTiers.add(ResourceTier.PROXY_1G);

        if (snap.quota() != null && !snap.quota().canFitMultiple(reqTiers)) {
            player.sendMessage("§cCannot deploy: license quota exceeded.");
            return;
        }
        if (draft.profile != ServerProfile.VELOCITY && draft.tier.ramMb() < 2048) {
            player.sendMessage("§cPaper servers require at least 2048 MiB RAM.");
            return;
        }

        String targetProxyId = (draft.autoConnectVelocity && !proxies.isEmpty())
                ? proxies.get(draft.selectedProxyIndex % proxies.size()).instanceId()
                : "";
        String newProxyName = deployingProxyToo ? (draft.name + "-proxy") : "";
        String alias = draft.profile == ServerProfile.VELOCITY ? "" : draft.name;

        DeployRequest req = new DeployRequest(
                draft.name,
                draft.profile.id(),
                draft.profile.defaultSoftware(),
                "",
                draft.tier.vcpus(),
                draft.tier.ramMb(),
                draft.tier.diskGb(),
                draft.profile != ServerProfile.VELOCITY && draft.autoConnectVelocity,
                targetProxyId,
                alias,
                deployingProxyToo,
                newProxyName,
                draft.profile != ServerProfile.VELOCITY && draft.syncClusterPlugins
        );

        deployInFlight.add(uuid);
        player.closeInventory();
        player.sendMessage("§eDispatching §f" + draft.name + " §8(§b" + draft.profile.displayName()
                + "§8, §f" + draft.tier.label() + "§8) §eto Nodeyard...");
        VerboseLogger.log("SETUP", player.getName() + " dispatched Nodeyard deploy: " + draft.name + " (" + draft.profile.id() + ")");

        nodeyardClient.deployServerAsync(req).thenAccept(res ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    deployInFlight.remove(uuid);
                    if (res.ok()) {
                        player.sendMessage("§a§l✔ Deployment Started! §f" + res.message());
                        if (draft.profile != ServerProfile.VELOCITY && draft.autoConnectVelocity) {
                            String resolvedAlias = !res.velocityAlias().isBlank() ? res.velocityAlias() : draft.name;
                            registerSelectorShortcut(resolvedAlias, draft.profile);
                        }
                        deployDrafts.remove(uuid);
                        nodeyardClient.fetchStatusAsync();
                    } else {
                        player.sendMessage("§c✖ Nodeyard refused deployment: §f" + res.message());
                    }
                }));
    }

    private void registerSelectorShortcut(String alias, ServerProfile profile) {
        String base = "server-selector.servers." + alias;
        if (!plugin.getConfig().contains(base)) {
            plugin.getConfig().set(base + ".server", alias);
            plugin.getConfig().set(base + ".name", "&b" + alias);
            plugin.getConfig().set(base + ".material", profile.icon().name());
            plugin.getConfig().set(base + ".slot", 13);
            plugin.getConfig().set(base + ".lore", List.of("&7" + profile.description(), "&eClick to join."));
            plugin.saveConfig();
        }
        if (sqlStorage != null && sqlStorage.isEnabled()) {
            YamlConfiguration y = new YamlConfiguration();
            y.set("server", alias);
            y.set("name", "&b" + alias);
            y.set("material", profile.icon().name());
            y.set("slot", 13);
            y.set("lore", List.of("&7" + profile.description(), "&eClick to join."));
            sqlStorage.saveSharedTemplate("selector", alias, y.saveToString());
            ServerSelector.reloadSharedEntries(sqlStorage);
        }
    }

    private void refreshFleetAndReopen(Player player, String targetView) {
        nodeyardClient.fetchStatusAsync().thenAccept(snap ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) return;
                    if (player.getOpenInventory().getTopInventory().getHolder() instanceof SetupHolder holder
                            && holder.view.equals(targetView)) {
                        if ("HUB".equals(targetView)) openMainHub(player);
                        else if ("DEPLOY".equals(targetView)) openDeployBuilder(player);
                        else if ("WIZARD".equals(targetView)) openWizard(player);
                    }
                }));
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChatPrompt(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        ChatPrompt prompt = chatPrompts.remove(player.getUniqueId());
        if (prompt == null) return;

        event.setCancelled(true);
        String raw = event.getMessage().trim();
        if ("cancel".equalsIgnoreCase(raw)) {
            String targetInst = promptInstanceTarget.remove(player.getUniqueId());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                if (prompt == ChatPrompt.DEPLOY_SERVER_NAME) {
                    openDeployBuilder(player);
                } else if (prompt == ChatPrompt.REMOTE_PLUGIN_SEARCH && targetInst != null) {
                    RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                            .filter(s -> targetInst.equals(s.instanceId())).findFirst().orElse(null);
                    openRemotePluginsMenu(player, srv);
                } else if (prompt == ChatPrompt.REMOTE_COMMAND && targetInst != null) {
                    RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                            .filter(s -> targetInst.equals(s.instanceId())).findFirst().orElse(null);
                    openServerDetail(player, srv);
                } else {
                    openWizard(player);
                }
            });
            return;
        }

        switch (prompt) {
            case WIZARD_SERVER_NAME -> {
                String clean = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
                if (clean.isEmpty() || clean.length() > 32) {
                    player.sendMessage("§cName must be 1-32 lowercase letters, numbers, hyphens, or underscores.");
                } else {
                    WizardDraft draft = wizardDrafts.computeIfAbsent(player.getUniqueId(), id -> createDefaultWizardDraft());
                    draft.serverName = clean;
                    player.sendMessage("§aSet Server Name / Alias to §f" + clean + "§a.");
                }
                Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openWizard(player); });
            }
            case DEPLOY_SERVER_NAME -> {
                String clean = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "");
                if (clean.length() < 2 || clean.length() > 32) {
                    player.sendMessage("§cInstance name must be 2-32 lowercase letters, numbers, or hyphens.");
                } else {
                    DeployDraft draft = deployDrafts.get(player.getUniqueId());
                    if (draft != null) {
                        draft.name = clean;
                        draft.customNameSet = true;
                    }
                    player.sendMessage("§aSet deploy instance name to §f" + clean + "§a.");
                }
                Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openDeployBuilder(player); });
            }
            case WIZARD_POSTGRES -> {
                String[] parts = raw.split("\\s+");
                if (parts.length < 3 || !parts[0].contains("/")) {
                    player.sendMessage("§cFormat: host:port/database username password");
                    Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openWizard(player); });
                    return;
                }
                String[] hpDb = parts[0].split("/", 2);
                String[] hp = hpDb[0].split(":", 2);
                String host = hp[0];
                int port = hp.length > 1 ? parsePortOrDefault(hp[1], 5432) : 5432;
                String db = hpDb[1];
                String user = parts[1];
                String pass = parts[2];
                player.sendMessage("§eTesting PostgreSQL connection to §f" + host + ":" + port + "/" + db + "§e...");
                String jdbcUrl = "jdbc:postgresql://" + host + ":" + port + "/" + db;
                try (var conn = DriverManager.getConnection(jdbcUrl, user, pass)) {
                    boolean valid = conn.isValid(5);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (valid) {
                            plugin.getConfig().set("storage.type", "postgres");
                            plugin.getConfig().set("storage.postgres.host", host);
                            plugin.getConfig().set("storage.postgres.port", port);
                            plugin.getConfig().set("storage.postgres.database", db);
                            plugin.getConfig().set("storage.postgres.username", user);
                            plugin.getConfig().set("storage.postgres.password", pass);
                            plugin.saveConfig();
                            player.sendMessage("§a✔ PostgreSQL connected & saved to config.yml!");
                        } else {
                            player.sendMessage("§c✖ PostgreSQL connection check failed.");
                        }
                        if (player.isOnline()) openWizard(player);
                    });
                } catch (Exception ex) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        player.sendMessage("§c✖ PostgreSQL error: §f" + ex.getMessage());
                        if (player.isOnline()) openWizard(player);
                    });
                }
            }
            case REMOTE_COMMAND -> {
                String instId = promptInstanceTarget.remove(player.getUniqueId());
                if (instId == null || instId.isBlank()) return;
                player.sendMessage("§eRunning §f/" + raw + " §eon remote server...");
                nodeyardClient.sendCommandRawAsync(instId, raw).thenAccept(out ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (player.isOnline()) {
                                player.sendMessage("§b[Remote Console] §f" + out);
                            }
                        }));
            }
            case REMOTE_PLUGIN_SEARCH -> {
                String instId = promptInstanceTarget.remove(player.getUniqueId());
                if (instId == null || instId.isBlank()) return;
                RemoteServerEntry srv = nodeyardClient.getCachedSnapshot().servers().stream()
                        .filter(s -> instId.equals(s.instanceId())).findFirst().orElse(null);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) openRemotePluginSearch(player, srv, raw);
                });
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        chatPrompts.remove(uuid);
        promptInstanceTarget.remove(uuid);
        cachedRemotePlugins.remove(uuid);
        cachedRemoteSearch.remove(uuid);
        cachedSearchQuery.remove(uuid);
        deployInFlight.remove(uuid);
    }

    private void connectToVelocityServer(Player player, String serverName) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(b);
            out.writeUTF("Connect");
            out.writeUTF(serverName);
            player.sendPluginMessage(plugin, "BungeeCord", b.toByteArray());
            player.sendMessage("§aConnecting you to §e" + serverName + "§a...");
        } catch (Exception ex) {
            player.sendMessage("§cCould not connect to " + serverName + ".");
        }
    }

    private boolean checkPaperVelocityForwarding() {
        File paperGlobal = new File(plugin.getDataFolder().getParentFile().getParentFile(), "config/paper-global.yml");
        if (!paperGlobal.isFile()) return false;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(paperGlobal);
        return yaml.getBoolean("proxies.velocity.enabled", false);
    }

    private WizardDraft createDefaultWizardDraft() {
        String name = plugin.getConfig().getString("server.name", "");
        ServerProfile profile = ServerProfile.fromString(plugin.getConfig().getString("server.mode", "smp"), ServerProfile.SMP);
        if (profile == ServerProfile.VELOCITY) profile = ServerProfile.SMP;
        boolean vel = plugin.isVelocityProxy();
        boolean pg = "postgres".equalsIgnoreCase(plugin.getConfig().getString("storage.type", "sqlite"));
        boolean allowOp = VanillaOpManager.isVanillaOpAllowed();
        boolean cross = plugin.getConfig().getBoolean("chat.cross-server", false);
        return new WizardDraft(vel, profile, name, pg, allowOp, cross, WizardProxyAction.DEPLOY_NEW_PROXY, 0);
    }

    private static String selectedProxyName(List<RemoteServerEntry> proxies, int index) {
        if (proxies.isEmpty()) return "(none)";
        return proxies.get(Math.floorMod(index, proxies.size())).name();
    }

    private static int parsePortOrDefault(String raw, int fallback) {
        try {
            int p = Integer.parseInt(raw.trim());
            return (p >= 1 && p <= 65535) ? p : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && hasPermission(sender)) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("wizard", "deploy", "status", "link", "unlink", "dismiss")) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        return Collections.emptyList();
    }

    private enum ChatPrompt {
        WIZARD_SERVER_NAME, WIZARD_POSTGRES, DEPLOY_SERVER_NAME, REMOTE_COMMAND, REMOTE_PLUGIN_SEARCH
    }

    private enum WizardProxyAction {
        DEPLOY_NEW_PROXY, ATTACH_EXISTING, LOCAL_ONLY
    }

    private static final class WizardDraft {
        boolean velocityMode;
        ServerProfile profile;
        String serverName;
        boolean postgres;
        boolean allowVanillaOp;
        boolean crossServerChat;
        WizardProxyAction proxyAction;
        int selectedProxyIndex;

        WizardDraft(boolean velocityMode, ServerProfile profile, String serverName, boolean postgres,
                    boolean allowVanillaOp, boolean crossServerChat, WizardProxyAction proxyAction, int selectedProxyIndex) {
            this.velocityMode = velocityMode;
            this.profile = profile;
            this.serverName = serverName == null ? "" : serverName;
            this.postgres = postgres;
            this.allowVanillaOp = allowVanillaOp;
            this.crossServerChat = crossServerChat;
            this.proxyAction = proxyAction;
            this.selectedProxyIndex = selectedProxyIndex;
        }
    }

    private static final class DeployDraft {
        ServerProfile profile;
        ResourceTier tier;
        String name;
        boolean autoConnectVelocity;
        int selectedProxyIndex;
        boolean deployNewProxyWithServer;
        boolean syncClusterPlugins = true;
        boolean customNameSet = false;

        DeployDraft(ServerProfile profile, ResourceTier tier, String name, boolean autoConnectVelocity,
                    int selectedProxyIndex, boolean deployNewProxyWithServer) {
            this.profile = profile;
            this.tier = tier;
            this.name = name;
            this.autoConnectVelocity = autoConnectVelocity;
            this.selectedProxyIndex = selectedProxyIndex;
            this.deployNewProxyWithServer = deployNewProxyWithServer;
        }
    }

    private record LocalFleetEntry(String name, String mode, int onlinePlayers, int maxPlayers,
                                   double tps, boolean online, boolean isHere) {}

    private static final class SetupHolder implements InventoryHolder {
        private final String view;
        private final String targetId;
        private SetupHolder(String view) { this(view, ""); }
        private SetupHolder(String view, String targetId) {
            this.view = view;
            this.targetId = targetId == null ? "" : targetId;
        }
        @Override
        public Inventory getInventory() { return null; }
    }
}
