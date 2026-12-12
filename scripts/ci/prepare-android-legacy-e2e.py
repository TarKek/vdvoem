r"""Подготовить штатную QA DB для проверки обновления APK поверх независимой v13.

Только для заранее подтверждённого disposable synthetic QA без sync credentials.
Пример (из корня репозитория; приложение скрипт не запускает)::

    python scripts/ci/prepare-android-legacy-e2e.py --adb C:/adb/adb.exe \
        --serial 3089b0c3 --apk app/build/outputs/apk/kmpQa/debug/app-kmpQa-debug.apk \
        --output build/kmp/android-legacy-e2e

Нужен установленный Android SDK с aapt2 (PATH, ANDROID_SDK_ROOT/ANDROID_HOME
или sdk.dir из local.properties). Ничего не скачивает и не собирает.
run-as app.vdvoem.kmpqa должен быть разрешён установленной debug-сборкой.

PRIVATE backup содержит чувствительные файлы, не зашифрован и не для публикации.
Он остаётся под игнорируемым build/kmp, дополнительно защищён .gitignore.
Android Keystore не экспортируется: это не переносимый backup credentials.
DataStore/shared_prefs только архивируются и проверяются, никогда не заменяются.
При ошибке возвращаются исходные DB/WAL/SHM, но установленный APK не откатывается.
Успех доказывает сохранность baseline после install -r до первого запуска;
проверка открытия Room/UI и последующего перезапуска выполняется отдельно.
"""

import argparse
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import shlex
import shutil
import sqlite3
import subprocess
import sys
import tarfile
import uuid
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "app.vdvoem.kmpqa"
DB = "databases/vdvoem.db"
DB_FILES = (DB, DB + "-wal", DB + "-shm")
ASSETS = ROOT / "app/src/androidTest/assets/legacy-v13"
IDENTITY = "ab0243e28a937749eb35604244e40d4a"
TABLES = {
    "pair", "events", "wishes", "gifts", "pokes", "quiz_scores", "lessons",
    "tasks", "cycle_days", "cycle_settings", "diary_entries", "diary_reminders",
}
VAULT_KEYSETS = {
    "__androidx_security_crypto_encrypted_prefs_key_keyset__",
    "__androidx_security_crypto_encrypted_prefs_value_keyset__",
}


class PreparationError(RuntimeError):
    pass


def require(condition, message):
    if not condition:
        raise PreparationError(message)


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def run_process(arguments, *, data=None, timeout=60):
    # No shell=True/PowerShell pipeline: binary stdin/stdout must remain bytes.
    result = subprocess.run(
        arguments, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        timeout=timeout, check=False,
    )
    # Never include captured stderr, commands or preference values in exceptions.
    require(result.returncode == 0, "Внешняя команда завершилась с ошибкой.")
    return result.stdout


def find_aapt():
    for executable in ("aapt2", "aapt"):
        found = shutil.which(executable)
        if found:
            return found
    sdk_roots = [os.environ.get("ANDROID_SDK_ROOT"), os.environ.get("ANDROID_HOME")]
    properties = ROOT / "local.properties"
    if properties.is_file():
        for line in properties.read_text(encoding="utf-8-sig").splitlines():
            match = re.match(r"\s*sdk\.dir\s*=\s*(.*?)\s*$", line)
            if match:
                sdk_roots.append(re.sub(r"\\(.)", r"\1", match.group(1)))
    for sdk_root in filter(None, sdk_roots):
        versions = sorted(
            (Path(sdk_root) / "build-tools").glob("*"),
            key=lambda path: tuple(int(part) for part in re.findall(r"\d+", path.name)),
            reverse=True,
        )
        for version in versions:
            for name in ("aapt2.exe", "aapt2", "aapt.exe", "aapt"):
                candidate = version / name
                if candidate.is_file():
                    return str(candidate)
    raise PreparationError("Не найден SDK aapt2: задайте ANDROID_SDK_ROOT или sdk.dir.")


def verify_apk(apk):
    badging = run_process([find_aapt(), "dump", "badging", str(apk)]).decode("utf-8")
    packages = re.findall(r"^package: name='([^']+)'", badging, re.MULTILINE)
    require(packages == [PACKAGE], "APK должен иметь точный package app.vdvoem.kmpqa.")
    require("application-debuggable" in badging.splitlines(), "QA APK должен быть debuggable.")


class Adb:
    def __init__(self, executable, serial):
        self.prefix = [executable, "-s", serial]

    def call(self, *arguments, data=None, timeout=60):
        return run_process(self.prefix + list(arguments), data=data, timeout=timeout)

    def shell(self, command):
        return self.call("shell", command).decode("utf-8").strip()

    @staticmethod
    def run_as_command(script):
        # One remote shell argument, including quotes around the entire sh -c body.
        # Example: run-as app.vdvoem.kmpqa sh -c 'cat > databases/vdvoem.db'
        return shlex.join(["run-as", PACKAGE, "sh", "-c", script])

    def run_as_shell(self, script):
        return self.shell(self.run_as_command(script))

    def read(self, path):
        # exec-out has no PTY/newline conversion. Callers validate the exact bytes;
        # do not rely on raw exec-out propagating every remote exit code.
        return self.call("exec-out", self.run_as_command(shlex.join(["cat", path])))

    def exists(self, path):
        quoted = shlex.quote(path)
        state = self.run_as_shell(
            f"if [ -L {quoted} ]; then exit 71; "
            f"elif [ -f {quoted} ]; then printf present; "
            f"elif [ -e {quoted} ]; then exit 72; else printf absent; fi"
        )
        require(state in ("present", "absent"), "Не удалось проверить тип QA-файла.")
        return state == "present"

    def write(self, path, data):
        quoted = shlex.quote(path)
        self.call(
            "exec-in", self.run_as_command(f"umask 077; cat > {quoted}"), data=data,
        )
        require(self.read(path) == data, "Побайтовая проверка записи QA-файла не прошла.")

    def stop(self):
        self.shell(shlex.join(["am", "force-stop", "--user", "0", PACKAGE]))
        state = self.shell(shlex.join(["dumpsys", "package", PACKAGE]))
        require(
            re.search(r"Package \[" + re.escape(PACKAGE) + r"\]", state) is not None,
            "dumpsys не подтвердил точный QA package.",
        )
        # Samsung also prints a separate empty "User 0:" under runtime permissions.
        # Match only the package's installation-state row, including its stop flag.
        users = re.findall(r"^\s*User 0:(?=[^\n]*\binstalled=)([^\n]*)", state, re.MULTILINE)
        require(
            len(users) == 1 and re.search(r"\bstopped=true\b", users[0]) is not None,
            "Не подтверждён stopped=true для QA user 0.",
        )
        processes = self.shell("ps -A -o NAME").splitlines()
        require(processes and processes[0].strip() in ("NAME", "CMD"),
                "Не удалось проверить список Android процессов.")
        require(not any(name.strip() == PACKAGE or name.strip().startswith(PACKAGE + ":")
                        for name in processes[1:]), "QA процесс всё ещё работает.")

    def verify_target(self):
        require(self.call("get-state").decode("utf-8").strip() == "device", "ADB transport не готов.")
        require(self.shell("am get-current-user") == "0", "Поддерживается только Android user 0.")
        packages = self.shell(f"pm list packages --user 0 {PACKAGE}").splitlines()
        require(f"package:{PACKAGE}" in packages, "Штатный QA package ещё не установлен.")
        uid = self.run_as_shell("id -u")
        require(uid.isdecimal() and 10000 <= int(uid) < 100000, "Не подтверждён QA run-as UID.")
        directory = self.run_as_shell("pwd -P")
        require(
            directory in (f"/data/user/0/{PACKAGE}", f"/data/data/{PACKAGE}"),
            "run-as работает вне штатного QA data directory.",
        )
        self.stop()


def summary(database):
    connection = sqlite3.connect(database.resolve().as_uri() + "?mode=ro&immutable=1", uri=True)
    try:
        require(connection.execute("PRAGMA integrity_check").fetchall() == [("ok",)],
                "SQLite integrity_check fixture не прошёл.")
        version = connection.execute("PRAGMA user_version").fetchone()[0]
        identity = connection.execute(
            "SELECT identity_hash FROM room_master_table WHERE id = 42"
        ).fetchone()[0]
        tables = {row[0] for row in connection.execute(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
        )} - {"room_master_table"}
        require(version == 13 and identity == IDENTITY and tables == TABLES,
                "Fixture не соответствует независимой legacy v13.")
        counts = {}
        for table in sorted(TABLES):
            columns = [row[1] for row in connection.execute(f'PRAGMA table_info("{table}")')]
            counts[table] = {
                "rows": connection.execute(f'SELECT count(*) FROM "{table}"').fetchone()[0],
                "tombstones": connection.execute(
                    f'SELECT count(*) FROM "{table}" WHERE deletedAt IS NOT NULL'
                ).fetchone()[0],
            }
            if "version" in columns:
                counts[table]["versions"] = dict(connection.execute(
                    f'SELECT id, version FROM "{table}" ORDER BY id'
                ))
        return {"user_version": version, "identity_hash": identity, "tables": counts,
                "sha256": sha256(database.read_bytes())}
    finally:
        connection.close()


def create_fixture(destination):
    schema = (ASSETS / "schema.sql").read_bytes()
    seed = (ASSETS / "seed.sql").read_bytes()
    connection = sqlite3.connect(destination)
    try:
        connection.execute("PRAGMA journal_mode=DELETE")
        connection.executescript(schema.decode("utf-8"))
        connection.executescript(seed.decode("utf-8"))
        connection.execute("PRAGMA user_version=13")
        connection.commit()
    finally:
        connection.close()
    return {**summary(destination), "schema_sql_sha256": sha256(schema),
            "seed_sql_sha256": sha256(seed)}


def backup(adb, destination):
    # No cache fixture: these are the ordinary target application's directories.
    marker = ("VDVOEM_QA_BACKUP_OK_" + uuid.uuid4().hex).encode("ascii")
    script = """set -eu
set --
for path in databases files/datastore shared_prefs; do
    [ ! -L "$path" ] || exit 73
    if [ -d "$path" ]; then
        set -- "$@" "$path"
    elif [ -e "$path" ]; then
        exit 74
    fi
done
[ "$#" -gt 0 ] || exit 75
tar -cf - "$@"
"""
    # Raw exec-out need not forward tar's exit status. A trailer is emitted only
    # after tar succeeds; strip it before saving the ordinary private archive.
    script += "printf %s " + shlex.quote(marker.decode("ascii"))
    output = adb.call("exec-out", adb.run_as_command(script), timeout=120)
    require(output.endswith(marker), "tar не подтвердил полный PRIVATE backup.")
    data = output[:-len(marker)]
    with destination.open("xb") as stream:
        stream.write(data)
    destination.chmod(0o600)
    files = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:") as archive:
        for entry in archive.getmembers():
            path = PurePosixPath(entry.name)
            require(not path.is_absolute() and ".." not in path.parts,
                    "Небезопасный путь в PRIVATE backup.")
            name = str(path)
            allowed = any(name == root or name.startswith(root + "/")
                          for root in ("databases", "files/datastore", "shared_prefs"))
            require(allowed and (entry.isdir() or entry.isfile()),
                    "PRIVATE backup содержит неожиданный путь или ссылку.")
            if entry.isfile():
                require(name not in files, "Повторяющийся файл в PRIVATE backup.")
                with archive.extractfile(entry) as stream:
                    files[name] = stream.read()
    require(DB in files, "Нет исходной штатной QA databases/vdvoem.db; замена запрещена.")
    require(DB + "-journal" not in files, "Обнаружен rollback journal; замена запрещена.")
    verify_files(adb, {name: files.get(name) for name in DB_FILES})
    return files


def protobuf_fields(data):
    """Read only the official PreferencesMap wire format, fail closed on unknowns."""
    offset = 0

    def varint():
        nonlocal offset
        number = 0
        for shift in range(0, 70, 7):
            require(offset < len(data), "Не удалось проверить sync Preferences protobuf.")
            byte = data[offset]
            offset += 1
            number |= (byte & 0x7f) << shift
            if not byte & 0x80:
                return number
        raise PreparationError("Не удалось проверить sync Preferences protobuf.")

    while offset < len(data):
        tag = varint()
        field, wire = tag >> 3, tag & 7
        require(field > 0, "Не удалось проверить sync Preferences protobuf.")
        if wire == 0:
            value = varint()
        elif wire == 2:
            length = varint()
            require(offset + length <= len(data), "Повреждён sync Preferences protobuf.")
            value = data[offset:offset + length]
            offset += length
        else:
            raise PreparationError("Неподдерживаемое поле sync Preferences; замена запрещена.")
        yield field, wire, value


def check_sync_preferences(data):
    # androidx.datastore.preferences.proto: map<string, Value> preferences = 1.
    # Value: bool=1, int64=4, string=5. No decoding/searching protobuf as plain text.
    seen = set()
    for field, wire, entry in protobuf_fields(data):
        require((field, wire) == (1, 2), "Неизвестный формат sync Preferences.")
        parts = list(protobuf_fields(entry))
        require(len(parts) == 2 and {(p[0], p[1]) for p in parts} == {(1, 2), (2, 2)},
                "Неизвестный формат записи sync Preferences.")
        values = {p[0]: p[2] for p in parts}
        key = values[1].decode("utf-8")
        require(key not in seen, "Повторяющийся ключ sync Preferences.")
        seen.add(key)
        value = list(protobuf_fields(values[2]))
        require(len(value) == 1, "Не удалось проверить значение sync Preferences.")
        number, value_wire, content = value[0]
        if key in ("server_url", "local_device_id"):
            safe = (number, value_wire) == (5, 2)
        elif key in ("device_token", "pair_id", "invite_code", "pending_pair_creation",
                     "acknowledged_sync_versions"):
            safe = (number, value_wire, content) == (5, 2, b"")
        elif key == "enabled":
            safe = (number, value_wire, content) == (1, 0, 0)
        elif key in ("last_server_time", "last_pushed_at"):
            safe = (number, value_wire, content) == (4, 0, 0)
        else:
            safe = False
        require(safe, "QA sync state не подтверждает пустые credentials; замена запрещена.")


def guard_credentials(files):
    for name, data in files.items():
        if name.startswith("files/datastore/") and "sync" in PurePosixPath(name).name.lower():
            require(PurePosixPath(name).name in (
                "sync_prefs.preferences_pb", "sync_prefs.preferences_pb.bak",
            ), "Неизвестный sync DataStore; замена запрещена.")
            check_sync_preferences(data)
        if name.startswith("shared_prefs/"):
            filename = PurePosixPath(name).name
            if re.search(r"sync|token|credential|vault", filename, re.IGNORECASE):
                require(filename in ("sync_secure_tokens.xml", "sync_secure_tokens.xml.bak"),
                        "Неизвестное хранилище credentials; замена запрещена.")
                require(b"<!DOCTYPE" not in data.upper(), "Неожиданный формат vault XML.")
                root = ET.fromstring(data)
                require(root.tag == "map", "Неожиданный формат vault XML.")
                # Keysets alone are allowed. Encrypted record names/values cannot
                # prove that a token is empty: any such record aborts preparation.
                require(all(child.tag == "string" and child.get("name") in VAULT_KEYSETS
                            for child in root),
                        "Vault содержит непрозрачные записи; пустые credentials не доказаны.")


def verify_files(adb, expected):
    for path, data in expected.items():
        present = adb.exists(path)
        require(present == (data is not None), "Набор QA DB/WAL/SHM изменился.")
        if data is not None:
            require(adb.read(path) == data, "Побайтовая проверка QA DB/WAL/SHM не прошла.")


def replace_database(adb, files):
    adb.stop()
    # The three paths are constants. Never remove directories or other databases.
    adb.run_as_shell("set -eu; [ -d databases ] && [ ! -L databases ]; "
                     + shlex.join(["rm", "-f", "--", *DB_FILES]))
    for path in DB_FILES:
        if files.get(path) is not None:
            adb.write(path, files[path])
    verify_files(adb, {path: files.get(path) for path in DB_FILES})
    adb.stop()


def write_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    work = None
    adb = Adb(args.adb, args.serial)
    original = None
    replacing = False
    report = {"package": PACKAGE, "app_launched_by_script": False,
              "credential_expectation": "confirmed disposable synthetic QA, empty credentials",
              "settings_policy": "backup only; never write DataStore/shared_prefs/vault"}
    try:
        apk = args.apk.resolve()
        output = args.output.resolve()
        allowed_output = ROOT / "build/kmp"
        require(apk.is_file() and ROOT in apk.parents, "APK должен находиться в workspace.")
        require(output == allowed_output or allowed_output in output.parents,
                "--output должен находиться внутри workspace/build/kmp.")
        require(re.fullmatch(r"[A-Za-z0-9_.:\[\]-]+", args.serial) is not None,
                "Некорректный ADB serial.")
        task_id = uuid.uuid4().hex
        work = output / ("legacy-v13-" + task_id)
        work.mkdir(parents=True, mode=0o700)
        (work / ".gitignore").write_text("*\n!.gitignore\n", encoding="utf-8")
        report["phase"] = "verify_apk"
        # Install the same private snapshot that was inspected, even if a build
        # concurrently replaces the caller's APK. No APK metadata-file inference.
        apk_copy = work / "qa-under-test.apk"
        shutil.copyfile(apk, apk_copy)
        verify_apk(apk_copy)
        report["apk"] = {"source": str(apk.relative_to(ROOT)),
                         "sha256": sha256(apk_copy.read_bytes())}
        report["phase"] = "create_fixture"
        fixture = work / "legacy-v13.db"
        baseline = create_fixture(fixture)
        write_json(work / "baseline.json", baseline)
        fixture_bytes = fixture.read_bytes()
        report["phase"] = "verify_target_and_backup"
        adb.verify_target()
        original = backup(adb, work / "PRIVATE-QA-BACKUP.tar")
        report["backup"] = {"file": "PRIVATE-QA-BACKUP.tar", "private": True,
                            "db_sha256": {name: sha256(original[name])
                                          for name in DB_FILES if name in original}}
        report["phase"] = "credentials_guard"
        guard_credentials(original)
        report["credentials_guard"] = "passed; no opaque vault records; sync disabled/empty"
        # Recheck stopped state and original snapshot immediately before mutation.
        adb.stop()
        verify_files(adb, {path: original.get(path) for path in DB_FILES})
        require(not adb.exists(DB + "-journal"), "Обнаружен rollback journal; замена запрещена.")
        report["phase"] = "replace_database"
        replacing = True
        replace_database(adb, {DB: fixture_bytes})
        before = work / "baseline-before-install.db"
        before.write_bytes(adb.read(DB))
        require(summary(before) == summary(fixture), "Baseline до install не совпал с fixture.")
        require(sha256(apk_copy.read_bytes()) == report["apk"]["sha256"],
                "Проверенный APK изменился до install.")
        report["phase"] = "install_apk"
        # This updates only the manifest-verified QA package; never uninstall/clear.
        # adb forwards '--' to PackageManager, where it terminates parsing before
        # adb's injected -S size flag. The verified absolute path needs no '--'.
        installed = adb.call("install", "-r", str(apk_copy), timeout=180)
        require(b"Success" in installed.splitlines(), "ADB не подтвердил успешный install -r.")
        report["phase"] = "verify_baseline_after_install"
        adb.verify_target()
        verify_files(adb, {DB: fixture_bytes, DB + "-wal": None, DB + "-shm": None})
        after = work / "baseline-after-install.db"
        after.write_bytes(adb.read(DB))
        observed = summary(after)
        require(observed == summary(fixture), "Baseline после install -r не сохранился.")
        require(not adb.exists(DB + "-journal"), "После install появился rollback journal.")
        report.update(status="prepared", baseline=baseline, after_install=observed,
                      install_mode="-r", app_left_stopped=True, phase="complete")
        write_json(work / "report.json", report)
        print(f"QA legacy v13 baseline сохранён после install -r; приложение остановлено. {work / 'report.json'}")
        return 0
    except (Exception, KeyboardInterrupt) as error:
        # Keep exception text from external tools/XML/protobuf out of logs: only
        # our own fixed messages are safe. The PRIVATE archive is retained.
        message = str(error) if isinstance(error, PreparationError) else type(error).__name__
        report.update(status="failed", error=message)
        if replacing and original is not None:
            try:
                replace_database(adb, original)
                report["rollback"] = "original DB/WAL/SHM restored and verified; app stopped"
            except (Exception, KeyboardInterrupt):
                report["rollback"] = "FAILED; keep app stopped; PRIVATE backup requires recovery"
        if work is not None:
            try:
                write_json(work / "report.json", report)
            except OSError:
                pass
        print(f"Подготовка QA остановлена: {message}", file=sys.stderr)
        if "rollback" in report:
            print(report["rollback"], file=sys.stderr)
        if work is not None:
            print(f"PRIVATE артефакты: {work}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
