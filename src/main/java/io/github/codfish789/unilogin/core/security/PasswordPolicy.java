package io.github.codfish789.unilogin.core.security;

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
    public static final List<String> DEFAULT_WEAK_PASSWORDS = List.of(
            "123456", "1234567", "12345678", "123456789", "1234567890",
            "000000", "111111", "666666", "888888", "654321",
            "password", "password1", "password123", "passw0rd", "qwerty",
            "qwerty123", "abc123", "letmein", "welcome", "admin", "admin123",
            "iloveyou", "changeme", "asdfgh", "zxcvbnm", "1q2w3e4r");
    private static final String[] SAMPLE_NON_ASCII = {"\u00A0", "\u00A7", "\u200B", "\u3000", "\u4E2D", "\uD83D\uDE00"};

    /** Effective password rules snapshot (immutable). */
    public static final class Rules {
        private final int minLength;
        private final int maxLength;
        private final Pattern whitelist;
        private final boolean forbidUsername;
        private final Set<String> weakPasswords;

        public Rules(int minLength, int maxLength, String whitelistRegex, boolean forbidUsername, List<String> weakPasswords) {
            if (!isValidWhitelistRegex(whitelistRegex)) {
                throw new IllegalArgumentException("invalid whitelist regex");
            }
            if (minLength < HARD_MIN_LENGTH || maxLength > HARD_MAX_LENGTH || minLength > maxLength) {
                throw new IllegalArgumentException("invalid length bounds");
            }
            this.minLength = minLength;
            this.maxLength = maxLength;
            this.whitelist = Pattern.compile(whitelistRegex);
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
            for (int i = 0; i < value.length(); i++) {
                if (HARD_WHITELIST.indexOf(value.charAt(i)) < 0) {
                    return false;
                }
            }
            return true;
        }

        public boolean matchesWhitelist(String value) {
            return whitelist.matcher(value).matches();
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
     * Validates a configured whitelist regex:
     * <ul>
     *   <li>non-null, non-empty, bounded length (&lt;= 256), valid syntax;</li>
     *   <li>ReDoS-safe structure (no nested quantifiers, no quantified alternations, no lookarounds
     *       or backreferences, bounded repetition counts &lt;= 128);</li>
     *   <li>may tighten/narrow the 75-char {@link #HARD_WHITELIST} (non-empty intersection with
     *       {@link #HARD_WHITELIST}), but must NEVER loosen it: rejects every ASCII char outside
     *       {@link #HARD_WHITELIST} and sample non-ASCII chars.</li>
     * </ul>
     */
    public static boolean isValidWhitelistRegex(String regex) {
        if (regex == null || regex.isEmpty() || regex.length() > 256) {
            return false;
        }
        if (!isReDosSafe(regex)) {
            return false;
        }
        Pattern pattern;
        try {
            pattern = Pattern.compile(regex);
        } catch (RuntimeException e) {
            return false;
        }
        try {
            boolean matchesAnyHardChar = false;
            String firstHardChar = null;
            for (int i = 0; i < HARD_WHITELIST.length(); i++) {
                String ch = String.valueOf(HARD_WHITELIST.charAt(i));
                if (pattern.matcher(ch).matches() || pattern.matcher(ch.repeat(HARD_MIN_LENGTH)).matches()) {
                    matchesAnyHardChar = true;
                    if (firstHardChar == null) {
                        firstHardChar = ch;
                    }
                }
            }
            if (!matchesAnyHardChar) {
                return false;
            }
            // Reject empty string match.
            if (pattern.matcher("").matches()) {
                return false;
            }
            String pad = firstHardChar.repeat(HARD_MIN_LENGTH);
            for (int c = 0; c <= 0x7F; c++) {
                if (HARD_WHITELIST.indexOf(c) < 0) {
                    String ch = String.valueOf((char) c);
                    if (pattern.matcher(ch).matches()
                            || pattern.matcher(ch.repeat(HARD_MIN_LENGTH)).matches()
                            || pattern.matcher(pad + ch + firstHardChar).matches()) {
                        return false;
                    }
                }
            }
            for (String s : SAMPLE_NON_ASCII) {
                if (pattern.matcher(s).matches()
                        || pattern.matcher(s.repeat(HARD_MIN_LENGTH)).matches()
                        || pattern.matcher(pad + s + firstHardChar).matches()) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Conservative static ReDoS safety check: rejects nested quantifiers, quantified alternations,
     * backreferences, lookarounds, and excessive explicit repetition counts (&gt; 128).
     */
    static boolean isReDosSafe(String regex) {
        boolean inClass = false;
        boolean escaped = false;
        int maxDepth = 32;
        boolean[] groupHasQuantifier = new boolean[maxDepth];
        boolean[] groupHasAlternation = new boolean[maxDepth];
        int depth = 0;
        int len = regex.length();
        for (int i = 0; i < len; i++) {
            char c = regex.charAt(i);
            if (escaped) {
                escaped = false;
                if (!inClass && c >= '1' && c <= '9') {
                    return false; // backreference
                }
                continue;
            }
            if (c == '\\') {
                escaped = true;
                continue;
            }
            if (inClass) {
                if (c == ']') {
                    inClass = false;
                }
                continue;
            }
            if (c == '[') {
                inClass = true;
                continue;
            }
            if (c == '(') {
                if (i + 1 < len && regex.charAt(i + 1) == '?') {
                    // Reject lookarounds (?= (?! (?<= (?<! and atomic/possessive exotic constructs; allow (?:
                    if (i + 2 >= len || regex.charAt(i + 2) != ':') {
                        return false;
                    }
                }
                if (depth + 1 >= maxDepth) {
                    return false;
                }
                depth++;
                groupHasQuantifier[depth] = false;
                groupHasAlternation[depth] = false;
                continue;
            }
            if (c == ')') {
                if (depth <= 0) {
                    return false;
                }
                boolean innerQuant = groupHasQuantifier[depth];
                boolean innerAlt = groupHasAlternation[depth];
                depth--;
                // Check if immediately followed by a quantifier.
                char next = (i + 1 < len) ? regex.charAt(i + 1) : 0;
                boolean groupQuantified = next == '*' || next == '+' || next == '{';
                if (groupQuantified && (innerQuant || innerAlt)) {
                    return false;
                }
                if (innerQuant || groupQuantified) {
                    groupHasQuantifier[depth] = true;
                }
                if (innerAlt) {
                    groupHasAlternation[depth] = true;
                }
                continue;
            }
            if (c == '|') {
                groupHasAlternation[depth] = true;
                continue;
            }
            if (c == '*' || c == '+' || c == '?') {
                // Reject consecutive ambiguous quantifiers like ** or +* or {n,m}+* (allow lazy ? after quantifier only once).
                if (c != '?' && i > 0) {
                    char prev = regex.charAt(i - 1);
                    if (prev == '*' || prev == '+' || prev == '?' || prev == '}') {
                        return false;
                    }
                }
                if (c == '*' || c == '+') {
                    groupHasQuantifier[depth] = true;
                }
                continue;
            }
            if (c == '{') {
                int close = regex.indexOf('}', i + 1);
                if (close > i + 1) {
                    String inner = regex.substring(i + 1, close);
                    if (inner.matches("[0-9]+(,[0-9]*)?")) {
                        String[] parts = inner.split(",", -1);
                        try {
                            int min = Integer.parseInt(parts[0]);
                            if (min > HARD_MAX_LENGTH) {
                                return false;
                            }
                            if (parts.length == 2 && !parts[1].isEmpty()) {
                                int max = Integer.parseInt(parts[1]);
                                if (max > HARD_MAX_LENGTH || max < min) {
                                    return false;
                                }
                            }
                        } catch (NumberFormatException e) {
                            return false;
                        }
                        groupHasQuantifier[depth] = true;
                        i = close;
                    }
                }
            }
        }
        return !inClass && !escaped && depth == 0;
    }

    /** Validates a weak-password list entry against the effective whitelist. */
    public static boolean isValidWeakEntry(String entry, Rules rules) {
        if (entry == null || entry.isEmpty() || entry.length() > 128) {
            return false;
        }
        String lower = entry.toLowerCase(Locale.ROOT);
        if (!rules.hardCharsetValid(lower)) {
            return false;
        }
        if (rules.matchesWhitelist(lower)) {
            return true;
        }
        // Fallback for short weak entries under a minimum-length whitelist regex (e.g. {6,64}):
        // test every character repeated to HARD_MIN_LENGTH.
        for (int i = 0; i < lower.length(); i++) {
            String ch = String.valueOf(lower.charAt(i));
            if (!rules.matchesWhitelist(ch) && !rules.matchesWhitelist(ch.repeat(HARD_MIN_LENGTH))) {
                return false;
            }
        }
        return true;
    }
}
