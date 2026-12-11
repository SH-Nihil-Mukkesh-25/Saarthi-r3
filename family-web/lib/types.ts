// Shapes returned by the Saarthi backend's family API (backend/app/api/v1/family.py and
// backend/app/companion/family/router.py). Derived data only: no transcripts, no screen text.

export type Lang = "en" | "ta" | "hi";

/** One parent this browser has paired with. The token is the caregiver token from pairing. */
export type Parent = {
  familyId: string;
  token: string;
  elderName: string;
  caregiverName: string;
};

export type DoseStatus = "due" | "taken" | "skipped" | "snoozed" | "missed";

export type DoseRing = { label: string; scheduled_hhmm: string; status: DoseStatus };

export type Day = {
  family_id: string;
  caregiver_name: string;
  consent_family_status: boolean;
  members: { name: string; language: string; tasks_completed: number; dose_status: string }[];
  dose_rings: DoseRing[];
  task_outcomes: { category: string; outcome: string; count: number }[];
  safety_alerts: { scam_warnings_blocked: number; sensitive_holds: number };
  pending_poke_label: string | null;
  caregiver_language: Lang;
  caregiver_relation: string | null;
};

export type Brief = { summary: string; learned_week: string; lang: Lang };

export type Severity = "info" | "warn" | "high";

export type FamilyEvent = {
  id: string;
  ts: string;
  kind: string;
  severity: Severity;
  summary_key: string;
  params: Record<string, unknown>;
};

export type Nudge = {
  kind: string;
  severity: Severity;
  text: string;
  evidence: { id: string; kind: string; ts: string }[];
};

export type Letter = { day: string; summary: string; learned: string[] };

export type Member = { id: string; name: string; relation: string | null; you: boolean };

export type Task = {
  task_id: string;
  skill_id: string;
  status: string;
  created_at: string;
  answered_at: string | null;
};

export type Skill = { id: string; title: string };

export type AskAnswer = { verdict: string; answer: string; rows: { id: string; text: string }[] };
