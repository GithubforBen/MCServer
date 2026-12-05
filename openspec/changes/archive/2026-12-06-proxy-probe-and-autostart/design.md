# Design

## Context

See proposal.md - Why. `ServerInstance.isAlive()` connects to `127.0.0.1:<port>` for every server; for the proxy the port is 25565. `VelocityConfigurator` writes `bind = "<Main.getIp()>:25565"` into the proxy's `velocity.toml` at every start. `AutostartWatchdog` walks the `autostart` list from `main-config.yml` every 30 seconds; the proxy is started by `ServerHandler` at network start and is never in that list.

## Goals / Non-Goals

Goals: the probe and the watchdog both treat the proxy correctly, with checks that fail on today's code. Non-goals: changing how the bind address is chosen (`getIp()`), the hung timings, or how Paper servers are probed.

## Decisions

1. **Read the bind address from `velocity.toml`, not from `getIp()`.** The file is what the running proxy was actually given. `getIp()` in `PUBLIC` mode without `server-ip` asks `checkip.amazonaws.com` - a web request every few seconds - and returns an address that may not even be bound locally behind NAT. Remembering the address at configure time was the other option; it would not cover a proxy whose file was edited since. A small `ProxyAddress` class parses the `bind` line (`host:port`, `[v6]:port`) and maps wildcard, empty or unreadable hosts to `127.0.0.1`.
2. **One probe helper for host and port.** The socket connect in `isAlive()` moves into a static helper taking host and port, so a check can probe a real listener on `127.0.0.2` without building a `ServerInstance` (which needs `Main`).
3. **The watchdog watches `autostart` plus the proxy.** The list it walks becomes a pure function of the `autostart` entries that always contains `VELOCITY` once; everything after that (stopped on purpose, process still running, restart limit, message) is the existing code path, so the proxy gets the same limit and messages for free. Making the proxy an `autostart` entry instead was rejected by the user: a network without a proxy is unreachable, so it must not depend on a config entry.

## Risks / Trade-offs

- [The proxy binds to an address the launcher host cannot reach (e.g. a NAT public IP)] → the proxy cannot bind there either and fails to start, which the start report already shows; nothing new is killed.
- [The proxy keeps dying after every start] → left down after 3 starts in 30 minutes with a console message, as for `autostart` servers.

## Migration Plan

1. Merge; the user names the time.
2. On the host: Ctrl-C on the launcher's `server` tmux session and wait for all JVMs to exit; `git pull --ff-only`; set `server-ip: 179.61.251.18` in `main-config.yml` while the launcher is stopped; `./start.sh`.
3. Check that the proxy listens on `179.61.251.18:25565` and is still running 3 minutes later with no "is hung" line in the launcher console.
4. Rollback: set `server-ip: 0.0.0.0` again (the hotfix) and restart; the old code works with that.

## Commitments

none
