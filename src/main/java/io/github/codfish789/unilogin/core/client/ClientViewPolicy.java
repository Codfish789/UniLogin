package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.protocol.Protocol;

/**
 * Pure UX/state policy for the authentication GUI and chat guide (UX_STANDARD.md §2/§3/§4;
 * no Minecraft types so every rule is unit-testable).
 */
public final class ClientViewPolicy {
    private ClientViewPolicy() {
    }

    /** Localized heading key for the current auth form. */
    public static String headingKey(int form) {
        if (form == Protocol.FORM_REGISTER) {
            return "unilogin.gui.title.register";
        }
        return "unilogin.gui.title.login";
    }

    /**
     * Remaining attempts are shown on BOTH auth forms with a real server-provided count:
     * registration failures share the per-connection attempt budget with login failures
     * (RegisterFailurePolicy -> auth.maxFailuresPerConnection; the 3rd counted failure kicks
     * ERR_TOO_MANY_ATTEMPTS), so the Register GUI must surface the same countdown as Login.
     * 0xFF / out-of-range means no usable server count and hides the label.
     */
    public static boolean showAttempts(int form, int remainingAttempts) {
        return (form == Protocol.FORM_LOGIN || form == Protocol.FORM_REGISTER)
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

    /** Periodic reminder interval: 0 disables periodic reminders (initial guide still sent). */
    public static boolean reminderEnabled(int intervalSeconds) {
        return intervalSeconds > 0;
    }

    /**
     * Where periodic reminders are shown. Explicit "chat" (case-insensitive, trimmed) selects chat
     * messages; everything else — including "title", missing or invalid values — uses title display.
     */
    public static boolean reminderUsesTitle(String display) {
        return display == null || !"chat".equalsIgnoreCase(display.trim());
    }

    /** Persistent title mode = title display plus periodic reminders enabled (interval &gt; 0). */
    public static boolean persistentTitleEnabled(String display, int intervalSeconds) {
        return reminderUsesTitle(display) && intervalSeconds > 0;
    }

    /** How much chat feedback a /logout relock produces. */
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
     * Client-side local interaction lock (attack / block breaking / item use / placement / entity
     * interaction). Only active while a Challenge was accepted on this connection and authentication
     * is still pending; exempt / auto-login / singleplayer / other-server sessions (no accepted
     * Challenge) are never blocked. Cleared on auth success, incompatibility, kick or reset.
     */
    public static boolean interactionLocked(boolean authPending, boolean authenticated, boolean incompatible,
                                            boolean kickPending) {
        return authPending && !authenticated && !incompatible && !kickPending;
    }

    /**
     * task-157 / task-175: whether an S2C AuthResult may be accepted by the client state machine.
     * Request-based GUI/auto auth must match the pending request id (or requestId=0 proactive OK
     * with action=0, code=OK, authMethod 1..4 sent after chat-command / auto-login success).
     * A proactive OK must not carry a request id, and a non-zero request id with action=0 is not a
     * proactive OK either. Other malformed shapes are rejected earlier by ProtocolCodec.
     */
    public static boolean authResultAccepted(int action, long requestId, int code, int authMethod, long pendingId) {
        boolean proactiveOk = requestId == 0 && action == 0 && code == 0 && authMethod >= 1 && authMethod <= 4;
        if (requestId != 0 && requestId != pendingId) {
            return false;
        }
        return requestId != 0 || proactiveOk;
    }
}
