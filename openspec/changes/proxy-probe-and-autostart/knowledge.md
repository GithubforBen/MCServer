## Delta

```yaml
ops:
  - op: update
    path: capabilities/server-lifecycle.md
    type: Capability
    summary: Der Proxy wird an seiner Bind-Adresse geprüft und kommt nach Absturz oder Kill von selbst zurück; Anlass der Ausfall vom 05.12.2026.
  - op: create
    path: decisions/proxy-probed-at-bind-address.md
    type: Decision
    summary: Der Launcher prüft den Proxy an der bind-Adresse aus velocity.toml; abgelehnt getIp() bei jeder Prüfung und die Adresse nur beim Konfigurieren merken.
  - op: create
    path: decisions/proxy-always-brought-back.md
    type: Decision
    summary: Der Autostart-Watchdog bringt den Proxy immer zurück, mit dem Limit der autostart-Server; abgelehnt ein autostart-Eintrag für VELOCITY.
  - op: update
    path: runbooks/hung-server.md
    type: Runbook
    summary: Fall ergänzt, dass ein gesunder Proxy als hängend beendet wurde, weil er nicht an 127.0.0.1 lauschte; Prüfadresse und Hotfix server-ip 0.0.0.0.
  - op: update
    path: architecture/launcher.md
    type: Component
    summary: Der Launcher prüft den Proxy an seiner Bind-Adresse, und der Autostart-Watchdog überwacht den Proxy immer mit.
empty_reason: ""
```

## Notes

Concept text is German; identifiers stay English. Anlass: am 05.12.2026 beendete der Launcher von 10:36 bis 18:33 einen gesunden Proxy als hängend, weil der auf `server-ip` 179.61.251.18 lauschte und der Launcher an `127.0.0.1:25565` prüfte; niemand startete ihn wieder.
