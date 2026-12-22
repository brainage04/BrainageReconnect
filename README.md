# BrainageReconnect

BrainageReconnect is a Velocity plugin that holds players on the proxy while the game server restarts, shows them how long it will take (elapsed / estimated, time left, percent, a progress bar) and sends them back when the server answers.

It only holds players who were already connected when the backend went away, as LimboReconnect did. The estimate is the median of the last N recorded restart durations, N being `eta.history-size` (7 by default), measured from the moment the first player is held to the first successful ping of the backend.

## Features

- ETA while held - title and subtitle (`00:23 / ~00:45 - about 00:22 left`), an action bar with a 10 cell bar and the percentage, and a boss bar that fills with the percentage.
- Shared restart lounge - all held players join the same Limbo and see the held roster in Tab. In the waiting-room mode, Minecraft 26.2 clients also see each other's player entities with their original signed skin profiles.
- Safe walking - the waiting-room schematic has invisible barrier walls following the notched platform edge, six blocks above the floor.
- Two sounds per completed hold - the waiting sound plays once on entry, and the connecting sound once when the connecting title first appears.
- Debug-chart ping while held - normal play PingRequests receive an immediate matching PongResponse, independently of backend reachability.

Details: [docs/RECONNECTING.md](docs/RECONNECTING.md).

## Getting started

- Java 25 or newer.
- Velocity 4.2.0 and [LimboAPI](https://github.com/Elytrium/LimboAPI) 1.1.27-SNAPSHOT (bfef579) on the proxy.
- For a Fabric backend, FabricProxy-Lite; the local e2e stack uses 2.12.0.
- Install BrainageReconnect and LimboAPI in the Velocity proxy's `plugins/` directory, not in the backend's `mods/` directory. Remove the old LimboReconnect plugin so two plugins do not both hold players.
- For a new waiting-room installation, copy [deploy/config.yml](deploy/config.yml) to `plugins/brainagereconnect/config.yml` and [waiting-room/out/waiting_room.schem](waiting-room/out/waiting_room.schem) to `plugins/brainagereconnect/waiting_room.schem` before the first start.
- Needs a proxy restart (Velocity does not load new plugins at runtime), which disconnects everyone on the proxy for about 15 s: do it when nobody is online.

Backend forwarding:

- Register the backend as `servers.game` in `velocity.toml`, and include `"game"` in `servers.try`. Keep authentication enabled on a public proxy (`online-mode = true`).
- Set `player-info-forwarding-mode = "MODERN"` and `forwarding-secret-file = "forwarding.secret"` in `velocity.toml`.
- On the backend, set `online-mode=false` in `server.properties` and allow connections only from the proxy. Use loopback when both run on the same host, or a private address and firewall rules between hosts.
- On a Fabric backend, install FabricProxy-Lite and set `secret` in `config/FabricProxy-Lite.toml` to the contents of Velocity's `forwarding.secret`, with `hackOnlineMode = true`.
- BrainageReconnect itself runs only on the proxy, and the backend needs no extra mod for it.

## Commands

- `/brainagereconnect` - show the available commands.
- `/brainagereconnect status` - show the restart estimate and the recorded restart durations.
- `/brainagereconnect reload` - reload config.

## Configuration

The plugin writes `plugins/brainagereconnect/config.yml` on first start; [deploy/config.yml](deploy/config.yml) enables the waiting room instead of the default frozen-world hold.

All texts are MiniMessage templates in `config.yml` with the placeholders `{elapsed} {estimate} {left} {percent} {bar}` (`{bar_filled}` and `{bar_empty}` are the halves of the bar, to colour them).

To keep the old frozen-world hold instead of the room set `use-limbo: false` and `world.load-world: false` (then the schem file is not needed). Set `sounds.waiting.volume: 0.0` to silence the waiting sound.

## Compatibility

It is a fork of [Elytrium/LimboReconnect](https://github.com/Elytrium/LimboReconnect) 1.1.7 and needs [LimboAPI](https://github.com/Elytrium/LimboAPI) on the proxy. Tested against Velocity 4.2.0 and LimboAPI 1.1.27-SNAPSHOT (bfef579).

- Other protocol versions than 26.2 keep the held roster and local chat without entity packets. Frozen-world mode keeps frozen movement and has tab/chat only.
- Joining while the game server is down still gives Velocity's own "Unable to connect" message.
- Proxy-side restarts or a crash of the proxy cannot show anything: nobody is connected then.

## Documentation

- [docs/RECONNECTING.md](docs/RECONNECTING.md) - the hold, the estimate, the lounge and the sounds.
- [docs/UPGRADING.md](docs/UPGRADING.md) - replacing the plugin, and going back.
- [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) - layout and build.
- [deploy/config.yml](deploy/config.yml) - the proxy's configuration.
- [waiting-room/README.md](waiting-room/README.md) - the waiting room map.
- [e2e/README.md](e2e/README.md) - local end-to-end stack.
- [e2e/screenshots/README.md](e2e/screenshots/README.md) - real-client screenshots.

GPL-3.0-or-later, as the original (see `LICENSE`). The original code is (C) 2022 - 2025 Elytrium; changes (C) 2026 brainage04.
