package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.protocol.Protocol;

/**
 * Pure decisions for {@code ui.loginMode} and {@code ui.chatLogin.*} (LOGIN_MODE_SPEC).
 *
 * <ul>
 *   <li>{@code AUTO} keeps the historical client-preference behaviour; forced {@code GUI} /
 *       {@code CHAT} ignore the client preference and report {@code SERVER_DEFAULT}.</li>
 *   <li>{@code chatLogin.*} only applies while {@code loginMode=CHAT}, the session is actually in
 *       CHAT mode and the protocol is compatible; {@code AUTO}/{@code GUI} and incompatible
 *       protocol fallbacks stay on the legacy {@code protocol.chatReminderDisplay} behaviour.</li>
 * </ul>
 */
public final class LoginModePolicy {
    public static final String AUTO = "AUTO";
    public static final String GUI = "GUI";
    public static final String CHAT = "CHAT";
    public static final int REASON_CLIENT_HELLO = 1;
    public static final int REASON_CLIENT_MODE_SWITCH = 2;
    public static final int REASON_SERVER_DEFAULT = 4;
    public static final int OPEN_GUI_INITIAL = 0;
    public static final int OPEN_GUI_CLIENT_REQUEST = 2;
    public static final int TITLE_TEXT_MAX = 128;
    public static final int CHAT_TEXT_MAX = 256;

    private static final String TITLE_FALLBACK_STYLE = "&6&l";

    private LoginModePolicy() {
    }

    public static String normalizeLoginMode(String raw) {
        return raw == null ? AUTO : raw.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public static boolean isValidLoginMode(String raw) {
        String n = normalizeLoginMode(raw);
        return AUTO.equals(n) || GUI.equals(n) || CHAT.equals(n);
    }

    public static boolean guiForced(String loginMode) {
        return GUI.equals(normalizeLoginMode(loginMode));
    }

    public static boolean chatForced(String loginMode) {
        return CHAT.equals(normalizeLoginMode(loginMode));
    }

    /** 0 for AUTO, otherwise the server-enforced {@link Protocol#MODE_GUI}/{@link Protocol#MODE_CHAT}. */
    public static int forcedMode(String loginMode) {
        String n = normalizeLoginMode(loginMode);
        if (GUI.equals(n)) {
            return Protocol.MODE_GUI;
        }
        if (CHAT.equals(n)) {
            return Protocol.MODE_CHAT;
        }
        return 0;
    }

    /**
     * Effective mode for a compatible client. AUTO: pref 0 -> defaultUiMode, pref 1 -> GUI,
     * anything else -> CHAT (protocol validation already limits pref to 0/1/2). Forced modes ignore
     * the preferred mode.
     */
    public static int resolveMode(String loginMode, int preferredUiMode, boolean guiDefault) {
        int forced = forcedMode(loginMode);
        if (forced != 0) {
            return forced;
        }
        if (preferredUiMode == 0) {
            return guiDefault ? Protocol.MODE_GUI : Protocol.MODE_CHAT;
        }
        return preferredUiMode == 1 ? Protocol.MODE_GUI : Protocol.MODE_CHAT;
    }

    /** ModeState reason for the initial ClientHello reply. */
    public static int entryReason(String loginMode, int preferredUiMode) {
        if (forcedMode(loginMode) != 0) {
            return REASON_SERVER_DEFAULT;
        }
        return preferredUiMode == 0 ? REASON_SERVER_DEFAULT : REASON_CLIENT_HELLO;
    }

    /**
     * Effective mode at ClientHello. A client without hello / incompatible protocol always falls
     * back to CHAT (legacy grace / mismatch behaviour).
     */
    public static int helloMode(String loginMode, boolean compatible, int preferredUiMode, boolean guiDefault) {
        return compatible ? resolveMode(loginMode, preferredUiMode, guiDefault) : Protocol.MODE_CHAT;
    }

    public static int helloReason(String loginMode, boolean compatible, int preferredUiMode) {
        return compatible ? entryReason(loginMode, preferredUiMode) : REASON_SERVER_DEFAULT;
    }

    /** Challenge.defaultUiMode: the forced mode, else defaultUiMode. */
    public static int challengeDefaultMode(String loginMode, boolean guiDefault) {
        int forced = forcedMode(loginMode);
        return forced != 0 ? forced : (guiDefault ? Protocol.MODE_GUI : Protocol.MODE_CHAT);
    }

    /** /login gui and /unilogin gui share one helper: forced CHAT always rejects with the new line. */
    public static boolean commandGuiDisabled(String loginMode) {
        return chatForced(loginMode);
    }

    /**
     * Built-in chat guide/reminder lines carry a clickable [Window login] {guiButton}. Forced CHAT
     * disables GUI login, so the button must be empty there (AUTO/GUI keep it).
     */
    public static boolean chatGuideButtonEnabled(String loginMode) {
        return !chatForced(loginMode);
    }

    /** ModeSwitch request verdict. AUTO allows both directions; forced modes only their own mode. */
    public static boolean modeSwitchAllowed(String loginMode, int requestedMode) {
        if (requestedMode != Protocol.MODE_GUI && requestedMode != Protocol.MODE_CHAT) {
            return false;
        }
        if (guiForced(loginMode)) {
            return requestedMode == Protocol.MODE_GUI;
        }
        if (chatForced(loginMode)) {
            return requestedMode == Protocol.MODE_CHAT;
        }
        return true;
    }

    /**
     * Whether the new independent chatLogin title/chat channels govern this session. Applies to
     * unauthenticated CHAT sessions of forced-CHAT servers, including no-hello grace fallback; the
     * protocol-mismatch fallback stays on the legacy display policy.
     */
    public static boolean forcedChatChannels(String loginMode, boolean incompatible, int mode) {
        return chatForced(loginMode) && !incompatible && mode == Protocol.MODE_CHAT;
    }

    public static boolean titleOn(String loginMode, boolean showTitle, boolean incompatible, int mode) {
        return forcedChatChannels(loginMode, incompatible, mode) && showTitle;
    }

    public static boolean chatOn(String loginMode, boolean showChat, boolean incompatible, int mode) {
        return forcedChatChannels(loginMode, incompatible, mode) && showChat;
    }

    /**
     * Forced-CHAT reminder activity: title is independent of the interval; chat only participates
     * with showChat=true and interval&gt;0.
     */
    public static boolean reminderActive(String loginMode, boolean showTitle, boolean showChat,
                                         int intervalSeconds, boolean incompatible, int mode) {
        return forcedChatChannels(loginMode, incompatible, mode)
                && (showTitle || (showChat && intervalSeconds > 0));
    }

    /** serverAnnouncement rides the first chat guide; forced CHAT + showChat=false suppresses it. */
    public static boolean serverAnnouncementAllowed(String loginMode, boolean showChat) {
        return !chatForced(loginMode) || showChat;
    }

    /** Forced-CHAT chat announcement: {player} replaced, {prefix} cleared, & codes kept for rendering. */
    public static String renderAnnouncement(String template, String player) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player).replace("{prefix}", "");
    }

    /** True only for an ordinary forced-CHAT session whose first guide should carry the announcement. */
    public static boolean shouldSendForcedAnnouncement(String loginMode, boolean incompatible, int mode,
                                                       boolean showChat, boolean alreadySent) {
        return forcedChatChannels(loginMode, incompatible, mode) && showChat && !alreadySent;
    }

    /** Custom title/chat text validation: length limit + no CR/LF/control chars (spec §1). */
    public static boolean validCustomText(String raw, int maxLength) {
        if (raw == null) {
            return true;
        }
        if (raw.length() > maxLength) {
            return false;
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\r' || c == '\n' || c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    public static boolean hasFormattingCode(String text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i + 1 < text.length(); i++) {
            if (text.charAt(i) == '&' && isFormatCode(text.charAt(i + 1))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFormatCode(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'k' && c <= 'o') || c == 'r'
                || (c >= 'A' && c <= 'F') || (c >= 'K' && c <= 'O') || c == 'R';
    }

    /** titleText replaces only {player}; every other {placeholder} and & code stays literal. */
    public static String renderTitleText(String template, String player) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player);
    }

    /**
     * Custom main title rendered from titleText. No automatic brackets; if the text carries no
     * formatting code at all, prefix the existing gold-bold title style ({@code &6&l}) so a custom
     * title stays visible and close to the built-in [ Login ] look.
     */
    public static String titleTemplateForRender(String template, String player) {
        String rendered = renderTitleText(template, player);
        if (rendered.isEmpty() || hasFormattingCode(rendered)) {
            return rendered;
        }
        return TITLE_FALLBACK_STYLE + rendered;
    }

    /** chatText replaces player/seconds/attempts/min/max; unknown placeholders stay literal. */
    public static String renderChatText(String template, String player, int seconds, int attempts, int min, int max) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template
                .replace("{player}", player == null ? "" : player)
                .replace("{seconds}", Integer.toString(seconds))
                .replace("{attempts}", Integer.toString(attempts))
                .replace("{min}", Integer.toString(min))
                .replace("{max}", Integer.toString(max));
    }
}
