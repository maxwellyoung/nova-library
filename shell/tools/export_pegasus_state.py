#!/usr/bin/env python3
"""Turn the Pegasus build's state into Nova's import files (read-only on the inputs).

  export_pegasus_state.py stats.db personal-library.json OUTDIR
writes OUTDIR/import/pegasus-plays.tsv (path, start seconds, duration seconds) and OUTDIR/pins.txt
(one edition id per line). Nova imports the TSV once on its next start and renames it.
"""
import json
import os
import sqlite3
import sys


def main(stats, theme, out):
    os.makedirs(os.path.join(out, "import"), exist_ok=True)
    con = sqlite3.connect(f"file:{stats}?mode=ro", uri=True)
    rows = con.execute("select p.path, s.start_time, s.duration from plays s join paths p on p.id = s.path_id "
                       "order by s.start_time").fetchall()
    with open(os.path.join(out, "import", "pegasus-plays.tsv"), "w", encoding="utf-8") as f:
        for path, start, dur in rows:
            if "\t" in path or "\n" in path:
                continue
            f.write(f"{path}\t{int(start)}\t{int(dur)}\n")
    pins = json.load(open(theme, encoding="utf-8")).get("pins") or []
    with open(os.path.join(out, "pins.txt"), "w", encoding="utf-8") as f:
        f.writelines(p + "\n" for p in pins if isinstance(p, str) and p)
    print(f"{len(rows)} plays, {len(pins)} pins -> {out}")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
