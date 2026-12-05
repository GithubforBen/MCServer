# Decision

* [Bedwars: eine Arena pro Server, Phasen als Klassen, Addons nur über Events](bedwars-foundations.md) - Die Grundentscheidungen des Bedwars-Plugins, auf denen Rundenablauf und Addons aufbauen.
* [Das Labor bleibt ein Zusatz](lab-is-an-addon.md) - Das Labor bleibt ein vanilla-naher Zusatz auf Survival; Razzien und neue Bits wurden verworfen.
* [Eigener Tick für Zuckerrohr, sonst Vanilla-Brauen](lab-brewing-engine.md) - Zuckerrohr braut mit eigenem Tick auf leeren Slots, alles andere läuft auf dem Vanilla-Brauen.
  * Referenced from code: Survival/src/main/java/com/benschnorr/survival/featrues/lab/brew/BrewState.java:7
  * Referenced from code: Survival/src/main/java/com/benschnorr/survival/featrues/lab/brew/LabArrow.java:24
  * Referenced from code: Survival/src/main/java/com/benschnorr/survival/featrues/lab/brew/LabBrewing.java:42
  * Referenced from code: Survival/src/main/java/com/benschnorr/survival/featrues/lab/brew/LabPurifying.java:33
* [Gadgets sind nie ein Spielvorteil und liegen in einem Slot pro Server](gadget-choices.md) - Warum die 18 Gadgets pro Server getrennt ausgewählt werden und warum Bedwars keine Gadgets einschaltet.
* [Rückkauf zahlt die Teamkasse über den bestätigten Weg](shop-buyback-paid-by-team.md) - Rückkauf zahlt die Teamkasse über den bestätigten Weg, auch das eigene Team darf verkaufen.
* [Server-Prozesse werden über ihre PID verfolgt](server-process-tracked-by-pid.md) - PID per exec in .server.pid statt tmux-Pane oder Port; abgelehnt pane_pid und das Behalten sterbender Server in der Online-Liste.
  * Referenced from code: ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/LingerPolicy.java:9
  * Referenced from code: ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerHandler.java:36
  * Referenced from code: ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerInstance.java:111
  * Referenced from code: ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerProcess.java:20
  * Referenced from code: ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerProcess.java:100
  * Referenced from code: ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/WorldLock.java:19
* [Shop-Mannequins werden übernommen](shop-mannequin-lifecycle.md) - Mannequins der Shops leben wie Villager persistent und werden übernommen, nicht neu aufgebaut wie in der Lobby.
