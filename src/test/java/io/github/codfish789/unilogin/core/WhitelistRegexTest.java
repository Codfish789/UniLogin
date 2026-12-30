package io.github.codfish789.unilogin.core;

import java.util.regex.Pattern;
import io.github.codfish789.unilogin.core.security.PasswordPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M-07. Exercise the production validator as well as the fallback work limit. */
public class WhitelistRegexTest {
    private static boolean valid(String rule) {
        return PasswordPolicy.isValidWhitelistRegex(rule);
    }

    @Test
    public void acceptsNarrowerAlphabetsAndLengths() {
        assertTrue(valid("^[A-Za-z0-9]{8,24}$"));
        assertTrue(valid("^[0-9]{17}$"));
        assertTrue(valid("^[!]{128}$"));
        assertFalse(valid("(?i)^[a-z]{8,24}$"));
        assertFalse(valid("^(?=.*[A-Z])(?=.*[a-z])(?=.*[0-9])[A-Za-z0-9]{8,24}$"));
    }

    @Test
    public void rejectsUnsafeCharactersEvenWithLengthRestrictions() {
        assertFalse(valid("^.{8,24}$"));
        assertFalse(valid("^[0-9 ]{17}$"));
        assertFalse(valid("^[A-Za-z0-9/]{8,24}$"));
        assertFalse(valid("^[A-Za-z0-9]*$"));
        assertFalse(valid("^[" + '\u4E2D' + "]+$"));
    }

    @Test
    public void rejectsRiskyRepetitionBeforeMatching() {
        assertFalse(valid("^(a+)+$"));
        assertFalse(valid("^(?:^)?[a-z]+$"));
        assertFalse(valid("^(?:)?[a-z]+$"));
        assertFalse(valid("^(a|aa)+$"));
        assertFalse(valid("^(?:a?){128}$"));
        assertFalse(valid("^(?:){2147483647}[a-z]+$"));
        assertFalse(valid("^([a-z])\\1+$"));
    }

    @Test
    public void boundsEvenUnrecognisedBacktrackingAtMatchTime() {
        String input = new String(new char[128]).replace('\0', 'a');
        assertFalse(WhitelistRegex.matches(Pattern.compile("^a*a*a*a*a*a*z$"), input));
        assertTrue(WhitelistRegex.matches(Pattern.compile("^[a-z]{128}$"), input));
        assertFalse(WhitelistRegex.matches(Pattern.compile("^[a-z]+$"), input + "a"));
    }
}
