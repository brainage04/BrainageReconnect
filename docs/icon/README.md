# RestartLounge icon

Minecraft's campfire in front of its clock, both as large as the canvas. The clock is moved up and the campfire down by one pixel.

| File | Size | sha256 |
|---|---|---|
| `icon.png` | 896x896 | `3185ee3cc0ca82c3917277f05eff25cb4655f25cf48b698a5f2f4136f87ade92` |

## How it was made

Pixel art on a 112x112 grid, enlarged 8x without smoothing. Mojang owns the two textures. Their files are not in this repo, so the script reads them from a Minecraft 26.3 client JAR:

| File | sha256 |
|---|---|
| The client JAR | `4508d006323f24fa02876310c192d739af56516eb259000ac50f0909a68c9a2d` |
| `item/clock_00.png` | `b79cde84fe80cd376f3848efe3f98b5c187ae0c5e78cb222fd21207e11447fd3` |
| `item/campfire.png` | `9283c0e731db15be1095278b75a5d68b08bb39cd22d86ed02ab425219622b986` |

## How to regenerate

```sh
python3 docs/icon/provenance/render.py <path to the client JAR>
```
