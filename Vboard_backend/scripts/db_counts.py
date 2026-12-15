"""Read-only DB counts: users + last 7 usage_daily rows.

Uses DATABASE_URL from backend .env, never prints it.
Run from Vboard_backend:  .venv\\Scripts\\python.exe scripts\\db_counts.py
"""

from dotenv import dotenv_values
from sqlalchemy import create_engine, text


def main() -> int:
    url = dotenv_values(".env").get("DATABASE_URL")
    if not url:
        print("DATABASE_URL is not set — check the backend .env")
        return 1
    engine = create_engine(url, pool_pre_ping=True, connect_args={"connect_timeout": 10})
    try:
        with engine.connect() as conn:
            total = conn.execute(text("select count(*) from users")).scalar()
            print(f"users count: {total}")
            rows = conn.execute(
                text(
                    "select day, count(distinct user_id), "
                    "sum(words), sum(audio_seconds) "
                    "from usage_daily group by day "
                    "order by day desc limit 7"
                )
            ).fetchall()
            if not rows:
                print("(usage_daily: 0 rows)")
            else:
                print("day | users | words | audio_seconds")
                for r in rows:
                    print(f"{r[0]} | {r[1]} | {r[2]} | {r[3]}")
    except Exception as e:
        import re as _re

        msg = str(e).replace(url, "[redacted]")
        msg = _re.sub(r"postgresql(\+\w+)?://[^@\s]+@", "postgresql://[redacted]@", msg)
        print(f"Error: {type(e).__name__}: {msg[:1000]}")
        return 1
    finally:
        engine.dispose()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
