package io.github.codfish789.unilogin.forge;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.AppenderControl;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.core.filter.AbstractFilterable;
import org.apache.logging.log4j.message.Message;
import org.apache.logging.log4j.LogManager;

/**
 * Second line of defence for log redaction (RUNTIME §7.2): attaches a filter to every Log4j2
 * appender that drops any line mentioning a sensitive UniLogin command (with password arguments).
 * Dropping the entire line is preferred over retaining any part of a credential.
 */
public final class LogRedaction {
    private static final org.apache.logging.log4j.Logger LOG = LogManager.getLogger("UniLogin");
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();
    private static final Pattern COMMAND_LINE = Pattern.compile(
            "(?i)(?:issued server command:.*|(?:^|\\s|\\[|\\]|>)/(?:login|l|register|reg|changepassword|cp|unregister|unilogin|ul)(?:\\s|$))"
                    + "|(?i)\\b(?:issued server command):\\s*[^\\n]*");
    private static volatile String cachedAliasKey = "";
    private static volatile Pattern cachedAliasPattern;

    private LogRedaction() {
    }

    public static void install() {
        if (!INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            org.apache.logging.log4j.core.LoggerContext ctx =
                    (org.apache.logging.log4j.core.LoggerContext) LogManager.getContext(false);
            Configuration cfg = ctx.getConfiguration();
            SensitiveFilter filter = new SensitiveFilter();
            int count = 0;
            for (Object o : cfg.getAppenders().values()) {
                if (o instanceof AbstractAppender) {
                    ((AbstractAppender) o).addFilter(filter);
                    count++;
                }
            }
            for (LoggerConfig lc : cfg.getLoggers().values()) {
                for (org.apache.logging.log4j.core.Appender app : lc.getAppenders().values()) {
                    if (app instanceof AbstractAppender) {
                        ((AbstractAppender) app).addFilter(filter);
                        count++;
                    }
                }
            }
            LOG.info("UniLogin log redaction filter installed on {} appender(s)", count);
        } catch (Throwable t) {
            LOG.warn("UniLogin log redaction filter could not be installed: {}", t.getClass().getSimpleName());
        }
    }

    private static Pattern customAliasPattern(Config.Aliases aliases) {
        if (aliases == null) {
            return null;
        }
        String key = String.valueOf(aliases.login) + "|" + aliases.register + "|" + aliases.changepassword
                + "|" + aliases.logout + "|" + aliases.unregister + "|" + aliases.unilogin;
        if (key.equals(cachedAliasKey)) {
            return cachedAliasPattern;
        }
        Set<String> custom = new LinkedHashSet<>();
        addAlias(custom, aliases.login);
        addAlias(custom, aliases.register);
        addAlias(custom, aliases.changepassword);
        addAlias(custom, aliases.logout);
        addAlias(custom, aliases.unregister);
        addAlias(custom, aliases.unilogin);
        Pattern compiled = null;
        if (!custom.isEmpty()) {
            StringBuilder sb = new StringBuilder("(?i)(?:^|\\s|\\[|\\]|>)/(?:");
            boolean first = true;
            for (String a : custom) {
                if (!first) {
                    sb.append('|');
                }
                first = false;
                sb.append(Pattern.quote(a));
            }
            sb.append(")(?:\\s|$)");
            compiled = Pattern.compile(sb.toString());
        }
        cachedAliasPattern = compiled;
        cachedAliasKey = key;
        return compiled;
    }

    private static void addAlias(Set<String> out, String alias) {
        if (alias == null) {
            return;
        }
        String s = alias.trim().toLowerCase(Locale.ROOT);
        if (!s.isEmpty() && s.matches("[a-z0-9_]{1,32}")) {
            out.add(s);
        }
    }

    public static boolean isSensitive(String message) {
        Config.Aliases aliases = null;
        try {
            AuthManager rm = UniLoginMod.runtime();
            if (rm != null && rm.config() != null && rm.config().commands != null) {
                aliases = rm.config().commands.aliases;
            }
        } catch (Throwable ignored) {
            // runtime unavailable during early boot or unit tests
        }
        return isSensitive(message, aliases);
    }

    public static boolean isSensitive(String message, Config.Aliases aliases) {
        if (message == null || message.isEmpty()) {
            return false;
        }
        if (COMMAND_LINE.matcher(message).find()) {
            return true;
        }
        Pattern extra = customAliasPattern(aliases);
        if (extra != null && extra.matcher(message).find()) {
            return true;
        }
        // Any line that looks like a bare UniLogin command with arguments (defensive fallback).
        return message.contains("/login ") || message.contains("/register ") || message.contains("/changepassword ")
                || message.contains("/unregister ") || message.contains("/unilogin register")
                || message.contains("/unilogin changepassword");
    }

    static final class SensitiveFilter extends AbstractFilter {
        SensitiveFilter() {
            super(Result.NEUTRAL, Result.NEUTRAL);
        }

        @Override
        public Result filter(LogEvent event) {
            if (event == null) {
                return Result.NEUTRAL;
            }
            String msg = event.getMessage() == null ? null : event.getMessage().getFormattedMessage();
            return isSensitive(msg) ? Result.DENY : Result.NEUTRAL;
        }

        @Override
        public Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
            String text = msg == null ? null : msg.getFormattedMessage();
            return isSensitive(text) ? Result.DENY : Result.NEUTRAL;
        }

        @Override
        public Result filter(Logger logger, Level level, Marker marker, Object msg, Throwable t) {
            return isSensitive(msg == null ? null : String.valueOf(msg)) ? Result.DENY : Result.NEUTRAL;
        }

        @Override
        public Result filter(Logger logger, Level level, Marker marker, String msg, Object... params) {
            return isSensitive(msg) ? Result.DENY : Result.NEUTRAL;
        }
    }
}
