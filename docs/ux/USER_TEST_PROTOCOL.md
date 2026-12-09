# Saarthi — User Testing Protocol & Consent Kit (P12)

> **Status:** Protocol template only (`NOT RUN` — **zero participant studies have been conducted**).  
> **Scope:** Older-adult usability validation of guide-only visual + voice guidance with on-device Smart Sight / PP-OCRv5.

---

## 1. Safety & Account Rules (Mandatory)
1. **Test devices and test accounts ONLY.** Never test on a participant's personal phone or personal Google/WhatsApp/messaging account.
2. **Forbidden screens & accounts:** Zero real banking apps, zero UPI / payment apps, zero OTP/password flows with real credentials, and zero real contacts.
3. **Guide-only reminder:** Saarthi highlights and explains steps; the participant always performs every tap.
4. **Local-only pixels:** During user tests, Cloud Vision remains **OFF**. Screen pixels and OCR text stay on the test phone (`Your screen never leaves your phone`).

---

## 2. Informed Consent Script (Read Aloud & Confirm Before Starting)

### 2.1 English
> "Hello. Today we are testing a phone-helper app called Saarthi using a **test phone** and **test accounts** — we will not use any real bank apps, payments, or your personal messages. Saarthi only shows highlights and speaks instructions; it never taps anything for you. If we turn on **Smart Sight**, Saarthi reads text on the test screen directly inside this phone so it can find buttons better — the screen never leaves the phone. You can pause, ask questions, or ask us to stop at any moment, and we can delete the downloaded reading models right away. Do you agree to try a few short phone tasks with us today?"

### 2.2 Tamil (`<!-- NEEDS NATIVE REVIEW -->`)
> <!-- NEEDS NATIVE REVIEW -->
> "வணக்கம். இன்று நாங்கள் **சோதனை ஃபோன்** மற்றும் **சோதனை கணக்குகளைப்** பயன்படுத்தி சாரதி (Saarthi) என்ற உதவிக் செயலியைச் சோதிக்கிறோம் — உங்கள் உண்மையான வங்கிச் செயலிகள், பணப் பரிவர்த்தனைகள் அல்லது தனிப்பட்ட செய்திகளை நாங்கள் பயன்படுத்த மாட்டோம். சாரதி திரையில் எங்கு தட்ட வேண்டும் என்பதைக் காட்டிச் சொல்ல மட்டுமே செய்யும்; அது உங்கள் சார்பாக எதையும் தட்டாது. **ஸ்மார்ட் பார்வை** இயக்கினால், பொத்தான்களைத் தெளிவாகக் கண்டறிய இந்த ஃபோனுக்குள்ளேயே திரையில் உள்ள உரையைப் படிக்கும் — உங்கள் திரை ஃபோனை விட்டு வெளியேறாது. நீங்கள் எந்த நேரத்திலும் நிறுத்தச் சொல்லலாம்; பதிவிறக்கிய மாதிரிகளை உடனே நீக்கிவிடலாம். இன்று சில சிறிய சோதனைப் பணிகளை முயற்சிக்க சம்மதிக்கிறீர்களா?"

### 2.3 Hindi (`<!-- NEEDS NATIVE REVIEW -->`)
> <!-- NEEDS NATIVE REVIEW -->
> "नमस्ते। आज हम एक **टेस्ट फ़ोन** और **टेस्ट खातों** का उपयोग करके सारथी (Saarthi) नाम के फ़ोन-सहायक ऐप की जाँच कर रहे हैं — हम किसी भी असली बैंक ऐप, भुगतान या आपके निजी संदेशों का उपयोग नहीं करेंगे। सारथी केवल स्क्रीन पर दिखाकर और बोलकर रास्ता बताता है; यह आपके बदले कुछ भी टैप नहीं करता। यदि हम **स्मार्ट दृष्टि** चालू करते हैं, तो बटन पहचानने के लिए स्क्रीन का पाठ इसी फ़ोन के अंदर पढ़ा जाता है — स्क्रीन कभी फ़ोन से बाहर नहीं जाती। आप किसी भी समय रुकने को कह सकते हैं, और हम डाउनलोड किए गए मॉडल तुरंत हटा सकते हैं। क्या आप आज कुछ छोटे कार्य आज़माने के लिए सहमत हैं?"

---

## 3. Six Structured Task Scenarios (Test Accounts Only)

| # | Scenario | Starting State | Success Criteria | Notes / Safety Check |
|---|---|---|---|---|
| **T1** | **Turn Wi-Fi on** | Android Home screen (Wi-Fi OFF in Settings) | Participant reaches Wi-Fi toggle via Settings / Quick Settings and turns it ON | No personal credentials entered |
| **T2** | **Increase font size** | Android Home screen | Participant opens Display settings and increases Font Size by ≥ 1 step | Verify restored after test |
| **T3** | **Open camera** | Saarthi Home / Android Home | Participant opens the device Camera app | Capture no identifiable bystander faces |
| **T4** | **Send a test message to a test contact** | Home screen | Participant opens test messaging profile and sends `"Hello test"` to `"Test Contact A"` | Verify test contact only; delete thread after |
| **T5** | **Find an app setting** | Home screen | Participant navigates to a target app's Notification setting using visual highlight + voice prompts | Exercises dense settings & scrolling |
| **T6** | **Change device ringtone** | Home screen | Participant opens Sound settings and selects a different built-in ringtone | Restore default ringtone afterwards |

---

## 4. Per-Task Metrics Sheet

Record one row per `(participant_id, scenario_id, language, smart_sight_state)`:

| Field | Definition / Allowed Values |
|---|---|
| `participant_id` | Anonymized code (e.g., `P01`) — never name or phone number |
| `language` | `en` / `ta` / `hi` |
| `scenario` | `T1` .. `T6` |
| `completion` | `completed_unassisted` / `completed_with_clarification` / `abandoned_or_failed` |
| `time_sec` | Elapsed wall-clock seconds from task read-out to completion or stop |
| `clarifications` | Count of times participant repeated step, asked `"Help"`, or asked facilitator |
| `recovery` | Whether participant recovered cleanly from an abstention, wrong tap, or off-app switch (`yes` / `no` / `na`) |
| `confidence_1_to_5` | Self-reported confidence after the task (`1` = very unsure … `5` = very confident) |

---

## 5. Stop, Consent Revocation & Cleanup Procedure
At **any** point when the participant asks to stop (and at the end of every session):
1. Tap **Stop** in the Saarthi guidance card.
2. Open **Settings → Privacy**:
   - Turn **Smart sight** **OFF** (automatically cancels pending downloads and deletes `noBackupFilesDir/ocr/` models).
   - Tap **Delete downloaded models** to confirm `0` bytes stored on device.
   - Confirm **Cloud Vision** remains **OFF**.
3. If debug 5c timings or captures were enabled on a lab device, clear them with:
   `adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_CLEAR`
4. Clear the test message sent in T4 and reset font size (T2) and ringtone (T6).
