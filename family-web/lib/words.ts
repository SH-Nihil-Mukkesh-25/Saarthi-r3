// Plain-English lines for the derived events the phone sends. Built from closed values only
// (kind, label, source, skill id), never from message text.
import type { FamilyEvent } from "./types";

const SOURCES: Record<string, string> = {
  sms: "an SMS",
  whatsapp: "a WhatsApp message",
  screen: "the screen",
  share: "a shared message",
  call: "a call",
};

function str(e: FamilyEvent, key: string): string {
  const v = e.params[key];
  return typeof v === "string" ? v : "";
}

export function skillName(skillId: string): string {
  const tail = skillId.split(".").pop() ?? skillId;
  return tail.replace(/_/g, " ");
}

export function eventWords(e: FamilyEvent): string {
  const label = str(e, "label") || "a medicine";
  const source = SOURCES[str(e, "source")] ?? "a message";
  const skill = str(e, "skill_id") ? skillName(str(e, "skill_id")) : "a lesson";
  switch (e.kind) {
    case "dose_taken":
      return `Took ${label}`;
    case "dose_snoozed":
      return `Snoozed ${label}`;
    case "missed_dose":
      return `Missed ${label}`;
    case "scam_flagged":
      return `Stopped a scam in ${source}`;
    case "scam_high":
      return `Warned about a likely scam in ${source}`;
    case "red_flag":
      return "Health warning: Saarthi offered to call for help";
    case "task_sent":
      return `Lesson sent: ${skill}`;
    case "task_accepted":
      return `Lesson accepted: ${skill}`;
    case "task_declined":
      return `Lesson declined: ${skill}`;
    case "task_stopped":
      return `Lesson stopped partway: ${skill}`;
    case "task_done":
      return `Lesson finished: ${skill}`;
    case "skill_learned":
      return `Learned: ${skill}`;
    case "read_done":
      return "Read something aloud";
    case "pairing_connected":
      return `${label === "a medicine" ? "A family member" : label} joined`;
    case "consent_changed":
      return "Changed a privacy setting";
    default:
      return "Something happened";
  }
}

// ---- Memory pages (Maga port M2). Copy adapted from Maga's web app, "Maga" -> "Saarthi".
// TA and HI lines NEED NATIVE REVIEW.

export type MemoryWords = {
  memoryTitle: string;
  memorySub: (name: string) => string;
  graphHint: string;
  factsOn: (label: string, n: number) => string;
  hide: string;
  hidden: string;
  off: (name: string) => string;
  empty: (name: string) => string;
  unreachable: string;
  remembersTitle: string;
  remembersSub: (name: string) => string;
  xrayTitle: string;
  xraySub: (name: string) => string;
  xrayEmpty: (name: string) => string;
  reads: (read: number, known: number, name: string) => string;
  howFound: string;
  latest: string;
  kinds: Record<string, string>;
  why: Record<string, string>;
};

const KINDS_EN = {
  person: "People", doctor: "Doctors", medication: "Medicines", place: "Places", condition: "Conditions",
  routine: "Routines", preference: "Likes", fact: "Other things", episode: "Conversations", action: "Things Saarthi did",
};

export const MEMORY_WORDS: Record<"en" | "ta" | "hi", MemoryWords> = {
  en: {
    memoryTitle: "What Saarthi remembers",
    memorySub: (n) => `The people, medicines and places ${n} saved, and how they connect.`,
    graphHint: "Pick a circle to see what Saarthi remembers about it.",
    factsOn: (l, n) => `${l}: ${n} ${n === 1 ? "fact" : "facts"}`,
    hide: "Hide",
    hidden: "Hidden from these pages.",
    off: (n) => `${n} has not turned on memory sharing. On their phone: Settings, then "Show my family what Saarthi remembers". Saarthi still remembers on their phone; it is not shared until they say yes.`,
    empty: (n) => `Nothing shared yet. When ${n} saves a name, a medicine or a place, it shows here.`,
    unreachable: "Couldn't reach Saarthi's memory. Try again in a minute.",
    remembersTitle: "Everything Saarthi keeps",
    remembersSub: (n) => `Each fact ${n} shared, by kind. Hide one and it leaves these pages.`,
    xrayTitle: "How Saarthi remembers",
    xraySub: (n) => `Saarthi doesn't reread everything it knows about ${n} each time. For every question it picks the few facts that matter, and here you can see exactly which.`,
    xrayEmpty: (n) => `Nothing to show yet. The next time ${n} talks to Saarthi with this turned on, you'll see what it looked at here.`,
    reads: (r, k, n) => (k > r ? `For a typical question Saarthi reads ${r} tokens, out of ${k} it knows about ${n}.` : `For a typical question Saarthi reads ${r} tokens.`),
    howFound: "How it found them",
    latest: "Latest questions",
    kinds: KINDS_EN,
    why: { bm25: "Memory search", vector: "Meaning match", graph: "Family graph", recent: "Recent", profile: "Profile", now: "Right now" },
  },
  ta: {
    memoryTitle: "சாரதி நினைவில் வைத்திருப்பவை",
    memorySub: (n) => `${n} சேமித்த நபர்கள், மருந்துகள், இடங்கள், அவை எப்படி இணைகின்றன.`,
    graphHint: "ஒரு வட்டத்தைத் தொட்டால், அதைப் பற்றி சாரதி நினைவில் வைத்திருப்பது தெரியும்.",
    factsOn: (l, n) => `${l}: ${n} தகவல்`,
    hide: "மறை",
    hidden: "இந்தப் பக்கங்களில் இருந்து மறைக்கப்பட்டது.",
    off: (n) => `${n} நினைவுப் பகிர்வை இயக்கவில்லை. அவர்கள் போனில்: அமைப்புகள், பின் "சாரதி நினைவில் வைத்திருப்பதை என் குடும்பத்தினருக்கு காட்டு". அவர்கள் ஆம் சொல்லும் வரை எதுவும் பகிரப்படாது.`,
    empty: (n) => `இன்னும் எதுவும் பகிரப்படவில்லை. ${n} ஒரு பெயர், மருந்து அல்லது இடத்தைச் சேமித்தால் இங்கே தெரியும்.`,
    unreachable: "சாரதியின் நினைவை அடைய முடியவில்லை. ஒரு நிமிடம் கழித்து முயற்சிக்கவும்.",
    remembersTitle: "சாரதி வைத்திருப்பவை அனைத்தும்",
    remembersSub: (n) => `${n} பகிர்ந்த ஒவ்வொரு தகவலும், வகைப்படி. மறைத்தால் இந்தப் பக்கங்களில் இருந்து போய்விடும்.`,
    xrayTitle: "சாரதி எப்படி நினைவில் வைக்கிறது",
    xraySub: (n) => `ஒவ்வொரு கேள்விக்கும் ${n} பற்றித் தெரிந்த எல்லாவற்றையும் சாரதி மீண்டும் படிப்பதில்லை. தேவையான சில தகவல்களை மட்டும் எடுக்கிறது; அவை எவை என்று இங்கே பார்க்கலாம்.`,
    xrayEmpty: (n) => `இன்னும் காட்ட எதுவும் இல்லை. அடுத்த முறை ${n} சாரதியிடம் பேசும்போது இங்கே தெரியும்.`,
    reads: (r, k, n) => (k > r ? `ஒரு கேள்விக்கு சாரதி ${r} டோக்கன்களைப் படிக்கிறது; ${n} பற்றி மொத்தம் ${k} தெரியும்.` : `ஒரு கேள்விக்கு சாரதி ${r} டோக்கன்களைப் படிக்கிறது.`),
    howFound: "எப்படிக் கண்டுபிடித்தது",
    latest: "சமீபத்திய கேள்விகள்",
    kinds: { person: "நபர்கள்", doctor: "மருத்துவர்கள்", medication: "மருந்துகள்", place: "இடங்கள்", condition: "உடல்நிலைகள்", routine: "வழக்கங்கள்", preference: "விருப்பங்கள்", fact: "பிற", episode: "உரையாடல்கள்", action: "சாரதி செய்தவை" },
    why: { bm25: "நினைவுத் தேடல்", vector: "பொருள் பொருத்தம்", graph: "குடும்ப வரைபடம்", recent: "சமீபத்தியது", profile: "சுயவிவரம்", now: "இப்போது" },
  },
  hi: {
    memoryTitle: "सारथी क्या याद रखता है",
    memorySub: (n) => `${n} के सहेजे लोग, दवाइयाँ और जगहें, और वे कैसे जुड़ी हैं।`,
    graphHint: "किसी गोले को चुनें, देखें सारथी उसके बारे में क्या याद रखता है।",
    factsOn: (l, n) => `${l}: ${n} बातें`,
    hide: "छिपाएं",
    hidden: "इन पन्नों से छिपा दिया गया।",
    off: (n) => `${n} ने याद साझा करना चालू नहीं किया है। उनके फ़ोन पर: सेटिंग्स, फिर "सारथी जो याद रखता है, वह मेरे परिवार को दिखाएं"। उनकी हाँ के बिना कुछ साझा नहीं होता।`,
    empty: (n) => `अभी कुछ साझा नहीं हुआ। जब ${n} कोई नाम, दवा या जगह सहेजेंगे, वह यहाँ दिखेगी।`,
    unreachable: "सारथी की याद तक नहीं पहुँच पाए। एक मिनट बाद फिर कोशिश करें।",
    remembersTitle: "सारथी जो कुछ रखता है",
    remembersSub: (n) => `${n} की साझा की हर बात, प्रकार के अनुसार। छिपाएं तो वह इन पन्नों से हट जाएगी।`,
    xrayTitle: "सारथी कैसे याद रखता है",
    xraySub: (n) => `सारथी हर बार ${n} के बारे में सब कुछ दोबारा नहीं पढ़ता। हर सवाल के लिए वह कुछ ज़रूरी बातें चुनता है, और यहाँ आप देख सकते हैं कि कौन सी।`,
    xrayEmpty: (n) => `अभी दिखाने को कुछ नहीं। अगली बार ${n} सारथी से बात करेंगे तो यहाँ दिखेगा।`,
    reads: (r, k, n) => (k > r ? `एक सवाल के लिए सारथी ${r} टोकन पढ़ता है, ${n} के बारे में जानी ${k} में से।` : `एक सवाल के लिए सारथी ${r} टोकन पढ़ता है।`),
    howFound: "कैसे ढूँढा",
    latest: "हाल के सवाल",
    kinds: { person: "लोग", doctor: "डॉक्टर", medication: "दवाइयाँ", place: "जगहें", condition: "बीमारियाँ", routine: "दिनचर्या", preference: "पसंद", fact: "अन्य बातें", episode: "बातचीत", action: "सारथी ने क्या किया" },
    why: { bm25: "याद में खोज", vector: "अर्थ से मेल", graph: "परिवार का नक्शा", recent: "हाल का", profile: "प्रोफ़ाइल", now: "अभी" },
  },
};

export function memoryWords(lang: string | null | undefined): MemoryWords {
  return MEMORY_WORDS[lang === "ta" || lang === "hi" ? lang : "en"];
}

// ---- Add a medicine reminder (Maga port E04). TA and HI lines NEED NATIVE REVIEW.

export type AddMedWords = {
  title: string;
  intro: (name: string) => string;
  name: string;
  namePlaceholder: string;
  times: string;
  addTime: string;
  removeTime: string;
  purpose: string;
  purposes: Record<string, string>;
  send: string;
  sent: (name: string) => string;
  noNumbers: string;
};

const PURPOSES_EN = { "": "Not sure", bp: "Blood pressure", sugar: "Sugar", thyroid: "Thyroid", heart: "Heart", pain: "Pain", other: "Other" };

export const ADD_MED_WORDS: Record<"en" | "ta" | "hi", AddMedWords> = {
  en: {
    title: "Add a medicine reminder",
    intro: (n) => `It reaches ${n}'s phone the next time Saarthi checks in, and rings only if ${n} allowed reminders from family in Saarthi's settings.`,
    name: "Medicine",
    namePlaceholder: "e.g. Metformin",
    times: "Times",
    addTime: "Add a time",
    removeTime: "Remove this time",
    purpose: "What it is for",
    purposes: PURPOSES_EN,
    send: "Send to phone",
    sent: (n) => `Sent. It will appear on ${n}'s phone at the next check-in.`,
    noNumbers: "Please leave out numbers like codes or account numbers.",
  },
  ta: {
    title: "மருந்து நினைவூட்டல் சேர்க்கவும்",
    intro: (n) => `அடுத்த முறை சாரதி இணையும்போது ${n} போனுக்குச் செல்லும்; ${n} அமைப்புகளில் குடும்ப நினைவூட்டல்களை அனுமதித்திருந்தால் மட்டுமே ஒலிக்கும்.`,
    name: "மருந்து",
    namePlaceholder: "எ.கா. Metformin",
    times: "நேரங்கள்",
    addTime: "நேரம் சேர்",
    removeTime: "இந்த நேரத்தை நீக்கு",
    purpose: "எதற்காக",
    purposes: { "": "தெரியாது", bp: "ரத்த அழுத்தம்", sugar: "சர்க்கரை", thyroid: "தைராய்டு", heart: "இதயம்", pain: "வலி", other: "மற்றவை" },
    send: "போனுக்கு அனுப்பு",
    sent: (n) => `அனுப்பப்பட்டது. அடுத்த இணைப்பில் ${n} போனில் தெரியும்.`,
    noNumbers: "குறியீடுகள், கணக்கு எண்கள் போன்ற எண்களைச் சேர்க்க வேண்டாம்.",
  },
  hi: {
    title: "दवा का रिमाइंडर जोड़ें",
    intro: (n) => `अगली बार सारथी जुड़ने पर यह ${n} के फ़ोन पर पहुँचेगा, और तभी बजेगा जब ${n} ने सेटिंग्स में परिवार के रिमाइंडर की अनुमति दी हो।`,
    name: "दवा",
    namePlaceholder: "जैसे Metformin",
    times: "समय",
    addTime: "समय जोड़ें",
    removeTime: "यह समय हटाएं",
    purpose: "किसलिए",
    purposes: { "": "पता नहीं", bp: "ब्लड प्रेशर", sugar: "शुगर", thyroid: "थायरॉइड", heart: "दिल", pain: "दर्द", other: "अन्य" },
    send: "फ़ोन पर भेजें",
    sent: (n) => `भेज दिया। अगली बार जुड़ने पर ${n} के फ़ोन पर दिखेगा।`,
    noNumbers: "कृपया कोड या खाता नंबर जैसे नंबर न लिखें।",
  },
};

export function addMedWords(lang: string | null | undefined): AddMedWords {
  return ADD_MED_WORDS[lang === "ta" || lang === "hi" ? lang : "en"];
}
