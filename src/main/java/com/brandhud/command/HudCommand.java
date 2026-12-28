package com.brandhud.command;

import com.brandhud.config.ConfigManager;
import com.brandhud.config.ConfigManager.BrandConfig;
import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.MessagesConfig;
import com.brandhud.hook.HookManager;
import com.brandhud.hud.HudManager;
import com.brandhud.hud.HudManager.StateChange;
import com.brandhud.nick.NicknameManager;
import com.brandhud.text.BrandStyler.BrandPreset;
import com.brandhud.text.TextFormatter;
import net.kyori.adventure.text.Component;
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
 * Handles {@code /hud} (aliases: {@code brandhud}, {@code sb}, {@code scoreboard})
 * subcommands and context-aware tab completion.
 */
public final class HudCommand implements CommandExecutor, TabCompleter {

    public static final String PERM_TOGGLE = "brandhud.toggle";
    public static final String PERM_ADMIN = "brandhud.admin";

    private static final List<String> ADMIN_SUBCOMMANDS =
            List.of("on", "off", "preview", "setname", "setip", "style", "reload", "info");
    private static final List<String> MODULE_TARGETS =
            List.of("all", "tab", "scoreboard", "nametag");
    private static final String PRESETS_DISPLAY =
            String.join(", ", BrandPreset.lowercaseNames());

    private final ConfigManager configManager;
    private final HookManager hookManager;
    private final TextFormatter formatter;
    private final HudManager hudManager;
    private final NicknameManager nicknameManager;
    private final NickCommand nickCommand;

    public HudCommand(
            ConfigManager configManager,
            HookManager hookManager,
            TextFormatter formatter,
            HudManager hudManager,
            NicknameManager nicknameManager,
            NickCommand nickCommand
    ) {
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.hookManager = Objects.requireNonNull(hookManager, "hookManager");
        this.formatter = Objects.requireNonNull(formatter, "formatter");
        this.hudManager = Objects.requireNonNull(hudManager, "hudManager");
        this.nicknameManager = Objects.requireNonNull(nicknameManager, "nicknameManager");
        this.nickCommand = Objects.requireNonNull(nickCommand, "nickCommand");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        HudConfig config = configManager.getConfig();
        MessagesConfig messages = config.messages();

        if (args.length == 0) {
            if (!sender.hasPermission(PERM_TOGGLE) && !sender.hasPermission(PERM_ADMIN)) {
                sendPrefixed(sender, messages.noPermission(), config);
                return true;
            }
            sendPrefixed(sender, messages.usage(), config);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "on" -> handleOnOff(sender, args, config, true);
            case "off" -> handleOnOff(sender, args, config, false);
            case "toggle" -> handleToggle(sender, args, config);
            case "nick" -> nickCommand.onCommand(sender, command, "nick", Arrays.copyOfRange(args, 1, args.length));
            case "preview" -> handlePreview(sender, config);
            case "setname" -> handleSetName(sender, args, config);
            case "setip" -> handleSetIp(sender, args, config);
            case "style" -> handleStyle(sender, args, config);
            case "reload" -> handleReload(sender, config);
            case "info" -> handleInfo(sender, config);
            default -> {
                if (!sender.hasPermission(PERM_TOGGLE) && !sender.hasPermission(PERM_ADMIN)) {
                    sendPrefixed(sender, messages.noPermission(), config);
                } else {
                    sendPrefixed(sender, messages.unknownSubcommand(), config);
                }
            }
        }
        return true;
    }

    private void handleOnOff(CommandSender sender, String[] args, HudConfig config, boolean enable) {
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_ADMIN)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }

        String target = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (target) {
            case "" -> {
                StateChange change = hudManager.setMasterEnabled(enable, false);
                HudConfig latest = configManager.getConfig();
                sendMasterStateMessage(sender, latest, change);
            }
            case "all" -> {
                StateChange change = hudManager.setMasterEnabled(enable, true);
                HudConfig latest = configManager.getConfig();
                sendMasterStateMessage(sender, latest, change);
            }
            case "tab" -> {
                StateChange change = hudManager.setTabEnabled(enable);
                HudConfig latest = configManager.getConfig();
                sendModuleStateMessage(sender, latest, "Tab", change);
            }
            case "scoreboard" -> {
                StateChange change = hudManager.setScoreboardEnabled(enable);
                HudConfig latest = configManager.getConfig();
                sendModuleStateMessage(sender, latest, "Scoreboard", change);
            }
            case "nametag" -> {
                StateChange change = hudManager.setNametagEnabled(enable);
                HudConfig latest = configManager.getConfig();
                sendModuleStateMessage(sender, latest, "Nametag", change);
            }
            default -> sendPrefixed(sender, messages.moduleUsage().replace("{cmd}", enable ? "on" : "off"), config);
        }
    }

    private void sendMasterStateMessage(CommandSender sender, HudConfig config, StateChange change) {
        MessagesConfig messages = config.messages();
        String msg = switch (change) {
            case ENABLED -> messages.pluginEnabled();
            case DISABLED -> messages.pluginDisabled();
            case ALREADY_ENABLED -> messages.alreadyEnabled();
            case ALREADY_DISABLED -> messages.alreadyDisabled();
        };
        sendPrefixed(sender, msg, config);
    }

    private void sendModuleStateMessage(CommandSender sender, HudConfig config, String module, StateChange change) {
        MessagesConfig messages = config.messages();
        String msg = switch (change) {
            case ENABLED -> messages.moduleEnabled().replace("{module}", module);
            case DISABLED -> messages.moduleDisabled().replace("{module}", module);
            case ALREADY_ENABLED -> "<gray>Module <white>" + module + "</white> is already <green>ON</green>.</gray>";
            case ALREADY_DISABLED -> "<gray>Module <white>" + module + "</white> is already <yellow>OFF</yellow>.</gray>";
        };
        sendPrefixed(sender, msg, config);
    }

    private void handleToggle(CommandSender sender, String[] args, HudConfig config) {
        MessagesConfig messages = config.messages();
        if (args.length >= 2) {
            if (!sender.hasPermission(PERM_ADMIN)) {
                sendPrefixed(sender, messages.noPermission(), config);
                return;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null || !target.isOnline()) {
                sendPrefixed(sender, messages.playerNotFound().replace("{player}", args[1]), config);
                return;
            }
            Boolean nowEnabled = hudManager.togglePlayerSidebar(target.getUniqueId());
            if (nowEnabled == null) {
                sendPrefixed(sender, messages.playerNotFound().replace("{player}", args[1]), config);
                return;
            }
            String adminMsg = (nowEnabled ? messages.toggleOtherEnabled() : messages.toggleOtherDisabled())
                    .replace("{player}", target.getName());
            sendPrefixed(sender, adminMsg, config);
            if (nowEnabled && !config.isScoreboardActive()) {
                sendPrefixed(sender, "<gray>(Note: Scoreboard is currently OFF via config; run <aqua>/hud on scoreboard</aqua> to display it.)</gray>", config);
            }

            boolean isSelf = (sender instanceof Player p) && p.getUniqueId().equals(target.getUniqueId());
            if (!isSelf) {
                sendPrefixed(target, nowEnabled ? messages.hudEnabled() : messages.hudDisabled(), config);
            }
            return;
        }

        if (!sender.hasPermission(PERM_TOGGLE)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }
        if (!(sender instanceof Player player)) {
            sendPrefixed(sender, messages.playerOnly(), config);
            return;
        }
        if (!config.isScoreboardActive()) {
            sendPrefixed(sender, messages.scoreboardDisabledConfig(), config);
            return;
        }
        if (config.isWorldDisabled(player.getWorld().getName())) {
            sendPrefixed(sender, messages.worldDisabled(), config);
            return;
        }

        boolean enabled = hudManager.toggleScoreboard(player);
        sendPrefixed(sender, enabled ? messages.hudEnabled() : messages.hudDisabled(), config);
    }

    private void handlePreview(CommandSender sender, HudConfig config) {
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_ADMIN)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }

        BrandConfig brand = config.brand();
        String animatedBrand = hudManager.getCurrentAnimatedBrand();

        String header = messages.previewHeader()
                .replace("{preset}", brand.preset().name())
                .replace("{small_caps}", Boolean.toString(brand.smallCaps()));
        sendPrefixed(sender, header, config);

        sender.sendMessage(formatter.formatComponent(
                TextFormatter.resolveBrandTokens(messages.previewAnimated(), brand, animatedBrand)));
        sender.sendMessage(formatter.formatComponent(
                TextFormatter.resolveBrandTokens(messages.previewStatic(), brand, animatedBrand)));
        sender.sendMessage(formatter.formatComponent(
                TextFormatter.resolveBrandTokens(messages.previewSubtitle(), brand, animatedBrand)));
        sender.sendMessage(formatter.formatComponent(
                "<gray>Server IP ({ip}):</gray> <aqua>" + brand.ip() + "</aqua>"));
    }

    private void handleSetName(CommandSender sender, String[] args, HudConfig config) {
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_ADMIN)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }
        if (args.length < 2) {
            sendPrefixed(sender, messages.setnameUsage(), config);
            return;
        }

        String newName = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
        if (newName.isEmpty()) {
            sendPrefixed(sender, messages.setnameUsage(), config);
            return;
        }

        BrandConfig updated = configManager.updateBrandNameAsync(newName);
        hudManager.refreshAllNow();

        HudConfig refreshedConfig = configManager.getConfig();
        String confirmation = refreshedConfig.messages().setnameSuccess()
                .replace("{name}", updated.name());
        sendPrefixed(sender, confirmation, refreshedConfig);
    }

    private void handleSetIp(CommandSender sender, String[] args, HudConfig config) {
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_ADMIN)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }
        if (args.length < 2) {
            sendPrefixed(sender, messages.setipUsage(), config);
            return;
        }

        String newIp = args[1].trim();
        if (newIp.isEmpty()) {
            sendPrefixed(sender, messages.setipUsage(), config);
            return;
        }

        BrandConfig updated = configManager.updateServerIpAsync(newIp);
        hudManager.refreshAllNow();

        HudConfig refreshedConfig = configManager.getConfig();
        String confirmation = refreshedConfig.messages().setipSuccess()
                .replace("{ip}", updated.ip());
        sendPrefixed(sender, confirmation, refreshedConfig);
    }

    private void handleStyle(CommandSender sender, String[] args, HudConfig config) {
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_ADMIN)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }
        if (args.length < 2) {
            sendPrefixed(sender, messages.styleUsage().replace("{presets}", PRESETS_DISPLAY), config);
            return;
        }

        BrandPreset preset = BrandPreset.parseOrNull(args[1]);
        if (preset == null) {
            String err = messages.styleInvalid()
                    .replace("{preset}", args[1])
                    .replace("{presets}", PRESETS_DISPLAY);
            sendPrefixed(sender, err, config);
            return;
        }

        BrandConfig updated = configManager.updateBrandPresetAsync(preset);
        hudManager.refreshAllNow();

        HudConfig refreshedConfig = configManager.getConfig();
        String confirmation = refreshedConfig.messages().styleSuccess()
                .replace("{preset}", updated.preset().name());
        sendPrefixed(sender, confirmation, refreshedConfig);
    }

    private void handleReload(CommandSender sender, HudConfig config) {
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_ADMIN)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }

        configManager.reload();
        nicknameManager.reload();
        hookManager.detectHooks();
        hudManager.reload();

        HudConfig reloadedConfig = configManager.getConfig();
        String msg = reloadedConfig.messages().reloaded()
                .replace("{count}", Integer.toString(Bukkit.getOnlinePlayers().size()));
        sendPrefixed(sender, msg, reloadedConfig);
    }

    private void handleInfo(CommandSender sender, HudConfig config) {
        MessagesConfig messages = config.messages();
        if (!sender.hasPermission(PERM_ADMIN)) {
            sendPrefixed(sender, messages.noPermission(), config);
            return;
        }

        BrandConfig brand = config.brand();
        String animatedBrand = hudManager.getCurrentAnimatedBrand();
        String masterStatus = config.enabled() ? "<green>ON</green>" : "<red>OFF</red>";
        String tabStatus = config.isTabActive() ? "<green>ON</green>" : "<red>OFF</red>";
        String scoreboardStatus = config.isScoreboardActive() ? "<green>ON</green>" : "<red>OFF</red>";
        String nametagStatus = config.isNametagActive() ? "<green>ON</green>" : "<red>OFF</red>";
        String nametagMode = config.nametag().mode().name();
        String taskStatus = hudManager.isTaskRunning() ? "<green>RUNNING</green>" : "<gray>STOPPED</gray>";
        String papiStatus = hookManager.isPlaceholderApiAvailable()
                ? "<green>Hooked</green>" : "<gray>Not Found</gray>";
        String lpStatus = hookManager.isLuckPermsAvailable()
                ? "<green>Hooked</green>" : "<gray>Not Found</gray>";
        String animStatus = brand.animation().enabled()
                ? "<green>On</green> <gray>(" + brand.animation().intervalTicks()
                + "t, step " + brand.animation().step() + ")</gray>"
                : "<yellow>Off</yellow>";
        String interval = Integer.toString(config.updateIntervalTicks());
        String tracked = Integer.toString(hudManager.getTrackedPlayerCount());
        String nickCount = Integer.toString(nicknameManager.getBuiltInNickCount());

        boolean hasStatusLine = false;
        for (String line : messages.infoLines()) {
            if (line.contains("{master_status}")) {
                hasStatusLine = true;
            }
            String resolved = TextFormatter.resolveBrandTokens(line, brand, animatedBrand)
                    .replace("{master_status}", masterStatus)
                    .replace("{tab_status}", tabStatus)
                    .replace("{scoreboard_status}", scoreboardStatus)
                    .replace("{nametag_status}", nametagStatus)
                    .replace("{nametag_mode}", nametagMode)
                    .replace("{task_status}", taskStatus)
                    .replace("{preset}", brand.preset().name())
                    .replace("{anim_status}", animStatus)
                    .replace("{interval}", interval)
                    .replace("{tracked}", tracked)
                    .replace("{nick_count}", nickCount)
                    .replace("{papi_status}", papiStatus)
                    .replace("{lp_status}", lpStatus);
            sender.sendMessage(formatter.formatComponent(resolved));
        }
        if (!hasStatusLine) {
            sender.sendMessage(formatter.formatComponent(
                    "<gray>Master:</gray> " + masterStatus + " <dark_gray>|</dark_gray> <gray>Tab:</gray> "
                            + tabStatus + " <dark_gray>|</dark_gray> <gray>Scoreboard:</gray> "
                            + scoreboardStatus + " <dark_gray>|</dark_gray> <gray>Nametag:</gray> "
                            + nametagStatus + " <dark_gray>|</dark_gray> <gray>Task:</gray> " + taskStatus));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            List<String> suggestions = new ArrayList<>();
            if ((sender.hasPermission(PERM_TOGGLE) || sender.hasPermission(PERM_ADMIN))
                    && "toggle".startsWith(typed)) {
                suggestions.add("toggle");
            }
            if ((sender.hasPermission(NickCommand.PERM_NICK)
                    || sender.hasPermission(NickCommand.PERM_NICK_OTHERS)
                    || sender.hasPermission(PERM_ADMIN))
                    && "nick".startsWith(typed)) {
                suggestions.add("nick");
            }
            if (sender.hasPermission(PERM_ADMIN)) {
                for (String sub : ADMIN_SUBCOMMANDS) {
                    if (sub.startsWith(typed)) {
                        suggestions.add(sub);
                    }
                }
            }
            return suggestions;
        }

        if ("nick".equalsIgnoreCase(args[0])) {
            return nickCommand.onTabComplete(
                    sender, command, "nick", Arrays.copyOfRange(args, 1, args.length));
        }

        if (args.length == 2 && sender.hasPermission(PERM_ADMIN)) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String typed = args[1].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "on", "off" -> {
                    List<String> targets = new ArrayList<>();
                    for (String opt : MODULE_TARGETS) {
                        if (opt.startsWith(typed)) {
                            targets.add(opt);
                        }
                    }
                    return targets;
                }
                case "toggle" -> {
                    List<String> players = new ArrayList<>();
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        String name = online.getName();
                        if (name.toLowerCase(Locale.ROOT).startsWith(typed)) {
                            players.add(name);
                        }
                    }
                    return players;
                }
                case "style" -> {
                    List<String> presets = new ArrayList<>();
                    for (String presetName : BrandPreset.lowercaseNames()) {
                        if (presetName.startsWith(typed)) {
                            presets.add(presetName);
                        }
                    }
                    return presets;
                }
                default -> {
                    return List.of();
                }
            }
        }

        return List.of();
    }

    private void sendPrefixed(CommandSender sender, String rawMessage, HudConfig config) {
        Component msg = formatter.formatComponent(config.messages().prefix() + rawMessage);
        sender.sendMessage(msg);
    }
}
