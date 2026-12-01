#!/usr/bin/env bash
# Launch RuneLite with Doom Utilities loaded, using a RuneLite profile.
#
#   ./launch.sh                 uses $RUNELITE_PROFILE, or RuneLite's last profile if unset
#   ./launch.sh "Doom"          uses the profile named Doom
#
# Make it double-clickable once with:  chmod +x launch.sh
set -euo pipefail
cd "$(dirname "$0")"

PROFILE="${1:-${RUNELITE_PROFILE:-}}"

if [ ! -f gradle.properties ] && [ -z "${JAVA_HOME:-}" ]; then
  echo "No gradle.properties and no JAVA_HOME. Copy gradle.properties.example to"
  echo "gradle.properties and point it at a JDK 11-17 (see README)."
  exit 1
fi

if [ -n "$PROFILE" ]; then
  echo "Launching RuneLite with profile: $PROFILE"
  exec ./gradlew runClient --args="--profile='$PROFILE'"
else
  echo "Launching RuneLite with its last used profile"
  exec ./gradlew runClient
fi
