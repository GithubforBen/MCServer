# Tasks

## 1. Probe the proxy at its bind address

```yaml
files:
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ProxyAddress.java
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/ServerInstance.java
  - ServerLauncherApplication/src/test/java/com/benschnorr/utils/server/ServerLifecycleCheck.java
depends: []
scenarios:
  - server-lifecycle#proxy-bound-to-a-fixed-address-stays-up
  - server-lifecycle#proxy-bound-to-all-addresses
  - server-lifecycle#bind-address-cannot-be-read
agent: implementer
```

- [x] 1.1 Add `ProxyAddress`: reads the host of the `bind` line in a `velocity.toml` (`host:port` and `[v6]:port`), maps `0.0.0.0`, `::`, an empty host, a missing file or a missing `bind` to `127.0.0.1`; add checks for each case to `ServerLifecycleCheck`
  - Done when: `ServerLifecycleCheck` runs and exits 0 with the new bind-address checks
- [x] 1.2 Move the socket connect of `ServerInstance.isAlive()` into a static probe helper taking host and port; probe the proxy at `ProxyAddress` of its own `velocity.toml`, Paper servers still at `127.0.0.1`; add a check with a real listener bound only to `127.0.0.2` that is reachable at the address read from a `velocity.toml` naming it and not at `127.0.0.1`
  - Done when: `ServerLifecycleCheck` exits 0, and the `127.0.0.2` check fails when the probe is pointed back at `127.0.0.1`

## 2. The watchdog brings the proxy back

```yaml
files:
  - ServerLauncherApplication/src/main/java/com/benschnorr/utils/server/AutostartWatchdog.java
  - ServerLauncherApplication/src/test/java/com/benschnorr/utils/server/ServerLifecycleCheck.java
depends: [1]
scenarios:
  - server-lifecycle#proxy-killed-as-hung-comes-back
  - server-lifecycle#proxy-keeps-dying
  - server-lifecycle#proxy-stopped-on-purpose
agent: implementer
```

- [x] 2.1 The watchdog walks a list made by a pure function of the `autostart` entries that always contains `VELOCITY` exactly once; the proxy then goes through the existing stopped-on-purpose, process-running, limit and message path, started with the proxy's template and memory as at network start; add checks for the list (with and without `VELOCITY` in `autostart`, unknown names ignored)
  - Done when: `ServerLifecycleCheck` exits 0 with the new watchdog checks

## 3. Docs

```yaml
files:
  - README.md
  - testing/server-lifecycle/recipe.sh
depends: [2]
scenarios: []
agent: implementer
```

- [x] 3.1 README section "Prozesse, Hänger und gesperrte Welten": the proxy is probed at its bind address and is always brought back by the watchdog; add a recipe step to `testing/server-lifecycle/recipe.sh` that binds the proxy to a fixed local address (`server-ip`) and checks it outlives the 2-minute hung check
  - Done when: README and recipe describe both behaviors and name the 05.12.2026 incident

## 4. Knowledge

```yaml
files:
  - knowledge/capabilities/server-lifecycle.md
  - knowledge/decisions/proxy-probed-at-bind-address.md
  - knowledge/decisions/proxy-always-brought-back.md
  - knowledge/runbooks/hung-server.md
  - knowledge/architecture/launcher.md
depends: [3]
scenarios: []
agent: knowledge-curator
```

- [x] 4.1 Write the concepts listed in knowledge.md
  - Done when: `node scripts/specfold.mjs validate` passes

## Workflow follow-up

- `openspec archive proxy-probe-and-autostart`, then `node scripts/specfold.mjs sync proxy-probe-and-autostart` in the same PR.
- Deploy on the production host when the user says so (design.md Migration Plan), including `server-ip: 179.61.251.18`.
