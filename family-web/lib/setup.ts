// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Maga port E19: the setup steps her phone reports, in the order she does them on the phone.

export const SETUP_STEPS = ["accessibility", "overlay", "mic", "notifications", "voice_test"] as const;
export type SetupStep = (typeof SETUP_STEPS)[number];
export type Setup = { steps: Record<SetupStep, boolean>; updated_at: string | null };

/** How many steps are done, and whether the phone has reported at all. */
export function setupProgress(s: Setup): { done: number; total: number; reported: boolean } {
  const done = SETUP_STEPS.filter((k) => s.steps[k] === true).length;
  return { done, total: SETUP_STEPS.length, reported: s.updated_at !== null };
}
