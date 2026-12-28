package com.brandhud.text;

import com.brandhud.config.ConfigManager.AnimationConfig;
import com.brandhud.config.ConfigManager.BrandConfig;
import com.brandhud.config.ConfigManager.PingColorConfig;
import com.brandhud.text.BrandStyler.BrandPreset;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrandStylerTest {

    @Test
    void convertsAsciiLettersToSmallCapsWhilePreservingTagsLegacyCodesAndArabic() {
        String input = "<gradient:#FFFFFF:#00E640>Safe Zone</gradient> &#38BDF8&lمرحبا 123 !";
        String styled = BrandStyler.toSmallCaps(input);
        assertEquals("<gradient:#FFFFFF:#00E640>ꜱᴀꜰᴇ ᴢᴏɴᴇ</gradient> &#38BDF8&lمرحبا 123 !", styled);
    }

    @Test
    void preservesBungeeHexSequencesAndHandlesLoneLessThan() {
        String input = "&x&F&F&0&0&A&AHello < 5 &aWorld";
        String styled = BrandStyler.toSmallCaps(input);
        assertEquals("&x&F&F&0&0&A&Aʜᴇʟʟᴏ < 5 &aᴡᴏʀʟᴅ", styled);
    }

    @Test
    void resolvesCustomColorsAndFallsBackToSafeZoneWhenInvalidOrTooShort() {
        assertEquals(List.of("#112233", "#AABBCC"),
                BrandStyler.resolveColors(BrandPreset.CUSTOM, List.of("#112233", " #aabbcc ")));
        assertEquals(BrandPreset.SAFEZONE.colors(),
                BrandStyler.resolveColors(BrandPreset.CUSTOM, List.of("#112233")));
        assertEquals(BrandPreset.SAFEZONE.colors(),
                BrandStyler.resolveColors(BrandPreset.CUSTOM, List.of("#GGGGGG", "#123456")));
    }

    @Test
    void buildsValidMiniMessageBrandWithDecorAndSubtitleAcrossPhases() {
        BrandConfig brand = BrandConfig.create(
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
                "<dark_gray>⎯"
        );

        MiniMessage mm = MiniMessage.miniMessage();
        PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();

        for (double phase : new double[]{-1.0, -0.45, 0.0, 0.6, 1.0}) {
            String tag = BrandStyler.buildBrandTag(brand, phase);
            Component parsed = mm.deserialize(tag);
            assertEquals("✦ ꜱᴀꜰᴇ ᴢᴏɴᴇ ✦", plain.serialize(parsed));
        }

        Component subParsed = mm.deserialize(brand.subtitleTag());
        assertEquals("ꜱᴜʀᴠɪᴠᴀʟ ꜱᴍᴘ", plain.serialize(subParsed));
    }

    @Test
    void formatsColoredPingAndTpsByThresholds() {
        PingColorConfig colors = new PingColorConfig(70, 150, "#55FF55", "#FFAA00", "#FF5555");
        assertEquals("<#55FF55>38ms</#55FF55>", BrandStyler.formatColoredPing(38, colors));
        assertEquals("<#55FF55>70ms</#55FF55>", BrandStyler.formatColoredPing(70, colors));
        assertEquals("<#FFAA00>115ms</#FFAA00>", BrandStyler.formatColoredPing(115, colors));
        assertEquals("<#FF5555>210ms</#FF5555>", BrandStyler.formatColoredPing(210, colors));

        assertEquals("<#55FF55>20.0</#55FF55>", BrandStyler.formatColoredTps(20.0, "20.0", colors));
        assertEquals("<#FFAA00>18.2</#FFAA00>", BrandStyler.formatColoredTps(18.2, "18.2", colors));
        assertEquals("<#FF5555>15.4</#FF5555>", BrandStyler.formatColoredTps(15.4, "15.4", colors));
    }

    @Test
    void advancesPhaseSmoothlyWithinBoundsAndParsesPresets() {
        double p = 0.95;
        p = BrandStyler.advancePhase(p, 0.12);
        assertTrue(p >= -1.0 && p <= 1.0);
        assertTrue(p < 0.0);

        assertEquals(BrandPreset.EMERALD, BrandPreset.parseOrNull("emerald"));
        assertEquals(BrandPreset.SUNSET, BrandPreset.parseOrNull("SUNSET"));
        assertNull(BrandPreset.parseOrNull("nonexistent"));
        assertEquals(BrandPreset.SAFEZONE, BrandPreset.fromString("nonexistent"));
    }
}
