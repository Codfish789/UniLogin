package io.github.codfish789.unilogin.core;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.List;
import java.util.Map;

/**
 * Renders i18n templates into Minecraft 1.20.1 chat components: {@code &} format codes become
 * legacy {@code §} codes inside literal components; {@code [[label|/command]]} buttons become
 * clickable run_command components with a localized hover hint. Never used for signed player chat.
 */
public final class McText {
    private McText() {
    }

    /** Converts valid {@code &x} format codes to legacy {@code §x}; leaves unknown codes literal. */
    public static String legacy(String s) {
        if (s == null || s.indexOf('&') < 0) {
            return s == null ? "" : s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length() && isFormat(s.charAt(i + 1))) {
                sb.append('\u00A7').append(Character.toLowerCase(s.charAt(i + 1)));
                i++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean isFormat(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'k' && c <= 'o') || c == 'r'
                || (c >= 'A' && c <= 'F') || (c >= 'K' && c <= 'O') || c == 'R';
    }

    /** Chat/system message with clickable buttons (server -> client, never a signed chat message). */
    public static Component chat(I18n i18n, String locale, String key, Map<String, String> params) {
        return renderColored(i18n, locale, i18n.colored(locale, key, params));
    }

    /**
     * Renders an already localized {@code &}-coloured legacy string to a Component, expanding
     * whitelisted {@code [[label|/command]]} buttons (single layer of brackets in the visible label).
     */
    public static Component renderColored(I18n i18n, String locale, String colored) {
        if (colored == null || colored.isEmpty()) {
            return Component.empty();
        }
        List<I18n.Segment> segments = i18n.parseSegments(colored);
        MutableComponent root = Component.empty();
        for (I18n.Segment seg : segments) {
            if (seg.command != null) {
                String hint = I18n.stripFormatting(i18n.colored(locale, "unilogin.chat.clickHint",
                        java.util.Collections.singletonMap("command", seg.command)));
                MutableComponent button = Component.literal(legacy(seg.text));
                button.withStyle(Style.EMPTY
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, seg.command))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hint))));
                root.append(button);
            } else {
                root.append(Component.literal(legacy(seg.text)));
            }
        }
        return root;
    }

    /** Kick/disconnect text: buttons are flattened to plain text (kick keys have none), & -> §. */
    public static Component kick(I18n i18n, String locale, String key, Map<String, String> params) {
        String colored = i18n.colored(locale, key, params);
        String plain = I18n.segmentsToPlain(i18n.parseSegments(colored));
        return Component.literal(legacy(plain));
    }
}
