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

## Still open — these are the ones that affect a real match

1. **The guest's input delay is fixed at eight ticks (133 ms).** The host plays with none. On a
   link with 100 ms round trip the guest feels its own moves late, and the two players are not
   playing quite the same game. An adaptive delay (from the measured round trip) would even it out.
   Deferred: it needs measurements from real networks.

2. **The pause menu shows controls that do nothing online.** Game speed is ignored (the session
   owns the clock) and the camera choice only affects the phone that changes it. Either hide them
   online or say so.

3. **No way to share the code.** The host reads six characters out loud. A share sheet or a
   copy button would remove the most common way a first match fails.

## Deliberate choices, not bugs
- Abilities are on online, and both seats open them after their own first goal.
- A friendly match never touches the career, coins or trophies; it only earns online points.
- One phone cannot play itself for points: the relay refuses a match whose two seats are the
  same device.
- Automated tests run against a local relay, never the deployed one, so the leaderboard stays
  clean. `test/OnlineScenariosTest` and `test/OnlineMatchTest` take `-Drelay=...`.
