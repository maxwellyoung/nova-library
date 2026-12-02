import unittest
from tools import nova_bench, nova_sync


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


if __name__ == "__main__":
    unittest.main()
