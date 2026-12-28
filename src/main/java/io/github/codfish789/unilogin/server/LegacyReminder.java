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
 *   <li>line 1 = vanilla {@code [UniLogin]} prefix + title {@code [ Register ]}/{@code [ Login ]}
 *       (whole string gold bold) + command-only subtitle ({@code &b} command / {@code &7} args,
 *       non-bold, no seconds);</li>
 *   <li>line 2 = the actionbar content {@code Time left: Ns · Attempts left: N} (gray labels,
 *       gold numbers, non-bold), localised through {@code unilogin.reminder.actionbar}.</li>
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
        return compactLines(i18n, locale, form, seconds, attempts, null);
    }

    /**
     * Overload used by forced CHAT (ui.loginMode=CHAT): {@code customTitleLegacy} replaces
     * only the title segment of line 1 (already rendered &amp; colour codes converted to
     * legacy § codes; no automatic brackets). The command subtitle on line 1 and the
     * Time left/Attempts line 2 stay built-in/localised.
     */
    public static String[] compactLines(I18n i18n, String locale, int form, int seconds, int attempts,
                                        String customTitleLegacy) {
        boolean register = form == Frames.FORM_REGISTER;
        String titleKey = register ? "unilogin.reminder.title.register" : "unilogin.reminder.title.login";
        String subKey = register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login";
        String title = I18n.stripFormatting(i18n.raw(locale, titleKey));
        String subtitle = toLegacy(i18n.render(locale, subKey,
                new HashMap<String, String>(), false));
        // Vanilla UI v2: the maximum title is one gold+bold string [ Register ] / [ Login ];
        // chat text cannot do a native pixel gradient (the old aqua title word is gone).
        // The command subtitle is non-bold (&b command, &7 args) from the i18n template.
        String line1;
        if (customTitleLegacy != null && !customTitleLegacy.isEmpty()) {
            line1 = customTitleLegacy + "\u00a7r  " + subtitle;
        } else {
            line1 = GOLD_BOLD + "[" + " " + title + " " + "]" + "\u00a7r  " + subtitle;
        }
        // Player-facing chat line: auto-add the vanilla [UniLogin] prefix when missing and
        // never duplicate one.
        line1 = withChatPrefix(i18n, locale, line1);

        Map<String, String> ph = new HashMap<String, String>();
        ph.put("seconds", Integer.toString(Math.max(0, seconds)));
        ph.put("attempts", Integer.toString(Math.max(0, attempts)));
        String line2 = toLegacy(i18n.render(locale, "unilogin.reminder.actionbar", ph, false));
        return new String[] { line1, line2 };
    }

    /**
     * Vanilla UI v2 prefix guarantee for already-rendered legacy (§) chat text (e.g. the
     * compact reminder's first line): if the plain text does not already start with
     * {@code [UniLogin]}, prepend the original legacy prefix from {@code unilogin.chat.prefix}.
     * Used only for player-facing chat lines; console/log output never goes through here.
     */
    public static String withChatPrefix(I18n i18n, String locale, String legacyText) {
        if (legacyText == null || legacyText.isEmpty()) {
            return legacyText;
        }
        if (legacyText.replaceAll("\u00a7.", "").startsWith("[UniLogin]")) {
            return legacyText;
        }
        String prefix = toLegacy(i18n.render(locale, "unilogin.chat.prefix",
                new HashMap<String, String>(), false));
        return prefix + legacyText;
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
