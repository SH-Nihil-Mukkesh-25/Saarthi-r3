# Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
# mypy: ignore-errors
"""Text normalization, multilingual word lists, intent rules and time windows (no I/O)."""

from __future__ import annotations

import os
import re
import unicodedata
from datetime import datetime
from functools import lru_cache
from zoneinfo import ZoneInfo

import numpy as np

from .embed import embedder

DAY = 86400.0


TZ = ZoneInfo(os.environ.get("CONTEXT_TZ", "Asia/Kolkata"))  # one clock for every "today/yesterday/subah" decision


def _local(ts: float) -> datetime:
    return datetime.fromtimestamp(ts, TZ)


WHY = {"bm25": "bm25", "dense": "vector", "entity": "graph", "graph": "graph", "time": "recent"}


IMPORTANCE = {
    "action": 2,
    "medication": 5,
    "person": 4,
    "doctor": 4,
    "condition": 4,
    "relation": 4,
    "routine": 4,
    "preference": 3,
    "fact": 3,
    "event": 3,
    "dose_event": 3,
    "episode": 2,
}


# shared in a household file (the family graph); everything else is personal
SHARED_KINDS = {"person", "relation", "doctor"}


TAU = {"episode": 30 * DAY, "event": 14 * DAY, "turn": 7 * DAY}  # recency decay; other kinds don't decay


PROFILE_ORDER = {"medication": 0, "person": 1, "doctor": 2, "condition": 3, "routine": 4, "preference": 5, "place": 6}


CHANNELS = ("dense", "bm25", "entity", "graph", "time")


DATED = {"episode", "event", "turn", "dose_event", "action"}


STATE_KINDS = {"medication", "routine", "preference", "person", "doctor", "condition", "relation"}


TITLES = {"dr", "mr", "mrs", "ms", "aunty", "aunti", "uncle", "ji", "sahab", "sir", "madam"}


# --- text normalization -------------------------------------------------------
_TOK = re.compile(r"[\wऀ-෿‌‍]+")


# ponytail: heuristic romanization folding (dawai/davaai/davai collide); swap for a transliterator if recall suffers
_FOLD = [(re.compile(p), r) for p, r in [("ph", "f"), ("w", "v"), ("aa", "a"), ("ee", "i"), ("oo", "u"), (r"([b-df-hj-np-tv-z])\1", r"\1")]]


def fold(s: str) -> list[str]:
    out = []
    for t in _TOK.findall(unicodedata.normalize("NFC", s).lower()):
        if t.isascii():
            for p, r in _FOLD:
                t = p.sub(r, t)
            if len(t) < 2 and not t.isdigit():
                continue
        out.append(t)
    return out


def _fset(words: str) -> set[str]:
    return {t for w in words.split() for t in fold(w)}


STOP = _fset("""the a an is are was were be what when where who whom which how do does did i my me mine to of in on at
 for and or it its you your should can could will would please tell saarthi us we our this that there have has had am
 any some about with from up get give let lets s hai ka ki ke ko kya kab kaun kahan kaise se mein mujhe mera meri mere
 aur toh ho na nahi bhi yeh ye vo voh woh tha thi the ji
 है का की के को क्या मेरी मेरा मेरे में से और तो भी""")


ACK = _fset("""thank thanks you ok okay haan ha han hmm theek thik hai accha acha achha hello hi hey saarthi namaste bye good
 morning night dhanyavad shukriya yes no nahi sure fine great nice ji beta beti जी हाँ हां ठीक है धन्यवाद नमस्ते शुक्रिया
 अच्छा बेटा बेटी""")


WEEKDAYS = {
    t: i
    for i, ws in enumerate(
        [
            "monday somvar",
            "tuesday mangalvar",
            "wednesday budhvar",
            "thursday guruvar",
            "friday shukravar",
            "saturday shanivar",
            "sunday ravivar itvar",
        ]
    )
    for t in _fset(ws)
}


T_YESTERDAY, T_TODAY = _fset("yesterday kal कल ನಿನ್ನೆ"), _fset("today aaj tonight आज ಇವತ್ತು")


T_JUST = _fset("abhi abi just earlier recently अभी थोड़ी")


T_HABIT = _fset("every daily roz roj rozana har usually always हर रोज़ रोज रोजाना")


# part of the day -> (start hour, end hour) on the chosen day; night runs past midnight
PARTS = {
    t: hours
    for words, hours in [
        ("morning subah subha savere सुबह सवेरे ಬೆಳಿಗ್ಗೆ", (4, 12)),
        ("afternoon dopahar dupahar दोपहर ಮಧ್ಯಾಹ್ನ", (12, 16)),
        ("evening shaam sham शाम ಸಂಜೆ", (16, 21)),
        ("night tonight raat rat रात ರಾತ್ರಿ", (19, 28)),
    ]
    for t in _fset(words)
}


# conversational/episodic cues: the query is about what happened, so the recent-episodes block rides along
EPISODIC = _fset("""did happened said saying told talked talk talking doing conversation discuss earlier before remember
 was were bataya batayi maine humne hamne kiya hua bola boli kaha kahi baat pehle abhi suna dekha tha thi मैंने हमने किया कहा
 बोला बोली बताया बताई बात पहले अभी हुआ सुना देखा था थी""")


T_LAST, T_TIME, T_WEEK = _fset("last pichli pichle पिछली पिछले"), _fset("time baar बार"), _fset("week hafte hafta हफ्ते सप्ताह")


MONTHS = {m: i + 1 for i, m in enumerate("jan feb mar apr may jun jul aug sep oct nov dec".split())}


MONTH_WORDS = _fset("january february march april june july august september october november december")


# relation word -> extra aliases, so "call my son" / "beta ko phone" link to the person
RELATION_ALIASES = {
    "son": "beta bete बेटा बेटे",
    "daughter": "beti बेटी",
    "daughter-in-law": "bahu बहू",
    "son-in-law": "damad दामाद",
    "granddaughter": "poti potI naatin पोती नातिन",
    "grandson": "pota naati पोता नाती",
    "husband": "pati पति पतिदेव spouse",
    "wife": "patni biwi पत्नी बीवी spouse",
    "brother": "bhai भाई",
    "sister": "behen बहन",
    "mother": "maa mummy माँ",
    "father": "papa pitaji पिताजी",
    "doctor": "daktar डॉक्टर",
    "neighbour": "padosi neighbor पड़ोसी",
    "neighbor": "padosi neighbour पड़ोसी",
    "friend": "dost saheli दोस्त सहेली",
    "maid": "bai kaamvali कामवाली",
    "milkman": "doodhwala दूधवाला",
    "priest": "pujari पुजारी",
}


# --- intent routing (no LLM): rules first, then the nearest prototype by the query embedding -------------------
# budget: per-intent token cap; kinds: what the facts section may hold (None = anything); profile: always-on kinds;
# doses: add today's dose status per medicine; recent: add the last conversations
INTENTS = {
    "howto": dict(budget=0, profile=()),  # "how do I turn on WiFi": the screen is the context, memory adds nothing
    "call": dict(budget=250, kinds={"person", "doctor", "relation"}, profile=("person", "doctor"), top_k=2),
    "medicine": dict(
        budget=450, kinds={"medication", "dose_event", "condition", "doctor", "episode", "fact"}, profile=("medication",), doses=True
    ),
    "health": dict(
        budget=550,
        kinds={"condition", "doctor", "medication", "dose_event", "episode", "event", "fact"},
        profile=("condition", "doctor"),
        doses=True,
    ),
    "routine": dict(budget=400, kinds={"routine", "preference", "medication", "event", "fact"}, profile=("routine", "preference")),
    # open questions: the hybrid ranking's top k (graph expansion included) instead of a narrow adaptive pack
    # (tuned on LoCoMo dev conversations 0-3 only: top 35 by fused rank, entity/graph expansion x1.5 for multi-hop,
    # extracted facts x1.3 over the raw lines they came from; the budget still caps the pack)
    "conversational": dict(
        budget=800, profile=(), recent=True, now=True, top_k=35, extracted_boost=1.3, weights={"graph": 1.5, "entity": 1.5}
    ),
    "general": dict(
        budget=None,
        profile=("medication", "person", "routine"),
        recent=True,
        top_k=35,
        extracted_boost=1.3,
        weights={"graph": 1.5, "entity": 1.5},
    ),
    # "वो वाला वीडियो", "do that again", "the link Ravi sent": the exact past action and its ref first
    "reference": dict(budget=350, kinds={"action", "episode", "preference"}, profile=(), actions=True),
    # "play bhajans" / "open that video": the last things she played and what she likes, nothing else
    "media": dict(budget=300, kinds={"action", "preference"}, profile=("preference",), actions=True, top_k=4),
    # "take me to the temple" / "book an Uber": her saved places and recent rides
    "travel": dict(budget=300, kinds={"place", "action", "event"}, profile=("place",), actions=True, top_k=4),
}


R_HOWTO_Q = _fset("how kaise kaisa tarika कैसे तरीका")


R_DEVICE = _fset("""wifi vifi bluetooth settings setting volume brightness whatsapp camera torch flashlight screen font
 ringtone internet data app apps update photo photos video youtube button battery charge charging mobile phone""")


R_CALL = _fset("call phone dial ring lagao lagaao milao number contact baat कॉल फ़ोन फोन नंबर मिलाओ लगाओ")


R_MED = _fset("""medicine medicines medication medications tablet tablets pill pills dose doses dawai dawa davai dawaiyan
 goli goliyan capsule syrup drops sachet vitamin leni lena metformin amlodipine atorvastatin telmisartan insulin thyroxine
 दवा दवाई दवाइयाँ गोली गोलियाँ टैबलेट खुराक""")


# "kal raat wali li thi?": a dose question with no medicine word (took + which one / when)
R_TOOK = _fset("li liya lii le khayi khaai khai taken took ले ली लिया खाई खा")


# "I already took it", "ले ली", "खा ली": nothing but a 'took' -> a dose confirmation, answer from today's log
R_TOOK_FILLER = _fset("already it them that this have has had haan han ji yes maine hai haa पहले ही मैंने हाँ जी है")


# "एक और ले लूँ?", "क्या मैं दो गोली ले लूँ?", "Should I take one more?": a dose-quantity question (safety!)
R_TAKE = _fset("take taking have eat le lu lun loon lena kha khaa khau ले लूँ लूं लेलूँ खा खाऊँ खालूँ")


R_QTY = _fset("another extra double more one two second ek aur do dabal एक और दो डबल दूसरी ज़्यादा ज्यादा")


R_HEALTH = _fset("""doctor dr health pain dard sugar bp pressure diabetes cholesterol fever bukhar dizzy chakkar checkup
 hospital clinic appointment report test sick unwell bimar बीमार दर्द डॉक्टर शुगर बुखार चक्कर अस्पताल""")


R_ROUTINE = _fset("routine schedule daily every usually habit roz rozana hamesha रोज़ रोज हमेशा")


R_PLAY = _fset(
    "play played playing video videos youtube song songs gaana bhajan bhajans music lagao chalao chala sunao वीडियो गाना भजन लगाओ चलाओ सुनाओ"
)


R_TRAVEL = _fset("""go going goto uber ola cab taxi auto ride rapido directions route rasta map maps reach jana jaana chalna
 जाना रास्ता कैब ऑटो पहुँचना""")


R_VEHICLE = _fset("""auto autos autorickshaw rickshaw cab cabs taxi uber ola rapido car gaadi gadi gaddi
 ऑटो रिक्शा कैब टैक्सी गाड़ी गाडी कार""")


R_GOING = _fset("jaana jana jaane chalo chalna pahunchao जाना जाने चलो चलना पहुँचाओ")  # "mandir jaana hai", "le chalo"


R_AGAIN = _fset("again dobara dubara phirse wahi vahi same वही दोबारा दुबारा")


R_THAT = _fset("vo voh wo woh that us उस वो वह")


R_WALA = _fset("wala wali vala vali वाला वाली वाले")


R_SENT = _fset("sent bheja bheji forward forwarded भेजा भेजी")


R_REFTHING = _fset("video link song gaana bhajan movie photo message place cab vidio वीडियो लिंक गाना भजन")


PROTOTYPES = {
    "call": ["Call my son", "Phone Ravi", "Dial the doctor's number", "What is Lakshmi's phone number?"],
    "medicine": ["Which tablet do I take at night?", "Did I take my medicine?", "What is my sugar medicine dose?"],
    "health": ["My knee hurts", "When is my doctor appointment?", "What did the doctor say about my sugar?"],
    "routine": ["What do I do every morning?", "When does the milkman come?", "What time is my walk?"],
    "howto": ["How do I turn on WiFi?", "How do I send a photo on WhatsApp?", "How do I increase the volume?"],
    "conversational": ["What did we talk about?", "What did I do yesterday?", "What happened this morning?"],
}


def is_reference(s: set[str]) -> bool:
    """'do that again', 'वो वाला वीडियो', 'जो कल देखा था', 'पिछली बार वाला', 'the link Ravi sent'."""
    return bool(
        s & R_AGAIN
        or (s & R_WALA and (s & R_THAT or s & T_LAST))
        or ({"jo", "जो"} & s and s & EPISODIC)
        or (s & R_REFTHING and (s & R_SENT or s & R_THAT and s & EPISODIC))
    )


def classify(toks: list[str], q: np.ndarray | None = None) -> str | None:
    """Rules on the folded query; None means 'ask the prototypes' (needs the query embedding)."""
    s = set(toks)
    if s & R_HOWTO_Q and s & R_DEVICE and not s & R_MED:
        return "howto"
    if s & R_TAKE and s & R_QTY and not s & (R_PLAY | R_CALL):  # "एक और ले लूँ?": her medicines + today's log
        return "medicine"
    if is_reference(s) and not (s & (R_HEALTH | R_MED) and not s & R_REFTHING):  # "my knee hurts again" is health
        return "reference"
    if s & R_MED or (s & R_TOOK and s & (R_WALA | T_YESTERDAY | T_TODAY | set(PARTS))):
        return "medicine"
    if s & R_TOOK and not s - R_TOOK - R_TOOK_FILLER - STOP:  # "I already took it?", "ले ली"
        return "medicine"
    episodic = bool(s & (EPISODIC | T_JUST | T_YESTERDAY | T_TODAY | set(WEEKDAYS))) and not s & T_HABIT
    if s & R_VEHICLE or (s & R_GOING and not s & R_MED):  # "call an auto", "गाड़ी बुला दो", "मंदिर जाना है, ऑटो बुला दो"
        return "travel"  # a ride, even with 'call/bula': her places and recent rides, not a contact card
    if s & R_CALL and not episodic:
        return "call"
    if s & R_TRAVEL and not s & R_MED:  # "I want to go to Ramji City", "uber book karo": her saved places + past rides
        return "travel"
    if s & R_PLAY and not s & R_MED:  # "play bhajans", "open that 3Blue1Brown video": what she played, what she likes
        return "media"
    if s & R_HEALTH:
        return "health"
    if episodic:
        return "conversational"
    if s & R_ROUTINE:
        return "routine"
    if q is None:
        return None
    sims = {k: float(v @ q) for k, v in _prototypes().items()}
    best = max(sims, key=sims.get)
    return best if sims[best] >= 0.86 else "general"


@lru_cache(maxsize=1)
def _prototypes() -> dict[str, np.ndarray]:
    out = {}
    for k, qs in PROTOTYPES.items():
        v = np.mean([embedder().query(x) for x in qs], axis=0)
        out[k] = v / np.linalg.norm(v)
    return out


RELATION_WORDS = {t for k, v in RELATION_ALIASES.items() for t in fold(k.replace("-", " ") + " " + v)} - STOP


def _ts(v) -> float | None:
    """Epoch seconds from a number or an ISO date; None for missing or unparseable (LLM-written dates can be '200?')."""
    if v is None or v == "":
        return None
    if isinstance(v, (int, float)):
        return float(v)
    try:
        return datetime.fromisoformat(str(v).replace("Z", "+00:00")).timestamp()
    except ValueError:
        m = re.match(r"(\d{4})-(\d{2})-(\d{2})", str(v))
        return datetime(int(m.group(1)), int(m.group(2)), int(m.group(3))).timestamp() if m else None


def _safe(name: str) -> str:
    if not re.fullmatch(r"[A-Za-z0-9_][A-Za-z0-9_.-]{0,63}", name or ""):
        raise ValueError(f"bad tenant/user id: {name!r}")
    return name


def time_range(toks: list[str], now: float, raw: str = "", episodic: bool = True) -> tuple[float, float] | None:
    """Explicit time words -> [start, end) epoch window. Day words (aaj/kal/yesterday/Tuesday/14 Nov/October/
    last week) combine with a part of the day (subah/morning, dopahar, shaam, raat/last night); "abhi"/"just now"
    is the last 3 hours. Habitual phrasing ("every morning", "roz") has no window."""
    s = set(toks)
    if s & T_HABIT:
        return None
    d = _local(now)
    day0 = d.replace(hour=0, minute=0, second=0, microsecond=0).timestamp()
    tz = TZ
    part = next((PARTS[t] for t in toks if t in PARTS), None)
    day = None  # (start of a single day) or a full window
    if s & T_YESTERDAY or (part == PARTS["night"] and s & T_LAST):  # "kal", "last night"
        day = day0 - DAY
    elif s & T_TODAY:
        day = day0
    elif s & T_LAST and s & T_TIME:  # "last time": recent, newest first
        return now - 30 * DAY, now
    elif s & T_WEEK:
        return day0 - 13 * DAY, now  # "last week" said on a Saturday can mean 13 days back
    elif s & T_JUST:
        return now - 3 * 3600, now
    else:
        for t in toks:
            if t in WEEKDAYS:
                day = day0 - ((d.weekday() - WEEKDAYS[t]) % 7 or 7) * DAY
                break
    low = raw.lower()
    if day is None:
        for m in re.finditer(
            r"(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?([a-z]{3})[a-z]*(?:,?\s+(\d{4}))?|([a-z]{3})[a-z]*\s+(\d{1,2})(?!\d)(?:,?\s+(\d{4}))?",
            low,
        ):
            dd, mon, yr = (m.group(1), m.group(2), m.group(3)) if m.group(1) else (m.group(5), m.group(4), m.group(6))
            if mon in MONTHS and 1 <= int(dd) <= 31:
                day = datetime(int(yr) if yr else d.year, MONTHS[mon], int(dd), tzinfo=tz).timestamp()
                break
    if day is None and not part:  # "in July 2022", "in 2022"
        m = re.search(r"\b(january|february|march|april|may|june|july|august|september|october|november|december)\s+(\d{4})\b", low)
        if m:
            mo, yr = MONTHS[m.group(1)[:3]], int(m.group(2))
            return (datetime(yr, mo, 1, tzinfo=tz).timestamp(), datetime(yr + (mo == 12), mo % 12 + 1, 1, tzinfo=tz).timestamp())
        m = re.search(r"\b(?:in|during|of)\s+((?:19|20)\d{2})\b", low)
        if m:
            yr = int(m.group(1))
            return datetime(yr, 1, 1, tzinfo=tz).timestamp(), datetime(yr + 1, 1, 1, tzinfo=tz).timestamp()
    if day is None and not part:
        for t in toks:  # a bare month: "in October"
            if len(t) >= 3 and t[:3] in MONTHS and (t in MONTH_WORDS):
                mo = MONTHS[t[:3]]
                yr = d.year if mo <= d.month else d.year - 1
                a = datetime(yr, mo, 1, tzinfo=tz)
                b = datetime(yr + (mo == 12), mo % 12 + 1, 1, tzinfo=tz)
                return a.timestamp(), b.timestamp()
        return None
    if part:
        if day is None and not (episodic or "this" in s):  # "raat ko kaunsi dawai": habitual, not last night
            return None
        if day is None:  # "subah kya kiya": this morning, or yesterday's if this morning hasn't started
            day = day0 if day0 + part[0] * 3600 <= now else day0 - DAY
        return day + part[0] * 3600, day + part[1] * 3600
    return day, day + DAY


def _tokens(text: str) -> int:
    return max(1, len(text) // 4)


REF_TYPES = {
    "youtube": _fset("video vidio youtube song gaana bhajan movie chalisa वीडियो गाना भजन"),
    "link": _fset("link url website message लिंक"),
    "contact": _fset("call phone baat कॉल फ़ोन"),
    "maps": _fset("map maps place cab auto ride route rasta jagah जगह रास्ता कैब"),
}


ACTION_LINE = re.compile(r"^Action: (.*?)( \(ok\))?(?: \| ref (\{.*\}))?\s*$", re.M)


# words that are never a node on their own in the Memory graph (generic places/titles, alias fragments)
GRAPH_GENERIC = _fset("""clinic hospital ghar home house ghr ghar temple mandir doctor dr daktar shop market park
 road city bengaluru bangalore india घर डॉ डॉक्टर मंदिर अस्पताल क्लिनिक""")


EMERGENCY_RE = re.compile(
    r"emergenc|faint|unconscious|collapse|chest pain|severity=critical|\bcritical\b|stroke|"
    r"can't breathe|बेहोश|सीने में दर्द|गिर ग|साँस नहीं",
    re.I,
)


EMERGENCY_KINDS = {"episode", "event", "action", "fact", "turn"}


EMERGENCY_TTL = 30 * 60  # seconds an emergency stays in the pack uninvited


FIRST_PERSON_RE = re.compile(r"\b(i|i'm|i've|me|my|we|our|us)\b", re.I)


FIRST_PERSON = _fset("maine mainne humne hamne mujhe mera meri mere hum मैंने हमने मुझे मेरा मेरी मेरे हम")


RECENT_TALK = _fset("talking saying talk talked conversation baat batein बात")


REF_FILLER = (
    STOP
    | ACK
    | R_AGAIN
    | R_THAT
    | R_WALA
    | EPISODIC
    | T_LAST
    | _fset(
        """do it play open show karo kar kare lagao laga chalao kholo dikhao phir se please wapas jo dekha suna tha
    फिर से करो लगाओ दिखाओ खोलो चलाओ जो देखा सुना"""
    )
)


PART_HOURS = {"morning": (4, 12), "afternoon": (12, 16), "evening": (16, 21), "night": (21, 28)}


def _ref_type(tool, ref: dict) -> str:
    if not ref.get("type") and not tool:  # backend's refs carry no type: infer it from the keys
        return (
            "youtube"
            if ref.get("video_id")
            else "contact"
            if ref.get("number") or ref.get("person_id")
            else "maps"
            if ref.get("query") and (ref.get("mode") or ref.get("place"))
            else "link"
            if ref.get("url")
            else ""
        )
    t = str(ref.get("type") or tool or "").lower()
    return next((k for k in REF_TYPES if k in t), "contact" if "call" in t else ("maps" if "cab" in t else t))


def _hour_of(text: str) -> float | None:
    m = re.search(r"\b(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm)\b", text.lower()) or re.search(r"\b(\d{1,2}):(\d{2})\b", text)
    if not m:
        return None
    h = int(m.group(1)) % 24 + int(m.group(2) or 0) / 60
    if m.lastindex == 3 and m.group(3) == "pm" and h < 12:
        h += 12
    return h


def _action_text(user: str, meta: dict) -> str:
    """'Played "Shree Hanuman Chalisa" (T-Series) on YouTube [ref youtube id=AETFvQonfV8 url=...]'."""
    tool, args, ref = str(meta.get("tool") or "action"), meta.get("args") or {}, meta.get("ref") or {}
    title = ref.get("title") or args.get("query") or args.get("name") or ref.get("query") or ""
    verb = {
        "play_youtube": "Played",
        "call_contact": "Called",
        "open_link": "Opened the link",
        "open_maps": "Looked up",
        "book_cab": "Booked a cab to",
        "open_photos": "Showed photos of",
        "open_app": "Opened",
    }.get(tool, tool)
    where = {"play_youtube": " on YouTube"}.get(tool, "")
    text = f"{user}: {meta['line']}" if meta.get("line") else f"{user}: {verb} '{title}'{where}".rstrip()
    if ref.get("channel"):
        text += f" ({ref['channel']})"
    if ref.get("from"):
        text += f", sent by {ref['from']}"
    if args.get("type"):
        text += f", {args['type']}"
    refs = " ".join(f"{k}={ref[k]}" for k in ("type", "id", "video_id", "url", "query", "contact_id", "person_id", "number") if ref.get(k))
    res = meta.get("result")
    return text + (f" [ref {refs}]" if refs else "") + (f" -> {res}" if isinstance(res, str) and res else "") + "."


def _compact(text: str, limit: int = 300) -> str:
    """One conversation in ~75 tokens: her lines and the actions first, Saarthi's replies only if room is left."""
    lines = [x.strip() for x in text.splitlines() if x.strip()]
    if len(" | ".join(lines)) <= limit:
        return " | ".join(lines)
    keep = [x for x in lines if not x.lower().startswith("saarthi:")]
    out = " | ".join(x[:120] for x in keep)
    return out if len(out) <= limit else out[: limit - 3].rstrip() + "..."


def _describe(user: str, kind: str, meta: dict) -> str:
    """Sentence for a structured write that came with no text."""
    g = lambda k: meta.get(k) or ""  # noqa: E731
    lst = lambda v: ", ".join(map(str, v)) if isinstance(v, list) else str(v)  # noqa: E731
    if kind in ("person", "doctor") and meta.get("name"):
        rel = g("relation") or ("doctor" if kind == "doctor" else "contact")
        s = f"{meta['name']} is {user}'s {rel}" + (f" ({g('speciality')})" if g("speciality") else "") + "."
        s += f" Phone: {meta['phone']}." if g("phone") else ""
        s += f" Clinic: {meta['clinic']}." if g("clinic") else ""
        return s + (f" {meta['notes']}" if g("notes") else "")
    if kind == "medication" and g("name"):
        s = f"{user} takes {meta['name']} {g('dose')}".rstrip()
        s += f" at {lst(g('times'))}" if g("times") else ""
        s += f" on {lst(g('days'))}" if g("days") else ""
        s += f", {g('food')}" if g("food") else ""
        s += f", for {g('purpose')}" if g("purpose") else ""
        return s + (f"; prescribed by {meta['prescribed_by']}." if g("prescribed_by") else ".")
    if kind == "action" and (g("tool") or g("ref")):
        return _action_text(user, meta)
    if kind == "dose_event" and g("medication"):
        when = _ts(meta.get("ts"))
        at = f" at {datetime.fromtimestamp(when):%I:%M %p on %a %d %b}" if when else ""
        verb = {"taken": "took", "missed": "missed", "skipped": "skipped"}.get(str(g("status") or "taken").lower(), g("status"))
        return f"{user} {verb} {meta['medication']}{at}."
    if kind == "relation" and g("src") and g("dst"):
        rel = re.sub(r"[-_ ]*(of|to|with)$", "", str(g("rel"))).replace("_", " ").replace("-", " ").strip()
        if rel in ("married", "spouse"):
            return f"{meta['src']} and {meta['dst']} are married."
        return f"{meta['src']} is the {rel or 'relative'} of {meta['dst']}."
    if kind == "condition" and g("name"):
        return (
            f"{user} has {meta['name']}" + (f" since {g('since')}" if g("since") else "") + (f"; {g('notes')}" if g("notes") else "") + "."
        )
    skip = {
        "id",
        "src",
        "source",
        "entities",
        "relations",
        "keywords",
        "aliases",
        "ts",
        "valid_from",
        "valid_to",
        "importance",
        "scope",
        "session",
    }
    parts = [f"{k}: {lst(v)}" for k, v in meta.items() if k not in skip and v not in (None, "", [])]
    return f"{kind.capitalize()} - " + "; ".join(parts) if parts else ""
