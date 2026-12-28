package com.brandhud.config;

import com.brandhud.text.BrandStyler;
import com.brandhud.text.BrandStyler.BrandPreset;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Loads, validates, caches, and asynchronously persists {@code config.yml}
 * into immutable records so runtime HUD updates never perform YAML lookups.
 */
public final class ConfigManager {

    private static final String DEFAULT_NICK_REGEX = "^[\\p{L}\\p{N}_ ]+$";
    public static final String BRAND_ANIMATED_TOKEN = "{brand}";
    private static final int MIN_INTERVAL_TICKS = 5;
    private static final int MIN_ANIM_INTERVAL_TICKS = 4;
    private static final int MAX_ANIM_INTERVAL_TICKS = 20;
    private static final int MAX_SCOREBOARD_LINES = 15;

    private final JavaPlugin plugin;
    private final Object saveLock = new Object();
    private volatile HudConfig config;

    public ConfigManager(JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        reload();
    }

    /**
     * Reloads {@code config.yml} from disk and rebuilds the cached immutable config snapshot.
     */
    public void reload() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        this.config = parse(plugin.getConfig(), plugin.getLogger());
    }

    public HudConfig getConfig() {
        return config;
    }

    /**
     * Updates {@code enabled}, {@code tab.enabled}, {@code scoreboard.enabled}, and/or {@code nametag.enabled}
     * in memory immediately on the main thread and persists {@code config.yml} asynchronously off the main thread.
     */
    public HudConfig setModuleStatesAsync(
            Boolean masterEnabled,
            Boolean tabEnabled,
            Boolean scoreboardEnabled,
            Boolean nametagEnabled
    ) {
        FileConfiguration yaml = plugin.getConfig();
        if (masterEnabled != null) {
            yaml.set("enabled", masterEnabled);
        }
        if (tabEnabled != null) {
            yaml.set("tab.enabled", tabEnabled);
        }
        if (scoreboardEnabled != null) {
            yaml.set("scoreboard.enabled", scoreboardEnabled);
        }
        if (nametagEnabled != null) {
            yaml.set("nametag.enabled", nametagEnabled);
        }
        this.config = parse(yaml, plugin.getLogger());
        saveConfigSnapshotAsync(yaml.saveToString());
        return this.config;
    }

    /**
     * Updates {@code brand.name} in memory immediately on the main thread and saves {@code config.yml}
     * asynchronously off the main thread.
     */
    public BrandConfig updateBrandNameAsync(String newName) {
        Objects.requireNonNull(newName, "newName");
        FileConfiguration yaml = plugin.getConfig();
        yaml.set("brand.name", newName);
        this.config = parse(yaml, plugin.getLogger());
        saveConfigSnapshotAsync(yaml.saveToString());
        return this.config.brand();
    }

    /**
     * Updates {@code brand.preset} in memory immediately on the main thread and saves {@code config.yml}
     * asynchronously off the main thread.
     */
    public BrandConfig updateBrandPresetAsync(BrandPreset preset) {
        Objects.requireNonNull(preset, "preset");
        FileConfiguration yaml = plugin.getConfig();
        yaml.set("brand.preset", preset.name());
        this.config = parse(yaml, plugin.getLogger());
        saveConfigSnapshotAsync(yaml.saveToString());
        return this.config.brand();
    }

    /**
     * Updates {@code brand.ip} in memory immediately on the main thread and saves {@code config.yml}
     * asynchronously off the main thread.
     */
    public BrandConfig updateServerIpAsync(String newIp) {
        Objects.requireNonNull(newIp, "newIp");
        FileConfiguration yaml = plugin.getConfig();
        yaml.set("brand.ip", newIp);
        this.config = parse(yaml, plugin.getLogger());
        saveConfigSnapshotAsync(yaml.saveToString());
        return this.config.brand();
    }

    private void saveConfigSnapshotAsync(String yamlSnapshot) {
        Path configFile = plugin.getDataFolder().toPath().resolve("config.yml");
        byte[] bytes = yamlSnapshot.getBytes(StandardCharsets.UTF_8);

        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            synchronized (saveLock) {
                try {
                    Files.createDirectories(configFile.getParent());
                    Path tmpFile = configFile.resolveSibling("config.yml.tmp");
                    Files.write(tmpFile, bytes);
                    try {
                        Files.move(tmpFile, configFile,
                                StandardCopyOption.REPLACE_EXISTING,
                                StandardCopyOption.ATOMIC_MOVE);
                    } catch (AtomicMoveNotSupportedException ignored) {
                        Files.move(tmpFile, configFile, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException ex) {
                    plugin.getLogger().warning("Failed to save config.yml asynchronously: " + ex.getMessage());
                }
            }
        });
    }

    /**
     * Parses a {@link FileConfiguration} into a validated immutable {@link HudConfig}.
     * Public for deterministic unit testing without a running server.
     */
    public static HudConfig parse(FileConfiguration yaml, Logger logger) {
        Objects.requireNonNull(yaml, "yaml");

        boolean enabled = yaml.getBoolean("enabled", true);
        int rawInterval = yaml.getInt("update-interval-ticks", 20);
        int interval = Math.max(MIN_INTERVAL_TICKS, rawInterval);
        if (rawInterval < MIN_INTERVAL_TICKS && logger != null) {
            logger.warning("update-interval-ticks (" + rawInterval + ") is below minimum "
                    + MIN_INTERVAL_TICKS + "; clamping to " + interval + " ticks.");
        }

        Set<String> disabledWorlds = new HashSet<>();
        for (String world : yaml.getStringList("disabled-worlds")) {
            if (world != null && !world.isBlank()) {
                disabledWorlds.add(world.trim().toLowerCase(Locale.ROOT));
            }
        }

        BrandConfig brand = parseBrand(yaml.getConfigurationSection("brand"), logger);
        PingColorConfig pingColors = parsePingColors(yaml.getConfigurationSection("ping-colors"));
        NicknameConfig nickname = parseNickname(yaml.getConfigurationSection("nickname"), logger);
        TabConfig tab = parseTab(yaml.getConfigurationSection("tab"));
        ScoreboardConfig scoreboard = parseScoreboard(yaml.getConfigurationSection("scoreboard"), logger);
        NametagConfig nametag = parseNametag(yaml.getConfigurationSection("nametag"), logger);
        ChatConfig chat = parseChat(yaml.getConfigurationSection("chat"));
        MessagesConfig messages = parseMessages(yaml.getConfigurationSection("messages"));

        return new HudConfig(
                enabled,
                interval,
                Collections.unmodifiableSet(disabledWorlds),
                brand,
                pingColors,
                nickname,
                tab,
                scoreboard,
                nametag,
                chat,
                messages
        );
    }

    private static BrandConfig parseBrand(ConfigurationSection section, Logger logger) {
        String name = getString(section, "name", "SAFE ZONE");
        if (name.isBlank()) {
            name = "SAFE ZONE";
        }
        String subtitle = getString(section, "subtitle", "SURVIVAL SMP");
        String ip = getString(section, "ip", "safezone.one-mc.com").trim();
        if (ip.isEmpty()) {
            ip = "safezone.one-mc.com";
        }
        String decorLeft = getString(section, "decor-left", "✦ ");
        String decorRight = getString(section, "decor-right", " ✦");
        boolean smallCaps = section == null || section.getBoolean("small-caps", true);
        boolean bold = section == null || section.getBoolean("bold", true);

        String rawPreset = getString(section, "preset", "SAFEZONE");
        BrandPreset parsedPreset = BrandPreset.parseOrNull(rawPreset);
        if (parsedPreset == null) {
            if (logger != null) {
                logger.warning("Unknown brand.preset '" + rawPreset + "'; falling back to SAFEZONE.");
            }
            parsedPreset = BrandPreset.SAFEZONE;
        }

        List<String> rawCustomColors = (section != null && section.isList("custom-colors"))
                ? List.copyOf(section.getStringList("custom-colors"))
                : BrandPreset.SAFEZONE.colors();
        List<String> effectiveColors = BrandStyler.resolveColors(parsedPreset, rawCustomColors);
        if (parsedPreset == BrandPreset.CUSTOM
                && effectiveColors.equals(BrandPreset.SAFEZONE.colors())
                && !rawCustomColors.equals(BrandPreset.SAFEZONE.colors())
                && logger != null) {
            logger.warning("brand.custom-colors requires at least 2 valid #RRGGBB hex entries; falling back to SAFEZONE colors.");
        }
        String subtitleColor = BrandStyler.resolveSubtitleColor(parsedPreset, effectiveColors);

        ConfigurationSection animSection = section != null ? section.getConfigurationSection("animation") : null;
        boolean animEnabled = animSection == null || animSection.getBoolean("enabled", true);
        int rawAnimInterval = getInt(animSection, "interval-ticks", 6);
        int animInterval = Math.max(MIN_ANIM_INTERVAL_TICKS, Math.min(MAX_ANIM_INTERVAL_TICKS, rawAnimInterval));
        if ((rawAnimInterval < MIN_ANIM_INTERVAL_TICKS || rawAnimInterval > MAX_ANIM_INTERVAL_TICKS) && logger != null) {
            logger.warning("brand.animation.interval-ticks (" + rawAnimInterval + ") clamped to "
                    + animInterval + " ticks (allowed: " + MIN_ANIM_INTERVAL_TICKS + ".." + MAX_ANIM_INTERVAL_TICKS + ").");
        }

        double rawStep = animSection == null ? 0.12 : animSection.getDouble("step", 0.12);
        double step = (Double.isNaN(rawStep) || Double.isInfinite(rawStep) || rawStep <= 0.0)
                ? 0.12
                : Math.min(1.0, rawStep);

        AnimationConfig animation = new AnimationConfig(animEnabled, animInterval, step);
        String divider = getString(section, "divider", "<dark_gray>⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯");

        return BrandConfig.create(
                name,
                subtitle,
                ip,
                decorLeft,
                decorRight,
                smallCaps,
                bold,
                parsedPreset,
                rawCustomColors,
                effectiveColors,
                subtitleColor,
                animation,
                divider
        );
    }

    private static PingColorConfig parsePingColors(ConfigurationSection section) {
        int goodMax = Math.max(0, getInt(section, "good-max", 70));
        int mediumMax = Math.max(goodMax, getInt(section, "medium-max", 150));
        String goodColor = BrandStyler.resolveHexOrDefault(getString(section, "good-color", "#55FF55"), "#55FF55");
        String mediumColor = BrandStyler.resolveHexOrDefault(getString(section, "medium-color", "#FFAA00"), "#FFAA00");
        String badColor = BrandStyler.resolveHexOrDefault(getString(section, "bad-color", "#FF5555"), "#FF5555");
        return new PingColorConfig(goodMax, mediumMax, goodColor, mediumColor, badColor);
    }

    private static TabConfig parseTab(ConfigurationSection section) {
        boolean enabled = section == null || section.getBoolean("enabled", true);
        boolean formatPlayerNames = section == null || section.getBoolean("format-player-names", true);
        String playerNameFormat = getString(section, "player-name-format", "{prefix}&f{player}{suffix} &8• {ping_colored}");
        boolean sortByWeight = section == null || section.getBoolean("sort-by-weight", true);

        List<String> headerLines = section != null && section.isList("header")
                ? List.copyOf(section.getStringList("header"))
                : List.of("{brand}", "{brand_sub}");
        List<String> footerLines = section != null && section.isList("footer")
                ? List.copyOf(section.getStringList("footer"))
                : List.of();

        String joinedHeader = String.join("\n", headerLines);
        String joinedFooter = String.join("\n", footerLines);

        return new TabConfig(
                enabled,
                formatPlayerNames,
                playerNameFormat,
                sortByWeight,
                headerLines,
                footerLines,
                joinedHeader,
                joinedFooter,
                joinedHeader.contains(BRAND_ANIMATED_TOKEN),
                joinedFooter.contains(BRAND_ANIMATED_TOKEN),
                playerNameFormat.contains(BRAND_ANIMATED_TOKEN)
        );
    }

    private static ScoreboardConfig parseScoreboard(ConfigurationSection section, Logger logger) {
        boolean enabled = section == null || section.getBoolean("enabled", true);
        boolean hideNumbers = section == null || section.getBoolean("hide-numbers", true);

        List<String> titleFrames = section != null && section.isList("title-frames")
                ? List.copyOf(section.getStringList("title-frames"))
                : List.of("{brand}");
        if (titleFrames.isEmpty()) {
            titleFrames = List.of("{brand}");
        }

        List<String> rawLines = section != null && section.isList("lines")
                ? section.getStringList("lines")
                : List.of();
        if (rawLines.size() > MAX_SCOREBOARD_LINES) {
            if (logger != null) {
                logger.warning("scoreboard.lines has " + rawLines.size()
                        + " entries; Minecraft sidebars support at most " + MAX_SCOREBOARD_LINES
                        + ". Truncating excess lines.");
            }
            rawLines = rawLines.subList(0, MAX_SCOREBOARD_LINES);
        }

        List<String> immutableLines = List.copyOf(rawLines);
        boolean titleAnimated = titleFrames.size() > 1
                || titleFrames.stream().anyMatch(frame -> frame.contains(BRAND_ANIMATED_TOKEN));

        boolean[] lineAnimatedFlags = new boolean[immutableLines.size()];
        for (int i = 0; i < immutableLines.size(); i++) {
            lineAnimatedFlags[i] = immutableLines.get(i).contains(BRAND_ANIMATED_TOKEN);
        }

        return new ScoreboardConfig(enabled, hideNumbers, titleFrames, immutableLines, titleAnimated, lineAnimatedFlags);
    }

    private static NicknameConfig parseNickname(ConfigurationSection section, Logger logger) {
        boolean enabled = section == null || section.getBoolean("enabled", true);
        boolean replacePlayer = section == null || section.getBoolean("replace-player-placeholder", true);
        boolean useExternalDisplay = section == null || section.getBoolean("use-external-displayname", true);
        String externalPlaceholder = getString(section, "external-placeholder", "").trim();
        int minLength = Math.max(1, getInt(section, "min-length", 3));
        int maxLength = Math.max(minLength, getInt(section, "max-length", 20));
        boolean allowSpaces = section == null || section.getBoolean("allow-spaces", true);
        String rawRegex = getString(section, "regex", DEFAULT_NICK_REGEX);
        Pattern pattern;
        try {
            pattern = rawRegex.isBlank() ? Pattern.compile(DEFAULT_NICK_REGEX) : Pattern.compile(rawRegex);
        } catch (PatternSyntaxException ex) {
            if (logger != null) {
                logger.warning("Invalid nickname.regex '" + rawRegex + "'; falling back to default.");
            }
            rawRegex = DEFAULT_NICK_REGEX;
            pattern = Pattern.compile(DEFAULT_NICK_REGEX);
        }
        return new NicknameConfig(
                enabled,
                replacePlayer,
                useExternalDisplay,
                externalPlaceholder,
                minLength,
                maxLength,
                allowSpaces,
                pattern,
                rawRegex
        );
    }

    private static NametagConfig parseNametag(ConfigurationSection section, Logger logger) {
        boolean enabled = section == null || section.getBoolean("enabled", true);
        String rawMode = getString(section, "mode", "DISPLAY").trim().toUpperCase(Locale.ROOT);
        NametagMode mode;
        try {
            mode = NametagMode.valueOf(rawMode);
        } catch (IllegalArgumentException ignored) {
            if (logger != null) {
                logger.warning("Unknown nametag.mode '" + rawMode + "'; falling back to DISPLAY.");
            }
            mode = NametagMode.DISPLAY;
        }
        String prefixFormat = getString(section, "prefix-format", "{rank_tag} ");
        String suffixFormat = getString(section, "suffix-format", "{suffix}");
        String fallbackRankFormat = getString(section, "fallback-rank-format", "<color:#00E640>[{group}]</color>");
        String rawColor = getString(section, "name-color", "WHITE").trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        NamedTextColor namedColor = NamedTextColor.NAMES.value(rawColor);
        if (namedColor == null) {
            if (logger != null) {
                logger.warning("Unknown nametag.name-color '" + rawColor + "'; falling back to 'white'.");
            }
            namedColor = NamedTextColor.WHITE;
            rawColor = "white";
        }
        boolean hideDefaultFallback = section != null && section.getBoolean("hide-default-fallback", false);

        ConfigurationSection displaySec = section != null ? section.getConfigurationSection("display") : null;
        String displayFormat = getString(displaySec, "format", "{rank_tag} <white>{nick}</white>{suffix}");
        float yOffset = (float) (displaySec == null ? 0.25 : displaySec.getDouble("y-offset", 0.25));
        boolean shadow = displaySec == null || displaySec.getBoolean("shadow", true);
        double rawViewRange = displaySec == null ? 0.5 : displaySec.getDouble("view-range", 0.5);
        float viewRange = (float) Math.max(0.1, Math.min(4.0, rawViewRange));
        int backgroundAlpha = Math.max(0, Math.min(255, getInt(displaySec, "background-alpha", 64)));

        NametagDisplayConfig display = new NametagDisplayConfig(
                displayFormat, yOffset, shadow, viewRange, backgroundAlpha
        );
        return new NametagConfig(
                enabled,
                mode,
                prefixFormat,
                suffixFormat,
                fallbackRankFormat,
                namedColor,
                rawColor,
                hideDefaultFallback,
                display
        );
    }

    private static ChatConfig parseChat(ConfigurationSection section) {
        boolean enabled = section == null || section.getBoolean("enabled", true);
        String format = getString(section, "format",
                "{rank_tag}<white>{nick}</white><dark_gray> » </dark_gray><gray>{message}</gray>");
        boolean clickToMessage = section == null || section.getBoolean("click-to-message", true);
        ConfigurationSection hoverSec = section != null ? section.getConfigurationSection("player-hover") : null;
        boolean hoverEnabled = hoverSec == null || hoverSec.getBoolean("enabled", true);
        List<String> hoverLines = getStringList(hoverSec, "lines", List.of(
                "<gradient:#FFFFFF:#A8FF78:#00E640><bold>{nick}</bold></gradient>",
                "<gray>Real Name:</gray> <white>{real_name}</white>",
                "<gray>Rank:</gray> {rank_tag}",
                "<aqua>Click to message {real_name}</aqua>"
        ));
        return new ChatConfig(enabled, format, clickToMessage, hoverEnabled, hoverLines);
    }

    private static MessagesConfig parseMessages(ConfigurationSection section) {
        return new MessagesConfig(
                getString(section, "prefix", "<gradient:#FFFFFF:#A8FF78:#00E640><bold>BrandHUD</bold></gradient> <dark_gray>»</dark_gray> "),
                getString(section, "no-permission", "<red>You do not have permission to use this command.</red>"),
                getString(section, "player-only", "<red>Only players can run this subcommand.</red>"),
                getString(section, "hud-enabled", "<green>Sidebar scoreboard is now <bold>ON</bold>.</green>"),
                getString(section, "hud-disabled", "<yellow>Sidebar scoreboard is now <bold>OFF</bold>.</yellow>"),
                getString(section, "plugin-enabled", "<green>BrandHUD is now <bold>ON</bold>.</green>"),
                getString(section, "plugin-disabled", "<yellow>BrandHUD is now <bold>OFF</bold>. All HUD visuals cleared.</yellow>"),
                getString(section, "already-enabled", "<gray>BrandHUD is already <green>ON</green>.</gray>"),
                getString(section, "already-disabled", "<gray>BrandHUD is already <yellow>OFF</yellow>.</gray>"),
                getString(section, "module-enabled", "<green>Module <white>{module}</white> is now <bold>ON</bold>.</green>"),
                getString(section, "module-disabled", "<yellow>Module <white>{module}</white> is now <bold>OFF</bold>.</yellow>"),
                getString(section, "module-usage", "<gray>Usage: <white>/hud {cmd} [all|tab|scoreboard|nametag]</white></gray>"),
                getString(section, "player-not-found", "<red>Player <white>{player}</white> is not online.</red>"),
                getString(section, "toggle-other-enabled", "<green>Enabled sidebar scoreboard for <white>{player}</white>.</green>"),
                getString(section, "toggle-other-disabled", "<yellow>Disabled sidebar scoreboard for <white>{player}</white>.</yellow>"),
                getString(section, "scoreboard-disabled-config", "<red>The sidebar scoreboard is currently disabled in config.yml.</red>"),
                getString(section, "world-disabled", "<yellow>BrandHUD is disabled in your current world.</yellow>"),
                getString(section, "reloaded", "<green>Configuration reloaded and HUD refreshed for <white>{count}</white> player(s).</green>"),
                getString(section, "setname-usage", "<gray>Usage: <white>/hud setname <name...></white></gray>"),
                getString(section, "setname-success", "<green>Brand name updated to <white>{name}</white> and saved asynchronously.</green>"),
                getString(section, "style-usage", "<gray>Usage: <white>/hud style <preset></white> <gray>(Available: <aqua>{presets}</aqua>)</gray>"),
                getString(section, "style-invalid", "<red>Unknown preset <white>{preset}</white>.</red> <gray>Available: <aqua>{presets}</aqua></gray>"),
                getString(section, "style-success", "<green>Brand preset switched to <aqua>{preset}</aqua> and saved asynchronously.</green>"),
                getString(section, "setip-usage", "<gray>Usage: <white>/hud setip <ip></white></gray>"),
                getString(section, "setip-success", "<green>Server IP updated to <aqua>{ip}</aqua> and saved asynchronously.</green>"),
                getString(section, "nick-usage", "<gray>Usage: <white>/nick <name|reset></white></gray>"),
                getString(section, "nick-disabled", "<red>The nickname system is currently disabled in config.yml.</red>"),
                getString(section, "nick-set", "<green>Your nickname is now <white>{nick}</white><green>.</green>"),
                getString(section, "nick-set-other", "<green>Set <white>{player}</white>'s nickname to <white>{nick}</white><green>.</green>"),
                getString(section, "nick-reset", "<yellow>Your nickname has been reset to <white>{real_name}</white>.</yellow>"),
                getString(section, "nick-reset-other", "<yellow>Reset <white>{player}</white>'s nickname.</yellow>"),
                getString(section, "nick-invalid-length", "<red>Nickname must be between <white>{min}</white> and <white>{max}</white> characters.</red>"),
                getString(section, "nick-invalid-chars", "<red>That nickname contains disallowed characters.</red>"),
                getString(section, "nick-impersonation", "<red>You cannot impersonate another online player's username.</red>"),
                getString(section, "realname-usage", "<gray>Usage: <white>/realname <nick></white></gray>"),
                getString(section, "realname-result", "<gray>Nickname</gray> <white>{nick}</white> <gray>belongs to real player</gray> <aqua>{real_name}</aqua><gray>.</gray>"),
                getString(section, "realname-not-found", "<red>No player found matching nickname <white>{query}</white>.</red>"),
                getString(section, "preview-header", "<gray>Preset:</gray> <aqua>{preset}</aqua> <dark_gray>|</dark_gray> <gray>Small Caps:</gray> <white>{small_caps}</white>"),
                getString(section, "preview-animated", "<gray>Animated ({brand}):</gray> {brand}"),
                getString(section, "preview-static", "<gray>Static ({brand_static}):</gray> {brand_static}"),
                getString(section, "preview-subtitle", "<gray>Subtitle ({brand_sub}):</gray> {brand_sub}"),
                getStringList(section, "info-lines", List.of(
                        "<gradient:#FFFFFF:#A8FF78:#00E640><bold>BrandHUD Diagnostics</bold></gradient>",
                        "<gray>Master:</gray> {master_status} <dark_gray>|</dark_gray> <gray>Tab:</gray> {tab_status} <dark_gray>|</dark_gray> <gray>Scoreboard:</gray> {scoreboard_status} <dark_gray>|</dark_gray> <gray>Nametag:</gray> {nametag_status} <gray>({nametag_mode})</gray> <dark_gray>|</dark_gray> <gray>Task:</gray> {task_status}",
                        "<gray>Brand:</gray> {brand_static} <dark_gray>|</dark_gray> <gray>Preset:</gray> <aqua>{preset}</aqua>",
                        "<gray>IP:</gray> <white>{ip}</white> <dark_gray>|</dark_gray> <gray>Animation:</gray> {anim_status} <dark_gray>|</dark_gray> <gray>Line interval:</gray> <white>{interval}t</white>",
                        "<gray>Tracked players:</gray> <white>{tracked}</white> <dark_gray>|</dark_gray> <gray>Nicks:</gray> <white>{nick_count}</white> <dark_gray>|</dark_gray> <gray>PAPI:</gray> {papi_status} <dark_gray>|</dark_gray> <gray>LuckPerms:</gray> {lp_status}"
                )),
                getString(section, "unknown-subcommand", "<red>Unknown subcommand.</red> <gray>Usage: <white>/hud <on|off|toggle|nick|preview|setname|setip|style|reload|info></white></gray>"),
                getString(section, "usage", "<gray>Usage: <white>/hud <on|off|toggle|nick|preview|setname|setip|style|reload|info></white></gray>")
        );
    }

    private static String getString(ConfigurationSection section, String path, String def) {
        return section == null ? def : section.getString(path, def);
    }

    private static int getInt(ConfigurationSection section, String path, int def) {
        return section == null ? def : section.getInt(path, def);
    }

    private static List<String> getStringList(ConfigurationSection section, String path, List<String> def) {
        if (section == null || !section.isList(path)) {
            return def;
        }
        return List.copyOf(section.getStringList(path));
    }

    public record HudConfig(
            boolean enabled,
            int updateIntervalTicks,
            Set<String> disabledWorlds,
            BrandConfig brand,
            PingColorConfig pingColors,
            NicknameConfig nickname,
            TabConfig tab,
            ScoreboardConfig scoreboard,
            NametagConfig nametag,
            ChatConfig chat,
            MessagesConfig messages
    ) {
        public boolean isTabActive() {
            return enabled && tab.enabled();
        }

        public boolean isScoreboardActive() {
            return enabled && scoreboard.enabled();
        }

        public boolean isNametagActive() {
            return enabled && nametag.enabled();
        }

        public boolean isChatActive() {
            return enabled && chat.enabled();
        }

        public boolean isAnyActive() {
            return isTabActive() || isScoreboardActive() || isNametagActive();
        }

        public boolean isWorldDisabled(String worldName) {
            return worldName != null && disabledWorlds.contains(worldName.toLowerCase(Locale.ROOT));
        }
    }

    public enum NametagMode {
        DISPLAY,
        TEAM
    }

    public record NicknameConfig(
            boolean enabled,
            boolean replacePlayerPlaceholder,
            boolean useExternalDisplayname,
            String externalPlaceholder,
            int minLength,
            int maxLength,
            boolean allowSpaces,
            Pattern allowedPattern,
            String regexRaw
    ) {}

    public record NametagDisplayConfig(
            String format,
            float yOffset,
            boolean shadow,
            float viewRange,
            int backgroundAlpha
    ) {}

    public record NametagConfig(
            boolean enabled,
            NametagMode mode,
            String prefixFormat,
            String suffixFormat,
            String fallbackRankFormat,
            NamedTextColor nameColor,
            String nameColorName,
            boolean hideDefaultFallback,
            NametagDisplayConfig display
    ) {}

    public record ChatConfig(
            boolean enabled,
            String format,
            boolean clickToMessage,
            boolean hoverEnabled,
            List<String> hoverLines
    ) {}

    public record PingColorConfig(
            int goodMax,
            int mediumMax,
            String goodColor,
            String mediumColor,
            String badColor
    ) {}

    public record AnimationConfig(
            boolean enabled,
            int intervalTicks,
            double step
    ) {}

    public record BrandConfig(
            String name,
            String subtitle,
            String ip,
            String decorLeft,
            String decorRight,
            boolean smallCaps,
            boolean bold,
            BrandPreset preset,
            List<String> customColors,
            List<String> effectiveColors,
            String subtitleColor,
            AnimationConfig animation,
            String divider,
            String staticBrandTag,
            String subtitleTag
    ) {
        public static BrandConfig create(
                String name,
                String subtitle,
                String ip,
                String decorLeft,
                String decorRight,
                boolean smallCaps,
                boolean bold,
                BrandPreset preset,
                List<String> customColors,
                List<String> effectiveColors,
                String subtitleColor,
                AnimationConfig animation,
                String divider
        ) {
            BrandConfig base = new BrandConfig(
                    name, subtitle, ip, decorLeft, decorRight, smallCaps, bold, preset,
                    customColors, effectiveColors, subtitleColor,
                    animation, divider, "", ""
            );
            String staticTag = BrandStyler.buildBrandTag(base, 0.0);
            String subTag = BrandStyler.buildSubtitleTag(base);
            return new BrandConfig(
                    name, subtitle, ip, decorLeft, decorRight, smallCaps, bold, preset,
                    customColors, effectiveColors, subtitleColor,
                    animation, divider, staticTag, subTag
            );
        }
    }

    public record TabConfig(
            boolean enabled,
            boolean formatPlayerNames,
            String playerNameFormat,
            boolean sortByWeight,
            List<String> headerLines,
            List<String> footerLines,
            String joinedHeader,
            String joinedFooter,
            boolean headerAnimated,
            boolean footerAnimated,
            boolean playerNameAnimated
    ) {}

    public record ScoreboardConfig(
            boolean enabled,
            boolean hideNumbers,
            List<String> titleFrames,
            List<String> lines,
            boolean titleAnimated,
            boolean[] lineAnimatedFlags
    ) {
        public boolean isLineAnimated(int index) {
            return index >= 0 && index < lineAnimatedFlags.length && lineAnimatedFlags[index];
        }
    }

    public record MessagesConfig(
            String prefix,
            String noPermission,
            String playerOnly,
            String hudEnabled,
            String hudDisabled,
            String pluginEnabled,
            String pluginDisabled,
            String alreadyEnabled,
            String alreadyDisabled,
            String moduleEnabled,
            String moduleDisabled,
            String moduleUsage,
            String playerNotFound,
            String toggleOtherEnabled,
            String toggleOtherDisabled,
            String scoreboardDisabledConfig,
            String worldDisabled,
            String reloaded,
            String setnameUsage,
            String setnameSuccess,
            String styleUsage,
            String styleInvalid,
            String styleSuccess,
            String setipUsage,
            String setipSuccess,
            String nickUsage,
            String nickDisabled,
            String nickSet,
            String nickSetOther,
            String nickReset,
            String nickResetOther,
            String nickInvalidLength,
            String nickInvalidChars,
            String nickImpersonation,
            String realnameUsage,
            String realnameResult,
            String realnameNotFound,
            String previewHeader,
            String previewAnimated,
            String previewStatic,
            String previewSubtitle,
            List<String> infoLines,
            String unknownSubcommand,
            String usage
    ) {}
}
