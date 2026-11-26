# Wispr Flow Behavior Notes

> Research date: 2026-11-24. Sources accessed via web search on that date.

---

## 1. Filler Removal

**Confirmed.** Wispr Flow automatically removes verbal disfluencies and hesitation sounds: "um", "uh", "ah", repeated fillers, and similar noises.  
Three cleanup levels exist: **None** (raw transcript), **Light** (default — strips fillers, basic grammar), **Medium** (more concise editing).  
Source: [wisprflow.ai cleanup docs](https://wisprflow.ai) · 2024

**Vboard behaviour:** Always removes fillers (always "Light" or higher). No setting exposed to user yet.

---

## 2. Auto-Punctuation

**Confirmed.** Flow inserts commas, periods, and paragraph breaks automatically based on tone, context, and speech pauses. It does not require explicit punctuation commands for most cases.  
Source: [wisprflow.ai features](https://wisprflow.ai) · 2024

**Vboard behaviour:** Identical — spark_system.md rule 4 "Fix awkward spoken phrasing … punctuation, capitalization".

---

## 3. Self-Correction ("Backtrack")

**Confirmed.** Trigger phrases: "scratch that", "never mind", "actually", "I mean", "no wait", "wait no".  
Example: "Let's meet at 3, oh wait, no, actually at 4" → "Let's meet at 4."  
Source: [wisprflow.ai backtrack](https://wisprflow.ai) · 2024

**Vboard behaviour:** spark_system.md rule 4 — "resolve stutters/fillers". The LLM infers self-correction from context. Explicit trigger phrases are not listed in the prompt, but free-form self-correction is implied.  
**UNKNOWN:** Whether Vboard handles "scratch that" as a command vs. dictating the words "scratch that". Marked [review] in the CSV.

---

## 4. Spoken Punctuation Commands

**Confirmed.** Commands override auto-punctuation: "period"/"full stop", "comma", "question mark", "exclamation point", "colon", "semicolon", "new line".  
Source: [wisprflow.ai spoken punctuation](https://wisprflow.ai) · 2024

**Vboard behaviour:** spark_system.md rule 5 covers list formatting. Spoken punctuation is handled implicitly by the LLM understanding natural speech. No explicit rule in the prompt.  
**UNKNOWN:** Whether "new paragraph" is treated as a command. Marked [review] in relevant CSV rows.

---

## 5. List and Paragraph Formatting

**Confirmed.** Trigger words: "first…second…third…", numeric sequences "1…2…3…", "one…two…".  
Flow removes the spoken list indicators and applies rich formatting. On Android, plain text with "- " or "1., 2." on new lines.  
Source: [wisprflow.ai list formatting](https://wisprflow.ai) · 2024

**Vboard behaviour:** spark_system.md rule 5 — exact match. Output: `\n1. …\n2. …\n3. …`

---

## 6. Tone Per App

**Confirmed.** Flow detects the active app and tailors capitalization, punctuation, and tone:  
- **Personal messaging** (WhatsApp, iMessage): Casual  
- **Work messaging** (Slack, Teams): Casual/Formal  
- **Email** (Gmail, Outlook): Formal  
- **Other** (Notes, Docs): Neutral  

Tone options: Very Casual, Casual, Excited, Formal.  
Source: [wisprflow.ai style settings](https://wisprflow.ai) · 2024

**Vboard behaviour:** spark_system.md does **not** explicitly state app-aware tone rules. The system prompt is app-agnostic. App context is passed indirectly via `<box>` text (e.g., box containing "Dear …" signals email).  
**CONFLICT with task spec:** The task spec says "Gmail gets email structure with greeting and line breaks, WhatsApp and SMS stay short and casual, LinkedIn is professional, Notes keeps it plain." However, spark_system.md rule 9 says "Match the tone already in the text. Do not make casual text formal or formal text casual." This means app-based reformatting only happens if the existing box text already signals that tone. The CSV expected_text follows the **spark_system.md prompt behavior**, not idealized Wispr Flow behavior.

---

## 7. Edit Commands

**Confirmed.** Flow's Command Mode supports: "Make this more concise", "Turn this into bullet points", "Rewrite this in a friendlier tone", "Summarize this in one sentence".  
Free-form commands: not fixed phrases, intent-based.  
Source: [substack.com Wispr Flow review](https://substack.com) · 2024

**Vboard behaviour:** spark_system.md rule 7 — rewrite action covers make shorter, more polite, professional, translate, fix grammar, change word.  
**UNKNOWN:** Whether "turn into bullet points" is handled (spark_system.md does not list this explicitly). Marked [review] in CSV.

---

## 8. Code-Mixed / Multilingual Speech

**Confirmed for Vboard-specific behavior** (not Wispr Flow, which is English-first).  
Vboard spark_system.md rule 6: "For code-mixed speech, keep Indic words in their native script (Kannada, Hindi) and English words in English letters."  
cleanup_system.md: "ROMANIZED KANNADA OR HINDI: write each of those words in its own script … Keep English words in English letters."

**Key script rules:**
- Kanglish: Kannada words in Kannada script + English words in Roman
- Hinglish: Hindi words in Devanagari + English words in Roman
- Romanized Kannada → Kannada script
- Romanized Hindi → Devanagari
- Tanglish/Tenglish: **UNKNOWN** — Tamil/Telugu script rules not explicitly stated in prompt; following same pattern as Kannada/Hindi based on analogy. All such rows marked [review].

---

## 9. Translation Commands

**Vboard-specific.** Free-form intent, examples from prompt:
- "translate to English", "ಕನ್ನಡಕ್ಕೆ ಅನುವಾದಿಸು", "convert this to English"
- Casual language mention is NOT a command: "I speak in Kannada", "ಕನ್ನಡದಲ್ಲಿ ಕೇಳಂತರೆ"
- With empty box: translate the spoken text itself
- With non-empty box: translate the box text
- Command words are omitted from output

**UNKNOWN:** What happens if spoken text has both content and a translate command for a different language. Treated as: translate the content, omit the command.

---

## 10. Trap Cases

Documented from spark_system.md examples and task spec:
- "tell him to make it shorter" with non-empty box → **insert** (the sentence is content, not a command about the box)
- Dictation mentioning a language name → **insert** (content, not translation command)
- Edit command with no matching word in box → **rewrite** with box unchanged (rule 7: "If the speech names a word that is not in the box, return rewrite with the box text unchanged")

---

## Conflicts Between spark_system.md and Task Spec

| # | Task Spec | spark_system.md | Resolution used in CSV |
|---|-----------|----------------|------------------------|
| 1 | Gmail gets email structure with greeting and line breaks | Rule 9: match existing tone. No app-awareness in prompt. | Follow spark_system.md: cleanup only, no reformatting unless box already has email structure |
| 2 | "also_ok" for some rows | Prompt is deterministic given input | Also_ok used where two clean forms are equally valid |
| 3 | expected_find: blank for all rows | actions.py: find="" for insert/rewrite | Consistent: expected_find always blank |
| 4 | expected_which: last for all rows | actions.py: which="last" forced for insert/rewrite | Consistent: expected_which always "last" |

---

*All UNKNOWN items should be validated by a human reviewer before using this test set for automated scoring.*
