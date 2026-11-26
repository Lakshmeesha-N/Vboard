"""Probe: does reasoning_effort='none' (or omitted) disable reasoning on
muse-spark-1.3? Prints numbers only (no transcripts/texts)."""
from __future__ import annotations

import asyncio
import sys
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))


async def main() -> None:
    from app.core.config import settings
    from app.services import action_service, pipeline
    from app.services.llm_client import close_llm_client, init_llm_client
    from app.services.meta_client import close_meta_client, init_meta_client

    print(f"model={settings.DEFAULT_LLM_MODEL} "
          f"default_effort={settings.SPARK_REASONING_EFFORT}")

    # Eval-only override: Meta ASR for the clip (configured default is sarvam,
    # which rejects this WAV). Runner process only; app settings untouched.
    settings.STT_PROVIDER = "meta"

    await init_meta_client()
    await init_llm_client()
    try:
        wav = (BACKEND_DIR / "eval/audio/english_3.wav").read_bytes()
        print("--- baseline: pipeline on english_3.wav (31.6s) ---")
        base = await pipeline.run(wav)
        a = base.action
        print(f"stt_ms={base.timings_ms['stt_ms']:.0f} "
              f"spark_ms={base.timings_ms['spark_ms']:.0f} "
              f"action={a.action if a else 'none'} "
              f"text_len={len(a.text) if a else 0} "
              f"reasoning_tokens={base.reasoning_tokens} "
              f"prompt_tokens={base.prompt_tokens} "
              f"completion_tokens={base.completion_tokens} "
              f"fallback={base.fallback_reason or 'none'}")
        await asyncio.sleep(2.0)

        # Reuse the transcript for apples-to-apples LLM comparisons.
        from app.services import stt_service  # noqa: F401  (warm import check)
        spoken = base.transcript
        print(f"transcript_len={len(spoken)}")

        for label, effort in (("minimal", "minimal"),
                              ("none", "none"),
                              ("omitted", None)):
            await asyncio.sleep(2.0)
            try:
                res = await action_service.process(
                    spoken, "", reasoning_effort=effort)
                act = res.action
                print(f"effort={label}: elapsed_ms={res.elapsed_ms:.0f} "
                      f"reasoning_tokens={res.reasoning_tokens} "
                      f"prompt_tokens={res.prompt_tokens} "
                      f"completion_tokens={res.completion_tokens} "
                      f"action={act.action if act else 'none'} "
                      f"text_len={len(act.text) if act else 0} "
                      f"fallback={res.fallback_reason or 'none'}")
            except Exception as exc:  # noqa: BLE001
                print(f"effort={label}: ERROR {type(exc).__name__}: {exc}")
    finally:
        await close_llm_client()
        await close_meta_client()


if __name__ == "__main__":
    asyncio.run(main())
