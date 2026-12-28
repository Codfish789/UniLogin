package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Protocol;

/**
 * Pure server-side login-presentation policy for {@code ui.loginMode} and the forced-CHAT
 * title/chat channels ({@code ui.chatLogin}). No Minecraft types so every matrix can be unit-tested.
 */
public final class LoginModePolicy {
    public static final String MODE_AUTO = "AUTO";
    public static final String MODE_GUI = "GUI";
    public static final String MODE_CHAT = "CHAT";

    private LoginModePolicy() {
    }

    /** Trims + upper-cases a configured login mode; anything outside AUTO/GUI/CHAT becomes AUTO. */
    public static String normalizeLoginMode(String raw) {
        if (raw == null) {
            return MODE_AUTO;
        }
        String norm = raw.trim().toUpperCase(java.util.Locale.ROOT);
        if (MODE_GUI.equals(norm) || MODE_CHAT.equals(norm)) {
            return norm;
        }
        return MODE_AUTO;
    }

    public static boolean forcedGui(String loginMode) {
        return MODE_GUI.equals(normalizeLoginMode(loginMode));
    }

    public static boolean forcedChat(String loginMode) {
        return MODE_CHAT.equals(normalizeLoginMode(loginMode));
    }

    public static boolean forced(String loginMode) {
        return forcedGui(loginMode) || forcedChat(loginMode);
    }

    /**
     * Effective UI mode for a compatible ClientHello: forced modes ignore the client preference,
     * AUTO keeps the legacy preference/default logic.
     */
    public static int helloMode(String loginMode, int preferredUiMode, boolean defaultUiIsGui) {
        String mode = normalizeLoginMode(loginMode);
        if (MODE_GUI.equals(mode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (MODE_CHAT.equals(mode)) {
            return Protocol.UI_MODE_CHAT;
        }
        if (preferredUiMode == 0) {
            return defaultUiIsGui ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
        }
        return preferredUiMode == 1 ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
    }

    /** ModeState reason for the first ClientHello. */
    public static int helloModeReason(String loginMode, int preferredUiMode) {
        if (forced(loginMode)) {
            return Protocol.REASON_SERVER_DEFAULT;
        }
        return preferredUiMode == 0 ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_CLIENT_HELLO;
    }

    /** Challenge.defaultUiMode: forced mode wins, AUTO uses ui.defaultUiMode. */
    public static int challengeDefaultUiMode(String loginMode, boolean defaultUiIsGui) {
        String mode = normalizeLoginMode(loginMode);
        if (MODE_GUI.equals(mode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (MODE_CHAT.equals(mode)) {
            return Protocol.UI_MODE_CHAT;
        }
        return defaultUiIsGui ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
    }

    /** Duplicate ClientHello resends the effective mode; forced modes return the forced value. */
    public static int duplicateHelloMode(String loginMode, int currentMode, boolean clientCompatible,
                                         boolean defaultUiIsGui) {
        String mode = normalizeLoginMode(loginMode);
        if (MODE_GUI.equals(mode)) {
            return Protocol.UI_MODE_GUI;
        }
        if (MODE_CHAT.equals(mode)) {
            return Protocol.UI_MODE_CHAT;
        }
        return currentMode == Protocol.UI_MODE_GUI && clientCompatible
                ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
    }

    public static int duplicateHelloReason(String loginMode) {
        return forced(loginMode) ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_CLIENT_HELLO;
    }

    /**
     * Whether ModeSwitch may be honoured. Forced GUI rejects a request for CHAT; forced CHAT rejects
     * a request for GUI; AUTO keeps the existing behaviour.
     */
    public static boolean modeSwitchAllowed(String loginMode, int requestedMode) {
        if (requestedMode == Protocol.UI_MODE_CHAT) {
            return !forcedGui(loginMode);
        }
        if (requestedMode == Protocol.UI_MODE_GUI) {
            return !forcedChat(loginMode);
        }
        return false;
    }

    /** `/login gui` and `/unilogin gui` are refused only when the server forces CHAT. */
    public static boolean guiCommandAllowed(String loginMode) {
        return !forcedChat(loginMode);
    }

    /**
     * Initial mode after a relock (/logout, /unregister): AUTO keeps the previous mode; GUI/CHAT
     * force their mode for compatible clients; incompatible/no-hello sessions fall back to 0.
     */
    public static int reauthMode(String loginMode, int previousMode, boolean hello, boolean clientCompatible,
                                 boolean incompatible, boolean defaultUiIsGui) {
        String mode = normalizeLoginMode(loginMode);
        boolean compatible = hello && clientCompatible && !incompatible;
        if (MODE_GUI.equals(mode)) {
            return compatible ? Protocol.UI_MODE_GUI : 0;
        }
        if (MODE_CHAT.equals(mode)) {
            return compatible ? Protocol.UI_MODE_CHAT : 0;
        }
        if (!hello) {
            return 0;
        }
        if (previousMode == Protocol.UI_MODE_GUI || previousMode == Protocol.UI_MODE_CHAT) {
            return previousMode;
        }
        return defaultUiIsGui ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
    }

    /**
     * Forced-CHAT title/chat channels apply only when loginMode=CHAT, the session is in CHAT mode,
     * and the protocol is compatible (incompatible sessions stay legacy).
     */
    public static boolean forcedChatChannels(String loginMode, int sessionMode, boolean incompatible) {
        return forcedChat(loginMode) && sessionMode == Protocol.UI_MODE_CHAT && !incompatible;
    }

    public static boolean titleOn(String loginMode, int sessionMode, boolean incompatible, boolean showTitle) {
        return forcedChatChannels(loginMode, sessionMode, incompatible) && showTitle;
    }

    public static boolean chatOn(String loginMode, int sessionMode, boolean incompatible, boolean showChat) {
        return forcedChatChannels(loginMode, sessionMode, incompatible) && showChat;
    }

    /** Forced-CHAT reminderActive = titleOn || (chatOn && interval > 0); legacy modes return false. */
    public static boolean reminderActive(String loginMode, int sessionMode, boolean incompatible,
                                         boolean showTitle, boolean showChat, int intervalSeconds) {
        return forcedChatChannels(loginMode, sessionMode, incompatible)
                && (showTitle || (showChat && intervalSeconds > 0));
    }

    /** Replaces only {@code {player}} in titleText; unknown placeholders and &amp; codes stay literal. */
    public static String renderTitle(String template, String player) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return replace(template, player == null ? "" : player, null, null, null, null);
    }

    /**
     * Renders language.serverAnnouncement for the forced-CHAT chat line: replaces {player} and
     * removes {prefix}; unknown placeholders and &amp; colour codes stay literal.
     */
    public static String renderAnnouncement(String template, String player) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return template.replace("{prefix}", "").replace("{player}", player == null ? "" : player);
    }

    /**
     * Replaces the documented chatText placeholders; unknown {tokens} and &amp; colour codes remain
     * literal. Inserted values are not re-scanned for placeholders.
     */
    public static String renderChat(String template, String player, int seconds, int attempts, int min, int max) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return replace(template, player == null ? "" : player, String.valueOf(seconds),
                String.valueOf(attempts), String.valueOf(min), String.valueOf(max));
    }

    private static String replace(String template, String player, String seconds, String attempts,
                                  String min, String max) {
        StringBuilder out = new StringBuilder(template.length() + 16);
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            if (c == '{') {
                int end = template.indexOf('}', i + 1);
                if (end > i) {
                    String token = template.substring(i + 1, end);
                    String value = null;
                    if ("player".equals(token)) {
                        value = player;
                    } else if (seconds != null && "seconds".equals(token)) {
                        value = seconds;
                    } else if (attempts != null && "attempts".equals(token)) {
                        value = attempts;
                    } else if (min != null && "min".equals(token)) {
                        value = min;
                    } else if (max != null && "max".equals(token)) {
                        value = max;
                    }
                    if (value != null) {
                        out.append(value);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /**
     * Applies the standard [UniLogin] chat prefix unless the rendered template already starts with
     * it (formatting codes ignored when detecting the prefix).
     */
    public static String applyChatPrefix(String rendered, String prefixLegacy) {
        if (rendered == null || rendered.isEmpty()) {
            return "";
        }
        if (I18n.stripFormatting(rendered).startsWith("[UniLogin]")) {
            return rendered;
        }
        return (prefixLegacy == null ? "" : prefixLegacy) + rendered;
    }
}
