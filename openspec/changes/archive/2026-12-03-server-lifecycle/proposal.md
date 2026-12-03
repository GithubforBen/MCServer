# Proposal

## Why

On 2026-11-30 one 60-second freeze of SURVIVAL became a three-day outage. The launcher tracks servers only by tmux session and port. It killed the tmux session of a JVM that was still shutting down, never noticed that the JVM survived as an orphan holding `world/session.lock`, and reported each of five failed restarts as "started". The incident report of 2026-12-03 lists the gaps; this change closes them.

## What Changes

- Every server JVM is started so that its PID is written to `.server.pid` in its directory; "is the process running" asks the operating system for that PID instead of looking at the children of a tmux shell.
- Killing a server escalates: tmux hangup, then SIGTERM, then SIGKILL after 60 seconds, and waits until the process is gone.
- A start is refused while the server's previous JVM is still alive, or while its world's `session.lock` is held by any process. JVMs left from an earlier launcher run are ended when the launcher starts.
- A server is reported as up only when its console says `Done (`; a start that fails (`Failed to start the minecraft server`, or the JVM exiting first) is reported as failed with the error line, in the launcher console and on the admin website.
- A server whose port closed is kept track of until its JVM exits. A JVM that closed its port on its own and is still alive after 2 minutes counts as hung and is killed; a requested stop that has not finished after 3 minutes is killed as well. The autostart watchdog then brings autostart servers back, counting toward its existing limit.
- The network restart also waits for and ends servers that already closed their port.
- Restarting one server waits for its JVM to exit, not for its port to close, and kills it after the timeout instead of giving up.
- Start, stop and kill of one server never run at the same time.
- The admin website shows "fährt herunter" for a server whose JVM is still exiting and "Start fehlgeschlagen" with the reason after a failed start.

## Capabilities

### New Capabilities

- `server-lifecycle`: how the launcher starts, watches, stops and ends the JVM of each server, and what it reports about it.

### Modified Capabilities

None.

## Impact

`ServerLauncherApplication` only: `utils/server/ServerInstance`, `ServerHandler`, `AutostartWatchdog`, `console/StartupProgress`, new helpers in `utils/server/`, `utils/restart/RestartScheduler`, `utils/webconsole/modules/ServerModule`, `events/RestartServerEvent` and the server list in `web/app.js`. The start command now `exec`s java, so a server's tmux session closes when its JVM exits. No plugin, protocol or config file changes. Relies on [the launcher](/architecture/launcher.md). No rejected decision in `knowledge/decisions/` covers this idea.
