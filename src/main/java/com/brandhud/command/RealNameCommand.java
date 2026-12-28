package com.brandhud.command;

import com.brandhud.config.ConfigManager;
import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.MessagesConfig;
import com.brandhud.hud.HudManager;
import com.brandhud.hud.PlayerHudState;
import com.brandhud.nick.NicknameManager;
import com.brandhud.nick.NicknameManager.RealNameMatch;
import com.brandhud.text.TextFormatter;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Handles {@code /realname <nick>} to inspect the real account username behind an active nickname.
 */
public final class RealNameCommand implements CommandExecutor, TabCompleter {

    public static final String PERM_REALNAME = "brandhud.realname";

    private final ConfigManager configManager;
    private final NicknameManager nicknameManager;
    private final HudManager hudManager;
    private final TextFormatter formatter;

    public RealNameCommand(
            ConfigManager configManager,
            NicknameManager nicknameManager,
            HudManager hudManager,
            TextFormatter formatter
    ) {
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.nicknameManager = Objects.requireNonNull(nicknameManager, "nicknameManager");
        this.hudManager = Objects.requireNonNull(hudManager, "hudManager");
        this.formatter = Objects.requireNonNull(formatter, "formatter");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        HudConfig config = configManager.getConfig();
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_REALNAME)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return true;
        }
        if (args.length == 0) {
            sendPrefixed(sender, messages.realnameUsage(), config);
            return true;
        }

        String query = String.join(" ", args).trim();
        RealNameMatch match = nicknameManager.findRealNameByNick(query, hudManager.getTrackedStatesView());
        if (match == null) {
            sendPrefixed(sender, messages.realnameNotFound().replace("{query}", query), config);
            return true;
        }

        String msg = messages.realnameResult()
                .replace("{nick}", match.activeNick())
                .replace("{real_name}", match.realName());
        sendPrefixed(sender, msg, config);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(PERM_REALNAME) || args.length == 0) {
            return List.of();
        }
        String typed = String.join(" ", args).toLowerCase(Locale.ROOT);
        Set<String> candidates = new LinkedHashSet<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            PlayerHudState state = hudManager.getPlayerState(online.getUniqueId());
            String activeNick = (state != null && state.getCachedNickname() != null)
                    ? state.getCachedNickname()
                    : nicknameManager.resolveNickname(online.getUniqueId(), online.getName());
            String plain = TextFormatter.stripAllFormatting(activeNick).trim();
            if (!plain.isEmpty() && plain.toLowerCase(Locale.ROOT).startsWith(typed)) {
                candidates.add(plain);
            }
            if (online.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                candidates.add(online.getName());
            }
        }
        return new ArrayList<>(candidates);
    }

    private void sendPrefixed(CommandSender sender, String rawMessage, HudConfig config) {
        sender.sendMessage(formatter.formatComponent(config.messages().prefix() + rawMessage));
    }
}
