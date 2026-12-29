package io.github.codfish789.unilogin.core;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M-08: Log4j2 filter that prevents plaintext authentication command passwords from being written
 * to console output or {@code logs/latest.log}. Matches both canonical UniLogin commands and any
 * currently configured aliases, including admin password-bearing subcommands
 * ({@code /unilogin register}, {@code /unilogin changepassword}).
 */
public final class PasswordLogFilter extends AbstractFilter {
    private static final Pattern COMMAND_PATTERN = Pattern.compile(
            "(?i)(issued\\s+server\\s+command:\\s*|executed\\s+command\\s+)(/?)([A-Za-z0-9_.:-]+)(?:\\s+(.*))?$");

    private static final ThreadLocal<Boolean> REENTRANT = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static volatile PasswordLogFilter installed;

    private final Supplier<Config> configSupplier;

    public PasswordLogFilter(Supplier<Config> configSupplier) {
        super(Result.DENY, Result.NEUTRAL);
        this.configSupplier = configSupplier;
    }

    /** Installs the filter idempotently on the Log4j2 root logger. */
    public static synchronized void install(Supplier<Config> configSupplier) {
        if (installed != null) {
            return;
        }
        try {
            if (!(LogManager.getContext(false) instanceof LoggerContext ctx)) {
                return;
            }
            PasswordLogFilter filter = new PasswordLogFilter(configSupplier);
            filter.start();
            Configuration config = ctx.getConfiguration();
            LoggerConfig root = config.getRootLogger();
            root.addFilter(filter);
            ctx.updateLoggers();
            installed = filter;
        } catch (Throwable ignored) {
            // best effort: never break server startup on non-Log4j2 test contexts
        }
    }

    /** Removes the previously installed filter on shutdown. */
    public static synchronized void uninstall() {
        PasswordLogFilter f = installed;
        if (f == null) {
            return;
        }
        installed = null;
        try {
            if (LogManager.getContext(false) instanceof LoggerContext ctx) {
                ctx.getConfiguration().getRootLogger().removeFilter(f);
                ctx.updateLoggers();
            }
            f.stop();
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private Config currentConfig() {
        try {
            Config c = configSupplier == null ? null : configSupplier.get();
            if (c != null) {
                return c;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        AuthManager a = UniLoginRuntime.auth();
        return a != null ? a.config() : ConfigLoader.defaults();
    }

    /**
     * Returns a redacted version of {@code message} if it logs a password-bearing UniLogin
     * command, or {@code null} when the message is not sensitive and should pass unmodified.
     */
    public static String redactIfSensitive(String message, Config cfg) {
        if (message == null || message.isEmpty()) {
            return null;
        }
        Matcher m = COMMAND_PATTERN.matcher(message);
        if (!m.find()) {
            return null;
        }
        String rawRoot = m.group(3);
        String args = m.group(4);
        if (rawRoot == null || args == null || args.isBlank()) {
            return null;
        }
        String root = rawRoot.toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0 && colon + 1 < root.length()) {
            root = root.substring(colon + 1);
        }
        Config effective = cfg == null ? ConfigLoader.defaults() : cfg;
        if (isDirectSecretCommand(root, effective)) {
            if (isLoginRoot(root, effective) && "gui".equalsIgnoreCase(args.trim())) {
                return null;
            }
            String prefix = message.substring(0, m.start(4));
            return prefix + "[REDACTED]";
        }
        if (isAdminRoot(root, effective)) {
            String trimmedArgs = args.stripLeading();
            int sp = 0;
            while (sp < trimmedArgs.length() && !Character.isWhitespace(trimmedArgs.charAt(sp))) {
                sp++;
            }
            String sub = trimmedArgs.substring(0, sp).toLowerCase(Locale.ROOT);
            String afterSub = trimmedArgs.substring(sp).stripLeading();
            if (("register".equals(sub) || "changepassword".equals(sub)) && !afterSub.isEmpty()) {
                int sp2 = 0;
                while (sp2 < afterSub.length() && !Character.isWhitespace(afterSub.charAt(sp2))) {
                    sp2++;
                }
                String target = afterSub.substring(0, sp2);
                String prefix = message.substring(0, m.start(4));
                return prefix + sub + " " + target + " [REDACTED]";
            }
        }
        return null;
    }

    private static boolean isLoginRoot(String root, Config cfg) {
        return "login".equals(root) || matchesAlias(root, cfg.aliasLogin);
    }

    private static boolean isDirectSecretCommand(String root, Config cfg) {
        Set<String> roots = new HashSet<>();
        roots.add("login");
        roots.add("register");
        roots.add("changepassword");
        roots.add("unregister");
        addAlias(roots, cfg.aliasLogin);
        addAlias(roots, cfg.aliasRegister);
        addAlias(roots, cfg.aliasChangepassword);
        addAlias(roots, cfg.aliasUnregister);
        return roots.contains(root);
    }

    private static boolean isAdminRoot(String root, Config cfg) {
        return "unilogin".equals(root) || matchesAlias(root, cfg.aliasUnilogin);
    }

    private static void addAlias(Set<String> set, String alias) {
        if (alias != null && !alias.isBlank()) {
            set.add(alias.trim().toLowerCase(Locale.ROOT));
        }
    }

    private static boolean matchesAlias(String root, String alias) {
        return alias != null && !alias.isBlank() && root.equals(alias.trim().toLowerCase(Locale.ROOT));
    }

    private Result evaluate(Logger logger, Level level, Marker marker, String formatted) {
        if (Boolean.TRUE.equals(REENTRANT.get())) {
            return Result.NEUTRAL;
        }
        String redacted = redactIfSensitive(formatted, currentConfig());
        if (redacted == null) {
            return Result.NEUTRAL;
        }
        if (logger != null && level != null) {
            REENTRANT.set(Boolean.TRUE);
            try {
                logger.log(level, marker, redacted);
            } catch (Throwable ignored) {
                // fail closed: original message is still denied below
            } finally {
                REENTRANT.set(Boolean.FALSE);
            }
        }
        return Result.DENY;
    }

    @Override
    public Result filter(LogEvent event) {
        if (event == null || event.getMessage() == null) {
            return Result.NEUTRAL;
        }
        String formatted = event.getMessage().getFormattedMessage();
        if (Boolean.TRUE.equals(REENTRANT.get())) {
            return Result.NEUTRAL;
        }
        String redacted = redactIfSensitive(formatted, currentConfig());
        if (redacted == null) {
            return Result.NEUTRAL;
        }
        try {
            org.apache.logging.log4j.Logger target = event.getLoggerName() != null
                    ? LogManager.getLogger(event.getLoggerName())
                    : LogManager.getRootLogger();
            REENTRANT.set(Boolean.TRUE);
            try {
                target.log(event.getLevel(), event.getMarker(), redacted);
            } finally {
                REENTRANT.set(Boolean.FALSE);
            }
        } catch (Throwable ignored) {
            // fail closed: original message is still denied
        }
        return Result.DENY;
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object... params) {
        if (msg == null) {
            return Result.NEUTRAL;
        }
        if (params == null || params.length == 0) {
            return evaluate(logger, level, marker, msg);
        }
        try {
            String formatted = org.apache.logging.log4j.message.ParameterizedMessage.format(msg, params);
            return evaluate(logger, level, marker, formatted);
        } catch (Throwable ignored) {
            return evaluate(logger, level, marker, msg);
        }
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Object msg, Throwable t) {
        return msg == null ? Result.NEUTRAL : evaluate(logger, level, marker, String.valueOf(msg));
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
        return msg == null ? Result.NEUTRAL : evaluate(logger, level, marker, msg.getFormattedMessage());
    }
}
