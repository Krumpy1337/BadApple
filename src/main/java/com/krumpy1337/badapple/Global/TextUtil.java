package com.krumpy1337.badapple.Global;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unified Adventure text utility supporting both MiniMessage tags and legacy &/§ color codes.
 */
public final class TextUtil {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final MiniMessage SAFE_PLAYER_MINI = MiniMessage.builder()
            .tags(TagResolver.builder()
                    .resolver(StandardTags.color())
                    .resolver(StandardTags.gradient())
                    .resolver(StandardTags.rainbow())
                    .resolver(StandardTags.decorations())
                    .resolver(StandardTags.reset())
                    .build())
            .build();
    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.legacyAmpersand();
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.legacySection();

    private TextUtil() {}

    public static Component parse(String input) {
        return parseWithMini(input, MINI);
    }

    /**
     * Parses player-supplied text allowing colors, gradients, rainbow, decorations, and reset,
     * while stripping click/hover/insertion tags so players cannot inject command-execution exploits.
     */
    public static Component parseSafePlayerText(String input) {
        return parseWithMini(input, SAFE_PLAYER_MINI);
    }

    /**
     * Formats literal player text (without parsing tags or & codes inside literalText) while
     * inheriting the terminal style from stylePrefix (e.g., "&7" or "<gray>").
     */
    public static Component formatLiteralWithPrefixStyle(String stylePrefix, String literalText) {
        String safeLiteral = literalText == null ? "" : literalText;
        if (stylePrefix == null || stylePrefix.isEmpty()) {
            return Component.text(safeLiteral);
        }
        Component parsedPrefix = parse(stylePrefix);
        Style terminal = findTerminalStyle(parsedPrefix, Style.empty());
        return Component.text(safeLiteral, terminal);
    }

    public static String filterBlockedWords(String message, List<String> blockedWords) {
        if (message == null || message.isEmpty() || blockedWords == null || blockedWords.isEmpty()) {
            return message;
        }
        String result = message;
        for (String rawWord : blockedWords) {
            if (rawWord == null || rawWord.isBlank()) continue;
            String word = rawWord.trim();
            Pattern p = Pattern.compile(Pattern.quote(word), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            Matcher m = p.matcher(result);
            String stars = "*".repeat(word.length());
            result = m.replaceAll(Matcher.quoteReplacement(stars));
        }
        return result;
    }

    private static Component parseWithMini(String input, MiniMessage mini) {
        if (input == null || input.isEmpty()) return Component.empty();
        if (input.indexOf('<') >= 0 && input.indexOf('>') > input.indexOf('<')) {
            String normalized = input.replace('§', '&');
            if (normalized.indexOf('&') >= 0) {
                Component legacy = AMPERSAND.deserialize(normalized);
                String mm = MINI.serialize(legacy).replace("\\<", "<").replace("\\>", ">");
                return mini.deserialize(mm);
            }
            return mini.deserialize(normalized);
        }
        if (input.indexOf('§') >= 0) {
            return SECTION.deserialize(input);
        }
        return AMPERSAND.deserialize(input);
    }

    private static Style findTerminalStyle(Component component, Style inherited) {
        Style merged = inherited.merge(component.style());
        List<Component> children = component.children();
        if (children.isEmpty()) {
            return merged;
        }
        return findTerminalStyle(children.get(children.size() - 1), merged);
    }

    public static String toLegacySection(String input) {
        if (input == null || input.isEmpty()) return "";
        return SECTION.serialize(parse(input));
    }
}
