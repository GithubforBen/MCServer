package com.benschnorr.utils.server;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.StandardOpenOption;
import java.util.Properties;

/**
 * Whether a server's world is still held by a running Minecraft server.
 * <p>
 * Minecraft takes an operating-system lock on {@code <world>/session.lock} for as long as it has the world
 * open, and a second server on the same world dies on it. Asking for that lock ourselves is the one check
 * that also catches a JVM the launcher knows nothing about.
 * see knowledge: /decisions/server-process-tracked-by-pid.md
 */
public final class WorldLock {

    private WorldLock() {
    }

    /**
     * @param serverDirectory the server directory
     * @return the lock file of its world, named by {@code level-name} in {@code server.properties}
     */
    public static File lockFile(File serverDirectory) {
        String level = "world";
        File properties = new File(serverDirectory, "server.properties");
        if (properties.isFile()) {
            Properties values = new Properties();
            try (InputStream in = new FileInputStream(properties)) {
                values.load(in);
                String configured = values.getProperty("level-name");
                if (configured != null && !configured.isBlank()) level = configured.trim();
            } catch (IOException ignored) {
                // an unreadable file leaves the default, which is what paper would fall back to as well
            }
        }
        return new File(new File(serverDirectory, level), "session.lock");
    }

    /**
     * @param serverDirectory the server directory
     * @return whether some process holds the world's lock right now; a world without a lock file is free
     */
    public static boolean isHeld(File serverDirectory) {
        File file = lockFile(serverDirectory);
        if (!file.isFile()) return false;
        try (FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.WRITE)) {
            FileLock lock = channel.tryLock();
            if (lock == null) return true;
            lock.release();
            return false;
        } catch (OverlappingFileLockException e) {
            // held inside this very JVM
            return true;
        } catch (IOException e) {
            // can not tell; the server's own lock check still stands behind this one
            return false;
        }
    }
}
