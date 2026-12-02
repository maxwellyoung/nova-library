#!/usr/bin/env python3
"""
Nova Sync: Zero-friction box art, in-game snapshot, and emulator readiness sync for Nova Shell.

Connects to an Android handheld over ADB (zero network permissions needed inside nova.apk),
reads /sdcard/ROMs across all 14 AutoScan consoles, checks installed emulators, fetches missing
official box arts and in-game snapshots from libretro-thumbnails, and pushes them straight into
/sdcard/ES-DE/downloaded_media/<sys>/{covers,screenshots}/ where Nova Shell discovers them.

Usage:
  python3 tools/nova_sync.py                 # Sync art + snaps to connected handheld
  python3 tools/nova_sync.py --dry-run       # Audit ROMs, art, and emulators without writing
  python3 tools/nova_sync.py --grant-storage # Also grant MANAGE_EXTERNAL_STORAGE to Nova
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

NOVA_PKG = "info.maxwellyoung.nova"
LIBRETRO_BASE = "https://raw.githubusercontent.com/libretro-thumbnails/{repo}/master/{kind}/{name}.png"


@dataclass(frozen=True)
class ConsoleSpec:
    sys_id: str
    label: str
    folders: Tuple[str, ...]
    exts: Tuple[str, ...]
    libretro_repo: str
    emulator_pkgs: Tuple[str, ...]


CONSOLES: Tuple[ConsoleSpec, ...] = (
    ConsoleSpec("snes", "Super Nintendo", ("snes", "sfc"), ("sfc", "smc", "zip", "7z"), "Nintendo_-_Super_Nintendo_Entertainment_System", ("com.retroarch.aarch64",)),
    ConsoleSpec("nes", "Nintendo Entertainment System", ("nes", "fc"), ("nes", "zip", "7z"), "Nintendo_-_Nintendo_Entertainment_System", ("com.retroarch.aarch64",)),
    ConsoleSpec("n64", "Nintendo 64", ("n64",), ("z64", "n64", "v64", "zip", "7z"), "Nintendo_-_Nintendo_64", ("com.retroarch.aarch64",)),
    ConsoleSpec("gc", "Nintendo GameCube", ("gc", "gamecube", "ngc"), ("rvz", "iso", "ciso", "gcz", "gcm"), "Nintendo_-_GameCube", ("org.dolphinemu.dolphinemu",)),
    ConsoleSpec("wii", "Nintendo Wii", ("wii",), ("rvz", "wbfs", "iso", "gcz"), "Nintendo_-_Wii", ("org.dolphinemu.dolphinemu",)),
    ConsoleSpec("gb", "Nintendo Game Boy", ("gb", "gameboy"), ("gb", "zip", "7z"), "Nintendo_-_Game_Boy", ("com.retroarch.aarch64",)),
    ConsoleSpec("gbc", "Nintendo Game Boy Color", ("gbc",), ("gbc", "zip", "7z"), "Nintendo_-_Game_Boy_Color", ("com.retroarch.aarch64",)),
    ConsoleSpec("gba", "Nintendo Game Boy Advance", ("gba",), ("gba", "zip", "7z"), "Nintendo_-_Game_Boy_Advance", ("com.retroarch.aarch64",)),
    ConsoleSpec("nds", "Nintendo DS", ("nds", "ds"), ("nds", "zip", "7z"), "Nintendo_-_Nintendo_DS", ("me.magnum.melonds", "com.retroarch.aarch64")),
    ConsoleSpec("psx", "Sony PlayStation", ("psx", "ps1", "playstation"), ("chd", "m3u", "cue", "pbp", "iso"), "Sony_-_PlayStation", ("com.github.stenzek.duckstation", "com.retroarch.aarch64")),
    ConsoleSpec("ps2", "Sony PlayStation 2", ("ps2", "playstation2"), ("chd", "iso", "cso", "gz"), "Sony_-_PlayStation_2", ("xyz.aethersx2.android",)),
    ConsoleSpec("psp", "Sony PlayStation Portable", ("psp",), ("chd", "iso", "cso"), "Sony_-_PlayStation_Portable", ("org.ppsspp.ppsspp",)),
    ConsoleSpec("dreamcast", "Sega Dreamcast", ("dreamcast", "dc"), ("chd", "gdi", "cdi"), "Sega_-_Dreamcast", ("com.retroarch.aarch64",)),
    ConsoleSpec("megadrive", "Sega Genesis / Mega Drive", ("megadrive", "genesis", "md"), ("md", "bin", "gen", "zip", "7z"), "Sega_-_Mega_Drive_-_Genesis", ("com.retroarch.aarch64",)),
)


def sanitize_libretro_name(stem: str) -> str:
    """Libretro thumbnail filenames replace &*/:`<>?\\|\" with underscore."""
    return re.sub(r'[&*/:`<>?\\|"]', "_", stem).strip()


def candidate_thumbnail_names(rom_stem: str) -> List[str]:
    """Generate clean libretro thumbnail name candidates from a ROM basename."""
    out: List[str] = []

    def add(v: str) -> None:
        v = sanitize_libretro_name(v)
        if v and v not in out:
            out.append(v)

    add(rom_stem)
    # Strip trailing brackets like [!], [b1], (Rev 1), (Disc 1)
    no_brackets = re.sub(r"\s*\[[^\]]*\]", "", rom_stem).strip()
    add(no_brackets)
    no_disc = re.sub(r"\s*\(Disc\s*\d+[^)]*\)", "", no_brackets, flags=re.IGNORECASE).strip()
    add(no_disc)
    no_rev = re.sub(r"\s*\((?:Rev|v)\s*[^)]*\)", "", no_disc, flags=re.IGNORECASE).strip()
    add(no_rev)
    # Bare title + common regional defaults
    bare = re.sub(r"\s*\([^)]*\)", "", no_rev).strip()
    if bare:
        add(f"{bare} (USA)")
        add(f"{bare} (USA, Europe)")
        add(f"{bare} (Japan, USA)")
        add(f"{bare} (World)")
    return out


def fetch_libretro_image(repo: str, kind: str, rom_stem: str, timeout: float = 8.0) -> Optional[Tuple[bytes, str]]:
    """Fetch a PNG from libretro-thumbnails, resolving tiny git-symlink text files cleanly."""
    for name in candidate_thumbnail_names(rom_stem):
        url = LIBRETRO_BASE.format(
            repo=urllib.parse.quote(repo, safe=""),
            kind=kind,
            name=urllib.parse.quote(name, safe=""),
        )
        req = urllib.request.Request(url, headers={"User-Agent": "nova-sync/0.1"})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                data = resp.read()
                if data.startswith(b"\x89PNG"):
                    return data, name
                # GitHub raw serves git symlinks as a tiny filename string (<200 bytes)
                if len(data) < 200 and data.strip().endswith(b".png"):
                    target_stem = data.decode("utf-8", errors="ignore").strip()[:-4]
                    target_url = LIBRETRO_BASE.format(
                        repo=urllib.parse.quote(repo, safe=""),
                        kind=kind,
                        name=urllib.parse.quote(target_stem, safe=""),
                    )
                    with urllib.request.urlopen(urllib.request.Request(target_url, headers={"User-Agent": "nova-sync/0.1"}), timeout=timeout) as resp2:
                        data2 = resp2.read()
                        if data2.startswith(b"\x89PNG"):
                            return data2, target_stem
        except (urllib.error.URLError, TimeoutError, OSError):
            continue
    return None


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
    devices = []
    for line in res.stdout.splitlines()[1:]:
        parts = line.strip().split()
        if len(parts) >= 2 and parts[1] == "device":
            devices.append(parts[0])
    if serial:
        if serial not in devices:
            raise SystemExit(f"nova-sync: device {serial!r} not found (connected: {devices})")
        return serial
    if not devices:
        raise SystemExit("nova-sync: no ADB device connected. Plug in your handheld with a data cable and unlock it.")
    return devices[0]


def list_remote_files(serial: str, remote_dir: str) -> List[str]:
    out = adb_shell(serial, f'ls -1 "{remote_dir}" 2>/dev/null')
    return [line.strip() for line in out.splitlines() if line.strip()]


def main(argv: Optional[Sequence[str]] = None) -> int:
    ap = argparse.ArgumentParser(description="Sync official box art & snapshots to a Nova Shell Android handheld over ADB.")
    ap.add_argument("--serial", help="ADB device serial")
    ap.add_argument("--rom-root", default="/sdcard/ROMs", help="ROM root folder on device (default: /sdcard/ROMs)")
    ap.add_argument("--media-root", default="/sdcard/ES-DE/downloaded_media", help="Media output folder on device")
    ap.add_argument("--dry-run", action="store_true", help="Report missing art & emulator status without downloading/pushing")
    ap.add_argument("--grant-storage", action="store_true", help="Grant MANAGE_EXTERNAL_STORAGE to Nova Shell via appops")
    ap.add_argument("--skip-snaps", action="store_true", help="Sync box covers only (skip in-game screenshots)")
    args = ap.parse_args(argv)

    serial = require_device(args.serial)
    model = adb_shell(serial, "getprop ro.product.model") or serial
    print(f"Nova Sync connected to {model} ({serial})")

    if args.grant_storage and not args.dry_run:
        subprocess.run(adb_cmd(serial, "shell", f"appops set {NOVA_PKG} MANAGE_EXTERNAL_STORAGE allow"), check=False)
        print(f"  Granted MANAGE_EXTERNAL_STORAGE to {NOVA_PKG}")

    pkg_raw = adb_shell(serial, "pm list packages")
    installed = {line.replace("package:", "").strip() for line in pkg_raw.splitlines() if line.startswith("package:")}
    print(f"  Nova Shell installed: {'yes' if NOVA_PKG in installed else 'NO (run adb install -r shell/outputs/nova.apk)'}")

    total_roms = 0
    covers_pushed = 0
    snaps_pushed = 0
    missing_art: List[str] = []

    with tempfile.TemporaryDirectory(prefix="nova-sync-") as tmp:
        tmp_path = Path(tmp)
        for spec in CONSOLES:
            rom_dir = None
            rom_files: List[str] = []
            for folder in spec.folders:
                cand = f"{args.rom_root}/{folder}"
                files = list_remote_files(serial, cand)
                matched = [f for f in files if Path(f).suffix.lower().lstrip(".") in spec.exts]
                if matched:
                    rom_dir = cand
                    rom_files = sorted(matched)
                    break
            if not rom_files:
                continue

            emu_ok = any(p in installed for p in spec.emulator_pkgs)
            print(f"\n[{spec.sys_id}] {spec.label} ({len(rom_files)} ROMs in {rom_dir}) - emulator: {'ready' if emu_ok else 'MISSING (' + ', '.join(spec.emulator_pkgs) + ')'}")

            cover_dir = f"{args.media_root}/{spec.sys_id}/covers"
            snap_dir = f"{args.media_root}/{spec.sys_id}/screenshots"
            existing_covers = {Path(f).stem.lower() for f in list_remote_files(serial, cover_dir)}
            existing_snaps = {Path(f).stem.lower() for f in list_remote_files(serial, snap_dir)}

            if not args.dry_run:
                adb_shell(serial, f'mkdir -p "{cover_dir}" "{snap_dir}"')

            for rf in rom_files:
                total_roms += 1
                stem = Path(rf).stem
                need_cover = stem.lower() not in existing_covers
                need_snap = (not args.skip_snaps) and (stem.lower() not in existing_snaps)

                if not need_cover and not need_snap:
                    continue

                if args.dry_run:
                    print(f"  [dry-run] {stem}: missing {', '.join(k for k, v in (('cover', need_cover), ('snap', need_snap)) if v)}")
                    continue

                if need_cover:
                    res = fetch_libretro_image(spec.libretro_repo, "Named_Boxarts", stem)
                    if res:
                        raw, matched_name = res
                        local = tmp_path / f"{stem}.png"
                        local.write_bytes(raw)
                        subprocess.run(adb_cmd(serial, "push", str(local), f"{cover_dir}/{stem}.png"), capture_output=True, check=True)
                        covers_pushed += 1
                        print(f"  + cover: {stem} <- {matched_name}")
                    else:
                        missing_art.append(f"{spec.sys_id}/{stem}")
                        print(f"  ! cover not found: {stem}")

                if need_snap:
                    res = fetch_libretro_image(spec.libretro_repo, "Named_Snaps", stem)
                    if res:
                        raw, matched_name = res
                        local = tmp_path / f"{stem}.snap.png"
                        local.write_bytes(raw)
                        subprocess.run(adb_cmd(serial, "push", str(local), f"{snap_dir}/{stem}.png"), capture_output=True, check=True)
                        snaps_pushed += 1
                        print(f"  + snap:  {stem} <- {matched_name}")

    print("\nSummary:")
    print(f"  ROMs scanned:  {total_roms}")
    print(f"  Covers synced: {covers_pushed}")
    print(f"  Snaps synced:  {snaps_pushed}")
    if missing_art:
        print(f"  Unmatched art ({len(missing_art)}): {', '.join(missing_art[:10])}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
