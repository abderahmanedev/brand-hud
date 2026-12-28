package com.brandhud.command;

import com.brandhud.config.ConfigManager;
import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.MessagesConfig;
import com.brandhud.config.ConfigManager.NicknameConfig;
import com.brandhud.hud.HudManager;
import com.brandhud.nick.NicknameManager;
import com.brandhud.nick.NicknameManager.ValidationResult;
import com.brandhud.nick.NicknameManager.ValidationStatus;
import com.brandhud.text.TextFormatter;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Handles {@code /nick <name|reset>} and {@code /nick <player> <name|reset>}
 * with color-code permission gating and anti-impersonation checks.
 */
public final class NickCommand implements CommandExecutor, TabCompleter {

    public static final String PERM_NICK = "brandhud.nick";
    public static final String PERM_NICK_OTHERS = "brandhud.nick.others";
    public static final String PERM_NICK_COLOR = "brandhud.nick.color";
    public static final String PERM_NICK_BYPASS = "brandhud.nick.bypass";

    private final ConfigManager configManager;
    private final NicknameManager nicknameManager;
    private final HudManager hudManager;
    private final TextFormatter formatter;

    public NickCommand(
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
        NicknameConfig nickCfg = config.nickname();

        if (!nickCfg.enabled()) {
            if (!sender.hasPermission(PERM_NICK) && !sender.hasPermission(PERM_NICK_OTHERS)) {
                sendPrefixed(sender, messages.noPermission(), config);
            } else {
                sendPrefixed(sender, messages.nickDisabled(), config);
            }
            return true;
        }

        if (args.length == 0) {
            if (!sender.hasPermission(PERM_NICK) && !sender.hasPermission(PERM_NICK_OTHERS)) {
                sendPrefixed(sender, messages.noPermission(), config);
            } else {
                sendPrefixed(sender, messages.nickUsage(), config);
            }
            return true;
        }

        Player target;
        String rawNick;
        boolean targetingOther;

        if (!(sender instanceof Player self)) {
            if (!sender.hasPermission(PERM_NICK_OTHERS)) {
                sendPrefixed(sender, messages.noPermission(), config);
                return true;
            }
            if (args.length < 2) {
                sendPrefixed(sender, messages.nickUsage(), config);
                return true;
            }
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sendPrefixed(sender, messages.playerNotFound().replace("{player}", args[0]), config);
                return true;
            }
            rawNick = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
            targetingOther = true;
        } else if (args.length == 1) {
            if (!sender.hasPermission(PERM_NICK)) {
                sendPrefixed(sender, messages.noPermission(), config);
                return true;
            }
            target = self;
            rawNick = args[0];
            targetingOther = false;
        } else {
            Player exactMatch = Bukkit.getPlayerExact(args[0]);
            if (exactMatch != null
                    && sender.hasPermission(PERM_NICK_OTHERS)
                    && (!exactMatch.getUniqueId().equals(self.getUniqueId())
                    || args.length == 2
                    || !nickCfg.allowSpaces())) {
                target = exactMatch;
                rawNick = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                targetingOther = !exactMatch.getUniqueId().equals(self.getUniqueId());
            } else if (nickCfg.allowSpaces()) {
                if (!sender.hasPermission(PERM_NICK)) {
                    sendPrefixed(sender, messages.noPermission(), config);
                    return true;
                }
                target = self;
                rawNick = String.join(" ", args);
                targetingOther = false;
            } else {
                if (!sender.hasPermission(PERM_NICK_OTHERS)) {
                    sendPrefixed(sender, messages.noPermission(), config);
                    return true;
                }
                sendPrefixed(sender, messages.playerNotFound().replace("{player}", args[0]), config);
                return true;
            }
        }

        String trimmed = rawNick.trim();
        if ("reset".equalsIgnoreCase(trimmed)
                || "off".equalsIgnoreCase(trimmed)
                || "clear".equalsIgnoreCase(trimmed)) {
            nicknameManager.clearNicknameAsync(target.getUniqueId());
            hudManager.refreshPlayer(target);
            String msg = targetingOther
                    ? messages.nickResetOther().replace("{player}", target.getName())
                    : messages.nickReset().replace("{real_name}", target.getName());
            sendPrefixed(sender, msg, config);
            return true;
        }

        boolean allowColorCodes = sender.hasPermission(PERM_NICK_COLOR);
        ValidationResult validation = NicknameManager.validateNickname(trimmed, allowColorCodes, nickCfg);
        if (validation.status() == ValidationStatus.INVALID_LENGTH) {
            String msg = messages.nickInvalidLength()
                    .replace("{min}", Integer.toString(validation.minLength()))
                    .replace("{max}", Integer.toString(validation.maxLength()));
            sendPrefixed(sender, msg, config);
            return true;
        }
        if (validation.status() == ValidationStatus.INVALID_CHARS) {
            sendPrefixed(sender, messages.nickInvalidChars(), config);
            return true;
        }

        if (!sender.hasPermission(PERM_NICK_BYPASS)) {
            String candidatePlain = validation.plainNickname();
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!online.getUniqueId().equals(target.getUniqueId())
                        && online.getName().equalsIgnoreCase(candidatePlain)) {
                    sendPrefixed(sender, messages.nickImpersonation(), config);
                    return true;
                }
            }
        }

        nicknameManager.setNicknameAsync(target.getUniqueId(), validation.storedNickname());
        hudManager.refreshPlayer(target);

        String response = targetingOther
                ? messages.nickSetOther()
                        .replace("{player}", target.getName())
                        .replace("{nick}", validation.storedNickname())
                        .replace("{real_name}", target.getName())
                : messages.nickSet()
                        .replace("{nick}", validation.storedNickname())
                        .replace("{real_name}", target.getName());
        sendPrefixed(sender, response, config);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!configManager.getConfig().nickname().enabled()) {
            return List.of();
        }
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            List<String> suggestions = new ArrayList<>();
            if (sender.hasPermission(PERM_NICK) && "reset".startsWith(typed)) {
                suggestions.add("reset");
            }
            if (sender.hasPermission(PERM_NICK_OTHERS)) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    String name = online.getName();
                    if (name.toLowerCase(Locale.ROOT).startsWith(typed)) {
                        suggestions.add(name);
                    }
                }
            }
            return suggestions;
        }
        if (args.length == 2 && sender.hasPermission(PERM_NICK_OTHERS) && Bukkit.getPlayerExact(args[0]) != null) {
            String typed = args[1].toLowerCase(Locale.ROOT);
            if ("reset".startsWith(typed)) {
                return List.of("reset");
            }
        }
        return List.of();
    }

    private void sendPrefixed(CommandSender sender, String rawMessage, HudConfig config) {
        sender.sendMessage(formatter.formatComponent(config.messages().prefix() + rawMessage));
    }
}
