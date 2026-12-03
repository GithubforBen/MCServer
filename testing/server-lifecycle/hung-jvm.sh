#!/bin/bash
# Stellt den SURVIVAL-Ausfall vom 30.11.2026 echt nach: eine JVM, deren Shutdown-Hook haengt, laeuft in tmux
# mit demselben Startbefehl wie ein Server ("echo $$ > .server.pid && exec java -jar ..."). Dann wird ihre
# tmux-Session beendet, wie es der alte Launcher tat, und geprueft, dass der Launcher-Code sie trotzdem findet
# und hart beendet. Braucht tmux, ein JDK mit javac und jar im PATH und ein JDK 25 in JAVA_HOME oder PATH.
# Vorher bauen: ./mvnw -B -q -pl ServerLauncherApplication -am compile
#
# spec: server-lifecycle#process-outlives-its-tmux-session
set -euo pipefail
cd "$(dirname "$0")/../.."
CLASSES="$PWD/ServerLauncherApplication/target/classes"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
WORK="$(mktemp -d)"
SESSION="lifecycle-check-$$"
trap 'tmux kill-session -t "$SESSION" 2>/dev/null || true; rm -rf "$WORK"' EXIT

[ -d "$CLASSES/com/benschnorr/utils/server" ] || { echo "Launcher erst bauen (siehe Kopf)"; exit 1; }
mkdir -p "$WORK/build" "$WORK/server"
javac -d "$WORK/build" testing/server-lifecycle/HungServer.java
printf 'Main-Class: HungServer\n' > "$WORK/build/manifest.txt"
jar cfm "$WORK/server/paper-stand-in.jar" "$WORK/build/manifest.txt" -C "$WORK/build" .

tmux new-session -d -s "$SESSION" -c "$WORK/server"
sleep 1
tmux send-keys -t "$SESSION" "echo \$\$ > .server.pid && exec '$(command -v "$JAVA")' -jar 'paper-stand-in.jar'" C-m
for _ in $(seq 1 20); do [ -s "$WORK/server/.server.pid" ] && break; sleep 0.5; done
PANE="$(tmux display -p -t "$SESSION" '#{pane_pid}')"
PID="$(cat "$WORK/server/.server.pid")"
[ "$PANE" = "$PID" ] || { echo "FAILED: PID-Datei ($PID) ist nicht die Pane ($PANE)"; exit 1; }
sleep 2

"$JAVA" -cp "$CLASSES" testing/server-lifecycle/HungJvmCheck.java "$WORK/server" "$SESSION"
