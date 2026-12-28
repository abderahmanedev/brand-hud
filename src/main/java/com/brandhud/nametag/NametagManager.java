package com.brandhud.nametag;

import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.NametagConfig;
import com.brandhud.config.ConfigManager.NametagDisplayConfig;
import com.brandhud.config.ConfigManager.NametagMode;
import com.brandhud.hook.HookManager;
import com.brandhud.hud.PlayerHudState;
import com.brandhud.text.TextFormatter;
import com.brandhud.text.TextFormatter.SharedContext;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Manages above-head Rank + Nickname rendering across two modes:
 * <ul>
 *     <li>{@link NametagMode#DISPLAY}: weight-sorted {@code bh_*} teams with hidden vanilla nametags
 *         paired with a non-persistent self-hidden {@link TextDisplay} passenger showing full rank + nickname.</li>
 *     <li>{@link NametagMode#TEAM}: classic weight-sorted {@code bh_*} scoreboard teams synced across
 *         the main scoreboard and all per-player scoreboards.</li>
 * </ul>
 * Never stores Bukkit {@code Player}, {@code Entity}, {@code World}, or {@code Scoreboard} references.
 */
public final class NametagManager {

    public static final String TEAM_PREFIX = "bh_";
    public static final String DISPLAY_ENTITY_TAG = "brandhud_nametag";

    private static final byte NORMAL_TEXT_OPACITY = (byte) -1;
    private static final byte SNEAKING_TEXT_OPACITY = (byte) 110;

    private final JavaPlugin plugin;
    private final HookManager hookManager;
    private final TextFormatter formatter;

    public NametagManager(JavaPlugin plugin, HookManager hookManager, TextFormatter formatter) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.hookManager = Objects.requireNonNull(hookManager, "hookManager");
        this.formatter = Objects.requireNonNull(formatter, "formatter");
    }

    /**
     * Computes the deterministic weight-sorted team ID for a player UUID and LuckPerms weight.
     */
    public static String buildTeamId(UUID uuid, int weight) {
        int invertedWeight = Math.max(0, Math.min(9999, 9999 - weight));
        String compactUuid = uuid.toString().replace("-", "");
        String shortUuid8 = compactUuid.substring(0, 8);
        return String.format(Locale.ROOT, "bh_%04d_%s", invertedWeight, shortUuid8);
    }

    public void updatePlayer(Player player, PlayerHudState state, HudConfig config, SharedContext shared) {
        updatePlayer(player, state, config, shared, player != null ? player.getName() : null);
    }

    /**
     * Synchronizes a player's scoreboard team and (when in {@link NametagMode#DISPLAY})
     * their above-head {@link TextDisplay} passenger using strict delta checks.
     */
    public void updatePlayer(
            Player player,
            PlayerHudState state,
            HudConfig config,
            SharedContext shared,
            String activeNickname
    ) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (!config.isNametagActive() || config.isWorldDisabled(player.getWorld().getName())) {
            removePlayer(player, state);
            return;
        }

        NametagConfig nametag = config.nametag();
        NametagMode mode = nametag.mode();
        boolean displayMode = mode == NametagMode.DISPLAY;

        updatePlayerTeam(player, state, nametag, mode, shared, activeNickname);

        if (displayMode) {
            updateDisplayEntity(player, state, nametag, shared, activeNickname);
        } else {
            removeDisplayEntity(player, state);
        }
    }

    private void updatePlayerTeam(
            Player player,
            PlayerHudState state,
            NametagConfig nametag,
            NametagMode mode,
            SharedContext shared,
            String activeNickname
    ) {
        boolean displayMode = mode == NametagMode.DISPLAY;
        int weight = hookManager.getGroupWeight(player.getUniqueId());
        String teamId = buildTeamId(player.getUniqueId(), weight);
        String prefixRaw = displayMode ? "" : formatter.resolveNametagPrefix(player, nametag, shared, activeNickname);
        String suffixRaw = displayMode ? "" : formatter.resolveNametagSuffix(player, nametag, shared, activeNickname);
        NamedTextColor color = nametag.nameColor();
        String colorKey = nametag.nameColorName();

        if (state != null
                && mode == state.getLastNametagMode()
                && Objects.equals(teamId, state.getLastTeamId())
                && Objects.equals(prefixRaw, state.getLastNametagPrefix())
                && Objects.equals(suffixRaw, state.getLastNametagSuffix())
                && Objects.equals(colorKey, state.getLastNametagColor())) {
            return;
        }

        Component prefixComponent = prefixRaw.isEmpty() ? Component.empty() : formatter.formatComponent(prefixRaw);
        Component suffixComponent = suffixRaw.isEmpty() ? Component.empty() : formatter.formatComponent(suffixRaw);
        Team.OptionStatus visibility = displayMode ? Team.OptionStatus.NEVER : Team.OptionStatus.ALWAYS;
        String entryName = player.getName();
        String oldTeamId = state != null ? state.getLastTeamId() : null;

        Set<Scoreboard> boards = collectActiveScoreboards();
        if (oldTeamId != null && !oldTeamId.equals(teamId)) {
            unregisterTeamFromBoards(boards, oldTeamId);
        }

        for (Scoreboard board : boards) {
            applyTeamToBoard(board, teamId, entryName, prefixComponent, suffixComponent, color, visibility);
        }

        if (state != null) {
            state.setLastTeamId(teamId);
            state.setLastNametagMode(mode);
            state.setLastNametagPrefix(prefixRaw);
            state.setLastNametagSuffix(suffixRaw);
            state.setLastNametagColor(colorKey);
        }
    }

    private void updateDisplayEntity(
            Player player,
            PlayerHudState state,
            NametagConfig nametag,
            SharedContext shared,
            String activeNickname
    ) {
        if (player.isDead()
                || !player.isValid()
                || player.isInvisible()
                || player.getGameMode() == GameMode.SPECTATOR) {
            removeDisplayEntity(player, state);
            return;
        }

        String resolvedDisplayRaw = formatter.resolveNametagDisplay(player, nametag, shared, activeNickname);
        if (resolvedDisplayRaw.isEmpty()) {
            removeDisplayEntity(player, state);
            return;
        }

        TextDisplay display = resolveValidDisplay(player, state);
        boolean newlyCreated = false;
        if (display == null) {
            cleanupPassengerDisplayTags(player, null);
            display = spawnDisplayEntity(player, nametag.display());
            newlyCreated = true;
            if (state != null) {
                state.setDisplayEntityUuid(display.getUniqueId());
                state.setLastDisplayTextRaw(null);
            }
        } else {
            cleanupPassengerDisplayTags(player, display.getUniqueId());
            if (!player.getPassengers().contains(display)) {
                player.addPassenger(display);
            }
            player.hideEntity(plugin, display);
        }

        String previousText = state != null ? state.getLastDisplayTextRaw() : null;
        if (newlyCreated || previousText == null || !Objects.equals(resolvedDisplayRaw, previousText)) {
            if (!newlyCreated && previousText == null) {
                applyDisplayProperties(display, nametag.display(), player.isSneaking());
            }
            display.text(formatter.formatMultilineComponent(resolvedDisplayRaw));
            if (state != null) {
                state.setLastDisplayTextRaw(resolvedDisplayRaw);
            }
        }
    }

    private TextDisplay resolveValidDisplay(Player player, PlayerHudState state) {
        UUID displayUuid = state != null ? state.getDisplayEntityUuid() : null;
        if (displayUuid == null) {
            return null;
        }
        Entity entity = Bukkit.getEntity(displayUuid);
        if (!(entity instanceof TextDisplay display)
                || !display.isValid()
                || display.isDead()
                || !display.getWorld().equals(player.getWorld())) {
            if (entity != null) {
                player.removePassenger(entity);
                entity.remove();
            }
            state.setDisplayEntityUuid(null);
            state.setLastDisplayTextRaw(null);
            return null;
        }
        return display;
    }

    private TextDisplay spawnDisplayEntity(Player player, NametagDisplayConfig displayCfg) {
        TextDisplay display = player.getWorld().spawn(player.getLocation(), TextDisplay.class, spawned -> {
            spawned.setPersistent(false);
            spawned.addScoreboardTag(DISPLAY_ENTITY_TAG);
            spawned.setBillboard(Display.Billboard.CENTER);
            spawned.setDefaultBackground(false);
            spawned.setAlignment(TextDisplay.TextAlignment.CENTER);
            applyDisplayProperties(spawned, displayCfg, player.isSneaking());
        });
        player.hideEntity(plugin, display);
        player.addPassenger(display);
        return display;
    }

    private static void applyDisplayProperties(
            TextDisplay display,
            NametagDisplayConfig displayCfg,
            boolean sneaking
    ) {
        int alpha = Math.max(0, Math.min(255, displayCfg.backgroundAlpha()));
        display.setSeeThrough(false);
        display.setShadowed(displayCfg.shadow());
        display.setBackgroundColor(Color.fromARGB(alpha, 0, 0, 0));
        display.setViewRange(displayCfg.viewRange());
        display.setTextOpacity(sneaking ? SNEAKING_TEXT_OPACITY : NORMAL_TEXT_OPACITY);
        display.setTransformation(new Transformation(
                new Vector3f(0f, displayCfg.yOffset(), 0f),
                new AxisAngle4f(0f, 0f, 0f, 1f),
                new Vector3f(1f, 1f, 1f),
                new AxisAngle4f(0f, 0f, 0f, 1f)
        ));
    }

    /**
     * Adjusts an active {@link TextDisplay}'s opacity immediately when the player crouches or stands.
     */
    public void updateSneakOpacity(Player player, PlayerHudState state, boolean sneaking) {
        if (player == null || state == null) {
            return;
        }
        UUID displayUuid = state.getDisplayEntityUuid();
        if (displayUuid == null) {
            return;
        }
        Entity entity = Bukkit.getEntity(displayUuid);
        if (entity instanceof TextDisplay display && display.isValid() && !display.isDead()) {
            display.setTextOpacity(sneaking ? SNEAKING_TEXT_OPACITY : NORMAL_TEXT_OPACITY);
            display.setSeeThrough(false);
        }
    }

    /**
     * Removes any active {@link TextDisplay} owned by the player cleanly from world and passenger list.
     */
    public void removeDisplayEntity(Player player, PlayerHudState state) {
        UUID displayUuid = state != null ? state.getDisplayEntityUuid() : null;
        if (displayUuid != null) {
            Entity entity = Bukkit.getEntity(displayUuid);
            if (entity != null) {
                if (player != null) {
                    player.removePassenger(entity);
                }
                entity.remove();
            }
            state.setDisplayEntityUuid(null);
            state.setLastDisplayTextRaw(null);
        }
        if (player != null) {
            cleanupPassengerDisplayTags(player, null);
        }
    }

    private static void cleanupPassengerDisplayTags(Player player, UUID keepUuid) {
        List<Entity> passengers = player.getPassengers();
        if (passengers.isEmpty()) {
            return;
        }
        for (Entity passenger : new ArrayList<>(passengers)) {
            if (!passenger.getUniqueId().equals(keepUuid)
                    && passenger.getScoreboardTags().contains(DISPLAY_ENTITY_TAG)) {
                player.removePassenger(passenger);
                passenger.remove();
            }
        }
    }

    /**
     * Mirrors every active {@code bh_*} nametag team from the main scoreboard onto a newly created
     * per-player {@link Scoreboard} so the player immediately sees consistent teams and visibility rules.
     */
    public void mirrorAllTeamsTo(Scoreboard targetBoard) {
        ScoreboardManager manager = Bukkit.getScoreboardManager();
        if (manager == null || targetBoard == null) {
            return;
        }
        Scoreboard mainBoard = manager.getMainScoreboard();
        if (targetBoard == mainBoard) {
            return;
        }

        for (Team source : mainBoard.getTeams()) {
            String name = source.getName();
            if (!name.startsWith(TEAM_PREFIX)) {
                continue;
            }
            Team target = targetBoard.getTeam(name);
            if (target == null) {
                target = targetBoard.registerNewTeam(name);
            }
            target.prefix(source.prefix());
            target.suffix(source.suffix());
            NamedTextColor color = (source.hasColor() && source.color() instanceof NamedTextColor named)
                    ? named
                    : NamedTextColor.WHITE;
            target.color(color);
            Team.OptionStatus visibility = source.getOption(Team.Option.NAME_TAG_VISIBILITY);
            target.setOption(Team.Option.NAME_TAG_VISIBILITY, visibility);
            for (String entry : source.getEntries()) {
                if (!target.hasEntry(entry)) {
                    target.addEntry(entry);
                }
            }
        }
    }

    /**
     * Removes a player's {@link TextDisplay} passenger and {@code bh_*} nametag team across all scoreboards.
     */
    public void removePlayer(Player player, PlayerHudState state) {
        removeDisplayEntity(player, state);
        if (player == null) {
            if (state != null) {
                state.resetNametagCache();
            }
            return;
        }
        String entryName = player.getName();
        String cachedTeamId = state != null ? state.getLastTeamId() : null;
        Set<Scoreboard> boards = collectActiveScoreboards();

        for (Scoreboard board : boards) {
            if (cachedTeamId != null) {
                Team cached = board.getTeam(cachedTeamId);
                if (cached != null) {
                    cached.unregister();
                }
            }
            List<Team> stale = null;
            for (Team team : board.getTeams()) {
                if (team.getName().startsWith(TEAM_PREFIX) && team.hasEntry(entryName)) {
                    if (stale == null) {
                        stale = new ArrayList<>(2);
                    }
                    stale.add(team);
                }
            }
            if (stale != null) {
                for (Team team : stale) {
                    team.unregister();
                }
            }
        }

        if (state != null) {
            state.resetNametagCache();
        }
    }

    /**
     * Unregisters all {@code bh_*} nametag teams from every active scoreboard and the main scoreboard.
     */
    public void clearAllTeams() {
        for (Scoreboard board : collectActiveScoreboards()) {
            List<Team> toRemove = new ArrayList<>();
            for (Team team : board.getTeams()) {
                if (team.getName().startsWith(TEAM_PREFIX)) {
                    toRemove.add(team);
                }
            }
            for (Team team : toRemove) {
                team.unregister();
            }
        }
    }

    /**
     * Cleanly tears down all {@link TextDisplay} nametags and all {@code bh_*} teams.
     */
    public void clearAll(Map<UUID, PlayerHudState> states) {
        for (Player online : Bukkit.getOnlinePlayers()) {
            PlayerHudState state = states != null ? states.get(online.getUniqueId()) : null;
            removeDisplayEntity(online, state);
        }
        purgeStrayDisplayEntities();
        clearAllTeams();
        if (states != null) {
            for (PlayerHudState state : states.values()) {
                state.resetNametagCache();
            }
        }
    }

    /**
     * Defensive startup/shutdown sweep removing any stray {@link TextDisplay} tagged {@link #DISPLAY_ENTITY_TAG}.
     */
    public void purgeStrayDisplayEntities() {
        for (World world : Bukkit.getWorlds()) {
            for (TextDisplay display : world.getEntitiesByClass(TextDisplay.class)) {
                if (display.getScoreboardTags().contains(DISPLAY_ENTITY_TAG)) {
                    Entity vehicle = display.getVehicle();
                    if (vehicle != null) {
                        vehicle.removePassenger(display);
                    }
                    display.remove();
                }
            }
        }
    }

    private static void applyTeamToBoard(
            Scoreboard board,
            String teamId,
            String entryName,
            Component prefix,
            Component suffix,
            NamedTextColor color,
            Team.OptionStatus visibility
    ) {
        List<Team> staleTeams = null;
        for (Team existing : board.getTeams()) {
            String name = existing.getName();
            if (name.startsWith(TEAM_PREFIX) && !name.equals(teamId) && existing.hasEntry(entryName)) {
                if (staleTeams == null) {
                    staleTeams = new ArrayList<>(2);
                }
                staleTeams.add(existing);
            }
        }
        if (staleTeams != null) {
            for (Team stale : staleTeams) {
                stale.unregister();
            }
        }

        Team team = board.getTeam(teamId);
        if (team == null) {
            team = board.registerNewTeam(teamId);
        }
        team.prefix(prefix);
        team.suffix(suffix);
        team.color(color != null ? color : NamedTextColor.WHITE);
        team.setOption(Team.Option.NAME_TAG_VISIBILITY, visibility);
        if (!team.hasEntry(entryName)) {
            team.addEntry(entryName);
        }
    }

    private static void unregisterTeamFromBoards(Set<Scoreboard> boards, String teamId) {
        for (Scoreboard board : boards) {
            Team team = board.getTeam(teamId);
            if (team != null) {
                team.unregister();
            }
        }
    }

    private static Set<Scoreboard> collectActiveScoreboards() {
        Set<Scoreboard> boards = Collections.newSetFromMap(new IdentityHashMap<>());
        ScoreboardManager manager = Bukkit.getScoreboardManager();
        if (manager != null) {
            boards.add(manager.getMainScoreboard());
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            Scoreboard board = online.getScoreboard();
            if (board != null) {
                boards.add(board);
            }
        }
        return boards;
    }
}
