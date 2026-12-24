# Reconnecting

## When players are held

A player is held when the server they are on disconnects them and the whole reason matches `trigger-message`. The default matches:

- the default stop messages of Paper and vanilla servers, and Paper's `/restart`
- a lost connection, for example when the server crashes

Every second the proxy pings that server (`check-interval`). Once it answers, the player waits another 2 seconds (`join-delay`) and is sent back. Servers that are down at the same time are independent of each other.

Crashes need `failover-on-unexpected-server-disconnect = true` in `velocity.toml`, which is its default. A server that hangs without closing its connections is not covered: Velocity disconnects those players itself when `read-timeout` runs out.

A player who joins while the server is already down is not held and gets Velocity's own message. When the proxy itself stops, everybody is disconnected.

## The estimate

The estimate is the median of the last 7 (`eta.history-size`) restarts of that server, each measured from its first held player to the first answered ping. Until one is recorded it is `eta.default-estimate-seconds`. It is fixed when the wait starts, so all players of a server see the same clock.

Waits shorter than 5 seconds or longer than 30 minutes are not recorded, and neither is one that every held player left.

`plugins/restartlounge/restarts.json` keeps the last 50 restarts of each server and cause:

```json
{"samples": [{"server": "survival", "cause": "unknown", "durationMs": 44000, "at": "2026-10-17T07:28:32Z"}]}
```

## Restart hints

This is optional. A restart script can tell the plugin why it stops a server, so that a slow update and a quick restart get separate estimates. Just before the stop, write `plugins/restartlounge/next-restart.<server>.json`, with the server's name from `velocity.toml`:

```json
{"cause": "update", "floorMs": 200000, "at": "2026-11-20T13:44:00Z"}
```

- **cause**: 1 to 32 lower-case letters, digits, `_` or `-`
- **floorMs** (optional): the estimate in milliseconds until a restart with this cause has been recorded
- **at**: the current time in UTC. A hint older than 5 minutes (`eta.hint-max-age-seconds`) is ignored

The plugin deletes the file when it reads it, at the start of the wait. A hint it cannot use is reported in the proxy log.

## The lounge

Held players see each other in Tab, and what they type goes only to each other. Commands are not available while waiting.

With `use-limbo: true` they stand in the world set under `world`. Players with a Minecraft 26.2 or 26.3 client also see each other there. Other versions still get Tab and chat, and the sounds up to 26.3.

- `world.load-world: true` loads a schematic. Players can walk, and anyone who falls below its lowest layer is put back at the spawn.
- `world.load-world: false` is an empty world in which players float in place.
- `world.spread-players: true` places players next to each other around the spawn instead of all on it, for a room with enough flat ground.
