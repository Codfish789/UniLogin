package io.github.codfish789.unilogin.util;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Minimal logging facade backed by {@code java.util.logging} for Minecraft 1.6.4.
 *
 * <p>Minecraft 1.6.4 / Forge 9.11 predate log4j2 (the 1.7.10 branch's logging backend) and
 * FML routes its console through java.util.logging. This tiny shim keeps the pure core
 * packages free of any logging dependency while retaining log4j2-style {@code {}} message
 * formatting. It never logs passwords, hashes, keys or tokens by itself: callers only pass
 * already-safe values (the same rule as the contract's audit/logging redaction).</p>
 */
public final class Log {

    private final Logger logger;

    private Log(String name) {
        this.logger = Logger.getLogger(name);
    }

    public static Log getLogger(String name) {
        return new Log(name);
    }

    public void info(String fmt, Object... args) {
        log(Level.INFO, fmt, args);
    }

    public void warn(String fmt, Object... args) {
        log(Level.WARNING, fmt, args);
    }

    public void error(String fmt, Object... args) {
        log(Level.SEVERE, fmt, args);
    }

    public void debug(String fmt, Object... args) {
        if (logger.isLoggable(Level.FINE)) {
            log(Level.FINE, fmt, args);
        }
    }

    private void log(Level level, String fmt, Object[] args) {
        try {
            Throwable thrown = null;
            Object[] effective = args == null ? new Object[0] : args;
            if (effective.length > 0 && effective[effective.length - 1] instanceof Throwable) {
                thrown = (Throwable) effective[effective.length - 1];
            }
            String msg = format(fmt, effective, thrown);
            if (thrown != null) {
                logger.log(level, msg, thrown);
            } else {
                logger.log(level, msg);
            }
        } catch (Throwable ignored) {
            // Logging must never break the auth pipeline.
        }
    }

    private static String format(String fmt, Object[] args, Throwable thrown) {
        if (fmt == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(fmt.length() + 32);
        int argIndex = 0;
        int i = 0;
        while (i < fmt.length()) {
            char c = fmt.charAt(i);
            if (c == '{' && i + 1 < fmt.length() && fmt.charAt(i + 1) == '}') {
                if (argIndex < args.length && args[argIndex] != thrown) {
                    sb.append(args[argIndex] == null ? "null" : String.valueOf(args[argIndex]));
                    argIndex++;
                    i += 2;
                    continue;
                }
                sb.append("{}");
                i += 2;
                continue;
            }
            if (c == '\\' && i + 1 < fmt.length() && fmt.charAt(i + 1) == '{') {
                sb.append('{');
                i += 2;
                continue;
            }
            sb.append(c);
            i++;
        }
        // Append unused non-throwable args so nothing is silently lost.
        for (; argIndex < args.length; argIndex++) {
            if (args[argIndex] == thrown) {
                continue;
            }
            sb.append(' ').append(args[argIndex] == null ? "null" : String.valueOf(args[argIndex]));
        }
        return sb.toString();
    }
}
