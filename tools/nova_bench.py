#!/usr/bin/env python3
"""
Nova Bench: Reproducible same-device ADB benchmark harness for Android handheld launchers.

Measures Nova Shell alongside any installed peer frontends (ES-DE, Daijisho, Pegasus) on the
exact same physical handheld:
  - Installed APK byte size (pm path + stat)
  - Fresh cold start TotalTime (median of N runs after am force-stop)
  - Cold return after OS kill (am kill -> am start -W)
  - Fast D-pad frame pacing via dumpsys gfxinfo (total frames, janky frames, p50/p90/p95/p99)
  - Resident RAM via dumpsys meminfo (TOTAL PSS)

Writes clean JSON + prints a Markdown comparison table with zero fabricated numbers.
"""

from __future__ import annotations

import argparse
import json
import re
import statistics
import subprocess
import time
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple


@dataclass(frozen=True)
class LauncherTarget:
    name: str
    package: str
    component: str


TARGETS: Tuple[LauncherTarget, ...] = (
    LauncherTarget("Nova Shell", "info.maxwellyoung.nova", "info.maxwellyoung.nova/.MainActivity"),
    LauncherTarget("ES-DE (Android)", "org.es_de.frontend", "org.es_de.frontend/.MainActivity"),
    LauncherTarget("Daijisho", "com.magneticchen.daijishou", "com.magneticchen.daijishou/.app.LauncherActivity"),
    LauncherTarget("Pegasus", "org.pegasus_frontend.android", "org.pegasus_frontend.android/.MainActivity"),
)


@dataclass
class GfxMetrics:
    total_frames: int
    janky_frames: int
    p50_ms: Optional[float]
    p90_ms: Optional[float]
    p95_ms: Optional[float]
    p99_ms: Optional[float]


def parse_start_total_time(output: str) -> Optional[int]:
    m = re.search(r"TotalTime:\s*(\d+)", output)
    return int(m.group(1)) if m else None


def parse_gfxinfo(output: str) -> GfxMetrics:
    total = re.search(r"Total frames rendered:\s*(\d+)", output)
    janky = re.search(r"Janky frames:\s*(\d+)", output)
    p50 = re.search(r"50th percentile:\s*(\d+(?:\.\d+)?)ms", output)
    p90 = re.search(r"90th percentile:\s*(\d+(?:\.\d+)?)ms", output)
    p95 = re.search(r"95th percentile:\s*(\d+(?:\.\d+)?)ms", output)
    p99 = re.search(r"99th percentile:\s*(\d+(?:\.\d+)?)ms", output)
    return GfxMetrics(
        total_frames=int(total.group(1)) if total else 0,
        janky_frames=int(janky.group(1)) if janky else 0,
        p50_ms=float(p50.group(1)) if p50 else None,
        p90_ms=float(p90.group(1)) if p90 else None,
        p95_ms=float(p95.group(1)) if p95 else None,
        p99_ms=float(p99.group(1)) if p99 else None,
    )


def parse_meminfo_pss_kb(output: str) -> Optional[int]:
    m = re.search(r"TOTAL PSS:\s*(\d+)", output)
    if m:
        return int(m.group(1))
    m2 = re.search(r"^\s*TOTAL\s+(\d+)", output, flags=re.MULTILINE)
    return int(m2.group(1)) if m2 else None


def adb_cmd(serial: Optional[str], *args: str) -> List[str]:
    base = ["adb"]
    if serial:
        base += ["-s", serial]
    return base + list(args)


def adb_shell(serial: Optional[str], cmd: str) -> str:
    res = subprocess.run(adb_cmd(serial, "shell", cmd), capture_output=True, text=True, check=False)
    return res.stdout.strip()


def require_device(serial: Optional[str]) -> str:
    res = subprocess.run(["adb", "devices"], capture_output=True, text=True, check=True)
    devices = [
        line.strip().split()[0]
        for line in res.stdout.splitlines()[1:]
        if len(line.strip().split()) >= 2 and line.strip().split()[1] == "device"
    ]
    if serial:
        if serial not in devices:
            raise SystemExit(f"nova-bench: device {serial!r} not found (connected: {devices})")
        return serial
    if not devices:
        raise SystemExit("nova-bench: no ADB device connected.")
    return devices[0]


def resolve_component(serial: str, target: LauncherTarget) -> str:
    out = adb_shell(serial, f"cmd package resolve-activity --brief {target.package} | tail -n 1")
    if "/" in out and not out.startswith("No activity"):
        return out.strip()
    return target.component


def apk_size_bytes(serial: str, pkg: str) -> Optional[int]:
    out = adb_shell(serial, f"pm path {pkg}")
    paths = [line.replace("package:", "").strip() for line in out.splitlines() if line.startswith("package:")]
    if not paths:
        return None
    total = 0
    for p in paths:
        sz = adb_shell(serial, f'stat -c %s "{p}" 2>/dev/null || wc -c < "{p}"')
        if sz.strip().isdigit():
            total += int(sz.strip())
    return total if total > 0 else None


def bench_target(serial: str, target: LauncherTarget, runs: int, dpad_steps: int) -> Dict[str, object]:
    comp = resolve_component(serial, target)
    size_b = apk_size_bytes(serial, target.package)

    cold_starts: List[int] = []
    for _ in range(runs):
        adb_shell(serial, f"am force-stop {target.package}")
        time.sleep(0.6)
        out = adb_shell(serial, f"am start -W -n {comp}")
        t = parse_start_total_time(out)
        if t is not None:
            cold_starts.append(t)
        time.sleep(0.5)

    # Cold return after OS kill (simulating background eviction while emulator runs)
    adb_shell(serial, "input keyevent KEYCODE_HOME")
    time.sleep(0.4)
    adb_shell(serial, f"am kill {target.package}")
    time.sleep(0.4)
    ret_out = adb_shell(serial, f"am start -W -n {comp}")
    cold_return_ms = parse_start_total_time(ret_out)
    time.sleep(0.8)

    # Fast D-pad burst frame pacing
    adb_shell(serial, f"dumpsys gfxinfo {target.package} reset")
    time.sleep(0.2)
    half = max(1, dpad_steps // 2)
    burst = " ; ".join(
        ["input keyevent 22" for _ in range(half)] + ["input keyevent 21" for _ in range(half)]
    )
    adb_shell(serial, burst)
    time.sleep(0.5)
    gfx = parse_gfxinfo(adb_shell(serial, f"dumpsys gfxinfo {target.package}"))
    pss_kb = parse_meminfo_pss_kb(adb_shell(serial, f"dumpsys meminfo {target.package}"))

    return {
        "name": target.name,
        "package": target.package,
        "component": comp,
        "apk_bytes": size_b,
        "cold_start_ms_runs": cold_starts,
        "cold_start_ms_median": round(statistics.median(cold_starts), 1) if cold_starts else None,
        "cold_return_ms": cold_return_ms,
        "gfx": asdict(gfx),
        "ram_pss_mb": round(pss_kb / 1024.0, 1) if pss_kb is not None else None,
    }


def format_markdown(device: Dict[str, str], results: List[Dict[str, object]]) -> str:
    lines = [
        f"### Same-Device Hardware Benchmark ({device['model']}, Android {device['android']}, {device['display']})",
        "",
        "| Frontend | Installed APK | Cold Start (median) | Cold Return (`am kill`) | D-Pad Jank | p99 Frame | RAM (PSS) |",
        "| --- | --- | --- | --- | --- | --- | --- |",
    ]
    for r in results:
        b = r["apk_bytes"]
        apk_str = f"{b / (1024 * 1024):.2f} MB ({b:,} B)" if isinstance(b, int) else "n/a"
        cs = f"{r['cold_start_ms_median']} ms" if r["cold_start_ms_median"] is not None else "n/a"
        cr = f"{r['cold_return_ms']} ms" if r["cold_return_ms"] is not None else "n/a"
        g = r["gfx"]
        jank = f"{g['janky_frames']} / {g['total_frames']}" if g["total_frames"] else "n/a"
        p99 = f"{g['p99_ms']} ms" if g["p99_ms"] is not None else "n/a"
        ram = f"{r['ram_pss_mb']} MB" if r["ram_pss_mb"] is not None else "n/a"
        lines.append(f"| {r['name']} | {apk_str} | {cs} | {cr} | {jank} | {p99} | {ram} |")
    return "\n".join(lines)


def main(argv: Optional[Sequence[str]] = None) -> int:
    ap = argparse.ArgumentParser(description="Benchmark Nova Shell and installed peer Android handheld frontends over ADB.")
    ap.add_argument("--serial", help="ADB device serial")
    ap.add_argument("--runs", type=int, default=3, help="Cold start runs per frontend (default: 3)")
    ap.add_argument("--dpad-steps", type=int, default=20, help="Rapid D-pad presses for gfxinfo burst (default: 20)")
    ap.add_argument("--out", help="Optional JSON output path (e.g. evidence/nova-bench.json)")
    args = ap.parse_args(argv)

    serial = require_device(args.serial)
    device = {
        "serial": serial,
        "model": adb_shell(serial, "getprop ro.product.model") or "Android Handheld",
        "android": adb_shell(serial, "getprop ro.build.version.release") or "unknown",
        "soc": adb_shell(serial, "getprop ro.soc.model") or "unknown",
        "display": adb_shell(serial, "wm size").replace("Physical size:", "").strip(),
        "refresh_hz": adb_shell(serial, "dumpsys display | grep -m1 -oE 'fps=[0-9.]+' || true"),
    }

    pkg_raw = adb_shell(serial, "pm list packages")
    installed = {line.replace("package:", "").strip() for line in pkg_raw.splitlines() if line.startswith("package:")}
    active = [t for t in TARGETS if t.package in installed]
    if not active:
        raise SystemExit("nova-bench: none of the target frontends are installed on this device.")

    results: List[Dict[str, object]] = []
    for t in active:
        print(f"Benchmarking {t.name} ({t.package})...")
        results.append(bench_target(serial, t, args.runs, args.dpad_steps))

    payload = {"device": device, "results": results}
    if args.out:
        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")
        print(f"Saved JSON report to {out_path}")

    print("\n" + format_markdown(device, results))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
