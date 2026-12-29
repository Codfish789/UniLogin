package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.protocol.ResultCode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Password policy shared by every entry point (chat command, GUI AuthSubmit, admin
 * register/changepassword and future API/extension entry points).
 *
 * <p>Hard rules (cannot be relaxed by configuration):</p>
 * <ul>
 *   <li>Only the 75 hard-safe ASCII characters
 *       {@code A-Z a-z 0-9 _ . - ! @ # % ^ &amp; * + = ?} may appear (52 letters,
 *       10 digits, 13 symbols).</li>
 *   <li>Minimum length is never below 6, maximum never above 128.</li>
 *   <li>Passwords are never trimmed, case-folded, Unicode-normalised or truncated.</li>
 * </ul>
 *
 * <p>Order of validation for a new password (registration / first password / change):</p>
 * <ol>
 *   <li>TOO_SHORT / TOO_LONG</li>
 *   <li>CHARSET (hard-safe set and configured whitelist regex)</li>
 *   <li>EQUALS_USERNAME (if enabled)</li>
 *   <li>WEAK (configured weak-password blacklist)</li>
 * </ol>
 * Login applies <b>no</b> current password policy at all (lead ruling, frozen
 * RUNTIME.md section 2.4 / PROTOCOL.md section 8.1): only the stored hash is verified.
 * This keeps existing accounts usable when the policy is tightened later.
 */
public final class PasswordPolicy {

    /** The 64 hard-safe characters, in a fixed order. */
    public static final String SAFE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-!@#%^&*+=?";

    public static final String DEFAULT_REGEX = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";
    public static final int HARD_MIN_LENGTH = 6;
    public static final int HARD_MAX_LENGTH = 128;
    public static final int DEFAULT_MIN_LENGTH = 6;
    public static final int DEFAULT_MAX_LENGTH = 64;

    public static final List<String> DEFAULT_WEAK_PASSWORDS = Collections.unmodifiableList(Arrays.asList(
            "123456", "1234567", "12345678", "123456789", "1234567890",
            "000000", "111111", "666666", "888888", "654321",
            "password", "password1", "password123", "passw0rd", "qwerty",
            "qwerty123", "abc123", "letmein", "welcome", "admin", "admin123",
            "iloveyou", "changeme", "asdfgh", "zxcvbnm", "1q2w3e4r"));

    private static final char[] SAFE_ARRAY = SAFE_CHARS.toCharArray();

    private final int minLength;
    private final int maxLength;
    private final String regex;
    private final Pattern pattern;
    private final boolean forbidUsername;
    private final Set<String> weakPasswords;

    /**
     * @param minLength       effective minimum (6..64)
     * @param maxLength       effective maximum (min..128)
     * @param regex           whitelist regex; {@code null} or invalid falls back to {@link #DEFAULT_REGEX}
     * @param forbidUsername  whether a new password equal to the username (case-insensitive) is rejected
     * @param weakPasswords   blacklist entries; entries containing unsafe characters are dropped
     */
    public PasswordPolicy(int minLength, int maxLength, String regex, boolean forbidUsername,
                          Collection<String> weakPasswords) {
        int min = clamp(minLength, HARD_MIN_LENGTH, 64, DEFAULT_MIN_LENGTH);
        int max = clamp(maxLength, HARD_MIN_LENGTH, HARD_MAX_LENGTH, DEFAULT_MAX_LENGTH);
        if (min > max) {
            min = DEFAULT_MIN_LENGTH;
            max = DEFAULT_MAX_LENGTH;
        }
        this.minLength = min;
        this.maxLength = max;
        this.regex = isValidWhitelistRegex(regex) ? regex : DEFAULT_REGEX;
        this.pattern = Pattern.compile(this.regex);
        this.forbidUsername = forbidUsername;
        Set<String> weak = new LinkedHashSet<String>();
        if (weakPasswords != null) {
            for (String entry : weakPasswords) {
                if (entry == null || entry.isEmpty() || entry.length() > HARD_MAX_LENGTH) {
                    continue;
                }
                if (!containsOnlySafeChars(entry)) {
                    continue;
                }
                weak.add(entry.toLowerCase(Locale.ROOT));
            }
        }
        this.weakPasswords = Collections.unmodifiableSet(weak);
    }

    public static PasswordPolicy defaults() {
        return new PasswordPolicy(DEFAULT_MIN_LENGTH, DEFAULT_MAX_LENGTH, DEFAULT_REGEX, true,
                DEFAULT_WEAK_PASSWORDS);
    }

    public int getMinLength() {
        return minLength;
    }

    public int getMaxLength() {
        return maxLength;
    }

    public String getRegex() {
        return regex;
    }

    public boolean isForbidUsername() {
        return forbidUsername;
    }

    public Set<String> getWeakPasswords() {
        return weakPasswords;
    }

    /**
     * Validate a password for registration / first password / password change.
     *
     * @return {@link ResultCode#OK} or one of {@code ERR_PASSWORD_TOO_SHORT(4)},
     * {@code ERR_PASSWORD_TOO_LONG(5)}, {@code ERR_PASSWORD_CHARSET(6)},
     * {@code ERR_PASSWORD_EQUALS_USERNAME(7)}, {@code ERR_PASSWORD_WEAK(8)}.
     */
    public ResultCode checkNewPassword(char[] password, String username) {
        ResultCode shape = checkLengthAndCharset(password);
        if (shape != ResultCode.OK) {
            return shape;
        }
        if (forbidUsername && username != null && passwordEqualsIgnoreCase(password, username)) {
            return ResultCode.ERR_PASSWORD_EQUALS_USERNAME;
        }
        if (isWeak(password)) {
            return ResultCode.ERR_PASSWORD_WEAK;
        }
        return ResultCode.OK;
    }

    /**
     * LOGIN deliberately applies NO password policy. Lead ruling (2026-12-23): existing
     * accounts must stay usable if the policy is tightened later (RUNTIME.md section 1.2);
     * login validates the stored hash only. Keeping this method named for symmetry makes
     * the intent explicit at call sites.
     */
    public ResultCode checkLoginPassword(char[] password) {
        return ResultCode.OK;
    }

    /** Length and charset checks only. Never mutates or trims the input. */
    public ResultCode checkLengthAndCharset(char[] password) {
        if (password == null) {
            return ResultCode.ERR_PASSWORD_TOO_SHORT;
        }
        if (password.length < minLength) {
            return ResultCode.ERR_PASSWORD_TOO_SHORT;
        }
        if (password.length > maxLength) {
            return ResultCode.ERR_PASSWORD_TOO_LONG;
        }
        for (char c : password) {
            if (!isSafeChar(c)) {
                return ResultCode.ERR_PASSWORD_CHARSET;
            }
        }
        if (!pattern.matcher(new String(password)).matches()) {
            return ResultCode.ERR_PASSWORD_CHARSET;
        }
        return ResultCode.OK;
    }

    private boolean isWeak(char[] password) {
        if (weakPasswords.isEmpty()) {
            return false;
        }
        String lower = new String(password).toLowerCase(Locale.ROOT);
        boolean weak = weakPasswords.contains(lower);
        return weak;
    }

    /** ASCII case-insensitive comparison without allocating a lower-cased password String. */
    private static boolean passwordEqualsIgnoreCase(char[] password, String username) {
        if (password.length != username.length()) {
            return false;
        }
        for (int i = 0; i < password.length; i++) {
            char a = password[i];
            char b = username.charAt(i);
            if (a == b) {
                continue;
            }
            if (asciiLower(a) != asciiLower(b)) {
                return false;
            }
        }
        return true;
    }

    private static char asciiLower(char c) {
        return (c >= 'A' && c <= 'Z') ? (char) (c + ('a' - 'A')) : c;
    }

    public static boolean isSafeChar(char c) {
        for (char s : SAFE_ARRAY) {
            if (s == c) {
                return true;
            }
        }
        return false;
    }

    public static boolean containsOnlySafeChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!isSafeChar(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Validate a configured whitelist regex per RUNTIME.md section 1.3: it must compile, be at
     * most 256 chars, accept at least one safe password/character (may tighten/narrow the 75-char
     * hard-safe set, e.g. alphanumeric-only), reject every non-safe ASCII code point 0x00..0x7F,
     * and reject sample non-ASCII characters (NBSP, section sign, zero-width space, ideographic
     * space, CJK, emoji).
     */
    public static boolean isValidWhitelistRegex(String candidate) {
        if (candidate == null || candidate.isEmpty() || candidate.length() > 256) {
            return false;
        }
        final Pattern compiled;
        try {
            compiled = Pattern.compile(candidate);
        } catch (RuntimeException e) {
            return false;
        }
        try {
            boolean acceptsAnySafe = compiled.matcher(SAFE_CHARS).matches()
                    || compiled.matcher("Abc123").matches()
                    || compiled.matcher("Abc123_").matches();
            if (!acceptsAnySafe) {
                for (int i = 0; i < SAFE_ARRAY.length; i++) {
                    if (compiled.matcher(String.valueOf(SAFE_ARRAY[i])).matches()) {
                        acceptsAnySafe = true;
                        break;
                    }
                }
            }
            if (!acceptsAnySafe) {
                return false;
            }
            for (char c = 0; c < 0x80; c++) {
                if (!isSafeChar(c)) {
                    String single = String.valueOf(c);
                    if (compiled.matcher(single).matches()
                            || compiled.matcher("aA1" + single + "bB2").matches()) {
                        return false;
                    }
                }
            }
            String[] samples = {"\u00A0", "\u00A7", "\u200B", "\u3000", "\u4E2D", "\uD83D\uDE00"};
            for (String sample : samples) {
                if (compiled.matcher(sample).matches()
                        || compiled.matcher("aA1" + sample + "bB2").matches()) {
                    return false;
                }
            }
        } catch (RuntimeException e) {
            return false;
        }
        return true;
    }

    /** Validate and sanitise a configured weak-password list (unsafe entries are dropped). */
    public static List<String> sanitiseWeakList(Collection<String> raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) {
            return out;
        }
        for (String s : raw) {
            if (s == null || s.isEmpty() || s.length() > HARD_MAX_LENGTH) {
                continue;
            }
            if (!containsOnlySafeChars(s)) {
                continue;
            }
            if (!out.contains(s.toLowerCase(Locale.ROOT))) {
                out.add(s.toLowerCase(Locale.ROOT));
            }
            if (out.size() >= 256) {
                break;
            }
        }
        return out;
    }

    private static int clamp(int value, int min, int max, int fallback) {
        if (value < min || value > max) {
            return fallback;
        }
        return value;
    }
}
