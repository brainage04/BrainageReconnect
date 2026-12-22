# Upgrading

Replacing the plugin needs a proxy restart, which disconnects everyone on the proxy for about 15 seconds. The game server is not touched.

1. Wait until the proxy has no players (`glist` in its console), then stop only the proxy.
2. Back up the BrainageReconnect JAR and `plugins/brainagereconnect/waiting_room.schem` outside `plugins/`. Leave LimboAPI, `config.yml`, `restarts.json`, the Velocity configuration and the game server unchanged.
3. Replace the JAR, and keep exactly one BrainageReconnect JAR in `plugins/`.
4. Replace `waiting_room.schem` with [waiting-room/out/waiting_room.schem](../waiting-room/out/waiting_room.schem) if the map changed.
5. Start the proxy. The log must show `Loaded plugin brainagereconnect` and `Done (`, with no plugin errors.
6. At the next game server restart with two players online, check their Tab entries, local chat, the automatic return and any sounds the configuration leaves on. With the waiting room and 26.2 clients, also check that they see each other move and that the edge walls hold.

To roll back, stop the proxy at a quiet time, restore the backed-up JAR and schematic, and start it again.

Never install the test-only JARs from `e2e/` on a real proxy or client.
