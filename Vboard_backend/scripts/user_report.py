"""Per-user voice vs cleanup report: counts only, no sensitive data.

voice_words = STT transcript BEFORE Spark edit (raw split count).
cleanups    = /v1/agent calls (input counted BEFORE LLM edit).
audio_s     = spoken seconds. No token column exists in DB.

Run from Vboard_backend:
    .venv/Scripts/python.exe scripts/user_report.py
"""

from __future__ import annotations

from datetime import date

from dotenv import dotenv_values
from sqlalchemy import create_engine, text

SQL = """
SELECT u.public_id,
  COALESCE(SUM(d.words), 0) AS voice_words,
  COALESCE(SUM(d.audio_seconds), 0.0) AS audio_s,
  COALESCE(SUM(d.cleanups), 0) AS cleanups,
  COALESCE(SUM(d.cleanup_chars), 0) AS cleanup_chars,
  MAX(d.day) AS last_active
FROM users u
LEFT JOIN usage_daily d ON d.user_id = u.id
GROUP BY u.public_id
ORDER BY voice_words DESC
"""

DAYS_SQL = """
SELECT d.day FROM usage_daily d
JOIN users u ON u.id = d.user_id
WHERE u.public_id = :pid AND (d.words > 0 OR d.cleanups > 0)
"""


def streak(active: set[date], today: date) -> int:
    from datetime import timedelta

    day = today if today in active else today - timedelta(days=1)
    if day not in active:
        return 0
    n = 0
    while day in active:
        n += 1
        day -= timedelta(days=1)
    return n


def main() -> int:
    url = dotenv_values(".env").get("DATABASE_URL")
    if not url:
        print("DATABASE_URL is not set — check the backend .env")
        return 1
    engine = create_engine(url, pool_pre_ping=True, connect_args={"connect_timeout": 10})
    try:
        with engine.connect() as conn:
            rows = conn.execute(text(SQL)).mappings().all()
            today = conn.execute(text("SELECT CURRENT_DATE")).scalar()
            headers = ["user", "voice_words", "audio_s", "cleanups", "chars", "est_words", "last_active", "streak"]
            table = []
            tw = ta = tc = tcc = 0
            for r in rows:
                days = {x[0] for x in conn.execute(text(DAYS_SQL), {"pid": r["public_id"]})}
                s = streak(days, today)
                est = int(r["cleanup_chars"]) // 5
                table.append([
                    r["public_id"], str(r["voice_words"]), f"{float(r['audio_s']):.1f}",
                    str(r["cleanups"]), str(r["cleanup_chars"]), str(est),
                    str(r["last_active"]), str(s),
                ])
                tw += r["voice_words"]
                ta += float(r["audio_s"])
                tc += r["cleanups"]
                tcc += r["cleanup_chars"]
            table.append(["TOTAL", str(tw), f"{ta:.1f}", str(tc), str(tcc), str(tcc // 5), "", ""])
            widths = [max(len(row[i]) for row in [headers, *table]) for i in range(len(headers))]
            bar = "+-" + "-+-".join("-" * w for w in widths) + "-+"

            def fmt(cells: list[str]) -> str:
                return "| " + " | ".join(c.ljust(widths[i]) for i, c in enumerate(cells)) + " |"

            print(f"total users: {len(rows)}")
            print(bar)
            print(fmt(headers))
            print(bar)
            for row in table[:-1]:
                print(fmt(row))
            print(bar)
            print(fmt(table[-1]))
            print(bar)
    except Exception as e:
        import re as _re

        msg = str(e).replace(url, "[redacted]")
        msg = _re.sub(r"postgresql(\+\w+)?://[^@\s]+@", "postgresql://[redacted]@", msg)
        print(f"Error: {type(e).__name__}: {msg[:500]}")
        return 1
    finally:
        engine.dispose()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
