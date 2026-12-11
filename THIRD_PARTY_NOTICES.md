# Third-Party Notices

## Prior Art and Architectural Inspiration — Maga

Selected design patterns in `Saarthi-r3` were inspired by and cleanly re-implemented from **Maga** (`https://github.com/SiddarthAA/maga`), under the terms of the MIT License below.

No Maga branding, persona text, images, media assets, or benchmark figures were copied into Saarthi, and all modules below were written natively for Saarthi's Guide-Mode-Only Kotlin / Flutter / FastAPI-LangGraph / Groq architecture.

### Upstream MIT License (`maga/LICENSE`)

```text
MIT License

Copyright (c) 2026 Siddartha Aralakuppe Yogesha

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Maga full port (2026-12-11 onward): code adapted directly

From the Maga full port (`docs/companion/MAGA_MIGRATION_TRACKER.md`, Tier column), some Saarthi
files are adapted directly from Maga source rather than re-implemented. Each such file starts with
the line `Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha
Aralakuppe Yogesha.` in its language's comment syntax, and the MIT License above applies to the
adapted portions. No Maga branding, logo, banner, fonts or media are used; the product name in
anything a user sees is Saarthi.

### Saarthi Modules Re-Implementing Inspired Patterns

- **On-Device Screen Understanding & Blocker Recovery (`P-1`–`P-6`):**
  - `mobile/android/app/src/main/kotlin/ai/saarthi/screen/ScreenNormalizer.kt`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/screen/SnapshotBuilder.kt`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/screen/Redactor.kt`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/resolve/BlockerDetector.kt`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/resolve/LiveBoundsTracker.kt`
  - `backend/app/agent/nodes/recover.py`
- **Prompt Defense, Scam Guard, Warm AI Persona & Teaching Cues:**
  - `backend/app/agent/prompts/sanitization.py`
  - `backend/app/agent/prompts/scam_guard.py`
  - `backend/app/agent/prompts/persona.py`
  - `backend/app/agent/prompts/teaching.py`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/safety/ScamGuard.kt`
  - `mobile/android/app/src/main/kotlin/ai/saarthi/session/TeachingHintPolicy.kt`
- **Keyless Mock Mode, Reliability & Text-Free Telemetry:**
  - `backend/app/llm/groq.py`
  - `backend/app/llm/stub.py`
  - `backend/app/core/latency.py`
  - `scripts/latency_report.py`
- **Opt-In Passwordless Family View & Local Medicine Check-Ins:**
  - `backend/app/api/v1/family.py`
  - `backend/app/web/family.html`
  - `mobile/lib/core/med_reminders.dart`
- **Multi-App & Adversarial Eval Discipline:**
  - `eval/multi_app/runner.py`
  - `eval/adversarial/runner.py`
  - `eval/report.py`

## Bundled fonts (U3)

`mobile/assets/fonts/` ships Noto Sans, Noto Sans Tamil and Noto Sans Devanagari (Regular + Bold, about 1.4 MB in total),
© 2022 The Noto Project Authors, licensed under the **SIL Open Font License 1.1**. The licence texts ship
alongside the fonts (`OFL-NotoSans.txt`, `OFL-NotoSansTamil.txt`, `OFL-NotoSansDevanagari.txt`). Sources:
github.com/notofonts/latin-greek-cyrillic, /tamil, /devanagari. Used unmodified. The OFL permits
bundling in an app; the fonts are not sold on their own.

## Material Design icons (U8)

`mobile/android/app/src/main/res/drawable/ic_ctrl_*.xml` use path data from Google's Material Design icons
(pause, play_arrow, replay, hourglass_empty, help_outline, close, volume_up), licensed under the Apache License 2.0
(<https://www.apache.org/licenses/LICENSE-2.0>). Source: <https://github.com/google/material-design-icons>.
