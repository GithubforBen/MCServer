package com.benschnorr.utils.server;

import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Checks the pieces the launcher uses to follow a server's JVM: finding it by its PID file and ending it.
 * Works with real child processes. Run like {@code WorldBackupCheck}; exits non-zero when something is wrong.
 */
public final class ServerLifecycleCheck {

    private static int failed;
    private static int passed;

    public static void main(String[] args) throws Exception {
        if (args.length >= 1) {
            holdLock(args[0]);
            return;
        }
        processMatching();
        unrecordedProcess();
        endingProcesses();
        worldLock();
        lingering();
        proxyBindAddress();
        proxyProbe();
        watchedByTheWatchdog();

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

    // spec: server-lifecycle#process-without-a-recorded-id
    // spec: server-lifecycle#java-process-of-another-directory-without-a-recorded-id
    // spec: server-lifecycle#launcher-restarts-while-a-pre-update-server-process-survived
    private static void unrecordedProcess() throws Exception {
        File server = Files.createTempDirectory("SURVIVAL").toFile();
        File elsewhere = Files.createTempDirectory("LOBBY").toFile();
        ServerProcess tracked = new ServerProcess(server);
        File lock = new File(server, "world/session.lock");
        lock.getParentFile().mkdirs();
        Files.writeString(lock.toPath(), "☃");

        // a JVM of another server: right kind of process, wrong directory
        Process other = holder(elsewhere, new File(elsewhere, "other.lock"));
        check("a java -jar elsewhere is not the server", tracked.find().isEmpty());
        other.destroyForcibly().waitFor();

        // the 2026-12-05 case: a JVM from the launcher before PID files holds the world, no .server.pid
        Process old = holder(server, lock);
        check("the unrecorded JVM holds the world", WorldLock.isHeld(server));
        check("no PID file", !tracked.isRecorded());
        check("the JVM in the server directory is found without a PID file",
                tracked.find().map(ProcessHandle::pid).orElse(-1L) == old.pid());
        Files.writeString(new File(server, ServerProcess.PID_FILE).toPath(), "999999999");
        check("a stale PID file does not hide it",
                tracked.find().map(ProcessHandle::pid).orElse(-1L) == old.pid());
        boolean forced = ServerProcess.end(tracked.find().orElseThrow(), () -> { }, 2_000L);
        check("it can be ended", !old.isAlive() && !forced);
        check("and the world is free afterwards", !WorldLock.isHeld(server));
        check("nothing is found once it is gone", tracked.find().isEmpty());

        check("a shell is no java", !ServerProcess.isJava("/bin/sh"));
        check("a java binary is java", ServerProcess.isJava("/usr/lib/jvm/java-25/bin/java"));
        check("an unknown binary is no java", !ServerProcess.isJava(null));
    }

    /** Starts a second JVM in the given directory that holds the lock file, with {@code -jar} on its command line. */
    private static Process holder(File directory, File lock) throws Exception {
        if (!lock.exists()) Files.writeString(lock.toPath(), "☃");
        String javaBinary = ProcessHandle.current().info().command().orElse("java");
        Process process = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
                ServerLifecycleCheck.class.getName(), lock.getAbsolutePath(), "-jar").directory(directory).start();
        String said = new String(process.getInputStream().readNBytes(6));
        check("the second JVM took the lock", "locked".equals(said));
        return process;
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

    // spec: server-lifecycle#world-locked-by-an-unknown-process
    private static void worldLock() throws Exception {
        File server = Files.createTempDirectory("SURVIVAL").toFile();
        check("a world without a lock file is free", !WorldLock.isHeld(server));
        File lock = new File(server, "world/session.lock");
        lock.getParentFile().mkdirs();
        Files.writeString(lock.toPath(), "☃");
        check("an unheld lock file is free", !WorldLock.isHeld(server));

        // the real case: another JVM holds the world, the way a hung paper server does
        String javaBinary = ProcessHandle.current().info().command().orElse("java");
        Process holder = new ProcessBuilder(javaBinary, "-cp", System.getProperty("java.class.path"),
                ServerLifecycleCheck.class.getName(), lock.getAbsolutePath()).start();
        String said = new String(holder.getInputStream().readNBytes(6));
        check("the second JVM took the lock", "locked".equals(said));
        check("a lock held by another process is seen", WorldLock.isHeld(server));
        holder.destroyForcibly().waitFor();
        check("the lock is free once that process is gone", !WorldLock.isHeld(server));

        try (FileChannel channel = FileChannel.open(lock.toPath(),
                StandardOpenOption.WRITE); var held = channel.lock()) {
            check("a lock held inside the launcher is seen", WorldLock.isHeld(server));
        }

        Files.writeString(new File(server, "server.properties").toPath(), "motd=x\nlevel-name=farmwelt\n");
        check("level-name picks the world folder",
                WorldLock.lockFile(server).equals(new File(server, "farmwelt/session.lock")));
    }

    // spec: server-lifecycle#server-hangs-while-shutting-down-on-its-own
    // spec: server-lifecycle#requested-stop-does-not-finish
    // spec: server-lifecycle#server-shuts-down-normally
    private static void lingering() {
        long closed = 1_000_000L;
        long minute = 60_000L;
        check("a fresh closed port waits", LingerPolicy.judge(closed + minute, closed, 0) == LingerPolicy.Verdict.WAIT);
        check("exactly two minutes still waits",
                LingerPolicy.judge(closed + 2 * minute, closed, 0) == LingerPolicy.Verdict.WAIT);
        check("past two minutes without a stop is hung",
                LingerPolicy.judge(closed + 2 * minute + 1, closed, 0) == LingerPolicy.Verdict.HUNG);
        check("a requested stop gets three minutes, not two",
                LingerPolicy.judge(closed + 2 * minute + 1, closed, closed) == LingerPolicy.Verdict.WAIT);
        check("past three minutes a requested stop timed out",
                LingerPolicy.judge(closed + 3 * minute + 1, closed, closed) == LingerPolicy.Verdict.STOP_TIMED_OUT);
        check("the stop counts from when it was requested",
                LingerPolicy.judge(closed + 4 * minute, closed, closed + 2 * minute) == LingerPolicy.Verdict.WAIT);
    }

    // spec: server-lifecycle#proxy-bound-to-all-addresses
    // spec: server-lifecycle#bind-address-cannot-be-read
    private static void proxyBindAddress() throws Exception {
        File proxy = Files.createTempDirectory("VELOCITY").toFile();
        File toml = new File(proxy, "velocity.toml");
        check("no velocity.toml is probed on loopback", ProxyAddress.probeHost(toml).equals("127.0.0.1"));
        check("a fixed address is probed there", probeHostFor(toml, "bind = \"179.61.251.18:25565\"").equals("179.61.251.18"));
        check("all addresses are probed on loopback", probeHostFor(toml, "bind = \"0.0.0.0:25565\"").equals("127.0.0.1"));
        check("all v6 addresses are probed on loopback", probeHostFor(toml, "bind = \"[::]:25565\"").equals("127.0.0.1"));
        check("a v6 address is probed there", probeHostFor(toml, "bind = \"[2001:db8::1]:25565\"").equals("2001:db8::1"));
        check("an empty host is probed on loopback", probeHostFor(toml, "bind = \":25565\"").equals("127.0.0.1"));
        check("a host name is probed by name", probeHostFor(toml, "bind = \"localhost:25565\"").equals("localhost"));
        check("no bind line is probed on loopback",
                probeHostFor(toml, "player-info-forwarding-mode = \"modern\"").equals("127.0.0.1"));
        check("a key that only starts with bind is no bind line",
                probeHostFor(toml, "bind-extra = \"10.0.0.1:1\"\nbind = \"10.0.0.2:25565\"").equals("10.0.0.2"));
        check("an unquoted value with a comment", probeHostFor(toml, "bind = 10.0.0.3:25565 # x").equals("10.0.0.3"));
    }

    // spec: server-lifecycle#proxy-bound-to-a-fixed-address-stays-up
    private static void proxyProbe() throws Exception {
        // the 2026-12-05 case: the proxy listens on one address only, which is not loopback
        try (ServerSocket listener = new ServerSocket()) {
            listener.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.2"), 0));
            int port = listener.getLocalPort();
            File toml = new File(Files.createTempDirectory("VELOCITY").toFile(), "velocity.toml");
            String host = probeHostFor(toml, "bind = \"127.0.0.2:" + port + "\"");
            check("a proxy on a fixed address is reached there", ServerInstance.isPortOpen(host, port));
            check("and is not reached on loopback", !ServerInstance.isPortOpen("127.0.0.1", port));
        }
        int closed;
        try (ServerSocket gone = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            closed = gone.getLocalPort();
        }
        check("a closed port is closed", !ServerInstance.isPortOpen("127.0.0.1", closed));
    }

    // spec: server-lifecycle#proxy-killed-as-hung-comes-back
    private static void watchedByTheWatchdog() {
        check("the proxy is watched without an autostart entry",
                AutostartWatchdog.watchedNames(List.of("LOBBY", "SURVIVAL")).equals(List.of("VELOCITY", "LOBBY", "SURVIVAL")));
        check("the proxy is watched with no autostart at all",
                AutostartWatchdog.watchedNames(List.of()).equals(List.of("VELOCITY")));
        check("the proxy is watched once when it is listed too",
                AutostartWatchdog.watchedNames(List.of("LOBBY", "velocity")).equals(List.of("VELOCITY", "LOBBY")));
        check("blank entries are skipped",
                AutostartWatchdog.watchedNames(java.util.Arrays.asList("", null, " LOBBY ")).equals(List.of("VELOCITY", "LOBBY")));
    }

    private static String probeHostFor(File toml, String content) throws Exception {
        Files.writeString(toml.toPath(), "config-version = \"2.9\"\n" + content + "\n");
        return ProxyAddress.probeHost(toml);
    }

    /** Runs in a second JVM: holds the lock on the given file until it is killed. */
    private static void holdLock(String path) throws Exception {
        try (FileChannel channel = FileChannel.open(Path.of(path),
                StandardOpenOption.WRITE); var held = channel.lock()) {
            System.out.print("locked");
            System.out.flush();
            Thread.sleep(120_000L);
        }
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
