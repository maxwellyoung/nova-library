import unittest
from tools import nova_bench, nova_hotkeys, nova_sync, nova_tidy


class NovaSyncTests(unittest.TestCase):
    def test_sanitize_and_candidates(self) -> None:
        cands = nova_sync.candidate_thumbnail_names("Metal Gear Solid (USA) (Disc 1) [!]")
        self.assertIn("Metal Gear Solid (USA) (Disc 1)", cands)
        self.assertIn("Metal Gear Solid (USA)", cands)
        self.assertEqual(nova_sync.sanitize_libretro_name("Tom & Jerry: Chase*"), "Tom _ Jerry_ Chase_")

    def test_console_coverage_matches_autoscan(self) -> None:
        ids = {c.sys_id for c in nova_sync.CONSOLES}
        for req in ("snes", "nes", "n64", "gc", "wii", "gb", "gbc", "gba", "nds", "psx", "ps2", "psp", "dreamcast", "megadrive"):
            self.assertIn(req, ids)


class NovaBenchTests(unittest.TestCase):
    def test_parse_start_total_time(self) -> None:
        sample = "Status: ok\nLaunchState: COLD\nActivity: info.maxwellyoung.nova/.MainActivity\nTotalTime: 110\nWaitTime: 112\nComplete"
        self.assertEqual(nova_bench.parse_start_total_time(sample), 110)
        self.assertIsNone(nova_bench.parse_start_total_time("Error: Activity not started"))

    def test_parse_gfxinfo(self) -> None:
        sample = (
            "Total frames rendered: 462\n"
            "Janky frames: 0 (0.00%)\n"
            "50th percentile: 4ms\n"
            "90th percentile: 6ms\n"
            "95th percentile: 7ms\n"
            "99th percentile: 9ms\n"
        )
        m = nova_bench.parse_gfxinfo(sample)
        self.assertEqual(m.total_frames, 462)
        self.assertEqual(m.janky_frames, 0)
        self.assertEqual(m.p50_ms, 4.0)
        self.assertEqual(m.p99_ms, 9.0)

    def test_parse_meminfo_pss(self) -> None:
        self.assertEqual(nova_bench.parse_meminfo_pss_kb("  TOTAL PSS:    34210    TOTAL RSS: 88120"), 34210)
        self.assertEqual(nova_bench.parse_meminfo_pss_kb("    TOTAL    29104    12000"), 29104)

    def test_format_markdown(self) -> None:
        md = nova_bench.format_markdown(
            {"model": "Retroid Pocket Nova", "android": "13", "display": "1280x960"},
            [
                {
                    "name": "Nova Shell",
                    "apk_bytes": 135724,
                    "cold_start_ms_median": 112,
                    "cold_return_ms": 110,
                    "gfx": {"total_frames": 462, "janky_frames": 0, "p99_ms": 9.0},
                    "ram_pss_mb": 33.4,
                }
            ],
        )
        self.assertIn("Nova Shell", md)
        self.assertIn("0 / 462", md)
        self.assertIn("110 ms", md)


class NovaHotkeysTests(unittest.TestCase):
    def test_retroarch_patch_preserves_unrelated_and_is_idempotent(self) -> None:
        orig = (
            'video_driver = "vulkan"\n'
            'input_enable_hotkey_btn = "nul"\n'
            'input_save_state_btn = "2"\n'
            '# keep my comment\n'
        )
        patched = nova_hotkeys.patch_retroarch_cfg(orig, nova_hotkeys.RETROARCH_PATCH)
        self.assertIn('video_driver = "vulkan"\n', patched)
        self.assertIn('# keep my comment\n', patched)
        self.assertIn('input_enable_hotkey_btn = "109"\n', patched)
        self.assertIn('input_save_state_btn = "103"\n', patched)
        self.assertIn('savestate_thumbnail_enable = "true"\n', patched)
        self.assertIn('savestate_auto_load = "false"\n', patched)
        self.assertEqual(nova_hotkeys.patch_retroarch_cfg(patched, nova_hotkeys.RETROARCH_PATCH), patched)

    def test_ini_section_patch_preserves_other_sections_and_creates_missing(self) -> None:
        orig = "[Main]\nTheme = Dark\n\n[Hotkeys]\nSaveSelectedSaveState = Old\nOtherKey = KeepMe\n\n[Pad1]\nUp = DPadUp\n"
        patched = nova_hotkeys.patch_ini_section(orig, "Hotkeys", nova_hotkeys.DUCKSTATION_HOTKEYS)
        self.assertIn("Theme = Dark\n", patched)
        self.assertIn("OtherKey = KeepMe\n", patched)
        self.assertIn("Up = DPadUp\n", patched)
        self.assertIn("SaveSelectedSaveState = Controller0/Back & Controller0/RightShoulder\n", patched)
        self.assertIn("PowerOff = Controller0/Back & Controller0/Start\n", patched)
        self.assertEqual(nova_hotkeys.patch_ini_section(patched, "Hotkeys", nova_hotkeys.DUCKSTATION_HOTKEYS), patched)

        no_sec = "[Main]\nFoo = Bar\n"
        added = nova_hotkeys.patch_ini_section(no_sec, "Hotkeys", nova_hotkeys.NETHERSX2_HOTKEYS)
        self.assertIn("[Hotkeys]\n", added)
        self.assertIn("SaveStateToSlot = Pad1/Back & Pad1/RightShoulder\n", added)


class NovaTidyTests(unittest.TestCase):
    def test_parsers_and_uninstall_guard(self) -> None:
        df = "Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/fuse 115000000 64000000 51000000 56% /storage/emulated\n"
        self.assertEqual(nova_tidy.parse_df_kib(df), (115000000 * 1024, 64000000 * 1024, 51000000 * 1024))
        self.assertEqual(nova_tidy.parse_du_kib("20480\t/sdcard/ES-DE\n"), 20480 * 1024)
        self.assertEqual(nova_tidy.parse_apk_path("package:/data/app/org.es_de.frontend/base.apk\n"), "/data/app/org.es_de.frontend/base.apk")
        self.assertIsNotNone(nova_tidy.validate_uninstall_target(nova_tidy.NOVA_PACKAGE))
        self.assertIsNotNone(nova_tidy.validate_uninstall_target("com.android.systemui"))
        self.assertIsNone(nova_tidy.validate_uninstall_target("org.es_de.frontend"))

    def test_parked_tsv_roundtrip_and_safe_relpath(self) -> None:
        raw = "# edition_id\tfile_path\ttitle\tbytes\tstate\nps2:ssx3\t/sdcard/ROMs/ps2/SSX 3.chd\tSSX 3\t1800000000\tWANT_PARK\n"
        rows = nova_tidy.parse_parked_tsv(raw)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0].title, "SSX 3")
        self.assertEqual(rows[0].state, "WANT_PARK")
        self.assertEqual(nova_tidy.format_parked_tsv(rows), raw)
        self.assertEqual(str(nova_tidy.safe_vault_relpath("/sdcard/ROMs/ps2/SSX 3.chd")), "ROMs/ps2/SSX 3.chd")
        self.assertEqual(str(nova_tidy.safe_vault_relpath("/sdcard/../../etc/passwd")), "etc/passwd")


if __name__ == "__main__":
    unittest.main()
