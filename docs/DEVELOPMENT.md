# Development

This page covers only what differs from [Building and GameTests](https://github.com/brainage04/MinecraftModConventions/blob/main/docs/GRADLE_RUN_TASKS.md).

## Build

Velocity's own classes are not on a Maven repository, so the build needs the proxy jar (4.2.0):

```bash
./gradlew --no-daemon -PvelocityJar=/path/to/velocity.jar build
```

## Tests

- `src/test`: unit tests of the estimate, history, hints, timing and reload
- [`e2e/`](../e2e/README.md): a real proxy with Paper and Fabric servers and test clients
