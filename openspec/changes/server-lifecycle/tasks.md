# Tasks

## 1. Process, lock and timing rules

```yaml
files:
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerProcess.java
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/WorldLock.java
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/LingerPolicy.java
  - ServerLauncherApplication/src/test/java/com/benschnorr/utils/server/ServerLifecycleCheck.java
depends: []
scenarios:
  - server-lifecycle#stale-process-id-is-ignored
  - server-lifecycle#process-ignores-the-request-to-shut-down
  - server-lifecycle#process-shuts-down-when-asked
  - server-lifecycle#world-locked-by-an-unknown-process
agent: implementer
```

- [ ] 1.1 Add `ServerProcess`: PID file, matching a PID to a server directory, and ending a process with hangup, terminate and a forced kill after a grace period
  - Done when: `ServerLifecycleCheck` runs and exits 0, including a real child process that ignores SIGTERM being forced
- [ ] 1.2 Add `WorldLock`: whether a server's world `session.lock` is held, honouring `level-name`
  - Done when: `ServerLifecycleCheck` runs and exits 0, including a lock held by a second JVM
- [ ] 1.3 Add `LingerPolicy`: wait, hung after 2 minutes, stop timed out after 3 minutes
  - Done when: `ServerLifecycleCheck` runs and exits 0

## 2. Start reporting

```yaml
files:
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/console/StartupProgress.java
  - ServerLauncherApplication/src/test/java/com/benschnorr/utils/server/console/StartupProgressCheck.java
depends: []
scenarios:
  - server-lifecycle#server-comes-up
  - server-lifecycle#world-is-locked-during-start
agent: implementer
```

- [ ] 2.1 Remember a failed start and its first error line in `StartupProgress`
  - Done when: `StartupProgressCheck` runs and exits 0 on the console lines of 2026-11-30

## 3. Server instance and handler

```yaml
files:
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerInstance.java
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerHandler.java
depends: [1, 2]
scenarios:
  - server-lifecycle#process-outlives-its-tmux-session
  - server-lifecycle#launcher-restarts-while-a-server-process-survived
  - server-lifecycle#start-while-the-old-process-is-still-saving
  - server-lifecycle#start-after-the-old-process-exited
  - server-lifecycle#process-exits-before-the-server-is-up
  - server-lifecycle#server-hangs-while-shutting-down-on-its-own
  - server-lifecycle#requested-stop-does-not-finish
  - server-lifecycle#server-shuts-down-normally
  - server-lifecycle#two-start-requests-at-once
agent: implementer
```

- [ ] 3.1 `ServerInstance`: start through `exec` with a PID file, process check by PID, escalating `kill()`, honest start log, failed starts leave the startup grace
  - Done when: `./mvnw -B -q -pl ServerLauncherApplication -am compile` passes
- [ ] 3.2 `ServerHandler`: lingering servers and their sweep, start guards, per-server lock, orphans at launcher start, failure reasons, `awaitExit` and `killServer`
  - Done when: `./mvnw -B -q -pl ServerLauncherApplication -am compile` passes and `ServerLifecycleCheck` still exits 0

## 4. Callers and website

```yaml
files:
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/AutostartWatchdog.java
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/restart/RestartScheduler.java
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/webconsole/modules/ServerModule.java
  - ServerLauncherApplication/src/main/java/com/benschnorr/events/RestartServerEvent.java
  - ServerLauncherApplication/src/main/resources/web/app.js
depends: [3]
scenarios:
  - server-lifecycle#hung-autostart-server-comes-back
  - server-lifecycle#network-restart-with-a-hung-server
  - server-lifecycle#restarting-one-server
agent: implementer
```

- [ ] 4.1 `AutostartWatchdog` sweeps lingering servers and asks the handler whether a process is alive
  - Done when: `./mvnw -B -q -pl ServerLauncherApplication -am compile` passes
- [ ] 4.2 `RestartScheduler` waits for lingering servers too
  - Done when: `./mvnw -B -q -pl ServerLauncherApplication -am compile` passes
- [ ] 4.3 Single-server restarts in `ServerModule` and `RestartServerEvent` wait for the process and kill on timeout
  - Done when: `./mvnw -B -q -pl ServerLauncherApplication -am compile` passes
- [ ] 4.4 The admin website shows shutting-down servers and failed starts
  - Done when: `/api/servers` returns `stopping` and `failure`, and `app.js` renders both

## 5. Docs and recipe

```yaml
files:
  - README.md
  - testing/server-lifecycle/**
depends: [4]
scenarios: []
agent: implementer
```

- [ ] 5.1 Describe the process tracking in the README and add `testing/server-lifecycle/recipe.sh` naming, with a `spec: server-lifecycle#<scenario>` comment, every scenario no check covers
  - Done when: `node scripts/specfold.mjs trace --change server-lifecycle` reports 0 uncovered

## 6. Knowledge

```yaml
files: [knowledge/**]
depends: [5]
scenarios: []
agent: knowledge-curator
```

- [ ] 6.1 Write the concepts listed in knowledge.md
  - Done when: `node scripts/specfold.mjs validate` exits 0

## Workflow follow-up

- Archive the change, then run `specfold sync server-lifecycle` and commit the result in the same PR.
- After deploying with `/neustart update`, run `testing/server-lifecycle/recipe.sh` on the server.
