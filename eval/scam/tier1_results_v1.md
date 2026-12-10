# Scam Shield tier-1 results on corpus_v1 (2026-12-10)

Corpus: `eval/scam/corpus_v1.jsonl`, 120 synthetic rows (20 scam + 20 benign per language, EN/TA/HI incl. code-mixed).
**Drafted by the coding agent, not by the team, and not native-reviewed.** Rules were written before the corpus; weights tuned on split A only (2 rules added for en-scam-03 and hi-scam-07). Split B is the reported number.

Regenerate: `./gradlew :app:testDebugUnitTest --tests ai.saarthi.companion.scam.ScamCorpusEvalTest` (output in `mobile/android/app/build/scam_eval/`).
JVM timings are from the dev machine, **not** Redmi latency (S11 NOT MEASURED).

```
tier-1 ScamRuleEngine on corpus_v1 split A (JVM; not phone latency)
lang | n_scam | n_benign | precision(SCAM) | recall(SCAM) | FP(SCAM) | recall(SCAM+UNSURE) | FP(SCAM+UNSURE)
en | 10 | 10 | 1.00 | 0.80 | 0 | 1.00 | 0
ta | 10 | 10 | 1.00 | 0.90 | 0 | 1.00 | 0
hi | 10 | 10 | 1.00 | 0.80 | 0 | 1.00 | 0
all | 30 | 30 | 1.00 | 0.83 | 0 | 1.00 | 0
missed scams (PASS): []
benign flagged (SCAM or UNSURE): []
JVM per-message assess: p50=0.071 ms p95=0.157 ms (dev machine, NOT the Redmi)

tier-1 ScamRuleEngine on corpus_v1 split B (JVM; not phone latency)
lang | n_scam | n_benign | precision(SCAM) | recall(SCAM) | FP(SCAM) | recall(SCAM+UNSURE) | FP(SCAM+UNSURE)
en | 10 | 10 | 1.00 | 0.80 | 0 | 0.90 | 0
ta | 10 | 10 | 1.00 | 0.60 | 0 | 0.80 | 0
hi | 10 | 10 | 1.00 | 0.80 | 0 | 0.90 | 0
all | 30 | 30 | 1.00 | 0.73 | 0 | 0.87 | 0
missed scams (PASS): [en-scam-20, hi-scam-20, ta-scam-16, ta-scam-20]
benign flagged (SCAM or UNSURE): []
JVM per-message assess: p50=0.100 ms p95=0.209 ms (dev machine, NOT the Redmi)
```

Split B misses: en-scam-20 (job fee, no category), hi-scam-20 and ta-scam-20 (accident money ask, no category), ta-scam-16 (romanised "code-a sollunga").
