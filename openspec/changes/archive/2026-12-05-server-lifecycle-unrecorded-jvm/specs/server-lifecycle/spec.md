## MODIFIED Requirements

### Requirement: The launcher knows the process of every server it starts

The launcher SHALL record the process id of every server it starts in that server's directory, and SHALL decide whether a server's process is running by asking the operating system for that process, not by its tmux session or port. A recorded id whose process has ended, or now belongs to another program or directory, SHALL count as not running. When no recorded id names a running process of the server, the launcher SHALL treat a running Java process started with `-jar` whose working directory is the server's directory as that server's process.

#### Scenario: Process outlives its tmux session

- **WHEN** a server's tmux session is gone but its Java process is still running
- **THEN** the launcher reports that server's process as running

#### Scenario: Stale process id is ignored

- **WHEN** a server's recorded process has ended and its id is reused by an unrelated process
- **THEN** the launcher reports that server's process as not running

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
