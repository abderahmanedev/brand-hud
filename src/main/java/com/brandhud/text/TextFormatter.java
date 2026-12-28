package com.brandhud.text;

import com.brandhud.config.ConfigManager.BrandConfig;
import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.NametagConfig;
import com.brandhud.config.ConfigManager.NametagDisplayConfig;
import com.brandhud.config.ConfigManager.NametagMode;
import com.brandhud.config.ConfigManager.NicknameConfig;
import com.brandhud.config.ConfigManager.PingColorConfig;
import com.brandhud.hook.HookManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Unified Adventure API formatter supporting simultaneous legacy {@code &}/{@code &#RRGGBB} codes,
 * full MiniMessage tags, Arabic/Unicode text, built-in + PlaceholderAPI placeholders, and
 * stylized brand placeholders ({@code {brand}}, {@code {brand_static}}, {@code {brand_sub}}, {@code {divider}}).
 */
public final class TextFormatter {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN_SERIALIZER = PlainTextComponentSerializer.plainText();

    private static final String LEGACY_DECORATION_RESET =
            "<!bold><!italic><!underlined><!strikethrough><!obfuscated>";

    private static final Pattern DEFAULT_NICK_PATTERN = Pattern.compile("^[\\p{L}\\p{N}_]+$");

    private final HookManager hookManager;

    public TextFormatter(HookManager hookManager) {
        this.hookManager = hookManager;
    }

    private static NicknameConfig defaultNicknameConfig() {
        return new NicknameConfig(
                true,
                true,
                true,
                "",
                3,
                20,
                false,
                DEFAULT_NICK_PATTERN,
                "^[\\p{L}\\p{N}_]+$"
        );
    }

    /**
     * Captures server-wide placeholder values and pre-built brand tags once per tick
     * so updating N players avoids redundant TPS, memory, clock, and gradient string allocations.
     */
    public static SharedContext captureSharedContext(
            HudConfig config,
            String animatedBrandTag
    ) {
        return captureSharedContext(
                config.brand(),
                config.pingColors(),
                config.nametag(),
                config.nickname(),
                animatedBrandTag
        );
    }

    public static SharedContext captureSharedContext(
            BrandConfig brand,
            PingColorConfig pingColors,
            String animatedBrandTag
    ) {
        NametagConfig defaultNametag = new NametagConfig(
                true,
                NametagMode.DISPLAY,
                "{rank_tag} ",
                "{suffix}",
                "<color:#00E640>[{group}]</color>",
                NamedTextColor.WHITE,
                "white",
                true,
                new NametagDisplayConfig("{rank_tag} <white>{nick}</white>{suffix}", 0.25f, true, 0.5f, 0x40)
        );
        return captureSharedContext(brand, pingColors, defaultNametag, defaultNicknameConfig(), animatedBrandTag);
    }

    public static SharedContext captureSharedContext(
            BrandConfig brand,
            PingColorConfig pingColors,
            NametagConfig nametag,
            String animatedBrandTag
    ) {
        return captureSharedContext(brand, pingColors, nametag, defaultNicknameConfig(), animatedBrandTag);
    }

    public static SharedContext captureSharedContext(
            BrandConfig brand,
            PingColorConfig pingColors,
            NametagConfig nametag,
            NicknameConfig nickname,
            String animatedBrandTag
    ) {
        double[] tps = Bukkit.getTPS();
        double currentTps = tps.length > 0 ? Math.min(20.0, tps[0]) : 20.0;
        String formattedTps = String.format(Locale.US, "%.1f", currentTps);
        String tpsColored = BrandStyler.formatColoredTps(currentTps, formattedTps, pingColors);
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        long maxMb = rt.maxMemory() / (1024L * 1024L);
        return new SharedContext(
                Integer.toString(Bukkit.getOnlinePlayers().size()),
                Integer.toString(Bukkit.getMaxPlayers()),
                formattedTps,
                tpsColored,
                Long.toString(usedMb),
                Long.toString(maxMb),
                LocalDate.now().format(DATE_FORMATTER),
                LocalTime.now().format(TIME_FORMATTER),
                animatedBrandTag,
                brand.staticBrandTag(),
                brand.subtitleTag(),
                brand.divider(),
                brand.ip(),
                pingColors,
                nametag,
                nickname != null ? nickname : defaultNicknameConfig()
        );
    }

    /**
     * Resolves brand tokens ({@code {brand}}, {@code {brand_static}}, {@code {brand_sub}}, {@code {divider}}, {@code {ip}})
     * inside non-player strings such as command messages and {@code /hud preview}.
     */
    public static String resolveBrandTokens(String template, BrandConfig brand, String animatedBrandTag) {
        if (template == null || template.isEmpty() || template.indexOf('{') == -1) {
            return template == null ? "" : template;
        }
        String result = replaceToken(template, "{brand}", animatedBrandTag);
        result = replaceToken(result, "{brand_static}", brand.staticBrandTag());
        result = replaceToken(result, "{brand_sub}", brand.subtitleTag());
        result = replaceToken(result, "{divider}", brand.divider());
        result = replaceToken(result, "{ip}", brand.ip());
        return result;
    }

    /**
     * Resolves brand placeholders, built-in placeholders, and PlaceholderAPI placeholders into
     * a raw string suitable for delta comparison before Adventure deserialization.
     */
    public String resolvePlaceholders(Player player, String template, SharedContext shared) {
        return resolvePlaceholders(player, template, shared, null);
    }

    /**
     * Resolves brand, nickname ({@code {nick}}, {@code {real_name}}, {@code {player}}), built-in,
     * and PlaceholderAPI placeholders into a raw string suitable for delta comparison.
     */
    public String resolvePlaceholders(
            Player player,
            String template,
            SharedContext shared,
            String activeNickname
    ) {
        if (template == null || template.isEmpty()) {
            return "";
        }

        String result = template;
        if (result.indexOf('{') != -1) {
            result = replaceToken(result, "{brand}", shared.animatedBrand());
            result = replaceToken(result, "{brand_static}", shared.staticBrand());
            result = replaceToken(result, "{brand_sub}", shared.brandSubtitle());
            result = replaceToken(result, "{divider}", shared.divider());
            result = replaceToken(result, "{ip}", shared.ip());

            if (result.indexOf('{') != -1) {
                UUID uuid = player.getUniqueId();
                String realName = player.getName();
                NicknameConfig nickCfg = shared.nickname();
                boolean nickEnabled = nickCfg == null || nickCfg.enabled();
                String effectiveNick = (nickEnabled && activeNickname != null && !activeNickname.isEmpty())
                        ? activeNickname
                        : realName;
                boolean replacePlayer = nickCfg == null
                        || (nickCfg.enabled() && nickCfg.replacePlayerPlaceholder());
                String playerToken = replacePlayer ? effectiveNick : realName;

                result = replaceToken(result, "{real_name}", realName);
                result = replaceToken(result, "{nick}", effectiveNick);
                result = replaceToken(result, "{player}", playerToken);
                if (result.contains("{displayname}")) {
                    result = replaceToken(result, "{displayname}", PLAIN_SERIALIZER.serialize(player.displayName()));
                }
                result = replaceToken(result, "{online}", shared.online());
                result = replaceToken(result, "{max_online}", shared.maxOnline());
                if (result.contains("{ping}") || result.contains("{ping_colored}")) {
                    int ping = Math.max(0, player.getPing());
                    if (result.contains("{ping}")) {
                        result = replaceToken(result, "{ping}", Integer.toString(ping));
                    }
                    if (result.contains("{ping_colored}")) {
                        result = replaceToken(result, "{ping_colored}",
                                BrandStyler.formatColoredPing(ping, shared.pingColors()));
                    }
                }
                result = replaceToken(result, "{tps_colored}", shared.tpsColored());
                result = replaceToken(result, "{tps}", shared.tps());
                if (result.contains("{world}")) {
                    result = replaceToken(result, "{world}", player.getWorld().getName());
                }
                if (result.contains("{x}") || result.contains("{y}") || result.contains("{z}")) {
                    Location loc = player.getLocation();
                    if (result.contains("{x}")) {
                        result = replaceToken(result, "{x}", Integer.toString(loc.getBlockX()));
                    }
                    if (result.contains("{y}")) {
                        result = replaceToken(result, "{y}", Integer.toString(loc.getBlockY()));
                    }
                    if (result.contains("{z}")) {
                        result = replaceToken(result, "{z}", Integer.toString(loc.getBlockZ()));
                    }
                }
                result = replaceToken(result, "{ram_used}", shared.ramUsedMb());
                result = replaceToken(result, "{ram_max}", shared.ramMaxMb());
                result = replaceToken(result, "{date}", shared.date());
                result = replaceToken(result, "{time}", shared.time());

                if (hookManager != null) {
                    if (result.contains("{rank_tag}")) {
                        result = replaceToken(result, "{rank_tag}", hookManager.getRankTag(uuid, shared.nametag()));
                    }
                    if (result.contains("{prefix}")) {
                        result = replaceToken(result, "{prefix}", hookManager.getPrefix(uuid));
                    }
                    if (result.contains("{suffix}")) {
                        result = replaceToken(result, "{suffix}", hookManager.getSuffix(uuid));
                    }
                    if (result.contains("{group}")) {
                        result = replaceToken(result, "{group}", hookManager.getPrimaryGroup(uuid));
                    }
                    if (result.contains("{weight}")) {
                        result = replaceToken(result, "{weight}", Integer.toString(hookManager.getGroupWeight(uuid)));
                    }
                } else {
                    result = replaceToken(result, "{rank_tag}", "");
                    result = replaceToken(result, "{prefix}", "");
                    result = replaceToken(result, "{suffix}", "");
                    result = replaceToken(result, "{group}", "");
                    result = replaceToken(result, "{weight}", "0");
                }
            }
        }

        if (hookManager != null && result.indexOf('%') != -1) {
            result = hookManager.applyPlaceholders(player, result);
        }

        return result;
    }

    /**
     * Parses a single-line or multiline resolved string into an Adventure {@link Component}.
     * Multiline strings are parsed line-by-line and joined with newlines so unclosed tags or legacy
     * formatting on one line never bleed into subsequent lines.
     */
    public Component formatMultilineComponent(String resolvedText) {
        if (resolvedText == null || resolvedText.isEmpty()) {
            return Component.empty();
        }
        if (resolvedText.indexOf('\n') == -1) {
            return formatComponent(resolvedText);
        }
        String[] lines = resolvedText.split("\n", -1);
        List<Component> components = new ArrayList<>(lines.length);
        for (String line : lines) {
            components.add(formatComponent(line));
        }
        return Component.join(JoinConfiguration.newlines(), components);
    }

    /**
     * Parses a single resolved line (supporting legacy {@code &}/{@code &#RRGGBB}, MiniMessage,
     * and Arabic/Unicode) into an Adventure {@link Component}.
     */
    public Component formatComponent(String resolvedLine) {
        if (resolvedLine == null || resolvedLine.isEmpty()) {
            return Component.empty();
        }
        String prepared = legacyToMiniMessage(resolvedLine);
        return MINI_MESSAGE.deserialize(prepared);
    }

    /**
     * Converts legacy {@code &}/{@code §} color codes, {@code &#RRGGBB} hex codes,
     * and {@code &x&R&R&G&G&B&B} Bungee hex sequences into MiniMessage tags in a single pass.
     * Legacy color codes emit explicit decoration resets so bold/italic prefixes never bleed.
     */
    public static String legacyToMiniMessage(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        int len = input.length();
        StringBuilder out = new StringBuilder(len + 16);

        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if ((c == '&' || c == '\u00A7') && i + 1 < len) {
                char next = input.charAt(i + 1);

                // &#RRGGBB hex format
                if (c == '&' && next == '#' && i + 7 < len && isHexSequence(input, i + 2, 6)) {
                    out.append(LEGACY_DECORATION_RESET)
                            .append("<#")
                            .append(input, i + 2, i + 8)
                            .append('>');
                    i += 7;
                    continue;
                }

                // &x&R&R&G&G&B&B or §x§R§R§G§G§B§B Bungee hex format
                if ((next == 'x' || next == 'X') && i + 13 < len) {
                    String hex = parseBungeeHex(input, i, c);
                    if (hex != null) {
                        out.append(LEGACY_DECORATION_RESET)
                                .append("<#")
                                .append(hex)
                                .append('>');
                        i += 13;
                        continue;
                    }
                }

                String tag = mapLegacyCode(Character.toLowerCase(next));
                if (tag != null) {
                    out.append(tag);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static String mapLegacyCode(char code) {
        return switch (code) {
            case '0' -> LEGACY_DECORATION_RESET + "<black>";
            case '1' -> LEGACY_DECORATION_RESET + "<dark_blue>";
            case '2' -> LEGACY_DECORATION_RESET + "<dark_green>";
            case '3' -> LEGACY_DECORATION_RESET + "<dark_aqua>";
            case '4' -> LEGACY_DECORATION_RESET + "<dark_red>";
            case '5' -> LEGACY_DECORATION_RESET + "<dark_purple>";
            case '6' -> LEGACY_DECORATION_RESET + "<gold>";
            case '7' -> LEGACY_DECORATION_RESET + "<gray>";
            case '8' -> LEGACY_DECORATION_RESET + "<dark_gray>";
            case '9' -> LEGACY_DECORATION_RESET + "<blue>";
            case 'a' -> LEGACY_DECORATION_RESET + "<green>";
            case 'b' -> LEGACY_DECORATION_RESET + "<aqua>";
            case 'c' -> LEGACY_DECORATION_RESET + "<red>";
            case 'd' -> LEGACY_DECORATION_RESET + "<light_purple>";
            case 'e' -> LEGACY_DECORATION_RESET + "<yellow>";
            case 'f' -> LEGACY_DECORATION_RESET + "<white>";
            case 'k' -> "<obfuscated>";
            case 'l' -> "<bold>";
            case 'm' -> "<strikethrough>";
            case 'n' -> "<underlined>";
            case 'o' -> "<italic>";
            case 'r' -> "<reset>";
            default -> null;
        };
    }

    private static boolean isHexSequence(String s, int start, int length) {
        for (int i = 0; i < length; i++) {
            char ch = s.charAt(start + i);
            boolean hex = (ch >= '0' && ch <= '9')
                    || (ch >= 'a' && ch <= 'f')
                    || (ch >= 'A' && ch <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    private static String parseBungeeHex(String s, int start, char prefix) {
        char[] digits = new char[6];
        for (int pair = 0; pair < 6; pair++) {
            int pIdx = start + 2 + pair * 2;
            char marker = s.charAt(pIdx);
            if (marker != prefix && marker != '&' && marker != '\u00A7') {
                return null;
            }
            char digit = s.charAt(pIdx + 1);
            boolean hex = (digit >= '0' && digit <= '9')
                    || (digit >= 'a' && digit <= 'f')
                    || (digit >= 'A' && digit <= 'F');
            if (!hex) {
                return null;
            }
            digits[pair] = digit;
        }
        return new String(digits);
    }

    private static String replaceToken(String text, String token, String replacement) {
        int idx = text.indexOf(token);
        if (idx == -1) {
            return text;
        }
        String safeReplacement = replacement == null ? "" : replacement;
        StringBuilder sb = new StringBuilder(text.length());
        int start = 0;
        while (idx != -1) {
            sb.append(text, start, idx).append(safeReplacement);
            start = idx + token.length();
            idx = text.indexOf(token, start);
        }
        sb.append(text, start, text.length());
        return sb.toString();
    }

    /**
     * Trims leading spaces and collapses repeated spaces caused by empty {@code {prefix}} / {@code {suffix}} tokens
     * in Tab player list names so players without LuckPerms remain flush and evenly spaced.
     */
    public static String normalizePlayerListSpacing(String resolved) {
        if (resolved == null || resolved.isEmpty()) {
            return "";
        }
        String trimmed = resolved.stripLeading();
        if (!trimmed.contains("  ")) {
            return trimmed;
        }
        StringBuilder sb = new StringBuilder(trimmed.length());
        boolean prevSpace = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == ' ') {
                if (!prevSpace) {
                    sb.append(c);
                    prevSpace = true;
                }
            } else {
                sb.append(c);
                prevSpace = false;
            }
        }
        return sb.toString();
    }

    /**
     * Resolves a player's nametag prefix using {@link NametagConfig#prefixFormat()} and guarantees
     * exactly one trailing space separates non-empty rank text from the player's username.
     */
    public String resolveNametagPrefix(Player player, NametagConfig nametag, SharedContext shared) {
        return resolveNametagPrefix(player, nametag, shared, null);
    }

    public String resolveNametagPrefix(
            Player player,
            NametagConfig nametag,
            SharedContext shared,
            String activeNickname
    ) {
        if (nametag == null || nametag.prefixFormat() == null || nametag.prefixFormat().isEmpty()) {
            return "";
        }
        String resolved = resolvePlaceholders(player, nametag.prefixFormat(), shared, activeNickname);
        return ensureTrailingSeparatorSpace(resolved);
    }

    /**
     * Resolves a player's nametag suffix using {@link NametagConfig#suffixFormat()}.
     */
    public String resolveNametagSuffix(Player player, NametagConfig nametag, SharedContext shared) {
        return resolveNametagSuffix(player, nametag, shared, null);
    }

    public String resolveNametagSuffix(
            Player player,
            NametagConfig nametag,
            SharedContext shared,
            String activeNickname
    ) {
        if (nametag == null || nametag.suffixFormat() == null || nametag.suffixFormat().isEmpty()) {
            return "";
        }
        return resolvePlaceholders(player, nametag.suffixFormat(), shared, activeNickname);
    }

    /**
     * Resolves an above-head {@code TextDisplay} nametag template, cleaning up leading/duplicate spaces
     * and omitting blank lines (e.g., when a 2-line layout has no {@code {rank_tag}}).
     */
    public String resolveNametagDisplay(
            Player player,
            NametagConfig nametag,
            SharedContext shared,
            String activeNickname
    ) {
        if (nametag == null || nametag.display() == null) {
            return "";
        }
        String format = nametag.display().format();
        if (format == null || format.isEmpty()) {
            return "";
        }
        String resolved = resolvePlaceholders(player, format, shared, activeNickname);
        return normalizeDisplayLines(resolved);
    }

    /**
     * Normalizes multi-line display text by collapsing leading/redundant spaces on each line
     * and stripping lines that contain no visible characters.
     */
    public static String normalizeDisplayLines(String resolved) {
        if (resolved == null || resolved.isEmpty()) {
            return "";
        }
        String normalized = resolved.replace("\r", "");
        String[] rawLines = normalized.split("\n", -1);
        List<String> kept = new ArrayList<>(rawLines.length);
        for (String line : rawLines) {
            String cleaned = normalizePlayerListSpacing(line).stripTrailing();
            if (!stripAllFormatting(cleaned).isBlank()) {
                kept.add(cleaned);
            }
        }
        return kept.isEmpty() ? "" : String.join("\n", kept);
    }

    /**
     * Strips both legacy {@code &}/{@code &#RRGGBB}/{@code §} codes and MiniMessage tags,
     * returning the visible plain text.
     */
    public static String stripAllFormatting(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String converted = legacyToMiniMessage(input);
        return PLAIN_SERIALIZER.serialize(MINI_MESSAGE.deserialize(converted));
    }

    /**
     * Resolves {@code {rank_tag}} cleanly: uses LuckPerms {@code prefix} if non-blank, otherwise
     * formats {@link NametagConfig#fallbackRankFormat()} with capitalized {@code {group}},
     * hiding {@code default} when {@link NametagConfig#hideDefaultFallback()} is enabled.
     */
    public static String resolveRankTag(String rawPrefix, String primaryGroup, NametagConfig nametag) {
        if (rawPrefix != null && !rawPrefix.isBlank()) {
            return rawPrefix;
        }
        if (nametag == null || primaryGroup == null || primaryGroup.isBlank()) {
            return "";
        }
        String trimmedGroup = primaryGroup.trim();
        if (nametag.hideDefaultFallback() && "default".equalsIgnoreCase(trimmedGroup)) {
            return "";
        }
        String fallback = nametag.fallbackRankFormat();
        if (fallback == null || fallback.isEmpty()) {
            return "";
        }
        return replaceToken(fallback, "{group}", capitalizeGroupName(trimmedGroup));
    }

    /**
     * Capitalizes group segments cleanly (e.g. {@code admin} -> {@code Admin}, {@code VIP} -> {@code VIP}).
     */
    public static String capitalizeGroupName(String group) {
        if (group == null || group.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(group.length());
        boolean capitalizeNext = true;
        for (int i = 0; i < group.length(); i++) {
            char c = group.charAt(i);
            if (c == '_' || c == '-' || c == ' ') {
                sb.append(c);
                capitalizeNext = true;
            } else if (capitalizeNext) {
                sb.append(Character.toUpperCase(c));
                capitalizeNext = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Ensures non-empty formatted prefix text ends with a single visible separator space
     * before the username, while returning {@code ""} for empty/whitespace-only prefixes.
     */
    public static String ensureTrailingSeparatorSpace(String formattedPrefix) {
        if (formattedPrefix == null || formattedPrefix.isBlank()) {
            return "";
        }
        Component parsed = MINI_MESSAGE.deserialize(legacyToMiniMessage(formattedPrefix));
        String plain = PLAIN_SERIALIZER.serialize(parsed);
        if (plain.isBlank()) {
            return "";
        }
        if (Character.isWhitespace(plain.charAt(plain.length() - 1))) {
            while (formattedPrefix.endsWith("  ")) {
                formattedPrefix = formattedPrefix.substring(0, formattedPrefix.length() - 1);
            }
            return formattedPrefix;
        }
        return formattedPrefix + " ";
    }

    public record SharedContext(
            String online,
            String maxOnline,
            String tps,
            String tpsColored,
            String ramUsedMb,
            String ramMaxMb,
            String date,
            String time,
            String animatedBrand,
            String staticBrand,
            String brandSubtitle,
            String divider,
            String ip,
            PingColorConfig pingColors,
            NametagConfig nametag,
            NicknameConfig nickname
    ) {
        public SharedContext(
                String online,
                String maxOnline,
                String tps,
                String tpsColored,
                String ramUsedMb,
                String ramMaxMb,
                String date,
                String time,
                String animatedBrand,
                String staticBrand,
                String brandSubtitle,
                String divider,
                String ip,
                PingColorConfig pingColors,
                NametagConfig nametag
        ) {
            this(
                    online, maxOnline, tps, tpsColored, ramUsedMb, ramMaxMb, date, time,
                    animatedBrand, staticBrand, brandSubtitle, divider, ip,
                    pingColors, nametag, defaultNicknameConfig()
            );
        }
    }
}
