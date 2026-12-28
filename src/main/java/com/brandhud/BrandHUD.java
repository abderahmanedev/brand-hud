package com.brandhud;

import com.brandhud.chat.ChatListener;
import com.brandhud.command.HudCommand;
import com.brandhud.command.NickCommand;
import com.brandhud.command.RealNameCommand;
import com.brandhud.config.ConfigManager;
import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.hook.HookManager;
import com.brandhud.hud.HudManager;
import com.brandhud.listener.HudPlayerListener;
import com.brandhud.nametag.NametagManager;
import com.brandhud.nick.NicknameManager;
import com.brandhud.text.TextFormatter;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Main entrypoint for BrandHUD.
 */
public final class BrandHUD extends JavaPlugin {

    private ConfigManager configManager;
    private HookManager hookManager;
    private HudManager hudManager;

    @Override
    public void onEnable() {
        this.configManager = new ConfigManager(this);
        this.hookManager = new HookManager();
        TextFormatter textFormatter = new TextFormatter(hookManager);
        NicknameManager nicknameManager = new NicknameManager(this, hookManager);
        NametagManager nametagManager = new NametagManager(this, hookManager, textFormatter);
        this.hudManager = new HudManager(
                this,
                configManager,
                hookManager,
                textFormatter,
                nametagManager,
                nicknameManager
        );

        PluginManager pluginManager = getServer().getPluginManager();
        pluginManager.registerEvents(new HudPlayerListener(this, hudManager), this);
        pluginManager.registerEvents(
                new ChatListener(configManager, hookManager, hudManager, nicknameManager, textFormatter),
                this
        );

        NickCommand nickExecutor = new NickCommand(configManager, nicknameManager, hudManager, textFormatter);
        PluginCommand nickCmd = getCommand("nick");
        if (nickCmd != null) {
            nickCmd.setExecutor(nickExecutor);
            nickCmd.setTabCompleter(nickExecutor);
        } else {
            getLogger().severe("Command 'nick' missing from plugin.yml!");
        }

        PluginCommand realNameCmd = getCommand("realname");
        if (realNameCmd != null) {
            RealNameCommand realNameExecutor = new RealNameCommand(
                    configManager, nicknameManager, hudManager, textFormatter);
            realNameCmd.setExecutor(realNameExecutor);
            realNameCmd.setTabCompleter(realNameExecutor);
        } else {
            getLogger().severe("Command 'realname' missing from plugin.yml!");
        }

        PluginCommand hudCmd = getCommand("hud");
        if (hudCmd != null) {
            HudCommand executor = new HudCommand(
                    configManager, hookManager, textFormatter, hudManager, nicknameManager, nickExecutor);
            hudCmd.setExecutor(executor);
            hudCmd.setTabCompleter(executor);
        } else {
            getLogger().severe("Command 'hud' missing from plugin.yml!");
        }

        hudManager.purgeStrayNametagEntities();
        hudManager.start();

        HudConfig cfg = configManager.getConfig();
        getLogger().info("BrandHUD enabled | Master: " + (cfg.enabled() ? "ON" : "OFF")
                + " | Tab: " + (cfg.isTabActive() ? "ON" : "OFF")
                + " | Scoreboard: " + (cfg.isScoreboardActive() ? "ON" : "OFF")
                + " | Nametag: " + (cfg.isNametagActive() ? cfg.nametag().mode().name() : "OFF")
                + " | Chat: " + (cfg.isChatActive() ? "ON" : "OFF")
                + " | Nicknames: " + (cfg.nickname().enabled() ? nicknameManager.getBuiltInNickCount() + " stored" : "OFF")
                + " | Brand: " + cfg.brand().name()
                + " | IP: " + cfg.brand().ip()
                + " | Preset: " + cfg.brand().preset().name()
                + " | Animation: " + (cfg.brand().animation().enabled()
                ? cfg.brand().animation().intervalTicks() + "t" : "off")
                + " | Line Interval: " + cfg.updateIntervalTicks() + "t"
                + " | PlaceholderAPI: " + hookManager.isPlaceholderApiAvailable()
                + " | LuckPerms: " + hookManager.isLuckPermsAvailable());
    }

    @Override
    public void onDisable() {
        if (hudManager != null) {
            hudManager.shutdown();
            hudManager = null;
        }
        if (hookManager != null) {
            hookManager.shutdown();
            hookManager = null;
        }
        configManager = null;
    }
}
