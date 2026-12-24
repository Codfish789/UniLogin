package io.github.codfish789.unilogin.forge;

import java.util.ArrayList;
import java.util.List;

import io.github.codfish789.unilogin.core.i18n.I18n;

import net.minecraft.util.text.IFormattableTextComponent;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.event.ClickEvent;

/** Converts UniLogin legacy {@code &} strings and {@code [[label|command]]} buttons to Components. */
public final class Components {
    private Components() {
    }

    public static ITextComponent fromLegacy(String text) {
        if (text == null || text.isEmpty()) {
            return StringTextComponent.EMPTY;
        }
        IFormattableTextComponent root = new StringTextComponent("");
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
                        IFormattableTextComponent clickable = new StringTextComponent("").append(fromLegacy(label));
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

    private static void flush(IFormattableTextComponent root, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            root.append(new StringTextComponent(buf.toString()).withStyle(style));
            buf.setLength(0);
        }
    }

    private static Style apply(Style style, char code) {
        switch (code) {
            case '0': case '1': case '2': case '3': case '4':
            case '5': case '6': case '7': case '8': case '9':
            case 'a': case 'b': case 'c': case 'd': case 'e': case 'f':
                TextFormatting color = colorOf(code);
                return color == null ? style : Style.EMPTY.withColor(color);
            case 'k': return style.setObfuscated(true);
            case 'l': return style.withBold(true);
            case 'm': return style.setStrikethrough(true);
            case 'n': return style.withUnderlined(true);
            case 'o': return style.withItalic(true);
            case 'r': return Style.EMPTY;
            default:
                return style;
        }
    }

    private static TextFormatting colorOf(char code) {
        switch (code) {
            case '0': return TextFormatting.BLACK;
            case '1': return TextFormatting.DARK_BLUE;
            case '2': return TextFormatting.DARK_GREEN;
            case '3': return TextFormatting.DARK_AQUA;
            case '4': return TextFormatting.DARK_RED;
            case '5': return TextFormatting.DARK_PURPLE;
            case '6': return TextFormatting.GOLD;
            case '7': return TextFormatting.GRAY;
            case '8': return TextFormatting.DARK_GRAY;
            case '9': return TextFormatting.BLUE;
            case 'a': return TextFormatting.GREEN;
            case 'b': return TextFormatting.AQUA;
            case 'c': return TextFormatting.RED;
            case 'd': return TextFormatting.LIGHT_PURPLE;
            case 'e': return TextFormatting.YELLOW;
            case 'f': return TextFormatting.WHITE;
            default: return null;
        }
    }

    public static List<String> plainLines(String text) {
        List<String> out = new ArrayList<>();
        if (text != null) {
            out.add(I18n.stripFormatting(text));
        }
        return out;
    }
}
