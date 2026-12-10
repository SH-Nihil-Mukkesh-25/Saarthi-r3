// One ring per medicine dose today: filled sage when taken, terracotta when missed or skipped,
// a little amber when still due. Rings are drawn inside each other, outermost first.
import type { DoseRing } from "@/lib/types";

const COLOR: Record<string, string> = {
  taken: "var(--color-sage)",
  skipped: "var(--color-bad)",
  missed: "var(--color-bad)",
  snoozed: "var(--color-warn)",
  due: "var(--color-warn)",
};
const FILL: Record<string, number> = { taken: 1, skipped: 1, missed: 1, snoozed: 0.35, due: 0 };

export function MedRings({ rings, size = 120 }: { rings: DoseRing[]; size?: number }) {
  const taken = rings.filter((r) => r.status === "taken").length;
  const stroke = Math.max(6, size / 12);
  const shown = rings.slice(0, Math.max(1, Math.floor(size / 2 / (stroke + 3)) - 1));
  return (
    <div className="relative shrink-0" style={{ width: size, height: size }} role="img" aria-label={`${taken} of ${rings.length} medicines taken today`}>
      <svg width={size} height={size} className="-rotate-90" aria-hidden>
        {(shown.length ? shown : [null]).map((r, i) => {
          const radius = size / 2 - stroke / 2 - i * (stroke + 3);
          const c = 2 * Math.PI * radius;
          const status = r?.status ?? "due";
          const fill = r ? FILL[status] ?? 0 : 0;
          return (
            <g key={r ? `${r.label}-${r.scheduled_hhmm}` : "none"}>
              <circle cx={size / 2} cy={size / 2} r={radius} fill="none" stroke="var(--color-line)" strokeWidth={stroke} />
              {fill > 0 && (
                <circle
                  cx={size / 2}
                  cy={size / 2}
                  r={radius}
                  fill="none"
                  stroke={COLOR[status]}
                  strokeWidth={stroke}
                  strokeLinecap="round"
                  strokeDasharray={`${c * fill} ${c}`}
                />
              )}
            </g>
          );
        })}
      </svg>
      <span className="absolute inset-0 grid place-content-center text-center">
        <b className="tnum text-xl font-semibold text-brown">
          {taken}/{rings.length}
        </b>
      </span>
    </div>
  );
}
