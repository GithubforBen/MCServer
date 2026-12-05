package com.benschnorr.utils.server;

import com.benschnorr.Main;
import com.benschnorr.api.UUIDFetcher;
import com.benschnorr.communication.ListenerAdapter;
import com.benschnorr.types.FileType;
import com.benschnorr.types.Server;
import com.benschnorr.types.ServerPhase;
import com.benschnorr.types.ServerTemplate;
import com.benschnorr.utils.server.console.ConsoleBuffer;
import com.benschnorr.utils.server.console.ConsoleTailer;
import com.benschnorr.utils.server.console.StartupProgress;
import org.bukkit.configuration.file.YamlConfiguration;

import javax.net.SocketFactory;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

public class ServerInstance {

    /** How long a server may take to open its port before it counts as dead. */
    private static final long STARTUP_GRACE_MS = 180_000L;
    /** The port the proxy listens on - it has no server port of its own. */
    private static final int PROXY_PORT = 25565;
    /** The file tmux pipes the console output of the server into. */
    private static final String CONSOLE_LOG = "console.log";
    /** How long a server that is being killed gets to shut down before it is forced (SIGKILL). */
    private static final long KILL_GRACE_MS = 60_000L;

    private final ListenerAdapter.ServerName name;
    private final File directory;
    private final FileType.SERVER jarFile;
    private final ServerTemplate template;
    private Process process;
    private final int allocatedMemoryMB;
    private final FileType.PLUGIN[] plugins;
    private long startedAt;
    private boolean stopRequested;
    /** When a stop was asked for, {@code 0} while nobody asked. */
    private volatile long stopRequestedAt;
    /** The JVM of this server, found through the PID file its start command writes. */
    private final ServerProcess jvm;
    private final ConsoleBuffer console = new ConsoleBuffer();
    private ConsoleTailer consoleTailer;
    private final StartupProgress progress = new StartupProgress();
    /** Keeps the progress fed with console lines, closed when the console capture is torn down. */
    private ConsoleBuffer.Subscription progressSubscription;

    public ServerInstance(ListenerAdapter.ServerName name, int allocatedMemoryMB, FileType.SERVER jarFile, FileType.PLUGIN[] plugins) throws Exception {
        this(name, allocatedMemoryMB, jarFile, plugins, ServerTemplate.forServerName(name.toString()));
    }

    public ServerInstance(ListenerAdapter.ServerName name, int allocatedMemoryMB, FileType.SERVER jarFile,
                          FileType.PLUGIN[] plugins, ServerTemplate template) throws Exception {
        this.name = name;
        this.allocatedMemoryMB = allocatedMemoryMB;
        this.jarFile = jarFile;
        this.template = template;
        this.directory = new File("./servers/" + name + "/");
        this.plugins = plugins;
        if (!directory.exists()) {
            directory.mkdirs();
        }
        this.jvm = new ServerProcess(directory);
        switch (jarFile) {
            case PAPER -> {
                YamlConfiguration config = Main.getInstance().getConfiguration().getConfig();
                List<String> ops = config.getStringList("ops");
                List<String> whitelist = config.getStringList("whitelist");
                new PaperConfigurator(name, true, ops.stream().map((x) -> UUIDFetcher.findUUIDByName(x, true)).toList(),
                        whitelist.toArray(new String[0]), directory.getAbsolutePath(), plugins, template).configure();
                break;
            }
            case VELOCITY -> {
                new VelocityConfigurator(directory.getAbsolutePath(), 25565, plugins).configure();
            }
        }
    }

    /**
     * Runs a command without splitting it on spaces, for arguments that contain some.
     *
     * @param command the command and its arguments, already separated
     */
    private void exec(String... command) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(command).directory(directory);
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        pb.start();
    }

    public void start() throws IOException {
        System.out.println("Starting server " + name + (name.isJoinable() ? " on port " + name.getPort() : ""));
        startedAt = System.currentTimeMillis();
        stopRequested = false;
        stopRequestedAt = 0L;
        progress.reset();
        // an old PID file would make the new start look like the old process
        jvm.forget();
        createSession();
        // the proxy keeps the plain start it always had: it holds no world, and its heap is small either way
        String jvmFlags = jarFile == FileType.SERVER.PAPER
                ? String.join(" ", JvmFlags.forGameServer(allocatedMemoryMB))
                : "-Xmx" + allocatedMemoryMB + "m";
        // exec turns the shell into the JVM, so the PID it writes first is the JVM's
        // see knowledge: /decisions/server-process-tracked-by-pid.md
        String command = ServerProcess.launchPrefix() + quote(javaBinary()) + " " + jvmFlags + " -jar "
                + quote(FileType.SERVER.getFileName(jarFile));
        ProcessBuilder pb = new ProcessBuilder("tmux", "send-keys", "-t", session(), command, "C-m").directory(directory);
        System.out.println(pb.command());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        process = pb.start();
        // before the capture, so a line that arrives immediately is not overwritten by the launch itself
        progress.onLaunched();
        startConsoleCapture();
        // launched, not started: whether it comes up is only known once it says "Done" - or fails
        System.out.println("Server " + name + " launched");
    }

    /**
     * @return the name of the tmux session this server runs in
     */
    private String session() {
        return "server-" + name;
    }

    /**
     * The server is started from a shell inside tmux, and that shell resolves {@code java} from the PATH -
     * which is not necessarily the JDK the launcher runs on. Paper refuses to boot on a release older than
     * the one it was built for, so the server has to be started with this exact JVM.
     *
     * @return the absolute path of the java binary running the launcher
     */
    private static String javaBinary() {
        File binary = new File(System.getProperty("java.home"), "bin/java");
        return binary.isFile() ? binary.getAbsolutePath() : "java";
    }

    /**
     * @param value a word of the command line that is typed into the shell
     * @return the value quoted so a path containing spaces stays one argument
     */
    private static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /**
     * Creates the tmux session the server runs in, replacing one an earlier run left behind. A stale
     * session still holds that run's shell, and {@code send-keys} would type the start command into it
     * instead of into a fresh prompt. A session that still holds a live JVM never gets here: the handler
     * refuses that start, because killing the session is what hung SURVIVAL on 2026-11-30.
     */
    private void createSession() throws IOException {
        // no session to replace on the first start, so a failure here is normal and ignored
        runAndWait("tmux", "kill-session", "-t", session());
        if (!runAndWait("tmux", "new-session", "-d", "-s", session())) {
            throw new IOException("Could not create the tmux session " + session() + " for " + name);
        }
    }

    /**
     * Runs a command and waits for it, so the session exists before anything is sent to it.
     *
     * @param command the command and its arguments
     * @return whether it finished successfully
     */
    private boolean runAndWait(String... command) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(command).directory(directory);
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        try {
            return pb.start().waitFor() == 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running " + String.join(" ", command), e);
        }
    }

    /**
     * Starts collecting the console output of the server.
     * <p>
     * The server itself runs inside tmux, so nothing it prints ever reaches this process - the reader
     * thread that used to sit here watched the {@code tmux send-keys} process, which exits after a
     * millisecond, and therefore never read a single line. {@code tmux pipe-pane} writes the output of the
     * pane into a file instead, and {@link ConsoleTailer} follows that file.
     */
    private void startConsoleCapture() throws IOException {
        File log = new File(directory, CONSOLE_LOG);
        // start each run with an empty log, otherwise the view would open on the previous run
        if (log.exists() && !log.delete()) {
            System.out.println("Could not clear the old console log of " + name);
        }
        console.clear();
        exec("tmux", "pipe-pane", "-t", session(), "cat >> '" + log.getAbsolutePath() + "'");
        if (progressSubscription != null) progressSubscription.close();
        progressSubscription = console.subscribe(line -> {
            boolean wasReady = progress.getPhase() == ServerPhase.READY;
            progress.onLine(line);
            if (!wasReady && progress.getPhase() == ServerPhase.READY) {
                System.out.println("Server " + name + " is up");
            }
        });
        if (consoleTailer != null) consoleTailer.stop();
        consoleTailer = new ConsoleTailer(log, console);
        consoleTailer.start();
    }

    /**
     * Stops collecting console output and tells tmux to stop piping.
     */
    private void stopConsoleCapture() {
        if (progressSubscription != null) {
            progressSubscription.close();
            progressSubscription = null;
        }
        if (consoleTailer != null) {
            consoleTailer.stop();
            consoleTailer = null;
        }
        try {
            // pipe-pane without a command switches the pipe off again
            exec("tmux", "pipe-pane", "-t", session());
        } catch (IOException e) {
            System.out.println("Could not stop the console pipe of " + name + ": " + e.getMessage());
        }
    }

    /**
     * @return the recent console output of this server and the hook to watch it live
     */
    public ConsoleBuffer getConsole() {
        return console;
    }

    public void stop() throws IOException {
        System.out.println("Stopping server " + name);
        stopRequested = true;
        stopRequestedAt = System.currentTimeMillis();
        ServerHandler handler = com.benschnorr.Main.getInstance() == null ? null : com.benschnorr.Main.getInstance().getServerHandler();
        if (handler != null) handler.markStoppedOnPurpose(name);
        progress.onStopping();
        executeCommand("stop");
        stopConsoleCapture();
    }


    public void executeCommand(String command) throws IOException {
        System.out.println(command);
        // no new-session here: the command belongs to the running server, and creating a session would
        // only produce a fresh shell that swallows it
        ProcessBuilder pb = new ProcessBuilder("tmux", "send-keys", "-t", session(), command, "C-m").directory(directory);
        System.out.println(pb.command());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        process = pb.start();
    }

    /**
     * Whether the java process of this server is still there - which is not the same as {@link #isAlive()}.
     * <p>
     * A stopping server closes its port first and saves its worlds after that, so a closed port says the
     * server stopped taking players, not that it is done. The operating system is asked for the PID the
     * start command wrote, which keeps working when the tmux session is gone.
     *
     * @return whether the process is still running
     */
    public boolean isProcessRunning() {
        if (jvm.find().isPresent()) return true;
        // right after the start the shell may not have written the PID file yet
        return !jvm.isRecorded() && startedAt != 0
                && System.currentTimeMillis() - startedAt < ServerProcess.LAUNCH_WINDOW_MS;
    }

    /**
     * @return the PID of the running JVM, empty when there is none
     */
    public OptionalLong getPid() {
        Optional<ProcessHandle> process = jvm.find();
        return process.isPresent() ? OptionalLong.of(process.get().pid()) : OptionalLong.empty();
    }

    /**
     * Ends the server the hard way, for one that did not stop on its own in time. Its tmux session goes
     * first, which lets the shutdown hook save what it still can; a JVM whose shutdown hook hangs ignores
     * that, so it is forced after {@link #KILL_GRACE_MS}. Returns only once the process is gone.
     *
     * @return whether it had to be forced
     */
    public boolean kill() {
        stopConsoleCapture();
        Runnable hangup = () -> {
            try {
                new ProcessBuilder("tmux", "kill-session", "-t", session()).start().waitFor();
            } catch (IOException e) {
                System.out.println("Could not kill the tmux session of " + name + ": " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        Optional<ProcessHandle> process = jvm.find();
        if (process.isEmpty()) {
            hangup.run();
            return false;
        }
        System.out.println("Ending " + name + " (PID " + process.get().pid() + ")");
        boolean forced = ServerProcess.end(process.get(), hangup, KILL_GRACE_MS);
        System.out.println(forced
                ? name + " ignored the shutdown request for " + KILL_GRACE_MS / 1000 + " s - forced to end (SIGKILL)"
                : name + " has ended");
        return forced;
    }

    /**
     * @return why the last start failed, or {@code null} when it did not (or has not yet)
     */
    public String getFailure() {
        String reason = progress.getFailure();
        if (reason != null) return reason;
        if (!stopRequested && startedAt != 0 && progress.getPhase().isStartingUp() && !isProcessRunning()) {
            return "the java process ended before the server was up";
        }
        return null;
    }

    /**
     * @return when a stop was asked for, {@code 0} while nobody asked
     */
    public long getStopRequestedAt() {
        return stopRequestedAt;
    }

    public ListenerAdapter.ServerName getName() {
        return name;
    }

    public boolean isAlive() throws IOException {
        int port = name.isJoinable() ? name.getPort() : PROXY_PORT;
        if (!name.isJoinable() && jarFile != FileType.SERVER.VELOCITY) return isStarting();
        // the proxy listens where velocity.toml says, which is not loopback once server-ip is set
        // see knowledge: /decisions/proxy-probed-at-bind-address.md
        String host = jarFile == FileType.SERVER.VELOCITY
                ? ProxyAddress.probeHost(new File(directory, "velocity.toml"))
                : ProxyAddress.LOOPBACK;
        boolean reachable = isPortOpen(host, port);
        progress.onProbed(reachable);
        return reachable;
    }

    /**
     * @param host where to connect
     * @param port the port
     * @return whether something accepts a connection there within two seconds
     */
    static boolean isPortOpen(String host, int port) {
        try (Socket socket = SocketFactory.getDefault().createSocket()) {
            socket.setSoTimeout(5000);
            socket.connect(new InetSocketAddress(host, port), 2000);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * @return how far the server is with starting up
     */
    public ServerPhase getPhase() {
        return progress.getPhase();
    }

    /**
     * @return whether the server is still booting and therefore not reachable yet
     */
    public boolean isStarting() {
        if (stopRequested || startedAt == 0 || System.currentTimeMillis() - startedAt >= STARTUP_GRACE_MS) {
            return false;
        }
        // a start that failed is over, not slow: it leaves the list at once instead of after the grace
        return progress.getFailure() == null && isProcessRunning();
    }

    /**
     * @param online whether the server currently answers on its port
     * @return the snapshot that is sent to the rest of the network
     */
    public Server toServer(boolean online) {
        ServerPhase phase = stopRequested ? ServerPhase.STOPPING
                : (online || isStarting() ? progress.getPhase() : ServerPhase.OFFLINE);
        return new Server(name.toString(), name.getPort(), allocatedMemoryMB, template, jarFile, plugins,
                online || isStarting(), phase, progress.getPercent());
    }

    public File getDirectory() {
        return directory;
    }

    public int getAllocatedMemoryMB() {
        return allocatedMemoryMB;
    }

    public FileType.SERVER getJarFile() {
        return jarFile;
    }

    public FileType.PLUGIN[] getPlugins() {
        return plugins;
    }

    public ServerTemplate getTemplate() {
        return template;
    }
}
