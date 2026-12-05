package com.benschnorr.utils.server;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The java process of one server, found through the PID its start command writes into the server directory.
 * <p>
 * The launcher used to know a server only by its tmux session and its port. A JVM that outlived its session -
 * one that hung in its shutdown hook - was invisible from then on, kept its world locked, and every new start
 * died on that lock. The operating system knows the process for as long as it exists, so that is who is asked.
 * see knowledge: /decisions/server-process-tracked-by-pid.md
 */
public final class ServerProcess {

    /** The file in the server directory the start command writes the PID into. */
    public static final String PID_FILE = ".server.pid";
    /** How long after a start a missing PID file still means "the shell has not got to it yet". */
    public static final long LAUNCH_WINDOW_MS = 15_000L;
    /** How long an ended process gets to go away after SIGKILL before the launcher stops waiting. */
    private static final long FORCED_WAIT_MS = 10_000L;
    /** How long a process gets to react to the tmux hangup before it is sent SIGTERM as well. */
    private static final long HANGUP_WAIT_MS = 1_000L;

    private final File directory;

    /**
     * @param directory the server directory, which is also the working directory of its JVM
     */
    public ServerProcess(File directory) {
        this.directory = directory;
    }

    /**
     * The words typed in front of the java command: the shell writes its own PID, then {@code exec} turns that
     * same process into the JVM - so the file holds the JVM's PID without anybody parsing {@code ps}.
     *
     * @return the prefix, ending in a space
     */
    public static String launchPrefix() {
        return "echo $$ > " + PID_FILE + " && exec ";
    }

    /**
     * Removes the PID file of an earlier run, so a new start never reads the old process.
     */
    public void forget() {
        File file = pidFile();
        if (file.exists() && !file.delete()) {
            System.out.println("Could not delete " + file.getAbsolutePath());
        }
    }

    /**
     * @return whether a PID file exists at all
     */
    public boolean isRecorded() {
        return pidFile().isFile();
    }

    /**
     * @return the PID the file holds, empty when there is no readable one
     */
    public OptionalLong recordedPid() {
        try {
            String text = Files.readString(pidFile().toPath(), StandardCharsets.UTF_8).trim();
            return text.isEmpty() ? OptionalLong.empty() : OptionalLong.of(Long.parseLong(text));
        } catch (IOException | NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    /**
     * @return the live JVM of this server - by its PID file, else by its working directory - empty when none runs
     */
    public Optional<ProcessHandle> find() {
        OptionalLong pid = recordedPid();
        if (pid.isPresent()) {
            Optional<ProcessHandle> recorded = ProcessHandle.of(pid.getAsLong())
                    .filter(ProcessHandle::isAlive)
                    .filter(process -> matches(process.info().commandLine().orElse(null),
                            workingDirectory(process.pid()), directory.toPath()));
            if (recorded.isPresent()) return recorded;
        }
        return findUnrecorded();
    }

    /**
     * A JVM started before the launcher wrote PID files - or whose file is gone - is still this server's when
     * it runs {@code java -jar} in the server directory. Stricter than {@link #matches}: an unreadable working
     * directory says nothing here, or any java process would do.
     * see knowledge: /decisions/server-process-tracked-by-pid.md
     *
     * @return the live JVM running in this server's directory, empty when there is none
     */
    Optional<ProcessHandle> findUnrecorded() {
        Path own;
        try {
            own = directory.toPath().toRealPath();
        } catch (IOException e) {
            return Optional.empty();
        }
        long self = ProcessHandle.current().pid();
        return ProcessHandle.allProcesses()
                .filter(process -> process.pid() != self)
                .filter(process -> isJava(process.info().command().orElse(null)))
                .filter(process -> {
                    Path cwd = workingDirectory(process.pid());
                    return cwd != null && matches(process.info().commandLine().orElse(null), cwd, own);
                })
                .filter(ProcessHandle::isAlive)
                .findFirst();
    }

    /**
     * @param command a process's executable, {@code null} when unknown
     * @return whether it is a java binary - not the shell that is about to exec one
     */
    static boolean isJava(String command) {
        if (command == null) return false;
        Path name = Path.of(command).getFileName();
        return name != null && name.toString().equals("java");
    }

    private File pidFile() {
        return new File(directory, PID_FILE);
    }

    /**
     * @param pid a process
     * @return its working directory, or {@code null} when it can not be read (no {@code /proc}, other user)
     */
    static Path workingDirectory(long pid) {
        try {
            return Path.of("/proc", Long.toString(pid), "cwd").toRealPath();
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    /**
     * Whether a process is the JVM of the given server. A PID is reused once its process is gone, and every
     * paper server runs a jar of the same name, so the working directory has to match too.
     *
     * @param commandLine      the process's command line, {@code null} when unknown
     * @param workingDirectory the process's working directory, {@code null} when unknown
     * @param serverDirectory  the server directory
     * @return whether it is that server's JVM
     */
    static boolean matches(String commandLine, Path workingDirectory, Path serverDirectory) {
        if (commandLine == null || !commandLine.contains("-jar")) return false;
        if (workingDirectory == null) return true;
        try {
            return workingDirectory.equals(serverDirectory.toRealPath());
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Ends a process for good. It is asked first - the hangup, then SIGTERM, which also reaches a JVM that is
     * in no tmux session any more - and forced with SIGKILL once the grace is over. A JVM whose shutdown hook
     * hangs ignores both requests, which is exactly the case this exists for.
     *
     * @param process the process
     * @param hangup  what asks it first (killing its tmux session); run before anything else
     * @param graceMs how long it gets in total before it is forced
     * @return whether it had to be forced
     */
    public static boolean end(ProcessHandle process, Runnable hangup, long graceMs) {
        long deadline = System.currentTimeMillis() + graceMs;
        hangup.run();
        if (waitFor(process, Math.min(HANGUP_WAIT_MS, graceMs))) return false;
        process.destroy();
        if (waitFor(process, deadline - System.currentTimeMillis())) return false;
        process.destroyForcibly();
        waitFor(process, FORCED_WAIT_MS);
        return true;
    }

    /**
     * @param process a process
     * @param ms      how long to wait at most
     * @return whether it is gone
     */
    static boolean waitFor(ProcessHandle process, long ms) {
        if (ms <= 0) return !process.isAlive();
        try {
            process.onExit().get(ms, TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException | ExecutionException e) {
            return !process.isAlive();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return !process.isAlive();
        }
    }
}
