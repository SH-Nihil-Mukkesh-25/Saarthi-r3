# Overlay Architecture (U8, U9, U17)

## Windows

Every guidance window is `TYPE_ACCESSIBILITY_OVERLAY`, owned by `SaarthiAccessibilityService`'s
`OverlayManager`. The `TYPE_APPLICATION_OVERLAY` fallback (`FloatingOverlayService`, when the service is off)
shows the card and orb only. It **never** shows a scrim, because touches through an untrusted overlay are not
guaranteed (see below).

| Window | Purpose | Flags | Touchable | Accessibility |
|---|---|---|---|---|
| **A. Spotlight** | 45% scrim with a fully transparent cut-out + amber ring + gesture arrows + success burst | `NOT_TOUCHABLE \| NOT_FOCUSABLE \| LAYOUT_IN_SCREEN \| LAYOUT_NO_LIMITS` | No | Root view `IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS` — invisible to TalkBack, so the app below stays explorable |
| **B. Callout** | speaker icon + ≤ 12-word instruction + step pill | `NOT_TOUCHABLE \| NOT_FOCUSABLE \| LAYOUT_IN_SCREEN` | No | Not focusable. The instruction is announced once per step via `announceForAccessibility` when TalkBack is on (no repeat announcements) |
| **C. Controls** | Pause/Resume, Repeat, Slower, I need help, Stop (+ Show me again) | `NOT_FOCUSABLE \| LAYOUT_IN_SCREEN`, WRAP_CONTENT, small | **Yes — only this window** | Each button labelled; traversal order follows visual order |
| **D. Orb** | tap-to-talk, outside guidance sessions only (U17) | `NOT_FOCUSABLE \| LAYOUT_IN_SCREEN`, 56dp | Yes | `contentDescription` "Saarthi — tap to talk"; custom action "Hide" |

The full-screen overlay is never made touchable for a button. Window C is placed by `ControlsPlacement`
away from the target and the callout, inside the safe bounds (status/navigation bars, cutouts, keyboard).

## Touch pass-through — what Android guarantees (to verify on devices)

Since Android 12 (API 31) the system blocks *untrusted* touches that pass through an overlay from another
app. Windows of type `TYPE_ACCESSIBILITY_OVERLAY` are listed among the exemptions, as are invisible windows,
fully transparent windows, and `TYPE_APPLICATION_OVERLAY` windows whose combined obscuring opacity is ≤ 0.8.
Source to re-check before Stage 3 sign-off:
<https://developer.android.com/about/versions/12/behavior-changes-all#untrusted-touch-events>.

Design consequences:
1. The scrim is drawn only in window A (accessibility overlay, `NOT_TOUCHABLE`), so taps on the target reach
   the app on API 26–36. Not assumed: **verified only by the device checks below**.
2. `scrimOpacity` is clamped ≤ 0.6, which stays under the 0.8 obscuring limit even if an OEM treats the window
   as untrusted.
3. The fallback (no accessibility service) never draws a scrim.

## Geometry (U9)
Bounds come only from: `AccessibilityNodeInfo.getBoundsInScreen`, deterministic on-device text-recognition
boxes, or validated native geometry. Never from model output. `TargetGeometryValidator` must pass before
window A shows a ring:
- non-empty, at least 8×8px, intersects the display;
- not clipped by more than 40% by the display, status bar, navigation bar or a cutout;
- not under the IME (keyboard top);
- the node is visible to the user (`isVisibleToUser`) and belongs to the window being guided;
- the snapshot signature matches the current screen (no stale bounds);
- re-validated on rotation, display-size or font-scale change (`onConfigurationChanged`).

If validation fails, show **no ring**. The callout says, in simple words, what to look for, and asks for help
("I can't point to it exactly. Look for **Send** at the bottom."). Text recognition supports Latin script on all
ML Kit bundles; Devanagari has its own recognizer, and **Tamil is not supported** by ML Kit text recognition
v2 (Latin, Chinese, Devanagari, Japanese, Korean only — to be re-verified when OCR is wired in). Tamil targets
therefore rely on the accessibility tree.

## Device validation (DONE-UNVERIFIED until run on a phone)
Apps: Settings, Chrome, YouTube, Clock. On each supported API level and OEM:

| # | Check | How |
|---|---|---|
| V1 | The target receives the tap through the scrim | Start "Turn on Wi-Fi"; tap the highlighted Network row; the app navigates |
| V2 | Scroll gestures reach the app | Scroll Settings with the scrim up; the list scrolls |
| V3 | The callout does not block interaction | Tap app content directly under the callout; the app responds |
| V4 | Pause / Stop stay interactive | Tap Pause, then Resume, then Stop |
| V5 | Keyboard input works | Chrome address bar highlighted → type; text appears; the overlay does not steal focus |
| V6 | All windows removed at session end | After Stop and after Complete: `adb shell dumpsys window windows \| grep -c ai.saarthi` shows only the activity (0 overlay windows) |
| V7 | TalkBack can explore the app below the scrim | TalkBack on: swipe through Settings rows while guided; rows are announced; the scrim is not |
