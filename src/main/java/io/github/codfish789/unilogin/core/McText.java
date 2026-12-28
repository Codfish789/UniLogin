package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.client.StyledTemplate;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.List;
import java.util.Map;

/**
 * Renders i18n templates into Minecraft 1.20.2 chat/title components.
 *
 * <p>UX_STANDARD §3: legacy {@code &x} codes inside the asset templates are converted into real
 * {@link Style} colours/bold/italic/underline/strikethrough runs, never emitted as literal
 * {@code §} characters; {@code [[label|/command]]} buttons become clickable run_command components
 * with a localized hover hint. Legacy colour codes map to the named {@link ChatFormatting}
 * colours (aqua/gray/dark_gray/gold/...), matching the 1.20.2-Fabric/Forge components and the raw
 * E2E checks (gold+bold countdown run); the persistent big-title gradient is built directly with
 * RGB styles. Never used for signed player chat.</p>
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
            if (c == '&' && i + 1 < s.length() && StyledTemplate.isFormatCode(s.charAt(i + 1))) {
                sb.append('\u00A7').append(Character.toLowerCase(s.charAt(i + 1)));
                i++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Chat/system message with clickable buttons (server -> client, never a signed chat message). */
    public static Component chat(I18n i18n, String locale, String key, Map<String, String> params) {
        return chatColored(i18n, locale, i18n.colored(locale, key, params));
    }

    /** Renders an already-colored I18n template (&amp; codes become styled runs; buttons clickable). */
    public static Component chatColored(I18n i18n, String locale, String colored) {
        return render(i18n, locale, colored, true);
    }

    /** Renders already-colored custom text (&amp; codes become styled runs; no click buttons). */
    public static Component coloredText(I18n i18n, String locale, String colored) {
        return render(i18n, locale, colored, false);
    }

    /** Renders a plain styled template (no click buttons), e.g. the persistent reminder subtitle. */
    public static Component styled(I18n i18n, String locale, String key, Map<String, String> params) {
        return render(i18n, locale, i18n.colored(locale, key, params), false);
    }

    /** Kick/disconnect text: buttons are flattened to plain text and all styling is dropped. */
    public static Component kick(I18n i18n, String locale, String key, Map<String, String> params) {
        String colored = i18n.colored(locale, key, params);
        String plain = I18n.segmentsToPlain(i18n.parseSegments(colored));
        return Component.literal(plain);
    }

    /**
     * Stateful legacy-code -> Style renderer. Style state carries across the segment boundaries
     * produced by {@link I18n#parseSegments(String)} (e.g. {@code &b[[[Window login]|/login gui]]&r}).
     */
    private static MutableComponent render(I18n i18n, String locale, String colored, boolean buttons) {
        MutableComponent root = Component.empty();
        StyleState st = new StyleState();
        List<I18n.Segment> segments = i18n.parseSegments(colored);
        for (I18n.Segment seg : segments) {
            if (seg.command != null && buttons) {
                st.flush(root);
                String hint = I18n.stripFormatting(i18n.colored(locale, "unilogin.chat.clickHint",
                        java.util.Collections.singletonMap("command", seg.command)));
                Style style = st.style()
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, seg.command))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hint)));
                root.append(Component.literal(seg.text).withStyle(style));
            } else {
                String text = seg.command != null ? seg.text + " (" + seg.command + ")" : seg.text;
                st.append(root, text);
            }
        }
        st.flush(root);
        return root;
    }

    /** Mutable style state while scanning a legacy formatted template. */
    private static final class StyleState {
        ChatFormatting color;
        boolean bold;
        boolean italic;
        boolean underline;
        boolean strikethrough;
        final StringBuilder sb = new StringBuilder();

        Style style() {
            Style s = Style.EMPTY;
            if (color != null) {
                s = s.withColor(color);
            }
            if (bold) {
                s = s.withBold(true);
            }
            if (italic) {
                s = s.withItalic(true);
            }
            if (underline) {
                s = s.withUnderlined(true);
            }
            if (strikethrough) {
                s = s.withStrikethrough(true);
            }
            return s;
        }

        void flush(MutableComponent root) {
            if (sb.length() == 0) {
                return;
            }
            root.append(Component.literal(sb.toString()).withStyle(style()));
            sb.setLength(0);
        }

        void reset() {
            color = null;
            bold = italic = underline = strikethrough = false;
        }

        /** Appends text, interpreting &amp;x codes into this state and flushing runs on changes. */
        void append(MutableComponent root, String text) {
            if (text == null || text.isEmpty()) {
                return;
            }
            int i = 0;
            int n = text.length();
            while (i < n) {
                char c = text.charAt(i);
                if (c == '&' && i + 1 < n) {
                    char code = Character.toLowerCase(text.charAt(i + 1));
                    ChatFormatting named = StyledTemplate.colorRgb(code) != null ? ChatFormatting.getByCode(code) : null;
                    if (named != null) {
                        flush(root);
                        color = named;
                        resetFormats();
                        i += 2;
                        continue;
                    }
                    if (code == 'l') {
                        flush(root);
                        bold = true;
                        i += 2;
                        continue;
                    }
                    if (code == 'o') {
                        flush(root);
                        italic = true;
                        i += 2;
                        continue;
                    }
                    if (code == 'n') {
                        flush(root);
                        underline = true;
                        i += 2;
                        continue;
                    }
                    if (code == 'm') {
                        flush(root);
                        strikethrough = true;
                        i += 2;
                        continue;
                    }
                    if (code == 'k') {
                        // obfuscated formatting is dropped; the text stays readable/plain
                        flush(root);
                        i += 2;
                        continue;
                    }
                    if (code == 'r') {
                        flush(root);
                        reset();
                        i += 2;
                        continue;
                    }
                }
                sb.append(c);
                i++;
            }
        }

        private void resetFormats() {
            bold = italic = underline = strikethrough = false;
        }
    }
}
