import com.benschnorr.utils.server.ServerProcess;

import java.io.File;

/**
 * Run by hung-jvm.sh with the launcher's classes on the class path: finds the stand-in server through its PID
 * file, kills its tmux session like the old launcher did, and checks that the JVM survives that and is then
 * forced to end. Exits non-zero when something is wrong.
 */
public class HungJvmCheck {
    public static void main(String[] args) throws Exception {
        File directory = new File(args[0]);
        String session = args[1];
        int failed = 0;
        ServerProcess server = new ServerProcess(directory);
        ProcessHandle jvm = server.find().orElse(null);
        if (jvm == null) {
            System.out.println("FAILED: the stand-in server was not found through " + ServerProcess.PID_FILE);
            System.exit(1);
        }
        System.out.println("found PID " + jvm.pid() + " through " + ServerProcess.PID_FILE);

        new ProcessBuilder("tmux", "kill-session", "-t", session).start().waitFor();
        Thread.sleep(3000);
        if (!jvm.isAlive()) {
            System.out.println("FAILED: the stand-in died on SIGHUP, so this reproduces nothing");
            failed++;
        }
        if (server.find().isEmpty()) {
            System.out.println("FAILED: the JVM outlived its tmux session but is no longer found");
            failed++;
        } else {
            System.out.println("the JVM outlived its tmux session and is still found");
        }

        boolean forced = ServerProcess.end(jvm, () -> { }, 5_000L);
        if (!forced || jvm.isAlive()) {
            System.out.println("FAILED: the hung JVM was not forced to end");
            failed++;
        } else {
            System.out.println("the hung JVM was forced to end");
        }
        System.exit(failed == 0 ? 0 : 1);
    }
}
