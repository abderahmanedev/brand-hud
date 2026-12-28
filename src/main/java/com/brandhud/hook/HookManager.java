package com.brandhud.hook;

import com.brandhud.config.ConfigManager.NametagConfig;
import com.brandhud.text.TextFormatter;
import me.clip.placeholderapi.PlaceholderAPI;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.Objects;
import java.util.UUID;

/**
 * Reflection-free soft-dependency bridge for PlaceholderAPI and LuckPerms.
 * External API types are isolated inside static bridge classes so missing
 * optional plugins never trigger {@link NoClassDefFoundError}.
 */
public final class HookManager {

    private PapiBridge papiBridge;
    private LuckPermsBridge luckPermsBridge;

    public HookManager() {
        detectHooks();
    }

    /**
     * Re-checks optional plugins (safe to call on startup or reload).
     */
    public void detectHooks() {
        PluginManager pm = Bukkit.getPluginManager();

        this.papiBridge = pm.isPluginEnabled("PlaceholderAPI") ? new PapiBridge() : null;

        if (pm.isPluginEnabled("LuckPerms")) {
            LuckPerms lp = resolveLuckPerms();
            this.luckPermsBridge = lp != null ? new LuckPermsBridge(lp) : null;
        } else {
            this.luckPermsBridge = null;
        }
    }

    private static LuckPerms resolveLuckPerms() {
        RegisteredServiceProvider<LuckPerms> provider =
                Bukkit.getServicesManager().getRegistration(LuckPerms.class);
        if (provider != null) {
            return provider.getProvider();
        }
        try {
            return LuckPermsProvider.get();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    public boolean isPlaceholderApiAvailable() {
        return papiBridge != null;
    }

    public boolean isLuckPermsAvailable() {
        return luckPermsBridge != null;
    }

    public String applyPlaceholders(Player player, String text) {
        if (papiBridge == null || text == null || text.indexOf('%') == -1) {
            return text;
        }
        return papiBridge.apply(player, text);
    }

    public String getPrefix(UUID uuid) {
        return luckPermsBridge == null ? "" : luckPermsBridge.getPrefix(uuid);
    }

    public String getSuffix(UUID uuid) {
        return luckPermsBridge == null ? "" : luckPermsBridge.getSuffix(uuid);
    }

    public String getPrimaryGroup(UUID uuid) {
        return luckPermsBridge == null ? "" : luckPermsBridge.getPrimaryGroup(uuid);
    }

    public int getGroupWeight(UUID uuid) {
        return luckPermsBridge == null ? 0 : luckPermsBridge.getGroupWeight(uuid);
    }

    /**
     * Resolves {@code {rank_tag}} using LuckPerms prefix first, or falling back to
     * {@link NametagConfig#fallbackRankFormat()} with capitalized group name.
     */
    public String getRankTag(UUID uuid, NametagConfig nametag) {
        if (luckPermsBridge == null || nametag == null) {
            return "";
        }
        return TextFormatter.resolveRankTag(getPrefix(uuid), getPrimaryGroup(uuid), nametag);
    }

    public void shutdown() {
        this.papiBridge = null;
        this.luckPermsBridge = null;
    }

    private static final class PapiBridge {
        String apply(Player player, String text) {
            return PlaceholderAPI.setPlaceholders(player, text);
        }
    }

    private static final class LuckPermsBridge {
        private final LuckPerms luckPerms;

        LuckPermsBridge(LuckPerms luckPerms) {
            this.luckPerms = luckPerms;
        }

        String getPrefix(UUID uuid) {
            User user = luckPerms.getUserManager().getUser(uuid);
            if (user == null) {
                return "";
            }
            CachedMetaData meta = user.getCachedData().getMetaData();
            return Objects.requireNonNullElse(meta.getPrefix(), "");
        }

        String getSuffix(UUID uuid) {
            User user = luckPerms.getUserManager().getUser(uuid);
            if (user == null) {
                return "";
            }
            CachedMetaData meta = user.getCachedData().getMetaData();
            return Objects.requireNonNullElse(meta.getSuffix(), "");
        }

        String getPrimaryGroup(UUID uuid) {
            User user = luckPerms.getUserManager().getUser(uuid);
            if (user == null) {
                return "";
            }
            String group = user.getCachedData().getMetaData().getPrimaryGroup();
            if (group == null || group.isEmpty()) {
                group = user.getPrimaryGroup();
            }
            return Objects.requireNonNullElse(group, "");
        }

        int getGroupWeight(UUID uuid) {
            String primaryGroup = getPrimaryGroup(uuid);
            if (primaryGroup.isEmpty()) {
                return 0;
            }
            Group group = luckPerms.getGroupManager().getGroup(primaryGroup);
            if (group == null) {
                return 0;
            }
            return group.getWeight().orElse(0);
        }
    }
}
