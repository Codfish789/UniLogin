package io.github.codfish789.unilogin.core.logging;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M-08: Log4j2 filter that prevents UniLogin authentication command arguments (passwords) from
 * being written to server logs (including vanilla "issued server command: /login ..." lines and
 * configured aliases).
 */
public final class LogRedactionFilter extends AbstractFilter {
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static volatile Set<String> SENSITIVE_ROOTS = defaultRoots();
    private static volatile Set<String> ADMIN_ROOTS = defaultAdminRoots();
    private static final Pattern SLASH_CMD = Pattern.compile(
            "(?:issued server command:\\s*|executed command\\s+|command:\\s*)/([a-zA-Z0-9_:-]+)(?:\\s+(.*))?",
            Pattern.CASE_INSENSITIVE);

    private static final LogRedactionFilter INSTANCE = new LogRedactionFilter();

    private LogRedactionFilter() {
        super(Result.DENY, Result.NEUTRAL);
    }

    public static LogRedactionFilter instance() {
        return INSTANCE;
    }

    private static Set<String> defaultRoots() {
        Set<String> s = new HashSet<>();
        Collections.addAll(s, "login", "l", "register", "reg", "changepassword", "cp", "unregister");
        return Collections.unmodifiableSet(s);
    }

    private static Set<String> defaultAdminRoots() {
        Set<String> s = new HashSet<>();
        Collections.addAll(s, "unilogin", "ul");
        return Collections.unmodifiableSet(s);
    }

    /** Installs the filter once on the Log4j2 LoggerContext (idempotent, best-effort). */
    public static void install() {
        if (!INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            org.apache.logging.log4j.spi.LoggerContext ctx = LogManager.getContext(false);
            if (ctx instanceof LoggerContext) {
                LoggerContext lc = (LoggerContext) ctx;
                lc.getConfiguration().addFilter(INSTANCE);
                lc.getRootLogger().addFilter(INSTANCE);
                lc.updateLoggers();
            }
        } catch (Throwable ignored) {
            // non-Log4j2 context or test runner without log4j-core
        }
    }

    /** Refreshes sensitive command aliases from the active configuration. */
    public static void updateAliases(Map<String, String> aliases) {
        Set<String> roots = new HashSet<>(defaultRoots());
        Set<String> admin = new HashSet<>(defaultAdminRoots());
        if (aliases != null) {
            addAlias(roots, aliases.get("login"));
            addAlias(roots, aliases.get("register"));
            addAlias(roots, aliases.get("changepassword"));
            addAlias(roots, aliases.get("unregister"));
            addAlias(admin, aliases.get("unilogin"));
        }
        SENSITIVE_ROOTS = Collections.unmodifiableSet(roots);
        ADMIN_ROOTS = Collections.unmodifiableSet(admin);
    }

    private static void addAlias(Set<String> target, String alias) {
        if (alias != null) {
            String trimmed = alias.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                target.add(trimmed);
            }
        }
    }

    /** Returns true when the formatted log message contains sensitive UniLogin command arguments. */
    public static boolean shouldFilterMessage(String msg) {
        if (msg == null || msg.isEmpty() || msg.indexOf('/') < 0) {
            return false;
        }
        Matcher m = SLASH_CMD.matcher(msg);
        if (!m.find()) {
            return false;
        }
        String root = m.group(1);
        String args = m.group(2);
        if (root == null || args == null || args.trim().isEmpty()) {
            return false;
        }
        root = root.toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0) {
            root = root.substring(colon + 1);
        }
        if (SENSITIVE_ROOTS.contains(root)) {
            if ("login".equals(root) || "l".equals(root)) {
                if ("gui".equalsIgnoreCase(args.trim())) {
                    return false;
                }
            }
            return true;
        }
        if (ADMIN_ROOTS.contains(root)) {
            String trimmed = args.trim().toLowerCase(Locale.ROOT);
            return trimmed.startsWith("register ") || trimmed.startsWith("changepassword ");
        }
        return false;
    }

    private Result decide(String msg) {
        return shouldFilterMessage(msg) ? Result.DENY : Result.NEUTRAL;
    }

    @Override
    public Result filter(LogEvent event) {
        if (event == null || event.getMessage() == null) {
            return Result.NEUTRAL;
        }
        return decide(event.getMessage().getFormattedMessage());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object... params) {
        return decide(msg);
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Object msg, Throwable t) {
        return decide(msg == null ? null : String.valueOf(msg));
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
        return decide(msg == null ? null : msg.getFormattedMessage());
    }

    public static Set<String> activeSensitiveRoots() {
        return SENSITIVE_ROOTS;
    }
}
