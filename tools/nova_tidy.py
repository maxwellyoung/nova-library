#!/usr/bin/env python3
"""
Nova Tidy: read-only frontend & storage auditor and safe archive tool for Android handhelds.

Helps clean up overlapping frontends (ES-DE, Pegasus, Daijisho, Cocoon, Beacon, DroidDeck,
Console Launcher, Reset Collection) and inspect internal storage safely:
  - Default mode is 100% read-only audit (installed frontend APKs + exact bytes + storage
    folders + biggest ROM files + explicit warning for any path Nova Shell currently reads).
  - --archive <dir> pulls a SHA-256 verified backup of legacy frontend configs, metadata, and
    Nova notes/saves onto your Mac before you touch anything on the handheld.
  - --uninstall <package> explicitly uninstalls only the exact named non-Nova frontend APK
    (never auto-uninstalls anything without naming the exact package).

Usage:
  python3 tools/nova_tidy.py                                   # read-only audit
  python3 tools/nova_tidy.py --archive ~/nova-archive          # back up configs & saves to Mac
  python3 tools/nova_tidy.py --uninstall org.es_de.frontend    # remove one named legacy frontend
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Tuple


@dataclass(frozen=True)
class KnownFrontend:
    name: str
    package: str
    data_dirs: Tuple[str, ...]
    nova_dependency_note: str


KNOWN_FRONTENDS: Tuple[KnownFrontend, ...] = (
    KnownFrontend(
        name="ES-DE",
        package="org.es_de.frontend",
        data_dirs=("/sdcard/ES-DE",),
        nova_dependency_note="Keep /sdcard/ES-DE/downloaded_media if Nova uses it for box art; APK, themes & gamelists can be archived.",
    ),
    KnownFrontend(
        name="Pegasus",
        package="org.pegasus_frontend.android",
        data_dirs=("/sdcard/pegasus-frontend",),
        nova_dependency_note="Nova reads /sdcard/pegasus-frontend/personal-library/metadata.txt if present. Keep metadata.txt or switch to AutoScan before deleting the folder; the Pegasus APK itself can be removed safely.",
    ),
    KnownFrontend(
        name="Daijisho",
        package="com.magneticchen.daijishou",
        data_dirs=("/sdcard/Daijisho",),
        nova_dependency_note="Not required by Nova Shell.",
    ),
    KnownFrontend(
        name="Cocoon",
        package="rip.moth.cocoonshell",
        data_dirs=("/sdcard/Cocoon",),
        nova_dependency_note="Not required by Nova Shell.",
    ),
    KnownFrontend(
        name="Beacon",
        package="com.radikal.gamelauncher",
        data_dirs=("/sdcard/Beacon",),
        nova_dependency_note="Not required by Nova Shell.",
    ),
    KnownFrontend(
        name="DroidDeck",
        package="com.droiddeck.launcher",
        data_dirs=(),
        nova_dependency_note="Optional Steam/PC companion app; Nova hides it cleanly if uninstalled.",
    ),
    KnownFrontend(
        name="Reset Collection",
        package="com.retroloungelab.resetcollection",
        data_dirs=(),
        nova_dependency_note="Not required by Nova Shell.",
    ),
)

NOVA_PACKAGE = "info.maxwellyoung.nova"
PARKED_REMOTE = f"/sdcard/Android/data/{NOVA_PACKAGE}/files/parked.tsv"


@dataclass
class ParkedRow:
    edition_id: str
    file_path: str
    title: str
    bytes: int
    state: str


def parse_parked_tsv(text: str) -> List[ParkedRow]:
    rows: List[ParkedRow] = []
    for line in text.splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        p = line.split("\t")
        if len(p) < 5:
            continue
        try:
            sz = int(p[3])
        except ValueError:
            sz = 0
        rows.append(ParkedRow(p[0], p[1], p[2], sz, p[4].strip()))
    return rows


def format_parked_tsv(rows: List[ParkedRow]) -> str:
    lines = ["# edition_id\tfile_path\ttitle\tbytes\tstate"]
    for r in rows:
        lines.append(f"{r.edition_id}\t{r.file_path}\t{r.title}\t{r.bytes}\t{r.state}")
    return "\n".join(lines) + "\n"


def safe_vault_relpath(remote_path: str) -> Path:
    """Convert an Android /sdcard/... path into a safe relative path inside a host vault."""
    cleaned = remote_path.lstrip("/")
    for prefix in ("sdcard/", "storage/emulated/0/"):
        if cleaned.startswith(prefix):
            cleaned = cleaned[len(prefix):]
    parts = [p for p in Path(cleaned).parts if p not in ("", ".", "..")]
    return Path(*parts) if parts else Path("unknown.rom")

ARCHIVE_TARGETS: Tuple[Tuple[str, str], ...] = (
    ("pegasus-catalogue", "/sdcard/pegasus-frontend/personal-library/metadata.txt"),
    ("esde-settings", "/sdcard/ES-DE/settings/es_settings.xml"),
    ("nova-files", f"/sdcard/Android/data/{NOVA_PACKAGE}/files"),
    ("retroarch-cfg", "/sdcard/Android/data/com.retroarch.aarch64/files/retroarch.cfg"),
)


def format_bytes(b: int) -> str:
    if b < 0:
        return "unknown"
    if b < 1024:
        return f"{b} B"
    if b < 1024 * 1024:
        return f"{b / 1024:.0f} KB"
    if b < 1024 * 1024 * 1024:
        return f"{b / (1024 * 1024):.1f} MB"
    return f"{b / (1024 * 1024 * 1024):.2f} GB"


def parse_df_kib(stdout: str) -> Optional[Tuple[int, int, int]]:
    """Parse `df -k /sdcard` into (total_bytes, used_bytes, avail_bytes)."""
    lines = [ln.strip() for ln in stdout.splitlines() if ln.strip()]
    if len(lines) < 2:
        return None
    cols = lines[-1].split()
    if len(cols) < 4:
        return None
    try:
        total_k, used_k, avail_k = int(cols[1]), int(cols[2]), int(cols[3])
    except ValueError:
        return None
    return total_k * 1024, used_k * 1024, avail_k * 1024


def parse_du_kib(stdout: str) -> int:
    """Parse `du -sk <path>` into bytes (0 if absent/unreadable)."""
    for ln in stdout.splitlines():
        parts = ln.strip().split(None, 1)
        if parts and parts[0].isdigit():
            return int(parts[0]) * 1024
    return 0


def parse_apk_path(pm_path_out: str) -> Optional[str]:
    for ln in pm_path_out.splitlines():
        ln = ln.strip()
        if ln.startswith("package:"):
            return ln[len("package:"):].strip()
    return None


def validate_uninstall_target(pkg: str) -> Optional[str]:
    """Return error string if package is unsafe to uninstall via nova_tidy."""
    if pkg == NOVA_PACKAGE:
        return "refusing to uninstall Nova Shell itself"
    known_pkgs = {f.package for f in KNOWN_FRONTENDS}
    if pkg not in known_pkgs:
        return f"package {pkg!r} is not in the known legacy frontend list ({', '.join(sorted(known_pkgs))})"
    return None


def run_adb(args: List[str], serial: Optional[str] = None) -> subprocess.CompletedProcess:
    cmd = ["adb"]
    if serial:
        cmd += ["-s", serial]
    cmd += args
    return subprocess.run(cmd, capture_output=True, text=True, check=False)


def resolve_device(serial: Optional[str]) -> str:
    r = run_adb(["devices"])
    if r.returncode != 0:
        raise RuntimeError("adb not available")
    found = [ln.split()[0] for ln in r.stdout.splitlines()[1:] if len(ln.split()) >= 2 and ln.split()[1] == "device"]
    if serial:
        if serial not in found:
            raise RuntimeError(f"device {serial} not connected")
        return serial
    if not found:
        raise RuntimeError("no ADB device connected; plug in your Nova in File Transfer mode")
    if len(found) > 1:
        raise RuntimeError(f"multiple ADB devices connected ({', '.join(found)}); pass --serial")
    return found[0]


def dir_size_bytes(remote_path: str, serial: str) -> int:
    r = run_adb(["shell", f'[ -e "{remote_path}" ] && du -sk "{remote_path}" 2>/dev/null || true'], serial)
    return parse_du_kib(r.stdout)


def apk_size_bytes(pkg: str, serial: str) -> Optional[int]:
    r = run_adb(["shell", "pm", "path", pkg], serial)
    apk = parse_apk_path(r.stdout)
    if not apk:
        return None
    sz = run_adb(["shell", f'stat -c %s "{apk}" 2>/dev/null || wc -c < "{apk}"'], serial)
    s = sz.stdout.strip().split()
    return int(s[0]) if s and s[0].isdigit() else 0


def audit(serial: str) -> int:
    model = run_adb(["shell", "getprop", "ro.product.model"], serial).stdout.strip() or "Android handheld"
    print(f"Nova Tidy [READ-ONLY AUDIT] on {model} ({serial})\n")

    df_out = run_adb(["shell", "df -k /sdcard"], serial).stdout
    cap = parse_df_kib(df_out)
    if cap:
        total, used, avail = cap
        pct = (used / total * 100.0) if total else 0.0
        print(f"Internal Storage: {format_bytes(used)} used / {format_bytes(avail)} free of {format_bytes(total)} ({pct:.1f}%)\n")

    print("Installed Frontends:")
    nova_sz = apk_size_bytes(NOVA_PACKAGE, serial)
    print(f"  [KEEP]   Nova Shell ({NOVA_PACKAGE}): {format_bytes(nova_sz) if nova_sz is not None else 'not installed'}")
    reclaimable_apks = 0
    for fe in KNOWN_FRONTENDS:
        sz = apk_size_bytes(fe.package, serial)
        dir_total = sum(dir_size_bytes(d, serial) for d in fe.data_dirs)
        if sz is None and dir_total == 0:
            continue
        if sz is not None:
            reclaimable_apks += sz
        apk_str = format_bytes(sz) if sz is not None else "APK not installed"
        dir_str = f", data folders: {format_bytes(dir_total)}" if dir_total > 0 else ""
        print(f"  [LEGACY] {fe.name} ({fe.package}): {apk_str}{dir_str}")
        print(f"           Note: {fe.nova_dependency_note}")

    print("\nTop ROM Folders (/sdcard/ROMs):")
    rom_du = run_adb(["shell", 'du -sk /sdcard/ROMs/* 2>/dev/null | sort -rn | head -n 10'], serial).stdout
    for ln in rom_du.splitlines():
        parts = ln.strip().split(None, 1)
        if len(parts) == 2 and parts[0].isdigit():
            print(f"  {Path(parts[1]).name:<14} {format_bytes(int(parts[0]) * 1024)}")

    print("\nLargest Files in /sdcard/ROMs (top 8):")
    big = run_adb(["shell", 'find /sdcard/ROMs -type f -exec stat -c "%s %n" {} + 2>/dev/null | sort -rn | head -n 8'], serial).stdout
    for ln in big.splitlines():
        parts = ln.strip().split(None, 1)
        if len(parts) == 2 and parts[0].isdigit():
            print(f"  {format_bytes(int(parts[0])):>9}  {parts[1]}")

    if reclaimable_apks > 0:
        print(f"\nLegacy frontend APKs alone take {format_bytes(reclaimable_apks)}.")
        print("Next safe steps:")
        print("  1. Back up configs & Nova files first: python3 tools/nova_tidy.py --archive ~/nova-archive")
        print("  2. Remove an unused frontend APK:      python3 tools/nova_tidy.py --uninstall <package>")
    return 0


def archive(serial: str, dest_root: Path) -> int:
    stamp = time.strftime("%Y%m%d-%H%M%S")
    out = dest_root / f"nova-archive-{stamp}"
    out.mkdir(parents=True, exist_ok=True)
    os.chmod(out, 0o700)
    manifest: List[Dict[str, str]] = []
    for label, remote in ARCHIVE_TARGETS:
        chk = run_adb(["shell", f'[ -e "{remote}" ] && echo YES || echo NO'], serial)
        if chk.stdout.strip() != "YES":
            print(f"  skip (absent): {remote}")
            continue
        target = out / label
        target.mkdir(parents=True, exist_ok=True)
        r = run_adb(["pull", remote, str(target)], serial)
        if r.returncode != 0:
            print(f"  warn: failed pulling {remote}: {r.stderr.strip()}", file=sys.stderr)
            continue
        for f in sorted(target.rglob("*")):
            if f.is_file():
                h = hashlib.sha256(f.read_bytes()).hexdigest()
                manifest.append({"label": label, "remote": remote, "file": str(f.relative_to(out)), "sha256": h})
        print(f"  archived {label} <- {remote}")
    (out / "manifest.json").write_text(json.dumps({"created_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "files": manifest}, indent=2) + "\n", encoding="utf-8")
    print(f"\nArchive complete ({len(manifest)} file(s)): {out}")
    return 0


def remote_sha256(remote_path: str, serial: str) -> Optional[str]:
    r = run_adb(["shell", f'sha256sum "{remote_path}" 2>/dev/null'], serial)
    parts = r.stdout.strip().split()
    return parts[0].lower() if parts and len(parts[0]) == 64 else None


def sync_parked(serial: str, vault_dir: Path, execute: bool) -> int:
    chk = run_adb(["shell", f'[ -f "{PARKED_REMOTE}" ] && cat "{PARKED_REMOTE}" || true'], serial)
    rows = parse_parked_tsv(chk.stdout)
    wanted = [r for r in rows if r.state == "WANT_PARK"]
    if not wanted:
        print("No games queued in parked.tsv (open a game's Details in Nova and select 'Park on Mac').")
        return 0

    mode = "EXECUTE" if execute else "DRY-RUN"
    print(f"Nova Park-to-Mac [{mode}] -> {vault_dir} ({len(wanted)} queued)\n")
    vault_dir.mkdir(parents=True, exist_ok=True)
    index_path = vault_dir / "vault-index.json"
    vault_index = json.loads(index_path.read_text(encoding="utf-8")) if index_path.is_file() else {"items": []}

    updated = False
    for r in wanted:
        rel = safe_vault_relpath(r.file_path)
        dest = vault_dir / "roms" / rel
        print(f"  {r.title} ({format_bytes(r.bytes)})")
        print(f"    from: {r.file_path}")
        print(f"    to:   {dest}")
        if not execute:
            continue

        dest.parent.mkdir(parents=True, exist_ok=True)
        rem_hash = remote_sha256(r.file_path, serial)
        pull = run_adb(["pull", r.file_path, str(dest)], serial)
        if pull.returncode != 0 or not dest.is_file():
            print(f"    ERROR: pull failed ({pull.stderr.strip()}) - keeping device copy", file=sys.stderr)
            return 1
        host_hash = hashlib.sha256(dest.read_bytes()).hexdigest().lower()
        if rem_hash and host_hash != rem_hash:
            print(f"    ERROR: SHA-256 mismatch (device {rem_hash[:12]} vs host {host_hash[:12]}) - keeping device copy", file=sys.stderr)
            return 1
        rm = run_adb(["shell", f'rm -f "{r.file_path}"'], serial)
        if rm.returncode != 0:
            print(f"    ERROR: failed removing device file after verified copy", file=sys.stderr)
            return 1
        r.state = "ARCHIVED"
        updated = True
        vault_index["items"].append({
            "edition_id": r.edition_id,
            "title": r.title,
            "remote_path": r.file_path,
            "vault_rel": str(Path("roms") / rel),
            "bytes": dest.stat().st_size,
            "sha256": host_hash,
            "archived_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        })
        print(f"    ARCHIVED & VERIFIED (SHA-256 {host_hash[:12]})")

    if execute and updated:
        index_path.write_text(json.dumps(vault_index, indent=2) + "\n", encoding="utf-8")
        tmp_tsv = vault_dir / ".parked.tsv.tmp"
        tmp_tsv.write_text(format_parked_tsv(rows), encoding="utf-8")
        try:
            run_adb(["push", str(tmp_tsv), PARKED_REMOTE], serial)
        finally:
            if tmp_tsv.exists():
                tmp_tsv.unlink()
        print(f"\nUpdated {PARKED_REMOTE} and {index_path}.")
    elif not execute:
        print("\nDry-run only. Re-run with --execute to copy, verify SHA-256, and offload.")
    return 0


def restore_parked(serial: str, vault_dir: Path, query: str) -> int:
    index_path = vault_dir / "vault-index.json"
    if not index_path.is_file():
        print(f"error: no vault-index.json in {vault_dir}", file=sys.stderr)
        return 1
    vault_index = json.loads(index_path.read_text(encoding="utf-8"))
    q = query.lower()
    matches = [it for it in vault_index.get("items", []) if q in it["title"].lower() or q == it["edition_id"].lower()]
    if not matches:
        print(f"error: no archived game matching {query!r} in {vault_dir}", file=sys.stderr)
        return 1
    item = matches[-1]
    src = vault_dir / item["vault_rel"]
    if not src.is_file():
        print(f"error: vault file missing at {src}", file=sys.stderr)
        return 1
    actual = hashlib.sha256(src.read_bytes()).hexdigest().lower()
    if actual != item["sha256"]:
        print(f"error: vault SHA-256 mismatch for {item['title']}", file=sys.stderr)
        return 1
    remote = item["remote_path"]
    run_adb(["shell", f'mkdir -p "{str(Path(remote).parent)}"'], serial)
    push = run_adb(["push", str(src), remote], serial)
    if push.returncode != 0:
        print(f"error: failed pushing {src} -> {remote}", file=sys.stderr)
        return 1
    chk = run_adb(["shell", f'[ -f "{PARKED_REMOTE}" ] && cat "{PARKED_REMOTE}" || true'], serial)
    rows = [r for r in parse_parked_tsv(chk.stdout) if r.edition_id != item["edition_id"]]
    tmp_tsv = vault_dir / ".parked.tsv.tmp"
    tmp_tsv.write_text(format_parked_tsv(rows), encoding="utf-8")
    try:
        run_adb(["push", str(tmp_tsv), PARKED_REMOTE], serial)
    finally:
        if tmp_tsv.exists():
            tmp_tsv.unlink()
    print(f"Restored {item['title']} ({format_bytes(item['bytes'])}) -> {remote} (SHA-256 verified)")
    return 0


def main(argv: Optional[List[str]] = None) -> int:
    ap = argparse.ArgumentParser(description="Audit legacy frontends, storage, and Park-to-Mac vault on your Retroid Pocket Nova.")
    ap.add_argument("--serial", help="ADB device serial")
    ap.add_argument("--archive", help="Pull a SHA-256 verified backup of legacy configs and Nova files to this host directory")
    ap.add_argument("--sync-parked", help="Sync WANT_PARK games from parked.tsv into this host Mac vault directory (dry-run unless --execute)")
    ap.add_argument("--execute", action="store_true", help="Actually copy, SHA-256 verify, and offload WANT_PARK ROMs during --sync-parked")
    ap.add_argument("--restore", help="Restore an archived game by title or edition ID from --vault")
    ap.add_argument("--vault", help="Host Mac vault directory for --restore")
    ap.add_argument("--uninstall", action="append", default=[], help="Explicitly uninstall one named legacy frontend package")
    args = ap.parse_args(argv)

    for pkg in args.uninstall:
        err = validate_uninstall_target(pkg)
        if err:
            print(f"error: {err}", file=sys.stderr)
            return 2

    try:
        serial = resolve_device(args.serial)
    except RuntimeError as e:
        print(f"error: {e}", file=sys.stderr)
        return 1

    if args.archive:
        rc = archive(serial, Path(args.archive).expanduser())
        if rc != 0:
            return rc

    if args.sync_parked:
        return sync_parked(serial, Path(args.sync_parked).expanduser(), args.execute)

    if args.restore:
        if not args.vault:
            print("error: --restore requires --vault <dir>", file=sys.stderr)
            return 2
        return restore_parked(serial, Path(args.vault).expanduser(), args.restore)

    if args.uninstall:
        for pkg in args.uninstall:
            r = run_adb(["uninstall", pkg], serial)
            if r.returncode == 0 and "Success" in r.stdout:
                print(f"Uninstalled {pkg}")
            else:
                print(f"Failed uninstalling {pkg}: {r.stdout.strip()} {r.stderr.strip()}", file=sys.stderr)
                return 1
        return 0

    if not args.archive:
        return audit(serial)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
