#!/bin/bash
# Checkliste fuer die Prozessverfolgung im Launcher (Change server-lifecycle). Das ist KEIN Test: das Skript
# fuehrt nichts aus, es druckt die Schritte und worauf man achten muss. Exit 2, damit niemand "gruen" daraus
# liest. Was sich ohne laufenden Launcher pruefen laesst, pruefen ServerLifecycleCheck, StartupProgressCheck
# und hung-jvm.sh automatisch.
#
# Voraussetzung: Launcher laeuft mit diesem Stand, Admin-Website offen (Server-Liste), Launcher-Konsole in
# tmux-Session "server" sichtbar. Fuer die Haenger-Schritte einen Wegwerf-Server TEST anlegen (Website:
# Server erstellen, Template EVENT), nicht SURVIVAL. Haenger werden mit SIGSTOP nachgestellt: ein gestoppter
# Prozess lebt weiter, gibt aber nichts frei - wie die JVM vom 30.11.

cat <<'TXT'
SERVER-LIFECYCLE - Schritte zum Abgehen (nichts davon wurde automatisch geprueft)

0. Aufbau
   TEST ueber die Website anschalten und warten, bis "laeuft" dasteht.
   Konsole: "Server TEST launched", spaeter "Server TEST is up". Nicht mehr "Server TEST started".
   cat servers/TEST/.server.pid  ->  dieselbe PID wie: pgrep -f "servers/TEST" bzw. ps -o pid,args

1. Start in eine noch laufende JVM
   # spec: server-lifecycle#start-while-the-old-process-is-still-saving
   tmux send-keys -t server-TEST stop C-m ; sofort danach: kill -STOP $(cat servers/TEST/.server.pid)
   Sobald der Port zu ist: Website zeigt TEST als "faehrt herunter ..." ohne Start-Knopf.
   curl -X POST .../api/servers/TEST/start (oder Start ueber eine andere Stelle) -> Fehler
   "TEST is still running as PID <n> ...". Der Prozess lebt weiter (ps).

2. Haenger ohne Stop-Anfrage
   # spec: server-lifecycle#server-hangs-while-shutting-down-on-its-own
   Der Stop in Schritt 1 kam nicht vom Launcher, zaehlt also als "von selbst". Nach gut 2 Minuten (der
   Autostart-Watchdog prueft alle 30 s): Konsole "TEST is hung: ... killing it", dann "Ending TEST (PID n)",
   nach 60 s "TEST ignored the shutdown request for 60 s - forced to end (SIGKILL)". ps: PID weg.
   TEST steht nicht in autostart, also startet ihn niemand neu.

3. Start nach dem Ende der alten JVM
   # spec: server-lifecycle#start-after-the-old-process-exited
   TEST ueber die Website anschalten. Erwartet: startet normal, "is up".

4. Angeforderter Stop, der nicht fertig wird
   # spec: server-lifecycle#requested-stop-does-not-finish
   TEST ueber die Website ausschalten, sofort kill -STOP auf seine PID. Nach gut 3 Minuten: "TEST did not
   finish stopping within 3 minutes - killing it", danach SIGKILL wie in 2. TEST bleibt aus.

5. Welt von fremdem Prozess gesperrt / Prozess endet vor "Done"
   # spec: server-lifecycle#process-exits-before-the-server-is-up
   In einem zweiten Terminal die Sperre von TEST halten (z. B. mit der Hilfsklasse aus ServerLifecycleCheck:
   java -cp ServerLauncherApplication/target/classes:ServerLauncherApplication/target/test-classes \
        com.benschnorr.utils.server.ServerLifecycleCheck servers/TEST/world/session.lock ).
   TEST anschalten -> Fehler "TEST: its world is locked by another process (...session.lock)". Sperre loesen.
   Dann TEST so starten, dass Paper selbst abbricht (z. B. kaputte server.properties oder zu wenig Speicher)
   -> Konsole "TEST failed to start: <Grund>" innerhalb von Sekunden, nicht erst nach 3 Minuten; Website zeigt
   "Start fehlgeschlagen" mit "Grund: ...".

6. Haengender Autostart-Server kommt wieder
   # spec: server-lifecycle#hung-autostart-server-comes-back
   Nur in einer ruhigen Minute: LOBBY (steht in autostart) wie in Schritt 2 haengen lassen
   (tmux send-keys -t server-LOBBY stop C-m ; kill -STOP <PID>). Nach ~2 Minuten Kill wie in 2, beim naechsten
   Watchdog-Lauf "LOBBY is gone without having been stopped - starting it again." und LOBBY laeuft wieder.

7. Einzel-Neustart wartet auf den Prozess
   # spec: server-lifecycle#restarting-one-server
   TEST laeuft. Website: Neustart, sofort kill -STOP auf die PID. Erwartet: kein neuer Start, solange die alte
   PID lebt; nach 2 Minuten "TEST did not stop in time - killing it before the restart.", dann SIGKILL und erst
   danach "Starting server TEST". Nie ein "session.lock: already locked" in servers/TEST/logs/latest.log.

8. Netzwerk-Neustart mit haengendem Server
   # spec: server-lifecycle#network-restart-with-a-hung-server
   TEST wie in Schritt 2 haengen lassen und, solange er "faehrt herunter" zeigt, /neustart 0 ausloesen.
   Erwartet: der Launcher beendet sich erst, wenn auch TESTs PID weg ist ("did not stop within three minutes -
   ending it" und SIGKILL). Nach dem Neustart: keine JVM von TEST mehr (ps).

9. Launcher-Neustart mit uebrig gebliebener JVM
   # spec: server-lifecycle#launcher-restarts-while-a-server-process-survived
   TEST laeuft. Den Launcher-Prozess hart beenden (kill -9 auf die Launcher-PID), TEST laeuft weiter.
   run.sh bzw. start.sh startet den Launcher neu. Erwartet, bevor irgendein Server startet: "TEST still has a
   java process from an earlier launcher run (PID n) - ending it before the network starts." und
   "The leftover process of TEST has ended."

10. Zwei Starts gleichzeitig
   # spec: server-lifecycle#two-start-requests-at-once
   TEST ist aus. Zwei Starts in derselben Sekunde: for i in 1 2; do curl -s -X POST .../api/servers/TEST/start & done
   Erwartet: eine Antwort "wird gestartet", die andere "is being started, stopped or killed right now" oder
   "laeuft bereits"; genau eine JVM von TEST (ps), kein LockException im Log.

11. Proxy an fester Adresse wird nicht als haengend beendet
   # spec: server-lifecycle#proxy-bound-to-a-fixed-address-stays-up
   Der Fall vom 05.12.2026: Velocity lauschte nur auf server-ip, der Launcher pruefte 127.0.0.1 und beendete
   es nach 2 Minuten. Launcher stoppen (Strg-C in "server"), in main-config.yml running-mode: PUBLIC und
   server-ip: 127.0.0.2 setzen, Launcher starten. grep bind servers/VELOCITY/velocity.toml -> "127.0.0.2:25565",
   ss -ltn | grep 25565 -> nur 127.0.0.2. Mindestens 3 Minuten warten: in der Konsole kein "VELOCITY closed its
   port" und kein "VELOCITY is hung", Velocity laeuft weiter (ps). Danach die alten Werte zuruecksetzen.

12. Proxy kommt von selbst zurueck
   # spec: server-lifecycle#proxy-killed-as-hung-comes-back
   # spec: server-lifecycle#proxy-keeps-dying
   # spec: server-lifecycle#proxy-stopped-on-purpose
   VELOCITY steht nicht in autostart. kill -9 $(cat servers/VELOCITY/.server.pid). Beim naechsten Watchdog-Lauf
   (spaetestens 30 s): "VELOCITY is gone without having been stopped - starting it again.", Port 25565 wieder
   offen. Das dreimal innerhalb von 30 Minuten -> beim vierten Mal "VELOCITY crashed 3 times in 30 minutes - it
   is left down until somebody starts it." und kein Start. Velocity ueber die Website starten, dann ueber die
   Website stoppen -> der Watchdog startet es nicht wieder; danach wieder anschalten.

13. Aufraeumen
   TEST ueber die Website ausschalten.
TXT
exit 2
