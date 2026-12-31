package io.github.codfish789.unilogin.core.util;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

/**
 * Log4j2 {@link AbstractFilter} that blocks/redacts any log event carrying UniLogin password
 * command arguments (including configured aliases) so plaintext passwords from vanilla command
 * logging or exception dumps never reach console output or {@code latest.log}.
 */
public final class Log4jCommandFilter extends AbstractFilter {
    private static final Object LOCK = new Object();
    private static volatile Log4jCommandFilter INSTANCE;
    private volatile CommandLogRedactor.RuleSet rules;

    private Log4jCommandFilter(CommandLogRedactor.RuleSet rules) {
        this.rules = rules;
    }

    /** Installs the filter idempotently on the active Log4j2 LoggerContext and updates active aliases. */
    public static void installOrUpdate(UniLoginConfig.Commands commands) {
        CommandLogRedactor.RuleSet next = CommandLogRedactor.fromConfig(commands);
        synchronized (LOCK) {
            if (INSTANCE != null) {
                INSTANCE.rules = next;
                return;
            }
            try {
                org.apache.logging.log4j.spi.LoggerContext rawCtx = LogManager.getContext(false);
                if (rawCtx instanceof LoggerContext ctx) {
                    Log4jCommandFilter filter = new Log4jCommandFilter(next);
                    filter.start();
                    Configuration config = ctx.getConfiguration();
                    if (config != null) {
                        config.addFilter(filter);
                    }
                    ctx.getRootLogger().addFilter(filter);
                    ctx.updateLoggers();
                    INSTANCE = filter;
                }
            } catch (Throwable ignored) {
                // Non-Log4j2 runtime (e.g. slf4j-simple in unit tests): no-op.
            }
        }
    }

    private Result evaluate(String text) {
        if (text != null && CommandLogRedactor.containsSensitiveArguments(text, this.rules)) {
            return Result.DENY;
        }
        return Result.NEUTRAL;
    }

    @Override
    public Result filter(LogEvent event) {
        if (event == null || event.getMessage() == null) {
            return Result.NEUTRAL;
        }
        return evaluate(event.getMessage().getFormattedMessage());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
        return msg == null ? Result.NEUTRAL : evaluate(msg.getFormattedMessage());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Object msg, Throwable t) {
        return msg == null ? Result.NEUTRAL : evaluate(String.valueOf(msg));
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object p0) {
        return filter(logger, level, marker, msg, new Object[]{p0});
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object p0, Object p1) {
        return filter(logger, level, marker, msg, new Object[]{p0, p1});
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object p0, Object p1, Object p2) {
        return filter(logger, level, marker, msg, new Object[]{p0, p1, p2});
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object... params) {
        if (msg == null) {
            return Result.NEUTRAL;
        }
        if (evaluate(msg) == Result.DENY) {
            return Result.DENY;
        }
        if (params != null) {
            for (Object p : params) {
                if (p != null && evaluate(String.valueOf(p)) == Result.DENY) {
                    return Result.DENY;
                }
            }
        }
        return Result.NEUTRAL;
    }
}
