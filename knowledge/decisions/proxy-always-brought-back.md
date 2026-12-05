---
type: Decision
title: "Der Proxy kommt immer zurück"
description: Der Autostart-Watchdog bringt Velocity immer zurück, mit dem Limit der autostart-Server; abgelehnt ein autostart-Eintrag für VELOCITY.
status: draft
decision: accepted
change: 2026-12-06-proxy-probe-and-autostart
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-06T00:13:07+01:00 }
sources:
  - id: brief
    resource: ../../openspec/changes/archive/2026-12-06-proxy-probe-and-autostart/brief.md
  - id: watchdog
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/AutostartWatchdog.java
---

# Decision

Der `AutostartWatchdog` überwacht die Namen aus `autostart` und immer zusätzlich `VELOCITY` (`watchedNames()`). Ist der Proxy weg, ohne dass jemand ihn gestoppt hat, läuft er durch denselben Weg wie ein `autostart`-Server: gleiches Limit von 3 Starts in 30 Minuten, gleiche Meldungen. Gestartet wird er mit der Vorlage `PROXY`. `ServerTemplate.forServerName("VELOCITY")` liefert nämlich `EVENT` und hätte ihn als Paper-Server gestartet.

# Why

Der Launcher startet den Proxy bei jedem Netzwerkstart, aber nicht über `autostart`. Nach dem Kill am 05.12.2026 um 10:36 startete ihn deshalb niemand neu, und bis zum Handstart um 18:33 kam kein Spieler auf das Netzwerk. Ohne Proxy ist das ganze Netzwerk unerreichbar. Deshalb hängt seine Rückkehr an keiner Einstellung.

# Rejected alternatives

- `VELOCITY` in `autostart` eintragen: abgelehnt, weil die Erreichbarkeit dann an einem Eintrag in `main-config.yml` hinge, den man vergessen oder löschen kann. Außerdem startet der Netzwerkstart den Proxy ohnehin schon gesondert.
- Ohne Limit neu starten: abgelehnt, weil ein dauerhaft kaputter Proxy dann alle 30 Sekunden neu gestartet würde und die Ursache verdeckt bliebe.

# Related

- [Der Proxy wird an seiner Bind-Adresse geprüft](/decisions/proxy-probed-at-bind-address.md)
- [Server-Lebenszyklus](/capabilities/server-lifecycle.md)
- [Launcher](/architecture/launcher.md)
