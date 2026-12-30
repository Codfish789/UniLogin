package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.WhitelistRegex;
import io.github.codfish789.unilogin.protocol.Protocol;

/**
 * Pure UX/state policy for the authentication GUI and chat guide (UX_STANDARD §2-§4; no Minecraft
 * types):
 * <ul>
 *   <li>the heading is the form name (Login / Register), never the product name;</li>
 *   <li>the countdown is derived from the overall authDeadline and must not restart on Challenge
 *       rotation; ModeState/OpenGui remaining-time snapshots may only pull the deadline earlier;</li>
 *   <li>remaining attempts are shown on the LOGIN form only and only when the server sent a real
 *       count (not 0xFF/unknown);</li>
 *   <li>switching to chat on an unregistered (REGISTER) form sends the /register guide, never the
 *       /login guide.</li>
 * </ul>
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
     * Remaining attempts are shown on BOTH Login and Register when the server provides a real count:
     * Register failures share the per-connection failure budget with Login failures (HARDENING §1 /
     * RegisterFailurePolicy), so the Register form must surface the same remaining count. Unknown
     * (0xFF) / out-of-range values still hide the attempts segment.
     */
    public static boolean showAttempts(int form, int remainingAttempts) {
        return (form == Protocol.FORM_LOGIN || form == Protocol.FORM_REGISTER)
                && remainingAttempts >= 0 && remainingAttempts <= 254 && remainingAttempts != 0xFF;
    }

    /**
     * Overall authentication deadline policy: adopt {@code now + remainingSeconds} when there is no
     * live deadline (initial Challenge / REAUTH / expired), otherwise take the earlier of the
     * existing deadline and the server snapshot. A rotated Challenge therefore never extends/resets
     * the displayed countdown, while an authoritative ModeState/OpenGui snapshot can pull a drifted
     * deadline earlier.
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
     * Chat guide key selection. On the REGISTER form the /register guide is always used - also when
     * the player switches from the GUI to chat commands; /login guides are only for the LOGIN form.
     */
    public static String chatGuideKey(boolean chatModeSwitch, boolean registerForm) {
        if (registerForm) {
            return "unilogin.chat.guide.register";
        }
        return chatModeSwitch ? "unilogin.chat.guide.chatMode" : "unilogin.chat.guide.login";
    }

    // ------------------------------------------------------------------ interaction / reminder policy

    /**
     * Client-side local interaction lock (attack / block breaking / item use / placement / entity
     * interaction). Only active on a UniLogin-protected server while awaiting authentication:
     * {@code authPending} is set when a Challenge was accepted for this connection, so exempt /
     * auto-login / singleplayer / other-server sessions (no accepted Challenge) are never blocked.
     */
    public static boolean interactionLocked(boolean authPending, boolean authenticated, boolean incompatible,
                                            boolean kickPending) {
        return authPending && !authenticated && !incompatible && !kickPending;
    }

    /** Repeated chat reminders are enabled when the interval is &gt; 0 (default 10s). */
    public static boolean reminderEnabled(int intervalSeconds) {
        return intervalSeconds > 0;
    }

    /**
     * Where periodic reminders are shown. Explicit "chat" (case-insensitive, trimmed) selects chat
     * messages; everything else - including "title", missing or invalid values - uses the default
     * title/subtitle display.
     */
    public static boolean reminderUsesTitle(String display) {
        return display == null || !"chat".equalsIgnoreCase(display.trim());
    }

    /** Title display + reminders enabled (interval &gt; 0) = persistent title mode. */
    public static boolean persistentTitleEnabled(String display, int intervalSeconds) {
        return reminderUsesTitle(display) && intervalSeconds > 0;
    }

    /** How much chat feedback a /logout relock produces (at most one short line). */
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
     * UX review fix: a server AuthResult error (e.g. invalid_password) must stay visible across the
     * rotated Challenge the server sends right after the failed result. Returns true when the next
     * Challenge should clear the error (normal/new-episode challenge); false when it belongs to the
     * just-failed AuthResult and must be held until the next submit / form switch / episode.
     */
    public static boolean clearErrorOnChallenge(boolean preserveErrorForRotatedChallenge) {
        return !preserveErrorForRotatedChallenge;
    }

    /**
     * M-03: client-side pre-submit validation.
     * Enforces new-password policy ONLY on FORM_REGISTER; on FORM_LOGIN enforces only non-empty
     * and UTF-8 byte length <= 128 so existing accounts remain loggable after policy tightening.
     */
    public static String validateClientSubmit(int form, String username, String password, String confirm,
                                              int minLength, int maxLength, String whitelistRegex) {
        if (password == null || password.isEmpty()) {
            return "unilogin.gui.error.emptyPassword";
        }
        if (form != Protocol.FORM_REGISTER) {
            if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 128) {
                return "unilogin.error.password_too_long";
            }
            return null;
        }
        if (confirm == null || confirm.isEmpty()) {
            return "unilogin.gui.error.emptyConfirm";
        }
        if (!password.equals(confirm)) {
            return "unilogin.gui.error.confirmMismatch";
        }
        if (password.length() < minLength) {
            return "unilogin.error.password_too_short";
        }
        if (password.length() > maxLength
                || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 128) {
            return "unilogin.error.password_too_long";
        }
        for (int i = 0; i < password.length(); i++) {
            if (Protocol.HARD_CHARSET.indexOf(password.charAt(i)) < 0) {
                return "unilogin.error.password_charset";
            }
        }
        if (whitelistRegex != null && !whitelistRegex.isEmpty()
                && !WhitelistRegex.matches(WhitelistRegex.compile(whitelistRegex), password)) {
            return "unilogin.error.password_charset";
        }
        if (username != null && !username.isEmpty() && password.equalsIgnoreCase(username)) {
            return "unilogin.error.password_equals_username";
        }
        return null;
    }

    /** M-04: detects server system chat confirmations for /changepassword, /unregister, or /logout across locales. */
    public static boolean isCredentialInvalidatingChat(String plainMessage, io.github.codfish789.unilogin.core.I18n i18n) {
        if (plainMessage == null || plainMessage.isBlank() || i18n == null) {
            return false;
        }
        String normalized = io.github.codfish789.unilogin.core.I18n.stripFormatting(plainMessage).trim();
        if (normalized.isEmpty()) {
            return false;
        }
        java.util.Map<String, String> empty = java.util.Collections.emptyMap();
        for (String loc : io.github.codfish789.unilogin.core.I18n.BUILTIN_LOCALES) {
            String cp = i18n.plain(loc, "unilogin.chat.changepassword.success", empty).trim();
            if (!cp.isEmpty() && normalized.equals(cp)) {
                return true;
            }
            String unreg = i18n.plain(loc, "unilogin.chat.unregister.success", empty).trim();
            if (!unreg.isEmpty() && normalized.equals(unreg)) {
                return true;
            }
            String logout = i18n.plain(loc, "unilogin.chat.logout.success", empty).trim();
            if (!logout.isEmpty() && (normalized.equals(logout) || normalized.startsWith(logout + " "))) {
                return true;
            }
        }
        return false;
    }

    /** Inspect only the command name. Never retain the argument string. */
    public static boolean invalidatesRememberedPassword(String command) {
        if (command == null) {
            return false;
        }
        int start = command.startsWith("/") ? 1 : 0;
        int end = start;
        while (end < command.length() && !Character.isWhitespace(command.charAt(end))) {
            end++;
        }
        String name = command.substring(start, end);
        return "logout".equalsIgnoreCase(name) || "unregister".equalsIgnoreCase(name)
                || "changepassword".equalsIgnoreCase(name) || "cp".equalsIgnoreCase(name);
    }
}
