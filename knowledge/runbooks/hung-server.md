---
type: Runbook
title: "Hängender oder verwaister Server"
description: "Hängende oder verwaiste Server erkennen (jcmd, session.lock, .server.pid), was der Launcher selbst tut, und was, wenn er einen gesunden Proxy beendet."
status: draft
stale_after: 2027-03-03T18:48:49+01:00
generated: { by: claude-code/claude-opus-5-5, at: 2026-12-03T18:48:49+01:00 }
sources:
  - id: readme
    resource: ../../README.md
  - id: recipe
    resource: ../../testing/server-lifecycle/recipe.sh
---

# When to use

Ein Server startet nicht, sein Log endet mit `session.lock: already locked`, oder die Website zeigt ihn lange als „fährt herunter …“. Seit dem Change `server-lifecycle` beendet der Launcher hängende JVMs nach 2 bzw. 3 Minuten selbst; seit `server-lifecycle-unrecorded-jvm` findet er auch JVMs ohne `.server.pid` über ihr Arbeitsverzeichnis und beendet sie beim Launcher-Start. Dieses Runbook ist für den Fall, dass das nicht greift, etwa weil `/proc/<pid>/cwd` der JVM für den Launcher-Benutzer nicht lesbar ist (andere Benutzer).

Sonderfall Proxy: Kommt niemand auf das Netzwerk und zeigt die Launcher-Konsole `VELOCITY closed its port … waiting for it to exit` und danach `VELOCITY is hung`, obwohl `servers/VELOCITY/logs/latest.log` ein `Done` und `Listening on …` hat, dann hat der Launcher Velocity nicht dort geprüft, wo es lauscht. Das war am 05.12.2026 so, vor dem Change `proxy-probe-and-autostart`.

# Steps

1. Welche JVM gehört zum Server? `cat servers/<NAME>/.server.pid`, sonst alle Java-Prozesse mit ihrem Verzeichnis: `for p in $(pgrep java); do echo "$p $(readlink /proc/$p/cwd)"; done`.
2. Hält sie die Welt? `servers/<NAME>/logs/latest.log` der letzten Startversuche auf `LockException` prüfen. Hat sie keinen Port mehr (`ss -ltnp | grep <pid>`) und ist ihr Terminal gelöscht (`ls -l /proc/<pid>/fd/0` zeigt `(deleted)`), ist sie verwaist.
3. Warum hängt sie? `jcmd <pid> Thread.print > /tmp/dump.txt`. Am 30.11.2026 standen dort zwei `SIGHUP handler`-Threads: einer wartete in `Thread.join` auf `ServerShutdownThread`, der zweite blockierte an `java.lang.Shutdown`. Dann helfen weder SIGHUP noch SIGTERM.
4. Vorher die Welt sichern: `cp -a servers/<NAME>/world backups/<datum>-<name>-vor-kill/`.
5. Beenden: `kill -9 <pid>`. Danach den Server über die Website starten.
6. Proxy beendet, obwohl er lief: `grep bind servers/VELOCITY/velocity.toml` mit `ss -ltnp | grep 25565` vergleichen. Ein alter Launcher prüft nur `127.0.0.1`. Hotfix: Launcher stoppen (Strg-C in der tmux-Sitzung `server`, warten bis alle JVMs weg sind), in `main-config.yml` `server-ip: 0.0.0.0` setzen, `./start.sh`. Bei laufendem Launcher wirkt die Änderung nicht, er überschreibt die Datei beim Herunterfahren. Seit dem Change kommt Velocity außerdem über den Autostart-Watchdog von selbst zurück.
7. Ursache des ursprünglichen Hängers suchen: die Watchdog-Dumps in `logs/` zeigen den Server-Thread. Am 30.11.2026 war es `ItemEntity.mergeWithNeighbours`, also ein Item-Haufen. Ein Portal-Ticket in `chunk_tickets.dat` hielt die Farm ohne Spieler geladen.

# Verify

`ps -p <pid>` findet nichts mehr, der nächste Start zeigt in der Launcher-Konsole „is up“ und kein `LockException` im Log.

# Related

- [Server-Lebenszyklus](/capabilities/server-lifecycle.md)
- [Server-Prozesse werden über ihre PID verfolgt](/decisions/server-process-tracked-by-pid.md)
- [Der Proxy wird an seiner Bind-Adresse geprüft](/decisions/proxy-probed-at-bind-address.md)
