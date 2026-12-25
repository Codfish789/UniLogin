package io.github.codfish789.unilogin.coremod;

/**
 * Aborts NetHandlerLoginServer.tryAcceptPlayer after the new duplicate login connection has
 * been disconnected with the localized message. The existing session was never touched.
 * Stack trace capture is disabled because this is expected control flow, not an error.
 */
final class DuplicateLoginAbort extends RuntimeException {

    static final DuplicateLoginAbort INSTANCE = new DuplicateLoginAbort();

    private DuplicateLoginAbort() {
        super("UniLogin duplicate login rejected");
    }

    @Override
    public synchronized Throwable fillInStackTrace() {
        return this;
    }
}
