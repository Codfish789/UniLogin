package io.github.codfish789.unilogin.forge;

import java.util.ArrayList;
import java.util.List;

import io.github.codfish789.unilogin.core.i18n.I18n;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextComponent;

/** Converts UniLogin legacy {@code &} strings and {@code [[label|command]]} buttons to Components. */
public final class Components {
    private Components() {
    }

    public static Component fromLegacy(String text) {
        if (text == null || text.isEmpty()) {
            return new TextComponent("");
        }
        MutableComponent root = new TextComponent("");
        Style style = Style.EMPTY;
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length() && I18n.isFormatCode(text.charAt(i + 1))) {
                flush(root, buf, style);
                style = apply(style, Character.toLowerCase(text.charAt(i + 1)));
                i += 2;
                continue;
            }
            if (c == '[' && i + 1 < text.length() && text.charAt(i + 1) == '[') {
                int end = text.indexOf("]]", i + 2);
                if (end > 0) {
                    String inner = text.substring(i + 2, end);
                    int bar = inner.lastIndexOf('|');
                    if (bar > 0) {
                        flush(root, buf, style);
                        String label = inner.substring(0, bar);
                        String cmd = inner.substring(bar + 1).trim();
                        MutableComponent clickable = new TextComponent("").append(fromLegacy(label));
                        clickable.withStyle(style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd)));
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

    private static void flush(MutableComponent root, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            root.append(new TextComponent(buf.toString()).withStyle(style));
            buf.setLength(0);
        }
    }

    private static Style apply(Style style, char code) {
        switch (code) {
            case '0': case '1': case '2': case '3': case '4':
            case '5': case '6': case '7': case '8': case '9':
            case 'a': case 'b': case 'c': case 'd': case 'e': case 'f':
                ChatFormatting color = colorOf(code);
                return color == null ? style : Style.EMPTY.withColor(color);
            case 'k': return style.withObfuscated(true);
            case 'l': return style.withBold(true);
            case 'm': return style.withStrikethrough(true);
            case 'n': return style.withUnderlined(true);
            case 'o': return style.withItalic(true);
            case 'r': return Style.EMPTY;
            default:
                return style;
        }
    }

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
