package io.github.codfish789.unilogin.core.password;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Password policy: hard safe charset (75 characters: 52 letters + 10 digits + 13 symbols),
 * configurable length bounds and optional whitelist regex which may only tighten the hard set.
 */
public final class PasswordPolicy {
    /** Hard safe set; never widened by configuration. */
    public static final String HARD_SAFE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-!@#%^&*+=?";
    public static final String DEFAULT_REGEX = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";
    public static final int HARD_MIN_LENGTH = 6;
    public static final int HARD_MAX_LENGTH = 128;
    private static final String[] NON_ASCII_SAMPLES = {"\u00A0", "\u00A7", "\u200B", "\u3000", "\u4E2D", "\uD83D\uDE00"};

    private PasswordPolicy() {
    }

    public static boolean isHardSafeChar(char c) {
        return HARD_SAFE_CHARS.indexOf(c) >= 0;
    }

    /**
     * Validates a whitelist regex: must compile, be at most 256 chars, accept at least one
     * character/string from the hard-safe set (it may tighten/narrow the 75-char hard set),
     * and reject all forbidden ASCII 0x00..0x7F plus non-ASCII samples.
     *
     * @param regex candidate regex
     * @return {@code null} when valid, otherwise a short diagnostic
     */
    public static String validateRegex(String regex) {
        if (regex == null || regex.isEmpty() || regex.length() > 256) {
            return "regex length must be 1..256";
        }
        Pattern pattern;
        try {
            pattern = Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            return "regex does not compile";
        }
        boolean acceptsAnySafe = false;
        for (int i = 0; i < HARD_SAFE_CHARS.length(); i++) {
            char ch = HARD_SAFE_CHARS.charAt(i);
            String single = String.valueOf(ch);
            if (pattern.matcher(single).matches()) {
                acceptsAnySafe = true;
                break;
            }
            StringBuilder rep = new StringBuilder(8);
            for (int k = 0; k < 8; k++) {
                rep.append(ch);
            }
            if (pattern.matcher(rep.toString()).matches()) {
                acceptsAnySafe = true;
                break;
            }
        }
        if (!acceptsAnySafe) {
            String[] multiSamples = {"Aa1_.-!@", "Aa123456", "aB345678", "Password1!"};
            for (String sample : multiSamples) {
                if (pattern.matcher(sample).matches()) {
                    acceptsAnySafe = true;
                    break;
                }
            }
        }
        if (!acceptsAnySafe) {
            return "regex rejects all hard-safe characters";
        }
        for (int c = 0; c < 0x80; c++) {
            char ch = (char) c;
            if (HARD_SAFE_CHARS.indexOf(ch) >= 0) {
                continue;
            }
            String single = String.valueOf(ch);
            if (pattern.matcher(single).matches() || pattern.matcher("Aa1" + ch + "Bb2").matches()) {
                return "regex accepts forbidden ASCII character 0x" + Integer.toHexString(c);
            }
        }
        for (String sample : NON_ASCII_SAMPLES) {
            if (pattern.matcher(sample).matches() || pattern.matcher("Aa1" + sample + "Bb2").matches()) {
                return "regex accepts forbidden non-ASCII character";
            }
        }
        return null;
    }

    /**
     * Whether the characters of the string are all in the hard safe set and match the effective
     * regex (so the regex can only tighten).
     */
    public static boolean accepts(String password, String whitelistRegex) {
        if (password == null) {
            return false;
        }
        for (int i = 0; i < password.length(); i++) {
            if (!isHardSafeChar(password.charAt(i))) {
                return false;
            }
        }
        try {
            return Pattern.compile(whitelistRegex).matcher(password).matches();
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    /**
     * Checks a NEW password (register / first-set / change / admin set). Returns protocol
     * result code {@code 0} on success, or 4/5/6/7/8 in the normative order:
     * length -> charset -> equals username -> weak list.
     *
     * @param username        canonical username for the equals-username check
     * @param passwordBytes   raw UTF-8 password bytes (must already be valid UTF-8)
     * @param whitelistRegex  effective regex
     * @param minLength       effective minimum
     * @param maxLength       effective maximum
     * @param forbidUsername  forbid password equal to username (case-insensitive)
     * @param weakBlacklist   lower-case weak password blacklist
     * @return 0 or 4..8
     */
    public static int checkNewPassword(String username, byte[] passwordBytes, String whitelistRegex,
                                       int minLength, int maxLength, boolean forbidUsername,
                                       Collection<String> weakBlacklist) {
        int len = passwordBytes.length;
        if (len < minLength) {
            return 4;
        }
        if (len > maxLength) {
            return 5;
        }
        String password = new String(passwordBytes, StandardCharsets.UTF_8);
        if (!accepts(password, whitelistRegex)) {
            return 6;
        }
        if (forbidUsername && username != null && password.equalsIgnoreCase(username)) {
            return 7;
        }
        if (weakBlacklist != null && weakBlacklist.contains(password.toLowerCase(Locale.ROOT))) {
            return 8;
        }
        return 0;
    }
}
