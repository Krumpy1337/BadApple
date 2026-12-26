package com.krumpy1337.badapple.Global;

import com.krumpy1337.badapple.Local.Commands.PrivateMessageCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.Arrays;

/**
 * Routes private-message command aliases (/msg, /tell, /m, /pm, /whisper, /w, /r, /reply)
 * through PrivateMessageCommand for unified cross-server Adventure formatting and 2FA/prompt safety.
 */
public class EssentialsCommandBridge implements Listener {
    private final PrivateMessageCommand pmCommand;

    public EssentialsCommandBridge(PrivateMessageCommand pmCommand) {
        this.pmCommand = pmCommand;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        Player sender = event.getPlayer();
        if (PendingInputRegistry.shouldSuppressChatOrDm(sender)) {
            return;
        }

        String msg = event.getMessage();
        String lower = msg.toLowerCase();
        String[] pmAliases = {"/msg ", "/tell ", "/m ", "/pm ", "/whisper ", "/w "};
        for (String alias : pmAliases) {
            if (lower.startsWith(alias)) {
                String[] parts = msg.substring(alias.length()).trim().split(" ");
                pmCommand.handlePrivateMessage(sender, false, parts);
                event.setCancelled(true);
                return;
            }
        }
        if (lower.startsWith("/r ") || lower.startsWith("/reply ")) {
            int sp = msg.indexOf(' ');
            String[] parts = sp >= 0 ? msg.substring(sp + 1).trim().split(" ") : new String[0];
            if (parts.length == 1 && parts[0].isEmpty()) parts = new String[0];
            pmCommand.handlePrivateMessage(sender, true, Arrays.copyOf(parts, parts.length));
            event.setCancelled(true);
        }
    }
}
