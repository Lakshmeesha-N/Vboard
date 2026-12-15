"""Export feedback list to a local CSV (admin use only).

Writes public_id,email,plan to a local file. Prints only the row COUNT
here — never the addresses themselves, so they stay out of chat/logs.
Do NOT commit the CSV.

Run from Vboard_backend:
    .venv/Scripts/python.exe scripts/export_feedback_list.py
"""

from __future__ import annotations

import csv

from dotenv import dotenv_values
from sqlalchemy import create_engine, text

SQL = """
SELECT u.public_id, u.email, u.plan, MAX(d.day) AS last_active
FROM users u
LEFT JOIN usage_daily d ON d.user_id = u.id
WHERE u.deleted_at IS NULL AND u.email IS NOT NULL
GROUP BY u.public_id, u.email, u.plan
ORDER BY last_active DESC NULLS LAST
"""


def main() -> int:
    url = dotenv_values(".env").get("DATABASE_URL")
    if not url:
        print("DATABASE_URL is not set — check the backend .env")
        return 1
    out = "feedback_list.csv"
    engine = create_engine(url, pool_pre_ping=True, connect_args={"connect_timeout": 10})
    try:
        with engine.connect() as conn:
            rows = conn.execute(text(SQL)).mappings().all()
        with open(out, "w", newline="", encoding="utf-8") as fh:
            w = csv.DictWriter(fh, fieldnames=["public_id", "email", "plan", "last_active"])
            w.writeheader()
            for r in rows:
                w.writerow({k: r[k] for k in w.fieldnames})
        print(f"wrote {len(rows)} rows to {out} (addresses not shown here)")
    except Exception as e:
        print(f"Error: {type(e).__name__}")
        return 1
    finally:
        engine.dispose()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
