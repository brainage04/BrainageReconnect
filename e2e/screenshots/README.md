# Real-client screenshots of the hold

Every PNG is 1600x900 and was rendered by a real Minecraft 26.2 client (Fabric Loader 0.19.3, fabric-api 0.156.0+26.2, no other
mods, no resource or shader pack) connected to the local e2e stack (Velocity 4.2.0 + LimboAPI 1.1.27 + this plugin + a Fabric 26.2
game server behind FabricProxy-Lite). Nothing is edited or cropped: each file is a full-frame grab of the client window.

| File | What it shows |
|---|---|
| `countdown.png` | What the player sees on the game server before the stop: title "Restarting in 10 s", subtitle "You'll be brought back in about 45 s", and the gold chat line (the four console commands from the task, sent through the stack's console file). The game world is still live (this is the plain flat world, daytime). |
| `room-waiting.png` | Held in the waiting room, 29 % into a restart with a 01:37 estimate: title "Server is restarting...", subtitle "00:28 / ~01:37 · about 01:09 left", action bar "00:28 / ~01:37 \| about 01:09 left \| 29%" with the progress bar, blue boss bar "Server restarting: 00:28 / ~01:37 (29%)", and the three signs on the wall. |
| `room-overdue.png` | Same place after the estimate was exceeded (01:38 elapsed against a 96.4 s estimate): subtitle "01:38 · taking longer than usual", action bar "01:38 elapsed \| taking longer than usual, you will be sent back automatically", yellow full boss bar "Server restarting: 01:38, taking longer than usual". |
| `room-connecting.png` | The 2 s window after the backend answers: green title "Connecting...", subtitle "The server is back", action bar and green boss bar "The server is back, connecting you now". Frame 30 of a 0.3 s burst grab; the next frames are the client's "Reconfiguring..." and "Loading terrain..." screens. |
| `room-back.png` | Back in the game after the same restart (flat world, daytime, hearts and hotbar, a slime in the distance). Frame 44 of the burst grab of the second restart. |
| `room-overview.png` | Extra: the player turned around inside the waiting room (mouse look through xdotool) with the title, action bar and boss bar still on screen: the central yellow/black emblem on the dark stone floor, the copper railing, lanterns and the sky. 36 % of an 01:24 estimate. |
| `frozen-hold.png` | The hold without the waiting room (`use-limbo: false`, run without `--waiting-room`): the player is frozen on the last view of the game world (a stone brick wall with an oak plank door placed in front of him), 38 % into the default 60 s estimate, with the same title, subtitle, action bar and boss bar on top. |
| `frozen-overdue.png` | Same frozen view after the 60 s estimate: "01:10 · taking longer than usual", yellow boss bar. |

## How they were taken

Everything ran as one job per stack (Xvfb, the stack and the client in the same slot, nothing on any real display):

```
# room run (waiting room), $S = the session work dir, ports 25677/25688 so a parallel e2e run does not clash
bash $S/shots/work/job.sh room
# frozen run (no waiting room)
bash $S/shots/work/job.sh frozen
```

`job.sh` starts `Xvfb :317 -screen 0 1600x900x24`, then the stack in stack mode

```
python3 e2e/run_e2e.py --work $W/stack --control $W/ctl --clients 0 --proxy-port 25677 --game-port 25688 \
  --velocity-jar velocity.jar --limboapi-jar limboapi-1.1.27-SNAPSHOT.jar --plugin-jar build/libs/BrainageReconnect-1.0.0.jar \
  --fabric-runtime <Fabric 26.2 server runtime> --fabric-api-jar fabric-api-0.156.0+26.2.jar \
  --fabric-proxy-jar FabricProxy-Lite-2.12.0.jar [--waiting-room waiting-room/out]
```

and, once `ctl/ready` exists, the client (JVM argfile with the Fabric Loader/Minecraft 26.2 libraries from the Gradle cache and
Mesa llvmpipe software GL from the nix store):

```
env -u WAYLAND_DISPLAY XDG_SESSION_TYPE=x11 XDG_RUNTIME_DIR=/tmp/client-xdg DISPLAY=:317 \
  LIBGL_ALWAYS_SOFTWARE=1 LP_NUM_THREADS=6 ALSOFT_DRIVERS=null LD_LIBRARY_PATH=<libglvnd, mesa-26.1.8, glfw-minecraft, libx11 ...> \
  java @client.args --quickPlayMultiplayer 127.0.0.1:25677
# client.args: -Xmx3G -Dfabric.addMods=fabric-api-0.156.0+26.2.jar -cp <fabric-loader, mixin, asm, MC 26.2 libraries>
#   net.fabricmc.loader.impl.launch.knot.KnotClient --username Waiter --version 26.2 --gameDir <own dir> --assetIndex 26.2-32
#   --accessToken 0 --width 1600 --height 900
```

Game dir `options.txt`: GUI scale 3, fov normal, maxFps 20, render distance 4, no clouds, sound off, `pauseOnLostFocus:false`.
The proxy is `online-mode = false`; the game server is in `peaceful` with `time set day` and a resistance effect (slimes
otherwise killed the idle test player on the flat world).

Restarts and console lines went through the stack's control files (`restart` with 75/100/105 extra seconds so the estimate was
exceeded, `console` for the countdown commands). The screenshots are X11 grabs of the private Xvfb through Pillow's
`ImageGrab.grab(xdisplay=":317")` (the game's own F2 key also works but writes a "Saved screenshot" chat line into the frame
that is grabbed; `countdown.png` is an F2 screenshot taken more than 10 s after the previous one, so the older "Saved screenshot" lines had faded and its chat shows only the tellraw line).
The restart estimate is the plugin's own median of recorded restarts: 60 s default for the first, then 83.6 s, 96.4 s (room run),
and 60 s again in the separate frozen run (fresh history).
