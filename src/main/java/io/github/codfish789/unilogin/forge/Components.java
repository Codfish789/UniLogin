package io.github.codfish789.unilogin.forge;

import java.util.ArrayList;
import java.util.List;

import io.github.codfish789.unilogin.core.i18n.I18n;

import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.event.ClickEvent;

/**
 * Converts UniLogin legacy {@code &} strings and {@code [[label|command]]} buttons to Components.
 *
 * <p>1.14.4 adaptation: {@code ITextComponent} has {@code appendSibling} (no {@code append}), text
 * colors are {@link TextFormatting} only (no RGB {@code Color}; gradient titles use a multi-stop
 * {@code TextFormatting} palette), and {@link Style} is mutable, so every flushed segment receives
 * its own style copy.</p>
 */
public final class Components {
    private Components() {
    }

    public static ITextComponent fromLegacy(String text) {
        if (text == null || text.isEmpty()) {
            return new TextComponentString("");
        }
        TextComponentString root = new TextComponentString("");
        Style style = new Style();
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
                        ITextComponent clickable = new TextComponentString("").appendSibling(fromLegacy(label));
                        clickable.setStyle(style.createShallowCopy()
                                .setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd)));
                        root.appendSibling(clickable);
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

    private static void flush(TextComponentString root, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            root.appendSibling(new TextComponentString(buf.toString()).setStyle(style.createShallowCopy()));
            buf.setLength(0);
        }
    }

    private static Style apply(Style style, char code) {
        switch (code) {
            case '0': case '1': case '2': case '3': case '4':
            case '5': case '6': case '7': case '8': case '9':
            case 'a': case 'b': case 'c': case 'd': case 'e': case 'f':
                TextFormatting color = colorOf(code);
                return color == null ? style : new Style().setColor(color);
            case 'k': return style.createShallowCopy().setObfuscated(true);
            case 'l': return style.createShallowCopy().setBold(true);
            case 'm': return style.createShallowCopy().setStrikethrough(true);
            case 'n': return style.createShallowCopy().setUnderlined(true);
            case 'o': return style.createShallowCopy().setItalic(true);
            case 'r': return new Style();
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
