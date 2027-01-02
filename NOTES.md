# Open work on «هاتريك» — online play

Written 1 Jan 2027, after the online lobby, reconnect and points work. Everything below is about
**playing a real match**, not about looks.

## Fixed tonight (for the record)
- A guest's referee voided a match that had just been played out at full time.
- A host could not take its room back while its old socket still looked open on the relay.
- A guest that reconnected never re-sent its squad, so the host waited on "ready" forever.
- A message written before the relay seated the phone came back "join first" and was lost.
- A guest that reconnected mid-match fell behind the host and voided a live match.
- The pause menu's "leave without a reward" dropped the local match without telling the other phone.

## Done since (0.63)
- **Rematch in the same room.** The result screen's first button asks for another match; when both
  have asked, the relay hands out new settings and the host opens it. Each rematch is counted as
  its own match (the relay pays per round, never twice for one).
- **Leaving a started match loses it.** The relay waits 25 s for the player to come back, then
  counts the match with the seat that stayed as the winner (+25 / -15).
- **Ninety seconds of silence mid-match** before a match is voided, so a phone on a train gets
  ninety seconds instead of twenty.

## Done since (0.64)
- **The guest's input delay is measured, not fixed.** The guest times its own inputs against the
  host's acknowledgements and aims that many ticks ahead (4 to 24, from the smoothed round trip).
  A fast link plays closer to real time; a slow one gets the room it needs. `OnlineDelayTest`.
- **The pause menu only shows what works online**: sound, vibration and camera. The match speed
  and length come from the relay and the menu says so instead of offering dead switches.
- **The room code is the share button.** Tapping the code opens the phone's share sheet with a
  ready message, so a first match no longer depends on reading six characters aloud.
- **The lobby says the relay is waking up**, with a countdown, instead of sitting on
  "connecting…" for half a minute after the free service has been asleep.

## The relay sleeps (2 Jan 2027)
Render's free plan sleeps a service after ~15 minutes without a request. The first player of the
day then waits 30-60 s for it to wake, and with a 45 s handshake timeout and no retry that read as
"the online mode does not work". The client now waits 90 s and retries a first
connection three times (`OnlineColdStartTest` proves it). Keeping the relay awake from outside
needs a scheduled request every ten minutes: the GitHub token used for pushes has no `workflow`
scope, so the workflow file cannot be added from here — either the token gets that scope, or the
ping lives on a cron the account already owns (a Cloudflare Worker on a schedule would do).

## Still open
Nothing that blocks a match. Worth considering next: an in-match ping figure on the diagnostic
line, and a "leave" confirmation that says the match will be counted as a loss.

## Deliberate choices, not bugs
- Abilities are on online, and both seats open them after their own first goal.
- A friendly match never touches the career, coins or trophies; it only earns online points.
- One phone cannot play itself for points: the relay refuses a match whose two seats are the
  same device.
- Automated tests run against a local relay, never the deployed one, so the leaderboard stays
  clean. `test/OnlineScenariosTest` and `test/OnlineMatchTest` take `-Drelay=...`.
