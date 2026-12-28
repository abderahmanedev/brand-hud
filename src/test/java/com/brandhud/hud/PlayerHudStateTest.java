package com.brandhud.hud;

import com.brandhud.config.ConfigManager.NametagMode;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerHudStateTest {

    @Test
    void invalidateAllResetsDeltaStringsButPreservesToggleDisplayUuidAndCachedNick() {
        UUID displayId = UUID.randomUUID();
        PlayerHudState state = new PlayerHudState();
        state.setHudDisabled(true);
        state.setLastTabHeader("H");
        state.setLastTabFooter("F");
        state.setLastTabPlayerName("P");
        state.setLastBoardTitle("T");
        state.setLastBoardLine(0, "L0");
        state.setLastLineCount(1);
        state.setForceNumberFormatRefresh(false);
        state.setLastTeamId("bh_9000_abcd1234");
        state.setLastNametagMode(NametagMode.DISPLAY);
        state.setLastNametagPrefix("[Admin] ");
        state.setLastNametagSuffix("");
        state.setLastNametagColor("white");
        state.setLastDisplayTextRaw("<white>Shadow</white>");
        state.setDisplayEntityUuid(displayId);
        state.setCachedNickname("Shadow");
        state.setCachedRealName("Steve");

        state.invalidateAll();

        assertTrue(state.isHudDisabled());
        assertNull(state.getLastTabHeader());
        assertNull(state.getLastTabFooter());
        assertNull(state.getLastTabPlayerName());
        assertNull(state.getLastBoardTitle());
        assertNull(state.getLastBoardLine(0));
        assertEquals(0, state.getLastLineCount());
        assertTrue(state.isForceNumberFormatRefresh());
        assertNull(state.getLastTeamId());
        assertNull(state.getLastNametagMode());
        assertNull(state.getLastNametagPrefix());
        assertNull(state.getLastNametagSuffix());
        assertNull(state.getLastNametagColor());
        assertNull(state.getLastDisplayTextRaw());
        assertEquals(displayId, state.getDisplayEntityUuid());
        assertEquals("Shadow", state.getCachedNickname());
        assertEquals("Steve", state.getCachedRealName());

        state.resetNametagCache();
        assertNull(state.getDisplayEntityUuid());
    }
}
