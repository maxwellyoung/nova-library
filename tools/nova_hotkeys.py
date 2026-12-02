#!/usr/bin/env python3
"""
Nova Hotkeys: unified, implicit, abstracted Retroid Pocket Nova hotkey synchroniser.

Applies one consistent Select-modifier hotkey chord across RetroArch, DuckStation,
NetherSX2, and PPSSPP so save states, load states, fast forward, rewind, screenshots,
and clean exit back to Nova share identical muscle memory across every emulator.

Safety rules:
  - Read-only preview (--dry-run) by default; never writes without --apply.
  - Preserves all unrelated emulator settings, comments, and gameplay controls.
  - Saves exact byte-for-byte backups with SHA-256 hashes before modifying any file.
  - Supports --revert to restore exact original configs.

Usage:
  python3 tools/nova_hotkeys.py                       # preview diff against connected Nova
  python3 tools/nova_hotkeys.py --apply --backup-dir ~/nova-hotkey-backups
  python3 tools/nova_hotkeys.py --revert --backup-dir ~/nova-hotkey-backups/<stamp>
"""

from __future__ import annotations

import argparse
import difflib
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Tuple


# Retroid Pocket Nova (Xbox Wireless Controller mode) Android keycodes:
# Select=109, Start=108, L1=102, R1=103, L2=104, R2=105, X=99, Y=100
RETROARCH_PATCH: Dict[str, str] = {
    "input_enable_hotkey_btn": "109",
    "input_save_state_btn": "103",
    "input_load_state_btn": "102",
    "input_hold_fast_forward_btn": "105",
    "input_rewind_btn": "104",
    "input_menu_toggle_btn": "99",
    "input_screenshot_btn": "100",
    "input_exit_emulator_btn": "108",
    "input_hotkey_block_delay": "5",
    "savestate_thumbnail_enable": "true",
    "autosave_interval": "30",
    "savestate_auto_save": "true",
    "savestate_auto_load": "false",
}

DUCKSTATION_HOTKEYS: Dict[str, str] = {
    "SaveSelectedSaveState": "Controller0/Back & Controller0/RightShoulder",
    "LoadSelectedSaveState": "Controller0/Back & Controller0/LeftShoulder",
    "HoldFastForward": "Controller0/Back & Controller0/+RightTrigger",
    "Rewind": "Controller0/Back & Controller0/+LeftTrigger",
    "OpenPauseMenu": "Controller0/Back & Controller0/X",
    "Screenshot": "Controller0/Back & Controller0/Y",
    "PowerOff": "Controller0/Back & Controller0/Start",
}

NETHERSX2_HOTKEYS: Dict[str, str] = {
    "SaveStateToSlot": "Pad1/Back & Pad1/RightShoulder",
    "LoadStateFromSlot": "Pad1/Back & Pad1/LeftShoulder",
    "HoldTurbo": "Pad1/Back & Pad1/+RightTrigger",
    "OpenPauseMenu": "Pad1/Back & Pad1/X",
    "Screenshot": "Pad1/Back & Pad1/Y",
    "ShutdownVM": "Pad1/Back & Pad1/Start",
}

PPSSPP_CONTROLS: Dict[str, str] = {
    "Save State": "10-109:10-103",
    "Load State": "10-109:10-102",
    "SpeedToggle": "10-109:10-105",
    "Rewind": "10-109:10-104",
    "Pause": "10-109:10-99",
    "Screenshot": "10-109:10-100",
}


@dataclass(frozen=True)
class TargetSpec:
    emulator: str
    fmt: str  # "retroarch" | "ini"
    section: str
    candidates: Tuple[str, ...]
    patch: Dict[str, str]


TARGETS: Tuple[TargetSpec, ...] = (
    TargetSpec(
        emulator="RetroArch",
        fmt="retroarch",
        section="",
        candidates=(
            "/sdcard/Android/data/com.retroarch.aarch64/files/retroarch.cfg",
            "/sdcard/RetroArch/retroarch.cfg",
            "/sdcard/Android/data/com.retroarch/files/retroarch.cfg",
        ),
        patch=RETROARCH_PATCH,
    ),
    TargetSpec(
        emulator="DuckStation",
        fmt="ini",
        section="Hotkeys",
        candidates=(
            "/sdcard/Android/data/com.github.stenzek.duckstation/files/settings.ini",
        ),
        patch=DUCKSTATION_HOTKEYS,
    ),
    TargetSpec(
        emulator="NetherSX2",
        fmt="ini",
        section="Hotkeys",
        candidates=(
            "/sdcard/Android/data/xyz.aethersx2.android/files/inis/PCSX2.ini",
            "/sdcard/Android/data/xyz.aethersx2.android/files/PCSX2.ini",
        ),
        patch=NETHERSX2_HOTKEYS,
    ),
    TargetSpec(
        emulator="PPSSPP",
        fmt="ini",
        section="ControlMapping",
        candidates=(
            "/sdcard/PSP/SYSTEM/controls.ini",
            "/sdcard/Android/data/org.ppsspp.ppsspp/files/PSP/SYSTEM/controls.ini",
            "/sdcard/Android/data/org.ppsspp.ppssppgold/files/PSP/SYSTEM/controls.ini",
        ),
        patch=PPSSPP_CONTROLS,
    ),
)


def patch_retroarch_cfg(content: str, updates: Dict[str, str]) -> str:
    """Minimal key-preserving patch for flat retroarch.cfg key = \"value\" files."""
    lines = content.splitlines(keepends=True)
    seen = set()
    out: List[str] = []
    key_re = re.compile(r"^(\s*)([A-Za-z0-9_]+)(\s*=\s*).*$")
    for line in lines:
        m = key_re.match(line)
        if m and m.group(2) in updates:
            key = m.group(2)
            nl = "\r\n" if line.endswith("\r\n") else "\n"
            out.append(f'{m.group(1)}{key} = "{updates[key]}"{nl}')
            seen.add(key)
        else:
            out.append(line)
    missing = [k for k in updates if k not in seen]
    if missing:
        if out and not out[-1].endswith("\n"):
            out[-1] = out[-1] + "\n"
        for k in missing:
            out.append(f'{k} = "{updates[k]}"\n')
    return "".join(out)


def patch_ini_section(content: str, section: str, updates: Dict[str, str]) -> str:
    """Minimal section-scoped INI patch preserving comments, ordering, and other sections."""
    lines = content.splitlines(keepends=True)
    sec_re = re.compile(r"^\s*\[([^\]]+)\]\s*$")
    kv_re = re.compile(r"^(\s*)([^#;=\[\]]+?)(\s*=\s*).*$")

    out: List[str] = []
    in_target = False
    found_section = False
    seen = set()

    def flush_missing() -> None:
        missing = [k for k in updates if k not in seen]
        if missing:
            if out and not out[-1].endswith("\n"):
                out[-1] = out[-1] + "\n"
            for k in missing:
                out.append(f"{k} = {updates[k]}\n")
                seen.add(k)

    for line in lines:
        sm = sec_re.match(line)
        if sm:
            if in_target:
                flush_missing()
            in_target = sm.group(1).strip() == section
            if in_target:
                found_section = True
            out.append(line)
            continue

        if in_target:
            km = kv_re.match(line)
            if km:
                key = km.group(2).strip()
                if key in updates:
                    nl = "\r\n" if line.endswith("\r\n") else "\n"
                    out.append(f"{km.group(1)}{key} = {updates[key]}{nl}")
                    seen.add(key)
                    continue
        out.append(line)

    if in_target:
        flush_missing()
    elif not found_section:
        if out and not out[-1].endswith("\n"):
            out[-1] = out[-1] + "\n"
        if out and out[-1].strip():
            out.append("\n")
        out.append(f"[{section}]\n")
        for k, v in updates.items():
            out.append(f"{k} = {v}\n")

    return "".join(out)


def apply_patch(spec: TargetSpec, content: str) -> str:
    if spec.fmt == "retroarch":
        return patch_retroarch_cfg(content, spec.patch)
    return patch_ini_section(content, spec.section, spec.patch)


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def run_adb(args: List[str], serial: Optional[str] = None) -> subprocess.CompletedProcess:
    cmd = ["adb"]
    if serial:
        cmd += ["-s", serial]
    cmd += args
    return subprocess.run(cmd, capture_output=True, text=True, check=False)


def adb_file_exists(remote: str, serial: Optional[str]) -> bool:
    r = run_adb(["shell", f'[ -f "{remote}" ] && echo YES || echo NO'], serial)
    return r.returncode == 0 and r.stdout.strip() == "YES"


def adb_read_file(remote: str, serial: Optional[str]) -> Optional[bytes]:
    with tempfile.NamedTemporaryFile(delete=False) as tf:
        tmp = tf.name
    try:
        r = run_adb(["pull", remote, tmp], serial)
        if r.returncode != 0:
            return None
        return Path(tmp).read_bytes()
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def adb_write_file(remote: str, data: bytes, serial: Optional[str]) -> bool:
    with tempfile.NamedTemporaryFile(delete=False) as tf:
        tf.write(data)
        tmp = tf.name
    try:
        r = run_adb(["push", tmp, remote], serial)
        return r.returncode == 0
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def resolve_device(serial: Optional[str]) -> str:
    r = run_adb(["devices"])
    if r.returncode != 0:
        raise RuntimeError("adb not available")
    found = []
    for line in r.stdout.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            found.append(parts[0])
    if serial:
        if serial not in found:
            raise RuntimeError(f"device {serial} not connected")
        return serial
    if not found:
        raise RuntimeError("no ADB device connected; plug in your Nova in File Transfer mode")
    if len(found) > 1:
        raise RuntimeError(f"multiple ADB devices connected ({', '.join(found)}); pass --serial")
    return found[0]


def do_revert(backup_dir: Path, serial: str) -> int:
    manifest_path = backup_dir / "manifest.json"
    if not manifest_path.is_file():
        print(f"error: no manifest.json in {backup_dir}", file=sys.stderr)
        return 1
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    restored = 0
    for item in manifest.get("files", []):
        src = backup_dir / item["backup_file"]
        raw = src.read_bytes()
        if sha256_bytes(raw) != item["original_sha256"]:
            print(f"error: backup hash mismatch for {item['emulator']} ({src})", file=sys.stderr)
            return 1
        if not adb_write_file(item["remote_path"], raw, serial):
            print(f"error: failed pushing original {item['remote_path']}", file=sys.stderr)
            return 1
        print(f"  reverted {item['emulator']}: {item['remote_path']}")
        restored += 1
    print(f"Reverted {restored} emulator config(s) cleanly.")
    return 0


def main(argv: Optional[List[str]] = None) -> int:
    ap = argparse.ArgumentParser(description="Apply Nova's unified Select-chord hotkeys across installed emulators.")
    ap.add_argument("--serial", help="ADB device serial (auto-detected when single device connected)")
    ap.add_argument("--apply", action="store_true", help="Write patched configs to device (requires --backup-dir)")
    ap.add_argument("--revert", action="store_true", help="Restore original configs from --backup-dir")
    ap.add_argument("--backup-dir", help="Local private directory for timestamped backups or revert source")
    ap.add_argument("--print-contract", action="store_true", help="Print the unified Select-chord table and exit")
    args = ap.parse_args(argv)

    if args.print_contract:
        print("Nova Unified Select-Chord Hotkeys (Retroid Pocket Nova):")
        print("  Select + R1    -> Save state (+ thumbnail for L2 flip)")
        print("  Select + L1    -> Load state")
        print("  Select + R2    -> Fast forward (hold)")
        print("  Select + L2    -> Rewind (supported cores)")
        print("  Select + X     -> Emulator quick menu")
        print("  Select + Y     -> Screenshot (discovered by L2 flip)")
        print("  Select + Start -> Quit cleanly back to Nova")
        return 0

    try:
        serial = resolve_device(args.serial)
    except RuntimeError as e:
        print(f"error: {e}", file=sys.stderr)
        return 1

    if args.revert:
        if not args.backup_dir:
            print("error: --revert requires --backup-dir pointing to a backup run directory", file=sys.stderr)
            return 1
        return do_revert(Path(args.backup_dir).expanduser(), serial)

    if args.apply and not args.backup_dir:
        print("error: --apply requires --backup-dir so exact original configs are backed up first", file=sys.stderr)
        return 1

    model = run_adb(["shell", "getprop", "ro.product.model"], serial).stdout.strip() or "Android handheld"
    mode = "APPLY" if args.apply else "DRY-RUN (preview only)"
    print(f"Nova Hotkeys [{mode}] on {model} ({serial})\n")

    run_backup_dir: Optional[Path] = None
    manifest_entries: List[Dict[str, str]] = []
    if args.apply:
        stamp = time.strftime("%Y%m%d-%H%M%S")
        run_backup_dir = Path(args.backup_dir).expanduser() / f"nova-hotkeys-{stamp}"
        run_backup_dir.mkdir(parents=True, exist_ok=True)
        os.chmod(run_backup_dir, 0o700)

    changed_count = 0
    for spec in TARGETS:
        found_path = None
        for cand in spec.candidates:
            if adb_file_exists(cand, serial):
                found_path = cand
                break
        if not found_path:
            print(f"[{spec.emulator}] not found (checked {len(spec.candidates)} path(s)) - skipped")
            continue

        raw = adb_read_file(found_path, serial)
        if raw is None:
            print(f"[{spec.emulator}] unreadable at {found_path} - skipped")
            continue

        orig_text = raw.decode("utf-8", errors="replace")
        new_text = apply_patch(spec, orig_text)
        if new_text == orig_text:
            print(f"[{spec.emulator}] already matches Nova hotkey contract ({found_path})")
            continue

        changed_count += 1
        print(f"[{spec.emulator}] {found_path}")
        diff = difflib.unified_diff(
            orig_text.splitlines(),
            new_text.splitlines(),
            fromfile="before",
            tofile="after",
            lineterm="",
            n=1,
        )
        for dline in diff:
            print("  " + dline)

        if args.apply and run_backup_dir is not None:
            bname = f"{spec.emulator.lower()}-{Path(found_path).name}"
            (run_backup_dir / bname).write_bytes(raw)
            new_bytes = new_text.encode("utf-8")
            if not adb_write_file(found_path, new_bytes, serial):
                print(f"  ERROR: failed writing {found_path}", file=sys.stderr)
                return 1
            manifest_entries.append({
                "emulator": spec.emulator,
                "remote_path": found_path,
                "backup_file": bname,
                "original_sha256": sha256_bytes(raw),
                "patched_sha256": sha256_bytes(new_bytes),
            })
            print(f"  APPLIED (backup saved to {run_backup_dir / bname})")

    if args.apply and run_backup_dir is not None:
        manifest = {"device_model": model, "timestamp": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "files": manifest_entries}
        (run_backup_dir / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
        print(f"\nSaved reversible backup manifest: {run_backup_dir / 'manifest.json'}")
    elif changed_count > 0:
        print(f"\nPreview complete ({changed_count} emulator config(s) would change). Re-run with --apply --backup-dir <dir> to apply.")
    else:
        print("\nAll detected emulator configs already match.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
