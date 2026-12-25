# End-to-end tests

Everything runs on 127.0.0.1. The jars and server folders are arguments. The scripts start their own servers and stop them again. Do not install the jars that they build from `lounge-client/`, `lounge-proxy/` or `ping-proxy/` on a real proxy or client.

`probe_client.py` is a small 26.3 client without graphics that logs each title, bar, sound, chat line and state change it receives. `protocol-777.json` is its packet table, from the 26.3 server's reports, and `protocol-776.json` the same for 26.2.

## Two servers behind one proxy

`run_network.py` runs a Paper server called `survival` and a Fabric server called `lobby`, with a probe on each. It checks that:

- both keep their own clock, estimate and history while they are down at the same time
- a killed server holds its players like a stopped one
- a restart hint only counts for its own server
- a player who joins a server that is already down is not held

`--empty-room` runs it in an empty waiting world instead of the frozen view.

## Repeated restarts

`run_all.sh` builds the plugin and runs the unit tests, then runs `run_e2e.py` with the frozen view and with the waiting room: three restarts with two probes, a wait that everybody leaves, and three logins at the same moment. It needs about 3 GiB of memory:

```bash
e2e/run_all.sh WORKDIR velocity.jar limboapi.jar FABRIC_RUNTIME fabric-api.jar FabricProxy-Lite.jar
python3 e2e/report.py WORKDIR/room/out --brief   # a readable timeline per client
```

`FABRIC_RUNTIME` is a folder with `fabric-server-launch.jar`, `libraries/` and `versions/` of a Fabric 26.3 server. The test that compares the waiting room with its generator is skipped without the NBT writer that the generator needs (see [its README](../waiting-room/README.md#regenerate)).

## Two real clients in the waiting room

`run_lounge.py` starts two Minecraft clients (26.3, or 26.2 with `--minecraft-version`) on private Xvfb displays. It checks Tab, player entities and skins, chat, movement, the room's walls, the return after a fall, the two sounds, that nothing covers the line above the hotbar, and that a player who leaves disappears for the other one. `python3 e2e/run_lounge.py --help` lists its arguments. It needs about 8 GiB of memory.

`lounge-profiles.json` holds two public signed Mojang skin profiles for the offline test players. With `--gallery` they get none, and the run takes the five pictures of `docs/gallery` instead of the checks.

## Ping while waiting

`run_ping.py` holds two probes for 210 seconds and measures the ping that the client's debug chart shows. `report_ping.py WORKDIR --require-debug-pongs` fails when an answer is missing or slow.
