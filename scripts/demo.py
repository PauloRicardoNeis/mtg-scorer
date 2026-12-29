"""Cross-platform local catalog setup and deterministic verification. Run from any directory."""

from __future__ import annotations

import argparse
import functools
import hashlib
import json
import os
import shutil
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
import zipfile
from contextlib import contextmanager
from pathlib import Path
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / ".local"
PYTHON = Path(os.environ.get("UV_PROJECT_ENVIRONMENT", ROOT / "analytics/.venv")) / (
    "Scripts/python.exe" if os.name == "nt" else "bin/python"
)
# The database `up` serves unless `--database` names another one in the local cluster.
DEMO_DATABASE = "mtg_catalog_demo"
SEED = ROOT / "analytics/seeds/scryfall-layouts-v1"
# SYNTHETIC TopDeck responses over the seed's cards; only verify publishes them.
SYNTHETIC_SCORES = ROOT / "analytics/tests/fixtures/topdeck-synthetic"
SYNTHETIC_COHORT = ROOT / "analytics/tests/fixtures/topdeck-synthetic-cohort.json"
# The database stages share one database and run file by file; the offline suite is
# shuffled by pytest-randomly, these keep their order.
ORDERED = ("-p", "no:randomly")
# Python coverage is one data file across the offline and database stages: the database
# stage appends to what the build stage measured, and the floor is checked once, at the end.
COVERAGE_DIR = LOCAL / "coverage/python"
COVERAGE_DATA = COVERAGE_DIR / ".coverage"
# JUnit XML per test run, for CI annotations.
JUNIT = LOCAL / "junit"
NPM = "npm.cmd" if os.name == "nt" else "npm"
# The build-stage checks by layer; `check --only` runs a subset, CI runs them in parallel.
CHECKS = ("python", "contracts", "java", "web")
PG_URL = "https://get.enterprisedb.com/postgresql/postgresql-17.11-3-windows-x64-binaries.zip"
PG_HASH = "4b8db0930c38f6ef845db919551dedda3b6b845aeb0927b3d79a6e8e9e4537cf"


def run(arguments: list[str | Path], *, env: dict[str, str] | None = None) -> None:
    subprocess.run([str(value) for value in arguments], cwd=ROOT, env=env, check=True)


def java() -> Path:
    executable = (
        Path(os.environ.get("JAVA_HOME", "")) / "bin" / ("java.exe" if os.name == "nt" else "java")
    )
    if not executable.is_file():
        raise RuntimeError("Set JAVA_HOME to a JDK 21 installation before running this command.")
    return executable


def maven(*arguments: str) -> None:
    java()
    command = [ROOT / "api/mvnw.cmd"] if os.name == "nt" else ["bash", ROOT / "api/mvnw"]
    run(
        [
            *command,
            "-f",
            ROOT / "api/pom.xml",
            "--batch-mode",
            "--no-transfer-progress",
            *arguments,
        ]
    )


# Prepare the dependencies needed by the local demo and verification commands.
# Install pinned uv, sync Python dependencies including development tools, then
# install web dependencies from the lockfile and Chromium for browser tests.
def install() -> None:
    run([sys.executable, "-m", "pip", "install", "uv==0.8.22"])
    run(
        [
            sys.executable,
            "-m",
            "uv",
            "sync",
            "--project",
            ROOT / "analytics",
            "--locked",
            "--extra",
            "dev",
        ]
    )
    run([NPM, "--prefix", ROOT / "web", "ci", "--no-audit", "--no-fund"])
    run(["node", ROOT / "web/node_modules/playwright/cli.js", "install", "chromium"])


# Return an admin connection string, preferring a supplied DSN or running local service.
# Otherwise, locate PostgreSQL binaries or obtain a checksum-verified Windows archive
# and start the local cluster. Reuse an initialized data directory so databases and
# published data survive later runs; initialize it only when PG_VERSION is absent.
def postgres_admin_dsn() -> str:
    if os.environ.get("CATALOG_ADMIN_DSN"):
        return os.environ["CATALOG_ADMIN_DSN"]
    import psycopg

    dsn = "host=127.0.0.1 port=55432 user=postgres dbname=postgres connect_timeout=2"
    try:
        with psycopg.connect(dsn):
            return dsn
    except psycopg.OperationalError:
        pass
    configured = os.environ.get("POSTGRES_BIN")
    pg_bin = Path(configured) if configured else LOCAL / "tools/postgresql-17.11/pgsql/bin"
    suffix = ".exe" if os.name == "nt" else ""
    if not (pg_bin / f"initdb{suffix}").exists():
        available = shutil.which("initdb")
        if available:
            pg_bin = Path(available).parent
        elif os.name == "nt" and configured is None:
            LOCAL.joinpath("tools").mkdir(parents=True, exist_ok=True)
            archive = LOCAL / "tools/postgresql-17.11.zip"
            if not archive.exists():
                temporary = archive.with_suffix(".download")
                with (
                    urllib.request.urlopen(PG_URL, timeout=60) as response,
                    temporary.open("wb") as output,
                ):
                    shutil.copyfileobj(response, output)
                if hashlib.file_digest(temporary.open("rb"), "sha256").hexdigest() != PG_HASH:
                    raise RuntimeError(
                        "PostgreSQL archive checksum mismatch; no binaries were executed."
                    )
                temporary.rename(archive)
            with archive.open("rb") as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != PG_HASH:
                    raise RuntimeError("PostgreSQL archive checksum mismatch.")
            with zipfile.ZipFile(archive) as zipped:
                zipped.extractall(LOCAL / "tools/postgresql-17.11")
        else:
            raise RuntimeError(
                "Provide PostgreSQL 17 via POSTGRES_BIN or CATALOG_ADMIN_DSN "
                "(see docs/local-catalog.md)."
            )
    data = LOCAL / "postgres-data"
    if not (data / "PG_VERSION").exists():
        run(
            [
                pg_bin / f"initdb{suffix}",
                "-D",
                data,
                "-U",
                "postgres",
                "--auth=trust",
                "--encoding=UTF8",
                "--locale=C",
            ]
        )
    # A persistent Windows postgres child must not inherit the caller's output pipe.
    # Otherwise PowerShell waits for that pipe even after verification has completed.
    with (LOCAL / "postgres-start.log").open("w", encoding="utf-8") as startup_log:
        subprocess.run(
            [
                str(value)
                for value in [
                    pg_bin / f"pg_ctl{suffix}",
                    "-D",
                    data,
                    "-l",
                    LOCAL / "postgres.log",
                    "-o",
                    "-h 127.0.0.1 -p 55432",
                    "start",
                ]
            ],
            cwd=ROOT,
            check=True,
            stdin=subprocess.DEVNULL,
            stdout=startup_log,
            stderr=subprocess.STDOUT,
            close_fds=True,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
        )
    return dsn


# Create missing local login roles and the named database, then return a copy of the
# environment configured for the API, migrations, publication, and tests. Java needs
# a JDBC URL with separate credentials, while Python uses PostgreSQL connection strings
# with the appropriate database and role. Both point to the same PostgreSQL service.
def database(admin: str, name: str) -> dict[str, str]:
    import psycopg
    from psycopg import conninfo, sql

    with psycopg.connect(admin, autocommit=True) as connection:
        for role in ("catalog_api_local", "catalog_publisher_local"):
            if not connection.execute(
                "SELECT 1 FROM pg_roles WHERE rolname=%s", (role,)
            ).fetchone():
                connection.execute(
                    sql.SQL("CREATE ROLE {} LOGIN PASSWORD 'local-catalog-only'").format(
                        sql.Identifier(role)
                    )
                )
        if not connection.execute("SELECT 1 FROM pg_database WHERE datname=%s", (name,)).fetchone():
            connection.execute(sql.SQL("CREATE DATABASE {}").format(sql.Identifier(name)))
    parts = conninfo.conninfo_to_dict(admin)
    env = os.environ.copy()
    host, port = str(parts.get("host", "127.0.0.1")), str(parts.get("port", "5432"))
    env.update(
        {
            "CATALOG_JDBC_URL": f"jdbc:postgresql://{host}:{port}/{name}",
            "CATALOG_DB_USER": "catalog_api_local",
            "CATALOG_DB_PASSWORD": "local-catalog-only",
            "CATALOG_MIGRATE": "true",
            "CATALOG_MIGRATION_USER": str(parts.get("user", "postgres")),
            "CATALOG_MIGRATION_PASSWORD": str(parts.get("password", "")),
            "CATALOG_TEST_ADMIN_DSN": conninfo.make_conninfo(admin, dbname=name),
            "CATALOG_TEST_PUBLISH_DSN": conninfo.make_conninfo(
                admin,
                dbname=name,
                user="catalog_publisher_local",
                password="local-catalog-only",  # noqa: S106 -- local development role
            ),
            "TEST_DATABASE_DSN": conninfo.make_conninfo(admin, dbname=name),
            "CATALOG_TEST_PYTHON": str(PYTHON),
            "NEXT_TELEMETRY_DISABLED": "1",
        }
    )
    return env


def grant_runtime_roles(admin: str) -> None:
    import psycopg

    with psycopg.connect(admin) as connection:
        connection.execute("GRANT catalog_reader TO catalog_api_local")
        connection.execute("GRANT catalog_import_admin TO catalog_api_local")
        connection.execute("GRANT catalog_publisher TO catalog_publisher_local")
        connection.execute("GRANT score_reader TO catalog_api_local")
        connection.execute("GRANT score_publisher TO catalog_publisher_local")
        connection.execute("GRANT price_reader TO catalog_api_local")
        connection.execute("GRANT price_publisher TO catalog_publisher_local")


# Windows only: the job object that ends every process assigned to it when this runner's
# handle to it closes, which the system does however the runner exits. One job for the run.
@functools.cache
def runner_job() -> int:
    if sys.platform != "win32":
        raise OSError("Job objects exist only on Windows.")
    import ctypes
    from ctypes import wintypes

    class BasicLimits(ctypes.Structure):
        _fields_ = (
            ("PerProcessUserTimeLimit", ctypes.c_int64),
            ("PerJobUserTimeLimit", ctypes.c_int64),
            ("LimitFlags", wintypes.DWORD),
            ("MinimumWorkingSetSize", ctypes.c_size_t),
            ("MaximumWorkingSetSize", ctypes.c_size_t),
            ("ActiveProcessLimit", wintypes.DWORD),
            ("Affinity", ctypes.c_size_t),
            ("PriorityClass", wintypes.DWORD),
            ("SchedulingClass", wintypes.DWORD),
        )

    class ExtendedLimits(ctypes.Structure):
        _fields_ = (
            ("BasicLimitInformation", BasicLimits),
            ("IoInfo", ctypes.c_uint64 * 6),
            ("ProcessMemoryLimit", ctypes.c_size_t),
            ("JobMemoryLimit", ctypes.c_size_t),
            ("PeakProcessMemoryUsed", ctypes.c_size_t),
            ("PeakJobMemoryUsed", ctypes.c_size_t),
        )

    kill_on_job_close, extended_limit_information = 0x2000, 9
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.CreateJobObjectW.restype = wintypes.HANDLE
    kernel32.CreateJobObjectW.argtypes = (wintypes.LPVOID, wintypes.LPCWSTR)
    kernel32.SetInformationJobObject.argtypes = (
        wintypes.HANDLE,
        ctypes.c_int,
        wintypes.LPVOID,
        wintypes.DWORD,
    )
    limits = ExtendedLimits()
    limits.BasicLimitInformation.LimitFlags = kill_on_job_close
    # Created without security attributes, so no child inherits the handle and keeps it open.
    job = kernel32.CreateJobObjectW(None, None)
    if not job or not kernel32.SetInformationJobObject(
        job, extended_limit_information, ctypes.byref(limits), ctypes.sizeof(limits)
    ):
        raise ctypes.WinError(ctypes.get_last_error())
    return job


# Make a server unable to outlive this runner. Ctrl+C and errors already stop the servers
# through `server`'s cleanup, but a runner that is killed outright (its console window
# closed, Task Manager) runs no cleanup, and on Windows the servers sit in their own hidden
# console, so they would keep running and holding their ports. POSIX needs nothing here:
# closing a terminal hangs up the whole process group. PostgreSQL is never tied; it is
# retained on purpose.
def stop_with_runner(process: subprocess.Popen) -> None:
    if sys.platform != "win32":
        return
    import ctypes
    from ctypes import wintypes

    set_quota_and_terminate = 0x0100 | 0x0001
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.OpenProcess.restype = wintypes.HANDLE
    kernel32.OpenProcess.argtypes = (wintypes.DWORD, wintypes.BOOL, wintypes.DWORD)
    kernel32.AssignProcessToJobObject.argtypes = (wintypes.HANDLE, wintypes.HANDLE)
    kernel32.CloseHandle.argtypes = (wintypes.HANDLE,)
    handle = kernel32.OpenProcess(set_quota_and_terminate, False, process.pid)
    if not handle:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        if not kernel32.AssignProcessToJobObject(runner_job(), handle):
            raise ctypes.WinError(ctypes.get_last_error())
    finally:
        kernel32.CloseHandle(handle)


@contextmanager
# Start a server with its output captured in a log and yield the process to the caller.
# Leaving the context triggers cleanup even after an error or Ctrl+C. If the process
# is still running, request termination, wait up to ten seconds, then force it to stop
# if necessary. The surrounding file context also closes the log. A runner that dies
# without reaching that cleanup still takes the server with it (`stop_with_runner`).
def server(command: list[str | Path], env: dict[str, str], log: Path):
    with log.open("w", encoding="utf-8") as output:
        process = subprocess.Popen(
            [str(value) for value in command],
            cwd=ROOT,
            env=env,
            stdout=output,
            stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
        )
        try:
            stop_with_runner(process)
            yield process
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=5)


def wait_http(url: str, process: subprocess.Popen, timeout: float = 45) -> None:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError("Local server exited; inspect the named log in .local/.")
        try:
            with urllib.request.urlopen(url, timeout=2) as response:
                if response.status == 200:
                    return
        except (urllib.error.URLError, TimeoutError):
            pass
        time.sleep(0.2)
    raise RuntimeError(f"Timed out waiting for local server at {url}; inspect .local logs.")


# Export the bundled seed catalog with a fixed timestamp and publish it to PostgreSQL.
# If another snapshot is active, switch back to the seed snapshot so the demo and tests
# use the expected catalog. Print the publication result and return the artifact directory.
def seed(env: dict[str, str], output_root: Path) -> Path:
    import psycopg
    from mtg_scorer.publish.artifact import export_catalog
    from mtg_scorer.publish.postgres import publish_catalog, rollback_catalog

    artifact = export_catalog(SEED, output_root, created_at="2026-09-08T00:46:15Z")
    result = publish_catalog(artifact, SEED, env["CATALOG_TEST_PUBLISH_DSN"])
    with psycopg.connect(env["CATALOG_TEST_PUBLISH_DSN"]) as connection:
        (active,) = connection.execute(
            "SELECT catalog_snapshot_id FROM catalog.active_catalog"
        ).fetchone() or (None,)
    if active is not None and active != artifact.name:
        rollback_catalog(env["CATALOG_TEST_PUBLISH_DSN"], artifact.name, active)
    print(json.dumps(result), flush=True)
    return artifact


# Score and publish the SYNTHETIC verify run so ranking checks have data, then the overall
# run that combines it. Only verify's disposable database gets them; the preview never
# shows synthetic statistics.
def seed_scores(env: dict[str, str], output_root: Path) -> None:
    from mtg_scorer.publish.overall_run import score_overall
    from mtg_scorer.publish.score_postgres import publish_score_run
    from mtg_scorer.publish.score_run import score_topdeck

    run_file = score_topdeck(SYNTHETIC_SCORES, SYNTHETIC_COHORT, output_root)
    print(json.dumps(publish_score_run(run_file, env["CATALOG_TEST_PUBLISH_DSN"])), flush=True)
    overall = score_overall([run_file], output_root / "overall")
    print(json.dumps(publish_score_run(overall, env["CATALOG_TEST_PUBLISH_DSN"])), flush=True)


# Publish prices from the bundled seed's own Scryfall responses, so ranking checks show
# a real price. Like the synthetic scores, only verify's disposable database gets them.
def seed_prices(env: dict[str, str], output_root: Path) -> None:
    from mtg_scorer.publish.prices import publish_prices

    records = json.loads((SEED / "manifest.json").read_bytes())["records"]
    raw = "".join(
        json.dumps(json.loads((SEED / record["raw_file"]).read_bytes())) + "\n"
        for record in records
    ).encode()
    retrieved = max(record["retrieved_at"] for record in records)
    output_root.mkdir(parents=True, exist_ok=True)
    (output_root / "default-cards.bulk").write_bytes(raw)
    (output_root / "manifest.json").write_text(
        json.dumps(
            {
                "raw_file": "default-cards.bulk",
                "content_sha256": hashlib.sha256(raw).hexdigest(),
                "snapshot_id": "scryfall-layouts-v1",
                "retrieved_at": retrieved,
                "source_updated_at": retrieved,
            }
        )
    )
    print(json.dumps(publish_prices(output_root, env["CATALOG_TEST_PUBLISH_DSN"])), flush=True)


# Prepare the database and run the API and web app with the retained catalog.
# Copy the JAR before launching Java to avoid locking Maven's build output on Windows.
# Check API liveness before any explicit seed, then readiness after seeding. Verification
# checks the empty catalog first because publication tests add data to that database.
# "up" reuses the demo database, or the one named by --database, and keeps serving until
# interrupted or a server stops.
# "verify" uses a fresh database and separate ports, runs publication, API, and browser
# checks, saves measurements, and exits. Server contexts clean up the API and web
# processes; PostgreSQL, databases, and run files remain available for inspection.
def serve_and_verify(args: argparse.Namespace) -> None:
    admin = postgres_admin_dsn()
    verify = args.command == "verify"
    name = "mtg_verify_" + uuid4().hex[:12] if verify else args.database
    env = database(admin, name)
    api_port = "18081" if verify else "18080"
    web_port = "3301" if verify else "3300"
    for port in (api_port, web_port):
        with socket.socket() as probe:
            if probe.connect_ex(("127.0.0.1", int(port))) == 0:
                raise RuntimeError(
                    f"Port {port} is already in use. "
                    "Stop that local preview before starting this run."
                )
    api_url, web_url = f"http://127.0.0.1:{api_port}", f"http://127.0.0.1:{web_port}"
    env.update(
        SERVER_PORT=api_port,
        SERVER_ADDRESS="127.0.0.1",
        CATALOG_API_URL=api_url,
        CATALOG_TEST_API_URL=api_url,
        WEB_TEST_URL=web_url,
    )
    if verify:
        env["CATALOG_IMPORT_ADMIN_TOKEN"] = uuid4().hex + uuid4().hex
    run_dir = LOCAL / name
    run_dir.mkdir(parents=True, exist_ok=True)
    runtime_jar = run_dir / ("api-" + uuid4().hex[:8] + ".jar")
    shutil.copyfile(ROOT / "api/target/mtg-scorer-api-0.1.0-SNAPSHOT.jar", runtime_jar)
    with server(
        [java(), "-jar", runtime_jar],
        env,
        run_dir / "api.log",
    ) as api_process:
        wait_http(api_url + "/actuator/health/liveness", api_process)
        grant_runtime_roles(admin)
        if verify:
            run([PYTHON, ROOT / "scripts/api_contract.py", "--url", api_url], env=env)
            pytest_stage(
                "initial-catalog",
                ["analytics/tests/test_catalog_http.py"],
                {**env, "CATALOG_TEST_EMPTY": "1"},
                "-k",
                "initial_catalog",
            )
            print("Checkpoint: real PostgreSQL publication and failure tests", flush=True)
            pytest_stage("import-jobs", ["analytics/tests/test_catalog_import_jobs.py"], env)
            pytest_stage(
                "catalog-publication", ["analytics/tests/test_postgres_publication.py"], env
            )
            pytest_stage(
                "score-publication",
                [
                    "analytics/tests/test_score_publication.py",
                    "analytics/tests/test_score_publication_race.py",
                ],
                env,
            )
            pytest_stage("price-publication", ["analytics/tests/test_price_publication.py"], env)
        artifact: Path | None = None
        if verify or args.seed_sample:
            artifact = seed(env, run_dir / "catalog")
            if verify:
                seed_scores(env, run_dir / "scores")
                seed_prices(env, run_dir / "prices")
            wait_http(api_url + "/actuator/health/readiness", api_process)
        if verify:
            print(
                "Checkpoint: Python -> PostgreSQL -> Java contracts and refresh",
                flush=True,
            )
            pytest_stage(
                "http",
                [
                    "analytics/tests/test_catalog_http.py",
                    "analytics/tests/test_rankings_http.py",
                ],
                env,
            )
            report_coverage(env)
        with server(
            [
                "node",
                ROOT / "web/node_modules/next/dist/bin/next",
                "start",
                ROOT / "web",
                "--hostname",
                "127.0.0.1",
                "--port",
                web_port,
            ],
            {
                **{key: value for key, value in env.items() if key != "CATALOG_IMPORT_ADMIN_TOKEN"},
                # The development-only primitives gallery is browser-tested in verification.
                **({"PRIMITIVES_GALLERY": "1"} if verify else {}),
            },
            run_dir / "web.log",
        ) as web_process:
            wait_http(web_url + "/", web_process)
            if verify:
                run(
                    [
                        "npm.cmd" if os.name == "nt" else "npm",
                        "--prefix",
                        ROOT / "web",
                        "run",
                        "test:e2e",
                    ],
                    env=env,
                )
                if artifact is None:
                    raise RuntimeError("verification seeds the catalog before measuring it")
                run(
                    [
                        PYTHON,
                        ROOT / "scripts/measure_catalog.py",
                        "--artifact",
                        artifact,
                        "--output",
                        run_dir / "measurements.json",
                    ],
                    env=env,
                )
                print(
                    f"Verification passed. Evidence and retained disposable database: {run_dir}",
                    flush=True,
                )
            else:
                print(
                    f"Catalog ready: {web_url}/cards | API: {api_url}/swagger-ui.html\n"
                    f"Logs: {run_dir}\nCtrl+C stops these API/web processes; "
                    "PostgreSQL and immutable data are retained.",
                    flush=True,
                )
                while api_process.poll() is None and web_process.poll() is None:
                    time.sleep(1)
                raise RuntimeError("A local server stopped; inspect logs.")


# Parse the command and skip options, prepare the local directory, and install
# dependencies unless skipped. The "install" command ends there; "up" and "verify"
# rerun in the project Python environment when needed so its dependencies are available.
# Unless builds are skipped, run language and contract checks, tests, and production
# builds before handing control to the demo or verification flow.
def pytest_stage(name: str, files: list[str], env: dict[str, str], *extra: str) -> None:
    """One database-stage pytest run: files in order, JUnit written, and coverage appended
    to the offline data when the build stage left it (the floor is checked once, at the
    end, by ``report_coverage``)."""

    JUNIT.mkdir(parents=True, exist_ok=True)
    arguments: list[str | Path] = [PYTHON, "-m", "pytest", *files, "-q", *ORDERED]
    arguments += [f"--junitxml={JUNIT / f'pytest-{name}.xml'}", *extra]
    if COVERAGE_DATA.exists():
        arguments += [
            "--cov",
            "--cov-config=analytics/pyproject.toml",
            "--cov-append",
            "--cov-report=",
            "--cov-fail-under=0",
        ]
    run(arguments, env={**env, "COVERAGE_FILE": str(COVERAGE_DATA)})


def report_coverage(env: dict[str, str]) -> None:
    """Report the merged Python coverage of both stages and enforce the floor once."""

    if not COVERAGE_DATA.exists():
        print("Coverage: no offline data here; the floor was enforced where the build ran.")
        return
    print("Checkpoint: merged Python coverage, offline and database stages", flush=True)
    coverage = [PYTHON, "-m", "coverage"]
    options = ["--rcfile=analytics/pyproject.toml"]
    cov_env = {**env, "COVERAGE_FILE": str(COVERAGE_DATA)}
    # The reports are written first, floor or not, so a red run still ships them; the
    # fail_under in pyproject.toml makes the final report exit non-zero below the floor.
    xml = [*coverage, "xml", *options, "--fail-under=0", "-o", COVERAGE_DIR / "coverage.xml"]
    html = [*coverage, "html", *options, "--fail-under=0", "-d", COVERAGE_DIR / "html"]
    run(xml, env=cov_env)
    run(html, env=cov_env)
    run([*coverage, "report", *options], env=cov_env)


def check_python() -> None:
    """Lint, format, types and the offline suite with its coverage floor and JUnit output."""

    print("Checkpoint: Python checks and offline tests", flush=True)
    run([PYTHON, "-m", "ruff", "check", "analytics", "scripts"])
    run([PYTHON, "-m", "ruff", "format", "--check", "analytics", "scripts"])
    run([PYTHON, "-m", "pyright"])
    COVERAGE_DIR.mkdir(parents=True, exist_ok=True)
    JUNIT.mkdir(parents=True, exist_ok=True)
    run(
        [
            PYTHON,
            "-m",
            "pytest",
            "analytics/tests",
            "-q",
            f"--junitxml={JUNIT / 'pytest-offline.xml'}",
            "--cov",
            "--cov-config=analytics/pyproject.toml",
            "--cov-report=term-missing",
            f"--cov-report=xml:{COVERAGE_DIR / 'coverage.xml'}",
            f"--cov-report=html:{COVERAGE_DIR / 'html'}",
        ],
        env={**os.environ, "COVERAGE_FILE": str(COVERAGE_DATA)},
    )


def check_contracts() -> None:
    """Publication schemas, fixtures, the OpenAPI document and the dependency boundaries."""

    print("Checkpoint: contracts and dependency boundaries", flush=True)
    run([PYTHON, "scripts/verify_contracts.py"])
    run([PYTHON, "scripts/check_boundaries.py"])


def check_java() -> None:
    """Spotless, Enforcer, the Java tests with the JaCoCo floors and the runnable jar.

    With MTG_TEST_PG_URL naming a PostgreSQL server (CI's service), the postgres profile adds
    the @JdbcTest suites over the small generated dataset and the migration staircase.
    """

    print("Checkpoint: Java build, tests and coverage floors", flush=True)
    maven("verify", *(["-Ppostgres"] if os.environ.get("MTG_TEST_PG_URL") else []))


def check_web() -> None:
    """Prettier, ESLint, the vitest suite with its thresholds, the production build, tsc."""

    print("Checkpoint: web checks, unit tests and production build", flush=True)
    for script in ("format:check", "lint", "test:unit", "build", "typecheck"):
        run([NPM, "--prefix", "web", "run", script])


CHECK_FUNCTIONS = {
    "python": check_python,
    "contracts": check_contracts,
    "java": check_java,
    "web": check_web,
}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["install", "up", "verify", "check"])
    parser.add_argument(
        "--seed-sample", action="store_true", help="Explicitly activate the seven-card sample"
    )
    parser.add_argument(
        "--skip-install", action="store_true", help="Use existing locked dependencies"
    )
    parser.add_argument(
        "--skip-build",
        action="store_true",
        help="Use existing verified Java/web builds",
    )
    parser.add_argument(
        "--database",
        default=DEMO_DATABASE,
        help="up: the local database to serve (default: %(default)s); "
        "verify always creates its own",
    )
    parser.add_argument(
        "--only",
        nargs="+",
        choices=CHECKS,
        default=list(CHECKS),
        help="check: the layers to check (default: all); CI runs one layer per job",
    )
    args = parser.parse_args()
    LOCAL.mkdir(exist_ok=True)
    os.chdir(ROOT)
    os.environ["NEXT_TELEMETRY_DISABLED"] = "1"
    # `check` assumes an installed environment; `install` is the explicit step.
    if not args.skip_install and args.command != "check":
        install()
    if args.command == "install":
        return
    # POSIX virtualenv executables can resolve to the global Python binary.
    # Compare environment roots so imports use the installed project dependencies.
    # Java- and web-only checks need no Python environment at all.
    needs_project_python = args.command != "check" or any(
        layer in ("python", "contracts") for layer in args.only
    )
    if needs_project_python and Path(sys.prefix).resolve() != PYTHON.parent.parent.resolve():
        run(
            [
                PYTHON,
                Path(__file__),
                args.command,
                "--skip-install",
                *(["--skip-build"] if args.skip_build else []),
                *(["--seed-sample"] if args.seed_sample else []),
                *(["--database", args.database] if args.command == "up" else []),
                *(["--only", *args.only] if args.command == "check" else []),
            ]
        )
        return
    if args.command == "check":
        for layer in CHECKS:
            if layer in args.only:
                CHECK_FUNCTIONS[layer]()
        return
    if not args.skip_build:
        for check in CHECK_FUNCTIONS.values():
            check()
    serve_and_verify(args)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("Local API and web stopped.")
