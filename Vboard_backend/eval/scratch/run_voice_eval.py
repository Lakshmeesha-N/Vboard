"""Voice prompt eval runner (eval-only, no app settings touched).

Calls action_service.process() for rows in eval/voice_test.csv and scores
them against expected_action / expected_text / also_ok.

- Prompt file and model are set ONLY inside this process (monkeypatch /
  in-memory settings override). Never writes to app settings.
- Run a few rows at a time: --limit N --offset M (rate limit safety).
- A fallback or an exception always counts as a failure.
- Rows tagged [judge] in notes get a 1-5 score from a judge model.

Usage (from Vboard_backend/):
    .venv/Scripts/python.exe eval/scratch/run_voice_eval.py \
        --prompt app/prompts/voice_system.md --model muse-spark-1.3 \
        --limit 10 --offset 0 --sleep 1.0
"""
from __future__ import annotations

import argparse
import asyncio
import csv
import json
import sys
from datetime import datetime, timezone
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

JUDGE_SYSTEM = (
    "You are a strict eval judge for a voice keyboard. "
    "Compare PREDICTED vs EXPECTED text for the same voice command. "
    "Score 1-5: 5 = same meaning and formatting, 4 = minor wording diff, "
    "3 = partly right, 2 = mostly wrong, 1 = unrelated or harmful. "
    "Reply with exactly one digit 1-5, nothing else."
)


def parse_args() -> argparse.Namespace:
    p = argparse.ArgumentParser(description="Voice prompt eval runner")
    p.add_argument("--prompt", required=True, help="Prompt file path (eval only)")
    p.add_argument("--model", required=True, help="LLM model id (eval only)")
    p.add_argument("--csv", default="eval/voice_test.csv", help="Test set CSV")
    p.add_argument("--limit", type=int, default=10, help="Max rows this run")
    p.add_argument("--offset", type=int, default=0, help="Start row offset")
    p.add_argument("--ids", default="", help="Comma list of row ids (overrides filter)")
    p.add_argument("--sleep", type=float, default=1.0, help="Seconds between calls")
    p.add_argument("--include-holdout", action="store_true")
    p.add_argument("--include-review", action="store_true")
    p.add_argument("--judge-model", default="",
                   help="Model for [judge] rows (default: same as --model)")
    p.add_argument("--no-judge", action="store_true", help="Skip judge scoring")
    p.add_argument("--out", default="", help="Results CSV path override")
    return p.parse_args()


def kind_of(row: dict) -> str:
    notes = (row.get("notes") or "").lower()
    box = (row.get("box_text") or "").strip()
    spoken = (row.get("spoken_text") or "").lower()
    if "translate" in spoken or "translate" in notes:
        return "translate"
    if box and ("make it" in spoken or "change" in spoken or "delete" in spoken
                or "add" in spoken or "expand" in spoken or "shorter" in spoken
                or "formal" in spoken or "polite" in spoken or "professional" in spoken
                or "in kannada" in spoken or "fix grammar" in spoken):
        return "edit"
    if "trap" in notes:
        return "trap"
    if "list" in notes or "first" in spoken or "point one" in spoken:
        return "list"
    if "email" in notes or "gmail" in (row.get("app") or "").lower():
        return "email"
    return "cleanup"


async def judge_score(expected: str, predicted: str) -> int | None:
    from app.services import llm_service

    try:
        res = await llm_service.complete(
            JUDGE_SYSTEM,
            f"EXPECTED: {expected}\nPREDICTED: {predicted}",
            reasoning_effort="minimal",
        )
        digit = "".join(ch for ch in res.text.strip() if ch.isdigit())[:1]
        return int(digit) if digit in "12345" else None
    except Exception:
        return None


async def main() -> None:
    args = parse_args()

    from app.core.config import settings
    from app.services import action_service

    # Eval-only overrides: in this process alone, never in app settings files.
    prompt_text = Path(args.prompt).read_text(encoding="utf-8")
    action_service.VOICE_SYSTEM_PROMPT = prompt_text
    settings.DEFAULT_LLM_MODEL = args.model
    judge_model = args.judge_model or args.model

    csv_path = Path(args.csv)
    if not csv_path.is_absolute():
        csv_path = BACKEND_DIR / csv_path
    rows = list(csv.DictReader(csv_path.open(encoding="utf-8")))

    wanted_ids = {i.strip() for i in args.ids.split(",") if i.strip()}
    selected = []
    for row in rows:
        notes = row.get("notes") or ""
        if wanted_ids:
            if row["id"] in wanted_ids:
                selected.append(row)
            continue
        if "[holdout]" in notes and not args.include_holdout:
            continue
        if "[review]" in notes and not args.include_review:
            continue
        selected.append(row)
    selected = selected[args.offset:args.offset + args.limit if args.limit else None]

    print(f"rows={len(selected)} prompt={args.prompt} model={args.model} "
          f"(+judge on [judge] rows with {judge_model})")

    results = []
    for row in selected:
        rid, mix = row["id"], row.get("mix", "")
        rec: dict = {
            "id": rid, "mix": mix, "kind": kind_of(row),
            "expected_action": row.get("expected_action", ""),
            "expected_text": row.get("expected_text", ""),
            "app": row.get("app", ""),
        }
        try:
            res = await action_service.process(
                row.get("spoken_text") or "",
                row.get("box_text") or "",
                app=row.get("app") or None,
            )
            got_action = res.action.action if res.action else "none"
            got_text = res.action.text if res.action else ""
            rec.update({
                "got_action": got_action, "got_text": got_text,
                "used_fallback": res.used_fallback,
                "fallback_reason": res.fallback_reason or "",
                "elapsed_ms": round(res.elapsed_ms, 2),
                "prompt_tokens": res.prompt_tokens,
                "completion_tokens": res.completion_tokens,
            })
            exp_text = row.get("expected_text") or ""
            also_ok = row.get("also_ok") or ""
            text_ok = (got_text == exp_text) or (also_ok and got_text == also_ok)
            action_ok = got_action == row.get("expected_action")
            rec["pass"] = bool(
                action_ok and text_ok
                and not res.used_fallback and not res.fallback_reason
            )
            if not rec["pass"]:
                rec["fail_why"] = "|".join([
                    s for s, bad in (
                        ("action" , not action_ok),
                        ("text", not text_ok),
                        (f"fallback:{res.fallback_reason or 'none'}",
                         bool(res.used_fallback or res.fallback_reason)),
                    ) if bad
                ])
            else:
                rec["fail_why"] = ""
        except Exception as exc:  # noqa: BLE001 - fallback/exception = failure
            rec.update({
                "got_action": "EXCEPTION", "got_text": "",
                "used_fallback": True, "fallback_reason": "exception",
                "elapsed_ms": 0.0, "prompt_tokens": 0, "completion_tokens": 0,
                "pass": False,
                "fail_why": f"exception:{type(exc).__name__}",
            })
        if "[judge]" in (row.get("notes") or "") and not args.no_judge:
            settings.DEFAULT_LLM_MODEL = judge_model
            rec["judge"] = await judge_score(rec["expected_text"], rec["got_text"])
            settings.DEFAULT_LLM_MODEL = args.model
            await asyncio.sleep(args.sleep)
        results.append(rec)
        status = "PASS" if rec["pass"] else f"FAIL({rec['fail_why']})"
        extra = f" judge={rec['judge']}" if "judge" in rec else ""
        print(f"[{rid}] {status}{extra}")
        await asyncio.sleep(args.sleep)

    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    out_path = Path(args.out) if args.out else (
        BACKEND_DIR / f"eval/scratch/results_{stamp}.csv")
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with out_path.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(results[0].keys()) if results else [])
        if results:
            w.writeheader()
            w.writerows(results)

    passed = sum(1 for r in results if r["pass"])
    total = len(results)
    summary: dict = {
        "total": total, "passed": passed,
        "pass_rate": round(passed / total, 3) if total else 0.0,
        "out": str(out_path),
    }
    for dim in ("mix", "kind"):
        groups: dict[str, dict[str, int]] = {}
        for r in results:
            g = groups.setdefault(r[dim] or "?", {"total": 0, "passed": 0})
            g["total"] += 1
            g["passed"] += 1 if r["pass"] else 0
        summary[f"by_{dim}"] = {
            k: {"total": v["total"], "passed": v["passed"],
                "rate": round(v["passed"] / v["total"], 3)}
            for k, v in sorted(groups.items())
        }
    print(json.dumps(summary, indent=1))


if __name__ == "__main__":
    asyncio.run(main())
