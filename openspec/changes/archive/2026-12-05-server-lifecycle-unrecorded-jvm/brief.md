## Wish

"Der survival server crash und der Session lock wird nicht geöffnet ein Update sollte das fixen, hat es aber nicht getan." After the `server-lifecycle` update (PR #54) was built and deployed, SURVIVAL still does not start because its `world/session.lock` stays held. The hung JVM was started by the launcher from before the update, so it has no `.server.pid`; the new launcher only follows PIDs from that file and, for a lock held by an unknown process, refuses the start without ending anything. Nothing ever ends that JVM.

## Decisions

| # | Question | Answer | Source |
| --- | --- | --- | --- |
| Q1 | What does the launcher do with a server JVM that has no usable `.server.pid`? | Find it through its working directory (a `java ... -jar` process whose `/proc/<pid>/cwd` is the server directory) and treat it like a recorded one: ended at launcher start, refused-start message names it, kill ends it | user |
| Q2 | Was the update actually deployed? | Yes, rebuilt and the launcher restarted | user |
| Q3 | How strict is the fallback match? | The executable must be named `java`, the command line must contain `-jar`, and the working directory must be readable and equal to the server directory; an unreadable working directory never matches in the fallback | delegated |

## Out of scope

- The cause of the hang itself (item pile, portal ticket on SURVIVAL).
- Ending processes of other users whose `/proc` entries cannot be read.

## Open questions

## Confirmation

confirmed_by: human:Githubforben
confirmed_at: 2026-12-05T11:00:00+01:00
