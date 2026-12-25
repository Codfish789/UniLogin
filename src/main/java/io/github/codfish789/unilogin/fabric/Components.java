package io.github.codfish789.unilogin.fabric;

import java.util.ArrayList;
import java.util.List;

import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.i18n.I18n;

import net.minecraft.text.ClickEvent;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Converts UniLogin legacy {@code &} strings and {@code [[label|command]]} buttons to Yarn 1.13.2
 * {@link Text} components.
 *
 * <p>The vanilla 1.13.2 text API has only the 16 {@link Formatting} colors (no RGB), so the title
 * gradient maps {@link ReminderStyle#gradientRgb} onto a multi-stop palette
 * (teal → cyan → indigo → violet), bold; brackets are aqua/violet accents. {@link Style} is
 * immutable here: every setter returns a new Style, so styles are chained and copied per segment.</p>
 */
public final class Components {
    private Components() {
    }

    public static Text fromLegacy(String text) {
        if (text == null || text.isEmpty()) {
            return new LiteralText("");
        }
        LiteralText root = new LiteralText("");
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
                        LiteralText clickable = new LiteralText("");
                        clickable.append(fromLegacy(label));
                        clickable.setStyle(style.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd)));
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

    private static void flush(LiteralText root, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            LiteralText t = new LiteralText(buf.toString());
            t.setStyle(style);
            root.append(t);
            buf.setLength(0);
        }
    }

    private static Style apply(Style style, char code) {
        switch (code) {
            case '0': case '1': case '2': case '3': case '4':
            case '5': case '6': case '7': case '8': case '9':
            case 'a': case 'b': case 'c': case 'd': case 'e': case 'f':
                Formatting color = colorOf(code);
                return color == null ? style : new Style().setFormatting(color);
            case 'k': return style.setObfuscated(Boolean.TRUE);
            case 'l': return style.setBold(Boolean.TRUE);
            case 'm': return style.setStrikethrough(Boolean.TRUE);
            case 'n': return style.setUnderline(Boolean.TRUE);
            case 'o': return style.setItalic(Boolean.TRUE);
            case 'r': return new Style();
            default:
                return style;
        }
    }

    private static Formatting colorOf(char code) {
        switch (code) {
            case '0': return Formatting.BLACK;
            case '1': return Formatting.DARK_BLUE;
            case '2': return Formatting.DARK_GREEN;
            case '3': return Formatting.DARK_AQUA;
            case '4': return Formatting.DARK_RED;
            case '5': return Formatting.DARK_PURPLE;
            case '6': return Formatting.GOLD;
            case '7': return Formatting.GRAY;
            case '8': return Formatting.DARK_GRAY;
            case '9': return Formatting.BLUE;
            case 'a': return Formatting.GREEN;
            case 'b': return Formatting.AQUA;
            case 'c': return Formatting.RED;
            case 'd': return Formatting.LIGHT_PURPLE;
            case 'e': return Formatting.YELLOW;
            case 'f': return Formatting.WHITE;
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

    /**
     * Persistent coloured gradient title ("[ Register ]" / "[ Login ]") with the localized plain
     * word from {@link ReminderStyle}: aqua bracket, bold multi-stop gradient letters, violet
     * closing bracket. Never plain white.
     */
    public static Text gradientTitle(String text) {
        String title = text == null ? "" : text;
        LiteralText out = new LiteralText("");
        LiteralText open = new LiteralText("[ ");
        open.setStyle(new Style().setFormatting(Formatting.AQUA).setBold(Boolean.TRUE));
        out.append(open);
        int len = title.codePointCount(0, title.length());
        int idx = 0;
        for (int off = 0; off < title.length(); ) {
            int cp = title.codePointAt(off);
            String ch = new String(Character.toChars(cp));
            off += Character.charCount(cp);
            int rgb = ReminderStyle.gradientRgb(idx, len);
            LiteralText letter = new LiteralText(ch);
            letter.setStyle(new Style().setFormatting(gradientFormatting(rgb)).setBold(Boolean.TRUE));
            out.append(letter);
            idx++;
        }
        LiteralText close = new LiteralText(" ]");
        close.setStyle(new Style().setFormatting(Formatting.LIGHT_PURPLE).setBold(Boolean.TRUE));
        out.append(close);
        return out;
    }

    static Formatting gradientFormatting(int rgb) {
        final int[] palette = {0x00AAAA, 0x55FFFF, 0x5555FF, 0xFF55FF};
        final Formatting[] colors = {Formatting.DARK_AQUA, Formatting.AQUA,
                Formatting.BLUE, Formatting.LIGHT_PURPLE};
        int best = 0;
        long bestDist = Long.MAX_VALUE;
        for (int i = 0; i < palette.length; i++) {
            int dr = ((rgb >> 16) & 0xFF) - ((palette[i] >> 16) & 0xFF);
            int dg = ((rgb >> 8) & 0xFF) - ((palette[i] >> 8) & 0xFF);
            int db = (rgb & 0xFF) - (palette[i] & 0xFF);
            long dist = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return colors[best];
    }
}
