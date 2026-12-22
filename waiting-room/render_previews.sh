#!/usr/bin/env bash
# Textured previews of out/waiting_room.nbt (deepslate in headless Chrome, no Minecraft): writes out/preview-*.png.
#   waiting-room/render_previews.sh
# RENDER is the path of the render tool, a script that draws an .nbt structure with deepslate. The spawn view is the player's eye: the spawn of out/waiting_room.json,
# 1.62 blocks up, with the plugin's yaw and pitch.
#   preview-spawn.png       what the player sees: vertical fov 70 (the game's default), 1600x900
#   preview-spawn-wide.png  the same eye at fov 100, a wide or "quake pro" field of view
#   preview-overview.png    oblique view from the front (south-west) over the floor and the wall with its signs
#   preview-rear.png        oblique view from behind the wall (north-east)
#   preview-top.png         straight down
#   preview-under.png       from below: the keel
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
render=${RENDER:?set RENDER to the render tool}
nbt=$here/out/waiting_room.nbt
[ -f "$nbt" ] || python3 "$here/build_waiting_room.py"
cam=$(python3 - "$here/out/waiting_room.json" <<'EOF'
import json, sys
j = json.load(open(sys.argv[1]))
x, y, z = j["eye"]
print(f'spawn@{x},{y},{z},{j["spawn"]["yaw"]},{j["spawn"]["pitch"]}')
EOF
)
"$render" --fov 70 "$nbt" "$here/out/preview" "$cam" \
  "overview:205,30,30,16,8,11" "rear:25,28,34,16,8,11" "top:180,89,34,16,8,11" "under:150,-30,32,16,5,11"
"$render" --fov 100 "$nbt" "$here/out/preview" "${cam/spawn@/spawn-wide@}"
