package io.github.codfish789.unilogin.core.security;

import io.github.codfish789.unilogin.core.WhitelistRegex;
import io.github.codfish789.unilogin.core.protocol.ResultCode;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Password policy for NEW passwords (registration, first-password, change-password and admin
 * set-password). Login only verifies the hash and NEVER applies policy checks. Order of checks:
 * length (short/long) -> charset -> equals-username -> weak blacklist. No trimming/normalisation.
 */
public final class PasswordPolicy {
    private PasswordPolicy() {
    }

    /** Hard safety set: 75 ASCII characters. The configurable whitelist may only narrow this set. */
    public static final String HARD_WHITELIST = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-!@#%^&*+=?";
    public static final String DEFAULT_REGEX = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";
    public static final int HARD_MIN_LENGTH = 6;
    public static final int HARD_MAX_LENGTH = 128;
    public static final List<String> DEFAULT_WEAK_PASSWORDS = io.github.codfish789.unilogin.core.util.J8.list(
            "123456", "1234567", "12345678", "123456789", "1234567890",
            "000000", "111111", "666666", "888888", "654321",
            "password", "password1", "password123", "passw0rd", "qwerty",
            "qwerty123", "abc123", "letmein", "welcome", "admin", "admin123",
            "iloveyou", "changeme", "asdfgh", "zxcvbnm", "1q2w3e4r");

    public static boolean hardCharsetValid(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (HARD_WHITELIST.indexOf(value.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    /** Effective password rules snapshot (immutable). */
    public static final class Rules {
        private final int minLength;
        private final int maxLength;
        private final Pattern whitelist;
        private final boolean forbidUsername;
        private final Set<String> weakPasswords;

        public Rules(int minLength, int maxLength, String whitelistRegex, boolean forbidUsername, List<String> weakPasswords) {
            this.whitelist = compileWhitelist(whitelistRegex);
            if (this.whitelist == null) {
                throw new IllegalArgumentException("invalid whitelist regex");
            }
            if (minLength < HARD_MIN_LENGTH || maxLength > HARD_MAX_LENGTH || minLength > maxLength) {
                throw new IllegalArgumentException("invalid length bounds");
            }
            this.minLength = minLength;
            this.maxLength = maxLength;
            this.forbidUsername = forbidUsername;
            Set<String> weak = new LinkedHashSet<>();
            if (weakPasswords != null) {
                for (String w : weakPasswords) {
                    if (w != null && w.length() <= 128) {
                        weak.add(w.toLowerCase(Locale.ROOT));
                    }
                }
            }
            this.weakPasswords = Collections.unmodifiableSet(weak);
        }

        public static Rules defaults() {
            return new Rules(6, 64, DEFAULT_REGEX, true, DEFAULT_WEAK_PASSWORDS);
        }

        public int minLength() {
            return minLength;
        }

        public int maxLength() {
            return maxLength;
        }

        public String whitelistRegex() {
            return whitelist.pattern();
        }

        public boolean forbidUsername() {
            return forbidUsername;
        }

        public Set<String> weakPasswords() {
            return weakPasswords;
        }

        /** Whether every character of the value is in the hard safety set. */
        public boolean hardCharsetValid(String value) {
            return PasswordPolicy.hardCharsetValid(value);
        }

        public boolean matchesWhitelist(String value) {
            return WhitelistRegex.matches(whitelist, value);
        }
    }

    /**
     * Validates a new password (register / set / change). Returns {@code null} when accepted or the
     * ResultCode that must be reported.
     */
    public static ResultCode validateNewPassword(String password, String usernameCanonical, Rules rules) {
        if (password == null) {
            return ResultCode.ERR_PASSWORD_TOO_SHORT;
        }
        // 1. length (UTF-16 length is the byte length for allowed ASCII; non-ASCII rejected later).
        if (password.length() < rules.minLength()) {
            return ResultCode.ERR_PASSWORD_TOO_SHORT;
        }
        if (password.length() > rules.maxLength()) {
            return ResultCode.ERR_PASSWORD_TOO_LONG;
        }
        // 2. character set: must satisfy the effective regex AND the hard safety set.
        if (!rules.hardCharsetValid(password) || !rules.matchesWhitelist(password)) {
            return ResultCode.ERR_PASSWORD_CHARSET;
        }
        // 3. equals username (case-insensitive, canonical name).
        if (rules.forbidUsername() && usernameCanonical != null
                && password.equalsIgnoreCase(usernameCanonical)) {
            return ResultCode.ERR_PASSWORD_EQUALS_USERNAME;
        }
        // 4. weak password blacklist (lowercase exact match).
        if (rules.weakPasswords().contains(password.toLowerCase(Locale.ROOT))) {
            return ResultCode.ERR_PASSWORD_WEAK;
        }
        return null;
    }

    /**
     * Validates a configured whitelist regex: compiles, length &lt;= 256, accepts at least one
     * hard-safe character/sample (M-07: allows tightening/narrowing the 75-char hard set), and
     * rejects every ASCII character outside the hard set and sample non-ASCII characters.
     */
    public static boolean isValidWhitelistRegex(String regex) {
        return compileWhitelist(regex) != null;
    }

    /** Apply the same checks to local configuration and remote challenges. */
    public static Pattern compileWhitelist(String regex) {
        return WhitelistRegex.validate(regex, HARD_WHITELIST);
    }

    /** Validates a weak-password list entry against the effective whitelist. */
    public static boolean isValidWeakEntry(String entry, Rules rules) {
        if (entry == null || entry.isEmpty() || entry.length() > 128) {
            return false;
        }
        String lower = entry.toLowerCase(Locale.ROOT);
        // Entry characters must belong to the effective whitelist (test each character as a 1-char password).
        for (int i = 0; i < lower.length(); i++) {
            if (HARD_WHITELIST.indexOf(lower.charAt(i)) < 0 || !rules.matchesWhitelist(String.valueOf(lower.charAt(i)))) {
                return false;
            }
        }
        return true;
    }
}
