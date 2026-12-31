package io.github.codfish789.unilogin.core;

import java.util.Locale;

/**
 * Pure policy for the server-enforced login presentation mode and the chat-mode
 * title/chat channels (ui.loginMode + ui.chatLogin). No Minecraft/Forge types so the
 * same decisions are covered by unit tests.
 *
 * <p>MODE/REASON numeric values mirror {@code AuthSession.MODE_*} and
 * {@code Frames.UI_*}/{@code Frames.REASON_*} (wire values are intentionally unchanged).</p>
 */
public final class LoginModePolicy {

    public static final String AUTO = "AUTO";
    public static final String GUI = "GUI";
    public static final String CHAT = "CHAT";

    public static final int MODE_GUI = 1;
    public static final int MODE_CHAT = 2;
    public static final int UI_GUI = 1;
    public static final int UI_CHAT = 2;
    public static final int REASON_CLIENT_HELLO = 1;
    public static final int REASON_SERVER_DEFAULT = 4;

    /**
     * Challenge.welcome (the legacy serverAnnouncement channel, used by AUTO/GUI and by the
     * protocol-incompatible legacy chat fallback) stays enabled for AUTO/GUI and for
     * incompatible sessions even when ui.loginMode=CHAT. Forced CHAT on a compatible session
     * delivers serverAnnouncement only through the first chat guide (showChat), so its
     * Challenge.welcome stays empty. showChat does not change this branch decision.
     */
    public static boolean challengeWelcomeAllowed(String loginMode, boolean showChat, boolean incompatible) {
        return !isForcedChat(loginMode) || incompatible;
    }
    private LoginModePolicy() {
    }

    /** Normalizes a configured login mode; invalid/null falls back to AUTO. */
    public static String normalizeLoginMode(String raw) {
        if (raw == null) {
            return AUTO;
        }
        String t = raw.trim().toUpperCase(Locale.ROOT);
        return (GUI.equals(t) || CHAT.equals(t)) ? t : AUTO;
    }

    /** True only for AUTO/GUI/CHAT after trim + uppercase. */
    public static boolean isValidLoginMode(String raw) {
        if (raw == null) {
            return false;
        }
        String t = raw.trim().toUpperCase(Locale.ROOT);
        return AUTO.equals(t) || GUI.equals(t) || CHAT.equals(t);
    }

    public static boolean isForcedGui(String loginMode) {
        return GUI.equals(normalizeLoginMode(loginMode));
    }

    public static boolean isForcedChat(String loginMode) {
        return CHAT.equals(normalizeLoginMode(loginMode));
    }

    /**
     * First ClientHello selection. AUTO respects the remembered client preference and then
     * ui.defaultUiMode; forced GUI/CHAT ignore the preference; no compatible client falls
     * back to CHAT in every mode.
     */
    public static int selectHelloMode(String loginMode, int preferredUiMode, String defaultUiMode,
                                      boolean compatible) {
        if (!compatible) {
            return MODE_CHAT;
        }
        if (isForcedGui(loginMode)) {
            return MODE_GUI;
        }
        if (isForcedChat(loginMode)) {
            return MODE_CHAT;
        }
        if (preferredUiMode == 1) {
            return MODE_GUI;
        }
        if (preferredUiMode == 2) {
            return MODE_CHAT;
        }
        return "CHAT".equalsIgnoreCase(defaultUiMode == null ? "" : defaultUiMode.trim())
                ? MODE_CHAT : MODE_GUI;
    }

    /** Reason for the first hello ModeState: forced modes always SERVER_DEFAULT, AUTO keeps existing. */
    public static int helloModeReason(String loginMode, int preferredUiMode) {
        if (isForcedGui(loginMode) || isForcedChat(loginMode)) {
            return REASON_SERVER_DEFAULT;
        }
        return preferredUiMode == 0 ? REASON_SERVER_DEFAULT : REASON_CLIENT_HELLO;
    }

    /** Duplicate ClientHello resends the current mode; forced modes use SERVER_DEFAULT. */
    public static int duplicateHelloMode(String loginMode, int currentMode, int preferredUiMode,
                                         String defaultUiMode, boolean compatible) {
        if (isForcedGui(loginMode)) {
            return MODE_GUI;
        }
        if (isForcedChat(loginMode)) {
            return MODE_CHAT;
        }
        if (currentMode == MODE_GUI || currentMode == MODE_CHAT) {
            return currentMode;
        }
        return selectHelloMode(loginMode, preferredUiMode, defaultUiMode, compatible);
    }

    public static int duplicateHelloReason(String loginMode) {
        return (isForcedGui(loginMode) || isForcedChat(loginMode))
                ? REASON_SERVER_DEFAULT : REASON_CLIENT_HELLO;
    }

    /** Challenge.defaultUiMode: forced mode wins, AUTO uses ui.defaultUiMode. */
    public static int challengeDefaultUiMode(String loginMode, String defaultUiMode) {
        if (isForcedGui(loginMode)) {
            return UI_GUI;
        }
        if (isForcedChat(loginMode)) {
            return UI_CHAT;
        }
        return "CHAT".equalsIgnoreCase(defaultUiMode == null ? "" : defaultUiMode.trim())
                ? UI_CHAT : UI_GUI;
    }

    /** ModeSwitch request matrix: forced GUI rejects CHAT; forced CHAT rejects GUI; AUTO allows both. */
    public static boolean modeSwitchAllowed(String loginMode, int requestedUiMode) {
        if (requestedUiMode == UI_CHAT) {
            return !isForcedGui(loginMode);
        }
        if (requestedUiMode == UI_GUI) {
            return !isForcedChat(loginMode);
        }
        return false;
    }

    /** /login gui, /unilogin gui and aliases are rejected only when CHAT is forced. */
    public static boolean guiCommandDisabled(String loginMode) {
        return isForcedChat(loginMode);
    }

    /** Title channel in forced CHAT is independent of chatReminderDisplay and interval. */
    public static boolean chatTitleOn(String loginMode, boolean showTitle) {
        return isForcedChat(loginMode) && showTitle;
    }

    /** Chat channel in forced CHAT. */
    public static boolean chatChatOn(String loginMode, boolean showChat) {
        return isForcedChat(loginMode) && showChat;
    }

    /** reminderActive in forced CHAT = titleOn || (chatOn && interval > 0). */
    public static boolean chatReminderActive(String loginMode, boolean showTitle, boolean showChat,
                                             int intervalSeconds) {
        if (!isForcedChat(loginMode)) {
            return false;
        }
        return showTitle || (showChat && intervalSeconds > 0);
    }

    /** Periodic chat reminders are driven only by showChat + interval in forced CHAT. */
    public static boolean chatPeriodicReminder(String loginMode, boolean showChat, int intervalSeconds) {
        return isForcedChat(loginMode) && showChat && intervalSeconds > 0;
    }

    /** Title custom text: only {player} is substituted; other {tokens} remain literal. */
    public static String renderTitleText(String template, String player) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player);
    }

    /**
     * Chat custom text: substitutes {player}, {seconds}, {attempts}, {min}, {max}; unknown
     * {tokens} remain literal and & colour codes are preserved for the renderer.
     */
    public static String renderChatText(String template, String player, int seconds, int attempts,
                                        int min, int max) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template.replace("{player}", player == null ? "" : player)
                .replace("{seconds}", Integer.toString(Math.max(0, seconds)))
                .replace("{attempts}", Integer.toString(Math.max(0, attempts)))
                .replace("{min}", Integer.toString(min))
                .replace("{max}", Integer.toString(max));
    }
}
