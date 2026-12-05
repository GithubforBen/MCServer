package com.benschnorr.utils.server;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

/**
 * Where the launcher reaches the proxy: the host of the {@code bind} line in the proxy's own
 * {@code velocity.toml}. The proxy is not always on loopback - with {@code server-ip} set it binds to that
 * address only, and a probe at 127.0.0.1 then finds nothing and takes a healthy proxy for a hung one.
 * see knowledge: /decisions/proxy-probed-at-bind-address.md
 */
public final class ProxyAddress {

    /** Where a proxy listening on every address, or one whose address is unknown, is reached. */
    public static final String LOOPBACK = "127.0.0.1";
    private static final Set<String> WILDCARDS = Set.of("0.0.0.0", "::", "0:0:0:0:0:0:0:0");

    private ProxyAddress() {
    }

    /**
     * @param velocityToml the proxy's configuration file
     * @return the host to probe the proxy at: the bind host, or {@link #LOOPBACK} for a wildcard, an empty
     *         host, a missing file or a missing {@code bind} line
     */
    public static String probeHost(File velocityToml) {
        List<String> lines;
        try {
            lines = Files.readAllLines(velocityToml.toPath());
        } catch (IOException | RuntimeException e) {
            return LOOPBACK;
        }
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("bind")) continue;
            int equals = trimmed.indexOf('=');
            if (equals < 0 || !trimmed.substring(0, equals).trim().equals("bind")) continue;
            return probeHostOf(unquote(trimmed.substring(equals + 1).trim()));
        }
        return LOOPBACK;
    }

    /**
     * @param bind a bind address as {@code host:port}, {@code [v6]:port} or a bare host
     * @return the host to probe it at
     */
    static String probeHostOf(String bind) {
        String host = hostOf(bind);
        if (host.isEmpty() || WILDCARDS.contains(host)) return LOOPBACK;
        return host;
    }

    private static String hostOf(String bind) {
        String value = bind.trim();
        if (value.startsWith("[")) {
            int close = value.indexOf(']');
            return close < 0 ? "" : value.substring(1, close).trim();
        }
        int colon = value.lastIndexOf(':');
        // a bare IPv6 address has several colons and no port
        if (colon >= 0 && value.indexOf(':') == colon) return value.substring(0, colon).trim();
        return value;
    }

    private static String unquote(String value) {
        if (value.startsWith("\"") || value.startsWith("'")) {
            char quote = value.charAt(0);
            int end = value.indexOf(quote, 1);
            return end < 0 ? value.substring(1) : value.substring(1, end);
        }
        // unquoted: a trailing comment is not part of the value
        int comment = value.indexOf('#');
        return comment < 0 ? value : value.substring(0, comment).trim();
    }
}
