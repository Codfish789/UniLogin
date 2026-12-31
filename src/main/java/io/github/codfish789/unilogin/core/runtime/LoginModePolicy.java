package io.github.codfish789.unilogin.core.runtime;

import io.github.codfish789.unilogin.core.protocol.Protocol;

/**
 * Pure login-presentation policy for ui.loginMode + forced-CHAT title/chat channels.
 * No Minecraft or session state is touched here so the matrix is unit-testable.
 */
public final class LoginModePolicy {
    public static final String AUTO = "AUTO";
    public static final String GUI = "GUI";
    public static final String CHAT = "CHAT";

    private LoginModePolicy() {
    }

    public static boolean forced(String loginMode) {
        return GUI.equals(loginMode) || CHAT.equals(loginMode);
    }

    public static boolean guiForced(String loginMode) {
        return GUI.equals(loginMode);
    }

    public static boolean chatForced(String loginMode) {
        return CHAT.equals(loginMode);
    }

    /**
     * Initial login presentation for a compatible hello. Forced modes ignore the client pref;
     * AUTO uses preferredUiMode (1 GUI / 2 CHAT) or defaultUiMode for pref 0. Incompatible/no-hello
     * sessions fall back to CHAT.
     */
    public static int initialMode(String loginMode, String defaultUiMode, int preferredUiMode, boolean compatible) {
        if (!compatible) {
            return Protocol.UI_MODE_CHAT;
        }
        if (guiForced(loginMode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (chatForced(loginMode)) {
            return Protocol.UI_MODE_CHAT;
        }
        if (preferredUiMode == 1) {
            return Protocol.UI_MODE_GUI;
        }
        if (preferredUiMode == 2) {
            return Protocol.UI_MODE_CHAT;
        }
        return "GUI".equals(defaultUiMode) ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
    }

    /** ModeState reason: forced modes always SERVER_DEFAULT; AUTO keeps pref=0 SERVER_DEFAULT else CLIENT_HELLO. */
    public static int modeStateReason(String loginMode, int preferredUiMode) {
        if (forced(loginMode)) {
            return Protocol.REASON_SERVER_DEFAULT;
        }
        return preferredUiMode == 0 ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_CLIENT_HELLO;
    }

    /** Challenge.defaultUiMode value: forced presentation value, else defaultUiMode. */
    public static int defaultUiModeValue(String loginMode, String defaultUiMode) {
        if (guiForced(loginMode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (chatForced(loginMode)) {
            return Protocol.UI_MODE_CHAT;
        }
        return "GUI".equals(defaultUiMode) ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
    }

    /** ModeSwitch request allowed? AUTO allows both; forced modes only allow their own mode. */
    public static boolean modeSwitchAllowed(String loginMode, int requestedMode) {
        if (guiForced(loginMode)) {
            return requestedMode == Protocol.UI_MODE_GUI;
        }
        if (chatForced(loginMode)) {
            return requestedMode == Protocol.UI_MODE_CHAT;
        }
        return requestedMode == Protocol.UI_MODE_GUI || requestedMode == Protocol.UI_MODE_CHAT;
    }

    /** /login gui and /unilogin gui are rejected only when the server forces CHAT. */
    public static boolean loginGuiAllowed(String loginMode) {
        return !chatForced(loginMode);
    }

    /** Forced-CHAT title channel is independent of interval/chatReminderDisplay. */
    public static boolean chatTitleOn(String loginMode, boolean showTitle) {
        return chatForced(loginMode) && showTitle;
    }

    public static boolean chatChatOn(String loginMode, boolean showChat) {
        return chatForced(loginMode) && showChat;
    }

    /** Diagnostic reminder flag for forced CHAT: titleOn || (chatOn && interval>0). */
    public static boolean reminderActive(String loginMode, boolean showTitle, boolean showChat, int intervalSeconds) {
        return chatForced(loginMode) && (showTitle || (showChat && intervalSeconds > 0));
    }

    /** serverAnnouncement follows the first chat guide; suppressed when forced CHAT disables chat. */
    public static boolean serverAnnouncementOn(String loginMode, boolean showChat) {
        return !chatForced(loginMode) || showChat;
    }

    /** Custom title main line: only {player} is substituted; & color codes and other {x} stay literal. */
    public static String renderTitleText(String template, String player) {
        if (template == null) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player);
    }

    /** Custom chat line: substitutes the supported placeholders; unknown placeholders stay literal. */
    public static String renderChatText(String template, String player, int seconds, int attempts, int min, int max) {
        if (template == null) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player)
                .replace("{seconds}", String.valueOf(seconds))
                .replace("{attempts}", String.valueOf(attempts))
                .replace("{min}", String.valueOf(min))
                .replace("{max}", String.valueOf(max));
    }

    /**
     * Applies the standard chat prefix to a rendered custom chat line unless the rendered line
     * already starts with the [UniLogin] marker (after stripping legacy color codes).
     */
    public static String withChatPrefix(String prefixLegacy, String renderedLegacy) {
        String rendered = renderedLegacy == null ? "" : renderedLegacy;
        String plain = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(rendered).trim();
        if (plain.startsWith("[UniLogin]")) {
            return rendered;
        }
        return (prefixLegacy == null ? "" : prefixLegacy) + rendered;
    }
}
