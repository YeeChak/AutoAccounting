"""Compare verified runs without mixing devices, inputs or builds within each group."""
import argparse
import json
import math
from pathlib import Path

from run import stats


def load(paths, reference=None):
    runs = [json.loads(path.read_text("utf8")) for path in paths]
    first = runs[0] if reference is None else reference
    keys = ("device", "network", "build", "input", "schema_sha256",
            "source_sha256", "rows", "warmups")
    if first["input"] != "synthetic windows":
        keys += ("input_png", "output")
    for run in runs:
        if run["verified"] != "true" or any(run[k] != first[k] for k in keys):
            raise ValueError("Incompatible device, conditions or benchmark inputs")
        if run["apk_sha256"] != runs[0]["apk_sha256"] or run["raw_ms"].keys() != first["raw_ms"].keys():
            raise ValueError("Different builds within group or missing metrics")
        for key, values in run["raw_ms"].items():
            if not values or any(not math.isfinite(v) or v < 0 for v in values) or stats(values) != run["results"][key]:
                raise ValueError(f"Invalid samples for {key}")
    return runs


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--before", type=Path, nargs="+", required=True)
    parser.add_argument("--after", type=Path, nargs="+", required=True)
    args = parser.parse_args()
    old = load(args.before)
    new = load(args.after, old[0])
    for group in old, new:
        print(group[0]["apk_sha256"], "peak RSS KiB",
              max((int(run["peak_rss_kb"]) for run in group if "peak_rss_kb" in run), default="n/a"))
    print("metric                n   before median/p95     n   after median/p95 (ms)")
    for name in old[0]["raw_ms"]:
        columns = []
        for group in old, new:
            data = stats([v for run in group for v in run["raw_ms"][name]])
            columns.append(f"{data['n']:4}   {data['median_ms']:7.3f} / {data['p95_ms']:7.3f}")
        print(f"{name:20}", *columns)


if __name__ == "__main__":
    main()
