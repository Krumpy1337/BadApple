package com.krumpy1337.badapple.Local.Claims;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Commands.ModModeManager;
import com.krumpy1337.badapple.Local.Commands.StudioModeManager;
import com.krumpy1337.badapple.Local.GUI.GuiItemFactory;
import com.krumpy1337.badapple.Local.GUI.MenuNavigation;
import com.krumpy1337.badapple.Local.Permissions.GroupManager;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import com.krumpy1337.badapple.Local.Social.DailyPlaytimeManager;
import com.krumpy1337.badapple.Local.Social.GuildManager;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Self-service player chunk claims & container protection (/claim, /unclaim, /trust, /untrust).
 */
public final class ClaimManager implements CommandExecutor, TabCompleter, Listener {
    public static final int BASE_CHUNKS = 4;
    public static final int BONUS_CHUNK_COST = 250;

    public enum TrustTier {
        ACCESS(1),
        CONTAINER(2),
        BUILDER(3);

        private final int level;

        TrustTier(int level) { this.level = level; }
        public int getLevel() { return level; }
        public boolean allows(TrustTier required) { return this.level >= required.level; }

        public static TrustTier parse(String raw) {
            if (raw == null || raw.isBlank()) return BUILDER;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "access", "doors", "use" -> ACCESS;
                case "container", "containers", "chest", "chests" -> CONTAINER;
                default -> BUILDER;
            };
        }
    }

    public static final class ClaimRecord {
        public final String world;
        public final int chunkX;
        public final int chunkZ;
        public final UUID ownerUuid;
        public String ownerName;
        public boolean shareWithGuild = true;
        public boolean pvp = false;
        public boolean explosions = false;
        public boolean publicDoors = false;
        public final long createdAt;
        public final Map<UUID, TrustTier> trusted = new LinkedHashMap<>();
        public final Map<UUID, String> trustedNames = new LinkedHashMap<>();

        public ClaimRecord(String world, int chunkX, int chunkZ, UUID ownerUuid, String ownerName, long createdAt) {
            this.world = world;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.ownerUuid = ownerUuid;
            this.ownerName = ownerName == null ? "Unknown" : ownerName;
            this.createdAt = createdAt;
        }

        public String key() {
            return chunkKey(world, chunkX, chunkZ);
        }
    }

    private final BadApple plugin;
    private final GroupManager groupManager;
    private final File file;
    private final Map<String, ClaimRecord> claims = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> bonusChunks = new ConcurrentHashMap<>();
    private final Set<UUID> bypassPlayers = ConcurrentHashMap.newKeySet();
    private DailyPlaytimeManager playtimeManager;
    private GuildManager guildManager;

    public ClaimManager(BadApple plugin, GroupManager groupManager) {
        this.plugin = plugin;
        this.groupManager = groupManager;
        this.file = new File(plugin.getDataFolder(), "claims.yml");
        load();
    }

    public void setHooks(DailyPlaytimeManager playtimeManager, GuildManager guildManager) {
        this.playtimeManager = playtimeManager;
        this.guildManager = guildManager;
    }

    public static String chunkKey(String world, int cx, int cz) {
        return (world == null ? "world" : world.toLowerCase(Locale.ROOT)) + ":" + cx + ":" + cz;
    }

    public void load() {
        claims.clear();
        bonusChunks.clear();
        if (!file.isFile()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection bonusSec = yml.getConfigurationSection("bonus");
        if (bonusSec != null) {
            for (String u : bonusSec.getKeys(false)) {
                try {
                    bonusChunks.put(UUID.fromString(u), Math.max(0, bonusSec.getInt(u, 0)));
                } catch (IllegalArgumentException ignored) { }
            }
        }
        ConfigurationSection claimSec = yml.getConfigurationSection("claims");
        if (claimSec == null) return;
        for (String key : claimSec.getKeys(false)) {
            ConfigurationSection s = claimSec.getConfigurationSection(key);
            if (s == null) continue;
            String world = s.getString("world", "world");
            int cx = s.getInt("cx");
            int cz = s.getInt("cz");
            String ownerStr = s.getString("ownerUuid", "");
            if (ownerStr.isBlank()) continue;
            try {
                UUID owner = UUID.fromString(ownerStr);
                ClaimRecord rec = new ClaimRecord(world, cx, cz, owner, s.getString("ownerName", "Unknown"),
                        s.getLong("createdAt", System.currentTimeMillis()));
                rec.shareWithGuild = s.getBoolean("shareWithGuild", true);
                rec.pvp = s.getBoolean("pvp", false);
                rec.explosions = s.getBoolean("explosions", false);
                rec.publicDoors = s.getBoolean("publicDoors", false);
                ConfigurationSection tr = s.getConfigurationSection("trusted");
                if (tr != null) {
                    for (String tu : tr.getKeys(false)) {
                        try {
                            UUID uid = UUID.fromString(tu);
                            rec.trusted.put(uid, TrustTier.parse(tr.getString(tu + ".tier", "BUILDER")));
                            rec.trustedNames.put(uid, tr.getString(tu + ".name", tu.substring(0, 8)));
                        } catch (IllegalArgumentException ignored) { }
                    }
                }
                claims.put(rec.key(), rec);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    public synchronized void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (var e : bonusChunks.entrySet()) {
            if (e.getValue() > 0) yml.set("bonus." + e.getKey(), e.getValue());
        }
        for (ClaimRecord rec : claims.values()) {
            String p = "claims." + rec.key().replace(":", "_") + ".";
            yml.set(p + "world", rec.world);
            yml.set(p + "cx", rec.chunkX);
            yml.set(p + "cz", rec.chunkZ);
            yml.set(p + "ownerUuid", rec.ownerUuid.toString());
            yml.set(p + "ownerName", rec.ownerName);
            yml.set(p + "shareWithGuild", rec.shareWithGuild);
            yml.set(p + "pvp", rec.pvp);
            yml.set(p + "explosions", rec.explosions);
            yml.set(p + "publicDoors", rec.publicDoors);
            yml.set(p + "createdAt", rec.createdAt);
            for (var te : rec.trusted.entrySet()) {
                yml.set(p + "trusted." + te.getKey() + ".tier", te.getValue().name());
                yml.set(p + "trusted." + te.getKey() + ".name", rec.trustedNames.getOrDefault(te.getKey(), "Player"));
            }
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yml.save(file);
        } catch (IOException ignored) { }
    }

    public ClaimRecord getClaimAt(Location loc) {
        if (loc == null || loc.getWorld() == null) return null;
        return claims.get(chunkKey(loc.getWorld().getName(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4));
    }

    public ClaimRecord getClaim(String world, int cx, int cz) {
        return claims.get(chunkKey(world, cx, cz));
    }

    public List<ClaimRecord> getClaimsByOwner(UUID owner) {
        List<ClaimRecord> out = new ArrayList<>();
        for (ClaimRecord c : claims.values()) {
            if (c.ownerUuid.equals(owner)) out.add(c);
        }
        return out;
    }

    public int getClaimCount(UUID owner) {
        int count = 0;
        for (ClaimRecord c : claims.values()) {
            if (c.ownerUuid.equals(owner)) count++;
        }
        return count;
    }

    public int getBonusChunks(UUID owner) {
        return bonusChunks.getOrDefault(owner, 0);
    }

    public void addBonusChunks(UUID owner, int delta) {
        if (owner == null || delta <= 0) return;
        bonusChunks.merge(owner, delta, Integer::sum);
        save();
    }

    public int getMaxClaims(Player player) {
        if (player == null) return BASE_CHUNKS;
        if (groupManager.isServerOwner(player)
                || VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.claims.unlimited")
                || player.hasPermission("badapple.admin")) {
            return Integer.MAX_VALUE;
        }
        int ptBonus = (int) Math.min(20L, groupManager.getPlaytimeSeconds(player) / 7200L);
        return BASE_CHUNKS + ptBonus + getBonusChunks(player.getUniqueId());
    }

    public boolean isBypassing(Player player) {
        if (player == null) return false;
        if (bypassPlayers.contains(player.getUniqueId())) return true;
        boolean staffCap = groupManager.isServerOwner(player)
                || VanillaOpManager.isEffectiveOp(player)
                || player.hasPermission("badapple.claims.bypass")
                || player.hasPermission("badapple.admin");
        return staffCap && (ModModeManager.isInModMode(player) || StudioModeManager.isInStudio(player));
    }

    public TrustTier getEffectiveTrust(ClaimRecord claim, Player player) {
        if (claim == null || player == null) return TrustTier.BUILDER;
        if (claim.ownerUuid.equals(player.getUniqueId()) || isBypassing(player)) return TrustTier.BUILDER;
        TrustTier direct = claim.trusted.get(player.getUniqueId());
        if (direct != null) return direct;
        if (claim.shareWithGuild && guildManager != null && guildManager.isSameGuild(claim.ownerUuid, player.getUniqueId())) {
            return TrustTier.BUILDER;
        }
        return null;
    }

    public boolean hasAccess(ClaimRecord claim, Player player, TrustTier required) {
        if (claim == null) return true;
        TrustTier tier = getEffectiveTrust(claim, player);
        if (tier != null && tier.allows(required)) return true;
        return required == TrustTier.ACCESS && claim.publicDoors;
    }

    public String claimChunk(Player player, Location loc) {
        if (player == null || loc == null || loc.getWorld() == null) return "Invalid location.";
        int cx = loc.getBlockX() >> 4;
        int cz = loc.getBlockZ() >> 4;
        String key = chunkKey(loc.getWorld().getName(), cx, cz);
        ClaimRecord existing = claims.get(key);
        if (existing != null) {
            return existing.ownerUuid.equals(player.getUniqueId())
                    ? "§eYou already own this chunk."
                    : "§cThis chunk is already claimed by §f" + existing.ownerName + "§c.";
        }
        int used = getClaimCount(player.getUniqueId());
        int max = getMaxClaims(player);
        if (used >= max) {
            return "§cClaim limit reached (§f" + used + "/" + max + "§c). Earn playtime or buy +1 slot in §e/claim§c!";
        }
        ClaimRecord rec = new ClaimRecord(loc.getWorld().getName(), cx, cz,
                player.getUniqueId(), player.getName(), System.currentTimeMillis());
        claims.put(key, rec);
        save();
        showChunkBorders(player, loc.getWorld(), cx, cz);
        return "§a✔ Claimed chunk (§f" + cx + ", " + cz + "§a) in §b" + loc.getWorld().getName() + "§a!";
    }

    public String unclaimChunk(Player player, Location loc) {
        if (player == null || loc == null || loc.getWorld() == null) return "Invalid location.";
        ClaimRecord existing = getClaimAt(loc);
        if (existing == null) return "§7This chunk is not claimed.";
        if (!existing.ownerUuid.equals(player.getUniqueId()) && !isBypassing(player)
                && !player.hasPermission("badapple.claims.bypass")) {
            return "§cThis claim belongs to §f" + existing.ownerName + "§c.";
        }
        claims.remove(existing.key());
        save();
        return "§eUnclaimed chunk (§f" + existing.chunkX + ", " + existing.chunkZ + "§e).";
    }

    public void showChunkBorders(Player player, World world, int cx, int cz) {
        if (player == null || world == null) return;
        int minX = cx << 4;
        int minZ = cz << 4;
        int maxX = minX + 16;
        int maxZ = minZ + 16;
        double y = Math.max(world.getMinHeight() + 2, player.getLocation().getY() + 1.2);
        for (int pass = 0; pass < 4; pass++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline() || !player.getWorld().equals(world)) return;
                for (int i = 0; i <= 16; i += 2) {
                    player.spawnParticle(Particle.HAPPY_VILLAGER, minX + i, y, minZ, 1, 0, 0, 0, 0);
                    player.spawnParticle(Particle.HAPPY_VILLAGER, minX + i, y, maxZ, 1, 0, 0, 0, 0);
                    player.spawnParticle(Particle.HAPPY_VILLAGER, minX, y, minZ + i, 1, 0, 0, 0, 0);
                    player.spawnParticle(Particle.HAPPY_VILLAGER, maxX, y, minZ + i, 1, 0, 0, 0, 0);
                }
            }, pass * 30L);
        }
    }

    public Map<String, Object> getSummary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalClaims", claims.size());
        Map<String, Integer> byOwner = new HashMap<>();
        for (ClaimRecord rec : claims.values()) {
            byOwner.merge(rec.ownerName, 1, Integer::sum);
        }
        out.put("owners", byOwner);
        List<Map<String, Object>> recent = new ArrayList<>();
        claims.values().stream().limit(50).forEach(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("world", c.world);
            m.put("chunkX", c.chunkX);
            m.put("chunkZ", c.chunkZ);
            m.put("owner", c.ownerName);
            m.put("guildShared", c.shareWithGuild);
            m.put("trustedCount", c.trusted.size());
            recent.add(m);
        });
        out.put("claims", recent);
        return out;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can manage land claims.");
            return true;
        }
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("unclaim".equals(cmd)) {
            player.sendMessage(unclaimChunk(player, player.getLocation()));
            return true;
        }
        if ("trust".equals(cmd)) {
            if (args.length < 1) {
                player.sendMessage("§cUsage: /trust <player> [access|container|builder]");
                return true;
            }
            handleTrust(player, args[0], args.length >= 2 ? args[1] : "builder");
            return true;
        }
        if ("untrust".equals(cmd)) {
            if (args.length < 1) {
                player.sendMessage("§cUsage: /untrust <player>");
                return true;
            }
            handleUntrust(player, args[0]);
            return true;
        }

        if (args.length == 0) {
            MenuNavigation.reset(player);
            openClaimGui(player);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "here", "add" -> player.sendMessage(claimChunk(player, player.getLocation()));
            case "unclaim", "remove" -> player.sendMessage(unclaimChunk(player, player.getLocation()));
            case "view", "border", "borders" -> {
                Chunk ch = player.getLocation().getChunk();
                showChunkBorders(player, ch.getWorld(), ch.getX(), ch.getZ());
                player.sendMessage("§aShowing chunk borders for (§f" + ch.getX() + ", " + ch.getZ() + "§a).");
            }
            case "bypass" -> {
                if (!player.hasPermission("badapple.claims.bypass") && !player.hasPermission("badapple.admin")
                        && !groupManager.isServerOwner(player)) {
                    player.sendMessage("§cNo permission.");
                    return true;
                }
                if (bypassPlayers.remove(player.getUniqueId())) player.sendMessage("§eClaim bypass: §cOFF");
                else {
                    bypassPlayers.add(player.getUniqueId());
                    player.sendMessage("§eClaim bypass: §aON");
                }
            }
            case "trust" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /claim trust <player> [access|container|builder]");
                else handleTrust(player, args[1], args.length >= 3 ? args[2] : "builder");
            }
            case "untrust" -> {
                if (args.length < 2) player.sendMessage("§cUsage: /claim untrust <player>");
                else handleUntrust(player, args[1]);
            }
            case "buy" -> buyBonusChunk(player);
            default -> openClaimGui(player);
        }
        return true;
    }

    private void handleTrust(Player owner, String targetName, String tierRaw) {
        ClaimRecord rec = getClaimAt(owner.getLocation());
        if (rec == null || (!rec.ownerUuid.equals(owner.getUniqueId()) && !isBypassing(owner))) {
            owner.sendMessage("§cStand inside your own claim to trust someone.");
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayer(targetName);
        TrustTier tier = TrustTier.parse(tierRaw);
        rec.trusted.put(target.getUniqueId(), tier);
        rec.trustedNames.put(target.getUniqueId(), target.getName() != null ? target.getName() : targetName);
        save();
        owner.sendMessage("§aTrusted §f" + rec.trustedNames.get(target.getUniqueId()) + " §7(" + tier.name() + ") in this chunk.");
    }

    private void handleUntrust(Player owner, String targetName) {
        ClaimRecord rec = getClaimAt(owner.getLocation());
        if (rec == null || (!rec.ownerUuid.equals(owner.getUniqueId()) && !isBypassing(owner))) {
            owner.sendMessage("§cStand inside your own claim to untrust someone.");
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayer(targetName);
        if (rec.trusted.remove(target.getUniqueId()) != null) {
            rec.trustedNames.remove(target.getUniqueId());
            save();
            owner.sendMessage("§eRemoved trust for §f" + targetName + " §ein this chunk.");
        } else {
            owner.sendMessage("§7" + targetName + " is not trusted in this chunk.");
        }
    }

    private void buyBonusChunk(Player player) {
        int coins = groupManager.getCoins(player);
        if (coins < BONUS_CHUNK_COST) {
            player.sendMessage("§cNeed §e" + BONUS_CHUNK_COST + " Coins §cto buy +1 claim chunk (you have §f" + coins + "§c).");
            return;
        }
        groupManager.setCoins(player, coins - BONUS_CHUNK_COST);
        addBonusChunks(player.getUniqueId(), 1);
        player.sendMessage("§a✔ Purchased +1 claim chunk slot! Max claims: §f" + formatMax(getMaxClaims(player)));
    }

    private static String formatMax(int max) {
        return max == Integer.MAX_VALUE ? "∞" : String.valueOf(max);
    }

    public void openClaimGui(Player player) {
        Inventory inv = Bukkit.createInventory(new ClaimGuiHolder(), 27, "§8Land Claims & Protection");
        GuiItemFactory.fillBorder(inv, Material.GRAY_STAINED_GLASS_PANE);

        Chunk ch = player.getLocation().getChunk();
        ClaimRecord rec = getClaimAt(player.getLocation());
        int used = getClaimCount(player.getUniqueId());
        int max = getMaxClaims(player);

        if (rec == null) {
            inv.setItem(10, GuiItemFactory.createGlowingItem(Material.EMERALD_BLOCK, "§a✔ Claim This Chunk",
                    List.of("§7Chunk: §f" + ch.getX() + ", " + ch.getZ(),
                            "§7Used: §e" + used + "§7/§f" + formatMax(max),
                            "§7Click to claim!")));
        } else if (rec.ownerUuid.equals(player.getUniqueId()) || isBypassing(player)) {
            inv.setItem(10, GuiItemFactory.createItem(Material.REDSTONE_BLOCK, "§c✖ Unclaim This Chunk",
                    List.of("§7Owner: §f" + rec.ownerName,
                            "§7Trusted: §e" + rec.trusted.size() + " players",
                            "§7Click to unclaim")));
        } else {
            inv.setItem(10, GuiItemFactory.createItem(Material.BARRIER, "§cClaimed by " + rec.ownerName,
                    List.of("§7Chunk: §f" + ch.getX() + ", " + ch.getZ())));
        }

        inv.setItem(11, GuiItemFactory.createItem(Material.SPYGLASS, "§bShow Chunk Borders",
                List.of("§7Highlights chunk perimeter with particles")));

        inv.setItem(12, GuiItemFactory.createItem(Material.GOLD_INGOT, "§eBuy +1 Claim Slot (" + BONUS_CHUNK_COST + " Coins)",
                List.of("§7Current limit: §f" + used + "§7/§f" + formatMax(max),
                        "§7Your Coins: §e" + groupManager.getCoins(player))));

        boolean ownsHere = rec != null && (rec.ownerUuid.equals(player.getUniqueId()) || isBypassing(player));
        inv.setItem(13, GuiItemFactory.createItem(Material.SHIELD,
                "§dGuild Sharing: " + (ownsHere && rec.shareWithGuild ? "§aON" : "§cOFF"),
                List.of("§7Allow guildmates to build & open chests")));
        inv.setItem(14, GuiItemFactory.createItem(Material.IRON_SWORD,
                "§cChunk PvP: " + (ownsHere && rec.pvp ? "§aON" : "§cOFF"),
                List.of("§7Toggle PvP inside this chunk")));
        inv.setItem(15, GuiItemFactory.createItem(Material.TNT,
                "§6Explosions: " + (ownsHere && rec.explosions ? "§aON" : "§cOFF"),
                List.of("§7Toggle TNT/Creeper block damage")));
        inv.setItem(16, GuiItemFactory.createItem(Material.OAK_DOOR,
                "§aPublic Doors: " + (ownsHere && rec.publicDoors ? "§aON" : "§cOFF"),
                List.of("§7Allow visitors to use doors & buttons")));

        if (MenuNavigation.hasBack(player)) MenuNavigation.placeBackButton(inv, 22, player);
        else inv.setItem(22, GuiItemFactory.createItem(Material.BARRIER, "§cClose", List.of("§7Click to close")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof ClaimGuiHolder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != top) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (MenuNavigation.handleBackClick(player, clicked)) return;

        ClaimRecord rec = getClaimAt(player.getLocation());
        boolean ownsHere = rec != null && (rec.ownerUuid.equals(player.getUniqueId()) || isBypassing(player));
        switch (event.getSlot()) {
            case 10 -> {
                if (rec == null) player.sendMessage(claimChunk(player, player.getLocation()));
                else if (ownsHere) player.sendMessage(unclaimChunk(player, player.getLocation()));
                openClaimGui(player);
            }
            case 11 -> {
                Chunk ch = player.getLocation().getChunk();
                showChunkBorders(player, ch.getWorld(), ch.getX(), ch.getZ());
                player.closeInventory();
            }
            case 12 -> {
                buyBonusChunk(player);
                openClaimGui(player);
            }
            case 13 -> { if (ownsHere) { rec.shareWithGuild = !rec.shareWithGuild; save(); openClaimGui(player); } }
            case 14 -> { if (ownsHere) { rec.pvp = !rec.pvp; save(); openClaimGui(player); } }
            case 15 -> { if (ownsHere) { rec.explosions = !rec.explosions; save(); openClaimGui(player); } }
            case 16 -> { if (ownsHere) { rec.publicDoors = !rec.publicDoors; save(); openClaimGui(player); } }
            case 22 -> player.closeInventory();
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        ClaimRecord rec = getClaimAt(event.getBlock().getLocation());
        if (rec != null && !hasAccess(rec, event.getPlayer(), TrustTier.BUILDER)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cThis land is claimed by §f" + rec.ownerName + "§c.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        ClaimRecord rec = getClaimAt(event.getBlock().getLocation());
        if (rec != null && !hasAccess(rec, event.getPlayer(), TrustTier.BUILDER)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cThis land is claimed by §f" + rec.ownerName + "§c.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        ClaimRecord rec = getClaimAt(event.getBlock().getLocation());
        if (rec != null && !hasAccess(rec, event.getPlayer(), TrustTier.BUILDER)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cThis land is claimed by §f" + rec.ownerName + "§c.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        ClaimRecord rec = getClaimAt(event.getBlock().getLocation());
        if (rec != null && !hasAccess(rec, event.getPlayer(), TrustTier.BUILDER)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cThis land is claimed by §f" + rec.ownerName + "§c.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Block b = event.getClickedBlock();
        if (b == null) return;
        ClaimRecord rec = getClaimAt(b.getLocation());
        if (rec == null) return;
        Material type = b.getType();
        if (isContainer(type)) {
            if (!hasAccess(rec, event.getPlayer(), TrustTier.CONTAINER)) {
                event.setCancelled(true);
                event.getPlayer().sendMessage("§cContainer protected by §f" + rec.ownerName + "§c.");
            }
        } else if (isInteractable(type)) {
            if (!hasAccess(rec, event.getPlayer(), TrustTier.ACCESS)) {
                event.setCancelled(true);
                event.getPlayer().sendMessage("§cProtected by §f" + rec.ownerName + "§c.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Player attacker = null;
        if (event.getDamager() instanceof Player p) attacker = p;
        else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) attacker = p;
        if (attacker == null) return;

        ClaimRecord rec = getClaimAt(event.getEntity().getLocation());
        if (rec == null) return;
        if (event.getEntity() instanceof Player) {
            if (!rec.pvp && !isBypassing(attacker)) {
                event.setCancelled(true);
                attacker.sendMessage("§cPvP is disabled in §f" + rec.ownerName + "'s §cclaim.");
            }
        } else if (event.getEntity() instanceof Animals || event.getEntity() instanceof Villager) {
            if (!hasAccess(rec, attacker, TrustTier.BUILDER)) {
                event.setCancelled(true);
                attacker.sendMessage("§cAnimals/villagers are protected by §f" + rec.ownerName + "§c.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> {
            ClaimRecord rec = getClaimAt(b.getLocation());
            return rec != null && !rec.explosions;
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> {
            ClaimRecord rec = getClaimAt(b.getLocation());
            return rec != null && !rec.explosions;
        });
    }

    private static boolean isContainer(Material m) {
        String n = m.name();
        return n.contains("CHEST") || n.contains("SHULKER_BOX") || n.contains("FURNACE")
                || m == Material.BARREL || m == Material.HOPPER || m == Material.DROPPER
                || m == Material.DISPENSER || m == Material.BREWING_STAND || m == Material.CRAFTER;
    }

    private static boolean isInteractable(Material m) {
        String n = m.name();
        return n.contains("DOOR") || n.contains("GATE") || n.contains("BUTTON")
                || n.contains("PRESSURE_PLATE") || m == Material.LEVER || m == Material.REPEATER
                || m == Material.COMPARATOR || m == Material.NOTE_BLOCK;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("trust".equals(cmd)) {
            if (args.length == 1) return null;
            if (args.length == 2) return List.of("access", "container", "builder");
            return Collections.emptyList();
        }
        if ("untrust".equals(cmd)) return args.length == 1 ? null : Collections.emptyList();
        if ("claim".equals(cmd) && args.length == 1) {
            return List.of("here", "unclaim", "view", "trust", "untrust", "buy", "bypass").stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        return Collections.emptyList();
    }

    private static final class ClaimGuiHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }
}
