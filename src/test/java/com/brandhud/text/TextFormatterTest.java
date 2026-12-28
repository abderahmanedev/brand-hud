package com.brandhud.text;

import com.brandhud.chat.ChatListener;
import com.brandhud.chat.ChatListener.ChatContext;
import com.brandhud.config.ConfigManager.AnimationConfig;
import com.brandhud.config.ConfigManager.BrandConfig;
import com.brandhud.config.ConfigManager.NametagConfig;
import com.brandhud.config.ConfigManager.NametagDisplayConfig;
import com.brandhud.config.ConfigManager.NametagMode;
import com.brandhud.config.ConfigManager.NicknameConfig;
import com.brandhud.config.ConfigManager.PingColorConfig;
import com.brandhud.text.BrandStyler.BrandPreset;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextFormatterTest {

    private static final BrandConfig SAMPLE_BRAND = BrandConfig.create(
            "SAFE ZONE",
            "SURVIVAL SMP",
            "safezone.one-mc.com",
            "✦ ",
            " ✦",
            true,
            true,
            BrandPreset.SAFEZONE,
            List.of(),
            BrandPreset.SAFEZONE.colors(),
            BrandPreset.SAFEZONE.subtitleColor(),
            new AnimationConfig(true, 6, 0.12),
            "<dark_gray>⎯⎯⎯"
    );

    private final TextFormatter formatter = new TextFormatter(null);

    @Test
    void supportsMixedLegacyHexAndMiniMessageWithUnicode() {
        Component comp = formatter.formatComponent(
                "&#38BDF8&lمرحبا <gradient:#A855F7:#EC4899>Server</gradient> &7| &a100%"
        );
        String plain = PlainTextComponentSerializer.plainText().serialize(comp);
        assertEquals("مرحبا Server | 100%", plain);
    }

    @Test
    void convertsBungeeHexAndSectionCodesSafely() {
        String converted = TextFormatter.legacyToMiniMessage("&x&F&F&8&8&0&0Hello §aWorld & Tom");
        assertTrue(converted.contains("<#FF8800>"));
        assertTrue(converted.contains("<green>"));
        assertTrue(converted.contains("& Tom"));
    }

    @Test
    void resolvesBrandAndIpTokensWithoutSmallCapsOnIp() {
        String animated = BrandStyler.buildBrandTag(SAMPLE_BRAND, 0.24);
        String resolved = TextFormatter.resolveBrandTokens(
                "{brand} | {brand_static} | {brand_sub} | {divider} | {ip}",
                SAMPLE_BRAND,
                animated
        );
        Component comp = formatter.formatComponent(resolved);
        String plain = PlainTextComponentSerializer.plainText().serialize(comp);
        assertEquals("✦ ꜱᴀꜰᴇ ᴢᴏɴᴇ ✦ | ✦ ꜱᴀꜰᴇ ᴢᴏɴᴇ ✦ | ꜱᴜʀᴠɪᴠᴀʟ ꜱᴍᴘ | ⎯⎯⎯ | safezone.one-mc.com", plain);
    }

    @Test
    void normalizesEmptyPrefixAndSuffixWhitespaceInTabPlayerName() {
        String noPrefix = TextFormatter.normalizePlayerListSpacing("  &fAbdou7_xD  &8• <#55FF55>38ms</#55FF55>");
        assertEquals("&fAbdou7_xD &8• <#55FF55>38ms</#55FF55>", noPrefix);

        String withPrefix = TextFormatter.normalizePlayerListSpacing("&c[Admin] &fAbdou7_xD &8• <#55FF55>38ms</#55FF55>");
        assertEquals("&c[Admin] &fAbdou7_xD &8• <#55FF55>38ms</#55FF55>", withPrefix);
    }

    @Test
    void multilineFormattingIsolatesLinesFromUnclosedTags() {
        Component comp = formatter.formatMultilineComponent("&c&lLine1\n<gray>Line2\n&aLine3");
        String plain = PlainTextComponentSerializer.plainText().serialize(comp);
        assertEquals("Line1\nLine2\nLine3", plain);

        List<TextComponent> nodes = collectTextNodes(comp);
        TextComponent line2 = nodes.stream().filter(t -> t.content().contains("Line2")).findFirst().orElseThrow();
        assertEquals(TextDecoration.State.NOT_SET, line2.decoration(TextDecoration.BOLD));
    }

    @Test
    void legacyHexInsideClickTagPreservesClickEvent() {
        Component comp = formatter.formatComponent(
                "<click:run_command:'/hud preview'>&#38BDF8&lPreview</click>"
        );
        TextComponent node = collectTextNodes(comp).stream()
                .filter(t -> t.content().contains("Preview"))
                .findFirst()
                .orElse(null);
        assertNotNull(node);
        assertNotNull(node.clickEvent());
        assertEquals(ClickEvent.Action.RUN_COMMAND, node.clickEvent().action());
        assertEquals("/hud preview", ((ClickEvent.Payload.Text) node.clickEvent().payload()).value());
    }

    @Test
    void resolvesRankTagWithPrefixFallbackCapitalizationAndTrailingSpace() {
        NametagDisplayConfig displayCfg = new NametagDisplayConfig(
                "{rank_tag} <white>{nick}</white>{suffix}", 0.25f, true, 0.5f, 64);
        NametagConfig hideDefault = new NametagConfig(
                true, NametagMode.DISPLAY, "{rank_tag} ", "{suffix}", "<color:#00E640>[{group}]</color>",
                NamedTextColor.WHITE, "white", true, displayCfg
        );
        NametagConfig showDefault = new NametagConfig(
                true, NametagMode.TEAM, "{rank_tag} ", "{suffix}", "<color:#00E640>[{group}]</color>",
                NamedTextColor.WHITE, "white", false, displayCfg
        );

        // Explicit LuckPerms prefix wins
        assertEquals("&c[Admin]", TextFormatter.resolveRankTag("&c[Admin]", "admin", hideDefault));

        // Empty prefix falls back to capitalized group
        assertEquals("<color:#00E640>[Admin]</color>", TextFormatter.resolveRankTag("", "admin", hideDefault));
        assertEquals("<color:#00E640>[VIP]</color>", TextFormatter.resolveRankTag("  ", "VIP", hideDefault));

        // Default group hidden vs shown
        assertEquals("", TextFormatter.resolveRankTag("", "default", hideDefault));
        assertEquals("<color:#00E640>[Default]</color>", TextFormatter.resolveRankTag("", "default", showDefault));

        // Exactly one trailing space when non-empty
        assertEquals("&c[Admin] ", TextFormatter.ensureTrailingSeparatorSpace("&c[Admin]"));
        assertEquals("&c[Admin] ", TextFormatter.ensureTrailingSeparatorSpace("&c[Admin] "));
        assertEquals("<color:#00E640>[Admin]</color> ",
                TextFormatter.ensureTrailingSeparatorSpace("<color:#00E640>[Admin]</color>"));
        assertEquals("<green>[Admin] </green>",
                TextFormatter.ensureTrailingSeparatorSpace("<green>[Admin] </green>"));
        assertEquals("", TextFormatter.ensureTrailingSeparatorSpace(""));
        assertEquals("", TextFormatter.ensureTrailingSeparatorSpace("&c   "));
    }

    @Test
    void stripsLegacyAndMiniMessageFormattingAndCleansDisplayLines() {
        assertEquals("Shadow", TextFormatter.stripAllFormatting("&#00E640&lShadow"));
        assertEquals("مرحبا Boss", TextFormatter.stripAllFormatting("<gradient:#fff:#0f0>مرحبا Boss</gradient>"));
        assertEquals("Tom & Jerry", TextFormatter.stripAllFormatting("&fTom & Jerry"));

        // Drops blank top line when 2-line display nametag has no rank
        assertEquals("<white>Shadow</white>",
                TextFormatter.normalizeDisplayLines("\n<white>Shadow</white>"));
        assertEquals("<white>Shadow</white>",
                TextFormatter.normalizeDisplayLines("  <color:#00E640></color>\n   <white>Shadow</white>  "));
        assertEquals("<color:#00E640>[Admin]</color>\n<white>Shadow</white>",
                TextFormatter.normalizeDisplayLines("<color:#00E640>[Admin]</color>\n<white>Shadow</white>"));
    }

    @Test
    void resolvesNickRealNameAndPlayerPlaceholdersRespectingReplaceToggle() {
        UUID uuid = UUID.randomUUID();
        World stubWorld = (World) Proxy.newProxyInstance(
                World.class.getClassLoader(),
                new Class<?>[]{World.class},
                (proxy, method, args) -> "getName".equals(method.getName()) ? "world" : null
        );
        Location loc = new Location(stubWorld, 10, 64, -5);
        Player stubPlayer = (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> uuid;
                    case "getLocation" -> loc;
                    case "getWorld" -> stubWorld;
                    case "getName" -> "Steve";
                    default -> null;
                }
        );

        NametagConfig twoLine = new NametagConfig(
                true, NametagMode.DISPLAY, "{rank_tag} ", "{suffix}", "<color:#00E640>[{group}]</color>",
                NamedTextColor.WHITE, "white", false,
                new NametagDisplayConfig("{rank_tag}\n<white>{nick}</white>{suffix}", 0.25f, true, 0.5f, 64)
        );
        PingColorConfig pingColors = new PingColorConfig(70, 150, "#55FF55", "#FFAA00", "#FF5555");
        NicknameConfig replaceOn = new NicknameConfig(
                true, true, true, "", 3, 20, true,
                Pattern.compile("^[\\p{L}\\p{N}_ ]+$"), "^[\\p{L}\\p{N}_ ]+$");
        NicknameConfig replaceOff = new NicknameConfig(
                true, false, true, "", 3, 20, true,
                Pattern.compile("^[\\p{L}\\p{N}_ ]+$"), "^[\\p{L}\\p{N}_ ]+$");

        TextFormatter.SharedContext ctxOn = new TextFormatter.SharedContext(
                "1", "20", "20.0", "<#55FF55>20.0</#55FF55>", "100", "2048",
                "2026-12-26", "06:00", SAMPLE_BRAND.staticBrandTag(), SAMPLE_BRAND.staticBrandTag(),
                SAMPLE_BRAND.subtitleTag(), SAMPLE_BRAND.divider(), SAMPLE_BRAND.ip(),
                pingColors, twoLine, replaceOn
        );
        assertEquals("Shadow | Shadow | Steve",
                formatter.resolvePlaceholders(stubPlayer, "{player} | {nick} | {real_name}", ctxOn, "Shadow"));
        assertEquals("<white>Shadow</white>",
                formatter.resolveNametagDisplay(stubPlayer, twoLine, ctxOn, "Shadow"));

        TextFormatter.SharedContext ctxOff = new TextFormatter.SharedContext(
                "1", "20", "20.0", "<#55FF55>20.0</#55FF55>", "100", "2048",
                "2026-12-26", "06:00", SAMPLE_BRAND.staticBrandTag(), SAMPLE_BRAND.staticBrandTag(),
                SAMPLE_BRAND.subtitleTag(), SAMPLE_BRAND.divider(), SAMPLE_BRAND.ip(),
                pingColors, twoLine, replaceOff
        );
        assertEquals("Steve | Shadow | Steve",
                formatter.resolvePlaceholders(stubPlayer, "{player} | {nick} | {real_name}", ctxOff, "Shadow"));
    }

    @Test
    void formatsChatWithClickToRealNameHoverAndIsolatedMessageColor() {
        ChatContext ctx = new ChatContext(
                "Steve",
                "Shadow",
                "Shadow",
                "<color:#00E640>[Admin]</color>",
                "",
                "",
                "admin",
                SAMPLE_BRAND.staticBrandTag(),
                SAMPLE_BRAND.staticBrandTag(),
                SAMPLE_BRAND.subtitleTag(),
                SAMPLE_BRAND.divider(),
                SAMPLE_BRAND.ip()
        );

        Component hover = formatter.formatMultilineComponent(
                "<bold>{nick}</bold>\n<gray>Real Name:</gray> <white>{real_name}</white>"
                        .replace("{nick}", "Shadow")
                        .replace("{real_name}", "Steve")
        );
        Component rendered = ChatListener.formatChatComponent(
                "{rank_tag}<white>{nick}</white><dark_gray> » </dark_gray><gray>{message}</gray>",
                ctx,
                Component.text("hello world"),
                ClickEvent.suggestCommand("/msg Steve "),
                HoverEvent.showText(hover)
        );

        String plain = PlainTextComponentSerializer.plainText().serialize(rendered);
        assertEquals("[Admin] Shadow » hello world", plain);

        Style nickStyle = findEffectiveStyleForText(rendered, "Shadow");
        assertNotNull(nickStyle);
        assertNotNull(nickStyle.clickEvent());
        assertEquals("/msg Steve ", ((ClickEvent.Payload.Text) nickStyle.clickEvent().payload()).value());
        assertNotNull(nickStyle.hoverEvent());
        assertEquals(NamedTextColor.WHITE, nickStyle.color());

        Style msgStyle = findEffectiveStyleForText(rendered, "hello world");
        assertNotNull(msgStyle);
        assertEquals(NamedTextColor.GRAY, msgStyle.color());
        assertNull(msgStyle.clickEvent());
        assertNull(msgStyle.hoverEvent());
    }

    private static Style findEffectiveStyleForText(Component current, String needle) {
        return findEffectiveStyleRecursive(current, Style.empty(), needle);
    }

    private static Style findEffectiveStyleRecursive(Component current, Style inherited, String needle) {
        Style effective = current.style().merge(inherited, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        if (current instanceof TextComponent tc && tc.content().contains(needle)) {
            return effective;
        }
        for (Component child : current.children()) {
            Style found = findEffectiveStyleRecursive(child, effective, needle);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static List<TextComponent> collectTextNodes(Component root) {
        List<TextComponent> out = new ArrayList<>();
        collectRecursive(root, out);
        return out;
    }

    private static void collectRecursive(Component current, List<TextComponent> out) {
        if (current instanceof TextComponent tc && !tc.content().isEmpty()) {
            out.add(tc);
        }
        for (Component child : current.children()) {
            collectRecursive(child, out);
        }
    }
}
