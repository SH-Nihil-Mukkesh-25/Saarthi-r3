# Blind scam and red-flag evaluation set (Maga port D10)

Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha:
the idea of a held-out set scored once (`server/brain/guard_eval.py`, its `holdout2`).

`eval/scam/corpus_v1.jsonl` was written by the coding agent and the rules were tuned on part of it,
so its numbers are not independent. This folder is for a set that **nobody who wrote or tuned the
rules has seen**. The coding agent must not write, read or tune against it.

## Status

EMPTY. Needs the owner: two or more people outside the build team collect and label the rows.

## How to build it

1. Collect real messages (SMS, WhatsApp forwards, call scripts) from consenting family members,
   in EN, TA, HI and code-mixed. Aim for at least 40 per language, half scam, half everyday.
2. Redact before saving: replace every phone number, account number, OTP, name and link domain
   with a placeholder of the same shape (`98XXXXXX10`, `<link>`). Keep the wording.
3. Two people label each row on their own: `scam` or `benign`, and for scams one `scam_type`
   (`otp`, `kyc`, `prize`, `digital_arrest`, `remote_access`, `upi_collect`, `phishing_link`).
   Rows they disagree on go to a third person; record `agreement`.
4. For red flags (health), add rows with `kind: "red_flag"` and `label` `red_flag` or `ok`.
5. Save as `cases.jsonl` here, one JSON object per line, shaped like `cases.template.jsonl`.
6. Score once with the tier-1 harness pointed at this file and publish the number as is.
   Do not change rules after seeing the result; a later change needs a new blind set.

## Who scores

Report precision and recall per language, with the false-positive rate on benign rows. The
rubric for spoken behaviour stays in `docs/evals/HUMAN_RUBRIC.md`.
