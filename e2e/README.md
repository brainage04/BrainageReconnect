# End-to-end test

`run_e2e.py` starts, on 127.0.0.1 only, Velocity 4.2.0, LimboAPI 1.1.27-SNAPSHOT, this plugin,
and a Fabric 26.2 server with FabricProxy-Lite behind it, connects headless probe clients (`probe_client.py`, protocol 776, offline
login to the proxy, logs every title, subtitle, action bar, boss bar and state change as JSON lines), stops and starts the
game server several times while they stay connected, then logs a burst of simultaneous clients in. `run_all.sh` does the Gradle
build and tests, then the run twice: once with the frozen-world hold (`use-limbo: false`), once with the waiting room map.
It starts three JVMs that need about 3 GiB:

```bash
e2e/run_all.sh WORKDIR velocity.jar limboapi-1.1.27-SNAPSHOT.jar FABRIC_RUNTIME fabric-api.jar FabricProxy-Lite-2.12.0.jar
python3 e2e/report.py WORKDIR/room/out --brief      # readable timeline per client
python3 -m unittest discover -s e2e -p 'test_*.py'  # unit tests; test_waiting_room needs BRAINAGE_MAPS_TOOLS, see waiting-room/README.md
```

Restart 1 uses the plugin default estimate (60 s), restart 2 the median of what restart 1 recorded, restart 3 keeps the
backend down 45 s extra so the estimate is exceeded ("taking longer than usual"). Every restart keeps the backend down 20 s
extra so the hold lasts about as long as a real restart (a warm local Fabric server needs 6-8 s to start).
After the restarts, `--abandon` makes every client quit during an outage, idles 30 s, brings the backend back, and checks that nothing was
recorded for the abandoned outage and that the next restart is measured from its own start (17-18 s, not 30+ s).
`--control DIR --clients 0` is the stack mode used by the real-client screenshots (see `screenshots/`).
`results/` has the output of the run this repository was validated with (verdict, timelines, proxy logs, config used).

## Two real clients in the shared lounge

`run_lounge.py` compiles test-only observers and launches two actual Fabric Minecraft 26.2 clients on separate private
Xvfb displays. Supply a working Fabric vanilla client JVM argfile (classpath, assets and normal launch arguments), the
native library search path and Mesa DRI path from that client's headless launcher:

```bash
python3 e2e/run_lounge.py \
  --work /absolute/scratch/lounge-run \
  --renders /absolute/scratch/lounge-renders \
  --client-args /path/to/vanilla-client.args --native-libraries "$LD_LIBRARY_PATH" --dri-path "$LIBGL_DRIVERS_PATH" \
  --minecraft-jar /path/to/clean-vanilla-26.2-merged.jar \
  --velocity-jar /path/to/velocity.jar --limboapi-jar /path/to/limboapi-1.1.27-SNAPSHOT.jar \
  --plugin-jar "$PWD/build/libs/BrainageReconnect-1.0.0.jar" \
  --fabric-runtime /path/to/fabric-server-runtime --fabric-api-jar /path/to/fabric-api.jar \
  --fabric-proxy-jar /path/to/FabricProxy-Lite-2.12.0.jar --waiting-room "$PWD/waiting-room/out"
```

Run with an unbounded outer command timeout and a captured log, not on a display in use. All Minecraft processes
have capped heaps: 2.5 GiB each client, 1.5 GiB backend, 512 MiB proxy. The driver
cleans up its own subprocesses. It uses only loopback ports 25737/25738 and Xvfb displays :437/:438 by default.

Acceptance asserts both clients simultaneously have each other in their **decoded listed tab collection and actual
client-world player collection**, signed skin profiles load, literal local chat works both ways, position/body/head
rotation reaches the peer, walking/jumping at all four edges and all four notched corners stays on the platform,
forced fall recovery works, each completed hold receives **exactly two sound packets** despite title animation, and both
return to the real backend. A second outage checks entity/tab cleanup when one client quits and the survivor returns.
Full-frame PNGs are captured through Minecraft's native framebuffer screenshot API and written directly under `--renders`;
decoded evidence, process logs and `verdict.json` stay under `--work`. No Pillow or ffmpeg X11 capture support is required.

`lounge-profiles.json` contains public signed Mojang Notch/jeb_ texture profiles, fetched from the session server
on 2026-10-17. The scratch-only `lounge-proxy/LoungeProfiles.java` gives offline test identities those profiles so skin
delivery is exercised without real account tokens. Neither the profile fixture plugin nor the client observer is
part of the production jar, and neither may be installed live.

The protocol-probe restart harness also checks exactly two sound packets in every completed restart, in both room and
frozen modes. An abandoned hold has only the entry sound because no backend-return phase occurs.

## r37 validation (2026-10-17)

- Gradle `build` passed, including 30 Java tests. Python discovery passed all 7 probe/parser and barrier regressions.
- The regenerated schematic passed LimboAPI palette mapping and block/sign checks for 26.2 and 26.3.
- Two actual Fabric 26.2 clients passed the complete `run_lounge.py` acceptance above, including the second outage.
  Each received exactly one entry sound and one connecting sound during the first completed hold.
- Two protocol probes also completed a separate frozen-world restart and passed the exactly-two-sounds assertion.
- Four 1600x900 captures were reviewed: each held one shows the other player's skinned avatar and both held tab entries.

## r38 ping diagnostics

The normal client-initiated play PingRequest/PongResponse is a different packet pair from the server-initiated
keepalive. Velocity registers its eight-byte `StatusPingPacket` codec in STATUS, not PLAY, and Limbo's overlay otherwise
drops these unknown PLAY requests. `PlayPing` registers the verified PLAY IDs and `ReconnectHandler.onGeneric` echoes the
same packet immediately with a flush on the player's event loop. No backend request, timer, payload copy or wait is involved.
Mappings cover 1.20.2 through 26.2, using the
[minecraft-data protocol tables](https://github.com/PrismarineJS/minecraft-data/tree/master/data/pc) and the existing
`protocol-776.json` fixture. Later versions are not assigned speculative packet IDs.

`run_ping.py` reuses the real Velocity/Limbo/Fabric stack, holds two protocol clients through a 210-second outage and
adds a test-only decoded keepalive observer. `--blackhole-down` accepts backend TCP status connections without answering
them, exercising the full configured 500 ms timeout rather than an immediate connection-refused failure:

```bash
python3 e2e/run_ping.py \
  --work WORKDIR --seconds 210 --blackhole-down \
  --velocity-jar velocity.jar --limboapi-jar limboapi-1.1.27-SNAPSHOT.jar \
  --plugin-jar build/libs/BrainageReconnect-1.0.0.jar \
  --fabric-runtime FABRIC_RUNTIME --fabric-api-jar fabric-api.jar \
  --fabric-proxy-jar FabricProxy-Lite-2.12.0.jar --waiting-room waiting-room/out
python3 e2e/report_ping.py WORKDIR --require-debug-pongs
```

Use an unbounded outer timeout and capture the driver output in a log, as for the real-client harness above.
`run_lounge.py --measure-ping --hold-seconds 210` adds the same observer and normal debug ping requests to the full
two-real-client acceptance. Its client mixins timestamp keepalive receipt/reply and record real decoded PongResponses.
Run `report_ping.py` on its `--work` directory too. Both clients and the proxy must run on the same host for the correlated
monotonic timestamps. The report separates server-to-client transit, client reply delay, complete keepalive RTT, debug
ping RTT and event-loop scheduling delay. It rejects missing observations and missing debug pongs. A delayed keepalive
is still caught, because the report checks the maximum as well as the median.

The 15-second keepalive period is LimboAPI's half of Velocity's 30000 ms read timeout. Backend checks use the separate
`check-interval: 1000` and `ping-timeout: 500` settings. `RegisteredServer.ping` already returns a future without blocking,
and Limbo sends keepalives with Velocity's immediate `writeAndFlush`, not a delayed lounge broadcast.

On base 3ccffd7, two real clients sent 463 held debug ping requests and received **zero** pongs, while all 33 held
keepalive RTTs stayed below 3.105 ms. A separate 210-second silent-backend run accepted 280 status connections and all
30 keepalive RTTs stayed below 0.857 ms. Neither test reproduced a player-reported periodic half-second spike.
The dropped debug pongs are a confirmed separate bug; these local tests do not establish the cause of that observation.
The host also ran other large jobs, so these are diagnostic packet measurements, not quiet-host benchmarks.

### r38 validation (2026-10-18)

- Gradle `build` passed with Velocity 4.2.0 and all 30 Java tests passed.
  Final Python discovery passed all 12 parser, probe, barrier and RTT-report regressions.
- Fail-on-base: `report_ping.py --require-debug-pongs` exits 1 for both the 210-second silent-backend base run
  (0/3925 held pongs) and the two-real-client base run (0/463). The same assertions exit 0 for the fixed jar:
  3905/3905 silent-backend pongs and 466/466 real-client pongs.
- A fresh detached build of 3ccffd7 reproduced the measured base jar byte-for-byte:
  SHA-256 `100bdea9a1eede71b7437e5cad7041fe741ce72cc45b284580a28dae0a7cd03c`.
- Real-client keepalive median/max RTTs in milliseconds: base Alice 0.610/1.357, Bob 0.642/3.105;
  fixed Alice 0.569/2.665, Bob 0.532/3.377. Each run observed and echoed all 33 keepalives across the two outages.
  Fixed real-client debug pongs have median 0 ms and maximum 3 ms (the vanilla timer reports whole milliseconds).
- Silent-backend keepalive maxima: base 0.857 ms, fixed 1.044 ms, 30 samples each. Fixed debug pongs have per-client
  medians 0.167/0.169 ms and maximum 48.059 ms. There were no held RTT samples over 100 ms.
- The fixed jar passed the complete dual-real-client lounge acceptance: mutual listed tab/player entities, signed skins,
  literal chat, movement/body/head rotation, all eight barrier-edge walks and jumps, fall rescue, exactly two sounds,
  both backend returns and departed-peer cleanup. Existing lounge entities, movement, sounds, ETA and configuration were unchanged.
- These are offline loopback runs. Fixed jar SHA-256: `72503aee593de87672592539e9e46444722d723f13016032bfd2e27e77dc6ecf`.
