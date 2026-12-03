package com.benschnorr.events;

import com.benschnorr.Main;
import com.benschnorr.communication.ListenerAdapter;
import com.benschnorr.communication.events.server.RequestServerRestartEvent;
import com.benschnorr.communication.events.types.Event;
import com.benschnorr.communication.events.types.EventHandler;
import com.benschnorr.utils.server.ServerInstance;

/**
 * Stops a server and starts it again with the settings it was running with.
 */
public class RestartServerEvent implements EventHandler<RequestServerRestartEvent> {

    /** How long the restart waits for the old process to release its port. */
    private static final long SHUTDOWN_TIMEOUT_MS = 120_000L;

    public RestartServerEvent() {
        ListenerAdapter.register(RequestServerRestartEvent.class, this);
    }

    @Override
    public void onEvent(Event event) throws Exception {
        if (!(event instanceof RequestServerRestartEvent request)) {
            return;
        }
        ServerInstance stopped = Main.getInstance().getServerHandler().stop(request.getServerName());
        new Thread(() -> {
            // wait until the old process is really gone - a closed port is not enough, the world is still locked
            System.out.println("Waiting for " + request.getServerName() + " to stop...");
            if (!Main.getInstance().getServerHandler().awaitExit(request.getServerName(), SHUTDOWN_TIMEOUT_MS)) {
                if (Thread.currentThread().isInterrupted()) return;
                System.out.println(request.getServerName() + " did not stop in time - killing it before the restart.");
                Main.getInstance().getServerHandler().killServer(request.getServerName());
            }
            try {
                Main.getInstance().getServerHandler().startNewInstance(stopped.getName(), stopped.getAllocatedMemoryMB(),
                        stopped.getJarFile(), stopped.getPlugins(), stopped.getTemplate());
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }
}
