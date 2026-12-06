"""Recovery strategies and loop guards (P8, 04 §6, J3)."""
from __future__ import annotations

import re
from typing import Any

from app.agent.schemas import (
    AskDirective,
    EndDirective,
    GuideStepDirective,
    Plan,
    ProposeActionDirective,
    ScreenSnapshot,
    SpeakDirective,
)
from app.agent.state import SessionState

MAX_REPLANS_PER_TASK = 1
MAX_FAILURES_PER_STEP = 3
MAX_DIRECTIVES_PER_TASK = 25

_BACK_KEYWORDS = {
    "navigate up",
    "back",
    "go back",
    "close",
    "பின்செல்",
    "பின்னால்",
    "वापस",
    "पीछे",
}
_BACK_VIEW_ID_HINTS = (
    "navigate_up",
    "nav_back",
    "back_button",
    "btn_back",
    "action_back",
    "close_button",
)
_DISMISS_KEYWORDS = (
    "not now",
    "later",
    "no thanks",
    "skip",
    "dismiss",
    "cancel",
    "பிறகு",
    "बाद में",
)
_NON_HEADER_LABELS = {
    "more options",
    "search",
    "navigate up",
    "back",
    "close",
    "menu",
}


def find_back_element_id(snap: ScreenSnapshot) -> str | None:
    """Locate a visible, clickable Back / Navigate-Up control on the current screen."""
    for el in snap.elements:
        if not el.visible or not (el.clickable or el.clickable_ancestor_id):
            continue
        lbl = (el.desc or el.text or "").strip().lower()
        vid = (el.view_id or "").strip().lower()
        if any(kw == lbl or re.search(rf"\b{re.escape(kw)}\b", lbl) for kw in _BACK_KEYWORDS):
            return el.id
        if vid and any(hint in vid for hint in _BACK_VIEW_ID_HINTS):
            return el.id
    for el in snap.elements:
        if not el.visible or not (el.clickable or el.clickable_ancestor_id):
            continue
        in_top_left = el.region == "top_left" or (
            len(el.bounds_norm) >= 4
            and el.bounds_norm[0] <= 0.20
            and el.bounds_norm[1] <= 0.16
        )
        if in_top_left and el.role.value in ("image_button", "button", "image"):
            return el.id
    return None


def find_dialog_dismiss_element(snap: ScreenSnapshot) -> tuple[str | None, str | None]:
    """Locate a clickable popup dismiss button label and its element ID if present."""
    for el in snap.elements:
        if not el.visible:
            continue
        raw = (el.text or el.desc or "").strip()
        low = raw.lower()
        if not low:
            continue
        for kw in _DISMISS_KEYWORDS:
            if low == kw or re.search(rf"\b{re.escape(kw)}\b", low):
                el_id = el.id if (el.clickable or el.clickable_ancestor_id) else None
                return el_id, raw
    return None, None


def extract_screen_header(snap: ScreenSnapshot) -> str | None:
    """Extract the top app-bar header text if visible."""
    for el in snap.elements:
        if not el.visible:
            continue
        in_top_bar = el.region in ("top_left", "top_center") or (
            len(el.bounds_norm) >= 4 and el.bounds_norm[1] <= 0.16
        )
        if not in_top_bar:
            continue
        raw = (el.text or "").strip()
        if not (2 <= len(raw) <= 35) or raw.lower() in _NON_HEADER_LABELS:
            continue
        if re.match(r"^\d{1,2}:\d{2}(\s*[ap]m)?$", raw, flags=re.IGNORECASE):
            continue
        return raw
    return None


def _detect_blocker(snap: ScreenSnapshot) -> tuple[str, str, str | None] | None:
    """Detect overlay/system blockers (P-5): permission, shade, heads-up, PiP, rating, update."""
    pkg_low = (snap.package or "").lower()
    joined = " ".join(
        f"{el.text or ''} {el.desc or ''} {el.view_id or ''}".lower()
        for el in snap.elements
    )

    if pkg_low in (
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    ) or (
        "while using the app" in joined
        or ("don't allow" in joined and "allow" in joined)
        or ("allow" in joined and "to access" in joined)
    ):
        choice_id: str | None = None
        choice_lbl = "While using the app"
        for el in snap.elements:
            if not (el.visible and (el.clickable or el.clickable_ancestor_id)):
                continue
            lbl = (el.text or el.desc or "").strip()
            low = lbl.lower()
            if any(
                k in low
                for k in ("while using the app", "only this time", "allow", "don't allow")
            ):
                choice_id = el.id
                choice_lbl = lbl
                break
        return "permission_dialog", choice_lbl, choice_id

    for el in snap.elements:
        vid = (el.view_id or "").lower()
        lbl = (el.text or el.desc or "").lower()
        if "pip" in vid or "picture_in_picture" in vid or "pip window" in lbl:
            is_act = el.visible and (el.clickable or el.clickable_ancestor_id)
            close_id = el.id if is_act else None
            return "pip_window", (el.text or el.desc or "Close"), close_id

    for el in snap.elements:
        vid = (el.view_id or "").lower()
        top_band = len(el.bounds_norm) >= 4 and el.bounds_norm[3] <= 0.28
        if ("heads_up" in vid or ("notification" in vid and top_band)) and el.visible:
            return "heads_up_banner", "notification", None

    if pkg_low == "com.android.systemui" or "clear all" in joined:
        clear_id = None
        for el in snap.elements:
            if not (el.visible and (el.clickable or el.clickable_ancestor_id)):
                continue
            if (el.text or el.desc or "").strip().lower() in ("clear all", "dismiss"):
                clear_id = el.id
                break
        return "notification_shade", "Clear all", clear_id

    if any(k in joined for k in ("how was your trip", "rate your", "enjoying", "★", "review app")):
        dismiss_id, dismiss_lbl = find_dialog_dismiss_element(snap)
        if dismiss_lbl:
            return "rating_sheet", dismiss_lbl, dismiss_id

    if any(k in joined for k in ("update available", "new version", "update app", "what's new")):
        dismiss_id, dismiss_lbl = find_dialog_dismiss_element(snap)
        if dismiss_lbl:
            return "update_sheet", dismiss_lbl, dismiss_id

    return None


def _diagnose_deviation(
    snap: ScreenSnapshot, expected_package: str
) -> tuple[str, str, str | None]:
    """Deterministic diagnosis of deviations returning (kind, detail, element_id)."""
    blocker = _detect_blocker(snap)
    if blocker is not None:
        return blocker

    labels_lower = {
        (el.text or el.desc or "").strip().lower() for el in snap.elements
    }
    labels_text = " ".join(labels_lower)

    # Left app -> launcher / recents / different package
    if expected_package and snap.package != expected_package:
        return "left_app", expected_package, None

    # Unexpected dialog (app update, rating, permission)
    dismiss_id, dismiss_lbl = find_dialog_dismiss_element(snap)
    if dismiss_lbl is not None:
        return "unexpected_dialog", dismiss_lbl, dismiss_id
    if any(
        kw in labels_text
        for kw in ["update", "not now", "later", "rate", "allow", "permission"]
    ):
        return "unexpected_dialog", "Not now", None

    back_id = find_back_element_id(snap)

    # Neighbouring item (e.g. Starred messages)
    if "starred messages" in labels_text or "linked devices" in labels_text:
        detail = (
            "Starred messages"
            if "starred messages" in labels_text
            else "Linked devices"
        )
        return "neighbour_item", detail, back_id

    header = extract_screen_header(snap)
    if header and back_id:
        return "wrong_subscreen", header, back_id

    return "menu_closed_or_differs", header or "", back_id


def _localized_recovery_copy(
    lang: str,
    kind: str,
    detail: str = "",
) -> tuple[str, str]:
    """Return (speech_text, caption_text) in en / ta / hi / ta_mixed."""
    norm = (lang or "en").strip().lower()
    if norm == "ta":
        if kind == "too_many_directives":
            return (
                "நாம் பல படிகள் முயற்சித்துவிட்டோம். இப்போது இங்கே நிறுத்துவோம்.",
                "பல படிகள் ஆகிவிட்டன — பாதுகாப்பாக நிறுத்துகிறேன்.",
            )
        if kind == "repeated_failures":
            return (
                "இந்தப் படி சற்று கடினமாக உள்ளது. இப்போது இங்கே நிறுத்துவோம்.",
                "இந்தப் படி கடினமாக உள்ளது. இப்போது நிறுத்துவோம்.",
            )
        if kind == "left_app":
            return (
                "நீங்கள் செயலியை விட்டு வெளியேறிவிட்டீர்கள். மீண்டும் திறக்கட்டுமா?",
                "செயலியை விட்டு வெளியேறிவிட்டீர்கள். மீண்டும் திறக்கலாமா?",
            )
        if kind in ("unexpected_dialog", "rating_sheet", "update_sheet"):
            return (
                f"ஒரு பாப்-அப் வந்துள்ளது. '{detail}'-ஐத் தட்டவும்.",
                f"பாப்-அப் வந்துள்ளது. அதை மூட '{detail}' தட்டவும்.",
            )
        if kind == "pip_window":
            return (
                "ஒரு சிறிய வீடியோ சாளரம் திரையை மறைக்கிறது. அதை மூடவும்.",
                "சிறிய வீடியோ (PiP) சாளரத்தை மூடவும்.",
            )
        if kind in ("heads_up_banner", "notification_shade"):
            return (
                "அறிவிப்புப் பலகை வந்துள்ளது. மேலே தள்ளி அதை மூடவும்.",
                "notification-ஐ மேலே தள்ளி மூடவும்.",
            )
        if kind == "permission_dialog":
            return (
                f"அனுமதி கேட்கிறது. '{detail}' அல்லது 'Don't allow' தேர்ந்தெடுக்கவும்.",
                f"அனுமதி: '{detail}' தேர்ந்தெடுக்கவும்.",
            )
        if kind in ("neighbour_item", "wrong_subscreen"):
            where = detail or "வேறு திரை"
            return (
                f"நீங்கள் '{where}' திரையில் உள்ளீர்கள். இடது மேல் மூலையில் உள்ள Back அம்புக்குறியைத் தட்டவும்.",
                f"'{where}' திரையில் உள்ளீர்கள். திரும்பிச் செல்ல மேலே உள்ள Back அம்பைத் தட்டவும்.",
            )
        if kind == "menu_closed":
            return (
                "திரை சற்று மாறியுள்ளது. மீண்டும் முயற்சிக்கலாமா அல்லது Back தட்டலாமா?",
                "திரை மாறியுள்ளது. Back தட்டவும் அல்லது மீண்டும் முயற்சிக்கவும்.",
            )
        return (
            "திரை அமைப்பு மாறியுள்ளது. இப்போது நிறுத்துகிறேன்.",
            "திரை மாறியுள்ளது. பாதுகாப்பாக நிறுத்துகிறேன்.",
        )

    if norm == "hi":
        if kind == "too_many_directives":
            return (
                "बहुत सारे चरण हो गए हैं। अब यहीं रोकते हैं।",
                "बहुत अधिक चरण — सुरक्षित रूप से रोक रहा हूँ।",
            )
        if kind == "repeated_failures":
            return (
                "यह चरण थोड़ा कठिन लग रहा है। अभी यहीं रोकते हैं।",
                "यह चरण कठिन है। अभी यहीं रोकते हैं।",
            )
        if kind == "left_app":
            return (
                "आप ऐप से बाहर आ गए हैं। क्या मैं इसे फिर से खोलूँ?",
                "आप ऐप से बाहर आ गए हैं। क्या मैं फिर से खोलूँ?",
            )
        if kind in ("unexpected_dialog", "rating_sheet", "update_sheet"):
            return (
                f"एक पॉप-अप आया है। बंद करने के लिए '{detail}' दबाएँ।",
                f"पॉप-अप आया है। बंद करने के लिए '{detail}' दबाएँ।",
            )
        if kind == "pip_window":
            return (
                "एक छोटा वीडियो स्क्रीन ढक रहा है। कृपया इसे बंद करें।",
                "छोटा वीडियो (PiP) विंडो बंद करें।",
            )
        if kind in ("heads_up_banner", "notification_shade"):
            return (
                "नोटिफिकेशन पैनल ऊपर दिख रहा है। इसे ऊपर स्वाइप कर हटाएँ।",
                "notification हटाने के लिए ऊपर स्वाइप करें।",
            )
        if kind == "permission_dialog":
            return (
                f"अनुमति पूछ रहा है। '{detail}' या 'Don't allow' चुनें।",
                f"अनुमति संवाद: '{detail}' चुनें।",
            )
        if kind in ("neighbour_item", "wrong_subscreen"):
            where = detail or "दूसरी स्क्रीन"
            return (
                f"आप '{where}' स्क्रीन पर हैं। वापस जाने के लिए ऊपर बाएँ Back तीर दबाएँ।",
                f"आप '{where}' पर हैं। वापस जाने के लिए ऊपर बाएँ Back बटन दबाएँ।",
            )
        if kind == "menu_closed":
            return (
                "मेनू थोड़ा अलग दिख रहा है। वापस जाएँ या फिर से कोशिश करें।",
                "मेनू अलग दिख रहा है। Back दबाएँ या फिर से कोशिश करें।",
            )
        return (
            "स्क्रीन बदल गई है। अभी रोक रहा हूँ।",
            "स्क्रीन लेआउट बदल गया। सुरक्षित रूप से रोक रहा हूँ।",
        )

    if norm == "ta_mixed":
        if kind == "too_many_directives":
            return (
                "Naama neraya neram muyarchi pannittom. Ippo niruthalaam.",
                "Too many steps — stopping safely.",
            )
        if kind == "repeated_failures":
            return (
                "Idhu konjam kashtama irukku. Ippo niruthalaam.",
                "This step is tricky. Let's pause here for now.",
            )
        if kind == "left_app":
            return (
                "Neenga app-la irundhu veliya vandhutteenga. Thirumba thirakkatta?",
                "You left the app. Tap to open it again?",
            )
        if kind in ("unexpected_dialog", "rating_sheet", "update_sheet"):
            return (
                f"Oru popup vandhirukku. '{detail}' thodunga.",
                f"A popup appeared. Tap '{detail}' to dismiss it.",
            )
        if kind == "pip_window":
            return (
                "Oru chinna video window screen-a maraikkudhu. Adha close pannunga.",
                "Close or drag away the small video window.",
            )
        if kind in ("heads_up_banner", "notification_shade"):
            return (
                "Notification banner mela irukku. Mela swipe panni close pannunga.",
                "Swipe up to dismiss the notification panel.",
            )
        if kind == "permission_dialog":
            return (
                f"Permission kekkudhu. '{detail}' thodunga.",
                f"Permission popup: tap '{detail}' or deny.",
            )
        if kind in ("neighbour_item", "wrong_subscreen"):
            where = detail or "another screen"
            return (
                f"Adhu {where} thirandhuduchu. Mela idadhu pakkam back arrow thodunga.",
                f"You're on {where}. Tap the Back arrow at top left to go back.",
            )
        if kind == "menu_closed":
            return (
                "Screen konjam vera maadhiri irukku. Back thottu thirumba try pannalama?",
                "The menu looks different. Tap Back to return or try again.",
            )
        return (
            "Screen maari irukku. Ippo niruthalaam.",
            "Screen layout changed. Stopping safely.",
        )

    # Default English
    if kind == "too_many_directives":
        return (
            "We've tried many steps already. Let's stop safely here.",
            "Too many steps — stopping safely.",
        )
    if kind == "repeated_failures":
        return (
            "This step looks tricky. Let's pause here for now.",
            "This step is tricky. Let's pause here for now.",
        )
    if kind == "left_app":
        return (
            "You left the app. Shall I open it again?",
            "We left the app. Shall I open it again?",
        )
    if kind in ("unexpected_dialog", "rating_sheet", "update_sheet"):
        return (
            f"A popup appeared. Tap '{detail}' to close it.",
            f"A popup appeared. Tap '{detail}' to dismiss it.",
        )
    if kind == "pip_window":
        return (
            "A small floating video window is on screen. Close or drag it away.",
            "Close the small floating video window to continue.",
        )
    if kind == "heads_up_banner":
        return (
            "A notification banner appeared at the top. Wait or swipe it up.",
            "Swipe up to dismiss the notification banner.",
        )
    if kind == "notification_shade":
        return (
            "The notification panel is open. Swipe up to close notifications.",
            "Swipe up or tap Clear all to close the notification panel.",
        )
    if kind == "permission_dialog":
        return (
            f"Permission dialog shown. Tap '{detail}' if you trust this app.",
            f"Permission prompt: choose '{detail}' or Don't allow.",
        )
    if kind in ("neighbour_item", "wrong_subscreen"):
        where = detail or "a different screen"
        return (
            f"You are on {where}. Tap the Back arrow at the top left to go back.",
            f"That opened {where}. Tap the Back arrow at top left.",
        )
    if kind == "menu_closed":
        return (
            "This screen looks different. Go back or try again.",
            "The menu looks different. Tap Go Back or try again.",
        )
    return (
        "The screen layout changed. Stopping safely.",
        "Screen layout changed. Stopping safely.",
    )


async def recover_node(state: SessionState) -> dict[str, Any]:
    """
    Apply loop guards (J3) and diagnose deviation with assisted Back navigation (04 §6).
    """
    if state.directive is not None:
        return {}

    lang = state.prefs.language if state.prefs else "en"

    # Loop guard 1: max 25 directives per task
    if state.directive_count >= MAX_DIRECTIVES_PER_TASK:
        sp, cap = _localized_recovery_copy(lang, "too_many_directives")
        return {
            "phase": "done",
            "directive": EndDirective(
                speech_text=sp,
                caption_text=cap,
                summary="Directive limit reached",
            ).model_dump(),
        }

    # Loop guard 2: max 3 failures per step (4th failure -> graceful exit)
    if state.failures_this_step > MAX_FAILURES_PER_STEP:
        sp, cap = _localized_recovery_copy(lang, "repeated_failures")
        return {
            "phase": "done",
            "directive": EndDirective(
                speech_text=sp,
                caption_text=cap,
                summary="Stopped after repeated step failures",
            ).model_dump(),
        }

    if state.snapshot is None or state.plan is None:
        return {}

    snap = ScreenSnapshot.model_validate(state.snapshot)
    plan = Plan.model_validate(state.plan)
    diagnosis, detail, target_el_id = _diagnose_deviation(snap, plan.app_package)

    if diagnosis == "left_app":
        sp, cap = _localized_recovery_copy(lang, "left_app")
        return {
            "phase": "recovering",
            "directive": ProposeActionDirective(
                action_type="OPEN_APP",
                package=plan.app_package,
                speech_text=sp,
                caption_text=cap,
            ).model_dump(),
        }

    if diagnosis == "unexpected_dialog":
        sp, cap = _localized_recovery_copy(lang, diagnosis, detail)
        return {
            "phase": "recovering",
            "directive": SpeakDirective(
                speech_text=sp,
                caption_text=cap,
            ).model_dump(),
        }

    if diagnosis in (
        "rating_sheet",
        "update_sheet",
        "pip_window",
        "heads_up_banner",
        "notification_shade",
        "permission_dialog",
    ):
        sp, cap = _localized_recovery_copy(lang, diagnosis, detail)
        if target_el_id is not None:
            return {
                "phase": "recovering",
                "directive": GuideStepDirective(
                    snapshot_id=snap.snapshot_id,
                    step_id=f"recover_blocker_{state.current_step}",
                    step_index=state.current_step + 1,
                    step_total=max(len(plan.steps), 1),
                    target_id=target_el_id,
                    speech_text=sp,
                    caption_text=cap,
                ).model_dump(),
            }
        return {
            "phase": "recovering",
            "directive": SpeakDirective(
                speech_text=sp,
                caption_text=cap,
            ).model_dump(),
        }

    if diagnosis in ("neighbour_item", "wrong_subscreen"):
        sp, cap = _localized_recovery_copy(lang, diagnosis, detail)
        if target_el_id is not None:
            return {
                "phase": "recovering",
                "directive": GuideStepDirective(
                    snapshot_id=snap.snapshot_id,
                    step_id=f"recover_back_{state.current_step}",
                    step_index=state.current_step + 1,
                    step_total=max(len(plan.steps), 1),
                    target_id=target_el_id,
                    speech_text=sp,
                    caption_text=cap,
                ).model_dump(),
            }
        return {
            "phase": "recovering",
            "directive": SpeakDirective(
                speech_text=sp,
                caption_text=cap,
            ).model_dump(),
        }

    # Layout differs -> if a Back control is visible, highlight it; otherwise allow one re-plan
    if state.replans < MAX_REPLANS_PER_TASK:
        sp, cap = _localized_recovery_copy(lang, "menu_closed")
        if target_el_id is not None and detail:
            sp, cap = _localized_recovery_copy(lang, "wrong_subscreen", detail)
            return {
                "replans": state.replans + 1,
                "recipe_stale": True,
                "phase": "recovering",
                "directive": GuideStepDirective(
                    snapshot_id=snap.snapshot_id,
                    step_id=f"recover_back_{state.current_step}",
                    step_index=state.current_step + 1,
                    step_total=max(len(plan.steps), 1),
                    target_id=target_el_id,
                    speech_text=sp,
                    caption_text=cap,
                ).model_dump(),
            }
        return {
            "replans": state.replans + 1,
            "recipe_stale": True,
            "phase": "recovering",
            "directive": AskDirective(
                speech_text=sp,
                caption_text=cap,
                chips=["Back", "Stop"],
            ).model_dump(),
        }

    sp, cap = _localized_recovery_copy(lang, "stopped")
    return {
        "phase": "done",
        "directive": EndDirective(
            speech_text=sp,
            caption_text=cap,
            summary="Stopped after layout mismatch",
        ).model_dump(),
    }
