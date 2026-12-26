package io.github.codfish789.unilogin.forge;

import java.util.ArrayList;
import java.util.List;

import io.github.codfish789.unilogin.core.client.UiStyle;
import io.github.codfish789.unilogin.core.i18n.I18n;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/**
 * Converts UniLogin legacy {@code &} strings, new {@code &#RRGGBB} palette tokens and
 * {@code [[label|command]]} buttons to Components.
 *
 * <p>Unified UI style v1 (2026-12-27): all chat/system output goes through the gradient
 * {@code [UniLogin]} prefix and the shared palette (neutral #F8FAFC, cyan #67E8F9, slate #94A3B8,
 * gold #FBBF24, green #4ADE80, red #F87171, line #475569). Legacy Minecraft color codes remain
 * supported and are remapped to the same palette; {@code &#RRGGBB} wins when present (used by the
 * HUD subtitle/actionbar and the core en_us/zh_cn chat templates). Clickable buttons keep their
 * {@link ClickEvent}.</p>
 */
public final class Components {
    public static final String CHAT_PREFIX = "[UniLogin] ";
    private static final String LEGACY_PREFIX = "&8[&bUniLogin&8]&r ";

    private Components() {
    }

    /** True when the legacy text already starts with the old or new chat prefix. */
    public static boolean hasChatPrefix(String text) {
        if (text == null) {
            return false;
        }
        return text.startsWith(CHAT_PREFIX) || text.startsWith(LEGACY_PREFIX);
    }

    public static Component fromLegacy(String text) {
        return fromLegacy(text, Style.EMPTY.withColor(UiStyle.TEXT), true);
    }

    private static Component fromLegacy(String text, Style initial, boolean allowGradientPrefix) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        MutableComponent root = Component.empty();
        String rest = text;
        if (allowGradientPrefix) {
            if (rest.startsWith(LEGACY_PREFIX)) {
                rest = rest.substring(LEGACY_PREFIX.length());
                root.append(gradientPrefix());
                root.append(Component.literal(" ").withStyle(initial));
            } else if (rest.startsWith(CHAT_PREFIX)) {
                rest = rest.substring(CHAT_PREFIX.length());
                root.append(gradientPrefix());
                root.append(Component.literal(" ").withStyle(initial));
            }
        }
        Style style = initial;
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < rest.length()) {
            char c = rest.charAt(i);
            if (c == '&' && i + 1 < rest.length() && rest.charAt(i + 1) == '#'
                    && i + 8 <= rest.length()) {
                String hex = rest.substring(i + 2, i + 8);
                if (isHex(hex)) {
                    flush(root, buf, style);
                    style = style.withColor(Integer.parseInt(hex, 16));
                    i += 8;
                    continue;
                }
            }
            if (c == '&' && i + 1 < rest.length() && I18n.isFormatCode(rest.charAt(i + 1))) {
                flush(root, buf, style);
                style = apply(style, Character.toLowerCase(rest.charAt(i + 1)));
                i += 2;
                continue;
            }
            if (c == '[' && i + 1 < rest.length() && rest.charAt(i + 1) == '[') {
                int end = rest.indexOf("]]", i + 2);
                if (end > 0) {
                    String inner = rest.substring(i + 2, end);
                    int bar = inner.lastIndexOf('|');
                    if (bar > 0) {
                        flush(root, buf, style);
                        String label = inner.substring(0, bar);
                        String cmd = inner.substring(bar + 1).trim();
                        // Label inherits the current style (e.g. cyan command/clickable palette).
                        MutableComponent clickable = Component.empty()
                                .append(fromLegacy(label, style, false))
                                .withStyle(style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd)));
                        root.append(clickable);
                        i = end + 2;
                        continue;
                    }
                }
            }
            buf.append(c);
            i++;
        }
        flush(root, buf, style);
        return root;
    }

    /** Gradient {@code [UniLogin]} (brackets included), teal -> sky -> indigo -> violet. */
    public static MutableComponent gradientPrefix() {
        String prefix = "[UniLogin]";
        int len = prefix.codePointCount(0, prefix.length());
        MutableComponent out = Component.empty();
        int idx = 0;
        for (int off = 0; off < prefix.length(); ) {
            int cp = prefix.codePointAt(off);
            String ch = new String(Character.toChars(cp));
            off += Character.charCount(cp);
            out.append(Component.literal(ch).withStyle(Style.EMPTY.withColor(UiStyle.auroraRgb(idx, len))));
            idx++;
        }
        return out;
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) {
                return false;
            }
        }
        return s.length() == 6;
    }

    private static void flush(MutableComponent root, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            root.append(Component.literal(buf.toString()).withStyle(style));
            buf.setLength(0);
        }
    }

    private static Style apply(Style style, char code) {
        switch (code) {
            case '0': case '1': case '2': case '3': case '4':
            case '5': case '6': case '7': case '8': case '9':
            case 'a': case 'b': case 'c': case 'd': case 'e': case 'f':
                Integer rgb = paletteOf(code);
                return rgb == null ? style : style.withColor(rgb);
            case 'k': return style.withObfuscated(true);
            case 'l': return style.withBold(true);
            case 'm': return style.withStrikethrough(true);
            case 'n': return style.withUnderlined(true);
            case 'o': return style.withItalic(true);
            case 'r': return Style.EMPTY.withColor(UiStyle.TEXT);
            default:
                return style;
        }
    }

    /**
     * Legacy codes are remapped to the unified palette so any not-yet-rewritten locale template
     * still renders in the same colours: &e/&f neutral, &7 muted, &8 line, &6 gold, &b cyan,
     * &c red, &a cyan (command/hint default; success templates use explicit #4ADE80).
     */
    private static Integer paletteOf(char code) {
        switch (code) {
            case '0': return 0x0F172A;
            case '1': return 0x1D4ED8;
            case '2': return 0x15803D;
            case '3': return 0x0E7490;
            case '4': return 0x7F1D1D;
            case '5': return 0xA855F7;
            case '6': return UiStyle.GOLD;
            case '7': return UiStyle.MUTED;
            case '8': return 0x475569;
            case '9': return 0x818CF8;
            case 'a': return UiStyle.CYAN;
            case 'b': return UiStyle.CYAN;
            case 'c': return UiStyle.RED;
            case 'd': return 0xC084FC;
            case 'e': return UiStyle.TEXT;
            case 'f': return UiStyle.TEXT;
            default: return null;
        }
    }

    /** Kept for legacy callers; the enum-based path is no longer used for the palette. */
    private static ChatFormatting colorOf(char code) {
        ChatFormatting[] values = ChatFormatting.values();
        for (ChatFormatting f : values) {
            if (f.isColor() && f.getChar() == code) {
                return f;
            }
        }
        return null;
    }

    public static List<String> plainLines(String text) {
        List<String> out = new ArrayList<>();
        if (text != null) {
            out.add(I18n.stripFormatting(text));
        }
        return out;
    }
}
