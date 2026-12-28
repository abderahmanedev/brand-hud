package com.brandhud.config;

import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.NametagMode;
import com.brandhud.text.BrandStyler.BrandPreset;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigManagerTest {

    @Test
    void parsesBundledDefaultConfigCleanly() throws IOException {
        YamlConfiguration yaml;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(in, "config.yml should be on test classpath");
            yaml = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }

        HudConfig cfg = ConfigManager.parse(yaml, Logger.getLogger("BrandHUDTest"));
        assertTrue(cfg.enabled());
        assertTrue(cfg.isTabActive());
        assertTrue(cfg.isScoreboardActive());
        assertTrue(cfg.isNametagActive());
        assertTrue(cfg.isAnyActive());
        assertEquals(20, cfg.updateIntervalTicks());
        assertEquals("SAFE ZONE", cfg.brand().name());
        assertEquals("SURVIVAL SMP", cfg.brand().subtitle());
        assertEquals("safezone.one-mc.com", cfg.brand().ip());
        assertEquals("✦ ", cfg.brand().decorLeft());
        assertEquals(" ✦", cfg.brand().decorRight());
        assertTrue(cfg.brand().smallCaps());
        assertTrue(cfg.brand().bold());
        assertEquals(BrandPreset.SAFEZONE, cfg.brand().preset());
        assertTrue(cfg.brand().animation().enabled());
        assertEquals(6, cfg.brand().animation().intervalTicks());
        assertEquals(0.12, cfg.brand().animation().step(), 1e-6);

        assertEquals(70, cfg.pingColors().goodMax());
        assertEquals(150, cfg.pingColors().mediumMax());
        assertEquals("#55FF55", cfg.pingColors().goodColor());
        assertEquals("#FFAA00", cfg.pingColors().mediumColor());
        assertEquals("#FF5555", cfg.pingColors().badColor());

        assertEquals("{prefix}&f{player}{suffix} &8• {ping_colored}", cfg.tab().playerNameFormat());
        assertTrue(cfg.tab().headerAnimated());
        assertTrue(cfg.scoreboard().titleAnimated());
        assertTrue(cfg.scoreboard().enabled());
        assertTrue(cfg.scoreboard().hideNumbers());
        assertFalse(cfg.scoreboard().lines().isEmpty());
        assertTrue(cfg.scoreboard().lines().size() <= 15);

        assertTrue(cfg.nametag().enabled());
        assertEquals(NametagMode.DISPLAY, cfg.nametag().mode());
        assertEquals("{rank_tag} ", cfg.nametag().prefixFormat());
        assertEquals("{suffix}", cfg.nametag().suffixFormat());
        assertEquals("<color:#00E640>[{group}]</color>", cfg.nametag().fallbackRankFormat());
        assertEquals(NamedTextColor.WHITE, cfg.nametag().nameColor());
        assertFalse(cfg.nametag().hideDefaultFallback());
        assertEquals("{rank_tag} <white>{nick}</white>{suffix}", cfg.nametag().display().format());
        assertEquals(0.25f, cfg.nametag().display().yOffset(), 1e-6f);
        assertTrue(cfg.nametag().display().shadow());
        assertEquals(0.5f, cfg.nametag().display().viewRange(), 1e-6f);
        assertEquals(64, cfg.nametag().display().backgroundAlpha());

        assertTrue(cfg.nickname().enabled());
        assertTrue(cfg.nickname().replacePlayerPlaceholder());
        assertTrue(cfg.nickname().useExternalDisplayname());
        assertEquals(3, cfg.nickname().minLength());
        assertEquals(20, cfg.nickname().maxLength());
        assertTrue(cfg.nickname().allowSpaces());

        assertTrue(cfg.isChatActive());
        assertTrue(cfg.chat().clickToMessage());
        assertTrue(cfg.chat().hoverEnabled());
        assertFalse(cfg.chat().hoverLines().isEmpty());
    }

    @Test
    void clampsInvalidValuesAndNormalizesWorldNames() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("update-interval-ticks", 1);
        yaml.set("disabled-worlds", List.of("World_Nether", "  spawn_arena  "));
        yaml.set("brand.preset", "UNKNOWN_PRESET");
        yaml.set("brand.animation.interval-ticks", 1);
        yaml.set("brand.animation.step", -5.0);
        yaml.set("ping-colors.good-max", 100);
        yaml.set("ping-colors.medium-max", 50);
        yaml.set("ping-colors.good-color", "invalid");
        yaml.set("scoreboard.lines", List.of(
                "1", "2", "3", "4", "5", "6", "7", "8",
                "9", "10", "11", "12", "13", "14", "15", "16", "17"
        ));

        HudConfig cfg = ConfigManager.parse(yaml, null);
        assertEquals(5, cfg.updateIntervalTicks());
        assertTrue(cfg.isWorldDisabled("world_nether"));
        assertTrue(cfg.isWorldDisabled("SPAWN_ARENA"));
        assertEquals(BrandPreset.SAFEZONE, cfg.brand().preset());
        assertEquals(4, cfg.brand().animation().intervalTicks());
        assertEquals(0.12, cfg.brand().animation().step(), 1e-6);
        assertEquals(100, cfg.pingColors().goodMax());
        assertEquals(100, cfg.pingColors().mediumMax());
        assertEquals("#55FF55", cfg.pingColors().goodColor());
        assertEquals(15, cfg.scoreboard().lines().size());
    }

    @Test
    void clampsAnimationIntervalUpperBoundAndCustomColorsFallback() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("brand.preset", "CUSTOM");
        yaml.set("brand.custom-colors", List.of("not-hex"));
        yaml.set("brand.animation.interval-ticks", 99);

        HudConfig cfg = ConfigManager.parse(yaml, null);
        assertEquals(BrandPreset.CUSTOM, cfg.brand().preset());
        assertEquals(BrandPreset.SAFEZONE.colors(), cfg.brand().effectiveColors());
        assertEquals(20, cfg.brand().animation().intervalTicks());
    }

    @Test
    void computesEffectiveMasterAndModuleStatesWithBackwardCompatibleDefaults() {
        // Missing top-level "enabled" key defaults to true
        YamlConfiguration legacyYaml = new YamlConfiguration();
        HudConfig legacyCfg = ConfigManager.parse(legacyYaml, null);
        assertTrue(legacyCfg.enabled());
        assertTrue(legacyCfg.isTabActive());
        assertTrue(legacyCfg.isScoreboardActive());
        assertTrue(legacyCfg.isAnyActive());
        assertNotNull(legacyCfg.messages().pluginEnabled());
        assertNotNull(legacyCfg.messages().pluginDisabled());
        assertNotNull(legacyCfg.messages().playerNotFound());

        // Master false disables both effective Tab & Scoreboard even when module flags are true
        YamlConfiguration masterOff = new YamlConfiguration();
        masterOff.set("enabled", false);
        masterOff.set("tab.enabled", true);
        masterOff.set("scoreboard.enabled", true);
        HudConfig offCfg = ConfigManager.parse(masterOff, null);
        assertFalse(offCfg.enabled());
        assertFalse(offCfg.isTabActive());
        assertFalse(offCfg.isScoreboardActive());
        assertFalse(offCfg.isAnyActive());

        // Master true with only Tab disabled keeps Scoreboard active
        YamlConfiguration tabOff = new YamlConfiguration();
        tabOff.set("enabled", true);
        tabOff.set("tab.enabled", false);
        tabOff.set("scoreboard.enabled", true);
        tabOff.set("nametag.enabled", false);
        tabOff.set("nametag.name-color", "invalid_color");
        HudConfig tabOffCfg = ConfigManager.parse(tabOff, null);
        assertFalse(tabOffCfg.isTabActive());
        assertTrue(tabOffCfg.isScoreboardActive());
        assertFalse(tabOffCfg.isNametagActive());
        assertTrue(tabOffCfg.isAnyActive());
        assertEquals(NamedTextColor.WHITE, tabOffCfg.nametag().nameColor());

        YamlConfiguration nametagOnly = new YamlConfiguration();
        nametagOnly.set("enabled", true);
        nametagOnly.set("tab.enabled", false);
        nametagOnly.set("scoreboard.enabled", false);
        nametagOnly.set("nametag.enabled", true);
        nametagOnly.set("nametag.mode", "TEAM");
        nametagOnly.set("nametag.name-color", "aqua");
        nametagOnly.set("chat.enabled", false);
        HudConfig nametagOnlyCfg = ConfigManager.parse(nametagOnly, null);
        assertTrue(nametagOnlyCfg.isNametagActive());
        assertTrue(nametagOnlyCfg.isAnyActive());
        assertFalse(nametagOnlyCfg.isChatActive());
        assertEquals(NametagMode.TEAM, nametagOnlyCfg.nametag().mode());
        assertEquals(NamedTextColor.AQUA, nametagOnlyCfg.nametag().nameColor());

        YamlConfiguration fallbackMode = new YamlConfiguration();
        fallbackMode.set("nametag.mode", "invalid_mode");
        fallbackMode.set("enabled", false);
        fallbackMode.set("chat.enabled", true);
        HudConfig fallbackCfg = ConfigManager.parse(fallbackMode, null);
        assertEquals(NametagMode.DISPLAY, fallbackCfg.nametag().mode());
        assertFalse(fallbackCfg.isChatActive());
    }
}
