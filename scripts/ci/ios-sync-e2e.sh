#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."

# Separate from ios-simulator.sh: ordinary smoke selectors never opt into this test.
# Only a new disposable simulator is used. The backend and A-<marker> must already
# have been prepared by the real Android app; this runner never seeds API data.
work="$PWD/build/ci/ios-sync-e2e"
phase="${SYNC_E2E_PHASE:-full}"
if [[ "$phase" != full && "$phase" != online && "$phase" != offline ]]; then
  echo 'SYNC_E2E_PHASE must be full, online or offline.' >&2
  exit 2
fi
if [[ "$phase" == full ]]; then
  output="$work/evidence/${GITHUB_RUN_ID:-local}-${GITHUB_RUN_ATTEMPT:-1}-$$"
else
  output="$work/evidence/${GITHUB_RUN_ID:-local}-${GITHUB_RUN_ATTEMPT:-1}-${phase}"
fi
derived="$work/DerivedData"
mkdir -p "$output"
if [[ "$phase" == offline ]]; then
  private="${SYNC_E2E_PRIVATE:-}"
  [[ -n "$private" && -d "$private" ]] || { echo 'Offline phase requires the private online workspace.' >&2; exit 2; }
else
  if [[ "$phase" == online ]]; then
    private="$work/private-${GITHUB_RUN_ID:-local}-${GITHUB_RUN_ATTEMPT:-1}"
    mkdir -p "$private"
  else
    private="$(mktemp -d "$work/private.XXXXXX")"
  fi
fi
stage=input_validation
native_status=not_run
build_status=not_run
test_status=not_run
resources_status=not_run
package_status=not_run
boot_status=not_run
simulator=''
run_file=''
export SYNC_E2E_OUTPUT="$output" SYNC_E2E_PRIVATE="$private"
state_file="$private/handoff-state.json"
online_output=''
if [[ "$phase" == offline ]]; then
  [[ -f "$state_file" ]] || { echo 'Offline phase state is unavailable.' >&2; exit 2; }
  IFS=$'\t' read -r run_file private derived online_output simulator < <(python3 - "$state_file" "$work" "${GITHUB_RUN_ID:-local}" "${GITHUB_RUN_ATTEMPT:-1}" <<'PY'
import json, pathlib, re, sys
state = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
work, run_id, attempt = pathlib.Path(sys.argv[2]).resolve(), sys.argv[3], sys.argv[4]
simulator = state.get("simulator", "")
if not re.fullmatch(r"[A-Za-z0-9-]{1,80}", simulator):
    raise SystemExit("invalid_private_simulator_state")
expected_private = (work / f"private-{run_id}-{attempt}").resolve()
expected_derived = (work / "DerivedData").resolve()
expected_output = (work / "evidence" / f"{run_id}-{attempt}-online").resolve()
values = []
for key in ("xctestrun", "private", "derivedData", "onlineOutput"):
    value = state.get(key, "")
    if not isinstance(value, str) or not value:
        raise SystemExit("incomplete_private_resume_state")
    values.append(value)
if pathlib.Path(state["private"]).resolve() != expected_private:
    raise SystemExit("private_workspace_mismatch")
if pathlib.Path(state["derivedData"]).resolve() != expected_derived:
    raise SystemExit("derived_data_workspace_mismatch")
if pathlib.Path(state["onlineOutput"]).resolve() != expected_output:
    raise SystemExit("online_evidence_workspace_mismatch")
run_file = pathlib.Path(state["xctestrun"]).resolve()
if not run_file.is_relative_to(expected_derived / "Build" / "Products") or not run_file.is_file():
    raise SystemExit("private_xctestrun_mismatch")
print("\t".join(values + [simulator]))
PY
  )
  [[ -n "$run_file" && -n "$private" && -n "$derived" && -n "$online_output" && -n "$simulator" ]] || {
    echo 'Private offline resume state is invalid.' >&2; exit 2;
  }
  export SYNC_E2E_PRIVATE="$private"
  state_file="$private/handoff-state.json"
fi

verify_database_phase() {
  # This phase is intentionally outside XCTest. Android publishes these exact
  # fixtures through repositories: D-/R- shared, P- private, W-/G- surprises,
  # T- task tombstone. Missing positive fixtures are failures, never skips.
  python3 scripts/ci/run-bounded.py --seconds 60 -- python3 - "$simulator" <<'PY'
import json
import os
import pathlib
import re
import sqlite3
import subprocess
import sys
from contextlib import closing

output = pathlib.Path(os.environ["SYNC_E2E_OUTPUT"])
private = pathlib.Path(os.environ["SYNC_E2E_PRIVATE"])
marker = os.environ.get("SYNC_E2E_MARKER", "")
checks = {name: {"passed": False, "ids": []} for name in (
    "both_events_same_pair", "shared_diary_received", "shared_reminder_received",
    "private_reminder_absent", "surprise_wish_absent", "surprise_gift_absent", "task_tombstone_received")}
report = {"snapshot_collected": False, "snapshot_uploaded": False, "checks": checks, "passed": False}
snapshot = private / "vdvoem.db"
try:
    if not sys.argv[1] or not re.fullmatch(r"[A-Za-z0-9-]{1,48}", marker):
        raise ValueError("missing_fixture_parameters")
    container = subprocess.run(
        ["xcrun", "simctl", "get_app_container", sys.argv[1], "app.vdvoem", "data"],
        check=True, text=True, capture_output=True, timeout=20)
    source = pathlib.Path(container.stdout.strip()) / "Library/Application Support/vdvoem/databases/vdvoem.db"
    with closing(sqlite3.connect(source.as_uri() + "?mode=ro", uri=True, timeout=5)) as connection:
        tables = [row[0] for row in connection.execute("SELECT name FROM sqlite_master WHERE type='table'")]
        for table in tables:
            columns = connection.execute('PRAGMA table_info("' + table.replace('"', '""') + '")').fetchall()
            if re.search(r"token|secret|credential|vault|keychain|password", table + " " + " ".join(row[1] for row in columns), re.I):
                raise ValueError("unsafe_schema")
        with closing(sqlite3.connect(snapshot)) as destination:
            # SQLite's backup includes committed WAL data without copying the
            # surrounding Preferences, Keychain, identity or any secure vault.
            connection.backup(destination)
    report["snapshot_collected"] = True
    with closing(sqlite3.connect(snapshot)) as connection:
        events = connection.execute(
            "SELECT id, pairId, title, deletedAt FROM events WHERE title IN (?, ?)",
            ("A-" + marker, "B-" + marker)).fetchall()
        pair_id = events[0][1] if events else None
        event_ok = (len(events) == 2 and {row[2] for row in events} == {"A-" + marker, "B-" + marker}
                    and bool(pair_id) and all(row[1] == pair_id and row[3] is None for row in events)
                    and all(row[0] for row in events) and len({row[0] for row in events}) == 2)
        checks["both_events_same_pair"] = {"passed": event_ok, "ids": [row[0] for row in events]}
        def positive(name, table, field, prefix, extra):
            rows = connection.execute(
                f"SELECT id, pairId, deletedAt{', isPrivate' if table == 'diary_reminders' else ''} "
                f"FROM {table} WHERE {field} = ?", (prefix + marker,)).fetchall()
            checks[name] = {"passed": (len(rows) == 1 and bool(rows[0][0]) and bool(pair_id)
                and rows[0][1] == pair_id and extra(rows[0])), "ids": [row[0] for row in rows]}
        def absent(name, table, field, prefix):
            # Include tombstones too: even a deleted private/surprise row on the
            # peer is a leak. A missing table raises and fails the whole phase.
            ids = [row[0] for row in connection.execute(
                f"SELECT id FROM {table} WHERE {field} = ?", (prefix + marker,))]
            checks[name] = {"passed": not ids, "ids": ids}
        positive("shared_diary_received", "diary_entries", "title", "D-", lambda row: row[2] is None)
        positive("shared_reminder_received", "diary_reminders", "text", "R-", lambda row: row[2] is None and row[3] == 0)
        absent("private_reminder_absent", "diary_reminders", "text", "P-")
        absent("surprise_wish_absent", "wishes", "title", "W-")
        absent("surprise_gift_absent", "gifts", "title", "G-")
        positive("task_tombstone_received", "tasks", "title", "T-", lambda row: row[2] is not None)
    report["passed"] = all(check["passed"] for check in checks.values())
except Exception as error:
    # Do not emit DB contents, fixture text or arbitrary platform error details.
    report["passed"] = False
    report["error_type"] = type(error).__name__
    if isinstance(error, (ValueError, sqlite3.Error)):
        # These messages contain only our fixed assertion/schema names, not data.
        report["error"] = str(error)
finally:
    snapshot.unlink(missing_ok=True)
(output / "database-checks.json").write_text(json.dumps(report, indent=2) + "\n")
print("iOS database/privacy fixtures: " + ("passed" if report["passed"] else "failed_or_missing"))
raise SystemExit(0 if report["passed"] else 1)
PY
  local legacy_status=$?
  if [[ "$phase" == full ]]; then
    return "$legacy_status"
  fi
  local container_file="$private/$phase-container.txt"
  [[ "$phase" == online ]] && container_file="$private/online-container.txt"
  [[ "$phase" == offline ]] && container_file="$private/offline-container.txt"
  python3 scripts/ci/ios_sync_e2e_handoff.py collect --simulator "$simulator" \
    --marker "$SYNC_E2E_MARKER" --phase "$phase" \
    --report "$output/database-checks.json" --container-file "$container_file"
  local handoff_status=$?
  if [[ "$phase" == offline && "$legacy_status" -eq 0 && "$handoff_status" -eq 0 ]]; then
    python3 scripts/ci/ios_sync_e2e_handoff.py compare \
      --online-report "$online_output/database-checks.json" --offline-report "$output/database-checks.json" \
      --online-container "$private/online-container.txt" --offline-container "$private/offline-container.txt" \
      --output "$output/database-handoff.json"
    handoff_status=$?
  fi
  [[ "$legacy_status" -eq 0 && "$handoff_status" -eq 0 ]]
}

cleanup() {
  local status=$?
  trap - EXIT
  set +e
  if [[ -n "$simulator" && ( "$phase" != online || "$status" -ne 0 ) ]]; then
    python3 scripts/ci/run-bounded.py --seconds 20 -- xcrun simctl terminate "$simulator" app.vdvoem \
      > "$private/terminate.txt" 2>&1
  fi
  local result_bundle="$private/exchange.xcresult"
  local attachments_dir="$private/attachments"
  if [[ "$phase" == offline ]]; then
    result_bundle="$private/offline.xcresult"
    attachments_dir="$private/attachments-offline"
  fi
  if [[ -d "$result_bundle" ]]; then
    python3 scripts/ci/run-bounded.py --seconds 60 -- xcrun xcresulttool export attachments --path "$result_bundle" \
      --output-path "$attachments_dir" > "$private/attachments-export.txt" 2>&1
  fi
  local database_status=0
  if [[ "$phase" == full || "$phase" == online || "$phase" == offline ]]; then
    verify_database_phase
    database_status=$?
  fi
  python3 - "$status" "$stage" "$native_status" "$build_status" "$test_status" \
    "$resources_status" "$package_status" "$boot_status" <<'PY'
import json
import os
import pathlib
import platform
import re
import shutil
import sys

status, stage, native, build, test, resources, package, boot = sys.argv[1:]
output = pathlib.Path(os.environ["SYNC_E2E_OUTPUT"])
private = pathlib.Path(os.environ["SYNC_E2E_PRIVATE"])
marker = os.environ.get("SYNC_E2E_MARKER", "")
online_phase = os.environ.get("SYNC_E2E_PHASE") == "online"
offline_phase = os.environ.get("SYNC_E2E_PHASE") == "offline"
valid_marker = bool(re.fullmatch(r"[A-Za-z0-9-]{1,48}", marker))
required = (["both_events_visible_after_offline_cold_launch"] if os.environ.get("SYNC_E2E_PHASE") == "offline" else [
    "ios_joined_using_shared_ui",
    "android_event_received_before_local_create",
    "ios_event_created_using_shared_ui",
    "ios_manual_sync_finished_with_no_pending_changes",
    "ios_pair_connection_visible_after_process_relaunch",
    "both_events_visible_after_process_relaunch",
])
log = output / ("offline.txt" if os.environ.get("SYNC_E2E_PHASE") == "offline" else "exchange.txt")
observed = set(re.findall(r"SYNC_E2E_CHECK ([a-z_]+)", log.read_text(errors="replace"))) if log.exists() else set()
checks = {name: name in observed for name in required}

# Export only explicitly named calendar screenshots. Raw xcresult bundles include
# process environment and automatic failure attachments, so they stay private.
screenshots = []
attachment_root = private / ("attachments-offline" if offline_phase else "attachments")
manifest = attachment_root / "manifest.json"
allowed_screens = {
    "sync-e2e-01-android-event-received",
    "sync-e2e-02-after-exchange",
    "sync-e2e-03-after-process-relaunch",
    "sync-e2e-04-offline-cold-launch",
}
def copy_screens(node):
    if isinstance(node, list):
        for child in node:
            copy_screens(child)
    elif isinstance(node, dict):
        name = str(node.get("suggestedHumanReadableName", node.get("name", "")))
        screen = next((item for item in allowed_screens if item in name), None)
        filename = node.get("exportedFileName", "")
        if screen and filename:
            source = (attachment_root / filename).resolve()
            if source.is_relative_to(attachment_root.resolve()) and source.suffix.lower() in (".png", ".jpg", ".jpeg") and source.is_file():
                destination = output / (screen + source.suffix.lower())
                shutil.copyfile(source, destination)
                screenshots.append(destination.name)
        for child in node.values():
            if isinstance(child, (dict, list)):
                copy_screens(child)
if manifest.is_file():
    try:
        copy_screens(json.loads(manifest.read_text()))
    except (OSError, ValueError):
        pass

database_file = output / "database-checks.json"
database = json.loads(database_file.read_text()) if database_file.exists() else {"passed": False}
handoff_file = output / "database-handoff.json"
handoff = json.loads(handoff_file.read_text()) if handoff_file.exists() else {"passed": not offline_phase}
complete = (status == "0" and build == "passed" and test == "passed"
            and resources == "passed" and package == "passed" and boot == "passed"
            and all(checks.values()) and database["passed"] and handoff["passed"]
            and (offline_phase and len({pathlib.Path(name).stem for name in screenshots}) == 1 and native == "passed"
                 or not offline_phase and len({pathlib.Path(name).stem for name in screenshots}) == 3
                 and (online_phase or native == "passed")))
scope = {
    "scope": "real Android event received by iOS; iOS UI event, manual sync and online process relaunch",
    "result": ("passed_online_checkpoint" if complete and online_phase else
               "passed_ios_leg" if complete else "failed_or_incomplete"),
    "exit_code_before_evidence": int(status), "last_stage": stage,
    "architecture": platform.machine(), "expected_xcode": "26.0.1", "expected_runtime": "26.0",
    "marker": marker if valid_marker else None,
    "kotlin_native_tests": native, "xcode_build_and_link_before_simulator_boot": build,
    "compose_resources": resources, "simulator_app_package": package,
    "simulator_boot": boot, "ios_xctest": test,
    "checks": checks, "screenshots": sorted(set(screenshots)), "local_database": database,
    "database_handoff": handoff,
    "environment_delivery": "VdvoemUITests EnvironmentVariables in a PlistBuddy-edited xctestrun",
    "credentials": "obtained by app UI join; no token or vault artifacts",
    "android_setup": "external prerequisite: installed Android QA repositories and SyncController publish A/D/R/T with private P/W/G",
    "android_receives_b": "not_verified_by_this_job; Android peer must sync and assert B-marker",
    "full_android_ios_exchange": "not_claimed_by_ios_job",
    "privacy_fixture_source": "Android repository publish is an external prerequisite",
    "relaunch_offline": complete and offline_phase, "lww_and_network_timeout_acceptance": "not_run",
    "themes": ["light"], "large_text": "not_run", "ios_device": "not_run",
}
(output / "scope.json").write_text(json.dumps(scope, ensure_ascii=False, indent=2) + "\n")
print("iOS sync E2E evidence: " + scope["result"])
raise SystemExit(0 if complete else 1)
PY
  local evidence_status=$?
  if [[ -z "$run_file" && -f "$private/xctestrun-path.txt" ]]; then
    run_file="$(cat "$private/xctestrun-path.txt")"
  fi
  if [[ "$phase" == online && "$status" -eq 0 && "$evidence_status" -eq 0 && "$database_status" -eq 0 ]]; then
    if ! python3 scripts/ci/ios_sync_e2e_handoff.py markers --log "$output/exchange.txt" --output "$output/online-markers.json"; then
      status=1
    elif ! python3 scripts/ci/ios_sync_e2e_handoff.py online-ready \
      --report "$output/database-checks.json" --markers "$output/online-markers.json" --output "$output/online-ready.json" \
      --ios-run-id "${GITHUB_RUN_ID:-}" --ios-attempt "${GITHUB_RUN_ATTEMPT:-}" \
      --ios-commit "${GITHUB_SHA:-}" --marker "${SYNC_E2E_MARKER:-}" \
      --backend-run-id "${SYNC_E2E_BACKEND_RUN_ID:-}" --backend-attempt "${SYNC_E2E_BACKEND_ATTEMPT:-}" \
      --backend-url "${SYNC_E2E_BACKEND_URL:-}"; then
      status=1
    else
      # Keep all resume-only state (UDID, xctestrun and paths) on this runner.
      python3 - "$simulator" "$app" <<'PY'
import json, pathlib, subprocess, sys
udid, app = sys.argv[1:]
devices = json.loads(subprocess.check_output(["xcrun", "simctl", "list", "devices", "--json"], text=True))
matches = [device for group in devices["devices"].values() for device in group if device.get("udid") == udid]
if len(matches) != 1 or matches[0].get("state") != "Booted" or not pathlib.Path(app).is_dir():
    raise SystemExit("online_simulator_not_ready_for_handoff")
subprocess.run(["xcrun", "simctl", "get_app_container", udid, "app.vdvoem", "data"],
               check=True, capture_output=True, text=True, timeout=20)
PY
      python3 - "$state_file" "$simulator" "$run_file" "$private" "$derived" "$output" <<'PY'
import json, pathlib, sys
path, simulator, run_file, private, derived, output = sys.argv[1:]
tmp = pathlib.Path(path + ".tmp")
tmp.write_text(json.dumps({"simulator": simulator, "xctestrun": run_file,
                           "private": private, "derivedData": derived,
                           "onlineOutput": output}) + "\n", encoding="utf-8")
tmp.replace(path)
PY
      echo 'Online checkpoint ready; simulator and job-local state are retained for the offline phase.'
      trap - EXIT
      exit 0
    fi
  fi
  if [[ "$phase" != online || "$status" -ne 0 ]]; then
    case "$run_file" in
      "$derived"/Build/Products/VdvoemSyncE2E-*.xctestrun) rm -f "$run_file" ;;
    esac
  fi
  if [[ -n "$simulator" && "$phase" != online ]]; then
    python3 scripts/ci/run-bounded.py --seconds 20 -- xcrun simctl shutdown "$simulator" > "$private/shutdown.txt" 2>&1
    if [[ "$phase" != online ]]; then
      python3 scripts/ci/run-bounded.py --seconds 20 -- xcrun simctl delete "$simulator" > "$private/delete.txt" 2>&1
    fi
  fi
  # Only the exact directory created by this runner is removed. Raw result
  # bundles, failure screenshots and logs never outlive the evidence filtering.
  if [[ "$phase" != online ]]; then
    case "$private" in "$work"/private.*) rm -rf "$private" ;; esac
  fi
  if [[ "$status" -eq 0 && ( "$evidence_status" -ne 0 || "$database_status" -ne 0 ) ]]; then status=1; fi
  exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

python3 - <<'PY'
import os
import re
from urllib.parse import urlsplit

if os.environ.get("SYNC_E2E_INTEL_ONLY", "true") != "true":
    raise SystemExit("This E2E runner requires intel_only=true.")
url = os.environ.get("SYNC_E2E_BACKEND_URL", "")
try:
    parsed = urlsplit(url)
    valid_url = (parsed.scheme == "https" and parsed.hostname and not parsed.username and not parsed.password
                 and not parsed.query and not parsed.fragment and parsed.path in ("", "/")
                 and not re.search(r"\s", url) and parsed.port is None
                 and re.fullmatch(r"https://(?:[a-z0-9]+(?:-[a-z0-9]+)*\.trycloudflare\.com|[a-z0-9]+\.app\.lhr\.life)", url))
except ValueError:
    valid_url = False
if not valid_url:
    raise SystemExit("Supply the same disposable Cloudflare or localhost.run root HTTPS URL as the Android peer, without credentials or port.")
if re.search(r"185[.-]213[.-]240[.-]43", parsed.hostname, re.I):
    raise SystemExit("Production backends are forbidden.")
if os.environ.get("SYNC_E2E_PHASE") == "online":
    if not re.fullmatch(r"[1-9][0-9]*", os.environ.get("SYNC_E2E_BACKEND_RUN_ID", "")):
        raise SystemExit("Supply the exact disposable backend workflow run ID for handoff.")
    if not re.fullmatch(r"[1-9][0-9]*", os.environ.get("SYNC_E2E_BACKEND_ATTEMPT", "")):
        raise SystemExit("Supply the exact disposable backend workflow attempt for handoff.")
if os.environ.get("SYNC_E2E_PHASE") != "offline" and not re.fullmatch(r"[A-Z0-9]{8}", os.environ.get("SYNC_E2E_INVITE_CODE", "")):
    raise SystemExit("Supply the synthetic 8-character invite produced by Android.")
if not re.fullmatch(r"[A-Za-z0-9-]{1,48}", os.environ.get("SYNC_E2E_MARKER", "")):
    raise SystemExit("Supply the Android peer's unique 1-to-48-character marker [A-Za-z0-9-].")
PY

# All command output is filtered before it reaches the console or artifacts.
# No raw simulator logs or xcresult bundles are uploaded.
cat > "$private/redact.py" <<'PY'
import os
import re
import sys

invite = os.environ.get("SYNC_E2E_INVITE_CODE", "")
grouped = invite[:4] + " " + invite[4:] if invite else ""
for line in sys.stdin:
    if re.search(r"authorization|bearer\s|device.?token|access.?token|refresh.?token|password|credential|secret|keychain", line, re.I):
        print("[redacted sensitive log line]", flush=True)
    else:
        if invite:
            line = re.sub(re.escape(invite) + "|" + re.escape(grouped), "[synthetic invite redacted]", line, flags=re.I)
        print(line, end="", flush=True)
PY
run_logged() {
  local label="$1"
  shift
  local statuses
  "$@" 2>&1 | python3 -u "$private/redact.py" | tee "$output/$label.txt"
  statuses=("${PIPESTATUS[@]}")
  local result
  for result in "${statuses[@]}"; do
    if [[ "$result" -ne 0 ]]; then return "$result"; fi
  done
}

stage=toolchain
export EXPECTED_ARCHITECTURE=x86_64
# Source inside a logged subshell, then source once in this process to retain
# DEVELOPER_DIR, matching the existing simulator recipe without changing it.
if ! run_logged toolchain bash scripts/ci/check-apple-toolchain.sh; then exit 1; fi
source scripts/ci/check-apple-toolchain.sh > "$private/toolchain.txt" 2>&1

if [[ "$phase" == offline ]]; then
  stage=offline_confirmation
  python3 scripts/ci/ios_sync_e2e_handoff.py confirm-offline \
    --report "${SYNC_E2E_STOP_REPORT:-}" --run-id "${SYNC_E2E_BACKEND_RUN_ID:-}" \
    --attempt "${SYNC_E2E_BACKEND_ATTEMPT:-}" --backend-url "$SYNC_E2E_BACKEND_URL"
  stage=same_simulator_online
  python3 - "$simulator" <<'PY'
import json, subprocess, sys
devices = json.loads(subprocess.check_output(["xcrun", "simctl", "list", "devices", "--json"], text=True))
udid = sys.argv[1]
matches = [device for group in devices["devices"].values() for device in group if device.get("udid") == udid]
if len(matches) != 1 or matches[0].get("state") != "Booted":
    raise SystemExit("same_simulator_not_booted")
PY
  app="$derived/Build/Products/Debug-iphonesimulator/Vdvoem.app"
  [[ -d "$app" && -f "$run_file" ]] || { echo 'Online build products are missing from this job workspace.' >&2; exit 1; }
  build_status=passed
  resources_status=passed
  package_status=passed
  boot_status=passed
  stage=offline_xctestrun_configuration
  python3 scripts/ci/ios_sync_e2e_handoff.py configure-xctestrun \
    --products "$derived/Build/Products" --destination "$private/offline-xctestrun-path.txt" \
    --mode offline --backend "$SYNC_E2E_BACKEND_URL" --marker "$SYNC_E2E_MARKER"
  run_file="$(cat "$private/offline-xctestrun-path.txt")"
  stage=offline_ui_test
  result_bundle="$private/offline.xcresult"
  if run_logged offline python3 scripts/ci/run-bounded.py --seconds 600 -- \
    xcodebuild -xctestrun "$run_file" -destination "id=$simulator" \
    -resultBundlePath "$result_bundle" -parallel-testing-enabled NO \
    -maximum-concurrent-test-simulator-destinations 1 \
    -test-timeouts-enabled YES -default-test-execution-time-allowance 360 \
    -maximum-test-execution-time-allowance 420 \
    '-only-testing:VdvoemUITests/SyncE2ETests/testEventsSurviveColdLaunchWithoutBackend' test-without-building; then
    test_status=passed
  else
    test_status=failed
    exit 1
  fi
else
# Xcode builds and links the framework once in its actual signing environment.
# Mandatory Native tests run after the UI exchange, before a PASS can be emitted.
stage=xcode_build
echo 'Compiling and linking the app before any Simulator create or boot operation.'
# Keep real simulator Keychain access: Xcode injects the application identity
# during ad-hoc signing; a development team or provisioning profile is not used.
if run_logged xcodebuild python3 scripts/ci/run-bounded.py --seconds 1800 -- xcodebuild -project iosApp/Vdvoem.xcodeproj -scheme Vdvoem \
  -configuration Debug -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath "$derived" CODE_SIGN_IDENTITY=- CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES \
  ENTITLEMENTS_REQUIRED=YES CODE_SIGN_INJECT_BASE_ENTITLEMENTS=YES \
  ARCHS=x86_64 ONLY_ACTIVE_ARCH=YES KOTLIN_FRAMEWORK_TARGET=iosX64 build-for-testing; then
  build_status=passed
else
  build_status=failed
  exit 1
fi
app="$derived/Build/Products/Debug-iphonesimulator/Vdvoem.app"
stage=simulator_signing
run_logged simulator-signing python3 scripts/ci/verify-ios-simulator-signing.py "$app" "$derived"
stage=compose_resources
if [[ ! -d "$app/compose-resources" ]]; then
  resources_status=failed
  echo 'Compose resources are missing from the built iOS app.' >&2
  exit 1
fi
resources_status=passed
stage=simulator_app_package
if run_logged simulator-app-package python3 scripts/ci/run-bounded.py --seconds 120 -- \
  ditto -c -k --sequesterRsrc --keepParent "$app" "$output/Vdvoem-x86_64-simulator.zip"; then
  package_status=passed
else
  package_status=failed
  exit 1
fi

stage=simulator_create
runtime="$(python3 scripts/ci/run-bounded.py --seconds 60 -- python3 scripts/ci/select-ios-runtime.py)"
simulator="$(python3 scripts/ci/run-bounded.py --seconds 60 -- xcrun simctl create \
  "Vdvoem-Sync-E2E-${GITHUB_RUN_ID:-local}-$$" com.apple.CoreSimulator.SimDeviceType.iPhone-16 "$runtime")"
stage=simulator_boot
boot_status=failed
if ! run_logged simulator-boot python3 scripts/ci/run-bounded.py --seconds 60 -- xcrun simctl boot "$simulator"; then
  echo 'Simulator boot failed; independent Xcode build/link evidence is already saved.' >&2
  exit 1
fi
if ! run_logged simulator-bootstatus python3 scripts/ci/run-bounded.py --seconds 900 -- xcrun simctl bootstatus "$simulator" -b; then
  run_logged simulator-devices python3 scripts/ci/run-bounded.py --seconds 30 -- xcrun simctl list devices --json || true
  echo 'Simulator was not ready within 15 minutes; UI tests have not passed.' >&2
  exit 1
fi
boot_status=passed
stage=simulator_appearance
run_logged simulator-appearance python3 scripts/ci/run-bounded.py --seconds 240 -- xcrun simctl ui "$simulator" appearance light
stage=simulator_text_size
run_logged simulator-text-size python3 scripts/ci/run-bounded.py --seconds 240 -- xcrun simctl ui "$simulator" content_size large
stage=simulator_status_bar
run_logged simulator-status-bar python3 scripts/ci/run-bounded.py --seconds 240 -- xcrun simctl status_bar "$simulator" override \
  --time '9:41' --batteryState charged --batteryLevel 100

stage=xctestrun_configuration
python3 - "$derived/Build/Products" "$private/xctestrun-path.txt" <<'PY'
import os
import pathlib
import plistlib
import shutil
import subprocess
import sys

products, path_file = map(pathlib.Path, sys.argv[1:])
candidates = [path for path in products.glob("Vdvoem*.xctestrun") if not path.name.startswith("VdvoemSyncE2E-")]
if len(candidates) != 1:
    raise SystemExit("Expected exactly one generated Vdvoem xctestrun file.")
original = candidates[0]
# Keep it adjacent to the original: __TESTROOT__ resolves relative to this file.
configured = products / ("VdvoemSyncE2E-" + str(os.getpid()) + ".xctestrun")
shutil.copyfile(original, configured)
path_file.write_text(str(configured))
with configured.open("rb") as handle:
    data = plistlib.load(handle)
targets = []
if "TestConfigurations" in data:
    for config_index, config in enumerate(data["TestConfigurations"]):
        for target_index, target in enumerate(config.get("TestTargets", [])):
            if target.get("BlueprintName") == "VdvoemUITests":
                targets.append((f":TestConfigurations:{config_index}:TestTargets:{target_index}", target))
else:
    for name, target in data.items():
        if name == "VdvoemUITests" and isinstance(target, dict):
            targets.append((":" + name, target))
if len(targets) != 1:
    raise SystemExit("Expected exactly one VdvoemUITests runner target.")
prefix, target = targets[0]
def edit(command):
    result = subprocess.run(["/usr/libexec/PlistBuddy", "-c", command, str(configured)], capture_output=True)
    if result.returncode:
        raise SystemExit("PlistBuddy could not configure the XCTest runner environment.")
if "EnvironmentVariables" not in target:
    edit("Add " + prefix + ":EnvironmentVariables dict")
values = {"SYNC_E2E_ENABLED": "1", **{key: os.environ[key] for key in (
    "SYNC_E2E_BACKEND_URL", "SYNC_E2E_INVITE_CODE", "SYNC_E2E_MARKER")}}
for key, value in values.items():
    path = prefix + ":EnvironmentVariables:" + key
    edit(("Set " + path + " " if key in target.get("EnvironmentVariables", {}) else "Add " + path + " string ") + value)
with configured.open("rb") as handle:
    verified = plistlib.load(handle)
node = verified
for component in prefix.strip(":").split(":"):
    node = node[int(component)] if isinstance(node, list) else node[component]
if any(node["EnvironmentVariables"].get(key) != value for key, value in values.items()):
    raise SystemExit("XCTest runner environment did not round-trip through PlistBuddy.")
print("Configured VdvoemUITests EnvironmentVariables; the app receives no injected credentials.")
PY
run_file="$(cat "$private/xctestrun-path.txt")"

stage=ui_test
echo 'Running only SyncE2ETests against the Android-created disposable pair.'
if run_logged exchange python3 scripts/ci/run-bounded.py --seconds 600 -- \
  xcodebuild -xctestrun "$run_file" -destination "id=$simulator" \
  -resultBundlePath "$private/exchange.xcresult" -parallel-testing-enabled NO \
  -maximum-concurrent-test-simulator-destinations 1 \
  -test-timeouts-enabled YES -default-test-execution-time-allowance 360 \
  -maximum-test-execution-time-allowance 420 \
  '-only-testing:VdvoemUITests/SyncE2ETests/testAndroidEventExchangeAndRelaunch' \
  test-without-building; then
  test_status=passed
else
  test_status=failed
  exit 1
fi
fi

if [[ "$phase" != online ]]; then
stage=kotlin_native
if run_logged gradle-native python3 scripts/ci/run-bounded.py --seconds 2400 -- \
  bash ./gradlew iosX64Test --console=plain --stacktrace --max-workers=2; then
  native_status=passed
else
  native_status=failed
  exit 1
fi
fi
stage=completed
