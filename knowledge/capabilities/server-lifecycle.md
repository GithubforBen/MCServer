---
type: Capability
title: Server-Lebenszyklus im Launcher
description: "Warum der Launcher Server-JVMs über ihre PID verfolgt, Hänger beendet, gesperrte Welten nicht startet und den Proxy an seiner Bind-Adresse prüft."
status: draft
spec: openspec/specs/server-lifecycle/spec.md
resource: ../../openspec/specs/server-lifecycle/spec.md
change: 2026-12-06-proxy-probe-and-autostart
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-03T18:48:48+01:00 }
sources:
  - id: process
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerProcess.java
  - id: handler
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerHandler.java
  - id: hung-jvm
    resource: ../../testing/server-lifecycle/hung-jvm.sh
  - id: proposal-2026-12-03-server-lifecycle
    resource: ../../openspec/changes/archive/2026-12-03-server-lifecycle/proposal.md
  - id: design-2026-12-03-server-lifecycle
    resource: ../../openspec/changes/archive/2026-12-03-server-lifecycle/design.md
  - id: proxy-address
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ProxyAddress.java
  - id: watchdog
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/AutostartWatchdog.java
  - id: proposal-2026-12-06-proxy-probe-and-autostart
    resource: ../../openspec/changes/archive/2026-12-06-proxy-probe-and-autostart/proposal.md
  - id: proposal-2026-12-05-server-lifecycle-unrecorded-jvm
    resource: ../../openspec/changes/archive/2026-12-05-server-lifecycle-unrecorded-jvm/proposal.md
  - id: proposal-2026-12-06-proxy-probe-and-autostart
    resource: ../../openspec/changes/archive/2026-12-06-proxy-probe-and-autostart/proposal.md
  - id: design-2026-12-06-proxy-probe-and-autostart
    resource: ../../openspec/changes/archive/2026-12-06-proxy-probe-and-autostart/design.md
---

# Why

Vom 30.11.2026 19:55 bis 03.12.2026 17:08 war SURVIVAL aus, obwohl der Server selbst nur eine Minute hing. Auslöser war ein Haufen Item-Entities an einer Farm, die ein Netherportal ständig geladen hielt; der Paper-Watchdog wollte den Server stoppen, und der Stopp blieb hängen. Der Launcher kannte den Server nur über tmux-Sitzung und Port: er hielt den geschlossenen Port für „weg“, beendete die tmux-Sitzung der noch stoppenden JVM (SIGHUP), und deren Shutdown-Hook wartete danach für immer. Die JVM hielt drei Tage lang 14 GB und `world/session.lock`. Fünf Neustarts starben in Sekunden an der Sperre, die Konsole meldete jedes Mal „Server SURVIVAL started“.

# How it works

Der Startbefehl schreibt die PID nach `.server.pid` und wird per `exec` selbst zur JVM; der Launcher fragt das Betriebssystem nach dieser PID. Ein Server, dessen Port zu ist und dessen JVM noch läuft, wird weiterverfolgt, statt vergessen. Hängt er zu lange, wird er beendet, und zwar so, dass es auch bei einem hängenden Shutdown-Hook wirkt. Ein Start wird verweigert, solange die alte JVM lebt oder die Welt gesperrt ist, und der Status sagt erst „is up“, wenn der Server es selbst sagt. Fehlt die PID-Datei oder nennt sie keinen lebenden Prozess, sucht der Launcher eine `java -jar`-JVM, deren Arbeitsverzeichnis das Serververzeichnis ist. So erreicht er auch JVMs, die ein Launcher von vor dem 03.12.2026 gestartet hat: Nach dem Deploy von PR #54 blieb SURVIVAL am 05.12.2026 genau an so einer JVM gesperrt, weil der neue Launcher sie nicht kannte und den Start nur verweigerte. Wie das gebaut ist und was dagegen sprach: [Entscheidung](/decisions/server-process-tracked-by-pid.md).

Die Hänger-Regel hat am 05.12.2026 selbst einen Ausfall verursacht. Der Launcher prüfte jeden Port an `127.0.0.1`, auf dem Produktivserver lauschte Velocity aber nur auf `server-ip`. Von 10:36 bis 18:33 galt ein gesunder Proxy deshalb als hängend, wurde beendet, und weil er nicht in `autostart` steht, startete ihn niemand neu. Seitdem prüft der Launcher den Proxy an der `bind`-Adresse aus seiner `velocity.toml` ([Entscheidung](/decisions/proxy-probed-at-bind-address.md)), und der Autostart-Watchdog bringt ihn immer zurück ([Entscheidung](/decisions/proxy-always-brought-back.md)).

`testing/server-lifecycle/hung-jvm.sh` stellt den Hänger mit tmux und einer JVM mit hängendem Shutdown-Hook echt nach. Die Schritte, die einen laufenden Launcher brauchen, stehen in `testing/server-lifecycle/recipe.sh` und sind noch nicht auf dem echten Server abgegangen.

# Related

- [Launcher](/architecture/launcher.md)
- [Hängender oder verwaister Server](/runbooks/hung-server.md)
- [Der Proxy wird an seiner Bind-Adresse geprüft](/decisions/proxy-probed-at-bind-address.md)
- [Der Proxy kommt immer zurück](/decisions/proxy-always-brought-back.md)
