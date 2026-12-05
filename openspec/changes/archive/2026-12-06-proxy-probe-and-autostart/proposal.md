# Proposal

## Why

On 2026-12-05 nobody could join the network for eight hours. The production proxy binds to `server-ip` (179.61.251.18), but the launcher, since `server-lifecycle`, probes it at `127.0.0.1:25565`. It took the healthy proxy for a server whose port had closed, killed it as hung after 2 minutes, and nothing started it again because the proxy is not in `autostart`. The hotfix (`server-ip: 0.0.0.0` on the host) hides the fault; any setup with a fixed bind address still loses its proxy.

## What Changes

- The launcher probes the proxy's port at the host of the `bind` address in the proxy's own `velocity.toml`; a wildcard, empty or unreadable address is probed at `127.0.0.1`. Paper servers keep being probed at `127.0.0.1`.
- The autostart watchdog brings the proxy back whenever it is gone without a requested stop, with the same limit as `autostart` servers (3 starts in 30 minutes), whether or not it is listed under `autostart`.
- On the production host `server-ip` goes back to `179.61.251.18` when this is deployed.

This builds on [Server-Prozesse werden über ihre PID verfolgt](/decisions/server-process-tracked-by-pid.md) and the [Server-Lebenszyklus](/capabilities/server-lifecycle.md) card; the hung-server rule itself stays as it is. The proxy's role is described in [Velocity](/architecture/velocity.md) and [Launcher](/architecture/launcher.md). No rejected decision in `knowledge/decisions/` covers probing or restarting the proxy.

## Capabilities

### New Capabilities

### Modified Capabilities

- `server-lifecycle`: adds where the proxy's port is probed, and that the proxy comes back on its own after a crash or a kill.

## Impact

- `ServerLauncherApplication`: `ServerInstance.isAlive()` (probe address for the proxy), `AutostartWatchdog` (the proxy joins the servers it brings back), a small reader for the proxy's bind address.
- Tests: `ServerLifecycleCheck` gains the probe and watchdog checks.
- Production: `main-config.yml` `server-ip` back to `179.61.251.18`, one launcher restart.
- Docs: README (restart/watchdog section), the `hung-server` runbook, knowledge cards.
