# Tasks

## 1. Find a server JVM without a PID file

```yaml
files:
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerProcess.java
  - ServerLauncherApplication/src/test/java/com/benschnorr/utils/server/ServerLifecycleCheck.java
depends: []
scenarios:
  - server-lifecycle#process-without-a-recorded-id
  - server-lifecycle#java-process-of-another-directory-without-a-recorded-id
  - server-lifecycle#launcher-restarts-while-a-pre-update-server-process-survived
agent: implementer
```

- [x] 1.1 `ServerProcess.find()` falls back to a `java -jar` process whose working directory is the server directory when the PID file names no live process of the server
  - Done when: `ServerLifecycleCheck` runs and exits 0, including a real second JVM without a PID file found in its directory and not found from another directory

## 2. Knowledge

```yaml
files:
  - knowledge/decisions/server-process-tracked-by-pid.md
  - knowledge/runbooks/hung-server.md
  - knowledge/capabilities/server-lifecycle.md
depends: [1]
scenarios: []
agent: knowledge-curator
```

- [x] 2.1 Update the PID decision and the hung-server runbook for JVMs without `.server.pid`
  - Done when: `node scripts/specfold.mjs validate` passes
