# Reconnecting

- Plugin id `brainagereconnect`, data directory `plugins/brainagereconnect/`, command `/brainagereconnect` (`reload`, `status`).
- **ETA while held.** Title and subtitle (`00:23 / ~00:45 - about 00:22 left`), an action bar with a 10 cell bar and the percentage,
  and a boss bar that fills with the percentage. Past the estimate the text changes to "taking longer than usual" (never a
  negative time left). When the backend answers, the screen says "The server is back, connecting you now".
- **The estimate** is the median of the last N (default 7) recorded restart durations, measured from the moment the first
  player is held to the first successful ping of the backend, stored in `plugins/brainagereconnect/restarts.json`. Without a
  record it is `eta.default-estimate-seconds` (60). Durations under 5 s (the backend never went away) or over 1800 s are not recorded.
  All players held in one outage share one clock and one estimate; the estimate is fixed when the outage starts. If every held
  player quits before the backend answers, the outage is abandoned ("Hold abandoned" in the proxy log): it is never recorded and
  the next restart starts a new clock (a ping already in flight is ignored).
- All texts are MiniMessage templates in `config.yml` with the placeholders `{elapsed} {estimate} {left} {percent} {bar}` (`{bar_filled}` and `{bar_empty}` are the halves of the bar, to colour them).
- `restarts.json` is plain JSON (`{"version":1,"samples":[{"durationMs":44000,"at":"..."}]}`), so another tool
  can read it, for example to show a countdown on the game server before a stop.
- **Shared restart lounge.** All held players join the same Limbo and see the held roster in Tab. In the waiting-room mode,
  Minecraft 26.2 clients also see each other's player entities with their original signed skin profiles. Position, body
  rotation and head rotation are relayed by the proxy at up to 20 updates/s. Plain chat is local to held players, prefixed
  `[Lounge]`; text is not interpreted as MiniMessage and is never sent to the backend.
- **Safe walking.** The regenerated waiting-room schematic has invisible barrier walls following the notched platform
  edge, six blocks above the floor. Room clients can walk and jump; anyone falling three blocks below their assigned spawn
  is teleported back. Existing copper rails, posts and lanterns remain visible.
- **Two sounds per completed hold.** The existing waiting sound plays once on entry, and the existing connecting sound
  once when the connecting title first appears. Title animation/ETA refreshes are silent. `sounds.waiting.volume` still applies.
- **Debug-chart ping while held.** Normal play PingRequests receive an immediate matching PongResponse on the player's
  event loop, independently of backend reachability, titles and Limbo's own keepalives. Wire mappings cover 1.20.2 through
  26.2; the final mapping is bounded rather than guessing packet IDs for later protocols.

LimboAPI's shared `VirtualWorld` is a shared chunk template, not a Bukkit-style simulation: it does not spawn peers or
broadcast movement/chat automatically. `Lounge` supplies those packets using `LimboSessionHandler`'s movement, rotation
and chat callbacks. This is not a second game server: no inventory, damage, block changes, equipment or combat is simulated.
Entity codecs/registry IDs are deliberately pinned to protocol 776 (26.2), tested against the exact live Velocity/LimboAPI
jars. Other protocol versions retain the held roster and local chat without speculative entity packets. Frozen-world mode
retains frozen movement and has tab/chat only, because old backend worlds/coordinates need not be the same for each player.
Departures and backend returns remove lounge entities and tab entries before control goes back to Velocity.
