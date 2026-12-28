package com.brandhud.chat;

import com.brandhud.config.ConfigManager;
import com.brandhud.config.ConfigManager.ChatConfig;
import com.brandhud.config.ConfigManager.HudConfig;
import com.brandhud.config.ConfigManager.NicknameConfig;
import com.brandhud.hook.HookManager;
import com.brandhud.hud.HudManager;
import com.brandhud.hud.PlayerHudState;
import com.brandhud.nick.NicknameManager;
import com.brandhud.text.TextFormatter;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.StyleBuilderApplicable;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Modern Paper {@link AsyncChatEvent} formatter rendering rank tags, active nicknames,
 * hover info cards (with real account username), and click-to-message using {@code real_name}.
 */
public final class ChatListener implements Listener {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final String MESSAGE_TOKEN = "{message}";

    private final ConfigManager configManager;
    private final HookManager hookManager;
    private final HudManager hudManager;
    private final NicknameManager nicknameManager;
    private final TextFormatter formatter;

    public ChatListener(
            ConfigManager configManager,
            HookManager hookManager,
            HudManager hudManager,
            NicknameManager nicknameManager,
            TextFormatter formatter
    ) {
        this.configManager = Objects.requireNonNull(configManager, "configManager");
        this.hookManager = Objects.requireNonNull(hookManager, "hookManager");
        this.hudManager = Objects.requireNonNull(hudManager, "hudManager");
        this.nicknameManager = Objects.requireNonNull(nicknameManager, "nicknameManager");
        this.formatter = Objects.requireNonNull(formatter, "formatter");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        HudConfig config = configManager.getConfig();
        if (!config.isChatActive()) {
            return;
        }

        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        String realName = player.getName();

        PlayerHudState state = hudManager.getPlayerState(uuid);
        String cachedNick = (state != null && state.getCachedNickname() != null)
                ? state.getCachedNickname()
                : nicknameManager.resolveNickname(uuid, realName);

        NicknameConfig nickCfg = config.nickname();
        boolean nickEnabled = nickCfg.enabled();
        String effectiveNick = (nickEnabled && cachedNick != null && !cachedNick.isEmpty())
                ? cachedNick
                : realName;
        String playerToken = (nickEnabled && nickCfg.replacePlayerPlaceholder())
                ? effectiveNick
                : realName;

        // LuckPerms UserManager + MetaData cache and immutable Config records are safe on async chat threads
        String rawPrefix = hookManager.getPrefix(uuid);
        String suffix = hookManager.getSuffix(uuid);
        String group = hookManager.getPrimaryGroup(uuid);
        String rawRankTag = hookManager.getRankTag(uuid, config.nametag());

        ChatContext ctx = new ChatContext(
                realName,
                effectiveNick,
                playerToken,
                rawRankTag,
                rawPrefix,
                suffix,
                group,
                hudManager.getCurrentAnimatedBrand(),
                config.brand().staticBrandTag(),
                config.brand().subtitleTag(),
                config.brand().divider(),
                config.brand().ip()
        );

        Component hoverComponent = null;
        ChatConfig chat = config.chat();
        if (chat.hoverEnabled() && !chat.hoverLines().isEmpty()) {
            List<String> resolvedLines = new ArrayList<>(chat.hoverLines().size());
            for (String line : chat.hoverLines()) {
                resolvedLines.add(resolveChatTokens(line, ctx, false));
            }
            hoverComponent = formatter.formatMultilineComponent(String.join("\n", resolvedLines));
        }

        ClickEvent<?> clickEvent = chat.clickToMessage()
                ? ClickEvent.suggestCommand("/msg " + realName + " ")
                : null;
        HoverEvent<Component> hoverEvent = hoverComponent != null
                ? HoverEvent.showText(hoverComponent)
                : null;

        event.renderer((source, sourceDisplayName, message, viewer) ->
                formatChatComponent(chat.format(), ctx, message, clickEvent, hoverEvent)
        );
    }

    /**
     * Renders a full formatted chat component cleanly using {@link Placeholder#component} for
     * {@code {message}} and {@link Placeholder#styling} for clickable/hoverable sender identity.
     */
    public static Component formatChatComponent(
            String template,
            ChatContext ctx,
            Component message,
            ClickEvent<?> clickEvent,
            HoverEvent<Component> hoverEvent
    ) {
        String rawTemplate = (template == null || template.isEmpty())
                ? "{rank_tag}<white>{nick}</white><dark_gray> » </dark_gray><gray>{message}</gray>"
                : template;

        int msgIdx = rawTemplate.indexOf(MESSAGE_TOKEN);
        String beforeTemplate = msgIdx >= 0 ? rawTemplate.substring(0, msgIdx) : rawTemplate + " ";
        String afterTemplate = msgIdx >= 0 ? rawTemplate.substring(msgIdx + MESSAGE_TOKEN.length()) : "";

        boolean rankNeedsSeparator = needsRankSeparator(beforeTemplate);
        String resolvedBefore = resolveChatTokens(beforeTemplate, ctx, rankNeedsSeparator);
        resolvedBefore = collapseLeadingAndDoubleSpacesPreserveTrailing(resolvedBefore);
        String resolvedAfter = resolveChatTokens(afterTemplate, ctx, false);

        String mmBefore = TextFormatter.legacyToMiniMessage(resolvedBefore);
        String mmAfter = TextFormatter.legacyToMiniMessage(resolvedAfter);

        List<StyleBuilderApplicable> senderStyles = new ArrayList<>(2);
        if (clickEvent != null) {
            senderStyles.add(clickEvent);
        }
        if (hoverEvent != null) {
            senderStyles.add(hoverEvent);
        }

        Component safeMessage = message != null ? message : Component.empty();
        if (senderStyles.isEmpty()) {
            return MINI_MESSAGE.deserialize(
                    mmBefore + "<bh_message>" + mmAfter,
                    Placeholder.component("bh_message", safeMessage)
            );
        }

        int senderCutoff = findTrailingMessageStyleCutoff(mmBefore);
        String mmExpression = "<bh_sender>"
                + mmBefore.substring(0, senderCutoff)
                + "</bh_sender>"
                + mmBefore.substring(senderCutoff)
                + "<bh_message>"
                + mmAfter;

        TagResolver resolver = TagResolver.resolver(
                Placeholder.styling("bh_sender", senderStyles.toArray(StyleBuilderApplicable[]::new)),
                Placeholder.component("bh_message", safeMessage)
        );
        return MINI_MESSAGE.deserialize(mmExpression, resolver);
    }

    private static boolean needsRankSeparator(String beforeTemplate) {
        int idx = beforeTemplate.indexOf("{rank_tag}");
        if (idx == -1) {
            return false;
        }
        int afterIdx = idx + "{rank_tag}".length();
        return afterIdx < beforeTemplate.length() && beforeTemplate.charAt(afterIdx) != ' ';
    }

    private static String collapseLeadingAndDoubleSpacesPreserveTrailing(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        boolean hasTrailingSpace = Character.isWhitespace(input.charAt(input.length() - 1));
        String normalized = TextFormatter.normalizePlayerListSpacing(input);
        if (hasTrailingSpace && !normalized.isEmpty() && !normalized.endsWith(" ")) {
            return normalized + " ";
        }
        return normalized;
    }

    /**
     * Scans backward from the end of {@code mmBefore} past trailing opening tags (like {@code <gray>}
     * or {@code <!bold>...<gray>}) so styles intended for {@code {message}} sit outside {@code </bh_sender>}.
     */
    static int findTrailingMessageStyleCutoff(String mmBefore) {
        int idx = mmBefore.length();
        while (idx > 0 && mmBefore.charAt(idx - 1) == '>') {
            int open = mmBefore.lastIndexOf('<', idx - 2);
            if (open == -1) {
                break;
            }
            if (open > 0 && mmBefore.charAt(open - 1) == '\\') {
                break;
            }
            String inner = mmBefore.substring(open + 1, idx - 1);
            if (inner.isEmpty() || inner.startsWith("/") || inner.indexOf('>') != -1) {
                break;
            }
            idx = open;
        }
        return idx;
    }

    private static String resolveChatTokens(String template, ChatContext ctx, boolean ensureRankSpace) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        String rankValue = ctx.rawRankTag();
        if (ensureRankSpace) {
            rankValue = TextFormatter.ensureTrailingSeparatorSpace(rankValue);
        } else if (rankValue != null) {
            rankValue = rankValue.stripTrailing();
        }

        String out = template;
        out = replace(out, "{brand}", ctx.animatedBrand());
        out = replace(out, "{brand_static}", ctx.staticBrand());
        out = replace(out, "{brand_sub}", ctx.subtitle());
        out = replace(out, "{divider}", ctx.divider());
        out = replace(out, "{ip}", ctx.ip());
        out = replace(out, "{rank_tag}", rankValue);
        out = replace(out, "{prefix}", ctx.prefix());
        out = replace(out, "{suffix}", ctx.suffix());
        out = replace(out, "{group}", ctx.group());
        out = replace(out, "{real_name}", ctx.realName());
        out = replace(out, "{nick}", ctx.effectiveNick());
        out = replace(out, "{player}", ctx.playerToken());
        return out;
    }

    private static String replace(String text, String token, String replacement) {
        int idx = text.indexOf(token);
        if (idx == -1) {
            return text;
        }
        String safe = replacement == null ? "" : replacement;
        StringBuilder sb = new StringBuilder(text.length());
        int start = 0;
        while (idx != -1) {
            sb.append(text, start, idx).append(safe);
            start = idx + token.length();
            idx = text.indexOf(token, start);
        }
        sb.append(text, start, text.length());
        return sb.toString();
    }

    public record ChatContext(
            String realName,
            String effectiveNick,
            String playerToken,
            String rawRankTag,
            String prefix,
            String suffix,
            String group,
            String animatedBrand,
            String staticBrand,
            String subtitle,
            String divider,
            String ip
    ) {}
}
