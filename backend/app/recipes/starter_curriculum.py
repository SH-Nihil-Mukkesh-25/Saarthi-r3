"""T5 Verified Starter Curriculum — 15 beginner phone skills backed by seeded KB tasks."""
from __future__ import annotations

from typing import Literal, TypedDict

CurriculumTier = Literal["everyday_basics", "family_media", "staying_safe"]


class CurriculumEntry(TypedDict):
    id: str
    tier: CurriculumTier
    app: str
    package: str
    safe_practice: bool
    title: dict[str, str]
    prompt: dict[str, str]


STARTER_CURRICULUM: tuple[CurriculumEntry, ...] = (
    {
        "id": "sys.font_size",
        "tier": "everyday_basics",
        "app": "Settings",
        "package": "com.android.settings",
        "safe_practice": True,
        "title": {
            "en": "Bigger phone text",
            "ta": "எழுத்துக்களைப் பெரிதாக்கு",
            "hi": "फ़ोन का टेक्स्ट बड़ा करें",
        },
        "prompt": {
            "en": "Make my phone text bigger",
            "ta": "என் ஃபோன் எழுத்தை பெரிதாக்கவும்",
            "hi": "मेरे फ़ोन का टेक्स्ट बड़ा करें",
        },
    },
    {
        "id": "sys.brightness",
        "tier": "everyday_basics",
        "app": "Settings",
        "package": "com.android.settings",
        "safe_practice": True,
        "title": {
            "en": "Brighter screen",
            "ta": "திரை வெளிச்சத்தைக் கூட்டு",
            "hi": "स्क्रीन की चमक बढ़ाएँ",
        },
        "prompt": {
            "en": "Make screen brighter",
            "ta": "திரை வெளிச்சம் கூட்டவும்",
            "hi": "स्क्रीन की चमक बढ़ाएँ",
        },
    },
    {
        "id": "sys.torch",
        "tier": "everyday_basics",
        "app": "Quick Settings",
        "package": "com.android.settings",
        "safe_practice": True,
        "title": {
            "en": "Turn on flashlight",
            "ta": "டார்ச் லைட் போடு",
            "hi": "टॉर्च लाइट चालू करें",
        },
        "prompt": {
            "en": "Turn on phone flashlight",
            "ta": "டார்ச் லைட் இயக்கவும்",
            "hi": "फ़ोन की टॉर्च चालू करें",
        },
    },
    {
        "id": "sys.wifi_connect",
        "tier": "everyday_basics",
        "app": "Settings",
        "package": "com.android.settings",
        "safe_practice": True,
        "title": {
            "en": "Connect to Wi-Fi",
            "ta": "Wi-Fi இணைக்கவும்",
            "hi": "Wi-Fi से जुड़ें",
        },
        "prompt": {
            "en": "Connect to Wi-Fi",
            "ta": "Wi-Fi-ல் இணைக்கவும்",
            "hi": "Wi-Fi से कनेक्ट करें",
        },
    },
    {
        "id": "sys.volume_ring",
        "tier": "everyday_basics",
        "app": "Settings",
        "package": "com.android.settings",
        "safe_practice": True,
        "title": {
            "en": "Louder ringtone",
            "ta": "ரிங்டோன் சத்தத்தைக் கூட்டு",
            "hi": "रिंगटोन की आवाज़ बढ़ाएँ",
        },
        "prompt": {
            "en": "Make phone ringtone louder",
            "ta": "போன் ரிங்டோன் சத்தத்தை அதிகரிக்கவும்",
            "hi": "रिंगटोन की आवाज़ तेज़ करें",
        },
    },
    {
        "id": "clock.set_alarm",
        "tier": "everyday_basics",
        "app": "Clock",
        "package": "com.google.android.deskclock",
        "safe_practice": False,
        "title": {
            "en": "Set morning alarm",
            "ta": "காலை அலாரம் வை",
            "hi": "सुबह का अलार्म लगाएँ",
        },
        "prompt": {
            "en": "Set an alarm for 7 AM",
            "ta": "காலை 7 மணிக்கு அலாரம் வைக்கவும்",
            "hi": "सुबह 7 बजे का अलार्म लगाएँ",
        },
    },
    {
        "id": "contacts.save_number",
        "tier": "family_media",
        "app": "Contacts",
        "package": "com.google.android.contacts",
        "safe_practice": False,
        "title": {
            "en": "Save a new number",
            "ta": "புதிய எண் சேமிக்கவும்",
            "hi": "नया नंबर सेव करें",
        },
        "prompt": {
            "en": "Save a new contact number",
            "ta": "புதிய தொடர்பு எண்ணைச் சேமிக்கவும்",
            "hi": "नया संपर्क नंबर सेव करें",
        },
    },
    {
        "id": "phone.call_contact",
        "tier": "family_media",
        "app": "Phone",
        "package": "com.google.android.dialer",
        "safe_practice": False,
        "title": {
            "en": "Call a family member",
            "ta": "குடும்பத்திற்கு அழைப்பு",
            "hi": "परिवार को कॉल करें",
        },
        "prompt": {
            "en": "Call a saved contact",
            "ta": "சேமித்த எண்ணுக்கு கால் செய்யவும்",
            "hi": "सेव किए नंबर पर कॉल करें",
        },
    },
    {
        "id": "wa.font_size",
        "tier": "family_media",
        "app": "WhatsApp",
        "package": "com.whatsapp",
        "safe_practice": True,
        "title": {
            "en": "Bigger WhatsApp text",
            "ta": "WhatsApp எழுத்துப் பெரிதாக்கு",
            "hi": "WhatsApp का टेक्स्ट बड़ा करें",
        },
        "prompt": {
            "en": "Make WhatsApp font size large",
            "ta": "WhatsApp எழுத்தை பெரிதாக்கவும்",
            "hi": "WhatsApp का फ़ॉन्ट बड़ा करें",
        },
    },
    {
        "id": "wa.voice_message",
        "tier": "family_media",
        "app": "WhatsApp",
        "package": "com.whatsapp",
        "safe_practice": False,
        "title": {
            "en": "Send voice message",
            "ta": "குரல் செய்தி அனுப்பு",
            "hi": "आवाज़ संदेश भेजें",
        },
        "prompt": {
            "en": "Send a voice message on WhatsApp",
            "ta": "WhatsApp-ல் குரல் செய்தி அனுப்பவும்",
            "hi": "WhatsApp पर वॉइस मैसेज भेजें",
        },
    },
    {
        "id": "wa.video_call",
        "tier": "family_media",
        "app": "WhatsApp",
        "package": "com.whatsapp",
        "safe_practice": False,
        "title": {
            "en": "WhatsApp video call",
            "ta": "WhatsApp வீடியோ கால்",
            "hi": "WhatsApp वीडियो कॉल",
        },
        "prompt": {
            "en": "Make a WhatsApp video call",
            "ta": "WhatsApp-ல் வீடியோ கால் செய்யவும்",
            "hi": "WhatsApp पर वीडियो कॉल करें",
        },
    },
    {
        "id": "photos.share_to_whatsapp",
        "tier": "family_media",
        "app": "Photos",
        "package": "com.google.android.apps.photos",
        "safe_practice": False,
        "title": {
            "en": "Share photo to WhatsApp",
            "ta": "படத்தை WhatsApp-ல் அனுப்பு",
            "hi": "फ़ोटो WhatsApp पर भेजें",
        },
        "prompt": {
            "en": "Share a photo from Gallery to WhatsApp",
            "ta": "கேலரியில் இருந்து புகைப்படம் WhatsApp-ல் அனுப்பவும்",
            "hi": "गैलरी से फ़ोटो WhatsApp पर भेजें",
        },
    },
    {
        "id": "yt.captions",
        "tier": "family_media",
        "app": "YouTube",
        "package": "com.google.android.youtube",
        "safe_practice": True,
        "title": {
            "en": "Turn on YouTube captions",
            "ta": "YouTube எழுத்து விளக்கம்",
            "hi": "YouTube कैप्शन चालू करें",
        },
        "prompt": {
            "en": "Turn on captions on YouTube",
            "ta": "YouTube வீடியோவில் captions இயக்கவும்",
            "hi": "YouTube वीडियो में कैप्शन चालू करें",
        },
    },
    {
        "id": "wa.block_contact",
        "tier": "staying_safe",
        "app": "WhatsApp",
        "package": "com.whatsapp",
        "safe_practice": False,
        "title": {
            "en": "Block suspicious caller",
            "ta": "சந்தேக எண்ணை Block செய்",
            "hi": "संदिग्ध नंबर ब्लॉक करें",
        },
        "prompt": {
            "en": "Block an unknown contact on WhatsApp",
            "ta": "WhatsApp-ல் தெரியாத எண்ணை Block செய்யவும்",
            "hi": "WhatsApp पर अनजान नंबर ब्लॉक करें",
        },
    },
    {
        "id": "sys.app_notifications_off",
        "tier": "staying_safe",
        "app": "Settings",
        "package": "com.android.settings",
        "safe_practice": True,
        "title": {
            "en": "Stop noisy notifications",
            "ta": "தொந்தரவு அறிவிப்புகளை நிறுத்து",
            "hi": "परेशान करने वाले नोटिफिकेशन बंद करें",
        },
        "prompt": {
            "en": "Turn off notifications for an app",
            "ta": "ஒரு செயலியின் notification-ஐ நிறுத்தவும்",
            "hi": "किसी ऐप के नोटिफिकेशन बंद करें",
        },
    },
)


def curriculum_for_tier(tier: CurriculumTier) -> list[CurriculumEntry]:
    """Return ordered curriculum tasks belonging to one confidence tier."""
    return [entry for entry in STARTER_CURRICULUM if entry["tier"] == tier]
