package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.protocol.Protocol;

/**
 * Login mode configuration and behavior. pure policy for the server-specified login mode
 * (ui.loginMode = AUTO / GUI / CHAT) and the forced-CHAT title/chat display channels
 * (ui.chatLogin.showTitle/showChat/titleText/chatText). No Minecraft types.
 */
public final class LoginModePolicy {
    private LoginModePolicy() {
    }

    public static final String AUTO = "AUTO";
    public static final String GUI = "GUI";
    public static final String CHAT = "CHAT";

    public static boolean isForced(String loginMode) {
        return GUI.equals(loginMode) || CHAT.equals(loginMode);
    }

    /** Forced mode value (1 GUI / 2 CHAT) or 0 in AUTO. */
    public static int forcedMode(String loginMode) {
        if (GUI.equals(loginMode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (CHAT.equals(loginMode)) {
            return Protocol.UI_MODE_CHAT;
        }
        return 0;
    }

    public static boolean isForcedGui(String loginMode) {
        return GUI.equals(loginMode);
    }

    public static boolean isForcedChat(String loginMode) {
        return CHAT.equals(loginMode);
    }

    /**
     * Effective UI mode for a compatible ClientHello. forced modes ignore the client preference;
     * AUTO honours pref 1/2 and otherwise uses ui.defaultUiMode (GUI preferred).
     */
    public static int effectiveMode(String loginMode, String defaultUiMode, int pref) {
        if (GUI.equals(loginMode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (CHAT.equals(loginMode)) {
            return Protocol.UI_MODE_CHAT;
        }
        if (pref == Protocol.UI_MODE_GUI || pref == Protocol.UI_MODE_CHAT) {
            return pref;
        }
        return "CHAT".equals(defaultUiMode) ? Protocol.UI_MODE_CHAT : Protocol.UI_MODE_GUI;
    }

    /** ModeState reason: forced modes always SERVER_DEFAULT; AUTO: pref==0 -> SERVER_DEFAULT else CLIENT_HELLO. */
    public static int modeReason(String loginMode, int pref) {
        if (isForced(loginMode)) {
            return Protocol.REASON_SERVER_DEFAULT;
        }
        return pref == 0 ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_CLIENT_HELLO;
    }

    /** Duplicate ClientHello: forced mode + SERVER_DEFAULT; AUTO keeps current/default mode + CLIENT_HELLO. */
    public static int duplicateHelloMode(String loginMode, int currentMode, String defaultUiMode) {
        if (GUI.equals(loginMode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (CHAT.equals(loginMode)) {
            return Protocol.UI_MODE_CHAT;
        }
        if (currentMode == Protocol.UI_MODE_GUI || currentMode == Protocol.UI_MODE_CHAT) {
            return currentMode;
        }
        return "CHAT".equals(defaultUiMode) ? Protocol.UI_MODE_CHAT : Protocol.UI_MODE_GUI;
    }

    public static int duplicateHelloReason(String loginMode) {
        return isForced(loginMode) ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_CLIENT_HELLO;
    }

    /** Challenge.defaultUiMode: forced mode value; AUTO -> ui.defaultUiMode. */
    public static int challengeDefaultUiMode(String loginMode, String defaultUiMode) {
        if (GUI.equals(loginMode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (CHAT.equals(loginMode)) {
            return Protocol.UI_MODE_CHAT;
        }
        return "CHAT".equals(defaultUiMode) ? Protocol.UI_MODE_CHAT : Protocol.UI_MODE_GUI;
    }

    /** ModeSwitch outcome: forced GUI rejects CHAT and reopens GUI; forced CHAT rejects GUI; AUTO unchanged. */
    public enum SwitchAction {
        CHAT_SWITCH, GUI_OPEN, FORCE_GUI_REOPEN, FORCE_CHAT_REJECT
    }

    public static SwitchAction modeSwitch(String loginMode, int requestedMode) {
        if (requestedMode == Protocol.UI_MODE_CHAT) {
            return GUI.equals(loginMode) ? SwitchAction.FORCE_GUI_REOPEN : SwitchAction.CHAT_SWITCH;
        }
        return CHAT.equals(loginMode) ? SwitchAction.FORCE_CHAT_REJECT : SwitchAction.GUI_OPEN;
    }

    /** /login gui and /unilogin gui are rejected in forced CHAT mode. */
    public static boolean guiCommandAllowed(String loginMode) {
        return !CHAT.equals(loginMode);
    }

    /** Initial mode for a compatible client's re-auth episode (/logout, /unregister, admin relock). */
    public static int reauthMode(String loginMode, int prevMode, boolean compatible) {
        if (!compatible) {
            return 0;
        }
        if (GUI.equals(loginMode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (CHAT.equals(loginMode)) {
            return Protocol.UI_MODE_CHAT;
        }
        return prevMode == Protocol.UI_MODE_CHAT ? Protocol.UI_MODE_CHAT : Protocol.UI_MODE_GUI;
    }

    /** Forced-CHAT channel rules apply to unauthenticated CHAT sessions that are not protocol-mismatched. */
    public static boolean forcedChatChannels(String loginMode, int sessionMode, boolean incompatible) {
        return CHAT.equals(loginMode) && sessionMode == Protocol.UI_MODE_CHAT && !incompatible;
    }

    public static boolean chatTitleOn(String loginMode, boolean showTitle) {
        return CHAT.equals(loginMode) && showTitle;
    }

    public static boolean chatChatOn(String loginMode, boolean showChat) {
        return CHAT.equals(loginMode) && showChat;
    }

    /** reminderActive in forced CHAT = titleOn || (chatOn && interval>0); titleOn is independent of interval/display. */
    public static boolean chatReminderActive(String loginMode, boolean showTitle, boolean showChat, int intervalSeconds) {
        if (!CHAT.equals(loginMode)) {
            return false;
        }
        return showTitle || (showChat && intervalSeconds > 0);
    }

    /** Custom title main line: only {player} is replaced; empty template keeps the built-in title. */
    public static String titleText(String template, String player) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player);
    }

    /** Custom chat line: {player}/{seconds}/{attempts}/{min}/{max}; unknown placeholders stay literal. */
    public static String chatText(String template, String player, int seconds, int attempts, int min, int max) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player)
                .replace("{seconds}", Integer.toString(seconds))
                .replace("{attempts}", Integer.toString(attempts))
                .replace("{min}", Integer.toString(min))
                .replace("{max}", Integer.toString(max));
    }
}
