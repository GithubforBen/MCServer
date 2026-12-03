/**
 * A stand-in for a paper server whose shutdown hook hangs, the way SURVIVAL's did on 2026-11-30: it prints the
 * line the launcher waits for and then never exits on SIGHUP or SIGTERM. Used by hung-jvm.sh only.
 */
public class HungServer {
    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ignored) {
                    // keep hanging
                }
            }
        }));
        System.out.println("Done (1.0s)! For help, type \"help\"");
        Thread.sleep(Long.MAX_VALUE);
    }
}
