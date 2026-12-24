# RestartLounge

RestartLounge is a server-side Velocity plugin for Minecraft 26.3 that keeps players online while a server restarts, shows how long it will take and sends them back when it is up.

## Features

- **Any backend**: Paper, Fabric or other servers behind one Velocity proxy (the plugin runs on the proxy only)
- **Stops and crashes**: players who were on the server are held in both cases (joining a server that is already down still gives Velocity's own message)
- **Time left**: title, action bar and boss bar with the elapsed time, estimate, time left and percentage ("taking longer than usual" once the estimate is over)
- **Estimate per server**: the median of that server's last 7 restarts, saved across proxy restarts
- **Frozen view or waiting room**: players stay where they were, unable to move (the default), or wait in a room loaded from a schematic
- **Shared lounge**: held players see each other in Tab and chat with each other, and in a waiting room they also see each other walk around (Minecraft 26.2 and 26.3 clients)
- **Ready-made room**: a small floating platform with invisible walls so nobody walks off, or use your own map
- **Sounds**: one when the wait starts and one when the server is back
- **Ping chart**: the F3 ping chart keeps working while players wait
- **Your own texts**: every title, bar and chat line, in MiniMessage

## Requirements

- Minecraft 26.3
- Java 25+
- [Velocity](https://papermc.io/software/velocity) 4.2.0+
- [LimboAPI](https://github.com/Elytrium/LimboAPI) 1.2.0+ ([download the latest release](https://github.com/Elytrium/LimboAPI/releases/latest))

## Commands

- `/restartlounge` - lists the commands
- `/restartlounge status` - shows each server's estimate and recorded restarts (`restartlounge.command.status`)
- `/restartlounge reload` - reloads the config (`restartlounge.command.reload`)

## Config

Put the RestartLounge and LimboAPI JARs in the proxy's `plugins/` folder and restart the proxy.

`plugins/restartlounge/config.yml` is created on the first start, with a comment on each setting. The ones you are most likely to change:

- **trigger-message**: which disconnect reasons count as a restart. If you changed your server's shutdown message, add it here
- **use-limbo**: `true` for a waiting room, `false` for the frozen view
- **world**: the waiting room's schematic, position and spawn
- **require-permission**: only hold players with `restartlounge.reconnect`
- **messages**: all texts, with the placeholders `{elapsed}`, `{estimate}`, `{left}`, `{percent}`, `{bar}`, `{bar_filled}` and `{bar_empty}`
- **sounds**: a volume of `0.0` turns one off

For the ready-made room, copy [deploy/config.yml](deploy/config.yml) and [waiting_room.schem](waiting-room/out/waiting_room.schem) to `plugins/restartlounge/`.

## Compatibility

Tested with Velocity 4.2.0 and LimboAPI 1.2.0. LimboAPI 1.2.0 does not start on Velocity 4.4.1, which needs LimboAPI's [development build](https://github.com/Elytrium/LimboAPI/releases/tag/dev-build).

Works with any server that already runs behind Velocity. To set one up, follow Velocity's guides for [player information forwarding](https://docs.papermc.io/velocity/player-information-forwarding) and [securing your servers](https://docs.papermc.io/velocity/security).

Players are only held after a crash with `failover-on-unexpected-server-disconnect = true` in `velocity.toml`, which is the default.

Remove [LimboReconnect](https://github.com/Elytrium/LimboReconnect) first, because both plugins would hold the same players.

## Credits

A fork of [LimboReconnect](https://github.com/Elytrium/LimboReconnect) 1.1.7 by Elytrium, under the same [GPL-3.0-or-later](LICENSE) licence.

## Documentation

- [Reconnecting](docs/RECONNECTING.md) - when players are held, the estimate, optional hints from a restart script and the lounge
- [Development](docs/DEVELOPMENT.md) - building and testing
- [Waiting room](waiting-room/README.md) - the ready-made room and its generator
