package io.github.codfish789.unilogin.core.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure parser for the legacy {@code &x} formatting codes used inside the I18n asset templates.
 * It converts a colored template into styled runs (explicit RGB colour + bold/italic/underline/
 * strikethrough) so 1.21.1 chat/title components carry real {@code Style} colours instead of
 * literal {@code §} characters (which modern components render as plain text).
 *
 * <p>Semantics follow legacy Minecraft formatting: a colour code ({@code &0}..{@code &f}) sets the
 * colour and resets all formatting flags; {@code &l}/{@code &o}/{@code &n}/{@code &m} set
 * bold/italic/underline/strikethrough; {@code &r} resets colour and formatting; {@code &k} is
 * ignored (text stays plain); unknown {@code &} sequences stay literal.</p>
 */
public final class StyledTemplate {
    private StyledTemplate() {
    }

    /** One contiguous run of text sharing the same style. {@code colorRgb == null} = default colour. */
    public record Run(String text, Integer colorRgb, boolean bold, boolean italic, boolean underline,
                      boolean strikethrough) {
        public boolean isDefault() {
            return colorRgb == null && !bold && !italic && !underline && !strikethrough;
        }
    }

    private static final int[] COLORS = {
            0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    /** RGB for a legacy colour code ({@code 0-9a-f}, case-insensitive), or null for non-colour codes. */
    public static Integer colorRgb(char code) {
        char c = Character.toLowerCase(code);
        if (c >= '0' && c <= '9') {
            return COLORS[c - '0'];
        }
        if (c >= 'a' && c <= 'f') {
            return COLORS[10 + (c - 'a')];
        }
        return null;
    }

    /** True for any valid legacy formatting char (colour or format), case-insensitive. */
    public static boolean isFormatCode(char code) {
        char c = Character.toLowerCase(code);
        return colorRgb(c) != null || c == 'l' || c == 'o' || c == 'n' || c == 'm' || c == 'k' || c == 'r';
    }

    /** Parses a colored template into styled runs; adjacent runs with identical style are merged. */
    public static List<Run> parse(String colored) {
        List<Run> out = new ArrayList<>();
        if (colored == null || colored.isEmpty()) {
            return out;
        }
        Integer color = null;
        boolean bold = false;
        boolean italic = false;
        boolean underline = false;
        boolean strike = false;
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int n = colored.length();
        while (i < n) {
            char c = colored.charAt(i);
            if (c == '&' && i + 1 < n) {
                char code = Character.toLowerCase(colored.charAt(i + 1));
                Integer rgb = colorRgb(code);
                if (rgb != null) {
                    flush(out, sb, color, bold, italic, underline, strike);
                    color = rgb;
                    bold = italic = underline = strike = false;
                    i += 2;
                    continue;
                }
                if (code == 'l') {
                    flush(out, sb, color, bold, italic, underline, strike);
                    bold = true;
                    i += 2;
                    continue;
                }
                if (code == 'o') {
                    flush(out, sb, color, bold, italic, underline, strike);
                    italic = true;
                    i += 2;
                    continue;
                }
                if (code == 'n') {
                    flush(out, sb, color, bold, italic, underline, strike);
                    underline = true;
                    i += 2;
                    continue;
                }
                if (code == 'm') {
                    flush(out, sb, color, bold, italic, underline, strike);
                    strike = true;
                    i += 2;
                    continue;
                }
                if (code == 'k') {
                    // obfuscated formatting is not represented in the run model; keep the text plain
                    flush(out, sb, color, bold, italic, underline, strike);
                    i += 2;
                    continue;
                }
                if (code == 'r') {
                    flush(out, sb, color, bold, italic, underline, strike);
                    color = null;
                    bold = italic = underline = strike = false;
                    i += 2;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        flush(out, sb, color, bold, italic, underline, strike);
        return out;
    }

    private static void flush(List<Run> out, StringBuilder sb, Integer color, boolean bold, boolean italic,
                              boolean underline, boolean strike) {
        if (sb.length() == 0) {
            return;
        }
        String text = sb.toString();
        sb.setLength(0);
        if (!out.isEmpty()) {
            Run prev = out.get(out.size() - 1);
            boolean sameColor = prev.colorRgb() == null ? color == null : prev.colorRgb().equals(color);
            if (sameColor && prev.bold() == bold && prev.italic() == italic && prev.underline() == underline
                    && prev.strikethrough() == strike) {
                out.set(out.size() - 1, new Run(prev.text() + text, prev.colorRgb(), prev.bold(), prev.italic(),
                        prev.underline(), prev.strikethrough()));
                return;
            }
        }
        out.add(new Run(text, color, bold, italic, underline, strike));
    }

    /** Concatenates the run texts (used by tests/diagnostics). */
    public static String plainText(List<Run> runs) {
        StringBuilder sb = new StringBuilder();
        for (Run r : runs) {
            sb.append(r.text());
        }
        return sb.toString();
    }

    /** True when the runs contain any legacy &amp;/§ formatting sequence (should never happen after parse). */
    public static boolean containsLegacyCodes(List<Run> runs) {
        String s = plainText(runs);
        return s.indexOf('\u00A7') >= 0 || s.indexOf('&') >= 0;
    }

    /** Distinct explicit RGB colours used by the runs (default colour not counted). */
    public static int distinctColorCount(List<Run> runs) {
        java.util.Set<Integer> colors = new java.util.HashSet<>();
        for (Run r : runs) {
            if (r.colorRgb() != null) {
                colors.add(r.colorRgb());
            }
        }
        return colors.size();
    }
}
