---
type: Decision
title: "Server-Prozesse werden über ihre PID verfolgt"
description: PID per exec in .server.pid statt tmux-Pane oder Port; abgelehnt pane_pid und das Behalten sterbender Server in der Online-Liste.
status: draft
decision: accepted
change: 2026-12-03-server-lifecycle
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-03T18:48:48+01:00 }
sources:
  - id: brief
    resource: ../../openspec/changes/archive/2026-12-03-server-lifecycle/brief.md
  - id: design
    resource: ../../openspec/changes/archive/2026-12-03-server-lifecycle/design.md
  - id: process
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerProcess.java
  - id: lock
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/WorldLock.java
  - id: policy
    resource: ../../ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/LingerPolicy.java
---

# Decision

Der Startbefehl in tmux lautet `echo $$ > .server.pid && exec '<java>' … -jar '<jar>'`. Die Shell schreibt ihre eigene PID, `exec` macht denselben Prozess zur JVM. `ServerProcess.find()` nimmt die PID nur an, wenn der Prozess lebt, `-jar` in seiner Kommandozeile steht und sein Arbeitsverzeichnis (`/proc/<pid>/cwd`) das Serververzeichnis ist; alle Paper-Server laufen mit demselben Jar-Namen, deshalb zählt das Verzeichnis.

`ServerHandler.getInstances()` bleibt die Liste der Server, die online sind oder noch starten. Ein Server mit geschlossenem Port und lebender JVM wandert in eine zweite Liste (`lingering`). `LingerPolicy` entscheidet: ohne Stop-Anfrage nach 2 Minuten hängend, mit Stop-Anfrage nach 3 Minuten abgelaufen. Beendet wird mit tmux-Hangup, `ProcessHandle.destroy()` (SIGTERM, erreicht auch JVMs ohne Sitzung) und nach 60 Sekunden `destroyForcibly()` (SIGKILL). Nennt `.server.pid` keinen lebenden Prozess des Servers, sucht `find()` unter allen Prozessen einen, dessen Programm `java` heißt, dessen Kommandozeile `-jar` enthält und dessen lesbares Arbeitsverzeichnis das Serververzeichnis ist; ein unlesbares Verzeichnis zählt hier nie. Damit gelten Orphan-Ende beim Launcher-Start, Start-Verweigerung und Kill auch für JVMs ohne PID-Datei (Change `server-lifecycle-unrecorded-jvm`). Vor jedem Start eines Paper-Servers fragt `WorldLock` per `FileChannel.tryLock()` die Sperre auf `<level-name>/session.lock` ab.

Start, Stop und Kill eines Servers sind über einen `ReentrantLock` je Name serialisiert; ein Start nimmt ihn mit `tryLock()` und verweigert, statt hinter einem 60-Sekunden-Kill zu warten.

# Why

SIGHUP und SIGTERM lösen in einer JVM nur die Shutdown-Hooks aus. Hängt der Hook, etwa Paper's `ServerShutdownThread`, der auf einen nie fertig werdenden Stopp wartet, blockiert jedes weitere Signal an `java.lang.Shutdown`. Nur SIGKILL beendet so einen Prozess. Das zeigte der Thread-Dump der hängenden SURVIVAL-JVM am 03.12.2026, und `testing/server-lifecycle/hung-jvm.sh` stellt es nach.

Die PID-Datei überlebt einen Neustart des Launchers; so findet ein neuer Launcher JVMs des alten und beendet sie, bevor er startet. Die Sperrprüfung fängt auch JVMs, von denen der Launcher gar nichts weiß. Allein reichte sie aber nicht: Sie verweigert nur den Start, beendet nichts, und so blieb SURVIVAL nach dem Deploy an einer JVM des alten Launchers ohne PID-Datei hängen. Deshalb sucht `find()` ohne PID-Datei über das Arbeitsverzeichnis.

# Rejected alternatives

- PID über `tmux display -p '#{pane_pid}'`: abgelehnt, weil sie mit der Sitzung verschwindet und einen Launcher-Neustart nicht überlebt.
- Sterbende Server in `getInstances()` behalten: abgelehnt, weil viele Aufrufer (`doesInstanceExist` in Events, Runden, Poker, Speicherwache, Idle-Watchdog, Whitelist) die Liste als „online“ lesen.
- Nur SIGTERM statt SIGKILL: abgelehnt, ein hängender Shutdown-Hook blockiert es genauso wie SIGHUP.
- Übrig gebliebene JVMs übernehmen statt beenden: abgelehnt (Brief Q10), der Launcher hätte keine Konsole und keinen Startstatus für sie.

# Related

- [Server-Lebenszyklus](/capabilities/server-lifecycle.md)
- [Launcher](/architecture/launcher.md)
