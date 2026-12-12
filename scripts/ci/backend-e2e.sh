#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."

output="$PWD/build/ci/backend-e2e"
private="$output/private"
public="$output/public"
cloudflared_version='2026.12.0'
cloudflared_size='40420102'
cloudflared_sha256='55a73f40dfac9bee4a3bde83d8e8ff9364ba35816c4921adca949dc4fb9ba3ef'
tunnel_provider="${BACKEND_E2E_TUNNEL_PROVIDER:-cloudflare}"
localhost_run_fingerprint='SHA256:pG6qrBxubYfWa1Zadu/V0NUgjEDiBds/7e2xzte/QNM'

fail() {
  echo "Backend E2E: $*" >&2
  exit 1
}

process_alive() {
  local pid
  [[ -f "$private/$1.pid" ]] || return 1
  read -r pid < "$private/$1.pid" || return 1
  [[ "$pid" =~ ^[1-9][0-9]*$ && "$pid" -gt 1 ]] || return 1
  # The wrapper exists just before setsid creates its process group.
  kill -0 "$pid" 2>/dev/null || kill -0 -- "-$pid" 2>/dev/null
}

stop_processes() {
  local service pid attempt
  for service in tunnel server; do
    if process_alive "$service"; then
      read -r pid < "$private/$service.pid"
      kill -TERM -- "-$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
    fi
  done
  for attempt in {1..10}; do
    if ! process_alive tunnel && ! process_alive server; then
      break
    fi
    sleep 1
  done
  for service in tunnel server; do
    if process_alive "$service"; then
      read -r pid < "$private/$service.pid"
      kill -KILL -- "-$pid" 2>/dev/null || kill -KILL "$pid" 2>/dev/null || true
    fi
    rm -f "$private/$service.pid"
  done
  echo 'Backend E2E: server and tunnel stopped.'
}

check_environment() {
  [[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux ]] ||
    fail 'only supported on a disposable GitHub Actions Linux runner.'
  [[ "${VDVOEM_TEST_DATABASE:-}" == 1 &&
     "${JDBC_URL:-}" == jdbc:postgresql://127.0.0.1:5432/vdvoem_ci &&
     "${DB_USER:-}" == vdvoem_ci && -n "${DB_PASSWORD:-}" ]] ||
    fail 'requires the dedicated loopback vdvoem_ci PostgreSQL service.'
  [[ "${PORT:-}" == 18080 && "${STORAGE_DIR:-}" == "$private/storage" &&
     -z "${ADMIN_TOKEN:-}" ]] ||
    fail 'requires disposable storage, port 18080 and disabled admin access.'
  [[ "${BACKEND_E2E_LIFETIME_MINUTES:-}" =~ ^([1-9]|[1-8][0-9]|90)$ ]] ||
    fail 'lifetime_minutes must be an integer from 1 to 90.'
  [[ "${BACKEND_E2E_JOB_DEADLINE:-}" =~ ^[1-9][0-9]{9}$ ]] ||
    fail 'missing bounded job deadline.'
  local remaining
  remaining=$((BACKEND_E2E_JOB_DEADLINE - $(date +%s)))
  (( remaining > 0 && remaining <= 85 * 60 )) || fail 'job deadline has expired or exceeds 85 minutes.'
  case "$tunnel_provider" in
    cloudflare|localhost_run) ;;
    *) fail 'tunnel provider must be cloudflare or localhost_run.' ;;
  esac
}

verify_tunnel_registration() {
  [[ "$tunnel_provider" == localhost_run ]] || return 0
  python3 scripts/ci/localhost_run_endpoint.py "$private/tunnel.log" --expected-url "$1" > /dev/null ||
    fail 'localhost.run registration is unavailable, invalid or changed; stopping the endpoint.'
}

wait_for_health() {
  local url="$1" phase="$2" attempt http_status curl_status max_attempts=30
  # A newly provisioned tunnel may need time to become resolvable.
  if [[ "$phase" == public ]]; then max_attempts=60; fi
  for ((attempt = 1; attempt <= max_attempts; attempt++)); do
    process_alive server || fail 'server exited before readiness.'
    if [[ "$phase" == public ]]; then
      process_alive tunnel || fail 'tunnel exited before readiness.'
      verify_tunnel_registration "$url"
    fi
    # Each request and the number of attempts are bounded; bodies stay private.
    curl_status=0
    http_status="$(curl --disable --fail --silent --proto '=http,https' --retry 0 \
      --connect-timeout 2 --max-time 5 --write-out '%{http_code}' \
      --output "$private/health.json" "$url/health")" || curl_status=$?
    if [[ "$curl_status" -eq 0 ]]; then
      if python3 -c 'import json, sys; sys.exit(json.load(open(sys.argv[1]))["status"] != "ok")' \
        "$private/health.json" 2>/dev/null; then
        if [[ "$phase" == public ]]; then verify_tunnel_registration "$url"; fi
        echo "Backend E2E: $phase health ready."
        return
      fi
    fi
    # Only numeric transport/HTTP outcomes enter logs; bodies and curl's raw
    # errors remain private. Distinguish DNS/TLS, edge HTTP and invalid JSON.
    [[ "$http_status" =~ ^[0-9]{3}$ ]] || http_status=000
    if (( attempt == 1 || attempt % 5 == 0 )); then
      echo "Backend E2E: $phase health attempt $attempt: curl_exit=$curl_status http_status=$http_status."
    fi
    sleep 2
  done
  if [[ "$phase" == public ]]; then
    # Compare the runner resolver with DNS-over-HTTPS without changing the
    # readiness verdict. The returned body stays private, as on normal probes.
    curl_status=0
    http_status="$(curl --disable --fail --silent --proto '=https' --retry 0 \
      --doh-url https://dns.google/dns-query --connect-timeout 5 --max-time 15 \
      --write-out '%{http_code}' --output "$private/doh-health.json" "$url/health")" || curl_status=$?
    [[ "$http_status" =~ ^[0-9]{3}$ ]] || http_status=000
    echo "Backend E2E: public DNS-over-HTTPS diagnostic: curl_exit=$curl_status http_status=$http_status."
  fi
  fail "$phase health did not become ready within $max_attempts attempts."
}

start_endpoint() {
  check_environment
  mkdir -p "$private" "$public" "$STORAGE_DIR"
  [[ ! -e "$private/server.pid" && ! -e "$private/tunnel.pid" ]] ||
    fail 'session already exists; stop it before starting again.'
  # A successful start hands ownership to wait + the workflow's always() step.
  trap stop_processes EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM

  local binary="$private/cloudflared" local_url='http://127.0.0.1:18080'
  local remaining attempt endpoint_url='' expires_epoch
  case "$tunnel_provider" in
    cloudflare)
      curl --disable --fail --silent --show-error --location --proto '=https' \
        --proto-redir '=https' --retry 2 --retry-delay 2 --retry-max-time 120 \
        --connect-timeout 10 --max-time 60 --output "$binary" \
        "https://github.com/cloudflare/cloudflared/releases/download/$cloudflared_version/cloudflared-linux-amd64"
      [[ "$(stat -c %s "$binary")" == "$cloudflared_size" ]] || fail 'cloudflared size mismatch.'
      printf '%s  %s\n' "$cloudflared_sha256" "$binary" | sha256sum --check --status ||
        fail 'cloudflared SHA-256 mismatch.'
      chmod 700 "$binary"
      echo "Backend E2E: cloudflared $cloudflared_version verified."
      ;;
    localhost_run)
      # Trust only the ED25519 key pinned from localhost.run's HTTPS security docs.
      # Scanned keys, SSH diagnostics and source IPs remain in the private directory.
      timeout --signal=TERM --kill-after=5s 20s \
        ssh-keyscan -T 10 -t ed25519 localhost.run \
        > "$private/known_hosts" 2> "$private/ssh-keyscan.log" ||
        fail 'localhost.run SSH host key scan failed.'
      ssh-keygen -lf "$private/known_hosts" -E sha256 \
        > "$private/host-fingerprints" 2>> "$private/ssh-keyscan.log" ||
        fail 'localhost.run SSH host key could not be read.'
      local bits fingerprint key_description key_count=0
      while read -r bits fingerprint key_description; do
        [[ "$bits" == 256 && "$fingerprint" == "$localhost_run_fingerprint" ]] ||
          fail 'localhost.run SSH host key fingerprint mismatch.'
        ((key_count += 1))
      done < "$private/host-fingerprints"
      (( key_count > 0 )) || fail 'localhost.run SSH host key is missing.'
      echo 'Backend E2E: localhost.run ED25519 host key verified.'
      ;;
  esac

  remaining=$((BACKEND_E2E_JOB_DEADLINE - $(date +%s)))
  (( remaining > 0 )) || fail 'job deadline expired during tunnel preparation.'
  nohup setsid timeout --signal=TERM --kill-after=10s "${remaining}s" \
    server/build/install/vdvoem-server/bin/vdvoem-server \
    > "$private/server.log" 2>&1 < /dev/null &
  echo "$!" > "$private/server.pid"
  wait_for_health "$local_url" local

  remaining=$((BACKEND_E2E_JOB_DEADLINE - $(date +%s)))
  (( remaining > 0 )) || fail 'job deadline expired during server startup.'
  case "$tunnel_provider" in
    cloudflare)
      nohup setsid timeout --signal=TERM --kill-after=10s "${remaining}s" \
        "$binary" tunnel --no-autoupdate --protocol http2 --url "$local_url" \
        --metrics 127.0.0.1:18081 \
        > "$private/tunnel.log" 2>&1 < /dev/null &
      echo "$!" > "$private/tunnel.pid"
      ;;
    localhost_run)
      nohup setsid timeout --signal=TERM --kill-after=10s "${remaining}s" \
        ssh -F /dev/null -T -o BatchMode=yes -o IdentitiesOnly=yes \
        -o IdentityAgent=none -o IdentityFile=none -o StrictHostKeyChecking=yes \
        -o "UserKnownHostsFile=$private/known_hosts" -o GlobalKnownHostsFile=/dev/null \
        -o HostKeyAlgorithms=ssh-ed25519 -o ExitOnForwardFailure=yes \
        -o ConnectTimeout=10 -o ServerAliveInterval=15 -o ServerAliveCountMax=3 \
        -R 80:127.0.0.1:18080 nokey@localhost.run -- --output json \
        > "$private/tunnel.log" 2>&1 < /dev/null &
      echo "$!" > "$private/tunnel.pid"
      ;;
  esac
  for attempt in {1..45}; do
    process_alive server || fail 'server exited while starting the tunnel.'
    if ! process_alive tunnel; then
      local tunnel_pid tunnel_exit=0
      read -r tunnel_pid < "$private/tunnel.pid"
      wait "$tunnel_pid" || tunnel_exit=$?
      echo "Backend E2E: tunnel exit_code=$tunnel_exit."
      if [[ "$tunnel_provider" == cloudflare ]]; then
        python3 scripts/ci/classify-tunnel-failure.py "$private/tunnel.log"
      fi
      fail 'tunnel exited before reporting its URL.'
    fi
    case "$tunnel_provider" in
      cloudflare)
        endpoint_url="$(grep -Eo 'https://[a-z0-9]+(-[a-z0-9]+)*\.trycloudflare\.com' \
          "$private/tunnel.log" | head -n 1 || true)"
        ;;
      localhost_run)
        endpoint_url="$(python3 scripts/ci/localhost_run_endpoint.py "$private/tunnel.log")" ||
          fail 'localhost.run did not report a stable, allowed registration.'
        ;;
    esac
    [[ -z "$endpoint_url" ]] || break
    sleep 2
  done
  [[ -n "$endpoint_url" ]] || fail 'tunnel URL not found within 45 attempts.'
  printf '%s\n' "$endpoint_url" > "$private/endpoint-url"
  echo "Backend E2E: probing assigned $tunnel_provider tunnel: $endpoint_url"
  wait_for_health "$endpoint_url" public

  expires_epoch=$(( $(date +%s) + BACKEND_E2E_LIFETIME_MINUTES * 60 ))
  if (( expires_epoch > BACKEND_E2E_JOB_DEADLINE )); then
    expires_epoch="$BACKEND_E2E_JOB_DEADLINE"
  fi
  (( expires_epoch > $(date +%s) )) || fail 'no lifetime remains after readiness.'
  echo "$expires_epoch" > "$private/expires-epoch"
  # Explicit whitelist: credentials, identities and raw logs never enter artifacts.
  python3 - "$endpoint_url" "$expires_epoch" "$public/endpoint.json" "$tunnel_provider" <<'PY'
import json
import os
import sys
from datetime import datetime, timezone
from pathlib import Path

base_url, expires_epoch, destination, tunnel_provider = sys.argv[1:]
iso = lambda value: datetime.fromtimestamp(value, timezone.utc).isoformat().replace("+00:00", "Z")
endpoint = {
    "schemaVersion": 1,
    "baseUrl": base_url,
    "healthUrl": f"{base_url}/health",
    "readyAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
    "expiresAt": iso(int(expires_epoch)),
    "disposable": True,
    "tunnelProvider": tunnel_provider,
    "runId": os.environ["GITHUB_RUN_ID"],
    "runAttempt": os.environ["GITHUB_RUN_ATTEMPT"],
    "commit": os.environ["GITHUB_SHA"],
}
Path(destination).write_text(json.dumps(endpoint, indent=2) + "\n", encoding="utf-8")
with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
    summary.write(f"Disposable E2E backend: {base_url}\n\n")
    summary.write(f"Available until at most {endpoint['expiresAt']}; cancellation stops it earlier.\n\n")
    summary.write("Use test data only. Download the endpoint artifact from this run for Android/macOS.\n")
PY
  echo "Backend E2E: disposable endpoint ready: $endpoint_url"
  trap - EXIT INT TERM
}

wait_for_expiry() {
  check_environment
  trap stop_processes EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
  local expires_epoch now pause endpoint_url
  read -r expires_epoch < "$private/expires-epoch"
  [[ "$expires_epoch" =~ ^[1-9][0-9]{9}$ ]] || fail 'invalid endpoint deadline.'
  (( expires_epoch <= BACKEND_E2E_JOB_DEADLINE )) || fail 'endpoint exceeds job deadline.'
  if [[ "$tunnel_provider" == localhost_run ]]; then
    read -r endpoint_url < "$private/endpoint-url" || fail 'missing initial localhost.run endpoint.'
    verify_tunnel_registration "$endpoint_url"
  fi
  echo 'Backend E2E: waiting for the bounded endpoint lifetime; cancel the run to stop early.'
  while true; do
    now="$(date +%s)"
    (( now < expires_epoch )) || break
    process_alive server || fail 'server exited during endpoint lifetime.'
    process_alive tunnel || fail 'tunnel exited during endpoint lifetime.'
    if [[ "$tunnel_provider" == localhost_run ]]; then verify_tunnel_registration "$endpoint_url"; fi
    pause=$((expires_epoch - now))
    (( pause <= 15 )) || pause=15
    sleep "$pause"
  done
  echo 'Backend E2E: endpoint lifetime completed.'
}

case "${1:-}" in
  start) start_endpoint ;;
  wait) wait_for_expiry ;;
  stop) stop_processes ;;
  *) fail 'usage: backend-e2e.sh {start|wait|stop}' ;;
esac
