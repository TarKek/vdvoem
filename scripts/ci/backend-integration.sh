#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
output="$PWD/build/ci/backend"
mkdir -p "$output" "${STORAGE_DIR:?STORAGE_DIR must point to disposable CI storage}"
case "${JDBC_URL:-}" in
  jdbc:postgresql://127.0.0.1:*|jdbc:postgresql://localhost:*) ;;
  *) echo 'CI backend requires a loopback PostgreSQL URL.' >&2; exit 1 ;;
esac
case "${DB_USER:-}" in
  *_ci) ;;
  *) echo 'CI backend requires a dedicated *_ci database user.' >&2; exit 1 ;;
esac
server/build/install/vdvoem-server/bin/vdvoem-server > "$output/server.txt" 2>&1 &
server_pid=$!
cleanup() {
  kill "$server_pid" 2>/dev/null || true
  wait "$server_pid" 2>/dev/null || true
}
trap cleanup EXIT
python3 scripts/ci/backend-contract.py --base-url "http://127.0.0.1:${PORT:-18080}" \
  --report "$output/contract.json"
