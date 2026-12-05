# Proposal

## Why

The `server-lifecycle` change follows a server's JVM only through the PID its start command writes to `.server.pid`. A JVM started by the launcher before that change has no such file. When such a JVM hangs, as SURVIVAL's did, the new launcher does not end it at its start, the watchdog and kill do not see it, and every start is refused because the world is locked. SURVIVAL stays down after the update that was meant to fix exactly this.

## What Changes

- When a server has no usable `.server.pid`, the launcher also looks for a `java` process with `-jar` in its command line whose working directory is the server directory, and treats it as that server's process.
- So a JVM left by an older launcher is ended when the launcher starts, named in a refused start, and ended by a kill of the server.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `server-lifecycle`: a server's process is also found without a recorded id, by its working directory.

## Impact

`ServerLauncherApplication` only: `utils/server/ServerProcess` and its check `ServerLifecycleCheck`. Relies on [the launcher](/architecture/launcher.md) and [the PID decision](/decisions/server-process-tracked-by-pid.md). No rejected decision in `knowledge/decisions/` covers this idea.
