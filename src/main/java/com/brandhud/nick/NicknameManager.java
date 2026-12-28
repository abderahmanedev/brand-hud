package com.brandhud.nick;

import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.NicknameConfig;
import com.brandhud.hook.HookManager;
import com.brandhud.hud.PlayerHudState;
import com.brandhud.text.TextFormatter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe built-in nickname store and priority resolver supporting both
 * built-in {@code /nick} entries (persisted asynchronously to {@code nicknames.yml})
 * and external nicknames via {@link Player#displayName()} or PlaceholderAPI.
 */
public final class NicknameManager {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN_SERIALIZER = PlainTextComponentSerializer.plainText();

    private final JavaPlugin plugin;
    private final HookManager hookManager;
    private final Path nicknamesFile;
    private final Object saveLock = new Object();
    private final Map<UUID, String> builtInNicks = new ConcurrentHashMap<>();

    public NicknameManager(JavaPlugin plugin, HookManager hookManager) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.hookManager = Objects.requireNonNull(hookManager, "hookManager");
        this.nicknamesFile = plugin.getDataFolder().toPath().resolve("nicknames.yml");
        reload();
    }

    /**
     * Reloads built-in nicknames from {@code plugins/BrandHUD/nicknames.yml}.
     */
    public void reload() {
        builtInNicks.clear();
        if (!Files.isRegularFile(nicknamesFile)) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(nicknamesFile.toFile());
        ConfigurationSection section = yaml.getConfigurationSection("nicknames");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                String nick = section.getString(key);
                if (nick != null && !nick.isBlank()) {
                    builtInNicks.put(uuid, nick);
                }
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Ignoring invalid UUID key in nicknames.yml: " + key);
            }
        }
    }

    /**
     * Sets a player's built-in nickname in memory immediately and saves {@code nicknames.yml} asynchronously.
     */
    public void setNicknameAsync(UUID uuid, String nickname) {
        Objects.requireNonNull(uuid, "uuid");
        if (nickname == null || nickname.isBlank()) {
            clearNicknameAsync(uuid);
            return;
        }
        builtInNicks.put(uuid, nickname);
        saveSnapshotAsync();
    }

    /**
     * Clears a player's built-in nickname in memory immediately and saves {@code nicknames.yml} asynchronously.
     */
    public void clearNicknameAsync(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        if (builtInNicks.remove(uuid) != null) {
            saveSnapshotAsync();
        }
    }

    public String getBuiltInNickname(UUID uuid) {
        return uuid == null ? null : builtInNicks.get(uuid);
    }

    public int getBuiltInNickCount() {
        return builtInNicks.size();
    }

    /**
     * Resolves a player's active nickname on the main thread in priority order:
     * built-in {@code /nick} -> external PAPI placeholder -> {@link Player#displayName()} -> real name.
     */
    public String resolveNickname(Player player, HudConfig config) {
        if (player == null) {
            return "";
        }
        String realName = player.getName();
        NicknameConfig nickCfg = config.nickname();
        if (!nickCfg.enabled()) {
            return realName;
        }

        String builtIn = builtInNicks.get(player.getUniqueId());
        if (builtIn != null && !builtIn.isBlank()) {
            return builtIn;
        }

        String extPlaceholder = nickCfg.externalPlaceholder();
        if (extPlaceholder != null && !extPlaceholder.isEmpty() && hookManager.isPlaceholderApiAvailable()) {
            String resolved = hookManager.applyPlaceholders(player, extPlaceholder);
            if (resolved != null && !resolved.isBlank() && !resolved.equals(extPlaceholder)) {
                String plain = TextFormatter.stripAllFormatting(resolved).trim();
                if (!plain.isEmpty() && !plain.equals(realName)) {
                    return resolved;
                }
            }
        }

        if (nickCfg.useExternalDisplayname()) {
            Component displayComp = player.displayName();
            String plainDisplay = PLAIN_SERIALIZER.serialize(displayComp);
            if (!plainDisplay.isBlank() && !plainDisplay.equals(realName)) {
                return MINI_MESSAGE.serialize(displayComp);
            }
        }

        return realName;
    }

    /**
     * Resolves a player's built-in nickname by UUID, falling back to {@code realName}.
     */
    public String resolveNickname(UUID uuid, String realName) {
        if (uuid == null) {
            return realName != null ? realName : "";
        }
        String builtIn = builtInNicks.get(uuid);
        return (builtIn != null && !builtIn.isBlank()) ? builtIn : (realName != null ? realName : "");
    }

    /**
     * Reverse-looks up the real username behind an active nickname (online states + stored nicknames).
     */
    public RealNameMatch findRealNameByNick(String query, Map<UUID, PlayerHudState> states) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String normalizedQuery = TextFormatter.stripAllFormatting(query).trim().toLowerCase(Locale.ROOT);
        if (normalizedQuery.isEmpty()) {
            return null;
        }

        RealNameMatch prefixMatch = null;

        // 1. Check online players first (covers both built-in and external nicknames)
        for (Player online : Bukkit.getOnlinePlayers()) {
            UUID uuid = online.getUniqueId();
            PlayerHudState state = states != null ? states.get(uuid) : null;
            String activeNick = (state != null && state.getCachedNickname() != null)
                    ? state.getCachedNickname()
                    : resolveNickname(uuid, online.getName());
            String plainNick = TextFormatter.stripAllFormatting(activeNick).trim().toLowerCase(Locale.ROOT);
            String plainReal = online.getName().toLowerCase(Locale.ROOT);

            if (plainNick.equals(normalizedQuery) || plainReal.equals(normalizedQuery)) {
                return new RealNameMatch(uuid, online.getName(), activeNick, true);
            }
            if (prefixMatch == null && (plainNick.startsWith(normalizedQuery) || plainReal.startsWith(normalizedQuery))) {
                prefixMatch = new RealNameMatch(uuid, online.getName(), activeNick, true);
            }
        }

        // 2. Check persisted offline built-in nicknames
        for (Map.Entry<UUID, String> entry : builtInNicks.entrySet()) {
            String rawNick = entry.getValue();
            String plainNick = TextFormatter.stripAllFormatting(rawNick).trim().toLowerCase(Locale.ROOT);
            OfflinePlayer offline = Bukkit.getOfflinePlayer(entry.getKey());
            String realName = offline.getName() != null ? offline.getName() : entry.getKey().toString();

            if (plainNick.equals(normalizedQuery)) {
                return new RealNameMatch(entry.getKey(), realName, rawNick, offline.isOnline());
            }
            if (prefixMatch == null && plainNick.startsWith(normalizedQuery)) {
                prefixMatch = new RealNameMatch(entry.getKey(), realName, rawNick, offline.isOnline());
            }
        }

        return prefixMatch;
    }

    /**
     * Validates a candidate nickname against length, space, and regex constraints on plain text.
     */
    public static ValidationResult validateNickname(
            String rawInput,
            boolean allowColorCodes,
            NicknameConfig cfg
    ) {
        if (rawInput == null) {
            return ValidationResult.invalidLength(cfg.minLength(), cfg.maxLength());
        }
        String sanitized = rawInput.replace("\r", "").replace("\n", "").trim();
        if (!allowColorCodes && containsFormattingAttempt(sanitized)) {
            return ValidationResult.invalidChars();
        }

        String plain = allowColorCodes
                ? TextFormatter.stripAllFormatting(sanitized).trim()
                : sanitized;

        if (!cfg.allowSpaces() && plain.indexOf(' ') != -1) {
            return ValidationResult.invalidChars();
        }

        int len = plain.length();
        if (len < cfg.minLength() || len > cfg.maxLength()) {
            return ValidationResult.invalidLength(cfg.minLength(), cfg.maxLength());
        }

        if (cfg.allowedPattern() != null && !cfg.allowedPattern().matcher(plain).matches()) {
            return ValidationResult.invalidChars();
        }

        String finalStored = allowColorCodes ? sanitized : plain;
        return ValidationResult.ok(finalStored, plain);
    }

    private static boolean containsFormattingAttempt(String s) {
        if (s.indexOf('<') != -1 || s.indexOf('\u00A7') != -1) {
            return true;
        }
        for (int i = 0; i < s.length() - 1; i++) {
            if (s.charAt(i) == '&') {
                char next = Character.toLowerCase(s.charAt(i + 1));
                if (next == '#' || next == 'x' || next == 'r'
                        || (next >= '0' && next <= '9')
                        || (next >= 'a' && next <= 'f')
                        || (next >= 'k' && next <= 'o')) {
                    return true;
                }
            }
        }
        return false;
    }

    private void saveSnapshotAsync() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, String> entry : builtInNicks.entrySet()) {
            yaml.set("nicknames." + entry.getKey(), entry.getValue());
        }
        byte[] bytes = yaml.saveToString().getBytes(StandardCharsets.UTF_8);

        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            synchronized (saveLock) {
                try {
                    Files.createDirectories(nicknamesFile.getParent());
                    Path tmpFile = nicknamesFile.resolveSibling("nicknames.yml.tmp");
                    Files.write(tmpFile, bytes);
                    try {
                        Files.move(tmpFile, nicknamesFile,
                                StandardCopyOption.REPLACE_EXISTING,
                                StandardCopyOption.ATOMIC_MOVE);
                    } catch (AtomicMoveNotSupportedException ignored) {
                        Files.move(tmpFile, nicknamesFile, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException ex) {
                    plugin.getLogger().warning("Failed to save nicknames.yml asynchronously: " + ex.getMessage());
                }
            }
        });
    }

    public record RealNameMatch(UUID uuid, String realName, String activeNick, boolean online) {}

    public enum ValidationStatus {
        VALID,
        INVALID_LENGTH,
        INVALID_CHARS
    }

    public record ValidationResult(
            ValidationStatus status,
            String storedNickname,
            String plainNickname,
            int minLength,
            int maxLength
    ) {
        static ValidationResult ok(String stored, String plain) {
            return new ValidationResult(ValidationStatus.VALID, stored, plain, 0, 0);
        }

        static ValidationResult invalidLength(int min, int max) {
            return new ValidationResult(ValidationStatus.INVALID_LENGTH, null, null, min, max);
        }

        static ValidationResult invalidChars() {
            return new ValidationResult(ValidationStatus.INVALID_CHARS, null, null, 0, 0);
        }
    }
}
