#!/usr/bin/env bash
# Builds one jar per supported Minecraft version into ./dist (needs network access to maven.fabricmc.net
# and Mojang's servers, plus JDK 21 and JDK 25 available to Gradle toolchains).
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p dist
for mc in 1.21.11 26.2 26.4; do
  echo "=== building for Minecraft $mc ==="
  ./gradlew -Pmc="$mc" clean selfTest dist
done
ls -l dist
