## Delta

```yaml
ops:
  - op: update
    path: capabilities/server-lifecycle.md
    type: Capability
    summary: Der Launcher findet Server-JVMs auch ohne .server.pid über ihr Arbeitsverzeichnis und beendet Überbleibsel alter Launcher.
  - op: update
    path: decisions/server-process-tracked-by-pid.md
    type: Decision
    summary: Ohne gültige .server.pid wird die Server-JVM über ihr Arbeitsverzeichnis gefunden (java, -jar, cwd = Serververzeichnis).
  - op: update
    path: runbooks/hung-server.md
    type: Runbook
    summary: Auch JVMs ohne .server.pid beendet der Launcher bei seinem Start selbst; Handarbeit nur, wenn /proc der JVM nicht lesbar ist.
empty_reason: ""
```

## Notes

Concept text is German; identifiers stay English. Anlass: SURVIVAL blieb nach dem Deploy von PR #54 gesperrt, weil die hängende JVM noch vom alten Launcher stammte.
