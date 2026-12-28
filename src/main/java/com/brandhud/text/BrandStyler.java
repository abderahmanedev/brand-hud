package com.brandhud.text;

import com.brandhud.config.ConfigManager.BrandConfig;
import com.brandhud.config.ConfigManager.PingColorConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure, low-allocation typography and gradient styling engine for zero-resource-pack
 * server branding using Unicode Small Caps and Adventure MiniMessage gradients.
 */
public final class BrandStyler {

    private static final char[] SMALL_CAPS_MAP =
            "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ".toCharArray();

    private static final Pattern HEX_PATTERN = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private BrandStyler() {
    }

    /**
     * Built-in server brand color themes.
     */
    public enum BrandPreset {
        SAFEZONE(List.of("#FFFFFF", "#A8FF78", "#00E640"), "#7CFC98"),
        EMERALD(List.of("#38EF7D", "#11998E"), "#86EFAC"),
        AQUA(List.of("#00F2FE", "#4FACFE"), "#7DD3FC"),
        GOLD(List.of("#FFE000", "#FF8C00"), "#FDE68A"),
        CRIMSON(List.of("#FF416C", "#FF4B2B"), "#FDA4AF"),
        SUNSET(List.of("#F7971E", "#FFD200", "#FF512F"), "#FDBA74"),
        ROYAL(List.of("#DA22FF", "#9733EE"), "#E9D5FF"),
        CUSTOM(List.of("#FFFFFF", "#A8FF78", "#00E640"), "#7CFC98");

        private static final List<String> LOWERCASE_NAMES = buildNames();

        private final List<String> colors;
        private final String subtitleColor;

        BrandPreset(List<String> colors, String subtitleColor) {
            this.colors = colors;
            this.subtitleColor = subtitleColor;
        }

        private static List<String> buildNames() {
            List<String> names = new ArrayList<>(values().length);
            for (BrandPreset preset : values()) {
                names.add(preset.name().toLowerCase(Locale.ROOT));
            }
            return List.copyOf(names);
        }

        public List<String> colors() {
            return colors;
        }

        public String subtitleColor() {
            return subtitleColor;
        }

        public static List<String> lowercaseNames() {
            return LOWERCASE_NAMES;
        }

        /**
         * Parses a preset name case-insensitively, returning {@code null} if unknown.
         */
        public static BrandPreset parseOrNull(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            try {
                return BrandPreset.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }

        /**
         * Parses a preset name case-insensitively, falling back to {@link #SAFEZONE}.
         */
        public static BrandPreset fromString(String raw) {
            BrandPreset parsed = parseOrNull(raw);
            return parsed != null ? parsed : SAFEZONE;
        }
    }

    /**
     * Converts ASCII letters ({@code a-z}, {@code A-Z}) into crisp Unicode Small Caps while
     * leaving numbers, spaces, punctuation, Arabic/Unicode scripts, MiniMessage {@code <...>} tags,
     * and legacy {@code &}/{@code §}/{@code &#RRGGBB}/{@code &x} color codes untouched.
     */
    public static String toSmallCaps(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        int len = input.length();
        StringBuilder out = new StringBuilder(len);

        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);

            // Preserve MiniMessage tags <...> verbatim
            if (c == '<') {
                int closeIdx = findTagClose(input, i);
                if (closeIdx != -1) {
                    out.append(input, i, closeIdx + 1);
                    i = closeIdx;
                    continue;
                }
            }

            // Preserve legacy color/formatting sequences verbatim
            if ((c == '&' || c == '\u00A7') && i + 1 < len) {
                char next = input.charAt(i + 1);
                if (c == '&' && next == '#' && i + 7 < len && isHexRange(input, i + 2, 6)) {
                    out.append(input, i, i + 8);
                    i += 7;
                    continue;
                }
                if ((next == 'x' || next == 'X') && i + 13 < len && isBungeeHexAt(input, i)) {
                    out.append(input, i, i + 14);
                    i += 13;
                    continue;
                }
                if (isLegacyCodeChar(next)) {
                    out.append(c).append(next);
                    i++;
                    continue;
                }
            }

            if (c >= 'A' && c <= 'Z') {
                out.append(SMALL_CAPS_MAP[c - 'A']);
            } else if (c >= 'a' && c <= 'z') {
                out.append(SMALL_CAPS_MAP[c - 'a']);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * Returns {@code true} if {@code raw} is a valid {@code #RRGGBB} hex color string.
     */
    public static boolean isValidHex(String raw) {
        return raw != null && HEX_PATTERN.matcher(raw.trim()).matches();
    }

    /**
     * Validates a configured list of {@code #RRGGBB} hex colors, falling back to
     * {@link BrandPreset#SAFEZONE} colors if null, invalid, or fewer than 2 colors.
     */
    public static List<String> resolveColors(BrandPreset preset, List<String> customColors) {
        if (preset != BrandPreset.CUSTOM) {
            return preset.colors();
        }
        if (customColors == null || customColors.size() < 2) {
            return BrandPreset.SAFEZONE.colors();
        }
        List<String> valid = new ArrayList<>(customColors.size());
        for (String raw : customColors) {
            if (!isValidHex(raw)) {
                return BrandPreset.SAFEZONE.colors();
            }
            valid.add(raw.trim().toUpperCase(Locale.ROOT));
        }
        return valid.size() >= 2 ? List.copyOf(valid) : BrandPreset.SAFEZONE.colors();
    }

    /**
     * Resolves a single hex color string, returning {@code fallback} when invalid.
     */
    public static String resolveHexOrDefault(String raw, String fallback) {
        return isValidHex(raw) ? raw.trim().toUpperCase(Locale.ROOT) : fallback;
    }

    /**
     * Formats player latency with MiniMessage hex coloring based on configured thresholds.
     */
    public static String formatColoredPing(int pingMs, PingColorConfig pingColors) {
        int safePing = Math.max(0, pingMs);
        String color;
        if (safePing <= pingColors.goodMax()) {
            color = pingColors.goodColor();
        } else if (safePing <= pingColors.mediumMax()) {
            color = pingColors.mediumColor();
        } else {
            color = pingColors.badColor();
        }
        return "<" + color + ">" + safePing + "ms</" + color + ">";
    }

    /**
     * Formats server TPS with MiniMessage hex coloring ({@code >=19.0} good, {@code >=17.0} medium, {@code <17.0} bad).
     */
    public static String formatColoredTps(double currentTps, String formattedTps, PingColorConfig pingColors) {
        String color;
        if (currentTps >= 19.0) {
            color = pingColors.goodColor();
        } else if (currentTps >= 17.0) {
            color = pingColors.mediumColor();
        } else {
            color = pingColors.badColor();
        }
        return "<" + color + ">" + formattedTps + "</" + color + ">";
    }

    /**
     * Resolves the subtitle hex color for a preset (or validated custom colors).
     */
    public static String resolveSubtitleColor(BrandPreset preset, List<String> effectiveColors) {
        if (preset == BrandPreset.CUSTOM && effectiveColors != null && !effectiveColors.isEmpty()) {
            return effectiveColors.get(Math.min(1, effectiveColors.size() - 1));
        }
        return preset.subtitleColor();
    }

    /**
     * Builds the MiniMessage gradient string for the server brand at the given animation {@code phase}
     * (clamped within {@code [-1.0, 1.0]}).
     */
    public static String buildBrandTag(BrandConfig brand, double phase) {
        if (brand == null) {
            return "";
        }
        String rawName = brand.name();
        if (rawName == null || rawName.isEmpty()) {
            return "";
        }

        String text = brand.smallCaps() ? toSmallCaps(rawName) : rawName;
        String inner = brand.bold() ? "<bold>" + text + "</bold>" : text;

        double clampedPhase = clampPhase(phase);
        List<String> colors = brand.effectiveColors();

        StringBuilder sb = new StringBuilder(inner.length() + 96);
        String accent = brand.subtitleColor();
        String decorLeft = brand.decorLeft();
        String decorRight = brand.decorRight();

        if (decorLeft != null && !decorLeft.isEmpty()) {
            sb.append('<').append(accent).append('>').append(decorLeft)
                    .append("</").append(accent).append('>');
        }

        sb.append("<gradient");
        for (String hex : colors) {
            sb.append(':').append(hex);
        }
        if (Math.abs(clampedPhase) > 1e-6) {
            sb.append(':').append(String.format(Locale.ROOT, "%.2f", clampedPhase));
        }
        sb.append('>').append(inner).append("</gradient>");

        if (decorRight != null && !decorRight.isEmpty()) {
            sb.append('<').append(accent).append('>').append(decorRight)
                    .append("</").append(accent).append('>');
        }
        return sb.toString();
    }

    /**
     * Builds the styled MiniMessage subtitle string (Small Caps if enabled + preset accent hex color).
     */
    public static String buildSubtitleTag(BrandConfig brand) {
        if (brand == null || brand.subtitle() == null || brand.subtitle().isEmpty()) {
            return "";
        }
        String text = brand.smallCaps() ? toSmallCaps(brand.subtitle()) : brand.subtitle();
        String color = brand.subtitleColor();
        return "<" + color + ">" + text + "</" + color + ">";
    }

    /**
     * Advances gradient animation phase smoothly across {@code [-1.0, 1.0]}.
     */
    public static double advancePhase(double currentPhase, double step) {
        double next = currentPhase + step;
        if (next > 1.0) {
            next = -1.0 + ((next - 1.0) % 2.0);
        } else if (next < -1.0) {
            next = 1.0 - ((-1.0 - next) % 2.0);
        }
        return clampPhase(next);
    }

    public static double clampPhase(double phase) {
        if (Double.isNaN(phase) || Double.isInfinite(phase)) {
            return 0.0;
        }
        return Math.max(-1.0, Math.min(1.0, phase));
    }

    private static int findTagClose(String s, int openIdx) {
        for (int j = openIdx + 1; j < s.length(); j++) {
            char ch = s.charAt(j);
            if (ch == '>') {
                return j;
            }
            if (ch == '<') {
                return -1;
            }
        }
        return -1;
    }

    private static boolean isHexRange(String s, int start, int length) {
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

    private static boolean isBungeeHexAt(String s, int start) {
        for (int pair = 0; pair < 6; pair++) {
            int pIdx = start + 2 + pair * 2;
            char marker = s.charAt(pIdx);
            if (marker != '&' && marker != '\u00A7') {
                return false;
            }
            if (!isHexRange(s, pIdx + 1, 1)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isLegacyCodeChar(char ch) {
        char lower = Character.toLowerCase(ch);
        return (lower >= '0' && lower <= '9')
                || (lower >= 'a' && lower <= 'f')
                || (lower >= 'k' && lower <= 'o')
                || lower == 'r';
    }
}
