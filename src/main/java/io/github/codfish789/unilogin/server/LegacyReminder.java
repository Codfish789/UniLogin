package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.i18n.I18n;
import io.github.codfish789.unilogin.protocol.Frames;

import java.util.HashMap;
import java.util.Map;

/**
 * 1.6.4 compact reminder rendering (UX_STANDARD revision 2026-12-25, adapted to the
 * capabilities of Minecraft 1.6.4).
 *
 * <p>1.6.4 has no client title / actionbar / overlay packet and this branch ships no
 * client HUD overlay. The standard's three pieces are therefore rendered as a compact
 * two-line chat block in the {@code display=title} fallback mode:</p>
 * <ul>
 *   <li>line 1 = coloured title {@code [ Register ]}/{@code [ Login ]} + subtitle (command only,
 *       no seconds) - coloured brackets/title, command in cyan bold / args gray;</li>
 *   <li>line 2 = the actionbar content {@code Time left: Ns · Attempts left: N} (gray labels,
 *       gold bold numbers), localised through {@code unilogin.reminder.actionbar}.</li>
 * </ul>
 *
 * <p>Per-second countdown and native {@code ClearTitles}/overlay semantics do not exist on
 * 1.6.4; the compact block is refreshed at the configured reminder interval, immediately
 * after a failed password (real attempts 3 to 2 to 1) and immediately on a late client
 * locale change. This is documented as a capability limitation and never described as a
 * native title/actionbar.</p>
 *
 * <p>Pure Java (no Minecraft/Forge types) so it is covered by unit tests.</p>
 */
public final class LegacyReminder {

    /** Legacy chat code for gold + bold (brackets). */
    private static final String GOLD_BOLD = "\u00a76\u00a7l";

    private LegacyReminder() {
    }

    /**
     * Returns the two legacy-formatted chat lines for the compact reminder block.
     *
     * @param form      {@link Frames#FORM_REGISTER} or {@link Frames#FORM_LOGIN}
     * @param seconds   remaining auth timeout seconds (already rounded up, clamped at 0)
     * @param attempts  authoritative remaining attempts from the server session
     */
    public static String[] compactLines(I18n i18n, String locale, int form, int seconds, int attempts) {
        boolean register = form == Frames.FORM_REGISTER;
        String titleKey = register ? "unilogin.reminder.title.register" : "unilogin.reminder.title.login";
        String subKey = register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login";
        String title = I18n.stripFormatting(i18n.raw(locale, titleKey));
        String subtitle = toLegacy(i18n.render(locale, subKey,
                new HashMap<String, String>(), false));
        // Coloured [ Title ] with a bold aqua title word and gold brackets. Chat text cannot do a
        // native pixel gradient; this is the closest legacy-font equivalent. The title word stays
        // contiguous so the localised title remains easy to read/search.
        String line1 = GOLD_BOLD + "[" + "\u00a7r " + "\u00a7b\u00a7l" + title + "\u00a7r "
                + GOLD_BOLD + "]" + "\u00a7r  " + subtitle;

        Map<String, String> ph = new HashMap<String, String>();
        ph.put("seconds", Integer.toString(Math.max(0, seconds)));
        ph.put("attempts", Integer.toString(Math.max(0, attempts)));
        String line2 = toLegacy(i18n.render(locale, "unilogin.reminder.actionbar", ph, false));
        return new String[] { line1, line2 };
    }

    /**
     * Flatten the I18n span model into legacy {@code §} codes. 1.6.4's
     * {@code ChatMessageComponent.toJson()} (used by Packet3Chat) does not serialise the
     * structured style fields, so the contract's 1.6.4 rule applies: styles become legacy
     * codes interpreted by the vanilla font renderer. Clickable spans (not supported by
     * 1.6.4) degrade to {@code label (/command)}.
     */
    public static String toLegacy(I18n.Message m) {
        StringBuilder sb = new StringBuilder();
        for (I18n.Span sp : m.spans) {
            StringBuilder codes = new StringBuilder();
            if (sp.color != null) {
                char c = colorCode(sp.color);
                if (c != 0) {
                    codes.append('\u00a7').append(c);
                }
            }
            if (sp.bold) codes.append("\u00a7l");
            if (sp.italic) codes.append("\u00a7o");
            if (sp.underline) codes.append("\u00a7n");
            if (sp.strikethrough) codes.append("\u00a7m");
            if (sp.obfuscated) codes.append("\u00a7k");
            sb.append(codes);
            sb.append(sp.text);
            if (sp.clickCommand != null) {
                sb.append(" (").append(sp.clickCommand).append(')');
            }
            if (codes.length() > 0) {
                sb.append("\u00a7r");
            }
        }
        return sb.toString();
    }

    private static char colorCode(String name) {
        if ("black".equals(name)) return '0';
        if ("dark_blue".equals(name)) return '1';
        if ("dark_green".equals(name)) return '2';
        if ("dark_aqua".equals(name)) return '3';
        if ("dark_red".equals(name)) return '4';
        if ("dark_purple".equals(name)) return '5';
        if ("gold".equals(name)) return '6';
        if ("gray".equals(name)) return '7';
        if ("dark_gray".equals(name)) return '8';
        if ("blue".equals(name)) return '9';
        if ("green".equals(name)) return 'a';
        if ("aqua".equals(name)) return 'b';
        if ("red".equals(name)) return 'c';
        if ("light_purple".equals(name)) return 'd';
        if ("yellow".equals(name)) return 'e';
        if ("white".equals(name)) return 'f';
        return 0;
    }
}
