package com.brandhud.listener;

import com.brandhud.hud.HudManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;
import java.util.UUID;

/**
 * Initializes player HUD/nickname caches on join, manages {@code TextDisplay} nametag passenger
 * lifecycle across death/respawn/world-change/teleport/sneak/gamemode, and purges state on quit.
 */
public final class HudPlayerListener implements Listener {

    private static final double TELEPORT_REMOUNT_DISTANCE_SQ = 32.0 * 32.0;

    private final JavaPlugin plugin;
    private final HudManager hudManager;

    public HudPlayerListener(JavaPlugin plugin, HudManager hudManager) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.hudManager = Objects.requireNonNull(hudManager, "hudManager");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!hudManager.isAnyActive() && !hudManager.isChatActive()) {
            return;
        }
        UUID uuid = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                hudManager.handleJoin(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        hudManager.handleDeath(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (!hudManager.isAnyActive()) {
            return;
        }
        UUID uuid = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> hudManager.handleRespawn(uuid));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        hudManager.handlePreWorldChange(event.getPlayer());
        UUID uuid = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> hudManager.handleWorldChangeDeferred(uuid));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) {
            return;
        }
        boolean crossWorld = !Objects.equals(from.getWorld(), to.getWorld());
        boolean longRange = !crossWorld && from.distanceSquared(to) > TELEPORT_REMOUNT_DISTANCE_SQ;
        if (!crossWorld && !longRange) {
            return;
        }
        hudManager.handlePreWorldChange(event.getPlayer());
        if (!hudManager.isAnyActive()) {
            return;
        }
        UUID uuid = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> hudManager.handleRespawn(uuid));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerToggleSneak(PlayerToggleSneakEvent event) {
        hudManager.handleSneak(event.getPlayer(), event.isSneaking());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerGameModeChange(PlayerGameModeChangeEvent event) {
        if (!hudManager.isAnyActive()) {
            return;
        }
        UUID uuid = event.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTask(plugin, () -> hudManager.handleGameModeChange(uuid));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        hudManager.handleQuit(event.getPlayer());
    }
}
