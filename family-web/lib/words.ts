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
