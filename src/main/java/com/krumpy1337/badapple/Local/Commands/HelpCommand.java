package com.krumpy1337.badapple.Local.Commands;

import com.krumpy1337.badapple.BadApple;
import com.krumpy1337.badapple.Local.Permissions.VanillaOpManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Displays a categorized, paged Adventure help menu and overrides /help so Paper's default never shadows BadApple.
 */
public final class HelpCommand implements CommandExecutor, TabCompleter, Listener {
    private static final String WIKI_URL = "https://github.com/Krumpy1337/BadApple/wiki";
    private static final int PAGE_SIZE = 7;
    private static final List<String> CATEGORIES = List.of("all", "general", "staff", "admin");

    private static final List<HelpEntry> COMMANDS = List.of(
            // General
            new HelpEntry("/help", "/help [category|page]", "Browse BadApple commands by category or page", "", "general", false),
            new HelpEntry("/ping", "/ping [player]", "Check your ping or view all online players' ping", "", "general", false),
            new HelpEntry("/bal", "/bal [player]", "Check your coin balance", "", "general", false),
            new HelpEntry("/pay", "/pay <player> <amount>", "Send coins to another player", "", "general", false),
            new HelpEntry("/baltop", "/baltop", "View top coin balances on the network", "", "general", false),
            new HelpEntry("/spawn", "/spawn", "Teleport to the server spawn", "", "general", false),
            new HelpEntry("/msg", "/msg <player> <message>", "Send a private message (cross-server)", "", "general", false),
            new HelpEntry("/r", "/r <message>", "Reply to your last private message", "", "general", false),
            new HelpEntry("/tpa", "/tpa <player>", "Request to teleport to a player", "", "general", false),
            new HelpEntry("/tpahere", "/tpahere <player>", "Request a player to teleport to you", "", "general", false),
            new HelpEntry("/tpaccept", "/tpaccept", "Accept a pending teleport request", "", "general", false),
            new HelpEntry("/tpdeny", "/tpdeny", "Deny a pending teleport request", "", "general", false),
            new HelpEntry("/home", "/home [name]", "Teleport to a saved home or open Homes GUI", "", "general", false),
            new HelpEntry("/sethome", "/sethome [name]", "Save a home at your current location", "", "general", false),
            new HelpEntry("/warp", "/warp [name]", "Teleport to a server warp or open Warps GUI", "", "general", false),
            new HelpEntry("/back", "/back", "Return to your previous location or death spot", "badapple.back", "general", false),
            new HelpEntry("/daily", "/daily", "Open the 7-Day Daily Login Streak Calendar", "", "general", false),
            new HelpEntry("/playtime", "/playtime [player]", "Check your total playtime", "", "general", false),
            new HelpEntry("/trade", "/trade <player>", "Safely trade items and Coins with another player", "", "general", false),
            new HelpEntry("/ah", "/ah [sell <price>]", "Open the Cross-Server Auction House", "", "general", false),
            new HelpEntry("/report", "/report <player> <reason>", "Report a player to staff across the network", "", "general", false),
            new HelpEntry("/helpop", "/helpop <message>", "Ask online staff for help", "", "general", false),
            new HelpEntry("/quests", "/quests", "View active & available stories and quests", "", "general", false),
            new HelpEntry("/myprofile", "/myprofile [player]", "Open your Profile Hub (language, standing, socials, quests)", "", "general", false),
            new HelpEntry("/collectibles", "/collectibles [pets|hats|outfits|gadgets]", "Open Collectibles, Lobby Appearance & Custom Pets", "", "general", false),
            new HelpEntry("/friend", "/friend [add|accept|remove|list|jump]", "Manage cross-server friends & server jumps", "", "general", false),
            new HelpEntry("/party", "/party [create|invite|accept|warp|leave]", "Manage your cross-server party & leader warps", "", "general", false),
            new HelpEntry("/guild", "/guild [create|invite|join|motd|deposit]", "Manage your Guild / Clan, bank & chat tag", "", "general", false),
            new HelpEntry("/store", "/store", "View Rank Store, perks & Coin upgrades", "", "general", false),
            new HelpEntry("/tabname", "/tabname [name|clear]", "Set or clear your custom tablist name", "", "general", false),
            new HelpEntry("/cosmetics", "/cosmetics", "Open the cosmetics menu & coin shop", "badapple.cosmetics", "general", false),
            new HelpEntry("/compass", "/compass", "Open the Velocity server selector GUI", "", "general", true),
            new HelpEntry("/list", "/list", "View online players", "badapple.list", "general", false),
            new HelpEntry("/rules", "/rules", "Read the server rules", "badapple.rules", "general", false),
            new HelpEntry("/afk", "/afk", "Toggle AFK status", "badapple.afk", "general", false),
            new HelpEntry("/ignore", "/ignore <player|list>", "Ignore chat and PMs from a player", "badapple.ignore", "general", false),
            new HelpEntry("/tpr", "/tpr", "Randomly teleport into the wild", "badapple.tpr", "general", false),
            new HelpEntry("/kit", "/kit [name]", "Open the Kits GUI or claim a kit", "badapple.kit", "general", false),
            new HelpEntry("/play", "/play [arena]", "Browse and join BadApple minigames", "badapple.minigame.play", "general", false),
            new HelpEntry("/claim", "/claim [view|trust|untrust|buy]", "Claim & protect chunks for your base", "badapple.claim", "general", false),
            new HelpEntry("/jobs", "/jobs [join|leave <job>]", "Earn Coins from mining, farming, hunting & building", "badapple.jobs", "general", false),
            new HelpEntry("/pwarp", "/pwarp [set <name>|del <name>]", "Browse or advertise player shops & warps", "badapple.pwarp", "general", false),
            new HelpEntry("/crates", "/crates", "Open Daily, Quest & Mythic reward crates", "badapple.crates", "general", false),
            new HelpEntry("/workbench", "/workbench", "Open a portable crafting table", "badapple.workbench", "general", false),
            new HelpEntry("/enderchest", "/enderchest", "Open your ender chest anywhere", "badapple.enderchest", "general", false),
            new HelpEntry("/hat", "/hat", "Wear your held item as a hat", "badapple.hat", "general", false),
            new HelpEntry("/dispose", "/dispose", "Open a trash disposal menu", "badapple.dispose", "general", false),

            // Staff
            new HelpEntry("/sc", "/sc [message]", "Toggle or send cross-server staff chat", "badapple.punish", "staff", false),
            new HelpEntry("/profile", "/profile <player>", "Open a player's staff profile & quick actions", "badapple.punish", "staff", false),
            new HelpEntry("/punishmenu", "/punishmenu", "Open the moderation & punishment history GUI", "badapple.punish", "staff", false),
            new HelpEntry("/unban", "/unban <player>", "Unban a player across the network", "badapple.punish", "staff", false),
            new HelpEntry("/tp", "/tp [player]", "Open the staff teleport GUI or teleport to a player", "badapple.tp", "staff", false),
            new HelpEntry("/tickets", "/tickets", "Open the Staff Ticket Queue GUI (/report & /helpop)", "badapple.tickets", "staff", false),
            new HelpEntry("/vanish", "/vanish", "Toggle staff vanish mode", "badapple.vanish", "staff", false),
            new HelpEntry("/fly", "/fly [player] [on|off]", "Toggle persistent flight", "badapple.fly", "staff", false),
            new HelpEntry("/gamemode", "/gamemode <mode> [player]", "Switch gamemode (survival/creative/adventure/spectator)", "badapple.gamemode", "staff", false),
            new HelpEntry("/nickname", "/nickname <nick|clear> [player]", "Set or clear a display nickname", "badapple.nickname", "staff", false),
            new HelpEntry("/broadcast", "/broadcast <message>", "Send a server-wide announcement", "badapple.broadcast", "staff", false),
            new HelpEntry("/2fa", "/2fa <status|set <pin>|change|toggle|reset>", "Manage staff 2FA PIN verification", "badapple.2fa", "staff", false),
            new HelpEntry("/mod", "/mod [on|off]", "Toggle vanished Moderation hotbar mode", "badapple.modmode", "staff", false),
            new HelpEntry("/freeze", "/freeze <player>", "Freeze or unfreeze a player for moderation", "badapple.freeze", "staff", false),
            new HelpEntry("/inspect", "/inspect", "Toggle block & chest audit inspector", "badapple.inspect", "staff", false),
            new HelpEntry("/rollback", "/rollback <player|*> <time> [radius]", "Roll back griefed blocks & restore with /restore", "badapple.rollback", "staff", false),
            new HelpEntry("/tphere", "/tphere <player>", "Summon a player to your location", "badapple.tphere", "staff", false),
            new HelpEntry("/invsee", "/invsee <player>", "Inspect a player's inventory", "badapple.invsee", "staff", false),
            new HelpEntry("/seen", "/seen <player>", "Check when a player was last online", "badapple.seen", "staff", false),
            new HelpEntry("/whois", "/whois <player>", "Inspect player stats, mode, and IP", "badapple.whois", "staff", false),
            new HelpEntry("/socialspy", "/socialspy", "Monitor private messages", "badapple.socialspy", "staff", false),
            new HelpEntry("/god", "/god [player]", "Toggle invincibility", "badapple.god", "staff", false),
            new HelpEntry("/speed", "/speed <1-10|reset> [walk|fly]", "Adjust walk or fly speed", "badapple.speed", "staff", false),
            new HelpEntry("/heal", "/heal [player]", "Restore health and hunger", "badapple.heal", "staff", false),
            new HelpEntry("/feed", "/feed [player]", "Restore hunger", "badapple.feed", "staff", false),

            // Admin
            new HelpEntry("/admin", "/admin", "Open the server Admin Portal (mode, toggles, bridges)", "badapple.admin", "admin", false),
            new HelpEntry("/testing", "/testing <group|off>", "Simulate another group with a local-only (testing) prefix", "badapple.testing", "admin", false),
            new HelpEntry("/worldsetup", "/worldsetup [on|off]", "Toggle World Builder mode & hotbar tools", "badapple.worldsetup", "admin", false),
            new HelpEntry("/studio", "/studio [on|off|hub]", "Toggle Server Builder Studio hotbar mode", "badapple.studio", "admin", false),
            new HelpEntry("/regions", "/regions", "Manage spawn & region protection flags", "badapple.worldsetup", "admin", false),
            new HelpEntry("/hud", "/hud", "Customize Scoreboard & BossBar HUD", "badapple.hud", "admin", false),
            new HelpEntry("/setup", "/setup [wizard|deploy|status|link|unlink]", "Server fleet manager, Nodeyard deploys & setup wizard", "badapple.setup", "admin", false),
            new HelpEntry("/npc", "/npc [create|edit|list|shops|quests]", "Open the NPC, Shop & Quest Studio", "badapple.npc", "admin", false),
            new HelpEntry("/chatmenu", "/chatmenu [clear|mute|slow|preview]", "Open the Chat Management & Styling GUI", "badapple.chat", "admin", false),
            new HelpEntry("/serverbio", "/serverbio [preview|maxplayers|line1|line2]", "Customize server list MOTD & max player slots", "badapple.admin", "admin", false),
            new HelpEntry("/tablist", "/tablist [reload|title|setname]", "Open Tablist Manager GUI & custom player tab names", "badapple.tablist", "admin", false),
            new HelpEntry("/setspawn", "/setspawn", "Set the server/lobby spawn location", "badapple.admin", "admin", false),
            new HelpEntry("/group", "/group <subcommand>", "Manage groups, permissions, and player ranks", "badapple.group", "admin", false),
            new HelpEntry("/groupmenu", "/groupmenu", "Open the visual Group Manager GUI", "badapple.group", "admin", false),
            new HelpEntry("/plugins", "/plugins", "Open the interactive Plugins Manager & Config GUI", "badapple.admin", "admin", false),
            new HelpEntry("/chunkmenu", "/chunkmenu", "Open the async Chunk Pre-Generation GUI", "badapple.chunkpregeneration", "admin", false),
            new HelpEntry("/chunkpregeneration", "/chunkpregeneration <status|pause|resume|cancel>", "Control chunk pre-generation from chat", "badapple.chunkpregeneration", "admin", false),
            new HelpEntry("/api", "/api [status|generate|rotate|revoke|url]", "Manage the BadApple HTTP API v1 key & URL", "badapple.api", "admin", false),
            new HelpEntry("/badapple", "/badapple <reload|version|admin>", "Reload config/storage or check plugin version", "badapple.admin", "admin", false),
            new HelpEntry("/dev", "/dev", "Open the Developer Console (SQL, JVM, worlds, API)", "badapple.dev", "admin", false),
            new HelpEntry("/discord", "/discord <status|toggle|relay|setwebhook|test>", "Manage the Discord webhook bridge", "badapple.discord", "admin", false),
            new HelpEntry("/minigame", "/minigame [studio|create|edit|wand|snapshot]", "Open the Custom Minigames Builder Studio", "badapple.minigame.admin", "admin", false),
            new HelpEntry("//wand", "//set, //replace, //cyl, //sphere, //copy, //paste", "Native TPS-safe WorldEdit & .bablueprint schematics", "badapple.worldedit", "admin", false),
            new HelpEntry("/hologram", "/hologram [create|leaderboard|movehere|delete]", "Create 3D floating holograms & Top-10 boards", "badapple.hologram", "admin", false),
            new HelpEntry("/worlds", "/worlds [create|tp|unload|reset-resource]", "Manage void, flat, normal & resource worlds", "badapple.worlds", "admin", false)
    );

    private final BadApple plugin;

    public HelpCommand(BadApple plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHelpPreprocess(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        if (raw.length() < 5) return;
        String lower = raw.toLowerCase(Locale.ROOT);
        String matchedPrefix = null;
        for (String prefix : List.of("/help", "/minecraft:help", "/bukkit:help")) {
            if (lower.equals(prefix) || lower.startsWith(prefix + " ")) {
                matchedPrefix = prefix;
                break;
            }
        }
        if (matchedPrefix == null) return;

        event.setCancelled(true);
        String rest = raw.substring(matchedPrefix.length()).trim();
        String[] args = rest.isEmpty() ? new String[0] : rest.split("\\s+");
        sendHelp(event.getPlayer(), args);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sendHelp(sender, args);
        return true;
    }

    public void sendHelp(CommandSender sender, String[] args) {
        String category = "all";
        int page = 1;

        if (args.length >= 1) {
            String first = args[0].trim().toLowerCase(Locale.ROOT);
            if (CATEGORIES.contains(first)) {
                category = first;
                if (args.length >= 2) {
                    Integer parsed = parsePage(args[1]);
                    if (parsed == null) {
                        sender.sendMessage(Component.text("Invalid page number. Use /help " + category + " [page]", NamedTextColor.RED));
                        return;
                    }
                    page = parsed;
                }
            } else {
                Integer parsed = parsePage(first);
                if (parsed == null) {
                    sender.sendMessage(Component.text("Unknown category or page. Use /help [all|general|staff|admin] [page]", NamedTextColor.RED));
                    return;
                }
                page = parsed;
            }
        }

        List<HelpEntry> allAccessible = getAccessibleEntries(sender, "all");
        if (allAccessible.isEmpty()) {
            sender.sendMessage(Component.text("You do not have access to any BadApple commands.", NamedTextColor.RED));
            return;
        }

        List<HelpEntry> filtered = "all".equals(category) ? allAccessible : getAccessibleEntries(sender, category);
        if (filtered.isEmpty()) {
            sender.sendMessage(Component.text("No commands available in category '" + category + "'.", NamedTextColor.YELLOW));
            return;
        }

        int totalPages = Math.max(1, (int) Math.ceil(filtered.size() / (double) PAGE_SIZE));
        page = Math.max(1, Math.min(page, totalPages));

        int start = (page - 1) * PAGE_SIZE;
        int end = Math.min(start + PAGE_SIZE, filtered.size());

        Component divider = Component.text("--------------------------------------------", NamedTextColor.DARK_GRAY, TextDecoration.STRIKETHROUGH);
        sender.sendMessage(divider);

        Component header = Component.text("BadApple Help", NamedTextColor.AQUA, TextDecoration.BOLD)
                .append(Component.text(" · ", NamedTextColor.DARK_GRAY).decoration(TextDecoration.BOLD, false))
                .append(Component.text(capitalize(category), NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false))
                .append(Component.text(" (Page " + page + "/" + totalPages + ")", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false));
        sender.sendMessage(header);

        // Clickable category filter bar
        TextComponent.Builder catBar = Component.text().append(Component.text("Filter: ", NamedTextColor.GRAY));
        boolean firstCat = true;
        for (String cat : CATEGORIES) {
            if (!"all".equals(cat) && getAccessibleEntries(sender, cat).isEmpty()) continue;
            if (!firstCat) catBar.append(Component.text(" ", NamedTextColor.DARK_GRAY));
            firstCat = false;
            boolean active = cat.equals(category);
            Component pill = Component.text("[" + capitalize(cat) + "]",
                            active ? NamedTextColor.AQUA : NamedTextColor.GRAY,
                            active ? TextDecoration.BOLD : TextDecoration.ITALIC)
                    .decoration(TextDecoration.ITALIC, false)
                    .clickEvent(ClickEvent.runCommand("/help " + cat))
                    .hoverEvent(HoverEvent.showText(Component.text("Show " + cat + " commands", NamedTextColor.GRAY)));
            catBar.append(pill);
        }
        sender.sendMessage(catBar.build());
        sender.sendMessage(divider);

        for (int i = start; i < end; i++) {
            HelpEntry entry = filtered.get(i);
            NamedTextColor dotColor = switch (entry.category()) {
                case "admin" -> NamedTextColor.RED;
                case "staff" -> NamedTextColor.GOLD;
                default -> NamedTextColor.GREEN;
            };
            String permLabel = entry.permissionNode().isEmpty() ? "Everyone" : entry.permissionNode();
            Component hover = Component.text(entry.usage(), NamedTextColor.AQUA)
                    .append(Component.newline())
                    .append(Component.text(entry.description(), NamedTextColor.GRAY))
                    .append(Component.newline())
                    .append(Component.text("Permission: ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(permLabel, NamedTextColor.YELLOW))
                    .append(Component.newline())
                    .append(Component.text("Click to suggest command", NamedTextColor.DARK_AQUA));

            Component row = Component.text("● ", dotColor)
                    .append(Component.text(entry.command(), NamedTextColor.WHITE, TextDecoration.BOLD)
                            .clickEvent(ClickEvent.suggestCommand(entry.command() + " "))
                            .hoverEvent(HoverEvent.showText(hover)))
                    .append(Component.text(" - ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(entry.description(), NamedTextColor.GRAY));
            sender.sendMessage(row);
        }

        sender.sendMessage(divider);

        TextComponent.Builder footer = Component.text();
        if (page > 1) {
            footer.append(Component.text("[« Prev]", NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.runCommand("/help " + category + " " + (page - 1)))
                    .hoverEvent(HoverEvent.showText(Component.text("Previous page", NamedTextColor.GRAY))));
        } else {
            footer.append(Component.text("[« Prev]", NamedTextColor.DARK_GRAY));
        }

        footer.append(Component.text("  Page " + page + "/" + totalPages + "  ", NamedTextColor.GRAY));

        if (page < totalPages) {
            footer.append(Component.text("[Next »]", NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.runCommand("/help " + category + " " + (page + 1)))
                    .hoverEvent(HoverEvent.showText(Component.text("Next page", NamedTextColor.GRAY))));
        } else {
            footer.append(Component.text("[Next »]", NamedTextColor.DARK_GRAY));
        }

        footer.append(Component.text("  |  ", NamedTextColor.DARK_GRAY));
        footer.append(Component.text("[Wiki]", NamedTextColor.BLUE, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.openUrl(WIKI_URL))
                .hoverEvent(HoverEvent.showText(Component.text("Open the BadApple wiki", NamedTextColor.GRAY))));

        sender.sendMessage(footer.build());
        sender.sendMessage(divider);
    }

    private List<HelpEntry> getAccessibleEntries(CommandSender sender, String category) {
        List<HelpEntry> result = new ArrayList<>();
        boolean isOp = VanillaOpManager.isEffectiveOp(sender);
        boolean hasVelocity = plugin != null && plugin.isVelocityProxy();
        for (HelpEntry entry : COMMANDS) {
            if (entry.requiresVelocity() && !hasVelocity) continue;
            if (!"all".equals(category) && !entry.category().equalsIgnoreCase(category)) continue;
            if (isOp || entry.permissionNode().isEmpty() || sender.hasPermission(entry.permissionNode())) {
                result.add(entry);
            }
        }
        return result;
    }

    private static Integer parsePage(String token) {
        try {
            return Integer.parseInt(token);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String capitalize(String value) {
        if (value == null || value.isEmpty()) return "";
        return Character.toUpperCase(value.charAt(0)) + value.substring(1).toLowerCase(Locale.ROOT);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> suggestions = new ArrayList<>();
            for (String cat : CATEGORIES) {
                if ("all".equals(cat) || !getAccessibleEntries(sender, cat).isEmpty()) {
                    if (cat.startsWith(prefix)) suggestions.add(cat);
                }
            }
            int totalPages = Math.max(1, (int) Math.ceil(getAccessibleEntries(sender, "all").size() / (double) PAGE_SIZE));
            for (int i = 1; i <= totalPages; i++) {
                String p = String.valueOf(i);
                if (p.startsWith(prefix)) suggestions.add(p);
            }
            return suggestions;
        }
        if (args.length == 2) {
            String cat = args[0].toLowerCase(Locale.ROOT);
            if (CATEGORIES.contains(cat)) {
                int totalPages = Math.max(1, (int) Math.ceil(getAccessibleEntries(sender, cat).size() / (double) PAGE_SIZE));
                String prefix = args[1].toLowerCase(Locale.ROOT);
                List<String> pages = new ArrayList<>();
                for (int i = 1; i <= totalPages; i++) {
                    String p = String.valueOf(i);
                    if (p.startsWith(prefix)) pages.add(p);
                }
                return pages;
            }
        }
        return Collections.emptyList();
    }
}
