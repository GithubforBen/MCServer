## Delta

```yaml
ops:
  - op: create
    path: capabilities/server-lifecycle.md
    type: Capability
    summary: Warum der Launcher jede Server-JVM über ihre PID verfolgt, hängende Prozesse beendet und Starts in gesperrte Welten verweigert.
  - op: create
    path: decisions/server-process-tracked-by-pid.md
    type: Decision
    summary: PID per exec in .server.pid statt tmux-Pane oder Port; abgelehnt pane_pid und das Behalten sterbender Server in der Online-Liste.
  - op: create
    path: runbooks/hung-server.md
    type: Runbook
    summary: Wie man einen hängenden oder verwaisten Server erkennt (jcmd, session.lock, .server.pid) und was der Launcher inzwischen selbst tut.
  - op: update
    path: architecture/launcher.md
    type: Component
    summary: Der Launcher verfolgt Server-Prozesse über ihre PID, beendet hängende und verweigert Starts in gesperrte Welten.
empty_reason: ""
```

## Notes

Concept text is German; identifiers stay English. The runbook records the 2026-11-30 incident as the worked example (item pile at a portal-loaded farm, SIGHUP into a stopping JVM, held `session.lock`).
