# RestartLounge icon

A clock with a soul lantern in front of it: the time left, and the lanterns of the ready-made waiting room.

`icon.png` is 1024x1024. It is drawn on a 32x32 grid and enlarged without smoothing. The clock is Minecraft's `item/clock_00` texture doubled in size, and the lantern is `item/soul_lantern` at its own size.

Mojang owns those textures. Their files are not in this repo, so the script reads them from a Minecraft 26.3 client JAR:

```sh
python3 docs/icon/provenance/render.py <path to the client JAR>
```
