package com.benschnorr.utils.server;

import com.benschnorr.Main;
import com.benschnorr.communication.ListenerAdapter;
import com.benschnorr.communication.events.server.ServerRegisteredEvent;
import com.benschnorr.communication.events.server.ServerUnregisteredEvent;
import com.benschnorr.types.FileType;
import com.benschnorr.types.Server;
import com.benschnorr.types.ServerTemplate;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Runs the servers of the network.
 * <p>
 * There is no fixed list of servers anymore: any name can be started, a free port is assigned and
 * remembered, and the rest of the network is told about it. That means an unlimited number of servers - for
 * example one per event - can run next to each other.
 * <p>
 * {@link #getInstances()} holds the servers that are online or still starting. A server whose port closed
 * while its JVM keeps running moves to a second list and is followed until the JVM exits; one that does not
 * exit in time is killed. see knowledge: /decisions/server-process-tracked-by-pid.md
 */
public class ServerHandler {

    /** Where the ports and settings of every known server are stored. */
    private static final String CONFIG_ROOT = "servers";
    /** Where the server directories live, the same root {@link ServerInstance} uses. */
    private static final File SERVERS_ROOT = new File("./servers/");
    /** How long a JVM left from an earlier launcher run gets to shut down before it is forced. */
    private static final long ORPHAN_GRACE_MS = 60_000L;

    /**
     * A server whose port closed while its JVM was still running.
     *
     * @param instance        the server
     * @param portClosedSince when the launcher noticed the closed port
     */
    private record Lingering(ServerInstance instance, long portClosedSince) {
    }

    private final List<ServerInstance> instances = new CopyOnWriteArrayList<>();
    /** Servers whose port closed while their JVM is still running, and since when. */
    private final List<Lingering> lingering = new CopyOnWriteArrayList<>();
    /** Why the last start of a server failed, kept until it is started again - shown on the website. */
    private final Map<String, String> failures = new ConcurrentHashMap<>();
    /** One start, stop or kill of the same server at a time. */
    private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();
    /**
     * Servers somebody stopped on purpose - an admin, a restart of the network, the idle watchdog. A server
     * that is gone without being in here crashed, which is what the {@link AutostartWatchdog} asks.
     */
    private final Set<String> stoppedOnPurpose = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Set once the launcher has one, so a granted slot is given back when its server starts. */
    private MemoryWatch memoryWatch;

    public ServerHandler() throws Exception {
        // the launcher hands out the ports; what the plugins send about them must not overwrite that
        ListenerAdapter.ServerName.claimPortAuthority();
        loadKnownServers();
        endOrphans();
        startNewInstance(ListenerAdapter.ServerName.VELOCITY, ServerTemplate.PROXY, null, new FileType.PLUGIN[0]);
    }

    /**
     * Reads the servers that were created in earlier runs, so their ports stay stable and the proxy keeps
     * offering them.
     */
    private void loadKnownServers() {
        YamlConfiguration config = Main.getInstance().getConfiguration().getConfig();
        ConfigurationSection section = config.getConfigurationSection(CONFIG_ROOT);
        if (section == null) return;
        for (String name : section.getKeys(false)) {
            int port = section.getInt(name + ".port", ListenerAdapter.ServerName.NO_PORT);
            // a fixed server takes the port from here too, so one changed by hand - a box that already
            // uses 3000 for something else - is what the proxy and the server get
            ListenerAdapter.ServerName.of(name, port);
        }
    }

    /**
     * Ends every server JVM that an earlier launcher run left behind, before anything is started: such a JVM
     * holds its port and its world, and nothing of this run knows it. All of them are ended at once, so the
     * launcher start waits for the slowest one only.
     */
    private void endOrphans() {
        File[] directories = SERVERS_ROOT.listFiles(File::isDirectory);
        if (directories == null) return;
        List<Thread> enders = new ArrayList<>();
        for (File directory : directories) {
            Optional<ProcessHandle> orphan = new ServerProcess(directory).find();
            if (orphan.isEmpty()) continue;
            String server = directory.getName();
            System.out.println(server + " still has a java process from an earlier launcher run (PID "
                    + orphan.get().pid() + ") - ending it before the network starts.");
            Thread ender = new Thread(() -> {
                boolean forced = ServerProcess.end(orphan.get(), () -> runQuietly("tmux", "kill-session", "-t",
                        "server-" + server), ORPHAN_GRACE_MS);
                System.out.println("The leftover process of " + server + (forced ? " was forced to end." : " has ended."));
            }, "end-orphan-" + server);
            ender.start();
            enders.add(ender);
        }
        for (Thread ender : enders) {
            try {
                ender.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static void runQuietly(String... command) {
        try {
            new ProcessBuilder(command).redirectErrorStream(true).start().waitFor();
        } catch (IOException e) {
            // nothing to end
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * @param name a server
     * @return the lock that keeps its start, stop and kill from running at the same time
     */
    private ReentrantLock lockFor(ListenerAdapter.ServerName name) {
        return locks.computeIfAbsent(name.toString(), key -> new ReentrantLock());
    }

    /**
     * @param name a server
     * @return its directory
     */
    private static File directoryOf(ListenerAdapter.ServerName name) {
        return new File(SERVERS_ROOT, name.toString());
    }

    /**
     * Remembers a server so its port survives a restart of the launcher.
     *
     * @param name     the server
     * @param memoryMB the memory it was started with
     * @param software the software it runs
     * @param template the blueprint it was created from
     * @param plugins  the plugins that were installed
     */
    private void rememberServer(ListenerAdapter.ServerName name, int memoryMB, FileType.SERVER software,
                                ServerTemplate template, FileType.PLUGIN[] plugins) {
        if (name.isReserved()) return;
        YamlConfiguration config = Main.getInstance().getConfiguration().getConfig();
        String path = CONFIG_ROOT + "." + name;
        config.set(path + ".port", name.getPort());
        config.set(path + ".memory", memoryMB);
        config.set(path + ".software", software.toString());
        config.set(path + ".template", template.name());
        List<String> pluginNames = new ArrayList<>();
        for (FileType.PLUGIN plugin : plugins) pluginNames.add(plugin.name());
        config.set(path + ".plugins", pluginNames);
        Main.getInstance().getConfiguration().save();
    }

    /**
     * @param port a port on this machine
     * @return whether something is listening on it already
     */
    private static boolean portTaken(int port) {
        try (java.net.ServerSocket probe = new java.net.ServerSocket()) {
            probe.setReuseAddress(true);
            probe.bind(new java.net.InetSocketAddress(port));
            return false;
        } catch (java.io.IOException e) {
            return true;
        }
    }

    /**
     * Makes sure the server has a port. Names that were never used before get the lowest free port of the
     * dynamic range, which is what allows creating servers on the fly.
     *
     * @param name the server
     */
    private void assignPortIfNeeded(ListenerAdapter.ServerName name) {
        if (name.isReserved()) return;
        YamlConfiguration config = Main.getInstance().getConfiguration().getConfig();
        int stored = config.getInt(CONFIG_ROOT + "." + name + ".port", ListenerAdapter.ServerName.NO_PORT);
        if (name.isJoinable()) return;
        if (stored != ListenerAdapter.ServerName.NO_PORT) {
            name.setPort(stored);
            return;
        }
        name.assignPort();
        System.out.println("Assigned port " + name.getPort() + " to the new server " + name);
    }

    /**
     * Starts a server from a template - everything an automatically created event server needs.
     *
     * @param name         the name of the server
     * @param template     the blueprint to use
     * @param memoryMB     the memory in MB, or {@code null} for the default of the template
     * @param extraPlugins plugins installed on top of the template
     */
    public void startNewInstance(ListenerAdapter.ServerName name, ServerTemplate template, Integer memoryMB,
                                 FileType.PLUGIN[] extraPlugins) throws Exception {
        Set<FileType.PLUGIN> plugins = template.resolvePlugins(extraPlugins);
        startNewInstance(name, memoryMB == null ? template.getDefaultMemoryMB() : memoryMB,
                template.getSoftware(), plugins.toArray(new FileType.PLUGIN[0]), template);
    }

    public void startNewInstance(ListenerAdapter.ServerName name, int allocatedMemoryMB, FileType.SERVER jarFile,
                                 FileType.PLUGIN[] plugins) throws Exception {
        startNewInstance(name, allocatedMemoryMB, jarFile, plugins, ServerTemplate.forServerName(name.toString()));
    }

    /**
     * Starts a server. The name does not have to be known before - unknown names are registered, get a port
     * and are announced to the network.
     *
     * @param name              the name of the server
     * @param allocatedMemoryMB the memory in MB
     * @param jarFile           the server software
     * @param plugins           the plugins to install
     * @param template          the blueprint the server belongs to
     */
    public void startNewInstance(ListenerAdapter.ServerName name, int allocatedMemoryMB, FileType.SERVER jarFile,
                                 FileType.PLUGIN[] plugins, ServerTemplate template) throws Exception {
        if (name.isReserved() && name != ListenerAdapter.ServerName.VELOCITY) {
            throw new IllegalArgumentException("'" + name + "' is reserved and can not be used as a server name");
        }
        // a start that waited behind a 60 second kill would block whoever asked, so a busy server refuses
        ReentrantLock lock = lockFor(name);
        if (!lock.tryLock()) {
            throw new IllegalStateException(name + " is being started, stopped or killed right now - try again in a moment.");
        }
        try {
            startLocked(name, allocatedMemoryMB, jarFile, plugins, template);
        } finally {
            lock.unlock();
        }
    }

    private void startLocked(ListenerAdapter.ServerName name, int allocatedMemoryMB, FileType.SERVER jarFile,
                             FileType.PLUGIN[] plugins, ServerTemplate template) throws Exception {
        updateInstances();
        if (doesInstanceExist(name)) {
            System.out.println("Server " + name + " is already running - ignoring the start request.");
            return;
        }
        // a JVM that is still saving holds the world; starting next to it is how SURVIVAL stayed down for days
        OptionalLong running = livePid(name);
        if (running.isPresent()) {
            throw new IllegalStateException(name + " is still running as PID " + running.getAsLong()
                    + ": its port is closed, but the process has not exited yet. It is killed if it does not exit"
                    + " in time; start it again after that.");
        }
        if (jarFile == FileType.SERVER.PAPER && WorldLock.isHeld(directoryOf(name))) {
            throw new IllegalStateException(name + ": its world is locked by another process ("
                    + WorldLock.lockFile(directoryOf(name)).getPath() + ") - is an old server still running?");
        }
        assignPortIfNeeded(name);
        // a port another program holds is not a server that is starting: it would die on bind, and the
        // liveness probe would take the other program's answer for this server being up
        if (name.isJoinable() && portTaken(name.getPort())) {
            throw new IllegalStateException("port " + name.getPort() + " is already used by another program."
                    + " Give " + name + " another one under servers." + name + ".port in main-config.yml.");
        }

        Set<FileType.PLUGIN> pluginList = new LinkedHashSet<>();
        for (FileType.PLUGIN plugin : template.resolvePlugins(plugins)) {
            if (plugin.supports(jarFile)) pluginList.add(plugin);
        }
        FileType.PLUGIN[] resolved = pluginList.toArray(new FileType.PLUGIN[0]);
        System.out.println(resolved.length + " plugins will be installed on " + name + ": " + Arrays.toString(resolved));

        // the machine has the last word on the heap, so a small box does not start four servers that
        // together promise more memory than it has
        int memory = MemoryLimits.apply(name, allocatedMemoryMB);

        ServerInstance instance = new ServerInstance(name, memory, jarFile, resolved, template);
        instances.add(instance);
        // the slot this server was granted before it existed is now the server itself
        if (memoryWatch != null) memoryWatch.release(memory);
        instance.start();
        failures.remove(name.toString());
        stoppedOnPurpose.remove(name.toString());
        rememberServer(name, memory, jarFile, template, resolved);
        announceRegistered(instance);
    }

    /**
     * Tells the rest of the network about a server, so the proxy registers it and players can warp to it
     * without anything being restarted.
     *
     * @param instance the server that was started
     */
    private void announceRegistered(ServerInstance instance) {
        if (instance.getName().isReserved()) return;
        try {
            ListenerAdapter.sendListeners(new ServerRegisteredEvent(
                    ListenerAdapter.ServerName.ALL, instance.toServer(true)));
        } catch (Exception e) {
            System.out.println("Could not announce " + instance.getName() + ": " + e.getMessage());
        }
    }

    private void announceUnregistered(ListenerAdapter.ServerName name) {
        if (name.isReserved()) return;
        try {
            ListenerAdapter.sendListeners(new ServerUnregisteredEvent(ListenerAdapter.ServerName.ALL, name));
        } catch (Exception e) {
            System.out.println("Could not announce the shutdown of " + name + ": " + e.getMessage());
        }
    }

    public ServerInstance stop(ListenerAdapter.ServerName name) {
        ReentrantLock lock = lockFor(name);
        lock.lock();
        try {
            return stopLocked(name);
        } finally {
            lock.unlock();
        }
    }

    private ServerInstance stopLocked(ListenerAdapter.ServerName name) {
        Optional<ServerInstance> first = instances.stream().filter(instance -> instance.getName().equals(name)).findFirst();
        if (first.isEmpty()) {
            throw new RuntimeException("Server with name " + name + " not found");
        }
        first.ifPresent(instance -> {
            try {
                instance.stop();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        announceUnregistered(name);
        updateInstances();
        return first.get();
    }

    public void shutdownNetwork() throws IOException {
        updateInstances();
        for (ServerInstance instance : instances) {
            instance.stop();
        }
    }

    /**
     * @param memoryWatch the budget this handler starts servers against
     */
    public void setMemoryWatch(MemoryWatch memoryWatch) {
        this.memoryWatch = memoryWatch;
    }

    /**
     * @param name a server that is being stopped by somebody, not by a crash
     */
    void markStoppedOnPurpose(ListenerAdapter.ServerName name) {
        stoppedOnPurpose.add(name.toString());
    }

    /**
     * @param name a server
     * @return whether its last stop was asked for
     */
    public boolean wasStoppedOnPurpose(ListenerAdapter.ServerName name) {
        return stoppedOnPurpose.contains(name.toString());
    }

    public boolean doesInstanceExist(ListenerAdapter.ServerName name) {
        updateInstances();
        return instances.stream().anyMatch(instance -> instance.getName().equals(name));
    }

    public ServerInstance getInstance(ListenerAdapter.ServerName name) {
        for (ServerInstance instance : instances) {
            if (instance.getName().equals(name)) return instance;
        }
        return null;
    }

    /**
     * @return every server that is currently running
     */
    public List<ServerInstance> getInstances() {
        return instances;
    }

    /**
     * Drops the servers that are no longer online. One whose JVM still runs is followed in the lingering list
     * until it exits; a failed start is logged with its reason.
     */
    public void updateInstances() {
        long now = System.currentTimeMillis();
        // the predicate runs under the list's lock, so a server is never handed over twice
        instances.removeIf(instance -> {
            try {
                if (instance.isAlive()) return false;
            } catch (IOException e) {
                return false;
            }
            // a server that just started needs a moment before it accepts connections
            if (instance.isStarting()) return false;
            onLeft(instance, now);
            return true;
        });
    }

    private void onLeft(ServerInstance instance, long now) {
        String failure = instance.getFailure();
        if (failure != null) {
            failures.put(instance.getName().toString(), failure);
            System.out.println(instance.getName() + " failed to start: " + failure);
        }
        OptionalLong pid = instance.getPid();
        if (pid.isPresent()) {
            lingering.add(new Lingering(instance, now));
            System.out.println(instance.getName() + " closed its port, but its java process (PID " + pid.getAsLong()
                    + ") is still running - waiting for it to exit.");
        }
    }

    /**
     * Looks at the servers whose port closed while their JVM was running: forgets those that exited, kills
     * those that took too long. Called regularly by the {@link AutostartWatchdog}; a killed server that nobody
     * stopped is then started again by it, like a crash.
     */
    public void sweepLingering() {
        updateInstances();
        long now = System.currentTimeMillis();
        for (Lingering entry : lingering) {
            ServerInstance instance = entry.instance();
            if (!instance.isProcessRunning()) {
                lingering.remove(entry);
                System.out.println(instance.getName() + " has exited.");
                continue;
            }
            LingerPolicy.Verdict verdict = LingerPolicy.judge(now, entry.portClosedSince(), instance.getStopRequestedAt());
            if (verdict == LingerPolicy.Verdict.WAIT) continue;
            System.out.println(verdict == LingerPolicy.Verdict.HUNG
                    ? instance.getName() + " is hung: its port has been closed for " + LingerPolicy.HUNG_AFTER_MS / 60_000
                    + " minutes and its java process is still running - killing it."
                    : instance.getName() + " did not finish stopping within " + LingerPolicy.STOP_TIMEOUT_MS / 60_000
                    + " minutes - killing it.");
            ReentrantLock lock = lockFor(instance.getName());
            lock.lock();
            try {
                instance.kill();
            } finally {
                lock.unlock();
            }
            lingering.remove(entry);
        }
    }

    /**
     * @param name a server
     * @return the PID of its JVM - online, lingering, or left from an earlier launcher run - if one runs
     */
    private OptionalLong livePid(ListenerAdapter.ServerName name) {
        for (ServerInstance instance : getProcesses()) {
            if (!instance.getName().equals(name)) continue;
            OptionalLong pid = instance.getPid();
            if (pid.isPresent()) return pid;
        }
        Optional<ProcessHandle> orphan = new ServerProcess(directoryOf(name)).find();
        return orphan.isPresent() ? OptionalLong.of(orphan.get().pid()) : OptionalLong.empty();
    }

    /**
     * @param name a server
     * @return whether any JVM of it still runs, including one that is only about to write its PID
     */
    public boolean hasLiveProcess(ListenerAdapter.ServerName name) {
        for (ServerInstance instance : getProcesses()) {
            if (instance.getName().equals(name) && instance.isProcessRunning()) return true;
        }
        return livePid(name).isPresent();
    }

    /**
     * @param name a server
     * @return whether its port is closed while its JVM is still running
     */
    public boolean isLingering(ListenerAdapter.ServerName name) {
        return lingering.stream().anyMatch(entry -> entry.instance().getName().equals(name));
    }

    /**
     * @param name a server
     * @return why its last start failed, or {@code null}
     */
    public String getFailure(ListenerAdapter.ServerName name) {
        return failures.get(name.toString());
    }

    /**
     * @return every server with a JVM the launcher follows: online, starting, and lingering
     */
    public List<ServerInstance> getProcesses() {
        List<ServerInstance> all = new ArrayList<>(instances);
        for (Lingering entry : lingering) {
            if (!all.contains(entry.instance())) all.add(entry.instance());
        }
        return all;
    }

    /**
     * Waits until a server is offline and its JVM has exited - a closed port is not enough, the world is
     * only free once the process is gone.
     *
     * @param name      the server
     * @param timeoutMs how long to wait at most
     * @return whether it is gone
     */
    public boolean awaitExit(ListenerAdapter.ServerName name, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (doesInstanceExist(name) || hasLiveProcess(name)) {
            if (System.currentTimeMillis() > deadline) return false;
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    /**
     * Ends a server's JVM the hard way, wherever the launcher has it - online, lingering or left over.
     *
     * @param name the server
     */
    public void killServer(ListenerAdapter.ServerName name) {
        ReentrantLock lock = lockFor(name);
        lock.lock();
        try {
            boolean found = false;
            for (ServerInstance instance : getProcesses()) {
                if (!instance.getName().equals(name)) continue;
                instance.kill();
                found = true;
            }
            if (!found) {
                Optional<ProcessHandle> orphan = new ServerProcess(directoryOf(name)).find();
                orphan.ifPresent(process -> ServerProcess.end(process,
                        () -> runQuietly("tmux", "kill-session", "-t", "server-" + name), ORPHAN_GRACE_MS));
            }
            instances.removeIf(instance -> instance.getName().equals(name));
            lingering.removeIf(entry -> entry.instance().getName().equals(name));
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return a snapshot of every running server, as it is sent to the rest of the network
     */
    public Server[] collectToServer() {
        updateInstances();
        List<Server> servers = new ArrayList<>();
        for (ServerInstance instance : instances) {
            if (instance.getName().isReserved()) continue;
            boolean online;
            try {
                online = instance.isAlive();
            } catch (IOException e) {
                online = false;
            }
            servers.add(instance.toServer(online));
        }
        return servers.toArray(new Server[0]);
    }
}
