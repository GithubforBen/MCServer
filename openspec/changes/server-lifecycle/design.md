# Design

## Context

`ServerHandler.instances` means "online or still in its startup grace". Many callers rely on that meaning (`doesInstanceExist` in events, rounds, poker, memory watch, idle watchdog, whitelist sync). `updateInstances()` drops an instance as soon as its port stops answering, and from then on the launcher has no handle on the JVM. `isProcessRunning()` only looks for children of the tmux pane's shell, and `kill()` only kills the tmux session (SIGHUP). See proposal.md for the incident.

## Goals / Non-Goals

**Goals:**
- One source of truth for "is this server's JVM alive": the OS, through a recorded PID.
- No change to what `instances` / `doesInstanceExist` mean for existing callers.
- Every rule that decides on time limits is a pure function with a `*Check`.

**Non-Goals:**
- Adopting a running JVM from an earlier launcher run as a managed server (it is ended instead, brief Q10).
- Detecting a hang while the port is still open (the Paper watchdog already stops such a server, which closes the port).

## Decisions

- **PID via `exec`:** the start command typed into tmux becomes `echo $$ > .server.pid && exec '<java>' ... -jar '<jar>'`. The shell's PID becomes the JVM's PID, so the file is correct without parsing `ps`. `.server.pid` is deleted before each start. Rejected: `tmux display -p '#{pane_pid}'`, which is lost when the session is killed and does not survive a launcher restart.
- **Matching a PID:** `ServerProcess.find()` accepts the recorded PID only if the process is alive, its command line contains `-jar`, and its working directory (`/proc/<pid>/cwd`) is the server directory. That rules out PID reuse by another program or another server (all Paper servers run the same jar name). When `/proc` cannot be read, the command line check alone decides.
- **Launch window:** right after `send-keys` the PID file may not exist yet. For the first 15 seconds after a start, a missing file counts as "running"; afterwards it counts as "never launched", which makes the start fail.
- **Ending a process (`ServerProcess.end`):** kill the tmux session (hangup), then `ProcessHandle.destroy()` (SIGTERM; reaches orphans that are in no session), wait up to 60 s in total, then `destroyForcibly()` (SIGKILL) and wait up to 10 s more. SIGTERM is kept because it is the only signal that reaches an orphan; it is harmless to a JVM whose shutdown hook already hangs.
- **Following closed servers:** `updateInstances()` moves an instance whose port closed but whose JVM is alive into a second list, `lingering`, with the time it was moved. `sweepLingering()` (called by `AutostartWatchdog` every 30 s) drops lingering entries whose JVM exited and kills the rest according to `LingerPolicy.judge(now, portClosedSince, stopRequestedAt)`: `HUNG` after 2 min without a requested stop, `STOP_TIMED_OUT` 3 min after a requested stop, else `WAIT`. Rejected: keeping such instances in `instances`, which would make every `doesInstanceExist` caller treat a dying server as online.
- **Start guards in `startNewInstance`:** in this order, under the per-server lock: online → ignored as today; lingering or a live `.server.pid` → `IllegalStateException` naming the PID; Paper with a held world lock → `IllegalStateException` naming `session.lock`. The world folder is `level-name` from `server.properties`, default `world`. The lock check is `FileChannel.tryLock()` on that file: `null` (held by another process) or `OverlappingFileLockException` (held inside the launcher) both mean held; a missing file means free.
- **Per-server lock:** `ServerHandler` keeps a `ReentrantLock` per server name. Start uses `tryLock()` and refuses when busy, so a web request never blocks behind a 60 s kill; stop and kill use `lock()`.
- **Start reporting:** `StartupProgress` remembers a failure: the line `Failed to start the minecraft server`, replaced by the first following line that names an exception or error and is not a stack frame. `isStarting()` turns false once a failure is known or the JVM is gone, so a failed start leaves `instances` at the next update instead of after the 3-minute grace. On removal the handler logs `<name> failed to start: <reason>` and keeps the reason per server for the admin website until the next start. The console subscription logs `<name> is up` on the transition to `READY`; `start()` now logs `launched`, not `started`.
- **Orphans at launcher start:** the `ServerHandler` constructor scans `./servers/*/.server.pid` before starting the proxy and ends every live match, all in parallel, and waits for them, so the launcher start takes at most about 70 s longer in the worst case.
- **Restarts:** `RestartScheduler` waits for `instances` plus `lingering`; `ServerModule.restart` and `RestartServerEvent` wait with `ServerHandler.awaitExit(name, timeout)` and call `killServer(name)` on timeout before starting.
- **Website:** `/api/servers` gains `stopping` (lingering) and `failure` (last failed start's reason, only while offline); `app.js` shows "fährt herunter ..." and "Start fehlgeschlagen" with the reason as tooltip.

## Risks / Trade-offs

- [`exec` closes the tmux session when the JVM exits, so its last screen is gone] → `logs/latest.log` and `console.log` keep the output; the failure reason is also logged by the launcher.
- [The first launcher after this update finds JVMs started by the old code without a `.server.pid`] → the update runs through `/neustart`, which stops every server first; a leftover is still caught by the world-lock check, which refuses the start with a clear message instead of reporting it as started.
- [A server that is slow to save for more than 3 minutes after a requested stop is killed and loses unsaved chunks] → same limit as the network restart already uses; a slower save means something is wrong.
- [Linux-only `/proc` read] → the launcher already depends on tmux and `pgrep`; without `/proc` the command line check still applies.

## Migration Plan

No data migration. Deploy with `/neustart update`. Rollback: revert the merge and `/neustart update` again; stale `.server.pid` files are ignored by the old code.

## Commitments

none
