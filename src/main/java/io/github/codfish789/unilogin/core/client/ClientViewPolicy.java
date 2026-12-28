package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;

/**
 * Pure UX/state policy for the Fabric authentication GUI and chat guide (no Minecraft types).
 *
 * <p>Fixes from the user's preview playtest (task-34):
 * <ul>
 *   <li>the heading is the form name (Login / Register), never the product name;</li>
 *   <li>the countdown is derived from the overall authDeadline and must not restart on Challenge
 *       rotation; ModeState/OpenGui remaining-time snapshots may only pull the deadline earlier;</li>
 *   <li>remaining attempts are shown on the LOGIN form only and only when the server sent a real
 *       count (not 0xFF/unknown);</li>
 *   <li>switching to chat on an unregistered (REGISTER) form must send the /register guide, never
 *       the /login guide.</li>
 * </ul>
 */
public final class ClientViewPolicy {
    private ClientViewPolicy() {
    }

    /** Localized heading key for the current auth form (set-password is reserved for future form 3). */
    public static String headingKey(int form) {
        if (form == ProtocolConstants.FORM_REGISTER) {
            return "unilogin.gui.title.register";
        }
        return "unilogin.gui.title.login";
    }

    /**
     * Remaining attempts are shown on BOTH Login and Register when the server provides a real count:
     * Register failures share the per-connection failure budget with Login failures (HARDENING §1 /
     * RegisterFailurePolicy), so the Register form must surface the same remaining count. Unknown
     * (0xFF) / out-of-range values still hide the attempts segment.
     */
    public static boolean showAttempts(int form, int remainingAttempts) {
        return (form == ProtocolConstants.FORM_LOGIN || form == ProtocolConstants.FORM_REGISTER)
                && remainingAttempts >= 0 && remainingAttempts <= 254 && remainingAttempts != 0xFF;
    }

    /**
     * Overall authentication deadline policy: adopt {@code now + remainingSeconds} when there is no
     * live deadline (initial Challenge / REAUTH / expired), otherwise take the earlier of the
     * existing deadline and the server snapshot. A rotated Challenge (same episode, remaining time
     * in its payload) therefore never extends/resets the displayed countdown, while an authoritative
     * ModeState/OpenGui snapshot can pull a drifted deadline earlier.
     */
    public static long adoptOrClampDeadline(long currentDeadlineMillis, long nowMillis, int remainingSeconds) {
        int sec = Math.max(0, Math.min(3600, remainingSeconds));
        long candidate = nowMillis + sec * 1000L;
        if (currentDeadlineMillis <= nowMillis) {
            return candidate;
        }
        return Math.min(currentDeadlineMillis, candidate);
    }

    /**
     * Chat guide key selection. On the REGISTER form the /register guide is always used — also when
     * the player switches from the GUI to chat commands; /login guides are only for the LOGIN form.
     */
    public static String chatGuideKey(boolean chatModeSwitch, boolean registerForm) {
        if (registerForm) {
            return "unilogin.chat.guide.register";
        }
        return chatModeSwitch ? "unilogin.chat.guide.chatMode" : "unilogin.chat.guide.login";
    }

    // ------------------------------------------------------------------ task-36 additions

    /**
     * Client-side local interaction lock (attack / block breaking / item use / placement / entity
     * interaction). Only active on a UniLogin-protected server while awaiting authentication:
     * {@code authPending} is set when a Challenge was accepted for this connection, so exempt /
     * auto-login / singleplayer / other-server sessions (no accepted Challenge) are never blocked.
     * Cleared on authentication success, incompatibility, kick or connection reset.
     */
    public static boolean interactionLocked(boolean authPending, boolean authenticated, boolean incompatible,
                                            boolean kickPending) {
        return authPending && !authenticated && !incompatible && !kickPending;
    }

    /** Repeated chat reminders are opt-in: the default interval 0 sends the first guide once only. */
    public static boolean reminderEnabled(int intervalSeconds) {
        return intervalSeconds > 0;
    }

    /**
     * task-38: where periodic reminders are shown. Explicit "chat" (case-insensitive, trimmed)
     * selects chat messages; everything else — including "title", missing or invalid values —
     * uses the default title/subtitle display.
     */
    public static boolean reminderUsesTitle(String display) {
        return display == null || !"chat".equalsIgnoreCase(display.trim());
    }

    /** task-40: title display + reminders enabled (interval &gt; 0) = persistent title mode. */
    public static boolean persistentTitleEnabled(String display, int intervalSeconds) {
        return reminderUsesTitle(display) && intervalSeconds > 0;
    }

    /** How much chat feedback a /logout relock produces (task-36: at most one short line). */
    public enum LogoutChat {
        /** Compatible GUI-mode client: the GUI reopens; no chat logout line. */
        NONE,
        /** Compatible CHAT-mode client: one short line + clickable [Window login] button. */
        WINDOW_BUTTON,
        /** No compatible client (vanilla / no hello): one short line + /login usage hint. */
        COMMAND_HINT
    }

    public static LogoutChat logoutChat(boolean clientCompatible, boolean guiMode) {
        if (clientCompatible) {
            return guiMode ? LogoutChat.NONE : LogoutChat.WINDOW_BUTTON;
        }
        return LogoutChat.COMMAND_HINT;
    }

    /** One-line green chat confirmation after a successful authentication (GUI / auto paths). */
    public static String authSuccessChatKey(boolean registered) {
        return registered ? "unilogin.chat.register.success" : "unilogin.chat.login.success";
    }

    /**
     * GUI-safe error template key. Some server error templates carry placeholders whose values
     * are only known to the server (e.g. registration.maxAccountsPerIp for {limit} on
     * unilogin.error.register_ip_limit) and are never sent to the client. The GUI must render a
     * dedicated numeric-placeholder-free key rather than invent a number; the server keeps using
     * the original chat template.
     */
    public static String guiErrorKey(String errorKey) {
        if ("unilogin.error.register_ip_limit".equals(errorKey)) {
            return "unilogin.gui.error.register_ip_limit";
        }
        return errorKey;
    }
}
