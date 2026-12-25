# Waiting room

The map RestartLounge holds players in while the game server restarts: a small floating deepslate lounge (deepslate tiles, a yellow/black hazard edge, waxed copper rails, soul lanterns). The player stands on the floor facing a low wall with two waxed signs and a static "progress track" inlaid in the floor in front of it. The wall is low, so the sky above it stays clear for the boss bar and the title the plugin draws. There is no door, portal or opening: the platform is fenced all round and floats in the sky.

Invisible barrier blocks stand above the entire copper-rail contour (including the notched corners), from
world y 112 through 117, except where posts and lanterns stand. The visible rails/solid posts close the lower
part of the wall. This stops walking and jumping off even when approaching a corner.

Signs, left to right (every line is 15 characters or fewer and 90 font pixels or fewer, the width the client cuts off at):

| Sign | Line 2 | Line 3 |
| --- | --- | --- |
| 1 | `You will be` | `brought back` |
| 2 | `Hang tight!` | |

Sign 1 ends with `automatically` on line 4. There are two blocks between the signs, so a second player who stands in front of the first one does not hide them.

Players look slightly up when they arrive, so the title and the time left stand above the signs. The first player, who stands two blocks behind `player-coords`, sees both signs between the time left and the hearts. `e2e/test_waiting_room.py` checks this for that spot, with the common window sizes and fields of view.

![Spawn view](out/preview-spawn.png)

## Files

| File | What |
| --- | --- |
| `out/waiting_room.schem` | the map: Sponge schematic v2 at the root (WorldEdit 1.13+ `.schem`), gzip NBT, the file LimboAPI loads |
| `out/waiting_room.json` | size, spawn and the coordinates for the config below |
| `out/preview-*.png` | textured previews, see below |
| `out/waiting_room.nbt` | vanilla structure template of the same blocks, only for the preview render (not committed) |
| `build_waiting_room.py` | the generator |
| `check_schem.py` | re-reads the `.schem` the way LimboAPI does and checks it against LimboAPI's mapping |
| `render_previews.sh` | draws the previews |

Size 32 x 21 x 22 blocks (4 chunks), 26 palette entries, 2 block entities (the signs).

## Regenerate

```shell
python3 waiting-room/build_waiting_room.py      # writes out/waiting_room.{schem,nbt,json}, then runs the check
waiting-room/render_previews.sh                 # writes out/preview-*.png
python3 waiting-room/check_schem.py             # the check alone, strict (needs the LimboAPI jar)
```

The generator imports `structure.py`, a separate NBT structure writer that is not in this repo, from the folder in `BRAINAGE_MAPS_TOOLS`. The check reads LimboAPI's mapping from the LimboAPI jar (`LIMBOAPI_JAR` or `--jar`). Without it the generator still writes the files and says the mapping check was skipped. `MCMETA_BLOCKS` can point at the mcmeta project's `blocks.json` to check block states too. `render_previews.sh` needs `RENDER`, the path of a script that draws an `.nbt` structure with deepslate in headless Chrome.

## Plugin config

Put the file at `plugins/restartlounge/waiting_room.schem` on the proxy (the plugin's data directory) and set, in `config.yml`:

```yaml
use-limbo: true
world:
  dimension: OVERWORLD
  load-world: true
  world-file-path: "waiting_room.schem"
  world-file-type: WORLDEDIT_SCHEM
  world-light-level: 15
  gamemode: ADVENTURE
  spread-players: true
  world-coords:
    x: 0
    y: 100
    z: 0
  player-coords:
    x: 16
    y: 111
    z: 9
    pitch: -11.0
    yaw: 180.0
```

`world-coords` is where the schematic's (0, 0, 0) corner goes; the schematic spans x 0..31, y 100..120, z 0..21. `player-coords` is on the floor (the floor blocks are at y 110), on the line between the two signs, 4 blocks in front of them, looking north (yaw 180) and slightly up (pitch -11). `waiting_room.json` holds the same numbers, derived from `world-coords` by the generator: if you change `world-coords`, add the offset to `player-coords` (or change `WORLD_COORDS` in the generator and regenerate).

## Previews

Drawn by `render_previews.sh` from `out/waiting_room.nbt` with `render_cli.mjs` (see its header). The renderer draws no sign text or entities; the sign boards are there, the text comes from the block entities.

| File | View option |
| --- | --- |
| `preview-spawn.png` | `--fov 70`, `spawn@16,12.62,9,180,-11`: the player's eye (spawn plus 1.62), the plugin's yaw and pitch, the game's default vertical field of view |
| `preview-spawn-wide.png` | the same eye at `--fov 100` |
| `preview-overview.png` | `overview:205,30,30,16,8,11`: orbit camera, yaw 205, pitch 30, 30 blocks from the middle of the platform |
| `preview-rear.png` | `rear:25,28,34,16,8,11`: from behind the wall |
| `preview-top.png` | `top:180,89,34,16,8,11`: straight down |
| `preview-under.png` | `under:150,-30,32,16,5,11`: from below, the keel |

## Block notes

- Palette keys are complete block-state strings (every property), e.g. `minecraft:pale_oak_wall_sign[facing=south,waterlogged=false]`, because LimboAPI's `createSimpleBlock(String)` replaces anything it cannot match with air. No leaves, water, fire, redstone or scaffolding; rail bars carry their connection properties explicitly.
- The signs are `pale_oak_wall_sign` with a `minecraft:sign` block entity: `front_text` (`messages` as four `{text, color}` compounds, `color: black`, `has_glowing_text: 0b`), an empty `back_text`, `is_waxed: 1b`. Text components as compounds work on 1.21.5+ clients (26.x included).
- The two bench rows are `deepslate_tile_stairs` with their tall half against the brick back and their low step open to the room, so a player sits facing the middle. A stair's `facing` is the side its tall half is on (`StairBlock.java:32-33`, `:92`), so the west row is `facing=west` and the east row `facing=east`. `check_schem.py` fails a schematic where any stair's tall half points at the room's middle.
- LimboAPI creates every palette block, air included, as a solid non-air block, so its heightmap is full height.
