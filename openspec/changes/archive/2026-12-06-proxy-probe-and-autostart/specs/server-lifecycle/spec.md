## ADDED Requirements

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
