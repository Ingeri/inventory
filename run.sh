#!/usr/bin/env bash
set -Eeuo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")"

if ! command -v java >/dev/null 2>&1; then
  echo "Java is required. Install Java 17 or newer, then try again." >&2
  exit 1
fi
if ! command -v mvn >/dev/null 2>&1; then
  echo "Maven is required. Install Maven 3.8+ (or use the project's Dockerfile)." >&2
  exit 1
fi

# Load local database settings. An explicit PORT passed on the command line
# takes priority, so another port can be used if 8080 is already occupied.
PORT_OVERRIDE="${PORT-}"
if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi
if [[ -n "$PORT_OVERRIDE" ]]; then export PORT="$PORT_OVERRIDE"; fi

PORT="${PORT:-8080}"
echo "Building inventory-app..."
mvn -B clean package -DskipTests
echo "Starting at http://localhost:${PORT}/inventory"
exec java -jar target/inventory-app.jar
