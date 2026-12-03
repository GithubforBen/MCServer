package com.benschnorr.utils.server;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Checks the pieces the launcher uses to follow a server's JVM: finding it by its PID file and ending it.
 * Works with real child processes. Run like {@code WorldBackupCheck}; exits non-zero when something is wrong.
 */
public final class ServerLifecycleCheck {

    private static int failed;
    private static int passed;

    public static void main(String[] args) throws Exception {
        processMatching();
        endingProcesses();

        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    // spec: server-lifecycle#stale-process-id-is-ignored
    private static void processMatching() throws Exception {
        File server = Files.createTempDirectory("SURVIVAL").toFile();
        File elsewhere = Files.createTempDirectory("LOBBY").toFile();
        ServerProcess tracked = new ServerProcess(server);

        check("no PID file, no process", tracked.find().isEmpty() && !tracked.isRecorded());
        Files.writeString(new File(server, ServerProcess.PID_FILE).toPath(), "not a number");
        check("garbage in the PID file, no process", tracked.find().isEmpty());

        // a reused PID that belongs to some other program
        Process unrelated = new ProcessBuilder("sleep", "60").directory(server).start();
        record(server, unrelated);
        check("a PID that is no java -jar is not the server", tracked.find().isEmpty());
        unrelated.destroyForcibly().waitFor();

        // another server's JVM: same kind of command line, other directory
        Process otherServer = new ProcessBuilder("sh", "-c", "sleep 60", "fake", "-jar", "paper.jar")
                .directory(elsewhere).start();
        record(server, otherServer);
        check("a java -jar in another directory is not the server", tracked.find().isEmpty());
        otherServer.destroyForcibly().waitFor();

        Process own = new ProcessBuilder("sh", "-c", "sleep 60", "fake", "-jar", "paper.jar")
                .directory(server).start();
        record(server, own);
        check("the server's own process is found", tracked.find().map(ProcessHandle::pid).orElse(-1L) == own.pid());
        own.destroyForcibly().waitFor();
        check("an ended process is not found", tracked.find().isEmpty());

        tracked.forget();
        check("forget removes the PID file", !tracked.isRecorded());
        check("the prefix records the shell and execs", ServerProcess.launchPrefix().startsWith("echo $$ > ")
                && ServerProcess.launchPrefix().endsWith("&& exec "));
        check("unknown working directory falls back to the command line",
                ServerProcess.matches("java -jar paper.jar", null, server.toPath()));
        check("no command line, no match", !ServerProcess.matches(null, server.toPath(), server.toPath()));
    }

    // spec: server-lifecycle#process-ignores-the-request-to-shut-down
    // spec: server-lifecycle#process-shuts-down-when-asked
    private static void endingProcesses() throws Exception {
        Process stubborn = new ProcessBuilder("sh", "-c", "trap '' TERM HUP; while :; do sleep 1; done").start();
        Thread.sleep(300);
        int[] hangups = {0};
        long started = System.currentTimeMillis();
        boolean forced = ServerProcess.end(stubborn.toHandle(), () -> hangups[0]++, 2_000L);
        long took = System.currentTimeMillis() - started;
        check("the hangup is sent first", hangups[0] == 1);
        check("a process that ignores the requests is forced", forced);
        check("it is gone afterwards", !stubborn.isAlive());
        check("it got its grace first", took >= 2_000L);

        Process polite = new ProcessBuilder("sleep", "600").start();
        started = System.currentTimeMillis();
        forced = ServerProcess.end(polite.toHandle(), () -> { }, 60_000L);
        took = System.currentTimeMillis() - started;
        check("a process that exits on SIGTERM is not forced", !forced);
        check("and the kill returns right after it exited", !polite.isAlive() && took < 5_000L);
    }

    private static void record(File server, Process process) throws Exception {
        Files.writeString(Path.of(server.getPath(), ServerProcess.PID_FILE), Long.toString(process.pid()));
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
