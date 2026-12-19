"""Build an isolated Android benchmark and run it against a local release APK."""
import argparse
import hashlib
import json
import math
import os
from pathlib import Path
import re
import statistics
import subprocess
import tempfile
import uuid

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent


def run(*args):
    return subprocess.run(args, check=True, stdout=subprocess.PIPE, text=True,
                          encoding="utf-8", errors="replace").stdout.strip()


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def schema():
    room = ROOT / "server/build/generated/ksp/release/kotlin/org/ezbook/server/db/AppDatabase_Impl.kt"
    migration = ROOT / "server/src/main/java/org/ezbook/server/db/AppDatabase.kt"
    table = re.search(r'CREATE TABLE IF NOT EXISTS .BillInfoModel. \([^"]+\)', room.read_text("utf8"))
    indexes = re.findall(r'CREATE INDEX IF NOT EXISTS index_BillInfoModel_[^"]+', migration.read_text("utf8"))
    if not table or len(indexes) != 3:
        raise ValueError("Check the Room schema and migration before running")
    return "\n".join([table.group(), *indexes])


def stats(values):
    ordered = sorted(values)
    return {"n": len(values), "median_ms": round(statistics.median(values), 3),
            "p95_ms": round(ordered[math.ceil(len(values) * .95) - 1], 3)}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--samples", type=int, default=30, choices=range(1, 501), metavar="1-500")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--apk", type=Path, help="Compatible local release APK for A/B testing")
    args = parser.parse_args()
    sdk = Path(os.environ["ANDROID_HOME"])
    jdk = Path(os.environ["JAVA_HOME"]) / "bin"
    android = sdk / "platforms/android-36/android.jar"
    d8 = sdk / "build-tools/36.0.0/lib/d8.jar"
    classes = ROOT / "app/build/tmp/kotlin-classes/release"
    release = ROOT / "app/build/outputs/apk/release"
    apk = args.apk or release / json.loads((release / "output-metadata.json").read_text("utf8"))["elements"][0]["outputFile"]
    adb = ["adb", "-s", args.serial]
    remote = "/data/local/tmp/aa-perf-" + uuid.uuid4().hex
    report = {"apk": apk.name, "apk_sha256": sha(apk), "network": "loopback", "input": "1440x3168",
              "build": "release", "warmups": 3, "rows": 5000, "source_sha256": sha(HERE / "Bench.java")}
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        sql = work / "schema.sql"
        sql.write_text(schema(), encoding="utf8")
        report["schema_sha256"] = sha(sql)
        run(jdk / "javac", "--release", "8", "-Xlint:-options", "-cp", os.pathsep.join(map(str, [android, classes])),
            "-d", tmp, HERE / "Bench.java")
        dex = work / "bench.jar"
        run(jdk / "java", "-cp", d8, "com.android.tools.r8.D8", "--min-api", "29",
            "--lib", android, "--output", dex, *work.glob("*.class"))
        run(*adb, "shell", "mkdir", remote)
        try:
            run(*adb, "push", dex, sql, remote + "/")
            run(*adb, "push", apk, remote + "/app.apk")
            run(*adb, "shell", f"cd {remote} && chmod 444 bench.jar app.apk")
            output = run(*adb, "shell", f"CLASSPATH={remote}/bench.jar:{remote}/app.apk",
                         "app_process", "/system/bin", "Bench", remote, str(args.samples))
        finally:
            run(*adb, "shell", "rm", "-rf", remote)
    samples = {}
    for line in output.splitlines():
        if line.startswith("sample "):
            _, name, ns = line.split()
            samples.setdefault(name, []).append(int(ns) / 1e6)
        elif " " in line:
            key, value = line.split(" ", 1)
            report[key] = value
    if report.get("verified") != "true" or len(samples) != 18 or any(len(v) != args.samples for v in samples.values()):
        raise RuntimeError("Incomplete benchmark")
    report["results"] = {k: stats(v) for k, v in samples.items()}
    print(json.dumps(report, indent=2))
    if args.output:
        report["raw_ms"] = samples
        args.output.write_text(json.dumps(report, indent=2), encoding="utf8")


if __name__ == "__main__":
    main()
