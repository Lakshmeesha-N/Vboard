"""Read-only usage report: total users + per-user word/token counts.

Reads counts only — never emails, token hashes, transcripts, or audio.
Week boundaries reuse app.services.usage_service.week_monday_ist
(Monday 00:00 Asia/Kolkata), so the "week" columns match what the
API enforces and what GET /v1/me displays.

Run from Vboard_backend (uses its .env, never prints DATABASE_URL):
    python -m scripts.usage_report [--user USR_xxx] [--csv out.csv]
"""

from __future__ import annotations

import argparse
import csv
import sys
from datetime import date
from typing import Any, Optional

from sqlalchemy import create_engine, text

from app.core.config import settings
from app.services.usage_service import week_monday_ist

PER_USER_SQL = """
SELECT u.public_id, u.plan,
       COALESCE(SUM(d.words), 0) AS words,
       COALESCE(SUM(d.audio_seconds), 0.0) AS audio_s,
       COALESCE(SUM(d.cleanups), 0) AS cleanups,
       COALESCE(SUM(d.cleanup_chars), 0) AS cleanup_chars,
       COUNT(d.day) AS active_days,
       MAX(d.day) AS last_day
FROM users u
LEFT JOIN usage_daily d ON d.user_id = u.id
    AND (:since IS NULL OR d.day >= :since)
WHERE (:who IS NULL OR u.public_id = :who)
GROUP BY u.public_id, u.plan
ORDER BY words DESC
"""


def fetch_rows(since: Optional[date], who: Optional[str]) -> list[dict[str, Any]]:
    """Return one dict per user. Only SELECTs; never prints secrets."""
    url = settings.DATABASE_URL
    if not url:
        raise SystemExit("DATABASE_URL is not set — check the backend .env")
    engine = create_engine(url, pool_pre_ping=True)
    try:
        with engine.connect() as conn:
            result = conn.execute(
                text(PER_USER_SQL), {"since": since, "who": who}
            )
            return [dict(row) for row in result.mappings()]
    finally:
        engine.dispose()


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Usage report: total users + per-user counts."
    )
    parser.add_argument("--user", default=None, help="Only this public_id")
    parser.add_argument("--csv", default=None, help="Also write rows to this CSV")
    args = parser.parse_args(argv)

    monday = week_monday_ist()
    week_rows = {r["public_id"]: r for r in fetch_rows(monday, args.user)}
    all_rows = {r["public_id"]: r for r in fetch_rows(None, args.user)}
    if set(week_rows) != set(all_rows):
        raise SystemExit("User sets diverged between queries — aborting")
    ids = sorted(all_rows, key=lambda pid: all_rows[pid]["words"], reverse=True)

    total_users = len(ids)
    week_words = sum(week_rows[pid]["words"] for pid in ids)
    week_cleanups = sum(week_rows[pid]["cleanups"] for pid in ids)
    print(f"users: {total_users} | week since {monday} (Mon IST)")
    print(f"week words total: {week_words} | week cleanups total: {week_cleanups}")
    print()
    header = (
        "public_id | plan | week_words | week_audio_s | week_cleanups | "
        "total_words | total_cleanups | active_days | last_day"
    )
    print(header)
    out_rows = []
    for pid in ids:
        w, a = week_rows[pid], all_rows[pid]
        line = (
            f"{pid} | {w['plan']} | {w['words']} | "
            f"{float(w['audio_s']):.1f} | {w['cleanups']} | "
            f"{a['words']} | {a['cleanups']} | "
            f"{a['active_days']} | {a['last_day']}"
        )
        print(line)
        out_rows.append(
            {
                "public_id": pid,
                "plan": w["plan"],
                "week_words": w["words"],
                "week_audio_s": round(float(w["audio_s"]), 1),
                "week_cleanups": w["cleanups"],
                "total_words": a["words"],
                "total_cleanups": a["cleanups"],
                "active_days": a["active_days"],
                "last_day": a["last_day"],
            }
        )
    if args.csv:
        with open(args.csv, "w", newline="", encoding="utf-8") as fh:
            writer = csv.DictWriter(fh, fieldnames=list(out_rows[0].keys()))
            writer.writeheader()
            writer.writerows(out_rows)
        print(f"\nwrote {len(out_rows)} rows to {args.csv}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
