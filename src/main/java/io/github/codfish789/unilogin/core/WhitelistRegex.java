package io.github.codfish789.unilogin.core;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounds work both while checking a configured or advertised whitelist and on real passwords. */
public final class WhitelistRegex {
    private static final int MAX_LENGTH = 128;
    private static final int MATCH_STEPS = 16384;
    private static final String[] OTHER = {"\u00A0", "\u00A7", "\u200B", "\u3000", "\u4E2D", "\uD83D\uDE00"};

    private WhitelistRegex() {}

    /** Validate against representative inputs. Callers must still enforce the hard alphabet independently. */
    public static Pattern validate(String regex, String alphabet) {
        Pattern pattern = compile(regex);
        if (pattern == null) return null;
        try {
            Budget budget = new Budget(2000000);
            Matcher matcher = pattern.matcher("");
            if (test(matcher, "", budget)) return null;
            String sample = acceptedSample(matcher, alphabet, budget);
            if (sample == null) return null;
            for (int c = 0; c < 128; c++) {
                if (alphabet.indexOf(c) < 0 && permits(matcher, sample, String.valueOf((char) c), budget)) {
                    return null;
                }
            }
            for (String other : OTHER) {
                if (permits(matcher, sample, other, budget)) return null;
            }
            return pattern;
        } catch (RuntimeException | StackOverflowError e) {
            return null;
        }
    }

    private static String acceptedSample(Matcher matcher, String alphabet, Budget budget) {
        for (String sample : new String[] {alphabet, "Abc123", "Abc123_", "Aa123456", "aB345678", "Aa1_.-!@", "Password1!"}) {
            if (test(matcher, sample, budget)) return sample;
        }
        // Try every allowed length, including exact lengths and mixed-class rules with lookaheads.
        for (int i = -2; i < alphabet.length(); i++) {
            String seed = i == -2 ? "Aa1" : i == -1 ? "Aa1!" : String.valueOf(alphabet.charAt(i));
            StringBuilder text = new StringBuilder(MAX_LENGTH);
            for (int n = 0; n < MAX_LENGTH; n++) {
                text.append(seed.charAt(n % seed.length()));
                if (test(matcher, text, budget)) return text.toString();
                if (!matcher.hitEnd()) break;
            }
        }
        return null;
    }

    private static boolean permits(Matcher matcher, String sample, String ch, Budget budget) {
        String six = ch + ch + ch + ch + ch + ch;
        String a = sample.substring(0, 1);
        return test(matcher, ch, budget) || test(matcher, six, budget)
                || test(matcher, "aA1" + ch + "bB2", budget)
                || test(matcher, a + a + a + a + a + a + ch + a, budget)
                || test(matcher, sample.substring(0, sample.length() - 1) + ch, budget)
                || test(matcher, ch + sample.substring(1), budget);
    }

    /** Cheap structural checks also cover zero-width repetitions that do not read any input. */
    public static Pattern compile(String regex) {
        if (regex == null || regex.isEmpty() || regex.length() > 256
                || regex.getBytes(StandardCharsets.UTF_8).length > 256) return null;
        try {
            boolean[] complex = new boolean[32];
            int[] start = new int[complex.length];
            int depth = 0;
            int branches = 0;
            boolean inClass = false;
            for (int i = 0; i < regex.length(); i++) {
                char c = regex.charAt(i);
                if (c == '\\') {
                    char escaped = regex.charAt(++i);
                    if (!inClass && "123456789kQ".indexOf(escaped) >= 0) return null;
                    if (!inClass && "AbBGZz".indexOf(escaped) >= 0) {
                        if (quantified(regex, i)) return null;
                        complex[depth] = true;
                    }
                } else if (inClass) {
                    if (c == ']') inClass = false;
                } else if (c == '[') {
                    inClass = true;
                } else if (c == '(') {
                    if (++depth >= complex.length) return null;
                    complex[depth] = false;
                    if (regex.startsWith("?", i + 1)) {
                        i += 2;
                        int flags = i;
                        // Allow common flags such as (?i), but not free-spacing/comments.
                        while ("dimsuU-".indexOf(regex.charAt(i)) >= 0) i++;
                        char marker = regex.charAt(i);
                        if (i > flags && marker == ')') {
                            if (quantified(regex, i)) return null;
                            depth--;
                            complex[depth] = true;
                            continue;
                        }
                        if (":=!".indexOf(marker) < 0) return null;
                        complex[depth] = marker != ':';
                    }
                    start[depth] = i + 1;
                } else if (c == ')') {
                    if (depth == 0 || i == start[depth]) return null;
                    if (quantified(regex, i) && complex[depth]) return null;
                    complex[depth - 1] |= complex[depth];
                    depth--;
                } else if (c == '^' || c == '$') {
                    if (quantified(regex, i)) return null;
                    complex[depth] = true;
                } else if (c == '{' && Character.isDigit(regex.charAt(i + 1))) {
                    int end = regex.indexOf('}', i + 1);
                    if (end < 0) return null;
                    for (String count : regex.substring(i + 1, end).split(",", -1)) {
                        if (!count.isEmpty() && Integer.parseInt(count) > MAX_LENGTH) return null;
                    }
                    i = end;
                    complex[depth] = true;
                } else if ("*+?|".indexOf(c) >= 0) {
                    // Even alternatives made entirely of assertions can backtrack without charAt.
                    if (c == '|' && ++branches > 12) return null;
                    complex[depth] = true;
                }
            }
            return Pattern.compile(regex);
        } catch (RuntimeException | StackOverflowError e) {
            return null;
        }
    }

    private static boolean quantified(String regex, int i) {
        return i + 1 < regex.length() && "*+?{".indexOf(regex.charAt(i + 1)) >= 0;
    }

    /** Fail closed if backtracking exhausts the per-match budget. */
    public static boolean matches(Pattern pattern, CharSequence value) {
        if (pattern == null || value == null || value.length() > MAX_LENGTH) return false;
        try {
            return test(pattern.matcher(""), value, new Budget(MATCH_STEPS));
        } catch (RuntimeException | StackOverflowError e) {
            return false;
        }
    }

    private static boolean test(Matcher matcher, CharSequence text, Budget budget) {
        budget.steps = MATCH_STEPS;
        return matcher.reset(new LimitedInput(text, budget)).matches();
    }

    private static final class Budget {
        int remaining;
        int steps;

        Budget(int remaining) { this.remaining = remaining; }

        void tick() {
            if (--steps < 0 || --remaining < 0) throw new IllegalStateException("whitelist match budget exceeded");
        }
    }

    private static final class LimitedInput implements CharSequence {
        private final CharSequence text;
        private final Budget budget;

        LimitedInput(CharSequence text, Budget budget) {
            this.text = text;
            this.budget = budget;
        }

        @Override public int length() { budget.tick(); return text.length(); }
        @Override public char charAt(int index) { budget.tick(); return text.charAt(index); }
        @Override public CharSequence subSequence(int start, int end) {
            budget.tick();
            return new LimitedInput(text.subSequence(start, end), budget);
        }
        @Override public String toString() { budget.tick(); return text.toString(); }
    }
}
