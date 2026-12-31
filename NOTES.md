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

## Still open — these are the ones that affect a real match

1. **No rematch.** Every match needs a new room code: the result screen sends both players back
   to the lobby, one of them opens a room and the other types the code again. A "rematch" that
   keeps the room (new seed from the relay, same seats) is the single biggest comfort win.

2. **The guest's input delay is fixed at eight ticks (133 ms).** The host plays with none. On a
   link with 100 ms round trip the guest feels its own moves late, and the two players are not
   playing quite the same game. An adaptive delay (from the measured round trip) would even it out.

3. **A quitter pays nothing.** Points are written only when both phones report the same score, so
   leaving before the whistle avoids the loss. Either the relay should count an abandoned match
   (it knows which seat went silent) or the client should send its own score when the opponent
   disappears.

4. **Only 20 s of silence is tolerated mid-match.** `PEER_SILENCE_MS` ends a match after twenty
   seconds without a word from the other phone. A player on a train will lose the match and the
   points rather than pause it.

5. **The pause menu shows controls that do nothing online.** Game speed is ignored (the session
   owns the clock) and the camera choice only affects the phone that changes it. Either hide them
   online or say so.

6. **No way to share the code.** The host reads six characters out loud. A share sheet or a
   copy button would remove the most common way a first match fails.

## Deliberate choices, not bugs
- Abilities are on online, and both seats open them after their own first goal.
- A friendly match never touches the career, coins or trophies; it only earns online points.
- One phone cannot play itself for points: the relay refuses a match whose two seats are the
  same device.
- Automated tests run against a local relay, never the deployed one, so the leaderboard stays
  clean. `test/OnlineScenariosTest` and `test/OnlineMatchTest` take `-Drelay=...`.
