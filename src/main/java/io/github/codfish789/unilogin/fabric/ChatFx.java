package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.core.i18n.I18n;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Server-side chat rendering: converts an I18n template (with '&amp;' colour codes and
 * {@code [[label|/command]]} click buttons) into a Minecraft {@link Text} component. Only safe
 * UniLogin GUI commands are accepted in click buttons; everything else is rendered literally.
 * Signed chat messages are never modified or fabricated here (system messages only).
 */
public final class ChatFx {
    private ChatFx() {
    }

    private static final Set<String> SAFE_GUI_ROOTS = Set.of("login", "unilogin", "l", "ul");

    /** Returns a sanitized command if it is an allowed GUI-switch command, otherwise null. */
    public static String safeGuiCommand(String raw) {
        if (raw == null) {
            return null;
        }
        String c = raw.trim();
        if (c.length() > 32 || c.indexOf('\n') >= 0 || c.indexOf('\r') >= 0 || c.indexOf('\u0000') >= 0) {
            return null;
        }
        if (!c.startsWith("/") || c.indexOf("[[") >= 0 || c.indexOf("]]") >= 0) {
            return null;
        }
        String body = c.substring(1);
        String[] parts = body.trim().split("\\s+");
        if (parts.length != 2 || !"gui".equalsIgnoreCase(parts[1])) {
            return null;
        }
        String root = parts[0].toLowerCase(Locale.ROOT);
        return SAFE_GUI_ROOTS.contains(root) ? c : null;
    }

    /** Renders a formatted I18n template into a Text component (colours + safe click buttons). */
    public static MutableText render(String template, I18n i18n, String locale) {
        MutableText root = new LiteralText("");
        StringBuilder plain = new StringBuilder();
        Formatting color = null;
        boolean bold = false;
        boolean italic = false;
        boolean underline = false;
        boolean strike = false;
        int i = 0;
        int n = template.length();
        while (i < n) {
            char c = template.charAt(i);
            if (c == '&' && i + 1 < n) {
                Formatting f = code(template.charAt(i + 1));
                if (f != null) {
                    flush(root, plain, color, bold, italic, underline, strike);
                    if (f == Formatting.RESET) {
                        color = null;
                        bold = italic = underline = strike = false;
                    } else if (f.isColor()) {
                        color = f;
                    } else if (f == Formatting.BOLD) {
                        bold = true;
                    } else if (f == Formatting.ITALIC) {
                        italic = true;
                    } else if (f == Formatting.UNDERLINE) {
                        underline = true;
                    } else if (f == Formatting.STRIKETHROUGH) {
                        strike = true;
                    }
                    i += 2;
                    continue;
                }
            }
            if (c == '[' && i + 1 < n && template.charAt(i + 1) == '[') {
                int close = template.indexOf("]]", i + 2);
                int bar = template.indexOf('|', i + 2);
                if (close > 0 && bar > i + 2 && bar < close) {
                    String label = template.substring(i + 2, bar);
                    String cmdRaw = template.substring(bar + 1, close);
                    String safe = safeGuiCommand(cmdRaw);
                    if (safe != null) {
                        flush(root, plain, color, bold, italic, underline, strike);
                        MutableText labelText = renderLabel(label, color, bold, italic, underline, strike);
                        String hint = I18n.stripColors(i18n.format(locale, "unilogin.chat.clickHint",
                                Map.of("command", safe)));
                        Style style = labelText.getStyle().withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, safe))
                                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new LiteralText(hint)));
                        root.append(labelText.setStyle(style));
                        i = close + 2;
                        continue;
                    }
                }
            }
            plain.append(c);
            i++;
        }
        flush(root, plain, color, bold, italic, underline, strike);
        return root;
    }

    private static MutableText renderLabel(String label, Formatting color, boolean bold, boolean italic,
                                           boolean underline, boolean strike) {
        MutableText out = new LiteralText("");
        StringBuilder plain = new StringBuilder();
        Formatting c = color;
        boolean b = bold, it = italic, u = underline, s = strike;
        int i = 0;
        while (i < label.length()) {
            char ch = label.charAt(i);
            if (ch == '&' && i + 1 < label.length()) {
                Formatting f = code(label.charAt(i + 1));
                if (f != null) {
                    flush(out, plain, c, b, it, u, s);
                    if (f == Formatting.RESET) {
                        c = null;
                        b = it = u = s = false;
                    } else if (f.isColor()) {
                        c = f;
                    } else if (f == Formatting.BOLD) {
                        b = true;
                    } else if (f == Formatting.ITALIC) {
                        it = true;
                    } else if (f == Formatting.UNDERLINE) {
                        u = true;
                    } else if (f == Formatting.STRIKETHROUGH) {
                        s = true;
                    }
                    i += 2;
                    continue;
                }
            }
            plain.append(ch);
            i++;
        }
        flush(out, plain, c, b, it, u, s);
        return out;
    }

    private static void flush(MutableText root, StringBuilder plain, Formatting color, boolean bold, boolean italic,
                              boolean underline, boolean strike) {
        if (plain.length() == 0) {
            return;
        }
        Style style = Style.EMPTY;
        if (color != null) {
            style = style.withColor(color);
        }
        if (bold) {
            style = style.withBold(true);
        }
        if (italic) {
            style = style.withItalic(true);
        }
        if (underline) {
            style = style.withUnderline(true);
        }
        if (strike) {
            style = style.withStrikethrough(true);
        }
        root.append(new LiteralText(plain.toString()).setStyle(style));
        plain.setLength(0);
    }

    /**
     * Vanilla UI style v2: every in-game chat/system feedback line starts with the existing
     * vanilla legacy prefix {@code &8[&bUniLogin&8]&r }. Messages whose template lacks
     * {@code {prefix}} (e.g. invalid_password) get it here; existing-prefixed lines are not
     * duplicated. Clickable markers are untouched. Console/log paths never call this.
     */
    public static String withChatPrefix(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (I18n.stripColors(text).startsWith("[UniLogin]")) {
            return text;
        }
        return "&8[&bUniLogin&8]&r " + text;
    }

    private static Formatting code(char ch) {
        Formatting f = Formatting.byCode(Character.toLowerCase(ch));
        return f;
    }

    /** Plain-text (colour-stripped, no click) component for kick/disconnect messages. */
    public static Text plain(String raw) {
        return new LiteralText(I18n.stripColors(raw));
    }
}
