---
type: Decision
title: "Der Proxy wird an seiner Bind-Adresse geprüft"
description: Der Launcher prüft Velocity am Host der bind-Zeile in velocity.toml; abgelehnt getIp() bei jeder Prüfung und die Adresse nur beim Konfigurieren merken.
status: draft
decision: accepted
change: 2026-12-06-proxy-probe-and-autostart
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-06T00:13:07+01:00 }
sources:
  - id: brief
    resource: ../../openspec/changes/archive/2026-12-06-proxy-probe-and-autostart/brief.md
  - id: design
    resource: ../../openspec/changes/archive/2026-12-06-proxy-probe-and-autostart/design.md
  - id: address
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ProxyAddress.java
  - id: instance
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerInstance.java
---

# Decision

`ServerInstance.isAlive()` verbindet sich für den Proxy mit dem Host aus der `bind`-Zeile von `servers/VELOCITY/velocity.toml`. `ProxyAddress` liest ihn (`host:port`, `[v6]:port`, mit oder ohne Anführungszeichen). `0.0.0.0`, `::`, ein leerer Host, eine fehlende Datei oder eine fehlende `bind`-Zeile werden als `127.0.0.1` geprüft. Paper-Server prüft der Launcher weiter an `127.0.0.1`.

# Why

Am 05.12.2026 lauschte Velocity auf dem Produktivserver nur auf `server-ip` 179.61.251.18, weil `VelocityConfigurator` `bind = "<getIp()>:25565"` schreibt. Seit dem Change `server-lifecycle` gilt ein Server mit geschlossenem Port und lebender JVM nach 2 Minuten als hängend. Die feste Prüfung an `127.0.0.1:25565` fand dort nichts, und der Launcher beendete einen gesunden Proxy. Lokal fiel das nie auf, weil `running-mode: LOCAL` an `localhost` bindet. Die Datei ist das, was der laufende Proxy tatsächlich bekommen hat.

`ServerLifecycleCheck` hält einen echten Listener nur auf `127.0.0.2` und zeigt: dort erreichbar, an `127.0.0.1` nicht. Der Hotfix auf dem Server war `server-ip: 0.0.0.0`.

# Rejected alternatives

- `Main.getIp()` bei jeder Prüfung: abgelehnt. In `running-mode: PUBLIC` ohne `server-ip` fragt es bei jedem Aufruf `checkip.amazonaws.com`, alle paar Sekunden. Hinter NAT liefert es eine Adresse, die lokal gar nicht gebunden ist.
- Die Adresse beim Konfigurieren merken: abgelehnt, weil sie nicht stimmt, wenn `velocity.toml` seit dem Start geändert wurde.

# Related

- [Der Proxy kommt immer zurück](/decisions/proxy-always-brought-back.md)
- [Server-Lebenszyklus](/capabilities/server-lifecycle.md)
- [Server-Prozesse werden über ihre PID verfolgt](/decisions/server-process-tracked-by-pid.md)
