#!/usr/bin/env bash
# Build + unit tests, then the end-to-end run twice (frozen world hold, then the waiting room map).
#   e2e/run_all.sh WORKDIR VELOCITY_JAR LIMBOAPI_JAR FABRIC_RUNTIME FABRIC_API_JAR FABRIC_PROXY_JAR
set -euo pipefail
cd "$(dirname "$0")/.."
work=$1; velocity=$2; limboapi=$3; runtime=$4; fabric_api=$5; fabric_proxy=$6
mkdir -p "$work"
./gradlew --no-daemon -PvelocityJar="$velocity" build 2>&1 | tee "$work/build.log"
python3 -m unittest discover -s e2e -p 'test_*.py' 2>&1 | tee "$work/probe-tests.log"
common=(--velocity-jar "$velocity" --limboapi-jar "$limboapi" --plugin-jar build/libs/BrainageReconnect-1.0.0.jar
        --fabric-runtime "$runtime" --fabric-api-jar "$fabric_api" --fabric-proxy-jar "$fabric_proxy")
python3 e2e/run_e2e.py --work "$work/frozen" "${common[@]}" --burst 3 --abandon 2>&1 | tee "$work/e2e-frozen.log"
python3 e2e/run_e2e.py --work "$work/room" "${common[@]}" --burst 3 --abandon --waiting-room waiting-room/out 2>&1 | tee "$work/e2e-room.log"
