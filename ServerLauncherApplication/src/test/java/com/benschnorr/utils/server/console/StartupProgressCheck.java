package com.benschnorr.utils.server.console;

import com.benschnorr.types.ServerPhase;

/**
 * Checks what {@link StartupProgress} reads out of a console: the server coming up, and a start that fails,
 * using the console lines of the failed SURVIVAL starts of 2026-11-30. Exits non-zero when something is wrong.
 */
public final class StartupProgressCheck {

    private static int failed;
    private static int passed;

    public static void main(String[] args) {
        comesUp();
        lockedWorld();
        failureWithoutCause();

        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    // spec: server-lifecycle#server-comes-up
    private static void comesUp() {
        StartupProgress progress = new StartupProgress();
        progress.onLaunched();
        progress.onLine("[17:07:41] [ServerMain/INFO]: [bootstrap] Loading Paper 26.3-140-main@977da0d for Minecraft 26.3");
        progress.onLine("[17:08:20] [Server thread/INFO]: Done preparing level \"world\" (3.887s)");
        check("done preparing a level is not done", progress.getPhase() != ServerPhase.READY);
        progress.onLine("[17:08:39] [Server thread/INFO]: Done (62.936s)! For help, type \"help\"");
        check("the Done line makes it ready", progress.getPhase() == ServerPhase.READY);
        check("a healthy start has no failure", progress.getFailure() == null);
    }

    // spec: server-lifecycle#world-is-locked-during-start
    private static void lockedWorld() {
        StartupProgress progress = new StartupProgress();
        progress.onLaunched();
        progress.onLine("[20:01:51] [DataConverter MCTypeRegistry init thread/INFO]: Finished initialising converters for DataConverter in 667.4ms");
        progress.onLine("[20:01:51] [ServerMain/ERROR]: Failed to start the minecraft server");
        check("the marker alone is already a failure", progress.getFailure() != null);
        progress.onLine("net.minecraft.util.DirectoryLock$LockException: /home/ben/MCServer/servers/SURVIVAL/./world/session.lock: already locked (possibly by other Minecraft instance?)");
        progress.onLine("\tat net.minecraft.util.DirectoryLock$LockException.alreadyLocked(DirectoryLock.java:94) ~[paper-26.3.jar:26.3-140-977da0d]");
        check("the cause replaces the marker",
                progress.getFailure() != null && progress.getFailure().startsWith("net.minecraft.util.DirectoryLock$LockException"));
        check("the lock is named", progress.getFailure() != null && progress.getFailure().contains("session.lock"));
        check("a failed start is never ready", progress.getPhase() != ServerPhase.READY);
        progress.reset();
        check("a new start forgets the failure", progress.getFailure() == null);
    }

    private static void failureWithoutCause() {
        StartupProgress progress = new StartupProgress();
        progress.onLaunched();
        progress.onLine("[20:01:51] [ServerMain/ERROR]: Failed to start the minecraft server");
        progress.onLine("\tat net.minecraft.server.Main.main(Main.java:198) ~[paper-26.3.jar:26.3-140-977da0d]");
        check("a stack frame is no cause", "Failed to start the minecraft server".equals(progress.getFailure()));
    }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAILED: " + what);
        }
    }
}
