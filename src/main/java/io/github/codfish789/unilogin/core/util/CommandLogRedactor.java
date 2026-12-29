package io.github.codfish789.unilogin.core.util;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure auth-command password redaction policy shared with the Log4j2 {@code AbstractFilter}.
 * Matches both built-in UniLogin command roots and any configured aliases so passwords typed into
 * {@code /login}, {@code /register}, {@code /changepassword}, {@code /unregister}, and admin
 * {@code /unilogin register|changepassword} never reach server console or log files.
 */
public final class CommandLogRedactor {
    private CommandLogRedactor() {
    }

    private static final String[] SENSITIVE_PLAYER_COMMANDS = {
            "login", "register", "changepassword", "unregister"
    };

    public static final class RuleSet {
        public final Set<String> playerRoots;
        public final Set<String> adminRoots;
        public final Set<String> loginRoots;
        final Pattern playerPattern;
        final Pattern adminPattern;

        public RuleSet(Set<String> playerRoots, Set<String> adminRoots) {
            this(playerRoots, adminRoots, Set.of("login", "l"));
        }

        public RuleSet(Set<String> playerRoots, Set<String> adminRoots, Set<String> loginRoots) {
            Set<String> pr = new LinkedHashSet<>();
            for (String r : playerRoots) {
                if (r != null && !r.isEmpty() && r.matches("[a-z0-9_]{1,32}")) {
                    pr.add(r.toLowerCase(Locale.ROOT));
                }
            }
            Set<String> ar = new LinkedHashSet<>();
            for (String r : adminRoots) {
                if (r != null && !r.isEmpty() && r.matches("[a-z0-9_]{1,32}")) {
                    ar.add(r.toLowerCase(Locale.ROOT));
                }
            }
            Set<String> lr = new LinkedHashSet<>();
            for (String r : loginRoots) {
                if (r != null && !r.isEmpty() && r.matches("[a-z0-9_]{1,32}")) {
                    lr.add(r.toLowerCase(Locale.ROOT));
                }
            }
            this.playerRoots = Collections.unmodifiableSet(pr);
            this.adminRoots = Collections.unmodifiableSet(ar);
            this.loginRoots = Collections.unmodifiableSet(lr);
            this.playerPattern = compilePlayerPattern(this.playerRoots);
            this.adminPattern = compileAdminPattern(this.adminRoots);
        }

        private static Pattern compilePlayerPattern(Set<String> roots) {
            if (roots.isEmpty()) {
                return null;
            }
            String joined = String.join("|", roots);
            // Match "/<root> <args>" (also handles "issued server command: /<root> <args>" and
            // "Command exception: /<root> <args>" or unprefixed at start of message).
            return Pattern.compile("(?i)(^|[\\s:'\"(\\[])(/?" + "(?:" + joined + "))([ \\t]+)(\\S.*)");
        }

        private static Pattern compileAdminPattern(Set<String> roots) {
            if (roots.isEmpty()) {
                return null;
            }
            String joined = String.join("|", roots);
            // Match "/unilogin register <target> <pw>" or "/unilogin changepassword <target> <pw>".
            return Pattern.compile("(?i)(^|[\\s:'\"(\\[])(/?" + "(?:" + joined + "))([ \\t]+(?:register|changepassword)[ \\t]+\\S+[ \\t]+)(\\S.*)");
        }
    }

    /** Builds a RuleSet containing all built-in sensitive roots plus any configured aliases. */
    public static RuleSet fromConfig(UniLoginConfig.Commands commands) {
        Set<String> player = new LinkedHashSet<>();
        for (String root : SENSITIVE_PLAYER_COMMANDS) {
            player.add(root);
        }
        Set<String> admin = new LinkedHashSet<>();
        admin.add("unilogin");
        Set<String> login = new LinkedHashSet<>();
        login.add("login");
        Map<String, String> aliases = commands == null ? null : commands.aliases;
        if (aliases != null) {
            for (String root : SENSITIVE_PLAYER_COMMANDS) {
                String a = aliases.get(root);
                if (a != null && !a.isEmpty()) {
                    player.add(a.toLowerCase(Locale.ROOT));
                }
            }
            String loginAlias = aliases.get("login");
            if (loginAlias != null && !loginAlias.isEmpty()) {
                login.add(loginAlias.toLowerCase(Locale.ROOT));
            }
            String adminAlias = aliases.get("unilogin");
            if (adminAlias != null && !adminAlias.isEmpty()) {
                admin.add(adminAlias.toLowerCase(Locale.ROOT));
            }
        } else {
            player.add("l");
            player.add("reg");
            player.add("cp");
            login.add("l");
            admin.add("ul");
        }
        return new RuleSet(player, admin, login);
    }

    /**
     * Returns true when {@code message} contains a sensitive auth command with non-empty arguments
     * that may include a password (excluding harmless subcommands such as {@code /login gui}).
     */
    public static boolean containsSensitiveArguments(String message, RuleSet rules) {
        if (message == null || message.isEmpty() || rules == null) {
            return false;
        }
        // Fast pre-check: command invocations in Minecraft logs always have a slash or command text.
        if (rules.playerPattern != null) {
            Matcher m = rules.playerPattern.matcher(message);
            while (m.find()) {
                String cmdToken = m.group(2);
                String rest = m.group(4);
                // Require an explicit leading '/' unless the command begins the entire line, so
                // ordinary English prose like "Please login to continue" is not falsely matched.
                boolean hasSlash = cmdToken.startsWith("/");
                boolean atStart = m.start() == 0;
                if (!hasSlash && !atStart) {
                    continue;
                }
                if (isHarmlessLoginGui(cmdToken, rest, rules)) {
                    continue;
                }
                return true;
            }
        }
        if (rules.adminPattern != null) {
            Matcher m = rules.adminPattern.matcher(message);
            while (m.find()) {
                String cmdToken = m.group(2);
                boolean hasSlash = cmdToken.startsWith("/");
                boolean atStart = m.start() == 0;
                if (hasSlash || atStart) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Redacts sensitive command arguments in {@code message}, returning the original string if unchanged. */
    public static String redact(String message, RuleSet rules) {
        if (!containsSensitiveArguments(message, rules)) {
            return message;
        }
        String out = message;
        if (rules.playerPattern != null) {
            Matcher m = rules.playerPattern.matcher(out);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String cmdToken = m.group(2);
                String rest = m.group(4);
                boolean hasSlash = cmdToken.startsWith("/");
                boolean atStart = m.start() == 0;
                if ((hasSlash || atStart) && !isHarmlessLoginGui(cmdToken, rest, rules)) {
                    m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + cmdToken + m.group(3) + "<redacted>"));
                } else {
                    m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
                }
            }
            m.appendTail(sb);
            out = sb.toString();
        }
        if (rules.adminPattern != null) {
            Matcher m = rules.adminPattern.matcher(out);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String cmdToken = m.group(2);
                boolean hasSlash = cmdToken.startsWith("/");
                boolean atStart = m.start() == 0;
                if (hasSlash || atStart) {
                    m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + cmdToken + m.group(3) + "<redacted>"));
                } else {
                    m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
                }
            }
            m.appendTail(sb);
            out = sb.toString();
        }
        return out;
    }

    private static boolean isHarmlessLoginGui(String cmdToken, String rest, RuleSet rules) {
        if (rest == null || cmdToken == null) {
            return false;
        }
        String trimmed = rest.trim();
        if (!"gui".equalsIgnoreCase(trimmed)) {
            return false;
        }
        String bare = cmdToken.startsWith("/") ? cmdToken.substring(1) : cmdToken;
        return rules.loginRoots.contains(bare.toLowerCase(Locale.ROOT));
    }
}
