# Development

## Layout

| Path | What |
|---|---|
| `src/main/java/.../eta` | `RestartEstimator`, `EtaView` (formatting), `OutageTracker`, `RestartHistory`: no Velocity types, unit tested |
| `src/main/java/...` | the plugin (`BrainageReconnect`, `Config`, `handler/ReconnectHandler`, `listener`, `commands`) |
| `src/test` | JUnit 5 tests of the eta package |
| [`waiting-room/`](../waiting-room/README.md) | the waiting area map (`waiting_room.schem`, generator, previews), see its README |
| [`e2e/`](../e2e/README.md) | local end-to-end stack, protocol probes and dual real-client lounge acceptance under Xvfb |
| `deploy/` | a `config.yml` that turns on the waiting room |

## Build

```bash
./gradlew --no-daemon -PvelocityJar=/path/to/velocity.jar build   # tests + build/libs/BrainageReconnect-1.0.0.jar
```

`velocity-proxy` 4.2.0 is not on any Maven repo, so the plugin compiles against the jar of the proxy it runs on
(tested with Velocity 4.2.0 build 30). `velocity-api` comes from the PaperMC repo.
