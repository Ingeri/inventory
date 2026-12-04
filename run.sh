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

# Load local database settings. .env wins over a stale PORT inherited from
# another shell process; use --port to choose a one-run override.
if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
fi
if [[ "${1-}" == "--port" ]]; then
  if [[ -z "${2-}" ]]; then echo "Usage: ./run.sh [--port PORT]" >&2; exit 2; fi
  PORT="$2"
fi

PORT="${PORT:-8081}"
export PORT
echo "Building inventory-app..."
mvn -B clean package -DskipTests
echo "Starting at http://localhost:${PORT}/inventory"
exec java -jar target/inventory-app.jar
