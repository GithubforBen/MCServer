# server-lifecycle Specification

## Purpose
Defines how the launcher starts, watches, stops and ends the Java process of each server, so that a hung or orphaned process can never keep a server down unnoticed.

## Requirements

### Requirement: The launcher knows the process of every server it starts

The launcher SHALL record the process id of every server it starts in that server's directory, and SHALL decide whether a server's process is running by asking the operating system for that process, not by its tmux session or port. A recorded id whose process has ended, or now belongs to another program or directory, SHALL count as not running.

#### Scenario: Process outlives its tmux session

- **WHEN** a server's tmux session is gone but its Java process is still running
- **THEN** the launcher reports that server's process as running

#### Scenario: Stale process id is ignored

- **WHEN** a server's recorded process has ended and its id is reused by an unrelated process
- **THEN** the launcher reports that server's process as not running

### Requirement: A server's process is found without a recorded id

When no recorded id names a running process of a server, the launcher SHALL treat a running Java process started with `-jar` whose working directory is the server's directory as that server's process.

#### Scenario: Process without a recorded id

- **WHEN** SURVIVAL's directory has no recorded process id but a Java process started with `-jar` runs in that directory
- **THEN** the launcher reports that process as SURVIVAL's process

#### Scenario: Java process of another directory without a recorded id

- **WHEN** SURVIVAL's directory has no recorded process id and the only Java process started with `-jar` runs in another directory
- **THEN** the launcher reports SURVIVAL's process as not running

### Requirement: Leftover processes are ended when the launcher starts

When the launcher starts, it SHALL end every server process left by an earlier launcher run that is still running, before it starts any server, whether that run recorded its process id or not.

#### Scenario: Launcher restarts while a server process survived

- **WHEN** the launcher starts and SURVIVAL's process from the previous launcher run is still alive
- **THEN** the launcher ends that process and only then starts the network

#### Scenario: Launcher restarts while a pre-update server process survived

- **WHEN** the launcher starts and SURVIVAL's process from a launcher run that recorded no process id still holds its world
- **THEN** the launcher ends that process and only then starts the network

### Requirement: Killing a server ends its process

Killing a server SHALL first ask its process to shut down and SHALL force it to end when it is still alive 60 seconds later. The kill SHALL return only once the process is gone.

#### Scenario: Process ignores the request to shut down

- **WHEN** a server is killed whose process does not react to hangup or terminate signals
- **THEN** the process is forced to end after 60 seconds and the launcher logs that it was forced

#### Scenario: Process shuts down when asked

- **WHEN** a server is killed whose process exits on the shutdown request
- **THEN** the process is not forced and the kill returns as soon as it exited

### Requirement: A start is refused while the server's process or world is still in use

The launcher SHALL refuse to start a server while that server's previous process is still running, and SHALL refuse to start a Paper server while its world's `session.lock` is held by any process. The refusal SHALL name the reason and SHALL NOT disturb the running process.

#### Scenario: Start while the old process is still saving

- **WHEN** a start of SURVIVAL is requested while its previous process closed its port but is still running
- **THEN** the start is refused with a message naming the running process, and that process keeps running

#### Scenario: World locked by an unknown process

- **WHEN** a start of SURVIVAL is requested while another process holds its world's `session.lock`
- **THEN** the start is refused with a message naming the locked world

#### Scenario: Start after the old process exited

- **WHEN** a start of SURVIVAL is requested after its previous process exited and released the world
- **THEN** the server starts

### Requirement: Start results are reported truthfully

The launcher SHALL report a server as up only once its console reports that it is done starting. A start that fails SHALL be reported as failed in the launcher console and on the admin website, with the first error line when the console shows one.

#### Scenario: Server comes up

- **WHEN** a started server prints its `Done (` line
- **THEN** the launcher console reports the server as up

#### Scenario: World is locked during start

- **WHEN** a started server prints that it failed to start, followed by a lock exception
- **THEN** the launcher console and the admin website report the start as failed with the lock exception line

#### Scenario: Process exits before the server is up

- **WHEN** a started server's process ends before the server reported being done
- **THEN** the start is reported as failed

### Requirement: Servers that stop answering are followed until their process exits

When a server's port closes, the launcher SHALL keep following its process until it exits, and the admin website SHALL show the server as shutting down meanwhile. A process still alive 2 minutes after its port closed without a requested stop SHALL be killed as hung; a requested stop not finished after 3 minutes SHALL be killed too.

#### Scenario: Server hangs while shutting down on its own

- **WHEN** SURVIVAL's port closes without anybody stopping it and its process is still alive 2 minutes later
- **THEN** the launcher logs it as hung and kills the process

#### Scenario: Hung autostart server comes back

- **WHEN** a hung server listed under `autostart` was killed
- **THEN** the autostart watchdog starts it again and counts that start toward its limit of 3 starts in 30 minutes

#### Scenario: Requested stop does not finish

- **WHEN** a stopped server's process is still alive 3 minutes after the stop was requested
- **THEN** the launcher kills the process and does not start the server again

#### Scenario: Server shuts down normally

- **WHEN** a server's process exits within those limits after its port closed
- **THEN** nothing is killed and the server is no longer shown as shutting down

### Requirement: Restarts wait for processes, not ports

Restarting the network SHALL stop and wait for every server process, including servers that already closed their port, and SHALL kill those still running after 3 minutes. Restarting one server SHALL wait for its process to exit, SHALL kill it when the wait times out, and SHALL then start the server.

#### Scenario: Network restart with a hung server

- **WHEN** the network restarts while a server's port is closed but its process is still running
- **THEN** the launcher waits for that process too and kills it before the launcher exits

#### Scenario: Restarting one server

- **WHEN** a single server is restarted from the admin website or by a network event
- **THEN** the new process starts only after the old process exited or was killed

### Requirement: One lifecycle action per server at a time

The launcher SHALL run at most one start, stop or kill of the same server at a time. A start requested while another action on that server is running SHALL be refused with a message.

#### Scenario: Two start requests at once

- **WHEN** two starts of SURVIVAL are requested at the same moment
- **THEN** exactly one Java process for SURVIVAL is started

### Requirement: The proxy is probed where it listens

The launcher SHALL probe the proxy's port at the host of the `bind` address in the proxy's own configuration file. When that host is a wildcard address (`0.0.0.0` or `::`), is empty, or cannot be read, the launcher SHALL probe `127.0.0.1` instead. Paper servers SHALL keep being probed at `127.0.0.1`.

#### Scenario: Proxy bound to a fixed address stays up

- **WHEN** the proxy is configured to bind to `179.61.251.18:25565` and listens there
- **THEN** the launcher reports its port as open and does not kill it as hung

#### Scenario: Proxy bound to all addresses

- **WHEN** the proxy is configured to bind to `0.0.0.0:25565`
- **THEN** the launcher probes `127.0.0.1:25565`

#### Scenario: Bind address cannot be read

- **WHEN** the proxy's configuration file is missing or has no `bind` entry
- **THEN** the launcher probes `127.0.0.1:25565`

### Requirement: The proxy comes back on its own

When the proxy is gone without a requested stop, the autostart watchdog SHALL start it again, whether or not it is listed under `autostart`. Those starts SHALL count toward the same limit as for `autostart` servers: after 3 starts within 30 minutes the proxy SHALL be left down and the launcher console SHALL say so. A proxy that was stopped on purpose SHALL NOT be started again.

#### Scenario: Proxy killed as hung comes back

- **WHEN** the proxy's process was killed as hung and nobody requested a stop
- **THEN** the autostart watchdog starts the proxy again and counts that start toward its limit

#### Scenario: Proxy keeps dying

- **WHEN** the proxy was started again 3 times within 30 minutes and is gone again
- **THEN** the watchdog leaves it down and the launcher console says that it is left down

#### Scenario: Proxy stopped on purpose

- **WHEN** an operator stopped the proxy
- **THEN** the autostart watchdog does not start it again
