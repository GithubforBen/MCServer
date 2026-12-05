## Wish

"Wir haben immer noch das Problem ... ich komme nicht auf den Server" - and after the cause was found: "gut, fixe das". On the production host the proxy binds to `server-ip` (179.61.251.18), but since `server-lifecycle` (PR #54) the launcher probes the proxy at `127.0.0.1:25565`. It took the healthy proxy for a server whose port had closed and killed it as hung after 2 minutes; nothing started it again, so nobody could join from 10:36 until it was restarted by hand at 18:33 on 2026-12-05. The launcher must probe the proxy where it really listens, and a proxy that is gone without a requested stop must come back on its own.

## Decisions

| # | Question | Answer | Source |
| --- | --- | --- | --- |
| Q1 | Which address does the launcher probe the proxy at? | The `bind` address written in the proxy's own `velocity.toml` | user |
| Q2 | What about wildcard or missing bind addresses? | `0.0.0.0`, `::`, an empty host or no readable `bind` are probed at `127.0.0.1` | delegated |
| Q3 | Should the autostart watchdog bring the proxy back? | Yes, in scope (was offered as a backlog item) | user |
| Q4 | When does the watchdog bring the proxy back? | Always when it is gone without a requested stop, like a server listed under `autostart`; not configurable, no `autostart` entry needed | user |
| Q5 | Restart limit for the proxy? | The same as for `autostart` servers: at most 3 starts in 30 minutes, then it is left down and the console says so | user |
| Q6 | A proxy stopped on purpose? | Not started again, as for `autostart` servers | delegated |
| Q7 | How is the fix tested? | A real socket test: a listener bound only to `127.0.0.2` must count as reachable when that is the bind address; plus checks for reading the bind address, the wildcard fallback and the watchdog's decision for the proxy | delegated |
| Q8 | `server-ip` on the production host after the fix? | Back to `179.61.251.18` (hotfix had set `0.0.0.0`) | user |
| Q9 | How is it deployed? | The user says when; Claude stops the launcher, pulls and builds, sets `server-ip` back while the launcher is stopped, starts the network and checks that the proxy outlives the 2-minute hung check | user |

## Out of scope

- Why the proxy binds to `server-ip` at all, and `getIp()`'s lookup of the public address.
- The duplicate `SURVIVAL` member seen in the JGroups view on 2026-12-05.

## Open questions

## Confirmation

confirmed_by: human:GithubForBen
confirmed_at: 2026-12-05T23:43:51+01:00
