#!/usr/bin/env python3
"""Repeatable HaloTV frame and PSS samples over ADB.

Use the same release edition, display mode, wallpaper and ART compilation state
before and after a change. Preparation (launch, inspect the panel, settle) is
outside the timed scenario. Frame times measure the app window, not physical
remote input or the video plane. For HOME transitions, record the screen in a
separate run so the encoder does not affect the frame measurements.

Example:
  python3 tools/perf.py SERIAL --runs 5 --output before.json row grid settings
  python3 tools/perf.py SERIAL --return-component PACKAGE/ACTIVITY film_return

Use --edition lite for the independent Lite package. Cold is opt-in because
it force-stops the selected HaloTV app once per trial.
"""

import argparse
import json
import math
import re
import shlex
import uuid
import statistics
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

FULL = "app.halotv.launcher", "app.orchard.tv.MainActivity"
LITE = "app.halotv.launcher.lite", "app.orchard.tv.lite.HomeActivity"
PREVIEW_SAVER = "app.orchard.tv.PREVIEW_SCREENSAVER"
DEFAULT_SCENARIOS = ["row", "grid", "cc", "settings"]
SCENARIOS = DEFAULT_SCENARIOS + [
    "row_hold", "wallpaper", "menu", "idle", "saver", "cold", "return",
    "film_idle", "film_row", "film_return",
]

R, L, U, D, C, B, M, HOME = 22, 21, 19, 20, 23, 4, 82, 3
HOME_SETTINGS = ("Halo TV 设置", "HaloTV 设置", "Halo TV Settings", "HaloTV Settings")
WALLPAPER = ("壁纸与屏保", "屏保与壁纸", "Wallpaper & Screensaver", "Wallpaper and Screensaver")
CC_TILE = ("信号源", "Inputs", *HOME_SETTINGS)
SETTINGS_PAGE = ("桌面外观", "Desktop appearance", "Appearance", "时钟与天气", "Clock & Weather", "Clock & weather")
WALLPAPER_PAGE = ("屏保选择", "Screensaver selection", "选择壁纸", "Choose wallpaper", "Wallpaper")


def first_int(text, pattern):
    match = re.search(pattern, text, re.MULTILINE)
    return int(match[1]) if match else None


def percentile(values, p):
    ordered = sorted(values)
    return round(ordered[max(0, math.ceil(len(ordered) * p) - 1)], 1)


def frame_stats(text):
    result = {}
    for key, pattern in (
        ("frames", r"Total frames rendered:\s*(\d+)"),
        ("janky", r"Janky frames:\s*(\d+)"),
        ("p50_ms", r"50th percentile:\s*(\d+)ms"),
        ("p90_ms", r"90th percentile:\s*(\d+)ms"),
        ("p99_ms", r"99th percentile:\s*(\d+)ms"),
    ):
        value = first_int(text, pattern)
        if value is not None:
            result[key] = value
    if result.get("frames") and "janky" in result:
        result["janky_percent"] = round(100 * result["janky"] / result["frames"], 1)

    phases = {
        "frame": ("IntendedVsync", "FrameCompleted"),
        "ui": ("IntendedVsync", "SyncQueued"),
        "render_thread": ("SyncStart", "SwapBuffers"),
        "gpu": ("SwapBuffers", "GpuCompleted"),
    }
    durations = {key: [] for key in phases}
    for block in re.findall(r"---PROFILEDATA---\s*(.*?)---PROFILEDATA---", text, re.S):
        rows = block.strip().splitlines()
        if not rows:
            continue
        header, *lines = rows
        columns = header.rstrip(",").split(",")
        for line in lines:
            try:
                row = dict(zip(columns, map(int, line.rstrip(",").split(","))))
            except ValueError:
                continue
            if row.get("Flags") != 0:
                continue
            for key, (start, end) in phases.items():
                left, right = row.get(start, 0), row.get(end, 0)
                if 0 < left <= right < 2**63 - 1:
                    durations[key].append((right - left) / 1e6)
    for key, values in durations.items():
        if values:
            result[key] = {
                "samples": len(values),
                "median_ms": round(statistics.median(values), 1),
                "p90_ms": percentile(values, .90),
                "max_ms": round(max(values), 1),
            }
    return result


def labels(node):
    return {node.get("text", ""), node.get("content-desc", "")}


class Bench:
    def __init__(self, args):
        self.adb = [args.adb]
        if args.adb_port:
            self.adb += ["-P", str(args.adb_port)]
        self.adb += ["-s", args.serial]
        self.pkg, activity = LITE if args.edition == "lite" else FULL
        self.home_component = f"{self.pkg}/{activity}"
        self.return_component = args.return_component

    def call(self, *args, timeout=30):
        proc = subprocess.run(
            [*self.adb, *args], capture_output=True, text=True, timeout=timeout,
        )
        if proc.returncode:
            raise RuntimeError(proc.stderr.strip() or proc.stdout.strip() or "ADB command failed")
        return proc.stdout

    def sh(self, *args, timeout=30):
        command = args[0] if len(args) == 1 else shlex.join(args)
        return self.call("shell", command, timeout=timeout)

    def keys(self, codes, gap=.30):
        # Run the sequence on the TV so link jitter does not change the intervals.
        self.sh(f"; sleep {gap}; ".join(f"input keyevent {code}" for code in codes))

    def top_window(self):
        windows = self.sh("dumpsys window | grep -E 'mCurrentFocus=|mFocusedApp='")
        match = re.search(r"\bu\d+\s+([\w.]+/[\w.$]+)", windows)
        return match[1] if match else ""

    def wait_for_window(self, pkg, timeout=4):
        until = time.monotonic() + timeout
        window = ""
        while time.monotonic() < until:
            window = self.top_window()
            if window.split("/")[0] == pkg:
                return window
            time.sleep(.10)
        raise RuntimeError(f"expected foreground package {pkg}, saw {window or 'none'}")

    def start(self, component, action="android.intent.action.MAIN"):
        result = self.sh("am", "start", "-W", "-a", action, "-n", component)
        if "Status: ok" not in result:
            raise RuntimeError(result.strip())
        return result

    def tree(self):
        # uiautomator writes the XML plus a notice to /dev/tty.
        raw = self.call("exec-out", "uiautomator", "dump", "/dev/tty", timeout=18)
        tree = re.search(r"<hierarchy\b.*?</hierarchy>", raw, re.S)
        if tree:
            return list(ET.fromstring(tree[0]).iter("node"))
        # Some older Android builds only report a destination when writing to /dev/tty.
        path = f"/data/local/tmp/halo-perf-{uuid.uuid4().hex}.xml"
        try:
            self.sh("uiautomator", "dump", path, timeout=18)
            document = self.call("exec-out", "cat", path)
            return list(ET.fromstring(document).iter("node"))
        finally:
            self.sh("rm", "-f", path)

    def expect_nodes(self, expected):
        nodes = self.tree()
        if not any(labels(node).intersection(expected) for node in nodes):
            raise RuntimeError(f"expected screen with {', '.join(expected)}")
        return nodes

    def click(self, nodes, expected):
        for node in nodes:
            if not labels(node).intersection(expected):
                continue
            bounds = tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))
            if len(bounds) == 4:
                left, top, right, bottom = bounds
                if left < right and top < bottom:
                    self.sh("input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                    return
        raise RuntimeError(f"could not find {', '.join(expected)}")

    def prepare_control(self):
        self.keys([U])
        self.keys([M])
        time.sleep(.45)
        return self.expect_nodes(CC_TILE)

    def memory(self):
        mem = self.sh("dumpsys", "meminfo", self.pkg)
        pss = first_int(mem, r"TOTAL PSS:\s*(\d+)")
        if pss is None:
            pss = first_int(mem, r"^\s*TOTAL\s+(\d+)")
        return {
            "pss_kib": pss,
            "graphics_kib": first_int(mem, r"^\s*Graphics:\s*(\d+)"),
        }

    def run(self, name):
        self.start(self.home_component)
        self.wait_for_window(self.pkg)
        time.sleep(1.0)

        if name == "cold":
            self.sh("am", "force-stop", self.pkg)
            time.sleep(1.0)
            start = self.start(self.home_component)
            return {"start_ms": first_int(start, r"^TotalTime:\s*(\d+)"), **self.memory()}

        if name.startswith("film_"):
            # The film may wait ten seconds after a remote key or a launch.
            time.sleep(14)

        if name in ("return", "film_return"):
            self.start(self.return_component)
            self.wait_for_window(self.return_component.split("/")[0])
            time.sleep(2)
        if name in ("settings", "wallpaper"):
            nodes = self.prepare_control()
            self.click(nodes, HOME_SETTINGS if name == "settings" else WALLPAPER)
            self.expect_nodes(SETTINGS_PAGE if name == "settings" else WALLPAPER_PAGE)

        self.sh("dumpsys", "gfxinfo", self.pkg, "reset")
        if name in ("row", "film_row"):
            self.keys([R] * 5 + [L] * 5)
        elif name == "row_hold":
            # One invocation submits the whole burst. This is not a physical held key.
            self.sh("input keyevent 22 22 22 22 22 21 21 21 21 21")
        elif name == "grid":
            self.keys([D, D, U, U], gap=.55)
        elif name == "cc":
            self.keys([U, M], gap=.40)
        elif name in ("settings", "wallpaper"):
            self.keys(([D, D, U, U] if name == "settings" else [R, R, L, L]) + [B], gap=.45)
        elif name == "menu":
            self.keys([M, D, U, B], gap=.45)
        elif name in ("idle", "film_idle"):
            time.sleep(8)
        elif name in ("return", "film_return"):
            self.keys([HOME])
            self.wait_for_window(self.pkg)
        elif name == "saver":
            self.start(self.home_component, PREVIEW_SAVER)
            time.sleep(6)
            self.keys([D])
        time.sleep(.90)

        stats = frame_stats(self.sh("dumpsys", "gfxinfo", self.pkg, "framestats"))
        if "frames" not in stats or (not stats["frames"] and name not in ("idle", "film_idle")):
            raise RuntimeError(f"no usable frame counts for {self.pkg} in {name}")
        self.wait_for_window(self.pkg)
        if name == "cc":
            self.expect_nodes(CC_TILE)
            self.keys([B])
        return {**stats, **self.memory()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("scenarios", nargs="*", metavar="SCENARIO",
                        help=f"one or more of {', '.join(SCENARIOS)}")
    parser.add_argument("--edition", choices=("full", "lite"), default="full")
    parser.add_argument("--runs", type=int, default=3)
    parser.add_argument("--version-code", type=int, help="fail if the installed code differs")
    parser.add_argument("--return-component", help="explicit activity to leave with the HOME key")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--adb-port", type=int)
    parser.add_argument("--output", type=Path)
    args = parser.parse_intermixed_args()
    names = args.scenarios or DEFAULT_SCENARIOS
    if args.runs <= 0 or set(names) - set(SCENARIOS):
        parser.error("choose a positive --runs and valid scenarios")
    if args.edition == "lite" and ("saver" in names or any(n.startswith("film_") for n in names)):
        parser.error("the preview intent and dynamic wallpapers require the full edition")
    bench = Bench(args)
    if set(names).intersection(("return", "film_return")):
        component = args.return_component or ""
        if not re.fullmatch(r"[\w.]+/[\w.$]+", component) or component.split("/")[0] == bench.pkg:
            parser.error("return scenarios need an explicit component from another app")

    details = bench.sh("dumpsys", "package", bench.pkg)
    installed = first_int(details, r"\bversionCode=(\d+)")
    if installed is None or (args.version_code is not None and installed != args.version_code):
        parser.error(f"{bench.pkg} has versionCode {installed}, expected {args.version_code or 'installed APK'}")
    result = {
        "device": bench.sh("getprop", "ro.product.model").strip(),
        "android": bench.sh("getprop", "ro.build.version.release").strip(),
        "display": bench.sh("wm", "size").strip(),
        "package": bench.pkg,
        "version_code": installed,
        "return_component": args.return_component,
        "trials": [],
    }
    for name in names:
        for trial in range(1, args.runs + 1):
            entry = {"scenario": name, "trial": trial, **bench.run(name)}
            result["trials"].append(entry)
            if args.output:
                args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
            print(json.dumps(entry), flush=True)


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, subprocess.TimeoutExpired) as error:
        raise SystemExit(str(error)) from error
