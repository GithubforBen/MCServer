package com.benschnorr.utils.server;

/**
 * Decides what happens to a server whose port is closed while its JVM is still running.
 * <p>
 * A closed port alone means nothing: paper closes it first and saves its worlds afterwards. But a JVM that is
 * still there minutes later is stuck, and it keeps its world locked for as long as it lives - on 2026-11-30
 * that was three days. Pure, so {@code ServerLifecycleCheck} can test it.
 * see knowledge: /decisions/server-process-tracked-by-pid.md
 */
public final class LingerPolicy {

    /** How long a server that closed its port on its own may take to exit before it counts as hung. */
    public static final long HUNG_AFTER_MS = 2 * 60_000L;
    /** How long a requested stop may take, the same limit the network restart has always used. */
    public static final long STOP_TIMEOUT_MS = 3 * 60_000L;

    /** What to do with such a server. */
    public enum Verdict {
        /** Leave it, it is still within its time. */
        WAIT,
        /** It closed its port on its own and did not exit: kill it, it may be started again. */
        HUNG,
        /** Somebody stopped it and it did not finish: kill it, it stays off. */
        STOP_TIMED_OUT
    }

    private LingerPolicy() {
    }

    /**
     * @param now             the current time in ms
     * @param portClosedSince since when the port has been closed, in ms
     * @param stopRequestedAt when a stop was requested, {@code 0} when nobody asked
     * @return what to do
     */
    public static Verdict judge(long now, long portClosedSince, long stopRequestedAt) {
        if (stopRequestedAt > 0) {
            return now - stopRequestedAt > STOP_TIMEOUT_MS ? Verdict.STOP_TIMED_OUT : Verdict.WAIT;
        }
        return now - portClosedSince > HUNG_AFTER_MS ? Verdict.HUNG : Verdict.WAIT;
    }
}
