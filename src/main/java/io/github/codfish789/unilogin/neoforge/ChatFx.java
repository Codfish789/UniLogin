package io.github.codfish789.unilogin.neoforge;

import io.github.codfish789.unilogin.core.i18n.I18n;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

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
    public static MutableComponent render(String template, I18n i18n, String locale) {
        MutableComponent root = Component.empty();
        StringBuilder plain = new StringBuilder();
        ChatFormatting color = null;
        boolean bold = false;
        boolean italic = false;
        boolean underline = false;
        boolean strike = false;
        int i = 0;
        int n = template.length();
        while (i < n) {
            char c = template.charAt(i);
            if (c == '&' && i + 1 < n) {
                ChatFormatting f = code(template.charAt(i + 1));
                if (f != null) {
                    flush(root, plain, color, bold, italic, underline, strike);
                    if (f == ChatFormatting.RESET) {
                        color = null;
                        bold = italic = underline = strike = false;
                    } else if (isColor(f)) {
                        color = f;
                    } else if (f == ChatFormatting.BOLD) {
                        bold = true;
                    } else if (f == ChatFormatting.ITALIC) {
                        italic = true;
                    } else if (f == ChatFormatting.UNDERLINE) {
                        underline = true;
                    } else if (f == ChatFormatting.STRIKETHROUGH) {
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
                        MutableComponent labelText = renderLabel(label, color, bold, italic, underline, strike);
                        String hint = I18n.stripColors(i18n.format(locale, "unilogin.chat.clickHint",
                                Map.of("command", safe)));
                        Style style = labelText.getStyle().withClickEvent(new ClickEvent.RunCommand(safe))
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hint)));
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

    private static MutableComponent renderLabel(String label, ChatFormatting color, boolean bold, boolean italic,
                                           boolean underline, boolean strike) {
        MutableComponent out = Component.empty();
        StringBuilder plain = new StringBuilder();
        ChatFormatting c = color;
        boolean b = bold, it = italic, u = underline, s = strike;
        int i = 0;
        while (i < label.length()) {
            char ch = label.charAt(i);
            if (ch == '&' && i + 1 < label.length()) {
                ChatFormatting f = code(label.charAt(i + 1));
                if (f != null) {
                    flush(out, plain, c, b, it, u, s);
                    if (f == ChatFormatting.RESET) {
                        c = null;
                        b = it = u = s = false;
                    } else if (isColor(f)) {
                        c = f;
                    } else if (f == ChatFormatting.BOLD) {
                        b = true;
                    } else if (f == ChatFormatting.ITALIC) {
                        it = true;
                    } else if (f == ChatFormatting.UNDERLINE) {
                        u = true;
                    } else if (f == ChatFormatting.STRIKETHROUGH) {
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

    private static void flush(MutableComponent root, StringBuilder plain, ChatFormatting color, boolean bold, boolean italic,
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
            style = style.withUnderlined(true);
        }
        if (strike) {
            style = style.withStrikethrough(true);
        }
        root.append(Component.literal(plain.toString()).setStyle(style));
        plain.setLength(0);
    }

    private static boolean isColor(ChatFormatting f) {
        return f.ordinal() < ChatFormatting.OBFUSCATED.ordinal();
    }

    private static ChatFormatting code(char ch) {
        ChatFormatting f = ChatFormatting.getByCode(Character.toLowerCase(ch));
        return f;
    }

    /** Plain-text (colour-stripped, no click) component for kick/disconnect messages. */
    public static Component plain(String raw) {
        return Component.literal(I18n.stripColors(raw));
    }
}
