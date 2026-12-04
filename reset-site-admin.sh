#!/usr/bin/env bash
set -Eeuo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")"
if [[ ! -f .env ]]; then
  echo "Missing .env. Copy .env.example to .env and set SITE_ADMIN_USER and SITE_ADMIN_PASSWORD first." >&2
  exit 1
fi
set -a
# shellcheck disable=SC1091
source .env
set +a
if [[ -z "${SITE_ADMIN_PASSWORD:-}" ]]; then
  echo "Set SITE_ADMIN_PASSWORD in .env before resetting the site-admin login." >&2
  exit 1
fi
mvn -B -DskipTests package
exec java -jar target/inventory-app.jar --reset-site-admin
