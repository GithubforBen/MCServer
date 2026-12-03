## Wish

"gut mache die changes in /IdeaProjects/MCServer und pushe das dann alles": implement the launcher changes from the incident report of 2026-12-03 ("MCServer launcher: changes after the SURVIVAL lockout"). SURVIVAL was down from 2026-11-30 19:55 to 2026-12-03 17:08 because the launcher let a hung Paper JVM outlive its tmux session, never force-killed it, and kept starting new servers against the still-locked world while reporting them as started.

## Decisions

| # | Question | Answer | Source |
| --- | --- | --- | --- |
| Q1 | Which report items are in scope? | All 8: PID tracking, a `kill()` that ends the process, refusing starts into a locked world or over a live JVM, an honest start status, lifecycle states instead of "port closed = gone", hung servers in the scheduled restart, the web-console restart waiting for the process, and one start/stop/kill at a time per server | user |
| Q2 | What happens to a hung server (port closed for more than 2 minutes, JVM still alive)? | Kill it (SIGHUP, then SIGKILL after 60 s) and restart it through the autostart watchdog; the restart counts toward the existing limit of 3 restarts in 30 minutes | user |
| Q3 | How is it delivered? | Branch `claude/launcher-prozess-pid`, pull request into `master`, merged by Claude once checks pass | user |
| Q4 | How long does `kill()` wait after SIGHUP before SIGKILL? | 60 seconds; SIGTERM is skipped because a JVM whose shutdown hook hangs blocks it the same way | delegated |
| Q5 | When does a stopping server count as hung? | Port closed for more than 2 minutes while the JVM is alive and nobody asked it to stop; a requested stop gets the existing 3-minute timeouts | delegated |
| Q6 | Where does the launcher remember the PID? | A `.server.pid` file in the server directory, written by the start command itself (`echo $$ > .server.pid && exec java ...`), so a restarted launcher still finds JVMs of the previous run | delegated |
| Q7 | How is a held world lock detected? | `FileChannel.tryLock()` on `world/session.lock` from the launcher, the same OS lock Minecraft holds | delegated |
| Q8 | Where does a failed start show? | Launcher console and the server list of the admin website (state FAILED with the first error line); no Discord message | delegated |
| Q9 | Which hung servers are restarted? | Every hung server is killed; only servers in `autostart` are started again, as today | delegated |
| Q10 | What about a server JVM left over from an earlier launcher run (found through its `.server.pid`)? | The launcher ends it at its own start, before it starts any server, with the same hangup-then-SIGKILL as Q4 | delegated |
| Q11 | What does restarting a single server (web console, network event) do when the old process does not exit in time? | It kills the old process and starts the server anyway; today it gives up without starting | delegated |

## Out of scope

- Fixing the item farm, the portal ticket or `merge-radius` on SURVIVAL: game configuration, not launcher code.
- Updating Paper.
- Discord notifications for failed or hung servers.

## Open questions

## Confirmation

confirmed_by: human:Githubforben
confirmed_at: 2026-12-03T18:34:51+01:00
