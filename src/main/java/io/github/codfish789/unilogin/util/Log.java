package io.github.codfish789.unilogin.util;

/**
 * Minimal logging facade for Minecraft 1.6.4 / Forge 9.11.
 *
 * <p>Minecraft 1.6.4 / Forge 9.11 predate log4j2 (the 1.7.10 branch's logging backend) and
 * FML 6.4 redirects {@code System.out}/{@code System.err} through its own
 * {@code FMLRelaunchLog}; plain JUL loggers configured by FML do not receive our records
 * (they are silently dropped at the default level). Writing to the captured standard
 * streams guarantees the lines appear in the Forge server console/log as
 * {@code [STDOUT] [UniLogin] ...}. This shim keeps the pure core packages free of any
 * logging dependency while retaining log4j2-style {@code {}} message formatting.</p>
 *
 * <p>It never logs passwords, hashes, keys or tokens by itself: callers only pass already
 * safe values (the same redaction rule as the contract's audit/logging sections).</p>
 */
public final class Log {

    private static final String PREFIX = "[UniLogin] ";
    private final String name;

    private Log(String name) {
        this.name = name;
    }

    public static Log getLogger(String name) {
        return new Log(name);
    }

    public void info(String fmt, Object... args) {
        emit(false, "INFO", fmt, args);
    }

    public void warn(String fmt, Object... args) {
        emit(false, "WARN", fmt, args);
    }

    public void error(String fmt, Object... args) {
        emit(true, "ERROR", fmt, args);
    }

    public void debug(String fmt, Object... args) {
        if (Boolean.getBoolean("unilogin.debug") || "true".equalsIgnoreCase(System.getProperty("unilogin.debug"))) {
            emit(false, "DEBUG", fmt, args);
        }
    }

    private void emit(boolean err, String level, String fmt, Object[] args) {
        try {
            Throwable thrown = null;
            Object[] effective = args == null ? new Object[0] : args;
            if (effective.length > 0 && effective[effective.length - 1] instanceof Throwable) {
                thrown = (Throwable) effective[effective.length - 1];
            }
            String msg = PREFIX + "[" + level + "] " + format(fmt, effective, thrown);
            java.io.PrintStream ps = err ? System.err : System.out;
            ps.println(msg);
            if (thrown != null) {
                thrown.printStackTrace(ps);
            }
            ps.flush();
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
        for (; argIndex < args.length; argIndex++) {
            if (args[argIndex] == thrown) {
                continue;
            }
            sb.append(' ').append(args[argIndex] == null ? "null" : String.valueOf(args[argIndex]));
        }
        return sb.toString();
    }
}
