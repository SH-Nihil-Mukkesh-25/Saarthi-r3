"use client";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect, useState } from "react";
import { Card, PageTitle } from "@/components/bits";
import { ProfileForm } from "@/components/profile-form";
import { SetupTicks } from "@/components/setup-ticks";
import { api } from "@/lib/api";
import { useParents } from "@/lib/parents-context";
import type { Parent } from "@/lib/types";

type Claim = { family_id: string; caregiver_token: string; caregiver_name: string };

function Pair() {
  const params = useSearchParams();
  const router = useRouter();
  const { add } = useParents();
  const [code, setCode] = useState((params.get("code") ?? "").replace(/\D/g, "").slice(0, 6));
  const [name, setName] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [linked, setLinked] = useState<Parent | null>(null);
  useEffect(() => {
    // The code is read once; it should not stay in the address bar or history.
    if (params.get("code")) router.replace("/pair");
  }, [params, router]);

  const claim = async () => {
    setBusy(true);
    setError(null);
    try {
      const r = await api<Claim>(null, "family/pair/claim", {
        method: "POST",
        body: { pairing_code: code, caregiver_name: name.trim() || "Family" },
      });
      // Saved at once, so the link is not lost if the next step is skipped.
      const parent: Parent = { familyId: r.family_id, token: r.caregiver_token, elderName: "Your parent", caregiverName: r.caregiver_name };
      add(parent);
      setLinked(parent);
    } catch (e) {
      const status = (e as { status?: number }).status;
      setError(status === 403 ? "That code did not work. Codes work once and expire after a day." : (e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  if (linked) {
    return (
      <Card>
        <p className="text-lg text-sage">Linked. The phone will say that you joined.</p>
        <p className="mt-2 text-muted">One more step: tell Saarthi who you are.</p>
        <div className="mt-5">
          <ProfileForm parent={linked} onSaved={() => router.push("/")} />
        </div>
        <button type="button" onClick={() => router.push("/")} className="mt-4 text-sm text-muted underline underline-offset-4">
          Skip for now
        </button>
      </Card>
    );
  }

  return (
    <Card>
      <ol className="mb-6 list-decimal space-y-1 pl-5 text-muted">
        <li>On your parent&apos;s phone, open Saarthi, then Settings, then Connect family.</li>
        <li>Turn on family sharing. A QR code and a 6-digit code appear.</li>
        <li>Scan the QR, or type the 6 digits here.</li>
      </ol>
      <form
        className="grid gap-4 sm:grid-cols-[200px_1fr_auto] sm:items-end"
        onSubmit={(e) => {
          e.preventDefault();
          void claim();
        }}
      >
        <label className="grid gap-1 text-sm text-muted">
          6-digit code
          <input
            inputMode="numeric"
            autoComplete="one-time-code"
            required
            pattern="\d{6}"
            value={code}
            onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 6))}
            className="tnum rounded-2xl border border-line bg-ivory px-3 py-2 text-2xl tracking-[0.3em] text-charcoal"
          />
        </label>
        <label className="grid gap-1 text-sm text-muted">
          Your name
          <input maxLength={40} value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Kavya" className="rounded-2xl border border-line bg-ivory px-3 py-2 text-base text-charcoal" />
        </label>
        <button disabled={busy || code.length !== 6} className="rounded-full bg-terracotta px-6 py-3 font-medium text-white hover:bg-terracotta-deep disabled:opacity-50">
          Link
        </button>
      </form>
      {error && <p role="alert" className="mt-4 text-bad">{error}</p>}
      <p className="mt-6 text-xs text-muted">
        The link is kept in this browser only. Your parent hears who joined and can turn off family sharing at any time.
      </p>
    </Card>
  );
}

/** E19: the chosen parent's phone setup ticks; a parent linked here becomes the chosen one. */
function CurrentSetup() {
  const { current } = useParents();
  return current ? <SetupTicks key={current.familyId} parent={current} /> : null;
}

export default function PairPage() {
  return (
    <>
      <PageTitle title="Link a parent" sub="Follow your parent's day: medicines, scam alerts and lessons." />
      <Suspense>
        <Pair />
      </Suspense>
      <CurrentSetup />
    </>
  );
}
