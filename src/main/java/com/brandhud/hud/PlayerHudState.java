package com.brandhud.hud;

import com.brandhud.config.ConfigManager.NametagMode;

import java.util.Arrays;
import java.util.UUID;

/**
 * Lightweight per-player delta cache keyed by UUID in {@link HudManager}.
 * Never holds references to Bukkit {@code Player}, {@code World}, or {@code Entity} instances.
 */
public final class PlayerHudState {

    public static final int MAX_LINES = 15;

    private boolean hudDisabled;
    private String lastTabHeader;
    private String lastTabFooter;
    private String lastTabPlayerName;
    private int lastTabOrder = Integer.MIN_VALUE;
    private boolean tabCustomized;

    private String lastBoardTitle;
    private final String[] lastBoardLines = new String[MAX_LINES];
    private int lastLineCount;
    private boolean forceNumberFormatRefresh = true;

    private String lastTeamId;
    private String lastNametagPrefix;
    private String lastNametagSuffix;
    private String lastNametagColor;
    private NametagMode lastNametagMode;
    private String lastDisplayTextRaw;
    private UUID displayEntityUuid;

    private volatile String cachedNickname;
    private volatile String cachedRealName;

    public boolean isHudDisabled() {
        return hudDisabled;
    }

    public void setHudDisabled(boolean hudDisabled) {
        this.hudDisabled = hudDisabled;
    }

    public String getLastTabHeader() {
        return lastTabHeader;
    }

    public void setLastTabHeader(String lastTabHeader) {
        this.lastTabHeader = lastTabHeader;
    }

    public String getLastTabFooter() {
        return lastTabFooter;
    }

    public void setLastTabFooter(String lastTabFooter) {
        this.lastTabFooter = lastTabFooter;
    }

    public String getLastTabPlayerName() {
        return lastTabPlayerName;
    }

    public void setLastTabPlayerName(String lastTabPlayerName) {
        this.lastTabPlayerName = lastTabPlayerName;
    }

    public int getLastTabOrder() {
        return lastTabOrder;
    }

    public void setLastTabOrder(int lastTabOrder) {
        this.lastTabOrder = lastTabOrder;
    }

    public boolean isTabCustomized() {
        return tabCustomized;
    }

    public void setTabCustomized(boolean tabCustomized) {
        this.tabCustomized = tabCustomized;
    }

    public String getLastBoardTitle() {
        return lastBoardTitle;
    }

    public void setLastBoardTitle(String lastBoardTitle) {
        this.lastBoardTitle = lastBoardTitle;
    }

    public String getLastBoardLine(int index) {
        return lastBoardLines[index];
    }

    public void setLastBoardLine(int index, String value) {
        lastBoardLines[index] = value;
    }

    public int getLastLineCount() {
        return lastLineCount;
    }

    public void setLastLineCount(int lastLineCount) {
        this.lastLineCount = lastLineCount;
    }

    public boolean isForceNumberFormatRefresh() {
        return forceNumberFormatRefresh;
    }

    public void setForceNumberFormatRefresh(boolean forceNumberFormatRefresh) {
        this.forceNumberFormatRefresh = forceNumberFormatRefresh;
    }

    public String getLastTeamId() {
        return lastTeamId;
    }

    public void setLastTeamId(String lastTeamId) {
        this.lastTeamId = lastTeamId;
    }

    public String getLastNametagPrefix() {
        return lastNametagPrefix;
    }

    public void setLastNametagPrefix(String lastNametagPrefix) {
        this.lastNametagPrefix = lastNametagPrefix;
    }

    public String getLastNametagSuffix() {
        return lastNametagSuffix;
    }

    public void setLastNametagSuffix(String lastNametagSuffix) {
        this.lastNametagSuffix = lastNametagSuffix;
    }

    public String getLastNametagColor() {
        return lastNametagColor;
    }

    public void setLastNametagColor(String lastNametagColor) {
        this.lastNametagColor = lastNametagColor;
    }

    public NametagMode getLastNametagMode() {
        return lastNametagMode;
    }

    public void setLastNametagMode(NametagMode lastNametagMode) {
        this.lastNametagMode = lastNametagMode;
    }

    public String getLastDisplayTextRaw() {
        return lastDisplayTextRaw;
    }

    public void setLastDisplayTextRaw(String lastDisplayTextRaw) {
        this.lastDisplayTextRaw = lastDisplayTextRaw;
    }

    public UUID getDisplayEntityUuid() {
        return displayEntityUuid;
    }

    public void setDisplayEntityUuid(UUID displayEntityUuid) {
        this.displayEntityUuid = displayEntityUuid;
    }

    public String getCachedNickname() {
        return cachedNickname;
    }

    public void setCachedNickname(String cachedNickname) {
        this.cachedNickname = cachedNickname;
    }

    public String getCachedRealName() {
        return cachedRealName;
    }

    public void setCachedRealName(String cachedRealName) {
        this.cachedRealName = cachedRealName;
    }

    /**
     * Clears cached Tab header/footer/name state without resetting scoreboard toggle state.
     */
    public void resetTabCache() {
        this.lastTabHeader = null;
        this.lastTabFooter = null;
        this.lastTabPlayerName = null;
        this.lastTabOrder = Integer.MIN_VALUE;
        this.tabCustomized = false;
    }

    /**
     * Clears cached Scoreboard title and lines so the next update re-renders everything.
     */
    public void resetBoardCache() {
        this.lastBoardTitle = null;
        Arrays.fill(this.lastBoardLines, null);
        this.lastLineCount = 0;
        this.forceNumberFormatRefresh = true;
    }

    /**
     * Clears cached Nametag team and display text state (including tracked display UUID).
     */
    public void resetNametagCache() {
        resetNametagDeltaFields();
        this.displayEntityUuid = null;
    }

    /**
     * Clears nametag delta comparison fields while preserving {@link #displayEntityUuid}
     * so live {@code TextDisplay} passengers can be updated in-place across reloads.
     */
    public void resetNametagDeltaFields() {
        this.lastTeamId = null;
        this.lastNametagPrefix = null;
        this.lastNametagSuffix = null;
        this.lastNametagColor = null;
        this.lastNametagMode = null;
        this.lastDisplayTextRaw = null;
    }

    /**
     * Invalidates Tab, Scoreboard, and Nametag delta caches (preserving {@link #hudDisabled}
     * and {@link #displayEntityUuid}), forcing a full delta refresh on the next pass.
     */
    public void invalidateAll() {
        resetTabCache();
        resetBoardCache();
        resetNametagDeltaFields();
    }
}
