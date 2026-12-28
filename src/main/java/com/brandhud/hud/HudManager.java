package com.brandhud.hud;

import com.brandhud.config.ConfigManager;
import com.brandhud.config.ConfigManager.BrandConfig;
import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.ScoreboardConfig;
import com.brandhud.config.ConfigManager.TabConfig;
import com.brandhud.hook.HookManager;
import com.brandhud.nametag.NametagManager;
import com.brandhud.nick.NicknameManager;
import com.brandhud.text.BrandStyler;
import com.brandhud.text.TextFormatter;
import com.brandhud.text.TextFormatter.SharedContext;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-task, multi-rate delta-updating controller managing per-player Tab header/footer,
 * optional Tab player list formatting/sorting, and modern Paper sidebar scoreboards.
 */
public final class HudManager {

    private static final String OBJECTIVE_NAME = "brandhud";
    private static final String[] ENTRY_IDS = createEntryIds();

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final HookManager hookManager;
    private final TextFormatter formatter;
    private final NametagManager nametagManager;
    private final NicknameManager nicknameManager;
    private final Map<UUID, PlayerHudState> states = new ConcurrentHashMap<>();

    private BukkitTask updateTask;
    private long tickCount;
    private double animationPhase;
    private volatile String currentAnimatedBrand = "";

    public HudManager(
            JavaPlugin plugin,
            ConfigManager configManager,
            HookManager hookManager,
            TextFormatter formatter,
            NametagManager nametagManager,
            NicknameManager nicknameManager
    ) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.hookManager = Objects.requireNonNull(hookManager, "hookManager");
        this.formatter = Objects.requireNonNull(formatter, "formatter");
        this.nametagManager = Objects.requireNonNull(nametagManager, "nametagManager");
        this.nicknameManager = Objects.requireNonNull(nicknameManager, "nicknameManager");
    }

    private static String[] createEntryIds() {
        String[] ids = new String[PlayerHudState.MAX_LINES];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = "bh_" + i;
        }
        return ids;
    }

    public enum StateChange {
        ENABLED,
        DISABLED,
        ALREADY_ENABLED,
        ALREADY_DISABLED
    }

    /**
     * Starts the single repeating HUD task (only when active) and initializes online players.
     */
    public void start() {
        HudConfig config = configManager.getConfig();
        if (!config.isAnyActive()) {
            stopTask();
            if (config.isChatActive() && !Bukkit.getOnlinePlayers().isEmpty()) {
                populateCachedNicknamesForChat(config);
            }
            return;
        }
        this.currentAnimatedBrand = BrandStyler.buildBrandTag(config.brand(), animationPhase);
        scheduleSingleTask(config);

        if (!Bukkit.getOnlinePlayers().isEmpty()) {
            SharedContext shared = TextFormatter.captureSharedContext(config, currentAnimatedBrand);
            for (Player player : Bukkit.getOnlinePlayers()) {
                PlayerHudState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerHudState());
                state.invalidateAll();
                updatePlayer(player, state, config, shared, true);
            }
        }
    }

    /**
     * Reloads task cadence from current config, stops/starts task cleanly, and refreshes or clears players.
     */
    public void reload() {
        HudConfig config = configManager.getConfig();
        if (!config.isNametagActive()) {
            nametagManager.clearAll(states);
        }
        if (!config.isAnyActive()) {
            stopTask();
            clearAllVisuals();
            populateCachedNicknamesForChat(config);
            return;
        }
        scheduleSingleTask(config);
        refreshAllNow();
    }

    /**
     * Enables or disables BrandHUD globally (master toggle).
     */
    public StateChange setMasterEnabled(boolean enable) {
        return setMasterEnabled(enable, false);
    }

    /**
     * Enables or disables BrandHUD globally (master toggle).
     *
     * @param enable         desired state
     * @param includeModules when {@code true} and enabling, also ensures Tab & Scoreboard modules are enabled
     */
    public StateChange setMasterEnabled(boolean enable, boolean includeModules) {
        HudConfig current = configManager.getConfig();
        if (!enable) {
            if (!current.enabled()) {
                stopTask();
                return StateChange.ALREADY_DISABLED;
            }
            configManager.setModuleStatesAsync(false, null, null, null);
            stopTask();
            clearAllVisuals();
            return StateChange.DISABLED;
        }

        boolean alreadyAtTarget = includeModules
                ? (current.enabled() && current.tab().enabled() && current.scoreboard().enabled() && current.nametag().enabled())
                : (current.enabled() && current.isAnyActive());
        if (alreadyAtTarget) {
            if (!isTaskRunning()) {
                scheduleSingleTask(current);
            }
            return StateChange.ALREADY_ENABLED;
        }

        boolean reenableModules = includeModules
                || (!current.tab().enabled() && !current.scoreboard().enabled() && !current.nametag().enabled());
        HudConfig updated = reenableModules
                ? configManager.setModuleStatesAsync(true, true, true, true)
                : configManager.setModuleStatesAsync(true, null, null, null);

        if (updated.isAnyActive()) {
            if (!isTaskRunning()) {
                scheduleSingleTask(updated);
            }
            refreshAllNow();
        }
        return StateChange.ENABLED;
    }

    /**
     * Enables or disables the Tab module. Enabling while master is off automatically enables master.
     */
    public StateChange setTabEnabled(boolean enable) {
        HudConfig current = configManager.getConfig();
        if (!enable) {
            if (!current.tab().enabled()) {
                if (!current.isAnyActive()) {
                    stopTask();
                }
                return StateChange.ALREADY_DISABLED;
            }
            HudConfig updated = configManager.setModuleStatesAsync(null, false, null, null);
            for (Player player : Bukkit.getOnlinePlayers()) {
                clearTab(player, states.get(player.getUniqueId()));
            }
            if (!updated.isAnyActive()) {
                stopTask();
            }
            return StateChange.DISABLED;
        }

        if (current.isTabActive()) {
            if (!isTaskRunning()) {
                scheduleSingleTask(current);
            }
            return StateChange.ALREADY_ENABLED;
        }

        Boolean masterUpdate = current.enabled() ? null : Boolean.TRUE;
        HudConfig updated = configManager.setModuleStatesAsync(masterUpdate, true, null, null);
        if (!isTaskRunning()) {
            scheduleSingleTask(updated);
        }
        refreshAllNow();
        return StateChange.ENABLED;
    }

    /**
     * Enables or disables the Scoreboard module. Enabling while master is off automatically enables master.
     */
    public StateChange setScoreboardEnabled(boolean enable) {
        HudConfig current = configManager.getConfig();
        if (!enable) {
            if (!current.scoreboard().enabled()) {
                if (!current.isAnyActive()) {
                    stopTask();
                }
                return StateChange.ALREADY_DISABLED;
            }
            HudConfig updated = configManager.setModuleStatesAsync(null, null, false, null);
            for (Player player : Bukkit.getOnlinePlayers()) {
                clearScoreboard(player, states.get(player.getUniqueId()));
            }
            if (!updated.isAnyActive()) {
                stopTask();
            }
            return StateChange.DISABLED;
        }

        if (current.isScoreboardActive()) {
            if (!isTaskRunning()) {
                scheduleSingleTask(current);
            }
            return StateChange.ALREADY_ENABLED;
        }

        Boolean masterUpdate = current.enabled() ? null : Boolean.TRUE;
        HudConfig updated = configManager.setModuleStatesAsync(masterUpdate, null, true, null);
        if (!isTaskRunning()) {
            scheduleSingleTask(updated);
        }
        refreshAllNow();
        return StateChange.ENABLED;
    }

    /**
     * Enables or disables the Nametag module. Enabling while master is off automatically enables master.
     */
    public StateChange setNametagEnabled(boolean enable) {
        HudConfig current = configManager.getConfig();
        if (!enable) {
            if (!current.nametag().enabled()) {
                if (!current.isAnyActive()) {
                    stopTask();
                }
                return StateChange.ALREADY_DISABLED;
            }
            HudConfig updated = configManager.setModuleStatesAsync(null, null, null, false);
            nametagManager.clearAll(states);
            if (!updated.isAnyActive()) {
                stopTask();
            }
            return StateChange.DISABLED;
        }

        if (current.isNametagActive()) {
            if (!isTaskRunning()) {
                scheduleSingleTask(current);
            }
            return StateChange.ALREADY_ENABLED;
        }

        Boolean masterUpdate = current.enabled() ? null : Boolean.TRUE;
        HudConfig updated = configManager.setModuleStatesAsync(masterUpdate, null, null, true);
        if (!isTaskRunning()) {
            scheduleSingleTask(updated);
        }
        refreshAllNow();
        return StateChange.ENABLED;
    }

    /**
     * Invalidates all cached HUD state and pushes an immediate full delta refresh to all online players.
     */
    public void refreshAllNow() {
        HudConfig config = configManager.getConfig();
        if (!config.isAnyActive()) {
            stopTask();
            clearAllVisuals();
            return;
        }
        BrandConfig brand = config.brand();
        this.currentAnimatedBrand = brand.animation().enabled()
                ? BrandStyler.buildBrandTag(brand, animationPhase)
                : brand.staticBrandTag();

        for (PlayerHudState state : states.values()) {
            state.invalidateAll();
        }
        if (Bukkit.getOnlinePlayers().isEmpty()) {
            return;
        }
        SharedContext shared = TextFormatter.captureSharedContext(config, currentAnimatedBrand);
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerHudState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerHudState());
            updatePlayer(player, state, config, shared, true);
        }
    }

    public boolean isTaskRunning() {
        return updateTask != null && !updateTask.isCancelled();
    }

    public boolean isAnyActive() {
        return configManager.getConfig().isAnyActive();
    }

    public boolean isChatActive() {
        return configManager.getConfig().isChatActive();
    }

    public PlayerHudState getPlayerState(UUID uuid) {
        return uuid == null ? null : states.get(uuid);
    }

    public Map<UUID, PlayerHudState> getTrackedStatesView() {
        return java.util.Collections.unmodifiableMap(states);
    }

    public void purgeStrayNametagEntities() {
        nametagManager.purgeStrayDisplayEntities();
    }

    /**
     * Stops the repeating task, clears BrandHUD scoreboards/tab/nametag visuals from online players,
     * and clears all per-player UUID maps.
     */
    public void shutdown() {
        stopTask();
        nametagManager.clearAll(states);
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerHudState state = states.remove(player.getUniqueId());
            clearScoreboard(player, state);
            clearTab(player, state);
        }
        states.clear();
    }

    public void handleJoin(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerHudState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerHudState());
        HudConfig config = configManager.getConfig();
        resolveAndCacheNickname(player, state, config);

        if (!config.isAnyActive() || config.isWorldDisabled(player.getWorld().getName())) {
            nametagManager.removePlayer(player, state);
            clearScoreboard(player, state);
            clearTab(player, state);
            return;
        }
        state.invalidateAll();
        SharedContext shared = TextFormatter.captureSharedContext(
                config, resolveAnimatedBrand(config.brand()));
        updatePlayer(player, state, config, shared, true);
    }

    /**
     * Immediately refreshes one player's cached nickname, Tab, Scoreboard, and Nametag state.
     */
    public void refreshPlayer(Player player) {
        handleJoin(player);
    }

    public void handlePreWorldChange(Player player) {
        if (player == null) {
            return;
        }
        nametagManager.removeDisplayEntity(player, states.get(player.getUniqueId()));
    }

    public void handleWorldChangeDeferred(UUID playerUuid) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player != null && player.isOnline()) {
            handleWorldChange(player);
        }
    }

    public void handleDeath(Player player) {
        if (player == null) {
            return;
        }
        nametagManager.removeDisplayEntity(player, states.get(player.getUniqueId()));
    }

    public void handleRespawn(UUID playerUuid) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null || !player.isOnline()) {
            return;
        }
        HudConfig config = configManager.getConfig();
        if (!config.isNametagActive() || config.isWorldDisabled(player.getWorld().getName())) {
            return;
        }
        PlayerHudState state = states.computeIfAbsent(playerUuid, ignored -> new PlayerHudState());
        String activeNickname = resolveAndCacheNickname(player, state, config);
        SharedContext shared = TextFormatter.captureSharedContext(
                config, resolveAnimatedBrand(config.brand()));
        nametagManager.updatePlayer(player, state, config, shared, activeNickname);
    }

    public void handleSneak(Player player, boolean sneaking) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (!configManager.getConfig().isNametagActive()) {
            return;
        }
        nametagManager.updateSneakOpacity(player, states.get(player.getUniqueId()), sneaking);
    }

    public void handleGameModeChange(UUID playerUuid) {
        handleRespawn(playerUuid);
    }

    public void handleWorldChange(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        PlayerHudState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerHudState());
        HudConfig config = configManager.getConfig();
        resolveAndCacheNickname(player, state, config);

        if (!config.isAnyActive() || config.isWorldDisabled(player.getWorld().getName())) {
            nametagManager.removePlayer(player, state);
            clearScoreboard(player, state);
            clearTab(player, state);
            return;
        }
        state.invalidateAll();
        SharedContext shared = TextFormatter.captureSharedContext(
                config, resolveAnimatedBrand(config.brand()));
        updatePlayer(player, state, config, shared, true);
    }

    public void handleQuit(Player player) {
        if (player == null) {
            return;
        }
        PlayerHudState state = states.remove(player.getUniqueId());
        nametagManager.removePlayer(player, state);
        clearScoreboard(player, state);
    }

    /**
     * Toggles the sidebar scoreboard on or off for a player by {@link UUID}.
     *
     * @return {@code true} if enabled, {@code false} if disabled, or {@code null} if the player is offline
     */
    public Boolean togglePlayerSidebar(UUID playerUuid) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null || !player.isOnline()) {
            return null;
        }
        PlayerHudState state = states.computeIfAbsent(playerUuid, ignored -> new PlayerHudState());
        boolean newDisabled = !state.isHudDisabled();
        state.setHudDisabled(newDisabled);

        if (newDisabled) {
            clearScoreboard(player, state);
            return Boolean.FALSE;
        }

        HudConfig config = configManager.getConfig();
        state.resetBoardCache();
        if (config.isScoreboardActive() && !config.isWorldDisabled(player.getWorld().getName())) {
            SharedContext shared = TextFormatter.captureSharedContext(
                    config, resolveAnimatedBrand(config.brand()));
            String activeNickname = resolveAndCacheNickname(player, state, config);
            updateScoreboard(player, state, config, shared, true, activeNickname);
        }
        return Boolean.TRUE;
    }

    /**
     * Toggles the sidebar scoreboard on or off for a player.
     *
     * @return {@code true} if the scoreboard is now enabled for this player, {@code false} if disabled
     */
    public boolean toggleScoreboard(Player player) {
        Boolean result = togglePlayerSidebar(player.getUniqueId());
        return Boolean.TRUE.equals(result);
    }

    public int getTrackedPlayerCount() {
        return states.size();
    }

    public String getCurrentAnimatedBrand() {
        String cached = currentAnimatedBrand;
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        BrandConfig brand = configManager.getConfig().brand();
        return brand.animation().enabled()
                ? BrandStyler.buildBrandTag(brand, animationPhase)
                : brand.staticBrandTag();
    }

    private String resolveAnimatedBrand(BrandConfig brand) {
        if (!brand.animation().enabled()) {
            return brand.staticBrandTag();
        }
        String cached = currentAnimatedBrand;
        return (cached != null && !cached.isEmpty())
                ? cached
                : BrandStyler.buildBrandTag(brand, animationPhase);
    }

    private void scheduleSingleTask(HudConfig config) {
        stopTask();
        if (!config.isAnyActive()) {
            return;
        }
        boolean needsFastAnimation = config.brand().animation().enabled()
                && (config.isTabActive() || config.isScoreboardActive());
        int period = needsFastAnimation
                ? config.brand().animation().intervalTicks()
                : config.updateIntervalTicks();
        this.updateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::onTick, 1L, period);
    }

    private void clearAllVisuals() {
        nametagManager.clearAll(states);
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerHudState state = states.get(player.getUniqueId());
            clearScoreboard(player, state);
            clearTab(player, state);
        }
    }

    private void populateCachedNicknamesForChat(HudConfig config) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerHudState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerHudState());
            resolveAndCacheNickname(player, state, config);
        }
    }

    private String resolveAndCacheNickname(Player player, PlayerHudState state, HudConfig config) {
        String realName = player.getName();
        String resolvedNick = nicknameManager.resolveNickname(player, config);
        if (state != null) {
            if (!Objects.equals(realName, state.getCachedRealName())) {
                state.setCachedRealName(realName);
            }
            if (!Objects.equals(resolvedNick, state.getCachedNickname())) {
                state.setCachedNickname(resolvedNick);
            }
        }
        return resolvedNick;
    }

    private void stopTask() {
        if (updateTask != null) {
            updateTask.cancel();
            updateTask = null;
        }
    }

    private void onTick() {
        HudConfig config = configManager.getConfig();
        if (!config.isAnyActive()) {
            stopTask();
            if (config.isChatActive() && !Bukkit.getOnlinePlayers().isEmpty()) {
                populateCachedNicknamesForChat(config);
            }
            return;
        }
        BrandConfig brand = config.brand();
        boolean animEnabled = brand.animation().enabled();

        String animatedBrand;
        boolean refreshHeavy;

        if (animEnabled) {
            this.animationPhase = BrandStyler.advancePhase(this.animationPhase, brand.animation().step());
            animatedBrand = BrandStyler.buildBrandTag(brand, this.animationPhase);
            int divider = Math.max(1, Math.round(
                    (float) config.updateIntervalTicks() / brand.animation().intervalTicks()));
            refreshHeavy = (tickCount % divider == 0);
        } else {
            this.animationPhase = 0.0;
            animatedBrand = brand.staticBrandTag();
            refreshHeavy = true;
        }
        this.currentAnimatedBrand = animatedBrand;

        if (Bukkit.getOnlinePlayers().isEmpty()) {
            tickCount++;
            return;
        }

        SharedContext shared = TextFormatter.captureSharedContext(config, animatedBrand);
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerHudState state = states.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerHudState());
            updatePlayer(player, state, config, shared, refreshHeavy);
        }
        tickCount++;
    }

    private void updatePlayer(
            Player player,
            PlayerHudState state,
            HudConfig config,
            SharedContext shared,
            boolean refreshHeavy
    ) {
        if (!config.isAnyActive() || config.isWorldDisabled(player.getWorld().getName())) {
            resolveAndCacheNickname(player, state, config);
            nametagManager.removePlayer(player, state);
            clearScoreboard(player, state);
            clearTab(player, state);
            return;
        }

        String activeNickname = (refreshHeavy || state.getCachedNickname() == null)
                ? resolveAndCacheNickname(player, state, config)
                : state.getCachedNickname();

        // Scoreboard runs before nametag updates so new per-player scoreboards mirror all teams first
        if (state.isHudDisabled() || !config.isScoreboardActive()) {
            clearScoreboard(player, state);
        } else {
            updateScoreboard(player, state, config, shared, refreshHeavy, activeNickname);
        }

        updateTab(player, state, config, shared, refreshHeavy, activeNickname);

        if (config.isNametagActive()) {
            if (refreshHeavy
                    || state.getLastTeamId() == null
                    || state.getLastDisplayTextRaw() == null) {
                nametagManager.updatePlayer(player, state, config, shared, activeNickname);
            }
        } else if (state.getLastTeamId() != null || state.getDisplayEntityUuid() != null) {
            nametagManager.removePlayer(player, state);
        }
    }

    private void updateTab(
            Player player,
            PlayerHudState state,
            HudConfig config,
            SharedContext shared,
            boolean refreshHeavy,
            String activeNickname
    ) {
        TabConfig tab = config.tab();
        if (!config.isTabActive()) {
            clearTab(player, state);
            return;
        }

        boolean needFullTab = refreshHeavy
                || state.getLastTabHeader() == null
                || state.getLastTabFooter() == null;

        if (needFullTab || tab.headerAnimated() || tab.footerAnimated()) {
            String resolvedHeader = (needFullTab || tab.headerAnimated())
                    ? formatter.resolvePlaceholders(player, tab.joinedHeader(), shared, activeNickname)
                    : state.getLastTabHeader();
            String resolvedFooter = (needFullTab || tab.footerAnimated())
                    ? formatter.resolvePlaceholders(player, tab.joinedFooter(), shared, activeNickname)
                    : state.getLastTabFooter();

            if (!Objects.equals(resolvedHeader, state.getLastTabHeader())
                    || !Objects.equals(resolvedFooter, state.getLastTabFooter())) {
                Component headerComponent = formatter.formatMultilineComponent(resolvedHeader);
                Component footerComponent = formatter.formatMultilineComponent(resolvedFooter);
                player.sendPlayerListHeaderAndFooter(headerComponent, footerComponent);
                state.setLastTabHeader(resolvedHeader);
                state.setLastTabFooter(resolvedFooter);
                state.setTabCustomized(true);
            }
        }

        if (tab.formatPlayerNames()) {
            if (needFullTab || tab.playerNameAnimated() || state.getLastTabPlayerName() == null) {
                String resolvedName = TextFormatter.normalizePlayerListSpacing(
                        formatter.resolvePlaceholders(player, tab.playerNameFormat(), shared, activeNickname)
                );
                if (!Objects.equals(resolvedName, state.getLastTabPlayerName())) {
                    player.playerListName(formatter.formatComponent(resolvedName));
                    state.setLastTabPlayerName(resolvedName);
                    state.setTabCustomized(true);
                }
            }
        } else if (state.getLastTabPlayerName() != null) {
            player.playerListName(null);
            state.setLastTabPlayerName(null);
        }

        if (needFullTab) {
            if (tab.sortByWeight() && hookManager.isLuckPermsAvailable()) {
                int weight = hookManager.getGroupWeight(player.getUniqueId());
                if (weight != state.getLastTabOrder()) {
                    player.setPlayerListOrder(weight);
                    state.setLastTabOrder(weight);
                    state.setTabCustomized(true);
                }
            } else if (state.getLastTabOrder() != Integer.MIN_VALUE) {
                player.setPlayerListOrder(0);
                state.setLastTabOrder(Integer.MIN_VALUE);
            }
        }
    }

    private void updateScoreboard(
            Player player,
            PlayerHudState state,
            HudConfig config,
            SharedContext shared,
            boolean refreshHeavy,
            String activeNickname
    ) {
        ScoreboardManager manager = Bukkit.getScoreboardManager();
        if (manager == null) {
            return;
        }

        Scoreboard mainBoard = manager.getMainScoreboard();
        Scoreboard board = player.getScoreboard();
        Objective objective = (board == mainBoard) ? null : board.getObjective(OBJECTIVE_NAME);

        if (objective == null) {
            board = manager.getNewScoreboard();
            objective = board.registerNewObjective(OBJECTIVE_NAME, Criteria.DUMMY, Component.empty());
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
            player.setScoreboard(board);
            state.resetBoardCache();
            if (config.isNametagActive()) {
                nametagManager.mirrorAllTeamsTo(board);
            }
        }

        ScoreboardConfig sbConfig = config.scoreboard();
        NumberFormat numberFormat = sbConfig.hideNumbers() ? NumberFormat.blank() : null;
        boolean refreshNumbers = state.isForceNumberFormatRefresh();
        if (refreshNumbers) {
            objective.numberFormat(numberFormat);
            state.setForceNumberFormatRefresh(false);
        }

        var lines = sbConfig.lines();
        int lineCount = Math.min(PlayerHudState.MAX_LINES, lines.size());
        boolean needFullBoard = refreshHeavy || refreshNumbers || state.getLastLineCount() != lineCount;

        // Animated title (cycles frames and/or gradient shimmer smoothly)
        if (needFullBoard || sbConfig.titleAnimated() || state.getLastBoardTitle() == null) {
            var titleFrames = sbConfig.titleFrames();
            int frameIndex = Math.floorMod(tickCount, titleFrames.size());
            String rawTitle = titleFrames.get(frameIndex);
            String resolvedTitle = formatter.resolvePlaceholders(player, rawTitle, shared, activeNickname);
            if (!Objects.equals(resolvedTitle, state.getLastBoardTitle())) {
                objective.displayName(formatter.formatComponent(resolvedTitle));
                state.setLastBoardTitle(resolvedTitle);
            }
        }

        // Delta-updated lines (up to 15 fixed entry IDs bh_0 .. bh_14, scores 15 down to 1)
        for (int i = 0; i < lineCount; i++) {
            String previous = state.getLastBoardLine(i);
            if (!needFullBoard && !sbConfig.isLineAnimated(i) && previous != null) {
                continue;
            }
            String resolvedLine = formatter.resolvePlaceholders(player, lines.get(i), shared, activeNickname);
            if (!Objects.equals(resolvedLine, previous) || refreshNumbers) {
                Score score = objective.getScore(ENTRY_IDS[i]);
                score.setScore(PlayerHudState.MAX_LINES - i);
                score.numberFormat(numberFormat);
                if (!Objects.equals(resolvedLine, previous)) {
                    score.customName(formatter.formatComponent(resolvedLine));
                    state.setLastBoardLine(i, resolvedLine);
                }
            }
        }

        // Remove excess entries if line count shrank after /hud reload
        int previousCount = state.getLastLineCount();
        if (previousCount > lineCount) {
            for (int i = lineCount; i < previousCount; i++) {
                board.resetScores(ENTRY_IDS[i]);
                state.setLastBoardLine(i, null);
            }
        }
        state.setLastLineCount(lineCount);
    }

    private void clearScoreboard(Player player, PlayerHudState state) {
        ScoreboardManager manager = Bukkit.getScoreboardManager();
        if (manager != null && player.isOnline()) {
            Scoreboard mainBoard = manager.getMainScoreboard();
            Scoreboard current = player.getScoreboard();
            if (current != mainBoard) {
                Objective objective = current.getObjective(OBJECTIVE_NAME);
                if (objective != null) {
                    objective.unregister();
                    player.setScoreboard(mainBoard);
                }
            }
        }
        if (state != null) {
            state.resetBoardCache();
        }
    }

    private void clearTab(Player player, PlayerHudState state) {
        if (state == null || !state.isTabCustomized()) {
            return;
        }
        if (player.isOnline()) {
            if (state.getLastTabHeader() != null || state.getLastTabFooter() != null) {
                player.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
            }
            if (state.getLastTabPlayerName() != null) {
                player.playerListName(null);
            }
            if (state.getLastTabOrder() != Integer.MIN_VALUE) {
                player.setPlayerListOrder(0);
            }
        }
        state.resetTabCache();
    }
}
